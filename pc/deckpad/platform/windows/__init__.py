"""Windows implementation."""
from __future__ import annotations

import logging
import os
import shutil
import subprocess

import comtypes

from ..base import Platform, PlatformError
from . import audio, keys, winops

log = logging.getLogger(__name__)

DETACHED_PROCESS = 0x00000008
CREATE_NEW_PROCESS_GROUP = 0x00000200

_MEDIA_VK = {
    "play_pause": keys.VK["media_play_pause"],
    "next": keys.VK["media_next"],
    "prev": keys.VK["media_prev"],
    "stop": keys.VK["media_stop"],
}


class WindowsPlatform(Platform):
    name = "windows"

    def thread_init(self) -> None:
        comtypes.CoInitialize()

    def open_target(self, target: str) -> None:
        try:
            os.startfile(target)  # URLs, ms-settings:, files and folders
        except OSError as e:
            raise PlatformError(f"Windows could not open '{target}': {e.strerror or e}") from e

    def launch(self, path: str, args: list[str], cwd: str | None) -> None:
        resolved = shutil.which(path) if not os.path.isabs(path) else (path if os.path.exists(path) else None)
        try:
            if resolved and resolved.lower().endswith((".exe", ".com", ".bat", ".cmd")):
                subprocess.Popen(
                    [resolved, *args], cwd=cwd or None, close_fds=True,
                    creationflags=DETACHED_PROCESS | CREATE_NEW_PROCESS_GROUP,
                )
            else:
                # Shortcuts (.lnk), App Paths names like "chrome", documents, etc.
                os.startfile(path, arguments=subprocess.list2cmdline(args), cwd=cwd or None)
        except OSError as e:
            raise PlatformError(f"Could not start '{path}': {e.strerror or e}") from e

    def media(self, op: str) -> None:
        vk = _MEDIA_VK.get(op)
        if vk is None:
            raise PlatformError(f"Unknown media op '{op}'")
        keys.press_combo([vk])

    def volume(self, op: str, step: int = 5, value: int | None = None) -> int | None:
        try:
            if op == "up":
                return audio.change_volume(+abs(step))
            if op == "down":
                return audio.change_volume(-abs(step))
            if op == "set":
                if value is None:
                    raise PlatformError("volume 'set' needs a 'value' 0-100")
                return audio.set_volume(value)
            if op in ("mute", "unmute", "toggle_mute"):
                audio.set_mute({"mute": True, "unmute": False, "toggle_mute": None}[op])
                return audio.get_volume()
            if op in ("mic_mute", "mic_unmute", "mic_toggle_mute"):
                state = {"mic_mute": True, "mic_unmute": False, "mic_toggle_mute": None}[op]
                audio.set_mute(state, audio.E_CAPTURE)
                return None
        except comtypes.COMError as e:
            if op.startswith("mic"):
                raise PlatformError("No default microphone found") from e
            # No usable endpoint (rare): fall back to the media volume keys.
            log.warning("Core Audio failed (%s), using volume keys instead", e)
            fallback = {"up": "volume_up", "down": "volume_down", "toggle_mute": "volume_mute"}.get(op)
            if not fallback:
                raise PlatformError(f"Volume control failed: {e}") from e
            keys.press_combo([keys.VK[fallback]])
            return None
        raise PlatformError(f"Unknown volume op '{op}'")

    def hotkey(self, key_names: list[str]) -> None:
        if not key_names:
            raise PlatformError("hotkey needs at least one key")
        keys.press_combo([keys.vk_of(k) for k in key_names])

    def type_text(self, text: str) -> None:
        keys.type_text(text)

    def window(self, op: str, app: str | None) -> bool:
        return winops.window_op(op, app)

    def system(self, op: str, delay: int = 0) -> None:
        winops.system_op(op, delay)

    def sensed(self, name: str) -> bool | None:
        try:
            if name == "mute":
                return bool(audio.endpoint_volume(audio.E_RENDER).GetMute())
            if name == "mic_mute":
                return bool(audio.endpoint_volume(audio.E_CAPTURE).GetMute())
        except comtypes.COMError:
            return None  # no such device
        return None

    def foreground_app(self) -> str | None:
        return winops.foreground_app()

    def wait_for_modifiers(self) -> None:
        keys.wait_for_modifiers()

    def script_flags(self) -> int:
        return winops.CREATE_NO_WINDOW
