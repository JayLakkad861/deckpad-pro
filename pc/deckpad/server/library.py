"""What the pickers on the phone and in the PC window ask for: apps, files, websites.

One `Library` serves both. Every question is a method `<name>(data) -> dict`; QUESTIONS maps the phone's message
types to them. Questions can take seconds (a slow disk, a website), so the server runs each one as a task of its own
and button presses never wait for them.
"""
from __future__ import annotations

import asyncio
import base64
import hashlib
import io
import json
import logging
import os
import threading
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

from ..actions import ActionRunner
from ..core.config_store import ConfigStore, is_untouched
from ..core.icons import IconError, IconStore
from ..core.templates import templates
from ..discovery.apps import THUMB
from ..platform.base import PlatformError
from ..discovery.files import NAMES
from ..discovery import AppCatalog, FileBrowser, FileError, WebLookup, bookmarks

log = logging.getLogger(__name__)

MAX_IDS = 60
RECORD_SECONDS = 10


class LibraryError(Exception):
    """Shown to the person who is picking."""


class Library:
    def __init__(self, runner: ActionRunner, config: ConfigStore, icons: IconStore, folder: Path):
        self.config = config
        self.icons = icons
        platform = runner.platform
        self.apps = AppCatalog(platform, folder, lambda: config.server_settings().get("app_folders", []))
        self.files = FileBrowser(platform, folder, lambda: config.server_settings().get("browse_folders", []))
        # The PC window belongs to the person at the PC, who may already run anything, so it can look everywhere.
        self.all_files = FileBrowser(platform, folder, lambda: [*NAMES, *_drives()])
        self.web = WebLookup(icons.put)
        self._platform = platform
        self._recording: threading.Event | None = None
        # Its own threads, so that slow questions don't use up the ones that run button presses.
        self._pool = ThreadPoolExecutor(4, thread_name_prefix="library", initializer=platform.thread_init)

    def close(self) -> None:
        if self._recording is not None:
            self._recording.set()
        self.apps.close()
        self._pool.shutdown(wait=False, cancel_futures=True)

    async def _do(self, fn, *args):
        return await asyncio.get_running_loop().run_in_executor(self._pool, fn, *args)

    async def ask(self, kind: str, data: dict, local: bool = False) -> dict:
        """The answer, or LibraryError with a message for people. local = asked by the PC window, not by a phone."""
        try:
            if local and kind.startswith("files."):
                return await QUESTIONS[kind](self, data, self.all_files)
            return await QUESTIONS[kind](self, data)
        except (FileError, IconError) as e:
            raise LibraryError(str(e)) from e
        except RuntimeError as e:               # the pools are closed
            raise LibraryError("DeckPad is closing") from e

    # ---- apps ------------------------------------------------------------------------------------------------
    def _app_list(self) -> tuple[str, list[dict]]:
        apps = self.apps.list()
        raw = json.dumps(apps, sort_keys=True).encode()
        return hashlib.sha256(raw).hexdigest()[:16], apps

    async def apps_get(self, data: dict) -> dict:
        """{"have": version}: the list is left out when that is still the current one."""
        if not self.apps.scanned and (first := self.apps.refresh()):
            await _finished(first)            # the very first time there is nothing to show yet
        else:
            self.apps.refresh_if_stale()
        version, apps = await self._do(self._app_list)
        out = {"version": version, "scanned": int(self.apps.scanned), "scanning": self.apps.scanning}
        return out if data.get("have") == version else {**out, "apps": apps}

    async def apps_refresh(self, data: dict) -> dict:
        if scan := self.apps.refresh():
            await _finished(scan)
        return await self.apps_get(data)

    async def apps_icons(self, data: dict) -> dict:
        """Small icons for the rows on screen. null = this app has none."""
        ids = _ids(data)
        icons = await asyncio.gather(*(self._do(self.apps.icon_png, i) for i in ids))
        return {"icons": {i: base64.b64encode(png).decode("ascii") if png else None for i, png in zip(ids, icons)}}

    async def apps_pick(self, data: dict) -> dict:
        """Everything a tile needs, in the order the apps were chosen. Apps that are gone are left out."""
        return {"items": [i for i in [await self._do(self._pick_app, a) for a in _ids(data)] if i]}

    def _pick_app(self, aid: str) -> dict | None:
        app = self.apps.get(aid)
        if app is None:
            return None
        png = self.apps.icon_png(aid, small=False)
        return {"id": aid, "label": app["name"], "icon": f"img:{self.icons.put(png)}" if png else "",
                "action": app["action"]}

    async def apps_favorite(self, data: dict) -> dict:
        if not await self._do(self.apps.set_favorite, data.get("app"), data.get("on") is True):
            raise LibraryError("This app is no longer on the PC")
        return {}

    # ---- files -------------------------------------------------------------------------------------------------
    async def files_list(self, data: dict, files: FileBrowser | None = None) -> dict:
        files = files or self.files
        programs, path = data.get("programs") is True, data.get("path") or ""
        if not path:
            return await self._do(files.start, programs)
        return await self._do(files.list, path, programs)

    async def files_pin(self, data: dict, files: FileBrowser | None = None) -> dict:
        await self._do((files or self.files).pin, data.get("path"), data.get("on") is True)
        return {}

    async def files_pick(self, data: dict, files: FileBrowser | None = None) -> dict:
        return await self._do(self._pick_file, data.get("path"), files or self.files)

    def _pick_file(self, path: str, files: FileBrowser) -> dict:
        picked = files.pick(path)
        target, icon = picked.pop("target"), "mi:folder"
        if target:
            if picked["action"]["type"] == "launch":
                picked["label"] = self._platform.program_name(target) or picked["label"]
            img, icon = self._platform.shell_icon(target), "mi:file"
            if img:
                out = io.BytesIO()
                img.save(out, "PNG")
                icon = f"img:{self.icons.put(out.getvalue())}"
        return {**picked, "icon": icon}

    # ---- what is there right now ---------------------------------------------------------------------------------
    async def audio_list(self, data: dict) -> dict:
        return {"outputs": await self._do(self._platform.audio_outputs)}

    async def media_list(self, data: dict) -> dict:
        return {"apps": await self._do(self._with_icons, self._platform.media_apps, lambda a: f"shell:AppsFolder\\{a['app']}")}

    async def windows_list(self, data: dict) -> dict:
        windows = await self._do(self._with_icons, self._platform.open_windows, lambda w: w["path"])
        return {"windows": [{k: v for k, v in w.items() if k != "path"} for w in windows]}

    def _with_icons(self, find, target) -> list[dict]:
        """Adds "png" (base64, or null) to what find() returns."""
        out = []
        for item in find():
            img = self._platform.shell_icon(target(item))
            png = None
            if img:
                img.thumbnail((THUMB, THUMB))
                buf = io.BytesIO()
                img.save(buf, "PNG")
                png = base64.b64encode(buf.getvalue()).decode("ascii")
            out.append({**item, "png": png})
        return out

    async def keys_record(self, data: dict) -> dict:
        """One shortcut pressed on the PC. Ends early when the phone goes away or asks keys.cancel."""
        if self._recording is not None:
            raise LibraryError("Keys are already being recorded. Press them, or try again in 10 seconds.")
        stop = self._recording = threading.Event()
        try:
            return {"keys": await self._do(self._platform.record_keys, stop, RECORD_SECONDS)}
        except PlatformError as e:
            raise LibraryError(str(e)) from e
        finally:
            stop.set()
            self._recording = None

    async def keys_cancel(self, data: dict) -> dict:
        if self._recording is not None:
            self._recording.set()
        return {}

    # ---- websites ------------------------------------------------------------------------------------------------
    async def web_lookup(self, data: dict) -> dict:
        try:
            return await self._do(self.web.look_up, str(data.get("url") or "")[:2000])
        except ValueError as e:
            raise LibraryError("That isn't a web address. Try something like github.com") from e

    async def web_bookmarks(self, data: dict) -> dict:
        return {"bookmarks": await self._do(bookmarks)}


def _drives() -> list[str]:
    return os.listdrives() if hasattr(os, "listdrives") else ["/"]


async def _finished(scan) -> None:
    """Waits for a scan without cancelling it when the phone that asked goes away."""
    await asyncio.shield(asyncio.wrap_future(scan))


def _ids(data: dict) -> list[str]:
    ids = data.get("ids")
    return list(dict.fromkeys(i for i in ids if isinstance(i, str)))[:MAX_IDS] if isinstance(ids, list) else []


async def _templates_list(library: Library, data: dict) -> dict:
    """The starter decks, and whether the deck was changed (then nothing should be replaced)."""
    return {"templates": templates(), "changed": not is_untouched(library.config.get())}


QUESTIONS = {
    "templates.list": _templates_list,
    "apps.get": Library.apps_get, "apps.refresh": Library.apps_refresh, "apps.icons": Library.apps_icons,
    "apps.pick": Library.apps_pick, "apps.favorite": Library.apps_favorite,
    "files.list": Library.files_list, "files.pin": Library.files_pin, "files.pick": Library.files_pick,
    "audio.list": Library.audio_list, "media.list": Library.media_list, "windows.list": Library.windows_list,
    "keys.record": Library.keys_record, "keys.cancel": Library.keys_cancel,
    "web.lookup": Library.web_lookup, "web.bookmarks": Library.web_bookmarks,
}
