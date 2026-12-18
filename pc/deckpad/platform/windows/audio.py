"""Master volume and microphone mute through Windows Core Audio (IAudioEndpointVolume).

The COM interfaces are declared here directly with comtypes, so DeckPad does not depend
on a third-party wrapper whose API changes between versions.
"""
from __future__ import annotations

from ctypes import HRESULT, POINTER, c_float, c_void_p
from ctypes.wintypes import BOOL, DWORD, LPCWSTR, LPWSTR, UINT

import comtypes
from comtypes import CLSCTX_ALL, COMMETHOD, GUID, IUnknown

E_RENDER, E_CAPTURE = 0, 1
E_CONSOLE = 0


class IAudioEndpointVolume(IUnknown):
    _iid_ = GUID("{5CDF2C82-841E-4546-9722-0CF74078229A}")
    _methods_ = [
        COMMETHOD([], HRESULT, "RegisterControlChangeNotify", (["in"], c_void_p, "pNotify")),
        COMMETHOD([], HRESULT, "UnregisterControlChangeNotify", (["in"], c_void_p, "pNotify")),
        COMMETHOD([], HRESULT, "GetChannelCount", (["out"], POINTER(UINT), "pnChannelCount")),
        COMMETHOD([], HRESULT, "SetMasterVolumeLevel",
                  (["in"], c_float, "fLevelDB"), (["in"], POINTER(GUID), "pguidEventContext")),
        COMMETHOD([], HRESULT, "SetMasterVolumeLevelScalar",
                  (["in"], c_float, "fLevel"), (["in"], POINTER(GUID), "pguidEventContext")),
        COMMETHOD([], HRESULT, "GetMasterVolumeLevel", (["out"], POINTER(c_float), "pfLevelDB")),
        COMMETHOD([], HRESULT, "GetMasterVolumeLevelScalar", (["out"], POINTER(c_float), "pfLevel")),
        COMMETHOD([], HRESULT, "SetChannelVolumeLevel",
                  (["in"], UINT, "nChannel"), (["in"], c_float, "fLevelDB"),
                  (["in"], POINTER(GUID), "pguidEventContext")),
        COMMETHOD([], HRESULT, "SetChannelVolumeLevelScalar",
                  (["in"], UINT, "nChannel"), (["in"], c_float, "fLevel"),
                  (["in"], POINTER(GUID), "pguidEventContext")),
        COMMETHOD([], HRESULT, "GetChannelVolumeLevel",
                  (["in"], UINT, "nChannel"), (["out"], POINTER(c_float), "pfLevelDB")),
        COMMETHOD([], HRESULT, "GetChannelVolumeLevelScalar",
                  (["in"], UINT, "nChannel"), (["out"], POINTER(c_float), "pfLevel")),
        COMMETHOD([], HRESULT, "SetMute", (["in"], BOOL, "bMute"), (["in"], POINTER(GUID), "pguidEventContext")),
        COMMETHOD([], HRESULT, "GetMute", (["out"], POINTER(BOOL), "pbMute")),
        COMMETHOD([], HRESULT, "GetVolumeStepInfo",
                  (["out"], POINTER(UINT), "pnStep"), (["out"], POINTER(UINT), "pnStepCount")),
        COMMETHOD([], HRESULT, "VolumeStepUp", (["in"], POINTER(GUID), "pguidEventContext")),
        COMMETHOD([], HRESULT, "VolumeStepDown", (["in"], POINTER(GUID), "pguidEventContext")),
        COMMETHOD([], HRESULT, "QueryHardwareSupport", (["out"], POINTER(DWORD), "pdwHardwareSupportMask")),
        COMMETHOD([], HRESULT, "GetVolumeRange",
                  (["out"], POINTER(c_float), "pflVolumeMindB"), (["out"], POINTER(c_float), "pflVolumeMaxdB"),
                  (["out"], POINTER(c_float), "pflVolumeIncrementdB")),
    ]


class IMMDevice(IUnknown):
    _iid_ = GUID("{D666063F-1587-4E43-81F1-B948E807363F}")
    _methods_ = [
        COMMETHOD([], HRESULT, "Activate",
                  (["in"], POINTER(GUID), "iid"), (["in"], DWORD, "dwClsCtx"),
                  (["in"], c_void_p, "pActivationParams"), (["out"], POINTER(POINTER(IUnknown)), "ppInterface")),
        COMMETHOD([], HRESULT, "OpenPropertyStore", (["in"], DWORD, "stgmAccess"),
                  (["out"], POINTER(c_void_p), "ppProperties")),
        COMMETHOD([], HRESULT, "GetId", (["out"], POINTER(LPWSTR), "ppstrId")),
        COMMETHOD([], HRESULT, "GetState", (["out"], POINTER(DWORD), "pdwState")),
    ]


class IMMDeviceEnumerator(IUnknown):
    _iid_ = GUID("{A95664D2-9614-4F35-A746-DE8DB63617E6}")
    _methods_ = [
        COMMETHOD([], HRESULT, "EnumAudioEndpoints", (["in"], DWORD, "dataFlow"), (["in"], DWORD, "dwStateMask"),
                  (["out"], POINTER(c_void_p), "ppDevices")),
        COMMETHOD([], HRESULT, "GetDefaultAudioEndpoint", (["in"], DWORD, "dataFlow"), (["in"], DWORD, "role"),
                  (["out"], POINTER(POINTER(IMMDevice)), "ppEndpoint")),
        COMMETHOD([], HRESULT, "GetDevice", (["in"], LPCWSTR, "pwstrId"),
                  (["out"], POINTER(POINTER(IMMDevice)), "ppDevice")),
        COMMETHOD([], HRESULT, "RegisterEndpointNotificationCallback", (["in"], c_void_p, "pClient")),
        COMMETHOD([], HRESULT, "UnregisterEndpointNotificationCallback", (["in"], c_void_p, "pClient")),
    ]


CLSID_MMDeviceEnumerator = GUID("{BCDE0395-E52F-467C-8E3D-C4579291692E}")


def endpoint_volume(flow: int = E_RENDER) -> IAudioEndpointVolume:
    """The default speaker (E_RENDER) or microphone (E_CAPTURE). Looked up on every call
    so that switching the default device in Windows is picked up immediately."""
    enumerator = comtypes.CoCreateInstance(CLSID_MMDeviceEnumerator, IMMDeviceEnumerator, CLSCTX_ALL)
    device = enumerator.GetDefaultAudioEndpoint(flow, E_CONSOLE)
    unk = device.Activate(IAudioEndpointVolume._iid_, CLSCTX_ALL, None)
    return unk.QueryInterface(IAudioEndpointVolume)


def get_volume() -> int:
    return round(endpoint_volume().GetMasterVolumeLevelScalar() * 100)


def set_volume(percent: int) -> int:
    level = max(0, min(100, int(percent)))
    ev = endpoint_volume()
    ev.SetMasterVolumeLevelScalar(level / 100.0, None)
    if level > 0 and ev.GetMute():
        ev.SetMute(False, None)
    return level


def change_volume(delta: int) -> int:
    return set_volume(get_volume() + delta)


def set_mute(muted: bool | None, flow: int = E_RENDER) -> bool:
    """muted=None toggles. Returns the new mute state."""
    ev = endpoint_volume(flow)
    new = (not bool(ev.GetMute())) if muted is None else bool(muted)
    ev.SetMute(new, None)
    return new
