"""Logs actions instead of doing them. Start with --dry-run to test safely."""
from __future__ import annotations

import logging

from .base import Platform

log = logging.getLogger(__name__)


class DryRunPlatform(Platform):
    name = "dry-run"

    def __init__(self):
        self.calls: list[tuple] = []
        # Tests set these to simulate the PC's state.
        self.senses: dict[str, bool] = {}
        self.foreground: str | None = None

    def _rec(self, *call) -> None:
        self.calls.append(call)
        log.info("[dry-run] %s", call)

    def open_target(self, target):
        self._rec("open_target", target)

    def launch(self, path, args, cwd):
        self._rec("launch", path, tuple(args), cwd)

    def media(self, op):
        self._rec("media", op)

    def volume(self, op, step=5, value=None):
        self._rec("volume", op, step, value)
        return None

    def hotkey(self, keys):
        self._rec("hotkey", tuple(keys))

    def type_text(self, text):
        self._rec("type_text", text)

    def window(self, op, app):
        self._rec("window", op, app)
        return True

    def system(self, op, delay=0):
        self._rec("system", op, delay)

    def sensed(self, name):
        return self.senses.get(name)

    def foreground_app(self):
        return self.foreground
