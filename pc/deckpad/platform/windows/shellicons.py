"""The icon Windows shows for a program, shortcut, Store app or any other file, as a PIL image."""
from __future__ import annotations

import ctypes
from ctypes import HRESULT, POINTER, byref, c_void_p, wintypes

import comtypes
from comtypes import COMMETHOD, GUID, IUnknown
from PIL import Image

SIIGBF_ICONONLY = 0x4
SIZE_PX = 256

shell32 = ctypes.OleDLL("shell32")
gdi32 = ctypes.WinDLL("gdi32")
user32 = ctypes.WinDLL("user32")


class BITMAP(ctypes.Structure):
    _fields_ = [("bmType", wintypes.LONG), ("bmWidth", wintypes.LONG), ("bmHeight", wintypes.LONG),
                ("bmWidthBytes", wintypes.LONG), ("bmPlanes", wintypes.WORD), ("bmBitsPixel", wintypes.WORD),
                ("bmBits", c_void_p)]


class BITMAPINFOHEADER(ctypes.Structure):
    _fields_ = [("biSize", wintypes.DWORD), ("biWidth", wintypes.LONG), ("biHeight", wintypes.LONG),
                ("biPlanes", wintypes.WORD), ("biBitCount", wintypes.WORD), ("biCompression", wintypes.DWORD),
                ("biSizeImage", wintypes.DWORD), ("biXPelsPerMeter", wintypes.LONG),
                ("biYPelsPerMeter", wintypes.LONG), ("biClrUsed", wintypes.DWORD), ("biClrImportant", wintypes.DWORD)]


class IShellItemImageFactory(IUnknown):
    _iid_ = GUID("{BCC18B79-BA16-442F-80C4-8A59C30C463B}")
    _methods_ = [COMMETHOD([], HRESULT, "GetImage", (["in"], wintypes.SIZE, "size"), (["in"], ctypes.c_int, "flags"),
                           (["out"], POINTER(wintypes.HBITMAP), "phbm"))]


class IShellItem(IUnknown):
    _iid_ = GUID("{43826D1E-E718-42EE-BC55-A1E261C37BFE}")
    _methods_ = [COMMETHOD([], HRESULT, "BindToHandler", (["in"], c_void_p), (["in"], c_void_p), (["in"], c_void_p),
                           (["in"], c_void_p)),
                 COMMETHOD([], HRESULT, "GetParent", (["in"], c_void_p)),
                 COMMETHOD([], HRESULT, "GetDisplayName", (["in"], ctypes.c_int, "form"),
                           (["out"], POINTER(c_void_p), "name"))]


shell32.SHCreateItemFromParsingName.argtypes = (wintypes.LPCWSTR, c_void_p, POINTER(GUID), c_void_p)
gdi32.GetObjectW.argtypes = (wintypes.HANDLE, ctypes.c_int, c_void_p)
gdi32.GetDIBits.argtypes = (wintypes.HDC, wintypes.HBITMAP, wintypes.UINT, wintypes.UINT, c_void_p, c_void_p,
                            wintypes.UINT)
gdi32.DeleteObject.argtypes = (wintypes.HANDLE,)
user32.GetDC.argtypes = (wintypes.HWND,)
user32.GetDC.restype = wintypes.HDC
user32.ReleaseDC.argtypes = (wintypes.HWND, wintypes.HDC)


def _to_image(hbm) -> Image.Image | None:
    bm = BITMAP()
    if not gdi32.GetObjectW(hbm, ctypes.sizeof(bm), byref(bm)):
        return None
    w, h = bm.bmWidth, abs(bm.bmHeight)
    info = BITMAPINFOHEADER(ctypes.sizeof(BITMAPINFOHEADER), w, -h, 1, 32, 0, 0, 0, 0, 0, 0)
    buf = ctypes.create_string_buffer(w * h * 4)
    dc = user32.GetDC(None)
    try:
        if not gdi32.GetDIBits(dc, hbm, 0, h, buf, byref(info), 0):
            return None
    finally:
        user32.ReleaseDC(None, dc)
    raw = buf.raw
    if not any(raw[3::4]):      # an old icon without transparency
        return Image.frombuffer("RGB", (w, h), raw, "raw", "BGRX", 0, 1).convert("RGBA")
    # Windows multiplies the colours by their opacity; "RGBa" undoes that.
    return Image.frombuffer("RGBa", (w, h), raw, "raw", "BGRa", 0, 1).convert("RGBA")


def _trim(img: Image.Image) -> Image.Image:
    """Old programs only have a small icon, which Windows puts in a large empty square with a thin frame."""
    edge = img.width // 32
    box = img.getchannel("A").crop((edge, edge, img.width - edge, img.height - edge)).getbbox()
    if not box:
        return img
    box = tuple(v + edge for v in box)
    side = max(box[2] - box[0], box[3] - box[1])
    if side > img.width * 0.6:
        return img
    cx, cy = (box[0] + box[2]) // 2, (box[1] + box[3]) // 2
    half = side // 2 + 2
    return img.crop((cx - half, cy - half, cx + half, cy + half))


def app_name(appid: str) -> str:
    """The name Windows shows for an app id such as "SpotifyAB.SpotifyMusic_zpdnekdrzrea0!Spotify"."""
    item = POINTER(IShellItem)()
    try:
        shell32.SHCreateItemFromParsingName(f"shell:AppsFolder\\{appid}", None, byref(IShellItem._iid_), byref(item))
        raw = item.GetDisplayName(0)
        try:
            return ctypes.wstring_at(raw)
        finally:
            ctypes.windll.ole32.CoTaskMemFree(c_void_p(raw))
    except (OSError, comtypes.COMError):
        stem = appid.rsplit("!", 1)[-1].rsplit("\\", 1)[-1]
        return stem[:-4] if stem.lower().endswith(".exe") else stem


def shell_icon(target: str, size: int = SIZE_PX) -> Image.Image | None:
    """target: a file path or "shell:AppsFolder\\<app id>". The thread needs COM. None = no icon."""
    factory = POINTER(IShellItemImageFactory)()
    try:
        shell32.SHCreateItemFromParsingName(target, None, byref(IShellItemImageFactory._iid_), byref(factory))
        hbm = factory.GetImage(wintypes.SIZE(size, size), SIIGBF_ICONONLY)
    except (OSError, comtypes.COMError):
        return None
    try:
        img = _to_image(hbm)
    finally:
        gdi32.DeleteObject(hbm)
    return _trim(img) if img and img.getchannel("A").getbbox() else None
