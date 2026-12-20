"""Media buttons for one chosen app, through the same Windows service that fills the volume flyout.

Windows.Media.Control is a WinRT API. DeckPad needs only a few of its calls, so they are made directly: every WinRT
object is a COM pointer whose methods follow a fixed order (6 = the first after IInspectable's own).
"""
from __future__ import annotations

import ctypes
import time
from ctypes import POINTER, byref, c_int, c_uint32, c_void_p

import comtypes
from comtypes import GUID, IUnknown

from ..base import PlatformError
from . import shellicons

combase = ctypes.WinDLL("combase")
combase.WindowsCreateString.argtypes = (ctypes.c_wchar_p, c_uint32, POINTER(c_void_p))
combase.WindowsDeleteString.argtypes = (c_void_p,)
combase.WindowsGetStringRawBuffer.argtypes = (c_void_p, POINTER(c_uint32))
combase.WindowsGetStringRawBuffer.restype = ctypes.c_wchar_p
combase.RoGetActivationFactory.argtypes = (c_void_p, POINTER(GUID), c_void_p)

CLASS = "Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager"
IID_STATICS = GUID("{2050c4ee-11a0-57de-aed7-c97c70338245}")
IID_ASYNC_INFO = GUID("{00000036-0000-0000-C000-000000000046}")

# Method numbers
REQUEST_ASYNC = 6                                           # statics
GET_SESSIONS = 7                                            # manager
GET_AT, GET_SIZE = 6, 7                                     # list
GET_APP, TRY_PROPERTIES, GET_PLAYBACK = 6, 7, 9             # session
GET_STATUS = 7                                              # playback info, and IAsyncInfo
GET_TITLE, GET_ARTIST = 6, 9                                # media properties
GET_RESULTS = 8                                             # async operation
OPS = {"stop": 12, "next": 16, "prev": 17, "play_pause": 20}
PLAYING = 4


def _call(obj, index: int, *args) -> None:
    """Calls method `index` of a COM object; raises OSError when it fails."""
    table = ctypes.cast(obj, POINTER(POINTER(c_void_p))).contents
    types = [c_void_p] + [a[0] for a in args]
    fn = ctypes.WINFUNCTYPE(ctypes.HRESULT, *types)(table[index])
    fn(obj, *(a[1] for a in args))


def _object(obj, index: int, *args):
    """The COM object a method returns, or None. Released with the Python object."""
    out = POINTER(IUnknown)()
    _call(obj, index, *args, (c_void_p, byref(out)))
    return out or None


def _number(obj, index: int, kind=c_int) -> int:
    out = kind()
    _call(obj, index, (c_void_p, byref(out)))
    return out.value


def _text(obj, index: int) -> str:
    h = c_void_p()
    _call(obj, index, (c_void_p, byref(h)))
    try:
        return combase.WindowsGetStringRawBuffer(h, None) or ""
    finally:
        combase.WindowsDeleteString(h)


def _finish(op, timeout: float = 2.0) -> None:
    """Waits for an async operation."""
    info = POINTER(IUnknown)()
    _call(op, 0, (c_void_p, byref(IID_ASYNC_INFO)), (c_void_p, byref(info)))
    end = time.monotonic() + timeout
    while _number(info, GET_STATUS) == 0:
        if time.monotonic() > end:
            raise OSError("Windows' media service doesn't answer")
        time.sleep(0.005)


def _sessions() -> list:
    name, factory = c_void_p(), POINTER(IUnknown)()
    combase.WindowsCreateString(CLASS, len(CLASS), byref(name))
    try:
        hr = combase.RoGetActivationFactory(name, byref(IID_STATICS), byref(factory))
    finally:
        combase.WindowsDeleteString(name)
    if hr < 0:
        raise OSError("this Windows version has no media service")
    op = _object(factory, REQUEST_ASYNC)
    _finish(op)
    manager = _object(op, GET_RESULTS)
    found = _object(manager, GET_SESSIONS) if manager else None
    count = _number(found, GET_SIZE, c_uint32) if found else 0
    return [_object(found, GET_AT, (c_uint32, i)) for i in range(count)]


def _is_playing(session) -> bool:
    try:
        return _number(_object(session, GET_PLAYBACK), GET_STATUS) == PLAYING
    except (OSError, ValueError, comtypes.COMError):
        return False


def media_apps() -> list[dict]:
    """[{app, name, title, playing}] of the apps that have something to play, the playing ones first."""
    out: dict[str, dict] = {}
    try:
        for s in _sessions():
            app, title = _text(s, GET_APP), ""
            try:
                op = _object(s, TRY_PROPERTIES)
                _finish(op)
                props = _object(op, GET_RESULTS)
                title = " · ".join(t for t in (_text(props, GET_TITLE), _text(props, GET_ARTIST)) if t)
            except (OSError, ValueError, comtypes.COMError):
                pass                                        # the app may just have closed
            entry = {"app": app, "name": shellicons.app_name(app), "title": title, "playing": _is_playing(s)}
            if app and (app not in out or entry["playing"]):
                out[app] = entry
    except (OSError, comtypes.COMError):
        return []
    return sorted(out.values(), key=lambda a: (not a["playing"], a["name"].casefold()))


def media_op(op: str, app: str) -> None:
    """Sends play/pause, next, prev or stop to this app only."""
    try:
        own = [s for s in _sessions() if _text(s, GET_APP) == app]
        own.sort(key=lambda s: not _is_playing(s))
        if not own:
            raise PlatformError(f"{shellicons.app_name(app)} has nothing to play right now")
        _finish(_object(own[0], OPS[op]))
    except (OSError, comtypes.COMError) as e:
        raise PlatformError(f"The media app didn't answer: {e}") from e
