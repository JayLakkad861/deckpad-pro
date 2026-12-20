"""Records one keyboard shortcut, so nobody has to type key names.

Runs only while somebody on the phone asked for it, for a few seconds at most, and returns a single combination.
The keys go nowhere else meanwhile: recording Win+L doesn't lock the PC. They are never written to the log.
"""
from __future__ import annotations

import ctypes
import threading
import time
from ctypes import wintypes

from ..base import PlatformError
from .keys import ULONG_PTR, VK

user32 = ctypes.WinDLL("user32", use_last_error=True)
kernel32 = ctypes.WinDLL("kernel32", use_last_error=True)

WH_KEYBOARD_LL = 13
WM_KEYDOWN, WM_SYSKEYDOWN = 0x0100, 0x0104
LLKHF_INJECTED = 0x10
QS_ALLINPUT = 0x04FF
PM_REMOVE = 1
MODIFIERS = ("ctrl", "shift", "alt", "win")
_SIDES = {0xA0: "shift", 0xA1: "shift", 0xA2: "ctrl", 0xA3: "ctrl", 0xA4: "alt", 0xA5: "alt", 0x5B: "win", 0x5C: "win"}


class KBDLLHOOKSTRUCT(ctypes.Structure):
    _fields_ = [("vkCode", wintypes.DWORD), ("scanCode", wintypes.DWORD), ("flags", wintypes.DWORD),
                ("time", wintypes.DWORD), ("dwExtraInfo", ULONG_PTR)]


HOOKPROC = ctypes.WINFUNCTYPE(ctypes.c_ssize_t, ctypes.c_int, wintypes.WPARAM, wintypes.LPARAM)
user32.SetWindowsHookExW.argtypes = (ctypes.c_int, HOOKPROC, wintypes.HINSTANCE, wintypes.DWORD)
user32.SetWindowsHookExW.restype = wintypes.HANDLE
user32.UnhookWindowsHookEx.argtypes = (wintypes.HANDLE,)
user32.CallNextHookEx.argtypes = (wintypes.HANDLE, ctypes.c_int, wintypes.WPARAM, wintypes.LPARAM)
user32.CallNextHookEx.restype = ctypes.c_ssize_t
kernel32.GetModuleHandleW.argtypes = (wintypes.LPCWSTR,)
kernel32.GetModuleHandleW.restype = wintypes.HMODULE

_names: dict[int, str] = {}
for _name, _vk in VK.items():           # the first name in the table is the usual one
    _names.setdefault(_vk, _name)
_names.update(_SIDES)


def key_name(vk: int) -> str | None:
    return _names.get(vk)


class Combo:
    """Collects a combination from key events: done when every key is up again."""

    def __init__(self):
        self._down: set[int] = set()
        self._names: list[str] = []
        self.done = False

    def event(self, vk: int, down: bool) -> bool:
        """True = this key belongs to the recording and must not reach other programs."""
        if down:
            if self.done:
                return True
            self._down.add(vk)
            name = key_name(vk)
            if name and name not in self._names:
                self._names.append(name)
            return True
        if vk not in self._down:
            return False                # was already held when recording began
        self._down.discard(vk)
        self.done = not self._down and bool(self._names)
        return True

    def keys(self) -> list[str]:
        return [m for m in MODIFIERS if m in self._names] + [k for k in self._names if k not in MODIFIERS]


def record(cancel: threading.Event, timeout: float) -> list[str]:
    """The next combination pressed on the PC's keyboard; [] = nothing was pressed in time."""
    combo = Combo()

    @HOOKPROC
    def hook(code, wparam, lparam):
        if code == 0:
            k = ctypes.cast(lparam, ctypes.POINTER(KBDLLHOOKSTRUCT)).contents
            # Keys sent by programs (DeckPad's own buttons too) are left alone.
            if not k.flags & LLKHF_INJECTED and combo.event(k.vkCode, wparam in (WM_KEYDOWN, WM_SYSKEYDOWN)):
                return 1
        return user32.CallNextHookEx(None, code, wparam, lparam)

    handle = user32.SetWindowsHookExW(WH_KEYBOARD_LL, hook, kernel32.GetModuleHandleW(None), 0)
    if not handle:
        raise PlatformError("Windows doesn't allow recording keys right now")
    try:
        msg, end = wintypes.MSG(), time.monotonic() + timeout
        while not combo.done and not cancel.is_set() and time.monotonic() < end:
            # Windows calls the hook while this thread waits for messages.
            user32.MsgWaitForMultipleObjects(0, None, False, 50, QS_ALLINPUT)
            while user32.PeekMessageW(ctypes.byref(msg), None, 0, 0, PM_REMOVE):
                pass
    finally:
        user32.UnhookWindowsHookEx(handle)
    return combo.keys() if combo.done else []
