"""System tray icon and menu."""
from __future__ import annotations

import logging
from typing import TYPE_CHECKING

import pystray
from PIL import Image, ImageDraw

from . import autostart

if TYPE_CHECKING:
    from ..app import DeckPadApp

log = logging.getLogger(__name__)
WM_RBUTTONUP = 0x0205


def make_icon_image(size: int = 64) -> Image.Image:
    img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    d.rounded_rectangle((2, 2, size - 2, size - 2), radius=size // 5, fill=(21, 101, 192, 255))
    gap, pad = size // 12, size // 6
    cell = (size - 2 * pad - gap) // 2
    colors = [(255, 255, 255, 255), (129, 212, 250, 255), (129, 212, 250, 255), (255, 255, 255, 255)]
    for i in range(4):
        x = pad + (i % 2) * (cell + gap)
        y = pad + (i // 2) * (cell + gap)
        d.rounded_rectangle((x, y, x + cell, y + cell), radius=cell // 4, fill=colors[i])
    return img


class _Icon(pystray.Icon):
    """Windows keeps a ready-made copy of the menu, so it is made anew each time it is about to be shown."""

    def _on_notify(self, wparam, lparam):
        if lparam == WM_RBUTTONUP:
            try:
                self.update_menu()
            except Exception:  # an old menu is better than none
                log.exception("Could not refresh the tray menu")
        return super()._on_notify(wparam, lparam)


class Tray:
    def __init__(self, app: "DeckPadApp"):
        self.app = app
        self.icon = _Icon("DeckPadPro", make_icon_image(), "DeckPad Pro", self._menu())

    def _menu(self) -> pystray.Menu:
        Item = pystray.MenuItem
        app = self.app

        def profile_items():
            online = app.server.online().values()
            shown = {d["profile"] for d in online}
            for p in app.config.get()["profiles"]:
                yield Item(p["name"] or p["id"], self._show_profile(p["id"]), radio=True, enabled=bool(online),
                           checked=lambda _, pid=p["id"]: pid in shown)
            if not online:
                yield pystray.Menu.SEPARATOR
                yield Item("Connect a phone to switch", None, enabled=False)

        return pystray.Menu(
            Item(lambda _: app.status_text(), None, enabled=False),
            pystray.Menu.SEPARATOR,
            Item("Open editor", lambda: app.open_companion("layout"), default=True),
            Item("Switch profile", pystray.Menu(profile_items)),
            Item("Pair a phone…", lambda: app.show_pairing()),
            pystray.Menu.SEPARATOR,
            Item("Start with Windows", self._toggle_autostart,
                 checked=lambda _: autostart.is_enabled(), visible=autostart.is_supported()),
            Item("Quit DeckPad Pro", self._quit),
        )

    def _show_profile(self, profile_id: str):
        return lambda: self.app.server.show_profile_threadsafe(profile_id)

    def _toggle_autostart(self, icon, item) -> None:
        try:
            autostart.set_enabled(not autostart.is_enabled())
        except OSError as e:
            log.error("Could not change autostart: %s", e)

    def _quit(self, icon, item) -> None:
        self.quit()

    def quit(self) -> None:
        self.app.stop()
        self.icon.stop()

    def notify(self, text: str) -> None:
        try:
            self.icon.notify(text, "DeckPad Pro")
        except Exception:  # notifications are best-effort
            pass

    def run(self) -> None:
        self.icon.run()
