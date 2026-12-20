"""Lets a phone look through chosen folders of this PC to pick a file or folder.

Only names, sizes and dates are sent, never what is in a file. Every path is resolved first (".." and links
included) and refused unless it ends up inside one of the folders allowed in the settings.
"""
from __future__ import annotations

import os
import stat
from pathlib import Path
from typing import Callable

from ..platform.base import Platform
from .apps import read_json, write_json

MAX_ENTRIES = 2000
MAX_RECENT = 40
MAX_LINKS = 120
MAX_PINNED = 50
PROGRAMS = (".exe", ".lnk", ".bat", ".cmd", ".com", ".msc", ".url")
NAMES = {"desktop": "Desktop", "documents": "Documents", "downloads": "Downloads", "program_files": "Program Files",
         "program_files_x86": "Program Files (x86)"}


class FileError(Exception):
    """Shown on the phone."""


def _inside(path: str, root: str) -> bool:
    p, r = os.path.normcase(path), os.path.normcase(root)
    return p == r or p.startswith(r.rstrip("\\/") + os.sep)


class FileBrowser:
    def __init__(self, platform: Platform, folder: Path, allowed: Callable[[], list[str]]):
        self.platform = platform
        self._store = Path(folder) / "pinned.json"
        self._allowed = allowed

    # ---- what may be seen ------------------------------------------------------------------------------
    def roots(self) -> list[dict]:
        """[{name, path}] of the allowed folders that exist."""
        out, seen = [], set()
        for entry in self._allowed():
            for key in (("program_files", "program_files_x86") if entry == "program_files" else (entry,)):
                path = self.platform.known_folder(key) if key in NAMES else os.path.expandvars(os.path.expanduser(key))
                if not path or not os.path.isabs(path) or not os.path.isdir(path):
                    continue
                path = os.path.realpath(path)
                if os.path.normcase(path) not in seen:
                    seen.add(os.path.normcase(path))
                    out.append({"name": NAMES.get(key) or os.path.basename(path.rstrip("\\/")) or path, "path": path})
        return out

    def _check(self, path: str, roots: list[dict] | None = None) -> str:
        """The real path, if it is allowed and exists."""
        if not isinstance(path, str) or not path or "\0" in path or not os.path.isabs(path) \
                or (os.name == "nt" and ":" in path[2:]):       # "file.txt:hidden" streams
            raise FileError("That isn't a place on the PC")
        if roots is None:
            roots = self.roots()
        try:
            real = os.path.realpath(path, strict=True)
        except (OSError, ValueError):
            real = None
        if real is None or not any(_inside(real, r["path"]) for r in roots):
            # One answer for both, so nobody can find out what exists elsewhere.
            raise FileError("This isn't in a folder that phones may open. Add the folder in DeckPad's settings on the PC.")
        return real

    # ---- looking ------------------------------------------------------------------------------------------
    def start(self, programs: bool = False) -> dict:
        roots = self.roots()
        return {"path": "", "places": roots, "pinned": self._pinned(roots), "recent": self._recent(roots, programs)}

    def list(self, path: str, programs: bool = False) -> dict:
        """What is in a folder. programs=True leaves out files that aren't programs."""
        roots = self.roots()
        real = self._check(path, roots)
        folders: list[dict] = []
        files: list[dict] = []
        more = False
        try:
            with os.scandir(real) as it:
                for e in it:
                    item = self._entry(e, programs)
                    if item is None:
                        continue
                    if len(folders) + len(files) >= MAX_ENTRIES:
                        more = True
                        break
                    (folders if item["dir"] else files).append(item)
        except NotADirectoryError:
            raise FileError("That is a file, not a folder") from None
        except OSError:
            raise FileError("Windows doesn't let DeckPad open this folder") from None
        folders.sort(key=lambda i: i["name"].casefold())
        files.sort(key=lambda i: i["name"].casefold())
        here = os.path.normcase(real)
        return {"path": real, "crumbs": self._crumbs(real, roots), "entries": folders + files, "more": more,
                "pinned": any(os.path.normcase(p["path"]) == here for p in self._pinned(roots))}

    @staticmethod
    def _entry(e: os.DirEntry, programs: bool) -> dict | None:
        try:
            is_dir, st = e.is_dir(), e.stat(follow_symlinks=False)
        except OSError:
            return None
        hidden = stat.FILE_ATTRIBUTE_HIDDEN | stat.FILE_ATTRIBUTE_SYSTEM
        if getattr(st, "st_file_attributes", 0) & hidden or e.name.startswith("."):
            return None
        if programs and not is_dir and not e.name.lower().endswith(PROGRAMS):
            return None
        return _item(e.name, e.path, is_dir, st)

    @staticmethod
    def _crumbs(real: str, roots: list[dict]) -> list[dict]:
        root = max((r for r in roots if _inside(real, r["path"])), key=lambda r: len(r["path"]))
        crumbs, at = [dict(root)], root["path"]
        for part in Path(os.path.relpath(real, at)).parts:
            if part != ".":
                at = os.path.join(at, part)
                crumbs.append({"name": part, "path": at})
        return crumbs

    def _recent(self, roots: list[dict], programs: bool) -> list[dict]:
        """Files opened lately in Windows, as far as they are in an allowed folder."""
        folder = self.platform.known_folder("recent")
        try:
            links = sorted((e for e in os.scandir(folder) if e.name.lower().endswith(".lnk")),
                           key=lambda e: -e.stat().st_mtime)[:MAX_LINKS] if folder else []
        except OSError:
            return []
        out, seen = [], set()
        for e in links:
            target = self.platform.link_target(e.path)
            if not target or target.startswith("\\\\") or os.path.normcase(target) in seen:
                continue                             # network places can take long to answer
            seen.add(os.path.normcase(target))
            if programs and not target.lower().endswith(PROGRAMS):
                continue
            if not any(_inside(os.path.normpath(target), r["path"]) for r in roots):
                continue                             # quick check first; _check() is the one that counts
            try:
                real = self._check(target, roots)
                st = os.stat(real)
            except (FileError, OSError):
                continue
            out.append(_item(os.path.basename(real), real, stat.S_ISDIR(st.st_mode), st))
            if len(out) >= MAX_RECENT:
                break
        return out

    # ---- pinned folders ---------------------------------------------------------------------------------------
    def _saved(self) -> list[str]:
        folders = read_json(self._store).get("folders")
        return [p for p in folders if isinstance(p, str)] if isinstance(folders, list) else []

    def _pinned(self, roots: list[dict]) -> list[dict]:
        out = []
        for p in self._saved():
            try:
                real = self._check(p, roots)
            except FileError:
                continue            # gone, or its folder is no longer allowed
            out.append({"name": os.path.basename(real) or real, "path": real})
        return out

    def pin(self, path: str, on: bool) -> None:
        real = self._check(path)
        if not os.path.isdir(real):
            raise FileError("Only folders can be pinned")
        kept = [p for p in self._saved() if os.path.normcase(p) != os.path.normcase(real)]
        write_json(self._store, {"folders": ([*kept, real] if on else kept)[-MAX_PINNED:]})

    # ---- choosing -----------------------------------------------------------------------------------------------
    def pick(self, path: str) -> dict:
        """{label, action, target}: what a tile for this file or folder does, and where its icon comes from."""
        real = self._check(path)
        name = os.path.basename(real.rstrip("\\/")) or real
        if os.path.isdir(real):
            return {"label": name, "action": {"type": "open_path", "path": real}, "target": None}
        stem, ext = os.path.splitext(name)
        program = ext.lower() in PROGRAMS and ext.lower() != ".url"
        return {"label": stem or name, "target": real,
                "action": {"type": "launch" if program else "open_path", "path": real}}


def _item(name: str, path: str, is_dir: bool, st: os.stat_result) -> dict:
    return {"name": name, "path": path, "dir": is_dir, "size": 0 if is_dir else st.st_size, "modified": int(st.st_mtime)}
