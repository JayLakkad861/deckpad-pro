"""Action registry and runner.

An action is a JSON object with a "type", e.g. {"type": "media", "op": "next"}.
Handlers are registered by type, so plugins (deckpad/plugins) can add new ones.
"""
from __future__ import annotations

import asyncio
import logging
import time
from concurrent.futures import ThreadPoolExecutor
from dataclasses import dataclass, replace
from typing import Any, Callable

from ..platform.base import Platform, PlatformError

log = logging.getLogger(__name__)


class ActionError(Exception):
    """Bad action definition; the message is sent back to the phone."""


@dataclass
class ActionContext:
    platform: Platform
    device: str = ""
    depth: int = 0   # how deeply nested (multi inside multi...)


Handler = Callable[[dict, ActionContext], Any]
_REGISTRY: dict[str, Handler] = {}
MAX_DEPTH = 4


def dispatch(action: dict, ctx: ActionContext) -> Any:
    if not isinstance(action, dict) or "type" not in action:
        raise ActionError("action must be an object with a 'type'")
    handler = _REGISTRY.get(str(action["type"]))
    if handler is None:
        raise ActionError(f"unknown action type '{action['type']}'")
    return handler(action, ctx)


def run_nested(action: dict, ctx: ActionContext) -> Any:
    """Runs an action from inside another one (macros), on the same worker thread."""
    if ctx.depth >= MAX_DEPTH:
        raise ActionError(f"actions are nested more than {MAX_DEPTH} deep")
    return dispatch(action, replace(ctx, depth=ctx.depth + 1))


def register(type_name: str) -> Callable[[Handler], Handler]:
    def deco(fn: Handler) -> Handler:
        if type_name in _REGISTRY:
            raise ValueError(f"action type '{type_name}' is already registered")
        _REGISTRY[type_name] = fn
        return fn
    return deco


def unregister(type_name: str) -> None:
    _REGISTRY.pop(type_name, None)


def registered_types() -> list[str]:
    return sorted(_REGISTRY)


def _type_of(action: Any) -> str:
    return str(action.get("type"))[:80] if isinstance(action, dict) else "?"


@dataclass
class ActionResult:
    ok: bool
    ms: float
    error: str | None = None
    value: Any = None


class ActionRunner:
    """Runs actions on a small, pre-started thread pool so the network loop never blocks."""

    def __init__(self, platform: Platform, workers: int = 4):
        self.platform = platform
        self._pool = ThreadPoolExecutor(max_workers=workers, thread_name_prefix="action",
                                        initializer=platform.thread_init)
        # Start the workers now, so the first button press does not pay thread start-up cost.
        for f in [self._pool.submit(time.sleep, 0) for _ in range(workers)]:
            f.result()

    def run_sync(self, action: dict, device: str = "") -> ActionResult:
        start = time.perf_counter()
        try:
            value = dispatch(action, ActionContext(self.platform, device))
            return ActionResult(True, (time.perf_counter() - start) * 1000, value=value)
        except (ActionError, PlatformError) as e:
            log.warning("Action %s failed: %s", _type_of(action), e)
            return ActionResult(False, (time.perf_counter() - start) * 1000, error=str(e))
        except Exception as e:  # a bug in a handler must not take the server down
            log.exception("Action %s crashed", _type_of(action))     # not its fields: they can be private
            return ActionResult(False, (time.perf_counter() - start) * 1000, error=f"internal error: {e}")

    async def run(self, action: dict, device: str = "") -> ActionResult:
        loop = asyncio.get_running_loop()
        return await loop.run_in_executor(self._pool, self.run_sync, action, device)

    async def call(self, fn: Callable, *args) -> Any:
        """Runs a platform call on an action thread (they have COM set up on Windows)."""
        return await asyncio.get_running_loop().run_in_executor(self._pool, fn, *args)

    def shutdown(self) -> None:
        self._pool.shutdown(wait=False, cancel_futures=True)
