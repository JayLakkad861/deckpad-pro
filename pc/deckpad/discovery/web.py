"""Website names and icons, and the bookmarks of browsers on this PC.

The PC asks the site itself for its icon; no icon service is involved. Bookmarks are read only when asked for.
"""
from __future__ import annotations

import io
import json
import logging
import os
import re
import shutil
import sqlite3
import tempfile
import urllib.error
import urllib.request
from html.parser import HTMLParser
from pathlib import Path
from typing import Callable
from urllib.parse import urljoin, urlsplit

from PIL import Image, UnidentifiedImageError

log = logging.getLogger(__name__)

TIMEOUT = 6
MAX_PAGE = 512 * 1024
MAX_ICON = 1024 * 1024
MAX_TRIES = 4
MAX_BOOKMARKS = 3000
AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) DeckPad"


def normalize(url: str) -> str:
    """"github.com" -> "https://github.com". ValueError when it can't be a website."""
    url = url.strip()
    if not re.match(r"^[a-z][a-z0-9+.\-]*://", url, re.I):
        if re.match(r"^[a-z][a-z0-9+.\-]*:(?!\d)", url, re.I):       # mailto: and the like, but not host:8080
            raise ValueError("not a web address")
        url = "https://" + url
    parts = urlsplit(url)
    host = parts.hostname or ""
    if parts.scheme.lower() not in ("http", "https") or re.search(r"\s", url) \
            or not ("." in host or ":" in host or host == "localhost"):
        raise ValueError("not a web address")
    return url


class _Head(HTMLParser):
    """Collects the page's site name and icons."""

    def __init__(self):
        super().__init__()
        self.site = ""
        self.icons: list[tuple[int, str]] = []

    def handle_starttag(self, tag, attrs):
        a = {k: v or "" for k, v in attrs}
        rel, href = a.get("rel", "").lower(), a.get("href", "")
        if tag == "meta" and a.get("property", a.get("name")) in ("og:site_name", "application-name") and not self.site:
            self.site = a.get("content", "").strip()
        elif tag == "link" and href and ("icon" in rel.split() or rel.startswith("apple-touch-icon")):
            if "svg" in a.get("type", "") or href.lower().split("?")[0].endswith(".svg"):
                return                                               # can't be drawn here
            size = max((int(n) for n in re.findall(r"(\d+)x\d+", a.get("sizes", "").lower())), default=0)
            self.icons.append((size or (180 if rel.startswith("apple") else 16), href))


def _get(url: str, limit: int) -> tuple[bytes, str, str]:
    """(body, final address, content type). Only called with http(s) addresses."""
    req = urllib.request.Request(url, headers={"User-Agent": AGENT, "Accept-Encoding": "identity"})
    with urllib.request.urlopen(req, timeout=TIMEOUT) as r:
        return r.read(limit), r.geturl(), r.headers.get("Content-Type", "")


class WebLookup:
    def __init__(self, save_icon: Callable[[bytes], str]):
        self._save_icon = save_icon       # image data -> stored name; raises when it isn't a usable image

    def look_up(self, url: str) -> dict:
        """{url, label, icon, reached}: icon is "" when the site has none or doesn't answer."""
        url = normalize(url)
        host = re.sub(r"^www\.", "", urlsplit(url).hostname or "")
        out = {"url": url, "label": host, "icon": "", "reached": False}
        head, base = _Head(), url
        try:
            body, base, kind = _get(url, MAX_PAGE)
            if "html" in kind or not kind:
                head.feed(body.decode("utf-8", "replace"))
        except urllib.error.HTTPError as e:
            base = e.url or url                                       # it answered, so it may have an icon
        except (OSError, ValueError) as e:
            log.info("A website for a tile didn't answer (%s)", type(e).__name__)
            return out
        out["reached"] = True
        out["label"] = " ".join(head.site.split())[:40] or host
        # The smallest icon that is large enough, else the largest.
        ranked = sorted(head.icons, key=lambda i: (i[0] < 96, abs(i[0] - 96)))
        tries = dict.fromkeys([*(urljoin(base, href) for _, href in ranked[:MAX_TRIES - 1]), urljoin(base, "/favicon.ico")])
        for icon in tries:
            if urlsplit(icon).scheme not in ("http", "https"):
                continue
            try:
                out["icon"] = f"img:{self._save_icon(_largest(_get(icon, MAX_ICON)[0]))}"
                break
            except Exception as e:  # whatever is wrong with this one, try the next
                log.debug("No usable icon at one address (%s)", type(e).__name__)
        return out


def _largest(data: bytes) -> bytes:
    """.ico files hold several sizes; Pillow opens the largest. Others are passed on as they are."""
    try:
        with Image.open(io.BytesIO(data)) as img:
            if img.format != "ICO":
                return data
            out = io.BytesIO()
            img.convert("RGBA").save(out, "PNG")
            return out.getvalue()
    except (UnidentifiedImageError, OSError, ValueError):
        return data


# ---- bookmarks ------------------------------------------------------------------------------------------------
_CHROMIUM = {"Chrome": ("LOCALAPPDATA", "Google/Chrome/User Data"), "Edge": ("LOCALAPPDATA", "Microsoft/Edge/User Data"),
             "Brave": ("LOCALAPPDATA", "BraveSoftware/Brave-Browser/User Data"),
             "Vivaldi": ("LOCALAPPDATA", "Vivaldi/User Data"), "Opera": ("APPDATA", "Opera Software/Opera Stable")}


def bookmarks(env=os.environ) -> list[dict]:
    """[{title, url, folder, browser}], one per address."""
    found: list[dict] = []
    for browser, (var, sub) in _CHROMIUM.items():
        if env.get(var) and (root := Path(env[var], sub)).is_dir():
            for f in [root / "Bookmarks", *sorted(root.glob("*/Bookmarks"))]:
                found += _chromium(f, browser)
    if env.get("APPDATA"):
        for db in sorted(Path(env["APPDATA"], "Mozilla/Firefox/Profiles").glob("*/places.sqlite")):
            found += _firefox(db)
    unique: dict[str, dict] = {}
    for b in found:
        if b["url"].lower().startswith(("http://", "https://")):
            unique.setdefault(b["url"], b)
    return sorted(unique.values(), key=lambda b: b["title"].casefold())[:MAX_BOOKMARKS]


def _chromium(path: Path, browser: str) -> list[dict]:
    out = []

    def walk(node, folder):
        for c in node.get("children") or []:
            if c.get("type") == "url":
                out.append({"title": str(c.get("name") or c["url"]), "url": str(c["url"]), "folder": folder,
                            "browser": browser})
            elif c.get("type") == "folder":
                walk(c, str(c.get("name") or folder))

    try:
        for node in json.loads(path.read_text(encoding="utf-8"))["roots"].values():
            if isinstance(node, dict):
                walk(node, "")
    except (OSError, ValueError, KeyError, TypeError, AttributeError, RecursionError):
        pass
    return out


def _firefox(db: Path) -> list[dict]:
    """Firefox keeps its file locked while it runs, so a copy is read."""
    with tempfile.TemporaryDirectory() as tmp:
        try:
            for end in ("", "-wal"):
                src = db.with_name(db.name + end)
                if src.exists():
                    shutil.copyfile(src, Path(tmp, "p.sqlite" + end))
            con = sqlite3.connect(Path(tmp, "p.sqlite"))
            try:
                rows = con.execute("SELECT b.title, p.url, f.title FROM moz_bookmarks b JOIN moz_places p ON b.fk = p.id "
                                   "LEFT JOIN moz_bookmarks f ON b.parent = f.id WHERE b.type = 1").fetchall()
            finally:
                con.close()
        except (OSError, sqlite3.Error):
            return []
    return [{"title": t or u, "url": u, "folder": f or "", "browser": "Firefox"} for t, u, f in rows]
