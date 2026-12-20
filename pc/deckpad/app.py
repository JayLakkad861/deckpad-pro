"""Wires everything together and owns the lifecycle."""
from __future__ import annotations

import asyncio
import logging
import sys
import threading
import webbrowser
from pathlib import Path

from .actions import ActionRunner
from .companion.server import CompanionServer
from .companion.window import open_window
from .core.config_store import ConfigError, ConfigStore
from .core.icons import IconStore
from .core.log import setup_logging
from .core.paths import Paths, bundled_apk
from .core.updates import UpdateError, Updater, installed_by_setup, run_setup
from .hotkeys import HotkeyManager
from .platform import get_platform
from .plugins import PluginManager, PluginSource
from .server import tls
from .server.app_server import DeckServer
from .server.auth import DeviceStore, PairingManager
from .server.library import Library
from .server.live import TileStates
from .server.pairing_page import build_payload, write_pairing_page
from .server.usb import AdbReverseWatcher
from .tray import autostart
from .vitals import VitalsHub, VitalsSampler, default_sources

log = logging.getLogger("deckpad")


def _message_box(text: str) -> None:
    if sys.platform == "win32":
        import ctypes
        ctypes.windll.user32.MessageBoxW(None, text, "DeckPad Pro", 0x10)


def _ask(text: str) -> bool:
    if sys.platform != "win32":
        return False
    import ctypes
    yes_no, question, topmost, foreground, default_no = 0x4, 0x20, 0x40000, 0x10000, 0x100
    return ctypes.windll.user32.MessageBoxW(
        None, text, "DeckPad Pro", yes_no | question | topmost | foreground | default_no) == 6


class DeckPadApp:
    def __init__(self, data_dir: Path, dry_run: bool = False, port: int | None = None,
                 verbose: bool = False, open_browser: bool = True):
        self.paths = Paths(data_dir).ensure()
        setup_logging(self.paths.logs, verbose)
        self.open_browser = open_browser
        self.config = ConfigStore(self.paths.config)
        self.config.load()
        settings = self.config.server_settings()
        self.port = port or int(settings["port"])
        self.lan_enabled = bool(settings["lan_enabled"])

        tls.ensure_certificate(self.paths.cert, self.paths.key)
        self.fingerprint = tls.fingerprint_hex(self.paths.cert)
        self.devices = DeviceStore(self.paths.devices)
        self.pairing = PairingManager()
        self.platform = get_platform(dry_run)
        self.runner = ActionRunner(self.platform)
        self.tray = None
        self.plugins = PluginManager(self.paths.plugins, self.paths.plugin_state)
        self.plugins.reload()
        plugin_source = PluginSource(self.plugins)
        icons = IconStore(self.paths.icons)
        self.library = Library(self.runner, self.config, icons, self.paths.library)
        self.server = DeckServer(
            self.config, self.devices, self.pairing, self.runner,
            tls.server_ssl_context(self.paths.cert, self.paths.key),
            on_paired=self._on_paired,
            icons=icons,
            states=TileStates(self.paths.states),
            vitals=VitalsHub(
                VitalsSampler(lambda: [
                    *default_sources(str(self.config.server_settings().get("lhm_url", ""))), plugin_source]),
                interval=int(settings.get("vitals_interval_ms", 1000)) / 1000.0,
            ),
            plugins=self.plugins,
            library=self.library,
        )
        self.plugins.on_change = self.server.push_actions_threadsafe
        self.companion = CompanionServer(self)
        self.hotkeys = HotkeyManager(self.config, self._on_hotkey, enabled=not dry_run)
        self.updater = Updater(self.paths.root / "updates")
        self._asking = False
        self._update_task: asyncio.Task | None = None
        self.adb = AdbReverseWatcher(self.port, settings.get("adb_path", "")) if settings["adb_reverse"] else None
        self._loop: asyncio.AbstractEventLoop | None = None
        self._thread: threading.Thread | None = None
        self.stopped = threading.Event()
        log.info("DeckPad Pro starting: data=%s platform=%s fingerprint=%s",
                 self.paths.root, self.platform.name, tls.pretty_fingerprint(self.fingerprint))

    # ---- server thread ---------------------------------------------------------
    def start(self) -> None:
        host = "0.0.0.0" if self.lan_enabled else "127.0.0.1"
        self._update_task: asyncio.Task | None = None
        started = threading.Event()
        error: list[BaseException] = []

        def run():
            self._loop = asyncio.new_event_loop()
            asyncio.set_event_loop(self._loop)
            try:
                self._loop.run_until_complete(self.server.start(host, self.port))
            except BaseException as e:  # port in use, etc.
                error.append(e)
                started.set()
                return
            try:
                self._loop.run_until_complete(self.companion.start())
            except OSError as e:  # the deck still works without the window
                log.error("The companion window is not available: %s", e)
            if self.updater.supported:
                self._update_task = self._loop.create_task(self._watch_updates())
            started.set()
            self._loop.run_forever()
            if self._update_task:
                self._update_task.cancel()
            self._loop.run_until_complete(self.companion.stop())
            self._loop.run_until_complete(self.server.stop())
            self._loop.close()

        self._thread = threading.Thread(target=run, name="server", daemon=True)
        self._thread.start()
        started.wait()
        if error:
            msg = f"Could not start the server on port {self.port}: {error[0]}\n" \
                  "Is DeckPad Pro already running? Otherwise change server.port in config.json."
            log.error(msg)
            _message_box(msg)
            raise SystemExit(1)
        self.hotkeys.start()
        self.library.apps.refresh_if_stale()      # so the list is ready before someone opens a picker
        if self.adb:
            self.adb.start()
        if not self.devices.list():
            log.info("No phone paired yet, opening the pairing page")
            self.show_pairing()

    def stop(self) -> None:
        if self.stopped.is_set():
            return
        log.info("Stopping")
        self.hotkeys.stop()
        if self.adb:
            self.adb.stop()
        if self._loop:
            self._loop.call_soon_threadsafe(self._loop.stop)
        if self._thread:
            self._thread.join(timeout=5)
        self.library.close()
        self.runner.shutdown()
        self.stopped.set()

    async def apply_settings(self, values: dict) -> dict:
        """Saves the PC-only settings and puts them to use without a restart. Runs on the server loop."""
        loop = asyncio.get_running_loop()
        old = self.config.server_settings()
        new = await loop.run_in_executor(None, self.config.save_server_settings, values)
        if (new["port"], new["lan_enabled"]) != (old["port"], old["lan_enabled"]):
            before = (self.port, self.lan_enabled)
            port = new["port"] if new["port"] != old["port"] else self.port   # keeps a --port override
            try:
                await self.server.rebind("0.0.0.0" if new["lan_enabled"] else "127.0.0.1", port)
            except OSError as e:
                await self.server.rebind("0.0.0.0" if before[1] else "127.0.0.1", before[0])
                await loop.run_in_executor(None, self.config.save_server_settings, old)
                raise ConfigError(f"port {port} can't be used, so the old settings were kept ({e})") from e
            self.port, self.lan_enabled = port, new["lan_enabled"]
        if any(new[k] != old[k] for k in ("port", "adb_reverse", "adb_path")):
            if self.adb:
                self.adb.stop()
            self.adb = AdbReverseWatcher(self.port, new["adb_path"]) if new["adb_reverse"] else None
            if self.adb:
                self.adb.start()
        if new["app_folders"] != old["app_folders"]:
            self.library.apps.refresh()
        self.server.vitals.interval = new["vitals_interval_ms"] / 1000.0
        if new["lhm_url"] != old["lhm_url"]:
            await loop.run_in_executor(None, self.server.vitals.sampler.close)  # reopens with the new address
        return new

    # ---- user actions (tray / console) ------------------------------------------
    def open_companion(self, page: str = "") -> None:
        if self.companion.port:
            open_window(self.companion.url + (f"&page={page}" if page else ""))

    def show_pairing(self) -> str:
        """Opens the window on its pairing card. Without the window (or in console mode): makes a code,
        logs it and returns it, and shows it as a page in the browser if that is allowed."""
        if self.open_browser and self.companion.port:
            open_window(self.companion.url + "&pair=1")
            return ""
        code = self.pairing.start()
        payload = build_payload(self.port, code, self.fingerprint, self.lan_enabled)
        page = write_pairing_page(self.paths.pairing_page, payload, self.pairing.ttl)
        log.info("Pairing code %s (valid %d s). Hosts: %s", code, self.pairing.ttl, ", ".join(payload["hosts"]))
        if self.open_browser:
            webbrowser.open(page.resolve().as_uri())
        return code

    def unpair(self, device_id: str | None) -> None:
        if device_id is None:
            self.devices.clear()
        else:
            self.devices.remove(device_id)
        self.server.disconnect_device(device_id)

    def status_text(self) -> str:
        """One line for the tray menu."""
        online = self.server.online()
        if len(online) > 1:
            return f"{len(online)} phones connected"
        for device, at in online.items():
            name = next((d["name"] for d in self.devices.list() if d["id"] == device), "Phone")
            how = {"usb": " over USB", "wifi": " over Wi-Fi"}.get(at["link"], "")
            return f"{name} connected{how}"
        return "No phone connected" + (f" · {self.adb.status}" if self.adb else "")

    def _on_paired(self, name: str) -> None:
        self.notify(f"Paired with {name}")

    def notify(self, text: str) -> None:
        if self.tray:
            self.tray.notify(text)

    def quit(self) -> None:
        """From any thread: the installer, an update, or the tray's Quit."""
        if self.tray:
            self.tray.quit()
        else:
            self.stop()

    # ---- PC shortcuts --------------------------------------------------------------------------
    def _on_hotkey(self, tile_id: str) -> None:
        if self._loop:
            asyncio.run_coroutine_threadsafe(self._press_hotkey(tile_id), self._loop)

    async def _press_hotkey(self, tile_id: str) -> None:
        tile = self.config.find_tile(tile_id)
        if tile is None:
            return
        name = tile.get("label") or "this button"
        if tile.get("confirm"):
            if self._asking:
                return
            self._asking = True
            try:
                if not await asyncio.get_running_loop().run_in_executor(None, _ask, f"Run \"{name}\" now?"):
                    return
            finally:
                self._asking = False
        _, result = await self.server.press_from_pc(tile_id)
        if result is not None and not result.ok:
            self.notify(f"{name}: {result.error}")

    # ---- updates ---------------------------------------------------------------------------------
    async def _watch_updates(self) -> None:
        """Once a day, and only when switched on in Settings."""
        told = None
        await asyncio.sleep(30)
        while True:
            if self.config.server_settings().get("update_check"):
                try:
                    u = await asyncio.get_running_loop().run_in_executor(None, self.updater.check)
                    if u and u.version != told:
                        told = u.version
                        self.notify(f"DeckPad Pro {u.version} is available. Open Settings to install it.")
                except UpdateError as e:
                    log.warning("Update check: %s", e)
            await asyncio.sleep(24 * 3600)

    def install_update(self) -> None:
        if not installed_by_setup():
            raise UpdateError("this DeckPad wasn't installed with the setup program, so download the new version yourself")
        path = self.updater.download()
        log.info("Installing update %s", path.name)
        run_setup(path)      # it closes this app

    def install_phone_app(self) -> str:
        apk = bundled_apk()
        if apk is None:
            return "This DeckPad came without the phone app"
        if self.adb is None:
            return "Switch on 'Connect over USB' in Settings first"
        return self.adb.install(apk)


def run(data_dir: Path, dry_run: bool, port: int | None, verbose: bool, no_tray: bool, pair: bool,
        open_browser: bool = True, quit_running: bool = False) -> None:
    instance = None
    if sys.platform == "win32":
        from .platform.windows.instance import Instance
        instance = Instance(data_dir)
        if quit_running:
            if instance.signal("quit") and not instance.wait_gone():
                raise SystemExit(1)
            return
        if not instance.acquire():
            if not instance.signal("open"):
                _message_box("DeckPad Pro is already running, but doesn't respond.")
            return
    elif quit_running:
        return
    try:
        app = DeckPadApp(data_dir, dry_run=dry_run, port=port, verbose=verbose, open_browser=open_browser)
    except ConfigError as e:
        log.error("config.json problem: %s", e)
        _message_box(f"config.json problem:\n{e}")
        raise SystemExit(1)
    app.start()
    if instance:
        instance.watch(app.open_companion, app.quit)
    autostart.refresh()
    if pair and app.devices.list():
        app.show_pairing()
    if no_tray:
        print(f"DeckPad Pro running on port {app.port}. Press Ctrl+C to quit.", flush=True)
        if app.companion.port:
            print(f"Companion window: {app.companion.url}", flush=True)
        try:
            while not app.stopped.wait(0.5):
                pass
        except KeyboardInterrupt:
            app.stop()
    else:
        from .tray.tray import Tray
        app.tray = Tray(app)
        app.tray.run()
    if instance:
        instance.release()
