"""The config a fresh install starts with. Edit config.json to change your deck."""
from __future__ import annotations

SCHEMA_VERSION = 1


def _t(tid, row, col, label, icon, bg, action, hold=None, row_span=1, col_span=1):
    tile = {
        "id": tid,
        "row": row,
        "col": col,
        "rowSpan": row_span,
        "colSpan": col_span,
        "label": label,
        "icon": icon,
        "bg": bg,
        "fg": "#FFFFFF",
        "action": action,
    }
    if hold:
        tile["holdAction"] = hold
    return tile


WIDGET_TYPES = ("gauge", "bar", "graph", "value")


def _w(tid, row, col, wtype, metric, label="", col_span=1, warn=None, crit=None, action=None):
    """A live-data tile. The phone draws the widget instead of the icon."""
    widget = {"type": wtype, "metric": metric}
    if warn is not None:
        widget["warn"] = warn
    if crit is not None:
        widget["crit"] = crit
    tile = {"id": tid, "row": row, "col": col, "rowSpan": 1, "colSpan": col_span, "label": label,
            "icon": "", "widget": widget}
    if action:
        tile["action"] = action
    return tile


def vitals_tiles(prefix: str = "v_") -> list[dict]:
    """The ready-made Vitals page (the phone's editor builds the same one with "+ Vitals page")."""
    taskmgr = {"type": "hotkey", "keys": ["ctrl", "shift", "esc"]}
    return [
        _w(prefix + "cpu", 0, 0, "gauge", "cpu.usage", "CPU", warn=70, crit=90, action=taskmgr),
        _w(prefix + "gpu", 0, 1, "gauge", "gpu.usage", "GPU", warn=70, crit=90),
        _w(prefix + "ram", 0, 2, "gauge", "ram.usage", "RAM", warn=75, crit=90),
        _w(prefix + "gputemp", 0, 3, "gauge", "gpu.temp", "GPU temp", warn=75, crit=85),
        _w(prefix + "cpuhist", 1, 0, "graph", "cpu.usage", "CPU history", col_span=2),
        _w(prefix + "down", 1, 2, "graph", "net.down", "Download", col_span=2),
        _w(prefix + "cputemp", 2, 0, "value", "cpu.temp", "CPU temp", warn=80, crit=90),
        _w(prefix + "gpupower", 2, 1, "value", "gpu.power", "GPU power"),
        _w(prefix + "diskc", 2, 2, "bar", "disk.C.usage", "Drive C:", warn=85, crit=95),
        _w(prefix + "up", 2, 3, "value", "uptime", "Uptime"),
    ]


THEME_MODES = ("dark", "amoled", "light", "dynamic", "custom")
TILE_STYLES = ("flat", "glass", "neumorphic", "outlined")
BACKDROPS = ("theme", "solid", "gradient", "image", "animated")
CARD_TYPES = ("ring", "gauge", "line", "bar", "value")


def default_theme() -> dict:
    return {
        "mode": "amoled",
        "accent": "",            # "" = the theme's own; blue, mint, violet, coral, amber, or "#RRGGBB"
        # Used when mode == "custom". Edit with the theme editor on the phone.
        "custom": {"background": "#0B1020", "tile": "#1C2541", "text": "#FFFFFF", "accent": "#5BC0BE"},
    }


def default_deck() -> dict:
    """Deck-wide look and feel. Every value can be changed from the phone's Style panel."""
    return {
        "haptics": True,
        "clickSound": False,
        "keepScreenOn": True,
        "fireOnDown": False,     # trigger on touch-down instead of on release
        "tileRadius": 16,        # dp
        "tileSpacing": 8,        # dp between tiles
        "pagePadding": 8,        # dp around the grid
        "iconScale": 0.40,       # icon size as a fraction of the tile's short side
        "labelScale": 0.13,      # label size as a fraction of the tile's short side
        "tileAspect": 0.0,       # 0 = tiles stretch to fill; e.g. 1.0 = square tiles
        "showLabels": True,
        "tileStyle": "flat",     # flat | glass | neumorphic | outlined
        "glow": False,           # a soft light around tiles that are switched on
        "ripple": False,         # a wave from the finger while pressing
        # Behind the tiles. type: theme | solid | gradient | image | animated. "dim" darkens a picture (0..0.9).
        "backdrop": {"type": "theme", "color": "", "color2": "", "image": "", "dim": 0.35},
        "dashboard": [],         # cards on the phone's Dashboard, in order; [] = chosen automatically
        "theme": default_theme(),
    }


def default_config() -> dict:
    media = "#37474F"
    vol = "#00695C"
    web = "#1565C0"
    app = "#6A1B9A"
    sysc = "#BF360C"
    main_tiles = [
        _t("prev", 0, 0, "Prev", "⏮", media, {"type": "media", "op": "prev"}),
        _t("play", 0, 1, "Play/Pause", "⏯", media, {"type": "media", "op": "play_pause"},
           hold={"type": "media", "op": "stop"}),
        _t("next", 0, 2, "Next", "⏭", media, {"type": "media", "op": "next"}),
        _t("vol_down", 0, 3, "Vol -", "🔉", vol, {"type": "volume", "op": "down", "step": 5}),
        _t("vol_up", 0, 4, "Vol +", "🔊", vol, {"type": "volume", "op": "up", "step": 5},
           hold={"type": "volume", "op": "set", "value": 100}),
        # Toggles that follow the PC's real mute state (also when muted with the keyboard).
        {**_t("mute", 1, 0, "Sound", "🔊", vol, {"type": "toggle", "sense": "mute"}),
         "onLabel": "Muted", "onIcon": "🔇", "onBg": "#B71C1C"},
        {**_t("mic", 1, 1, "Mic", "🎙", vol, {"type": "toggle", "sense": "mic_mute"}),
         "onLabel": "Mic off", "onIcon": "🚫", "onBg": "#B71C1C"},
        _t("google", 1, 2, "Google", "🌐", web, {"type": "open_url", "url": "https://www.google.com"}),
        _t("youtube", 1, 3, "YouTube", "📺", web, {"type": "open_url", "url": "https://www.youtube.com"}),
        _t("notepad", 1, 4, "Notepad", "📝", app, {"type": "launch", "path": "notepad.exe"}),
        _t("calc", 2, 0, "Calculator", "🧮", app, {"type": "launch", "path": "calc.exe"}),
        _t("downloads", 2, 1, "Downloads", "📁", app,
           {"type": "open_path", "path": "%USERPROFILE%\\Downloads"}),
        _t("taskmgr", 2, 2, "Task Mgr", "📊", sysc, {"type": "hotkey", "keys": ["ctrl", "shift", "esc"]}),
        _t("desktop", 2, 3, "Desktop", "🖥", sysc, {"type": "hotkey", "keys": ["win", "d"]}),
        _t("snip", 2, 4, "Snip", "✂️", sysc, {"type": "hotkey", "keys": ["win", "shift", "s"]}),
    ]
    web_tiles = [
        _t("github", 0, 0, "GitHub", "🐙", "#24292E", {"type": "open_url", "url": "https://github.com"},
           col_span=2),
        _t("gmail", 0, 2, "Gmail", "✉️", "#C62828", {"type": "open_url", "url": "https://mail.google.com"}),
        _t("settings", 1, 0, "Sound settings", "⚙️", "#455A64",
           {"type": "open_url", "url": "ms-settings:sound"}),
        _t("explorer", 1, 1, "This PC", "💻", "#455A64", {"type": "launch", "path": "explorer.exe"},
           row_span=1, col_span=2),
        _t("power", 0, 3, "Power", "⏻", "#37474F", {"type": "folder", "page": "power"}),
        _t("spotify", 1, 3, "Spotify", "🎧", "#1B5E20",
           {"type": "window", "op": "focus", "app": "spotify.exe", "launch": "spotify"},
           hold={"type": "window", "op": "minimize", "app": "spotify.exe"}),
    ]
    # A folder page: hidden from swiping, opened by the Power tile.
    power_tiles = [
        _t("lock", 0, 0, "Lock", "🔒", "#37474F", {"type": "system", "op": "lock"}),
        _t("screen_off", 0, 1, "Screen off", "🌙", "#37474F", {"type": "system", "op": "display_off"}),
        {**_t("sleep", 0, 2, "Sleep", "💤", "#37474F", {"type": "system", "op": "sleep"}), "confirm": True},
        {**_t("restart", 1, 0, "Restart", "🔄", "#E65100", {"type": "system", "op": "restart", "delay": 10}),
         "confirm": True},
        {**_t("shutdown", 1, 1, "Shut down", "⏻", "#B71C1C", {"type": "system", "op": "shutdown", "delay": 10}),
         "confirm": True, "holdAction": {"type": "system", "op": "cancel_shutdown"}},
        _t("power_back", 1, 2, "Back", "↩", "#263238", {"type": "back"}),
    ]
    return {
        "schema": SCHEMA_VERSION,
        "revision": 1,
        "server": {
            "port": 8765,
            # USB-only by default: the server listens on 127.0.0.1 and `adb reverse`
            # forwards the phone's 127.0.0.1:8765 to it. Set true to also accept Wi-Fi.
            "lan_enabled": False,
            "adb_reverse": True,
            "adb_path": "",
            "phone_edit": True,      # paired phones may change the deck (and so what its buttons run)
            # Folders a phone may look through when picking a file. Names only are sent, never contents.
            # "desktop", "documents", "downloads" and "program_files" are found wherever Windows keeps them.
            "browse_folders": ["desktop", "documents", "downloads", "program_files"],
            "app_folders": [],       # extra folders with portable programs for the app list
            "update_check": False,   # look for a new version once a day (only in builds that have an update source)
            # Live vitals: how often to measure while a phone shows a vitals tile (250-10000 ms),
            # and where LibreHardwareMonitor's web server is (for CPU temperature; "" = off).
            "vitals_interval_ms": 1000,
            "lhm_url": "http://127.0.0.1:8085/data.json",
        },
        "deck": default_deck(),
        "activeProfile": "default",
        "profiles": [
            {
                "id": "default",
                "name": "Default",
                "pages": [
                    {"id": "main", "name": "Main", "rows": 3, "cols": 5, "tiles": main_tiles},
                    {"id": "web", "name": "Web & apps", "rows": 2, "cols": 4, "tiles": web_tiles},
                    {"id": "vitals", "name": "Vitals", "rows": 3, "cols": 4, "tiles": vitals_tiles()},
                    {"id": "power", "name": "Power", "rows": 2, "cols": 3, "folder": True, "tiles": power_tiles},
                ],
            }
        ],
    }
