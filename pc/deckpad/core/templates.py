"""The starter decks offered by the phone's first-run setup and by "New profile".

They use only actions that work on any Windows PC. Whoever adds one gives every page and tile a new id, so a starter
deck can be added more than once.
"""
from __future__ import annotations

SLATE, TEAL, BLUE, VIOLET, RED, GREEN, AMBER = (
    "#37474F", "#00695C", "#1557A0", "#5E35B1", "#B3261E", "#2E6B34", "#8A4B00")


def _keys(*keys: str) -> dict:
    return {"type": "hotkey", "keys": list(keys)}


def _web(url: str) -> dict:
    return {"type": "open_url", "url": url}


def _media(op: str) -> dict:
    return {"type": "media", "op": op}


def _tile(label: str, icon: str, bg: str, action: dict, **more) -> dict:
    return {"label": label, "icon": f"mi:{icon}", "bg": bg, "fg": "#FFFFFF", "action": action, **more}


def _live(label: str, kind: str, metric: str, warn=None, crit=None, **more) -> dict:
    widget = {"type": kind, "metric": metric}
    if warn is not None:
        widget |= {"warn": warn, "crit": crit}
    return {"label": label, "icon": "", "widget": widget, **more}


def _page(pid: str, name: str, rows: int, cols: int, *tiles, folder: bool = False) -> dict:
    """Puts the tiles into the cells one after the other; None leaves a cell empty."""
    placed, taken, cell = [], set(), 0
    for n, tile in enumerate(tiles):
        while divmod(cell, cols) in taken:
            cell += 1
        row, col = divmod(cell, cols)
        wide = (tile or {}).get("colSpan", 1)
        taken |= {(row, col + i) for i in range(wide)}
        if tile:
            placed.append({"id": f"{pid}_{n}", "row": row, "col": col, "rowSpan": 1, "colSpan": 1, **tile})
    page = {"id": pid, "name": name, "rows": rows, "cols": cols, "tiles": placed}
    if folder:
        page["folder"] = True
    return page


def _play():
    return _tile("Play/Pause", "play_arrow", SLATE, _media("play_pause"))


def _previous():
    return _tile("Previous", "skip_previous", SLATE, _media("prev"))


def _next():
    return _tile("Next", "skip_next", SLATE, _media("next"))


def _quieter():
    return _tile("Quieter", "volume_down", TEAL, {"type": "volume", "op": "down", "step": 5})


def _louder():
    return _tile("Louder", "volume_up", TEAL, {"type": "volume", "op": "up", "step": 5})


def _sound():
    return _tile("Sound on", "volume_up", TEAL, {"type": "toggle", "sense": "mute"},
                 onLabel="Muted", onIcon="mi:volume_off", onBg=RED)


def _mic():
    return _tile("Mic on", "mic", GREEN, {"type": "toggle", "sense": "mic_mute"},
                 onLabel="Mic off", onIcon="mi:mic_off", onBg=RED)


def _lock():
    return _tile("Lock PC", "lock", SLATE, {"type": "system", "op": "lock"})


def _screenshot():
    return _tile("Screenshot", "screenshot", VIOLET, _keys("win", "shift", "s"))


def _task_manager():
    return _tile("Task Manager", "speed", AMBER, _keys("ctrl", "shift", "esc"))


def templates() -> list[dict]:
    """Each one: id, name, icon, about (one line), an optional note and the pages of the profile it makes."""
    return [
        {"id": "gaming", "name": "Gaming", "icon": "games", "about": "Sound, mic, clips and how hard the PC works", "pages": [
            _page("main", "Main", 3, 5,
                  _mic(), _sound(), _quieter(), _louder(),
                  _tile("Game Bar", "games", VIOLET, _keys("win", "g")),
                  _tile("Save last 30 s", "movie", RED, _keys("win", "alt", "g")),
                  _tile("Record", "videocam", RED, _keys("win", "alt", "r")),
                  _tile("Screenshot", "photo_camera", VIOLET, _keys("win", "alt", "printscreen")),
                  _tile("Steam", "apps", BLUE, _web("steam://open/games")),
                  _tile("Full screen", "fullscreen", SLATE, _keys("alt", "enter")),
                  _live("CPU", "gauge", "cpu.usage", 70, 90), _live("GPU", "gauge", "gpu.usage", 85, 98),
                  _live("GPU temp", "gauge", "gpu.temp", 75, 85), _live("RAM", "gauge", "ram.usage", 75, 90),
                  _task_manager()),
        ]},
        {"id": "streaming", "name": "Streaming", "icon": "live_tv", "about": "Scenes, mic and music while you are live",
         "note": "Set the same shortcuts in your streaming program once: Ctrl+Shift+F1 to F3, F11 and F12.", "pages": [
            _page("main", "Live", 3, 5,
                  _tile("Scene 1", "live_tv", BLUE, _keys("ctrl", "shift", "f1")),
                  _tile("Scene 2", "videocam", BLUE, _keys("ctrl", "shift", "f2")),
                  _tile("Scene 3", "computer", BLUE, _keys("ctrl", "shift", "f3")),
                  _tile("Go live", "cast", RED, _keys("ctrl", "shift", "f11"), confirm=True),
                  _tile("Record", "movie", RED, _keys("ctrl", "shift", "f12")),
                  _mic(), _sound(), _quieter(), _louder(), _play(),
                  _tile("Twitch", "chat", VIOLET, _web("https://dashboard.twitch.tv")),
                  _tile("YouTube Studio", "public", RED, _web("https://studio.youtube.com")),
                  _live("CPU", "gauge", "cpu.usage", 70, 90), _live("Upload", "graph", "net.up", colSpan=2)),
        ]},
        {"id": "productivity", "name": "Productivity", "icon": "calendar", "about": "Mail, meetings, windows and everyday keys", "pages": [
            _page("main", "Main", 3, 5,
                  _tile("Mail", "email", BLUE, _web("https://mail.google.com")),
                  _tile("Calendar", "calendar", BLUE, _web("https://calendar.google.com")),
                  _tile("Documents", "folder", AMBER, {"type": "open_path", "path": "%USERPROFILE%\\Documents"}),
                  _tile("Downloads", "download", AMBER, {"type": "open_path", "path": "%USERPROFILE%\\Downloads"}),
                  _tile("Calculator", "apps", SLATE, {"type": "launch", "path": "calc.exe"}),
                  _tile("Copy", "copy", SLATE, _keys("ctrl", "c")), _tile("Paste", "paste", SLATE, _keys("ctrl", "v")),
                  _tile("Undo", "undo", SLATE, _keys("ctrl", "z")), _screenshot(),
                  _tile("Show desktop", "desktop", VIOLET, _keys("win", "d")),
                  _mic(), _sound(), _quieter(), _louder(), _lock()),
        ]},
        {"id": "developer", "name": "Developer", "icon": "code", "about": "Terminal, build and debug keys, Git hosting", "pages": [
            _page("main", "Main", 3, 5,
                  _tile("VS Code", "code", BLUE, _web("vscode:")),
                  _tile("Terminal", "terminal", SLATE, {"type": "launch", "path": "powershell.exe"}),
                  _tile("GitHub", "public", SLATE, _web("https://github.com")),
                  _tile("Local site", "link", TEAL, _web("http://localhost:3000")),
                  _tile("Browser tools", "bug", AMBER, _keys("f12")),
                  _tile("Run", "play_arrow", GREEN, _keys("f5")), _tile("Stop", "stop", RED, _keys("shift", "f5")),
                  _tile("Build", "build", AMBER, _keys("ctrl", "shift", "b")),
                  _tile("Save", "save", BLUE, _keys("ctrl", "s")),
                  _tile("Find in files", "search", VIOLET, _keys("ctrl", "shift", "f")),
                  _live("CPU", "gauge", "cpu.usage", 70, 90), _live("RAM", "gauge", "ram.usage", 75, 90),
                  _play(), _screenshot(), _task_manager()),
        ]},
        {"id": "minimal", "name": "Minimal", "icon": "grid_view", "about": "Eight large buttons for music and sound", "pages": [
            _page("main", "Main", 2, 4, _previous(), _play(), _next(), _screenshot(),
                  _quieter(), _louder(), _sound(), _lock()),
        ]},
    ]
