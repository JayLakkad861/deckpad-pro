"""Keeps `adb reverse tcp:PORT tcp:PORT` applied to every phone plugged in over USB.

With the reverse tunnel, the phone connects to its own 127.0.0.1:PORT and adb carries
the traffic over the cable to this PC. The watcher re-applies it whenever the phone is
re-plugged, the adb server restarts, or the PC wakes from sleep.
"""
from __future__ import annotations

import logging
import os
import shutil
import subprocess
import sys
import threading
from pathlib import Path

log = logging.getLogger(__name__)

# The first command after a restart also starts adb's background service, which can take several seconds.
# Cutting that off kills the service too, and the next try would start from zero again.
ADB_TIMEOUT = 60.0
_NO_WINDOW = 0x08000000 if sys.platform == "win32" else 0  # CREATE_NO_WINDOW


def find_adb(configured: str = "") -> str | None:
    candidates = []
    if configured:
        candidates.append(configured)
    found = shutil.which("adb")
    if found:
        candidates.append(found)
    for env in ("ANDROID_HOME", "ANDROID_SDK_ROOT"):
        if os.environ.get(env):
            candidates.append(str(Path(os.environ[env]) / "platform-tools" / "adb"))
    if sys.platform == "win32":
        local = os.environ.get("LOCALAPPDATA", "")
        candidates += [
            str(Path(local) / "Android" / "Sdk" / "platform-tools" / "adb.exe"),
            r"C:\platform-tools\adb.exe",
            r"C:\platform-tools\platform-tools\adb.exe",      # "Extract all" makes a folder in a folder
            r"C:\Android\platform-tools\adb.exe",
        ]
    for c in candidates:
        p = Path(c)
        for variant in (p, p.with_suffix(".exe"), p / "adb.exe", p / "adb"):     # a folder is fine too
            if variant.is_file():
                return str(variant)
    return None


class AdbReverseWatcher:
    def __init__(self, port: int, adb_path: str = "", interval: float = 3.0):
        self.port = port
        self.interval = interval
        self.adb_path = adb_path
        self.adb = find_adb(adb_path)
        self._stop = threading.Event()
        self._thread: threading.Thread | None = None
        self.devices: list[str] = []
        self.status = "adb not found" if not self.adb else "waiting for phone"

    def start(self) -> None:
        if not self.adb:
            log.warning("adb not found: USB needs Android platform-tools in C:\\platform-tools, "
                        "or the path to adb in Settings. Still looking.")
        else:
            log.info("Using adb at %s", self.adb)
        self._thread = threading.Thread(target=self._loop, name="adb-reverse", daemon=True)
        self._thread.start()

    def stop(self) -> None:
        self._stop.set()

    def _run(self, *args: str, timeout: float = ADB_TIMEOUT) -> str:
        res = subprocess.run(
            [self.adb, *args],
            capture_output=True, text=True, timeout=timeout, creationflags=_NO_WINDOW,
        )
        return res.stdout + res.stderr

    def install(self, apk: Path) -> str:
        """Installs or updates the phone app on the plugged-in phone. Returns "" or what went wrong."""
        if not self.adb:
            return "adb was not found. Extract Android platform-tools to C:\\platform-tools, then try again in a few seconds"
        if len(self.devices) != 1:
            return "Plug in one phone with USB debugging on" if not self.devices else "Unplug all phones but one"
        try:
            out = self._run("-s", self.devices[0], "install", "-r", str(apk), timeout=180)
        except subprocess.TimeoutExpired:
            return "The phone didn't answer. Unlock it, allow the installation and try again"
        log.info("adb install: %s", out.strip()[-300:])
        if "Success" in out:
            return ""
        if "UPDATE_INCOMPATIBLE" in out:
            return "The DeckPad on the phone was built with another key. Uninstall it there, then try again and pair anew"
        if "VERSION_DOWNGRADE" in out:
            return "The phone already has a newer version"
        if "USER_RESTRICTED" in out:
            return "The phone refused. Switch on 'Install via USB' in its Developer options"
        return f"The phone refused: {out.strip()[-200:]}"

    def _loop(self) -> None:
        while not self._stop.is_set():
            try:
                self.tick()
            except subprocess.TimeoutExpired:
                self._failed("adb doesn't answer. Unplug the phone and plug it in again, or restart the PC")
            except (subprocess.SubprocessError, OSError) as e:
                self._failed(f"adb error: {e}")
            self._stop.wait(self.interval)

    def _failed(self, status: str) -> None:
        if status != self.status:       # once, not every few seconds
            log.warning("%s", status)
        self.status = status
        self.devices = []

    def tick(self) -> None:
        if not self.adb:
            self.adb = find_adb(self.adb_path)
            if not self.adb:
                return
            log.info("Found adb at %s", self.adb)
            self.status = "waiting for phone"
        out = self._run("devices")
        serials = [ln.split("\t")[0] for ln in out.splitlines() if ln.endswith("\tdevice")]
        unauthorized = [ln.split("\t")[0] for ln in out.splitlines() if ln.endswith("\tunauthorized")]
        if unauthorized and not serials:
            self.status = "phone connected but USB debugging not allowed yet (check the phone)"
        rule = f"tcp:{self.port}"
        for serial in serials:
            current = self._run("-s", serial, "reverse", "--list")
            if rule not in current:
                result = self._run("-s", serial, "reverse", rule, rule)
                log.info("adb reverse %s on %s: %s", rule, serial, result.strip() or "ok")
        if serials != self.devices:
            log.info("USB phones: %s", ", ".join(serials) or "none")
        self.devices = serials
        if serials:
            self.status = f"USB tunnel active ({len(serials)} phone{'s' if len(serials) > 1 else ''})"
        elif not unauthorized:
            self.status = "waiting for phone"
