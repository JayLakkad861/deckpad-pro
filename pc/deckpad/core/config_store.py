"""Loads, validates and saves config.json, and notices when you edit it by hand."""
from __future__ import annotations

import copy
import json
import logging
import os
import threading
from pathlib import Path
from typing import Callable

from .defaults import (
    BACKDROPS, CARD_TYPES, SCHEMA_VERSION, THEME_MODES, TILE_STYLES, WIDGET_TYPES, default_config, default_deck,
    default_theme,
)

log = logging.getLogger(__name__)


class ConfigError(Exception):
    pass


class ConflictError(ConfigError):
    """The config was changed elsewhere since the editor loaded it."""


def validate(cfg: dict) -> list[str]:
    """Returns a list of problems; an empty list means the config is usable."""
    errors: list[str] = []
    if not isinstance(cfg, dict):
        return ["config must be a JSON object"]
    profiles = cfg.get("profiles")
    if not isinstance(profiles, list) or not profiles:
        return ["'profiles' must be a non-empty list"]
    seen_tiles: set[str] = set()
    profile_ids = set()
    for p in profiles:
        pid = p.get("id")
        if not isinstance(pid, str) or not pid:
            errors.append("every profile needs a string 'id'")
            continue
        if pid in profile_ids:
            errors.append(f"profile id '{pid}' is used twice")
        profile_ids.add(pid)
        apps = p.get("apps")
        if apps is not None and not (isinstance(apps, list) and all(isinstance(a, str) for a in apps)):
            errors.append(f"profile '{pid}': 'apps' must be a list of exe names like \"obs64.exe\"")
        pages = p.get("pages")
        if not isinstance(pages, list) or not pages:
            errors.append(f"profile '{pid}': 'pages' must be a non-empty list")
            continue
        for pg in pages:
            pgid = pg.get("id", "?")
            rows, cols = pg.get("rows"), pg.get("cols")
            if not (isinstance(rows, int) and isinstance(cols, int) and 1 <= rows <= 12 and 1 <= cols <= 12):
                errors.append(f"page '{pgid}': rows and cols must be integers 1..12")
                continue
            if "folder" in pg and not isinstance(pg["folder"], bool):
                errors.append(f"page '{pgid}': 'folder' must be true or false")
            for t in pg.get("tiles", []):
                tid = t.get("id")
                if not isinstance(tid, str) or not tid:
                    errors.append(f"page '{pgid}': every tile needs a string 'id'")
                    continue
                if tid in seen_tiles:
                    errors.append(f"tile id '{tid}' is used twice (ids must be unique)")
                seen_tiles.add(tid)
                r, c = t.get("row"), t.get("col")
                rs, cs = t.get("rowSpan", 1), t.get("colSpan", 1)
                if not all(isinstance(v, int) for v in (r, c, rs, cs)):
                    errors.append(f"tile '{tid}': row/col/rowSpan/colSpan must be integers")
                    continue
                if r < 0 or c < 0 or rs < 1 or cs < 1 or r + rs > rows or c + cs > cols:
                    errors.append(f"tile '{tid}' does not fit in the {rows}x{cols} grid")
                if "confirm" in t and not isinstance(t["confirm"], bool):
                    errors.append(f"tile '{tid}': 'confirm' must be true or false")
                if t.get("style", "") not in ("", *TILE_STYLES):
                    errors.append(f"tile '{tid}': 'style' must be one of {', '.join(TILE_STYLES)}")
                if not _number(t.get("radius", -1), -1, 64):
                    errors.append(f"tile '{tid}': 'radius' must be a number 0..64, or -1 for the deck's")
                for key in ("action", "holdAction", "doubleAction"):
                    a = t.get(key)
                    if a is not None and not (isinstance(a, dict) and isinstance(a.get("type"), str)):
                        errors.append(f"tile '{tid}': '{key}' must be an object with a 'type'")
                keys = t.get("pcHotkey")
                if keys is not None and not (isinstance(keys, list) and all(isinstance(k, str) for k in keys)):
                    errors.append(f"tile '{tid}': 'pcHotkey' must be a list of keys like [\"ctrl\", \"alt\", \"f1\"]")
                w = t.get("widget")
                if w is not None:
                    if not (isinstance(w, dict) and w.get("type") in WIDGET_TYPES
                            and isinstance(w.get("metric"), str) and w["metric"]):
                        errors.append(f"tile '{tid}': 'widget' needs a type ({', '.join(WIDGET_TYPES)}) "
                                      "and a metric")
                    else:
                        for k in ("max", "warn", "crit"):
                            v = w.get(k)
                            if v is not None and (isinstance(v, bool) or not isinstance(v, (int, float))):
                                errors.append(f"tile '{tid}': widget.{k} must be a number")
    if cfg.get("activeProfile") not in profile_ids:
        errors.append("'activeProfile' must name one of the profiles")
    errors += _validate_deck(cfg.get("deck"))
    return errors


def _number(v, lo, hi) -> bool:
    return not isinstance(v, bool) and isinstance(v, (int, float)) and lo <= v <= hi


_DECK_RANGES = {
    "tileRadius": (0, 64), "tileSpacing": (0, 48), "pagePadding": (0, 64),
    "iconScale": (0.05, 0.9), "labelScale": (0.04, 0.4), "tileAspect": (0.0, 4.0),
}


def _validate_deck(deck) -> list[str]:
    if deck is None:
        return []
    if not isinstance(deck, dict):
        return ["'deck' must be an object"]
    errors = []
    for key, (lo, hi) in _DECK_RANGES.items():
        v = deck.get(key)
        if v is not None and (isinstance(v, bool) or not isinstance(v, (int, float)) or not lo <= v <= hi):
            errors.append(f"deck.{key} must be a number {lo}..{hi}")
    theme = deck.get("theme")
    if theme is not None:
        if not isinstance(theme, dict) or theme.get("mode") not in THEME_MODES:
            errors.append(f"deck.theme.mode must be one of {', '.join(THEME_MODES)}")
        elif not isinstance(theme.get("accent", ""), str):
            errors.append("deck.theme.accent must be text")
    if deck.get("tileStyle", "flat") not in TILE_STYLES:
        errors.append(f"deck.tileStyle must be one of {', '.join(TILE_STYLES)}")
    for key in ("glow", "ripple"):
        if not isinstance(deck.get(key, False), bool):
            errors.append(f"deck.{key} must be true or false")
    back = deck.get("backdrop")
    if back is not None:
        if not isinstance(back, dict) or back.get("type") not in BACKDROPS:
            errors.append(f"deck.backdrop.type must be one of {', '.join(BACKDROPS)}")
        elif not (_number(back.get("dim", 0), 0, 0.9)
                  and all(isinstance(back.get(k, ""), str) for k in ("color", "color2", "image"))):
            errors.append("deck.backdrop: color, color2 and image must be text, and dim a number 0..0.9")
    cards = deck.get("dashboard")
    if cards is not None:
        if not isinstance(cards, list) or len(cards) > 100:
            return errors + ["deck.dashboard must be a list of at most 100 cards"]
        for c in cards:
            if not (isinstance(c, dict) and c.get("type") in CARD_TYPES and isinstance(c.get("metric"), str)
                    and c["metric"]):
                errors.append(f"deck.dashboard: every card needs a metric and a type ({', '.join(CARD_TYPES)})")
            elif any(c.get(k) is not None and not _number(c[k], -1e18, 1e18) for k in ("warn", "crit")):
                errors.append(f"deck.dashboard: warn and crit of '{c['metric']}' must be numbers")
    return errors


def validate_server(s: dict) -> list[str]:
    """Checks the PC-only settings. Used when they are changed from the companion window."""
    errors = []

    def whole(key, lo, hi):
        v = s.get(key)
        if isinstance(v, bool) or not isinstance(v, int) or not lo <= v <= hi:
            errors.append(f"{key} must be a whole number {lo}..{hi}")

    whole("port", 1024, 65535)
    whole("vitals_interval_ms", 250, 10000)
    for key in ("lan_enabled", "adb_reverse", "phone_edit", "update_check"):
        if not isinstance(s.get(key), bool):
            errors.append(f"{key} must be true or false")
    for key in ("adb_path", "lhm_url"):
        if not isinstance(s.get(key), str):
            errors.append(f"{key} must be text")
    for key in ("browse_folders", "app_folders"):
        v = s.get(key)
        if not (isinstance(v, list) and len(v) <= 50 and all(isinstance(p, str) and p.strip() for p in v)):
            errors.append(f"{key} must be a list of folders")
    if isinstance(s.get("lhm_url"), str) and s["lhm_url"] and not s["lhm_url"].startswith(("http://", "https://")):
        errors.append("lhm_url must start with http://")
    return errors


def checked(raw: dict) -> dict:
    """A complete, valid config made from `raw`, or ConfigError. Whatever shape the data has: it can
    come from a hand edit, a phone or a backup file."""
    try:
        cfg = _merge_defaults(migrate(raw))
        errors = validate(cfg)
        cfg["revision"] = int(cfg["revision"])
    except (AttributeError, TypeError, ValueError, KeyError) as e:
        raise ConfigError(f"the config has the wrong structure ({e})") from e
    if errors:
        raise ConfigError("; ".join(errors[:10]))
    return cfg


def migrate(cfg: dict) -> dict:
    """Upgrades older config files. Schema 1 is the first, so nothing to do yet."""
    schema = cfg.get("schema", 1)
    if schema > SCHEMA_VERSION:
        raise ConfigError(f"config schema {schema} is newer than this app supports ({SCHEMA_VERSION})")
    cfg["schema"] = SCHEMA_VERSION
    return cfg


def _merge_defaults(cfg: dict) -> dict:
    """Fills in sections a hand-written config may leave out."""
    d = default_config()
    for section in ("server", "deck"):
        merged = dict(d[section])
        merged.update(cfg.get(section) or {})
        cfg[section] = merged
    deck = cfg["deck"]
    deck.pop("background", None)  # M1 field, replaced by the theme
    theme = dict(default_theme())
    if isinstance(deck.get("theme"), dict):
        theme.update(deck["theme"])
        custom = dict(default_theme()["custom"])
        custom.update(theme.get("custom") or {})
        theme["custom"] = custom
    deck["theme"] = theme
    if isinstance(deck.get("backdrop"), dict):
        deck["backdrop"] = {**d["deck"]["backdrop"], **deck["backdrop"]}
    cfg.setdefault("revision", 1)
    return cfg


# Added after 1.0. Phone apps from before that leave them out when they save.
_NEW_DECK_KEYS = ("tileStyle", "glow", "ripple", "backdrop", "dashboard")
_NEW_TILE_KEYS = ("style", "radius")


def _put_back(cfg: dict, current: dict) -> None:
    """Restores the settings an older phone app doesn't know, so using one loses nothing."""
    now, deck = current["deck"], cfg.get("deck")
    if isinstance(deck, dict):
        for k in _NEW_DECK_KEYS:
            if k not in deck and k in now:
                deck[k] = copy.deepcopy(now[k])
        if isinstance(deck.get("theme"), dict) and "accent" in now["theme"]:
            deck["theme"].setdefault("accent", now["theme"]["accent"])
    old = {t["id"]: t for p in current["profiles"] for pg in p["pages"] for t in pg.get("tiles", [])}
    for p in cfg.get("profiles") or []:
        for pg in p.get("pages") or []:
            for t in pg.get("tiles") or []:
                before = old.get(t.get("id"), {})
                for k in _NEW_TILE_KEYS:
                    if k not in t and k in before:
                        t[k] = before[k]


def is_untouched(cfg: dict) -> bool:
    """True while the deck is still the one DeckPad came with."""
    fresh, deck = default_config(), default_deck()
    return cfg["profiles"] == fresh["profiles"] and all(cfg["deck"].get(k, v) == v for k, v in deck.items())


class ConfigStore:
    def __init__(self, path: Path):
        self.path = Path(path)
        self._lock = threading.RLock()
        self._config: dict | None = None
        self._mtime: float = 0.0
        self._tiles: dict[str, dict] = {}
        self.on_change: Callable[[], None] | None = None   # called with every new config; must not block

    # ---- reading -------------------------------------------------------------
    def load(self) -> dict:
        with self._lock:
            if not self.path.exists():
                log.info("No config found, writing defaults to %s", self.path)
                self._set(default_config())
                self._write()
                return self.get()
            self._mtime = self.path.stat().st_mtime
            cfg = self._read_file()
            self._set(cfg)
            return self.get()

    def _read_file(self) -> dict:
        try:
            raw = json.loads(self.path.read_text(encoding="utf-8"))
        except (ValueError, RecursionError) as e:
            raise ConfigError(f"config.json is not valid JSON: {e}") from e
        return checked(raw)

    def get(self) -> dict:
        with self._lock:
            return copy.deepcopy(self._config)

    @property
    def revision(self) -> int:
        with self._lock:
            return int(self._config["revision"])

    def find_tile(self, tile_id: str) -> dict | None:
        with self._lock:
            t = self._tiles.get(tile_id)
            return copy.deepcopy(t) if t else None

    def server_settings(self) -> dict:
        with self._lock:
            return dict(self._config["server"])

    # ---- writing -------------------------------------------------------------
    def save(self, cfg: dict) -> dict:
        cfg = checked(copy.deepcopy(cfg))
        with self._lock:
            cfg["revision"] = self.revision + 1 if self._config else 1
            self._set(cfg)
            self._write()
            return self.get()

    def save_from_client(self, client_cfg: dict, base_revision, force: bool = False) -> dict:
        """Saves a config edited on the phone. The phone never sees the PC-only "server"
        section, so the current one is kept. Refuses (ConflictError) when the config changed
        since the phone loaded it, unless force is set."""
        if not isinstance(client_cfg, dict):
            raise ConfigError("config must be a JSON object")
        with self._lock:
            if not force and base_revision != self.revision:
                raise ConflictError(f"config changed on the PC (now revision {self.revision})")
            cfg = copy.deepcopy(client_cfg)
            cfg["server"] = self.server_settings()
            try:
                _put_back(cfg, self._config)
            except (AttributeError, TypeError) as e:
                raise ConfigError(f"the config has the wrong structure ({e})") from e
            return self.save(cfg)

    def save_server_settings(self, values: dict) -> dict:
        """Changes the PC-only settings. The revision stays the same: phones never see them."""
        with self._lock:
            merged = self.server_settings()
            merged.update({k: v for k, v in values.items() if k in merged})
            errors = validate_server(merged)
            if errors:
                raise ConfigError("; ".join(errors))
            self._config["server"] = merged
            self._write()
            return dict(merged)

    def reload_if_changed(self) -> bool:
        """Picks up hand edits. Returns True when a new config was loaded."""
        with self._lock:
            try:
                mtime = self.path.stat().st_mtime
            except FileNotFoundError:
                return False
            if mtime == self._mtime:
                return False
            self._mtime = mtime
            try:
                cfg = self._read_file()
            except ConfigError as e:
                log.error("Ignoring edited config.json (keeping the previous one): %s", e)
                return False
            old_rev = self.revision
            cfg["revision"] = max(int(cfg.get("revision", 0)), old_rev + 1)
            self._set(cfg)
            log.info("config.json changed on disk, now at revision %d", cfg["revision"])
            return True

    def _set(self, cfg: dict) -> None:
        self._config = cfg
        tiles = {}
        for p in cfg["profiles"]:
            for pg in p["pages"]:
                for t in pg.get("tiles", []):
                    tiles[t["id"]] = t
        self._tiles = tiles
        if self.on_change:
            self.on_change()

    def _write(self) -> None:
        tmp = self.path.with_suffix(".json.tmp")
        tmp.write_text(json.dumps(self._config, indent=2, ensure_ascii=False), encoding="utf-8")
        os.replace(tmp, self.path)
        self._mtime = self.path.stat().st_mtime
