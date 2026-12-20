"""Logs actions instead of doing them. Start with --dry-run to test safely."""
from __future__ import annotations

import logging

from .base import Platform

log = logging.getLogger(__name__)


class DryRunPlatform(Platform):
    name = "dry-run"

    def __init__(self, reader: Platform | None = None):
        self.reader = reader          # answers questions that change nothing, e.g. which apps there are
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

    def media(self, op, app=None):
        self._rec("media", op, *([app] if app else []))

    def set_audio_output(self, device):
        self._rec("audio_output", device)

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

    def thread_init(self):
        if self.reader:
            self.reader.thread_init()

    def scan_apps(self, folders):
        return self.reader.scan_apps(folders) if self.reader else []

    def shell_icon(self, target):
        return self.reader.shell_icon(target) if self.reader else None

    def program_name(self, path):
        return self.reader.program_name(path) if self.reader else ""

    def known_folder(self, name):
        return self.reader.known_folder(name) if self.reader else None

    def open_windows(self):
        return self.reader.open_windows() if self.reader else []

    def audio_outputs(self):
        return self.reader.audio_outputs() if self.reader else []

    def media_apps(self):
        return self.reader.media_apps() if self.reader else []

    def record_keys(self, cancel, timeout):
        return self.reader.record_keys(cancel, timeout) if self.reader else super().record_keys(cancel, timeout)

    def link_target(self, path):
        return self.reader.link_target(path) if self.reader else ""
