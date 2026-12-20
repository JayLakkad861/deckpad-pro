"""Where DeckPad keeps its files (config, paired devices, TLS keys, logs)."""
from __future__ import annotations

import os
import sys
from pathlib import Path

APP_NAME = "DeckPadPro"


def default_data_dir() -> Path:
    if sys.platform == "win32":
        base = Path(os.environ.get("APPDATA", Path.home() / "AppData" / "Roaming"))
    elif sys.platform == "darwin":
        base = Path.home() / "Library" / "Application Support"
    else:
        base = Path(os.environ.get("XDG_CONFIG_HOME", Path.home() / ".config"))
    return base / APP_NAME


class Paths:
    def __init__(self, root: Path):
        self.root = Path(root)
        self.config = self.root / "config.json"
        self.devices = self.root / "devices.json"
        self.tls_dir = self.root / "tls"
        self.cert = self.tls_dir / "cert.pem"
        self.key = self.tls_dir / "key.pem"
        self.logs = self.root / "logs"
        self.pairing_page = self.root / "pairing.html"
        self.icons = self.root / "icons"
        self.library = self.root / "library"      # found apps, their icons, favorites and pinned folders
        self.states = self.root / "states.json"
        self.plugins = self.root / "plugins"
        self.plugin_state = self.root / "plugins.json"

    def ensure(self) -> "Paths":
        for d in (self.root, self.tls_dir, self.logs, self.icons, self.plugins):
            d.mkdir(parents=True, exist_ok=True)
        return self


def bundled_apk() -> Path | None:
    """The phone app that came with this DeckPad: next to the packaged program, or in dist/ of the source."""
    root = Path(__file__).resolve().parents[2]
    found = sorted([*(root / "phone").glob("*.apk"), *(root.parent / "dist").glob("DeckPadPro-*.apk")],
                   key=lambda p: p.stat().st_mtime)
    return found[-1] if found else None
