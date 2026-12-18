"""The interface every OS implementation provides."""
from __future__ import annotations

from abc import ABC, abstractmethod

MEDIA_OPS = ("play_pause", "next", "prev", "stop")
VOLUME_OPS = ("up", "down", "set", "mute", "unmute", "toggle_mute", "mic_mute", "mic_unmute", "mic_toggle_mute")


class PlatformError(Exception):
    """An action could not be carried out; the message is shown on the phone."""


class Platform(ABC):
    name = "base"

    def thread_init(self) -> None:
        """Called once in each action worker thread (e.g. to initialise COM)."""

    @abstractmethod
    def open_target(self, target: str) -> None:
        """Open a URL, file or folder with its default handler."""

    @abstractmethod
    def launch(self, path: str, args: list[str], cwd: str | None) -> None:
        """Start a program."""

    @abstractmethod
    def media(self, op: str) -> None:
        """One of MEDIA_OPS."""

    @abstractmethod
    def volume(self, op: str, step: int = 5, value: int | None = None) -> int | None:
        """One of VOLUME_OPS. Returns the new master volume 0-100 when known."""

    @abstractmethod
    def hotkey(self, keys: list[str]) -> None:
        """Press keys together, e.g. ["ctrl", "shift", "esc"]."""

    # ---- M4. Defaults say "not supported" so a new OS module can add them one by one. -------
    def type_text(self, text: str) -> None:
        """Types text as if from a keyboard (any Unicode, newlines become Enter)."""
        raise PlatformError(f"Typing text is not supported on {self.name} yet")

    def window(self, op: str, app: str | None) -> bool:
        """One of WINDOW_OPS on the app's main window (exe name like "spotify.exe"), or on the
        foreground window when app is None. Returns False if no such window exists."""
        raise PlatformError(f"Window control is not supported on {self.name} yet")

    def system(self, op: str, delay: int = 0) -> None:
        """One of SYSTEM_OPS. delay = seconds before shutdown/restart."""
        raise PlatformError(f"System control is not supported on {self.name} yet")

    def sensed(self, name: str) -> bool | None:
        """Real on/off state of something, for toggles (one of SENSES); None = unknown."""
        return None

    def foreground_app(self) -> str | None:
        """Lower-case exe name of the app in front, e.g. "obs64.exe"; None = unknown."""
        return None

    def wait_for_modifiers(self) -> None:
        """Returns once Ctrl, Alt, Shift and Win are released (or after a moment)."""

    def script_flags(self) -> int:
        """subprocess creationflags that hide a script's console window."""
        return 0


WINDOW_OPS = ("focus", "minimize", "maximize", "restore", "close", "toggle_maximize")
SYSTEM_OPS = ("lock", "sleep", "hibernate", "display_off", "shutdown", "restart", "logoff", "cancel_shutdown")
SENSES = ("mute", "mic_mute")
