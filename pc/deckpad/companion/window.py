"""Opens the companion as a window of its own, and files with their default program."""
from __future__ import annotations

import logging
import os
import subprocess
import sys
import webbrowser
from pathlib import Path

log = logging.getLogger(__name__)


def open_in_os(path: str) -> None:
    if sys.platform == "win32":
        os.startfile(path)
    else:
        subprocess.Popen(["open" if sys.platform == "darwin" else "xdg-open", path])


def _edge() -> str | None:
    for base in ("ProgramFiles(x86)", "ProgramFiles", "LOCALAPPDATA"):
        root = os.environ.get(base)
        if root:
            exe = Path(root) / "Microsoft" / "Edge" / "Application" / "msedge.exe"
            if exe.is_file():
                return str(exe)
    return None


def open_window(url: str) -> None:
    """Edge ships with Windows and can show a page without tabs and address bar. Anywhere else,
    or without Edge, the default browser opens a normal tab."""
    edge = _edge() if sys.platform == "win32" else None
    if edge:
        try:
            subprocess.Popen([edge, f"--app={url}", "--window-size=1320,860"], close_fds=True)
            return
        except OSError as e:
            log.warning("Could not open Edge: %s", e)
    webbrowser.open(url)
