"""Top-level windows, the foreground app, and power actions through user32/powrprof."""
from __future__ import annotations

import ctypes
import subprocess
from ctypes import wintypes

from ..base import PlatformError
from . import keys

user32 = ctypes.WinDLL("user32", use_last_error=True)
kernel32 = ctypes.WinDLL("kernel32", use_last_error=True)
powrprof = ctypes.WinDLL("powrprof", use_last_error=True)

WNDENUMPROC = ctypes.WINFUNCTYPE(wintypes.BOOL, wintypes.HWND, wintypes.LPARAM)
user32.EnumWindows.argtypes = (WNDENUMPROC, wintypes.LPARAM)
user32.IsWindowVisible.argtypes = (wintypes.HWND,)
user32.GetWindow.argtypes = (wintypes.HWND, wintypes.UINT)
user32.GetWindow.restype = wintypes.HWND
user32.GetWindowTextLengthW.argtypes = (wintypes.HWND,)
user32.GetWindowThreadProcessId.argtypes = (wintypes.HWND, ctypes.POINTER(wintypes.DWORD))
user32.GetForegroundWindow.restype = wintypes.HWND
user32.ShowWindow.argtypes = (wintypes.HWND, ctypes.c_int)
user32.IsIconic.argtypes = (wintypes.HWND,)
user32.IsZoomed.argtypes = (wintypes.HWND,)
user32.SetForegroundWindow.argtypes = (wintypes.HWND,)
user32.PostMessageW.argtypes = (wintypes.HWND, wintypes.UINT, wintypes.WPARAM, wintypes.LPARAM)
kernel32.OpenProcess.argtypes = (wintypes.DWORD, wintypes.BOOL, wintypes.DWORD)
kernel32.OpenProcess.restype = wintypes.HANDLE
kernel32.QueryFullProcessImageNameW.argtypes = (wintypes.HANDLE, wintypes.DWORD, wintypes.LPWSTR,
                                                 ctypes.POINTER(wintypes.DWORD))
kernel32.CloseHandle.argtypes = (wintypes.HANDLE,)
powrprof.SetSuspendState.argtypes = (wintypes.BOOLEAN, wintypes.BOOLEAN, wintypes.BOOLEAN)

dwmapi = ctypes.WinDLL("dwmapi")
dwmapi.DwmGetWindowAttribute.argtypes = (wintypes.HWND, wintypes.DWORD, ctypes.c_void_p, wintypes.DWORD)
user32.EnumChildWindows.argtypes = (wintypes.HWND, WNDENUMPROC, wintypes.LPARAM)
user32.GetWindowLongW.argtypes = (wintypes.HWND, ctypes.c_int)
user32.GetWindowTextW.argtypes = (wintypes.HWND, wintypes.LPWSTR, ctypes.c_int)

GW_OWNER = 4
GWL_EXSTYLE, WS_EX_TOOLWINDOW = -20, 0x80
DWMWA_CLOAKED = 14
FRAME_HOST = "applicationframehost.exe"
SW_MAXIMIZE, SW_MINIMIZE, SW_RESTORE = 3, 6, 9
WM_CLOSE, WM_SYSCOMMAND = 0x0010, 0x0112
SC_MONITORPOWER = 0xF170
HWND_BROADCAST = 0xFFFF
PROCESS_QUERY_LIMITED_INFORMATION = 0x1000
CREATE_NO_WINDOW = 0x08000000


def path_of_window(hwnd) -> str | None:
    pid = wintypes.DWORD()
    user32.GetWindowThreadProcessId(hwnd, ctypes.byref(pid))
    if not pid.value:
        return None
    h = kernel32.OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION, False, pid.value)
    if not h:
        return None
    try:
        size = wintypes.DWORD(1024)
        buf = ctypes.create_unicode_buffer(size.value)
        if not kernel32.QueryFullProcessImageNameW(h, 0, buf, ctypes.byref(size)):
            return None
        return buf.value
    finally:
        kernel32.CloseHandle(h)


def exe_of_window(hwnd) -> str | None:
    path = path_of_window(hwnd)
    return path.rsplit("\\", 1)[-1].lower() if path else None


def app_path_of_window(hwnd) -> str | None:
    """Like path_of_window, but for a Store app the app itself, not the frame Windows draws around it."""
    path = path_of_window(hwnd)
    if not path or not path.lower().endswith("\\" + FRAME_HOST):
        return path
    inner = []

    @WNDENUMPROC
    def cb(child, _):
        p = path_of_window(child)
        if p and not p.lower().endswith("\\" + FRAME_HOST):
            inner.append(p)
        return not inner

    user32.EnumChildWindows(hwnd, cb, 0)
    return inner[0] if inner else None


def _is_app_window(hwnd) -> bool:
    """Visible, un-owned and titled."""
    return bool(user32.IsWindowVisible(hwnd) and not user32.GetWindow(hwnd, GW_OWNER)
                and user32.GetWindowTextLengthW(hwnd) > 0)


def open_windows() -> list[dict]:
    """[{app, path, title}], front-most first, one per app."""
    found: dict[str, dict] = {}

    @WNDENUMPROC
    def cb(hwnd, _):
        cloaked = wintypes.DWORD()
        dwmapi.DwmGetWindowAttribute(hwnd, DWMWA_CLOAKED, ctypes.byref(cloaked), ctypes.sizeof(cloaked))
        if (not _is_app_window(hwnd) or cloaked.value
                or user32.GetWindowLongW(hwnd, GWL_EXSTYLE) & WS_EX_TOOLWINDOW):
            return True
        title = ctypes.create_unicode_buffer(256)
        user32.GetWindowTextW(hwnd, title, 256)
        path = app_path_of_window(hwnd)
        if path and title.value != "Program Manager":          # the desktop
            app = path.rsplit("\\", 1)[-1].lower()
            found.setdefault(app, {"app": app, "path": path, "title": title.value})
        return True

    user32.EnumWindows(cb, 0)
    return list(found.values())


def foreground_app() -> str | None:
    hwnd = user32.GetForegroundWindow()
    return exe_of_window(hwnd) if hwnd else None


def app_windows(exe: str) -> list:
    """Visible, un-owned, titled top-level windows of the app, front-most first."""
    exe = exe.lower()
    if not exe.endswith(".exe"):
        exe += ".exe"
    found = []

    @WNDENUMPROC
    def cb(hwnd, _):
        if _is_app_window(hwnd):
            own = exe_of_window(hwnd)
            if own == exe or (own == FRAME_HOST and (app_path_of_window(hwnd) or "").lower().endswith("\\" + exe)):
                found.append(hwnd)
        return True

    user32.EnumWindows(cb, 0)
    return found


def bring_to_front(hwnd) -> None:
    if user32.IsIconic(hwnd):
        user32.ShowWindow(hwnd, SW_RESTORE)
    # Windows only lets the app that received the last input take the foreground. Tapping Alt
    # counts as input from us, which makes SetForegroundWindow work from the background.
    keys.press_combo([keys.VK["alt"]])
    if not user32.SetForegroundWindow(hwnd):
        raise PlatformError("Windows refused to bring the window to the front")


def window_op(op: str, app: str | None) -> bool:
    if app:
        wins = app_windows(app)
        if not wins:
            return False
        hwnd = wins[0]
    else:
        hwnd = user32.GetForegroundWindow()
        if not hwnd:
            return False
    if op == "focus":
        bring_to_front(hwnd)
    elif op == "minimize":
        user32.ShowWindow(hwnd, SW_MINIMIZE)
    elif op == "maximize":
        user32.ShowWindow(hwnd, SW_MAXIMIZE)
    elif op == "restore":
        user32.ShowWindow(hwnd, SW_RESTORE)
    elif op == "toggle_maximize":
        user32.ShowWindow(hwnd, SW_RESTORE if user32.IsZoomed(hwnd) else SW_MAXIMIZE)
    elif op == "close":
        user32.PostMessageW(hwnd, WM_CLOSE, 0, 0)
    else:
        raise PlatformError(f"Unknown window op '{op}'")
    return True


def system_op(op: str, delay: int) -> None:
    delay = max(0, min(int(delay), 600))
    if op == "lock":
        if not user32.LockWorkStation():
            raise PlatformError("Could not lock the PC")
    elif op in ("sleep", "hibernate"):
        if not powrprof.SetSuspendState(op == "hibernate", False, False):
            raise PlatformError(f"Windows refused to {op}"
                                + (" (is hibernation turned on? `powercfg /hibernate on`)" if op == "hibernate" else ""))
    elif op == "display_off":
        # Post (not Send): sending to every window would wait for hung apps.
        user32.PostMessageW(HWND_BROADCAST, WM_SYSCOMMAND, SC_MONITORPOWER, 2)
    elif op in ("shutdown", "restart", "logoff", "cancel_shutdown"):
        args = {"shutdown": ["/s", "/t", str(delay)], "restart": ["/r", "/t", str(delay)],
                "logoff": ["/l"], "cancel_shutdown": ["/a"]}[op]
        r = subprocess.run(["shutdown.exe", *args], capture_output=True, text=True,
                           creationflags=CREATE_NO_WINDOW, timeout=10)
        if r.returncode != 0:
            msg = (r.stderr or r.stdout).strip() or f"exit code {r.returncode}"
            raise PlatformError(f"shutdown {' '.join(args)} failed: {msg}")
    else:
        raise PlatformError(f"Unknown system op '{op}'")
