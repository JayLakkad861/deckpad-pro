"""HTTPS + WebSocket server (one aiohttp app, TLS on one port).

REST
  GET  /api/info                     -> {"app","version","protocol","name","pairing"}
  POST /api/pair {code,deviceId,deviceName} -> {"token","name"}     (only while pairing is open)
  GET  /apps, /apps/{id}/icon        the installed apps, for paired devices (see _paired)
WebSocket /ws  (see docs/protocol.md)
  first message must be {"t":"hello","v":1,"device":..,"token":..,"have":<revision or 0>}
"""
from __future__ import annotations

import asyncio
import base64
import binascii
import json
import logging
import re
import socket
import ssl
import sys
from typing import Callable

from aiohttp import WSMsgType, web

from .. import PROTOCOL_VERSION, __version__
from ..actions import ActionRunner
from ..core.config_store import ConfigError, ConfigStore, ConflictError
from ..core.icons import IconError, IconStore
from ..vitals import VitalsHub
from .auth import DeviceStore, PairingManager
from .library import QUESTIONS, Library, LibraryError
from .live import TileStates, profile_for_app, toggle_tiles

log = logging.getLogger(__name__)

CLOSE_UNAUTHORIZED = 4001
CLOSE_BAD_VERSION = 4002
CLOSE_REVOKED = 4003

_DEVICE_ID = re.compile(r"^[A-Za-z0-9_\-]{8,64}\Z")
MAX_QUESTIONS = 24    # library questions one phone can have open
MAX_PENDING = 16      # connections that haven't proved who they are yet

# Windows shell processes: focusing them doesn't change the automatic profile.
SHELL_APPS = {"explorer.exe", "shellexperiencehost.exe", "searchhost.exe", "searchapp.exe",
              "startmenuexperiencehost.exe", "lockapp.exe", "pythonw.exe", "deckpadpro.exe"}


def client_view(cfg: dict) -> dict:
    """What the phone needs: everything except PC-only server settings."""
    return {k: v for k, v in cfg.items() if k != "server"}


class DeckServer:
    def __init__(
        self,
        config: ConfigStore,
        devices: DeviceStore,
        pairing: PairingManager,
        runner: ActionRunner,
        ssl_context: ssl.SSLContext | None,
        on_paired: Callable[[str], None] | None = None,
        watch_interval: float = 1.0,
        icons: IconStore | None = None,
        vitals: VitalsHub | None = None,
        states: TileStates | None = None,
        live_interval: float = 1.0,
        plugins=None,
        library: Library | None = None,
    ):
        self.library = library
        self._questions: dict[web.WebSocketResponse, set[asyncio.Task]] = {}
        self._wants_apps: set = set()        # phones that asked for the app list
        if library is not None:
            library.apps.on_change = self.push_apps_threadsafe
        self.plugins = plugins               # PluginManager, or None
        self._pending = 0
        self._wants_actions: set = set()     # phones that asked for the list of plugin actions
        self.icons = icons
        self.states = states or TileStates(None)
        self.live_interval = live_interval
        self.auto_profile: str | None = None
        self.foreground: str | None = None
        self._live_task: asyncio.Task | None = None
        self.vitals = vitals
        if vitals is not None:
            vitals.bind(lambda ws, msg: ws.send_json(msg))
        self.config = config
        self.devices = devices
        self.pairing = pairing
        self.runner = runner
        self.ssl_context = ssl_context
        self.on_paired = on_paired
        self.watch_interval = watch_interval
        self.clients: dict[web.WebSocketResponse, str] = {}
        self.links: dict[web.WebSocketResponse, str] = {}      # usb | wifi
        self.shown: dict[web.WebSocketResponse, str] = {}      # the profile on each phone's screen
        self.loop: asyncio.AbstractEventLoop | None = None
        self._runner: web.AppRunner | None = None
        self._site: web.TCPSite | None = None
        self._watch_task: asyncio.Task | None = None
        self.port: int | None = None

    # ---- lifecycle -----------------------------------------------------------
    def build_app(self) -> web.Application:
        app = web.Application(client_max_size=64 * 1024)
        app.router.add_get("/api/info", self.handle_info)
        app.router.add_post("/api/pair", self.handle_pair)
        app.router.add_get("/ws", self.handle_ws)
        app.router.add_get("/apps", self.handle_apps)
        app.router.add_get("/apps/{id}/icon", self.handle_app_icon)
        return app

    async def start(self, host: str, port: int) -> None:
        self.loop = asyncio.get_running_loop()
        self._runner = web.AppRunner(self.build_app(), access_log=None)
        await self._runner.setup()
        await self._listen(host, port)
        self._watch_task = asyncio.create_task(self._watch_config())
        self._live_task = asyncio.create_task(self._watch_live())
        if self.vitals:
            self.vitals.warm_up()

    async def _listen(self, host: str, port: int) -> None:
        # On Windows "reuse address" would let a second DeckPad share the port silently
        # instead of failing with a clear "already running" message.
        site = web.TCPSite(self._runner, host, port, ssl_context=self.ssl_context,
                           reuse_address=sys.platform != "win32")
        await site.start()
        self._site = site
        sockets = site._server.sockets if site._server else []  # noqa: SLF001
        self.port = sockets[0].getsockname()[1] if sockets else port
        log.info("Listening on %s://%s:%d", "https" if self.ssl_context else "http", host, self.port)

    async def rebind(self, host: str, port: int) -> None:
        """Moves to another address or port while running. Phones reconnect by themselves.
        Raises OSError when the new address can't be used; nothing is listening then."""
        if self._site:
            await self._site.stop()
            self._site = None
        for ws in list(self.clients):
            await ws.close(code=1001, message=b"server moved")
        await self._listen(host, port)

    async def stop(self) -> None:
        if self._watch_task:
            self._watch_task.cancel()
        if self._live_task:
            self._live_task.cancel()
        if self.vitals:
            await self.vitals.stop()
        for ws in list(self.clients):
            await ws.close(code=1001, message=b"server stopping")
        if self._runner:
            await self._runner.cleanup()

    # ---- REST ------------------------------------------------------------------
    async def handle_info(self, request: web.Request) -> web.Response:
        return web.json_response({
            "app": "deckpad",
            "version": __version__,
            "protocol": PROTOCOL_VERSION,
            "name": socket.gethostname(),
            "pairing": self.pairing.is_open(),
        })

    async def handle_pair(self, request: web.Request) -> web.Response:
        try:
            body = await request.json()
        except (ValueError, RecursionError):
            body = None
        if not isinstance(body, dict):
            return web.json_response({"error": "bad_request"}, status=400)
        device_id = str(body.get("deviceId", ""))
        # Printable characters only: the name ends up in the log and in menus.
        name = "".join(c for c in str(body.get("deviceName", "")) if c.isprintable()).strip()[:64] or "Android phone"
        if not _DEVICE_ID.match(device_id):
            return web.json_response({"error": "bad_device_id"}, status=400)
        if not self.pairing.is_open():
            return web.json_response({"error": "pairing_closed"}, status=403)
        if not self.pairing.attempt(str(body.get("code", ""))):
            await asyncio.sleep(0.5)  # slows down guessing
            return web.json_response({"error": "wrong_code"}, status=403)
        token = self.devices.add(device_id, name)
        if self.on_paired:
            self.on_paired(name)
        return web.json_response({"token": token, "name": socket.gethostname()})

    def _paired(self, request: web.Request) -> None:
        """The same proof as the WebSocket's hello: "Authorization: Bearer <token>" and "X-DeckPad-Device: <id>"."""
        scheme, _, token = request.headers.get("Authorization", "").partition(" ")
        if scheme.lower() != "bearer" or not self.devices.verify(request.headers.get("X-DeckPad-Device", ""), token.strip()):
            raise web.HTTPUnauthorized(text='{"error": "unauthorized"}', content_type="application/json")
        if problem := self._library_off():
            raise web.HTTPForbidden(text=json.dumps({"error": problem}), content_type="application/json")

    def _library_off(self) -> str | None:
        """Looking through the PC is only useful for editing, so it is switched off together with it."""
        if self.library is None:
            return "This PC can't list its apps"
        if not self.config.server_settings().get("phone_edit", True):
            return "Editing from phones is switched off in DeckPad's settings on the PC"
        return None

    async def handle_apps(self, request: web.Request) -> web.Response:
        self._paired(request)
        return web.json_response(await self.library.ask("apps.get", {}))

    async def handle_app_icon(self, request: web.Request) -> web.Response:
        self._paired(request)
        icons = (await self.library.ask("apps.icons", {"ids": [request.match_info["id"]]}))["icons"]
        png = next(iter(icons.values()), None)
        if png is None:
            raise web.HTTPNotFound()
        return web.Response(body=base64.b64decode(png), content_type="image/png")

    # ---- WebSocket ---------------------------------------------------------------
    async def handle_ws(self, request: web.Request) -> web.WebSocketResponse:
        # 8 MB: room for a 4 MB image upload in base64 (icon.put); normal messages are tiny.
        if self._pending >= MAX_PENDING:
            raise web.HTTPServiceUnavailable()
        ws = web.WebSocketResponse(heartbeat=20, max_msg_size=8 * 1024 * 1024, compress=False)
        self._pending += 1
        try:
            await ws.prepare(request)
            device_id = await self._authenticate(ws)
        finally:
            self._pending -= 1
        if device_id is None:
            return ws

        self.clients[ws] = device_id
        # Over USB, adb on this PC makes the connection for the phone.
        self.links[ws] = "usb" if request.remote in ("127.0.0.1", "::1") else "wifi"
        name = self.devices.name_of(device_id)
        log.info("Device '%s' connected (%d online)", name, len(self.clients))
        try:
            async for msg in ws:
                if msg.type != WSMsgType.TEXT:
                    continue
                try:
                    data = json.loads(msg.data)
                except (ValueError, RecursionError):
                    data = None
                if not isinstance(data, dict):
                    await ws.send_json({"t": "error", "code": "bad_json"})
                    continue
                try:
                    await self._dispatch(ws, device_id, data)
                except ConnectionResetError:
                    break
                except Exception:  # one odd message must not cut the phone off
                    log.exception("Could not handle a '%.40s' message", data.get("t"))
                    await ws.send_json({"t": "error", "code": "bad_message"})
        finally:
            self.clients.pop(ws, None)
            self.links.pop(ws, None)
            self.shown.pop(ws, None)
            self._wants_actions.discard(ws)
            self._wants_apps.discard(ws)
            for task in self._questions.pop(ws, ()):
                task.cancel()
            if self.vitals:
                self.vitals.unsubscribe(ws)
            log.info("Device '%s' disconnected", name)
        return ws

    async def _authenticate(self, ws: web.WebSocketResponse) -> str | None:
        try:
            msg = await ws.receive(timeout=5)
            hello = json.loads(msg.data) if msg.type == WSMsgType.TEXT else {}
        except (asyncio.TimeoutError, ValueError, TypeError, RecursionError):
            hello = {}
        if not isinstance(hello, dict) or hello.get("t") != "hello":
            await ws.close(code=CLOSE_UNAUTHORIZED, message=b"expected hello")
            return None
        if hello.get("v") != PROTOCOL_VERSION:
            await ws.send_json({"t": "error", "code": "protocol_version", "server": PROTOCOL_VERSION})
            await ws.close(code=CLOSE_BAD_VERSION, message=b"protocol version mismatch")
            return None
        device_id = str(hello.get("device", ""))
        if not self.devices.verify(device_id, hello.get("token")):
            await ws.send_json({"t": "error", "code": "unauthorized"})
            await ws.close(code=CLOSE_UNAUTHORIZED, message=b"unauthorized")
            return None
        self.devices.touch(device_id)
        rev = self.config.revision
        same = hello.get("have") == rev
        await ws.send_json({
            "t": "welcome", "v": PROTOCOL_VERSION, "server": socket.gethostname(),
            "version": __version__, "revision": rev, "configSame": same, "profiles": True,
        })
        if not same:
            await self._send_config(ws)
        await ws.send_json(self._state_msg())
        await ws.send_json(self._profile_msg())
        return device_id

    # ---- toggle states and automatic profiles ------------------------------------------------
    def _state_msg(self) -> dict:
        return {"t": "state", "tiles": self.states.snapshot()}

    def _profile_msg(self) -> dict:
        return {"t": "profile", "id": self.auto_profile, "app": self.foreground}

    def online(self) -> dict[str, dict]:
        """{device id: {"link", "profile"}} of the phones that are connected."""
        return {d: {"link": self.links.get(ws, ""), "profile": self.shown.get(ws)} for ws, d in list(self.clients.items())}

    async def show_profile(self, profile_id: str) -> int:
        """Switches every connected phone to this profile, as if it had been chosen there. Returns how many phones there are."""
        if not any(p["id"] == profile_id for p in self.config.get()["profiles"]):
            raise ConfigError("this profile no longer exists")
        await self._broadcast({"t": "profile.show", "id": profile_id})
        return len(self.clients)

    def show_profile_threadsafe(self, profile_id: str) -> None:
        if self.loop:
            asyncio.run_coroutine_threadsafe(self.show_profile(profile_id), self.loop)

    async def _broadcast(self, msg: dict) -> None:
        for ws in list(self.clients):
            try:
                await ws.send_json(msg)
            except (ConnectionResetError, RuntimeError):
                pass

    async def _toggle(self, tile: dict, action: dict, device_id: str):
        """Runs a toggle: 'off' if it is on, else 'on'. With 'sense', the real state is read
        from the PC (e.g. whether the speakers are muted), so the tile is right even when
        the change was made elsewhere."""
        from ..actions.advanced import toggle_branch
        from ..actions.registry import ActionError, ActionResult

        tid, sense = tile["id"], action.get("sense")
        current = self.states.get(tid)
        if sense:
            real = await self.runner.call(self.runner.platform.sensed, sense)
            if real is not None:
                current = real
        try:
            branch = toggle_branch(action, current)
        except ActionError as e:
            return ActionResult(False, 0.0, error=str(e))
        result = await self.runner.run(branch, device=device_id)
        if result.ok:
            new = not current
            if sense:
                real = await self.runner.call(self.runner.platform.sensed, sense)
                if real is not None:
                    new = real
            if self.states.set(tid, new):
                await self._broadcast(self._state_msg())
            result.value = {"on": new}
        return result

    async def _watch_live(self) -> None:
        """While a phone is connected: follow the app in front (automatic profiles) and the real
        state of sensed toggles (mute changed with the keyboard shows up on the phone)."""
        tick = 0
        while True:
            await asyncio.sleep(self.live_interval)
            if not self.clients:
                continue
            tick += 1
            try:
                cfg = self.config.get()
                exe = await self.runner.call(self.runner.platform.foreground_app)
                # The desktop, taskbar and Start menu don't count: clicking them briefly
                # shouldn't flip the deck away from the app you were using.
                if exe and exe not in SHELL_APPS:
                    self.foreground = exe
                    prof = profile_for_app(cfg, exe)
                    if prof != self.auto_profile:
                        log.info("Foreground app %s -> profile %s", exe, prof or "(phone's own choice)")
                        self.auto_profile = prof
                        await self._broadcast(self._profile_msg())
                if tick % 2 == 0:
                    toggles = toggle_tiles(cfg)
                    self.states.prune(set(toggles))
                    senses = {a.get("sense") for a in toggles.values() if a.get("sense")}
                    changed = False
                    for sense in senses:
                        real = await self.runner.call(self.runner.platform.sensed, sense)
                        if real is None:
                            continue
                        for tid, a in toggles.items():
                            if a.get("sense") == sense and self.states.set(tid, real):
                                changed = True
                    if changed:
                        await self._broadcast(self._state_msg())
            except Exception:  # keep watching whatever happens
                log.exception("live watch failed")

    async def _send_config(self, ws: web.WebSocketResponse) -> None:
        cfg = self.config.get()
        await ws.send_json({"t": "config", "revision": cfg["revision"], "config": client_view(cfg)})

    async def _dispatch(self, ws: web.WebSocketResponse, device_id: str, data: dict) -> None:
        t = data.get("t")
        if t == "ping":
            await ws.send_json({"t": "pong", "ts": data.get("ts")})
        elif t == "config.get":
            await self._send_config(ws)
        elif t == "press":
            await self._press(ws, device_id, data)
        elif t == "profile.shown":
            self.shown[ws] = str(data.get("id") or "")[:200]
        elif t == "actions.get":
            self._wants_actions.add(ws)
            await ws.send_json(self._actions_msg())
        elif t in QUESTIONS:
            open_ones = self._questions.setdefault(ws, set())
            if len(open_ones) >= MAX_QUESTIONS:
                await ws.send_json({"t": t, "id": data.get("id"), "ok": False, "error": "Too many questions at once"})
                return
            task = asyncio.create_task(self._answer(ws, t, data))
            open_ones.add(task)
            task.add_done_callback(open_ones.discard)
        elif t == "action.test":
            await self._test_action(ws, device_id, data)
        elif t == "config.put":
            await self._config_put(ws, device_id, data)
        elif t == "icon.put":
            await self._icon_put(ws, data)
        elif t == "icon.get":
            await self._icon_get(ws, data)
        elif t == "vitals.sub":
            if self.vitals is None:
                await ws.send_json({"t": "error", "code": "unsupported", "type": t})
            elif data.get("on", True):
                await self.vitals.subscribe(ws)
            else:
                self.vitals.unsubscribe(ws)
        else:
            await ws.send_json({"t": "error", "code": "unknown_type", "type": t})

    async def _answer(self, ws: web.WebSocketResponse, t: str, data: dict) -> None:
        """Answers a picker's question with a message of the same type and id."""
        head = {"t": t, "id": data.get("id")}
        try:
            if problem := self._library_off():
                raise LibraryError(problem)
            if t == "apps.get":
                self._wants_apps.add(ws)
            reply = {**head, "ok": True, **await self.library.ask(t, data)}
        except LibraryError as e:
            reply = {**head, "ok": False, "error": str(e)}
        except Exception:
            log.exception("Could not answer '%s'", t)
            reply = {**head, "ok": False, "error": "Something went wrong on the PC. The log has the details."}
        try:
            await ws.send_json(reply)
        except (ConnectionResetError, RuntimeError):
            pass

    async def _press(self, ws: web.WebSocketResponse, device_id: str, data: dict) -> None:
        req_id = data.get("id")
        tile = self.config.find_tile(str(data.get("tile", "")))
        if tile is None:
            await ws.send_json({"t": "ack", "id": req_id, "ok": False, "error": "unknown tile"})
            return
        trigger = data.get("trigger", "press")
        action = {"hold": tile.get("holdAction"), "double": tile.get("doubleAction")}.get(trigger)
        action = action or tile.get("action")
        if not action:
            await ws.send_json({"t": "ack", "id": req_id, "ok": False, "error": "tile has no action"})
            return
        result = await self.run_action(tile, action, device_id)
        log.debug("press %s/%s -> ok=%s %.1f ms", tile["id"], trigger, result.ok, result.ms)
        await ws.send_json({
            "t": "ack", "id": req_id, "ok": result.ok, "ms": round(result.ms, 2),
            "error": result.error, "value": result.value,
        })

    async def run_action(self, tile: dict, action: dict, device_id: str = ""):
        """Runs an action as if this tile had been pressed (also used by the companion's Test button)."""
        if isinstance(action, dict) and action.get("type") == "toggle":
            return await self._toggle(tile, action, device_id)
        return await self.runner.run(action, device=device_id)

    async def _test_action(self, ws: web.WebSocketResponse, device_id: str, data: dict) -> None:
        """Runs an action that is being edited on the phone. Only for phones that could save it as well."""
        answer = {"t": "action.tested", "id": data.get("id")}
        action = data.get("action")
        if not self.config.server_settings().get("phone_edit", True):
            answer |= {"ok": False, "error": "Editing from phones is switched off in DeckPad's settings on the PC"}
        elif not isinstance(action, dict):
            answer |= {"ok": False, "error": "nothing to test"}
        else:
            r = await self.run_action({"id": str(data.get("tile") or "_test")}, action, device_id)
            answer |= {"ok": r.ok, "error": r.error, "value": r.value}
        await ws.send_json(answer)

    async def press_from_pc(self, tile_id: str):
        """A tile's PC shortcut was pressed: runs its tap action. Returns (tile, result)."""
        tile = self.config.find_tile(tile_id)
        if tile is None or not tile.get("action"):
            return tile, None
        # Wait until Ctrl, Alt... are up again, or they would mix with keys the action presses.
        await self.runner.call(self.runner.platform.wait_for_modifiers)
        return tile, await self.run_action(tile, tile["action"])

    def _actions_msg(self) -> dict:
        return {"t": "actions", "plugins": self.plugins.catalog() if self.plugins else []}

    async def broadcast_actions(self) -> None:
        for ws in list(self._wants_actions):
            try:
                await ws.send_json(self._actions_msg())
            except (ConnectionResetError, RuntimeError):
                pass

    async def _config_put(self, ws: web.WebSocketResponse, device_id: str, data: dict) -> None:
        """Saves a layout edited on the phone, then pushes it to every connected phone."""
        req_id = data.get("id")
        loop = asyncio.get_running_loop()
        if not self.config.server_settings().get("phone_edit", True):
            await ws.send_json({"t": "config.result", "id": req_id, "ok": False, "code": "invalid",
                                "error": "Editing from phones is switched off in DeckPad's settings on the PC"})
            return
        try:
            saved = await loop.run_in_executor(
                None, self.config.save_from_client, data.get("config"), data.get("base"), bool(data.get("force")),
            )
        except ConflictError as e:
            await ws.send_json({"t": "config.result", "id": req_id, "ok": False, "code": "conflict",
                                "error": str(e), "revision": self.config.revision})
            return
        except ConfigError as e:
            await ws.send_json({"t": "config.result", "id": req_id, "ok": False, "code": "invalid", "error": str(e)})
            return
        log.info("Config saved from '%s' (revision %d)", self.devices.name_of(device_id), saved["revision"])
        await ws.send_json({"t": "config.result", "id": req_id, "ok": True, "revision": saved["revision"]})
        await self.broadcast_config()

    async def _icon_put(self, ws: web.WebSocketResponse, data: dict) -> None:
        req_id = data.get("id")
        if self.icons is None or not self.config.server_settings().get("phone_edit", True):
            await ws.send_json({"t": "icon.saved", "id": req_id, "ok": False, "error": "uploads are switched off on the PC"})
            return
        try:
            raw = base64.b64decode(str(data.get("data", "")), validate=True)
            name = await asyncio.get_running_loop().run_in_executor(
                None, self.icons.put, raw, data.get("kind") == "background")
        except (binascii.Error, ValueError, IconError) as e:
            await ws.send_json({"t": "icon.saved", "id": req_id, "ok": False, "error": str(e)})
            return
        await ws.send_json({"t": "icon.saved", "id": req_id, "ok": True, "icon": f"img:{name}"})

    async def _icon_get(self, ws: web.WebSocketResponse, data: dict) -> None:
        req_id, name = data.get("id"), str(data.get("name", ""))
        try:
            if self.icons is None:
                raise IconError("icons not supported")
            raw = await asyncio.get_running_loop().run_in_executor(None, self.icons.get, name)
        except IconError as e:
            await ws.send_json({"t": "icon", "id": req_id, "name": name, "ok": False, "error": str(e)})
            return
        await ws.send_json({"t": "icon", "id": req_id, "name": name, "ok": True,
                            "data": base64.b64encode(raw).decode("ascii")})

    async def broadcast_config(self) -> None:
        for ws in list(self.clients):
            try:
                await self._send_config(ws)
            except (ConnectionResetError, RuntimeError):
                pass

    async def _watch_config(self) -> None:
        loop = asyncio.get_running_loop()
        while True:
            await asyncio.sleep(self.watch_interval)
            try:
                changed = await loop.run_in_executor(None, self.config.reload_if_changed)
            except Exception:  # keep watching whatever happens
                log.exception("config watch failed")
                continue
            if changed:
                await self.broadcast_config()

    # ---- called from other threads (tray) ----------------------------------------
    def disconnect_device(self, device_id: str | None = None) -> None:
        """Closes connections of one device (or all when None). Thread-safe."""
        if not self.loop:
            return

        async def _close():
            for ws, dev in list(self.clients.items()):
                if device_id is None or dev == device_id:
                    await ws.close(code=CLOSE_REVOKED, message=b"device unpaired")

        asyncio.run_coroutine_threadsafe(_close(), self.loop)

    def push_actions_threadsafe(self) -> None:
        if self.loop:
            asyncio.run_coroutine_threadsafe(self.broadcast_actions(), self.loop)

    def push_apps_threadsafe(self) -> None:
        """Tells phones with an app list that there is a newer one. They ask for it when they need it."""
        async def _tell():
            for ws in list(self._wants_apps):
                try:
                    await ws.send_json({"t": "apps.changed"})
                except (ConnectionResetError, RuntimeError):
                    pass

        if self.loop and self.loop.is_running():
            asyncio.run_coroutine_threadsafe(_tell(), self.loop)

    def push_config_threadsafe(self) -> None:
        if self.loop:
            asyncio.run_coroutine_threadsafe(self.broadcast_config(), self.loop)
