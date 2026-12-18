"""python -m deckpad [--no-tray] [--dry-run] [--pair] [--port N] [--data-dir DIR] [-v]"""
from __future__ import annotations

import argparse
from pathlib import Path

from .core.paths import default_data_dir


def main() -> None:
    p = argparse.ArgumentParser(prog="deckpad", description="DeckPad Pro PC companion")
    p.add_argument("--data-dir", type=Path, default=default_data_dir(),
                   help="where config.json, paired devices and keys live (default: %%APPDATA%%\\DeckPadPro)")
    p.add_argument("--port", type=int, default=None, help="override server.port from config.json")
    p.add_argument("--dry-run", action="store_true", help="log actions instead of performing them")
    p.add_argument("--no-tray", action="store_true", help="run in the console without a tray icon")
    p.add_argument("--pair", action="store_true", help="open the pairing page on start")
    p.add_argument("--no-browser", action="store_true",
                   help="do not open the pairing page in the browser (the code is still logged)")
    p.add_argument("--quit", action="store_true", help="close the DeckPad that is running and exit")
    p.add_argument("-v", "--verbose", action="store_true", help="debug logging")
    a = p.parse_args()

    from .app import run
    run(a.data_dir, a.dry_run, a.port, a.verbose, a.no_tray, a.pair, open_browser=not a.no_browser,
        quit_running=a.quit)


if __name__ == "__main__":
    main()
