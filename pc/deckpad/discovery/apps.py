"""The list of installed apps: merged, cached on disk, refreshed in the background."""
from __future__ import annotations

import hashlib
import io
import json
import logging
import os
import re
import threading
import time
from concurrent.futures import Future, ThreadPoolExecutor
from pathlib import Path
from typing import Callable

from ..platform.base import Platform

log = logging.getLogger(__name__)

CACHE_VERSION = 1
STALE_AFTER = 15 * 60        # asking for a list older than this starts a new scan
THUMB = 96
MAX_FAVORITES = 500
_ID = re.compile(r"^[0-9a-f]{16}\Z")


def app_id(action: dict) -> str:
    """Stays the same from scan to scan, as long as the app is started the same way."""
    key = str(action.get("path") or action.get("url") or "").lower()
    return hashlib.sha256(key.encode()).hexdigest()[:16]


def merge(found: list[dict]) -> list[dict]:
    """One entry per app. `found` has the best source first; what the others know better is added to it."""
    out: list[dict] = []
    by_key: dict[tuple, dict] = {}
    by_name: dict[str, dict] = {}
    for a in found:
        name, exe = a["name"].casefold(), (a.get("exe") or "").casefold()
        if not name:
            continue
        act = a["action"]
        keys: list[tuple] = [("start", str(act.get("path") or act.get("url")).casefold())]
        if exe and a["kind"] != "store":
            keys.append(("exe", name, exe))
            if not a.get("args"):
                keys.append(("bare", exe))
        same = next((by_key[k] for k in keys if k in by_key), None)
        if same is None and a.get("weak"):
            same = by_name.get(name)
        if same is not None:
            same["publisher"] = same["publisher"] or a["publisher"]
            same["game"] = same["game"] or a["game"]
            same["used"] = max(same["used"], a["used"])
        else:
            same = dict(a)
            out.append(same)
            by_name.setdefault(name, same)
        for k in keys:
            by_key.setdefault(k, same)
    fields = ("name", "exe", "action", "icon", "publisher", "kind", "game", "used")
    return sorted(({"id": app_id(a["action"]), **{k: a[k] for k in fields}} for a in out),
                  key=lambda a: a["name"].casefold())


class AppCatalog:
    def __init__(self, platform: Platform, folder: Path, portable: Callable[[], list[str]] = list):
        self.platform = platform
        self.folder = Path(folder)
        self.icons = self.folder / "appicons"
        self.icons.mkdir(parents=True, exist_ok=True)
        self._portable = portable
        self._lock = threading.Lock()
        self._apps: dict[str, dict] = {}
        self._scanned = 0.0
        self._favorites: list[str] = []
        self._no_icon: set[str] = set()
        self._running: Future | None = None
        self._closed = False
        self.on_change: Callable[[], None] | None = None     # called from the scan's thread
        self._pool = ThreadPoolExecutor(1, thread_name_prefix="appscan", initializer=platform.thread_init)
        self._load()

    def _load(self) -> None:
        data = read_json(self.folder / "apps.json")
        if data.get("v") == CACHE_VERSION:
            try:
                self._apps = {a["id"]: a for a in data["apps"] if a["name"] and a["action"]["type"]}
                self._scanned = float(data["scanned"])
            except (KeyError, TypeError, ValueError):
                self._apps, self._scanned = {}, 0.0
        favs = read_json(self.folder / "favorites.json").get("apps")
        self._favorites = [f for f in favs if isinstance(f, str)] if isinstance(favs, list) else []

    # ---- reading ------------------------------------------------------------------------------------
    @property
    def scanning(self) -> bool:
        return self._running is not None and not self._running.done()

    @property
    def scanned(self) -> float:
        return self._scanned

    def list(self) -> list[dict]:
        """What pickers show. Where a program is and how it is started stay on the PC."""
        with self._lock:
            favs = set(self._favorites)
            return [{"id": a["id"], "name": a["name"], "publisher": a["publisher"], "kind": a["kind"],
                     "game": a["game"], "used": a["used"], "fav": a["id"] in favs} for a in self._apps.values()]

    def get(self, aid: str) -> dict | None:
        with self._lock:
            a = self._apps.get(aid) if isinstance(aid, str) else None
            return dict(a) if a else None

    def set_favorite(self, aid: str, on: bool) -> bool:
        with self._lock:
            if not isinstance(aid, str) or aid not in self._apps:
                return False
            rest = [f for f in self._favorites if f != aid]
            self._favorites = ([*rest, aid] if on else rest)[-MAX_FAVORITES:]
            write_json(self.folder / "favorites.json", {"apps": self._favorites})
        return True

    # ---- scanning ------------------------------------------------------------------------------------
    def refresh(self) -> Future | None:
        """Starts a scan, or joins the one that is running."""
        with self._lock:
            if not self.scanning and not self._closed:
                self._running = self._pool.submit(self._scan)
            return self._running

    def refresh_if_stale(self) -> None:
        if abs(time.time() - self._scanned) > STALE_AFTER:
            self.refresh()

    def _scan(self) -> bool:
        """True when the list changed."""
        start = time.perf_counter()
        try:
            apps = {a["id"]: a for a in merge(self.platform.scan_apps(self._portable()))}
        except Exception:  # keep the list we have
            log.exception("Could not look for installed apps")
            return False
        with self._lock:
            changed = apps != self._apps
            self._apps, self._scanned = apps, time.time()
            self._no_icon.clear()
            write_json(self.folder / "apps.json",
                       {"v": CACHE_VERSION, "scanned": self._scanned, "apps": list(apps.values())})
        log.info("Found %d apps in %.1f s", len(apps), time.perf_counter() - start)
        if changed and self.on_change and not self._closed:
            self.on_change()
        return changed

    # ---- icons ------------------------------------------------------------------------------------
    def icon_png(self, aid: str, small: bool = True) -> bytes | None:
        """The app's icon, kept on disk after the first time. Needs a thread with COM (ActionRunner.call)."""
        if not isinstance(aid, str) or not _ID.match(aid):
            return None
        a = self.get(aid)
        if a is None or aid in self._no_icon:
            return None
        path = self.icons / f"{aid}{'-s' if small else ''}.png"
        if path.is_file() and _mtime(path) >= _mtime(a["exe"]):     # a newer program can have a new icon
            return path.read_bytes()
        img = None
        for target in dict.fromkeys((a["icon"], a["exe"])):
            img = img or (self.platform.shell_icon(target) if target else None)
        if img is None:
            self._no_icon.add(aid)
            return None
        wanted = b""
        for name, size in ((f"{aid}.png", 256), (f"{aid}-s.png", THUMB)):
            copy = img.copy()
            copy.thumbnail((size, size))
            out = io.BytesIO()
            copy.save(out, "PNG")
            write_bytes(self.icons / name, out.getvalue())
            if name == path.name:
                wanted = out.getvalue()
        return wanted

    def close(self) -> None:
        self._closed = True
        self._pool.shutdown(wait=False, cancel_futures=True)


def _mtime(path) -> float:
    try:
        return os.path.getmtime(path) if path else 0.0
    except OSError:
        return 0.0


def read_json(path: Path) -> dict:
    try:
        data = json.loads(path.read_text(encoding="utf-8"))
        return data if isinstance(data, dict) else {}
    except (OSError, ValueError, RecursionError):
        return {}


def write_json(path: Path, data: dict) -> None:
    write_bytes(path, json.dumps(data, ensure_ascii=False).encode("utf-8"))


def write_bytes(path: Path, data: bytes) -> None:
    """The same icon can be asked for twice at once, so every writer has its own temporary file."""
    tmp = path.with_name(f"{path.name}.{threading.get_ident()}.tmp")
    try:
        tmp.write_bytes(data)
        os.replace(tmp, path)
    except OSError as e:
        log.warning("Could not write %s: %s", path.name, e)
        tmp.unlink(missing_ok=True)
