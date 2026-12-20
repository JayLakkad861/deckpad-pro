"""Backup files: a .zip with the deck (deck.json) and the images its tiles use.

Left out on purpose: paired phones, keys, plugin settings (they can hold passwords) and this PC's
connection settings. So a backup can also be shared with someone else.
"""
from __future__ import annotations

import io
import json
import zipfile
from typing import Callable, Iterator

from ..core.config_store import ConfigError, ConfigStore
from ..core.icons import MAX_INPUT_BYTES, NAME_RE, IconError, IconStore

FORMAT = "deckpad-backup"
MAX_CONFIG = 8 * 1024 * 1024
MAX_ICONS = 2000
MAX_TOTAL = 128 * 1024 * 1024     # unpacked
ICON_KEYS = ("icon", "onIcon")
ACTION_KEYS = ("action", "holdAction", "doubleAction")


def _tiles(profiles: list) -> Iterator[dict]:
    for p in profiles:
        for pg in p.get("pages", []):
            yield from pg.get("tiles", [])


def _background(cfg: dict) -> dict:
    deck = cfg.get("deck")
    back = deck.get("backdrop") if isinstance(deck, dict) else None
    return back if isinstance(back, dict) else {}


def _icons_used(cfg: dict) -> set[str]:
    used = [t.get(k) for t in _tiles(cfg["profiles"]) for k in ICON_KEYS] + [_background(cfg).get("image")]
    return {i[4:] for i in used if isinstance(i, str) and i.startswith("img:")}


def walk_actions(action, visit: Callable[[dict], None]) -> None:
    """Calls visit for an action and everything nested in it."""
    if isinstance(action, dict):
        visit(action)
        for key in ("on", "off"):
            walk_actions(action.get(key), visit)
        steps = action.get("steps")
        for s in steps if isinstance(steps, list) else []:
            walk_actions(s, visit)


def make_backup(config: ConfigStore, icons: IconStore) -> bytes:
    cfg = {k: v for k, v in config.get().items() if k != "server"}
    out = io.BytesIO()
    with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as z:
        z.writestr("deck.json", json.dumps({"format": FORMAT, "version": 1, "config": cfg}, indent=2,
                                           ensure_ascii=False))
        for name in sorted(_icons_used(cfg)):
            try:
                z.writestr(f"icons/{name}", icons.get(name))
            except IconError:
                pass  # the tile already shows a missing image
    return out.getvalue()


def read_backup(data: bytes) -> tuple[dict, dict[str, bytes]]:
    try:
        with zipfile.ZipFile(io.BytesIO(data)) as z:
            info = z.getinfo("deck.json")
            if info.file_size > MAX_CONFIG:
                raise ConfigError("the deck in this backup is too large")
            doc = json.loads(z.read(info).decode("utf-8"))
            if not isinstance(doc, dict) or doc.get("format") != FORMAT or not isinstance(doc.get("config"), dict):
                raise ConfigError("this is not a DeckPad backup")
            icons, total = {}, 0
            for i in z.infolist():
                name = i.filename[6:] if i.filename.startswith("icons/") else ""
                if NAME_RE.match(name) and i.file_size <= MAX_INPUT_BYTES and len(icons) < MAX_ICONS:
                    total += i.file_size
                    if total > MAX_TOTAL:
                        raise ConfigError("the pictures in this backup are too large")
                    icons[name] = z.read(i)
            return doc["config"], icons
    except (zipfile.BadZipFile, KeyError, ValueError, RuntimeError, NotImplementedError, EOFError) as e:
        raise ConfigError("this is not a DeckPad backup") from e


def describe(cfg: dict, icons: dict) -> dict:
    """What is inside, so the user can decide. Counts actions that run things on the PC."""
    counts: dict[str, int] = {}

    def visit(a):
        t = str(a.get("type"))
        counts[t] = counts.get(t, 0) + 1

    try:
        profiles = cfg["profiles"]
        for t in _tiles(profiles):
            for k in ACTION_KEYS:
                walk_actions(t.get(k), visit)
        return {
            "profiles": [str(p.get("name") or p.get("id")) for p in profiles],
            "tiles": sum(1 for _ in _tiles(profiles)), "icons": len(icons),
            "scripts": counts.get("script", 0), "launches": counts.get("launch", 0),
            "plugins": sorted({t.split(".")[0] for t in counts if "." in t}),
        }
    except (KeyError, TypeError, AttributeError) as e:
        raise ConfigError("the deck in this backup is damaged") from e


def _unique(wanted: str, taken: set[str]) -> str:
    name, n = wanted, 2
    while name in taken:
        name, n = f"{wanted}_{n}", n + 1
    taken.add(name)
    return name


def merge_profiles(current: dict, incoming: list[dict]) -> dict:
    """Adds profiles next to the existing ones, renaming ids that are already in use."""
    profile_ids = {p["id"] for p in current["profiles"]}
    tile_ids = {t["id"] for t in _tiles(current["profiles"])}
    names = {p.get("name") for p in current["profiles"]}
    renamed = {p["id"]: _unique(p["id"], profile_ids) for p in incoming}

    def fix(a):
        if a.get("type") == "profile" and a.get("profile") in renamed:
            a["profile"] = renamed[a["profile"]]

    for p in incoming:
        p["id"] = renamed[p["id"]]
        if p.get("name") in names:
            p["name"] = f"{p['name']} (imported)"
        for t in _tiles([p]):
            t["id"] = _unique(t["id"], tile_ids)
            t.pop("pcHotkey", None)     # it would clash with the original's, or surprise you
            for k in ACTION_KEYS:
                walk_actions(t.get(k), fix)
    current["profiles"] += incoming
    return current


def restore(config: ConfigStore, icons: IconStore, data: bytes, mode: str) -> dict:
    """mode "replace" = the whole deck; "add" = only its profiles, next to the current ones."""
    cfg, images = read_backup(data)
    describe(cfg, images)  # raises when damaged
    # Images are re-encoded on the way in, so their (content-based) names can change.
    new_names = {}
    for name, raw in images.items():
        try:
            new_names[name] = icons.put(raw, background=name.endswith(".jpg"))
        except IconError:
            pass
    for t in _tiles(cfg["profiles"]):
        for k in ICON_KEYS:
            if isinstance(t.get(k), str) and t[k][4:] in new_names and t[k].startswith("img:"):
                t[k] = "img:" + new_names[t[k][4:]]
    back = _background(cfg)
    if str(back.get("image"))[4:] in new_names:
        back["image"] = "img:" + new_names[back["image"][4:]]
    try:
        if mode == "add":
            cfg = merge_profiles({k: v for k, v in config.get().items() if k != "server"}, cfg["profiles"])
        return config.save_from_client(cfg, None, force=True)
    except (KeyError, TypeError, AttributeError) as e:
        raise ConfigError("the deck in this backup is damaged") from e
