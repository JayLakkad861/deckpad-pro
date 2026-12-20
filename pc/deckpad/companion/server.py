"""Serves the companion window to this PC only.

Whoever can call this API can put scripts on the deck and run them, so:
  * it listens on 127.0.0.1 only, on its own port, never on the network;
  * every /api call needs a random key that is made at start-up. The tray passes it to the window
    in the URL's #fragment, which browsers never send anywhere, and the page returns it in a
    header. A web site you visit can't read the key, and can't set that header on our address;
  * requests whose Host isn't our own address are refused (stops DNS rebinding).
"""
from __future__ import annotations

import asyncio
import hmac
import json
import logging
import secrets
import socket
from pathlib import Path
from typing import TYPE_CHECKING

from aiohttp import web

from .. import __version__
from ..actions.registry import ActionError
from ..core.config_store import ConfigError, ConflictError
from ..core.icons import IconError
from ..core.paths import bundled_apk
from ..core.updates import UpdateError, installed_by_setup
from ..server.app_server import client_view
from ..server.library import QUESTIONS, LibraryError
from ..server.pairing_page import build_payload, qr_png_base64
from ..tray import autostart
from . import backup
from .window import open_in_os

if TYPE_CHECKING:
    from ..app import DeckPadApp

log = logging.getLogger(__name__)

WEB = Path(__file__).parent / "web"
DEFAULT_PORT = 8766
KEY_HEADER = "X-DeckPad-Key"
LOG_TAIL = 256 * 1024
# Windows can have wrong MIME types in its registry, so they are spelled out here.
TYPES = {".html": "text/html", ".js": "text/javascript", ".css": "text/css", ".json": "application/json",
         ".svg": "image/svg+xml"}
CSP = ("default-src 'none'; script-src 'self'; style-src 'self' 'unsafe-inline'; connect-src 'self'; "
       "img-src 'self' blob: data:; base-uri 'none'; form-action 'none'; frame-ancestors 'none'")


class CompanionServer:
    def __init__(self, app: "DeckPadApp"):
        self.app = app
        self.key = secrets.token_urlsafe(32)
        self.port: int | None = None
        self._runner: web.AppRunner | None = None

    @property
    def url(self) -> str:
        return f"http://127.0.0.1:{self.port}/#key={self.key}"

    async def start(self, port: int = DEFAULT_PORT) -> None:
        self._runner = web.AppRunner(self.build_app(), access_log=None)
        await self._runner.setup()
        for p in dict.fromkeys((port, 0)):      # taken? then any free port
            try:
                site = web.TCPSite(self._runner, "127.0.0.1", p, reuse_address=False)
                await site.start()
                break
            except OSError:
                if p == 0:
                    raise
        self.port = site._server.sockets[0].getsockname()[1]  # noqa: SLF001
        log.info("Companion window ready on 127.0.0.1:%d", self.port)

    async def stop(self) -> None:
        if self._runner:
            await self._runner.cleanup()

    # ---- plumbing ------------------------------------------------------------------------------
    def build_app(self) -> web.Application:
        a = web.Application(middlewares=[self._guard], client_max_size=32 * 1024 * 1024)
        r = a.router
        r.add_get("/", self.page)
        r.add_get("/{name:[a-z_]+\\.(?:js|css|json|svg)}", self.page)
        r.add_get("/api/state", self.state)
        r.add_get("/api/config", self.config_get)
        r.add_put("/api/config", self.config_put)
        r.add_get("/api/vitals", self.vitals)
        r.add_post("/api/test", self.test)
        r.add_post("/api/profile", self.profile_show)
        r.add_post("/api/icons", self.icon_put)
        r.add_get("/api/icons/{name}", self.icon_get)
        r.add_post("/api/library/{question}", self.library)
        r.add_post("/api/pair", self.pair)
        r.add_delete("/api/pair", self.pair_cancel)
        r.add_delete("/api/phones/{id}", self.unpair)
        r.add_post("/api/phone-app", self.phone_app)
        r.add_put("/api/settings", self.settings_put)
        r.add_post("/api/update/check", self.update_check)
        r.add_post("/api/update/install", self.update_install)
        r.add_put("/api/autostart", self.autostart_put)
        r.add_get("/api/log", self.log_get)
        r.add_post("/api/open", self.open)
        r.add_get("/api/plugins", self.plugins_get)
        r.add_post("/api/plugins/reload", self.plugins_reload)
        r.add_post("/api/plugins/new", self.plugins_new)
        r.add_put("/api/plugins/{id}", self.plugin_put)
        r.add_get("/api/backup", self.backup_get)
        r.add_post("/api/backup/check", self.backup_check)
        r.add_post("/api/backup/restore", self.backup_restore)
        return a

    @web.middleware
    async def _guard(self, request: web.Request, handler):
        if request.host not in (f"127.0.0.1:{self.port}", f"localhost:{self.port}"):
            return web.json_response({"error": "wrong host"}, status=403)
        if request.path.startswith("/api/"):
            given = request.headers.get(KEY_HEADER, "")
            if not hmac.compare_digest(given.encode("utf-8", "replace"), self.key.encode()):
                return web.json_response({"error": "key"}, status=401)
        try:
            response = await handler(request)
        except ConflictError as e:
            response = web.json_response({"error": str(e), "code": "conflict"}, status=409)
        except (ActionError, ConfigError, IconError, LibraryError, UpdateError) as e:
            response = web.json_response({"error": str(e)}, status=400)
        except (ValueError, KeyError, TypeError, AttributeError, RecursionError) as e:
            log.warning("Bad companion request %s: %r", request.path, e)
            response = web.json_response({"error": "bad request"}, status=400)
        response.headers.update({
            "Cache-Control": "no-store", "Content-Security-Policy": CSP, "X-Content-Type-Options": "nosniff",
            "Referrer-Policy": "no-referrer", "Cross-Origin-Resource-Policy": "same-origin",
        })
        return response

    async def _work(self, fn, *args):
        """Disk and subprocess work goes to a thread; this loop also serves button presses."""
        return await asyncio.get_running_loop().run_in_executor(None, fn, *args)

    async def page(self, request: web.Request) -> web.Response:
        path = WEB / (request.match_info.get("name") or "index.html")   # the route allows no slashes or ".."
        if not path.is_file():
            raise web.HTTPNotFound()
        return web.Response(body=await self._work(path.read_bytes), content_type=TYPES[path.suffix], charset="utf-8")

    # ---- state -----------------------------------------------------------------------------------
    async def state(self, request: web.Request) -> web.Response:
        app, srv = self.app, self.app.server
        online = srv.online()
        return web.json_response({
            "version": __version__, "pc": socket.gethostname(), "port": srv.port,
            "dryRun": app.platform.name == "dry-run",
            "phones": [{**d, "online": d["id"] in online, **online.get(d["id"], {})} for d in app.devices.list()],
            "usb": app.adb.status if app.adb else "off",
            "revision": app.config.revision, "tileStates": srv.states.snapshot(),
            "foreground": srv.foreground, "autoProfile": srv.auto_profile,
            "pairing": app.pairing.seconds_left(),
            "autostart": {"supported": autostart.is_supported(), "enabled": autostart.is_enabled()},
            "settings": app.config.server_settings(),
            "plugins": app.plugins.catalog(), "hotkeyErrors": dict(app.hotkeys.errors),
            "phoneApp": bundled_apk() is not None, "update": self._update_info(),
        })

    def _update_info(self) -> dict | None:
        up = self.app.updater
        if not up.supported:
            return None
        u = up.available
        return {"canInstall": installed_by_setup(), "page": f"https://github.com/{up.repo}/releases",
                "available": {"version": u.version, "notes": u.notes} if u else None}

    async def update_check(self, request: web.Request) -> web.Response:
        await self._work(self.app.updater.check)
        return web.json_response(self._update_info())

    async def update_install(self, request: web.Request) -> web.Response:
        await self._work(self.app.install_update)
        return web.json_response({})

    async def phone_app(self, request: web.Request) -> web.Response:
        problem = await self._work(self.app.install_phone_app)
        if problem:
            raise ActionError(problem)
        return web.json_response({})

    async def vitals(self, request: web.Request) -> web.Response:
        values, metrics = await self._work(self.app.server.vitals.sampler.sample)
        return web.json_response({"values": values, "metrics": metrics})

    # ---- deck ------------------------------------------------------------------------------------
    async def config_get(self, request: web.Request) -> web.Response:
        cfg = self.app.config.get()
        return web.json_response({"revision": cfg["revision"], "config": client_view(cfg)})

    async def config_put(self, request: web.Request) -> web.Response:
        body = await request.json()
        saved = await self._work(self.app.config.save_from_client, body["config"], body.get("base"),
                                 body.get("force") is True)
        log.info("Deck saved from the companion window (revision %d)", saved["revision"])
        await self.app.server.broadcast_config()
        return web.json_response({"revision": saved["revision"]})

    async def profile_show(self, request: web.Request) -> web.Response:
        """Switches the connected phones to a profile."""
        return web.json_response({"phones": await self.app.server.show_profile((await request.json())["id"])})

    async def test(self, request: web.Request) -> web.Response:
        """Runs an action from the editor, saved or not. "delay" leaves time to click another window."""
        body = await request.json()
        await asyncio.sleep(min(max(float(body.get("delay") or 0), 0), 10))
        r = await self.app.server.run_action({"id": str(body.get("tile") or "_test")}, body["action"])
        return web.json_response({"ok": r.ok, "ms": round(r.ms, 1), "error": r.error, "value": r.value},
                                 dumps=lambda o: json.dumps(o, default=str))

    async def icon_put(self, request: web.Request) -> web.Response:
        background = request.query.get("kind") == "background"      # a picture for the whole screen may be larger
        name = await self._work(self.app.server.icons.put, await request.read(), background)
        return web.json_response({"icon": f"img:{name}"})

    async def icon_get(self, request: web.Request) -> web.Response:
        raw = await self._work(self.app.server.icons.get, request.match_info["name"])
        return web.Response(body=raw, content_type="image/jpeg" if raw[:2] == b"\xff\xd8" else "image/png")

    async def library(self, request: web.Request) -> web.Response:
        """The same questions the phone's pickers ask, e.g. POST /api/library/apps.get"""
        question = request.match_info["question"]
        if question not in QUESTIONS:
            raise web.HTTPNotFound()
        return web.json_response(await self.app.library.ask(question, await request.json(), local=True))

    # ---- phones ------------------------------------------------------------------------------------
    async def pair(self, request: web.Request) -> web.Response:
        app = self.app
        code = app.pairing.start()
        payload = build_payload(app.server.port, code, app.fingerprint, app.lan_enabled)
        png = await self._work(qr_png_base64, json.dumps(payload, separators=(",", ":")))
        log.info("Pairing started from the companion window")
        return web.json_response({"code": code, "qr": png, "seconds": app.pairing.ttl, "hosts": payload["hosts"],
                                  "port": payload["port"], "fingerprint": app.fingerprint})

    async def pair_cancel(self, request: web.Request) -> web.Response:
        self.app.pairing.cancel()
        return web.json_response({})

    async def unpair(self, request: web.Request) -> web.Response:
        await self._work(self.app.unpair, request.match_info["id"])
        return web.json_response({})

    # ---- settings ------------------------------------------------------------------------------------
    async def settings_put(self, request: web.Request) -> web.Response:
        return web.json_response(await self.app.apply_settings(await request.json()))

    async def autostart_put(self, request: web.Request) -> web.Response:
        try:
            autostart.set_enabled((await request.json())["enabled"] is True)
        except (OSError, RuntimeError) as e:
            raise ConfigError(f"could not change autostart: {e}") from e
        return web.json_response({"enabled": autostart.is_enabled()})

    async def open(self, request: web.Request) -> web.Response:
        paths = self.app.paths
        targets = {"data": paths.root, "config": paths.config, "log": paths.logs / "deckpad.log",
                   "plugins": paths.plugins}
        await self._work(open_in_os, str(targets[(await request.json())["what"]]))
        return web.json_response({})

    async def log_get(self, request: web.Request) -> web.Response:
        """New log text since byte position `pos` (the last part of the file without one)."""
        pos = request.query.get("pos", "")
        text, end, restarted = await self._work(self._read_log, int(pos) if pos.isdigit() else None)
        return web.json_response({"text": text, "pos": end, "restarted": restarted})

    def _read_log(self, pos: int | None) -> tuple[str, int, bool]:
        try:
            with open(self.app.paths.logs / "deckpad.log", "rb") as f:
                size = f.seek(0, 2)
                restarted = pos is None or pos > size      # the log was rotated
                if restarted:
                    pos = max(0, size - LOG_TAIL)
                f.seek(pos)
                data = f.read(LOG_TAIL)
        except FileNotFoundError:
            return "", 0, True
        if restarted and pos > 0:                           # don't start in the middle of a line
            cut = data.find(b"\n") + 1
            data, pos = data[cut:], pos + cut
        end = data.rfind(b"\n") + 1                         # leave a half-written line for next time
        return data[:end].decode("utf-8", "replace"), pos + end, restarted

    # ---- plugins -------------------------------------------------------------------------------------
    async def plugins_get(self, request: web.Request) -> web.Response:
        return web.json_response({"plugins": self.app.plugins.infos(), "folder": str(self.app.paths.plugins)})

    async def plugins_reload(self, request: web.Request) -> web.Response:
        await self._work(self.app.plugins.reload)
        return await self.plugins_get(request)

    async def plugins_new(self, request: web.Request) -> web.Response:
        path = await self._work(self.app.plugins.create_from_template)
        log.info("Created plugin file %s", path)
        return await self.plugins_get(request)

    async def plugin_put(self, request: web.Request) -> web.Response:
        body, pid = await request.json(), request.match_info["id"]
        if "enabled" in body:
            await self._work(self.app.plugins.set_enabled, pid, body["enabled"] is True)
        if "settings" in body:
            await self._work(self.app.plugins.save_settings, pid, body["settings"])
        return await self.plugins_get(request)

    # ---- backup --------------------------------------------------------------------------------------
    async def backup_get(self, request: web.Request) -> web.Response:
        data = await self._work(backup.make_backup, self.app.config, self.app.server.icons)
        return web.Response(body=data, content_type="application/zip")

    async def backup_check(self, request: web.Request) -> web.Response:
        cfg, icons = await self._work(backup.read_backup, await request.read())
        return web.json_response(backup.describe(cfg, icons))

    async def backup_restore(self, request: web.Request) -> web.Response:
        mode = request.query.get("mode", "add")
        if mode not in ("add", "replace"):
            raise ConfigError("mode must be add or replace")
        saved = await self._work(backup.restore, self.app.config, self.app.server.icons, await request.read(), mode)
        log.info("Backup restored (%s), now at revision %d", mode, saved["revision"])
        await self.app.server.broadcast_config()
        return web.json_response({"revision": saved["revision"]})
