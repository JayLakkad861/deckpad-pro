"""Built-in M1 action types.

  open_url   {"url": "https://..."}                       also ms-settings:, spotify:, mailto:
  open_path  {"path": "%USERPROFILE%\\Downloads"}          file or folder
  launch     {"path": "notepad.exe", "args": [], "cwd": null}
  media      {"op": "play_pause" | "next" | "prev" | "stop"}                 "app": id = only that app
  audio_output {"device": id, "name": "Headphones"}        sound goes there from now on
  volume     {"op": "up"|"down", "step": 5} | {"op": "set", "value": 40}
             | {"op": "mute"|"unmute"|"toggle_mute"|"mic_mute"|"mic_unmute"|"mic_toggle_mute"}
  hotkey     {"keys": ["ctrl", "shift", "esc"]}
"""
from __future__ import annotations

import os
import re

from ..platform.base import MEDIA_OPS, VOLUME_OPS, PlatformError
from .registry import ActionContext, ActionError, register

_SCHEME = re.compile(r"^[a-zA-Z][a-zA-Z0-9+.\-]*:")


def _str(action: dict, key: str) -> str:
    v = action.get(key)
    if not isinstance(v, str) or not v.strip():
        raise ActionError(f"'{action['type']}' needs a non-empty '{key}'")
    return v.strip()


def _expand(path: str) -> str:
    return os.path.expanduser(os.path.expandvars(path))


@register("open_url")
def open_url(action: dict, ctx: ActionContext):
    url = _str(action, "url")
    if not _SCHEME.match(url) or url.lower().startswith("file:"):
        raise ActionError("url must start with a scheme such as https:// (use open_path for files)")
    ctx.platform.open_target(url)


@register("open_path")
def open_path(action: dict, ctx: ActionContext):
    path = _expand(_str(action, "path"))
    if not os.path.exists(path):
        raise ActionError(f"'{path}' does not exist")
    ctx.platform.open_target(path)


@register("launch")
def launch(action: dict, ctx: ActionContext):
    path = _expand(_str(action, "path"))
    args = action.get("args") or []
    if not isinstance(args, list) or not all(isinstance(a, str) for a in args):
        raise ActionError("'args' must be a list of strings")
    cwd = action.get("cwd")
    if cwd is not None:
        cwd = _expand(str(cwd))
        if not os.path.isdir(cwd):
            raise ActionError(f"cwd '{cwd}' is not a folder")
    ctx.platform.launch(path, [_expand(a) for a in args], cwd)


@register("media")
def media(action: dict, ctx: ActionContext):
    op = action.get("op")
    if op not in MEDIA_OPS:
        raise ActionError(f"media 'op' must be one of {', '.join(MEDIA_OPS)}")
    app = action.get("app")
    if app is not None and (not isinstance(app, str) or not app.strip()):
        raise ActionError("media 'app' must be an app id, or be left out")
    ctx.platform.media(op, app) if app else ctx.platform.media(op)


@register("audio_output")
def audio_output(action: dict, ctx: ActionContext):
    device, name = _str(action, "device"), action.get("name")
    try:
        ctx.platform.set_audio_output(device)
    except PlatformError as e:
        raise ActionError(f"{name if isinstance(name, str) and name else 'That sound output'} {e}") from e


@register("volume")
def volume(action: dict, ctx: ActionContext):
    op = action.get("op")
    if op not in VOLUME_OPS:
        raise ActionError(f"volume 'op' must be one of {', '.join(VOLUME_OPS)}")
    step = action.get("step", 5)
    value = action.get("value")
    if not isinstance(step, int) or not 1 <= step <= 100:
        raise ActionError("volume 'step' must be an integer 1-100")
    if op == "set" and (not isinstance(value, int) or not 0 <= value <= 100):
        raise ActionError("volume 'set' needs an integer 'value' 0-100")
    return ctx.platform.volume(op, step=step, value=value)


@register("hotkey")
def hotkey(action: dict, ctx: ActionContext):
    keys = action.get("keys")
    if not isinstance(keys, list) or not keys or not all(isinstance(k, str) for k in keys):
        raise ActionError("the shortcut has no keys. Use something like ctrl+c")
    ctx.platform.hotkey(keys)
