"""Double-click (or autostart) launcher: runs DeckPad Pro without a console window."""
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

if getattr(sys, "frozen", False) and sys.platform == "win32":
    import ctypes
    import os
    # Programs that DeckPad starts must look for their own files, not for the ones packed with DeckPad.
    ctypes.windll.kernel32.SetDllDirectoryW(None)
    os.environ["PYINSTALLER_RESET_ENVIRONMENT"] = "1"

from deckpad.__main__ import main  # noqa: E402

main()
