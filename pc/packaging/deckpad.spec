# PyInstaller recipe, normally run by packaging/build.py
import sys
from pathlib import Path
from PyInstaller.utils.hooks import collect_submodules

PC = Path(SPECPATH).parent
PKG = PC / "deckpad"
BUILD = PC / "packaging" / "build"

# Plugins are loaded from source and may import anything from Python's standard library, so all of
# it is included, not only what DeckPad uses itself.
SKIP = {"antigravity", "this", "idlelib", "tkinter", "turtle", "turtledemo", "test", "lib2to3", "ensurepip", "venv",
        "pydoc_data", "curses", "distutils", "msilib",
        "ossaudiodev", "syslog", "spwd", "nis", "crypt", "grp", "pwd", "pty", "tty", "termios", "fcntl", "resource",
        "readline", "posix"}
hidden = [m for m in sys.stdlib_module_names if m not in SKIP and not m.startswith("_")]
for m in ("asyncio", "collections", "concurrent", "ctypes", "email", "encodings", "html", "http", "importlib",
          "json", "logging", "multiprocessing", "sqlite3", "unittest", "urllib", "wsgiref", "xml", "xmlrpc", "zoneinfo"):
    hidden += collect_submodules(m, filter=lambda n: ".test" not in n)
hidden += collect_submodules("deckpad") + collect_submodules("aiohttp") + ["pystray._win32", "comtypes.stream"]

datas = [(str(PKG / "companion" / "web"), "deckpad/companion/web"),
         (str(PKG / "plugins" / "bundled" / "*.py"), "deckpad/plugins/bundled"),
         (str(BUILD / "licenses"), "licenses")]
if (PKG / "update_channel.json").is_file():
    datas.append((str(PKG / "update_channel.json"), "deckpad"))
for apk in sorted((PC.parent / "dist").glob("DeckPadPro-*.apk"))[-1:]:
    datas.append((str(apk), "phone"))

a = Analysis([str(PC / "deckpad_tray.pyw")], pathex=[str(PC)], datas=datas, hiddenimports=hidden,
             excludes=["tkinter", "idlelib", "turtle", "turtledemo", "test", "lib2to3", "ensurepip", "venv"] + ["pytest", "PIL.ImageTk", "numpy"], noarchive=False)
exe = EXE(PYZ(a.pure), a.scripts, [], exclude_binaries=True, name="DeckPadPro", console=False, upx=False,
          icon=str(BUILD / "deckpad.ico"), version=str(BUILD / "version.txt"))
COLLECT(exe, a.binaries, a.datas, name="DeckPadPro", upx=False)
