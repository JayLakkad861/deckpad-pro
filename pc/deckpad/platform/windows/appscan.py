"""Finds the programs on this PC. Only reads; nothing is started or changed.

Sources, best first: Start menu shortcuts, the Start menu's own app list (Store apps and the few that have no
shortcut), the "installed apps" registry keys, games from Epic and Steam, Program Files, and folders the user added.
Every app is a dict:
  name, exe (path or None), action (what a tile runs), icon (what shell_icon() takes),
  publisher, kind ("desktop" | "store" | "portable"), game (bool), used (last start, Unix seconds, 0 = unknown),
  args (of a shortcut), weak (found without a Start menu entry: gives way to any other app of that name)
"""
from __future__ import annotations

import codecs
import ctypes
import json
import logging
import os
import re
import struct
import subprocess
import winreg
import xml.etree.ElementTree as ET
from ctypes import wintypes
from pathlib import Path

import comtypes
from comtypes import GUID
from comtypes.persist import IPersistFile
from comtypes.shelllink import IShellLinkW

from .winops import CREATE_NO_WINDOW

log = logging.getLogger(__name__)

CLSID_SHELL_LINK = GUID("{00021401-0000-0000-C000-000000000046}")
UNINSTALL = r"Software\Microsoft\Windows\CurrentVersion\Uninstall"
PROGRAMS = (".exe", ".bat", ".cmd", ".com", ".msc", ".appref-ms", ".ps1")

_JUNK = re.compile(
    r"\b(un-?install\w*|remove|readme|read me|release notes?|change ?log|licen[cs]e|eula|manuals?|documentation|docs|"
    r"user'?s? guide|help|faqs?|web ?site|home ?page|on the web|support center|what'?s new|"
    r"crash ?(report\w*|handler)|send feedback|report a problem|check for updates|installation notes|"
    r"install additional tools.*|reload configuration|reset .* settings)\b|^about\b|^\.", re.I)
_JUNK_EXE = re.compile(
    r"^(unins\w*|uninst\w*|setup|install\w*|update\w*|updater|crash\w*|.*(crashpad|crashhandler|uninstall|helper|"
    r"updater|elevat\w*|redist|vc_?redist).*)\.exe$", re.I)
# Only for programs found without a shortcut, where background parts of an app turn up too.
_PART_EXE = re.compile(r"(setup|install|oalinst|service|anticheat|agent|daemon|update)[\w. -]*\.exe$|^javaw?\.exe$", re.I)
_PARTS = re.compile(r"\b(service|driver|sdk|runtime|redistributable|development kit|framework)\b", re.I)
# Start menu folders with Windows' own maintenance tools, and the few of them people do look for.
_TOOL_FOLDERS = {"administrative tools", "windows administrative tools", "accessibility", "windows accessibility",
                 "startup", "maintenance"}
_TOOLS_KEPT = {"computer management", "event viewer", "services", "task scheduler", "disk cleanup"}
_PF_SKIP = re.compile(r"^(common files|windows.*|microsoft update.*|modifiablewindowsapps|msbuild|reference assemblies|"
                      r"uninstall information|internet explorer|dotnet|installshield.*|package cache|java|windowsapps)$", re.I)

shell32 = ctypes.OleDLL("shell32")
ole32 = ctypes.OleDLL("ole32")
version = ctypes.WinDLL("version")
shell32.SHGetKnownFolderPath.argtypes = (ctypes.POINTER(GUID), wintypes.DWORD, wintypes.HANDLE,
                                         ctypes.POINTER(ctypes.c_void_p))
ole32.CoTaskMemFree.argtypes = (ctypes.c_void_p,)
ole32.CoTaskMemFree.restype = None
version.GetFileVersionInfoSizeW.argtypes = (wintypes.LPCWSTR, ctypes.c_void_p)
version.GetFileVersionInfoW.argtypes = (wintypes.LPCWSTR, wintypes.DWORD, wintypes.DWORD, ctypes.c_void_p)
version.VerQueryValueW.argtypes = (ctypes.c_void_p, wintypes.LPCWSTR, ctypes.POINTER(ctypes.c_void_p),
                                   ctypes.POINTER(wintypes.UINT))

KNOWN_FOLDERS = {
    "desktop": "{B4BFCC3A-DB2C-424C-B029-7FE99A87C641}",
    "documents": "{FDD39AD0-238F-46AF-ADB4-6C85480369C7}",
    "downloads": "{374DE290-123F-4565-9164-39C4925E467B}",
    "recent": "{AE50C081-EBD2-438A-8655-8A092E34987A}",
    "program_files": "{905E63B6-C1BF-494E-B29C-65B732D3D21A}",
    "program_files_x86": "{7C5A40EF-A0FB-4BFC-874A-C0F2E0B9FA8E}",
    "start_menu": "{A77F5D77-2E2B-44C3-A6A2-ABA601054A51}",
    "start_menu_all": "{0139D44E-6AFE-49F2-8690-3DAFCAE6FFB8}",
}


def guid_folder(guid: str) -> str | None:
    p = ctypes.c_void_p()
    try:
        shell32.SHGetKnownFolderPath(ctypes.byref(GUID(guid)), 0, None, ctypes.byref(p))
        return ctypes.wstring_at(p.value)
    except OSError:
        return None
    finally:
        ole32.CoTaskMemFree(p)


def known_folder(name: str) -> str | None:
    return guid_folder(KNOWN_FOLDERS[name]) if name in KNOWN_FOLDERS else None


# ---- shortcuts ---------------------------------------------------------------------------------------------
def read_link(path: str) -> tuple[str, str]:
    """(target, arguments) of a .lnk file; ("", "") when it doesn't point to a file."""
    try:
        link = comtypes.CoCreateInstance(CLSID_SHELL_LINK, IShellLinkW)
        link.QueryInterface(IPersistFile).Load(path, 0)
        return os.path.expandvars(link.GetPath(0) or ""), link.GetArguments() or ""
    except (OSError, comtypes.COMError):
        return "", ""


def company_of(exe: str) -> str:
    """The publisher written in a program's version information."""
    return version_text(exe, "CompanyName")


def version_text(exe: str, field: str) -> str:
    """A text from a program's version information; "" = not there."""
    size = version.GetFileVersionInfoSizeW(exe, None)
    if not size:
        return ""
    data = ctypes.create_string_buffer(size)
    if not version.GetFileVersionInfoW(exe, 0, size, data):
        return ""
    ptr, n = ctypes.c_void_p(), wintypes.UINT()
    langs = [(0x409, 1200), (0x409, 1252), (0, 1200)]
    if version.VerQueryValueW(data, r"\VarFileInfo\Translation", ctypes.byref(ptr), ctypes.byref(n)) and n.value >= 4:
        langs.insert(0, struct.unpack("<HH", ctypes.string_at(ptr.value, 4)))
    for lang, page in langs:
        key = rf"\StringFileInfo\{lang:04x}{page:04x}\{field}"
        if version.VerQueryValueW(data, key, ctypes.byref(ptr), ctypes.byref(n)) and n.value > 1:
            text = ctypes.wstring_at(ptr.value, n.value).split("\0")[0].strip()
            if text:
                return text
    return ""


def is_junk(name: str, exe: str = "") -> bool:
    return bool(_JUNK.search(name) or (exe and _JUNK_EXE.match(os.path.basename(exe))
                                       # Squirrel apps (Discord and others) really are started by Update.exe.
                                       and os.path.basename(exe).lower() != "update.exe"))


def is_part(exe: str) -> bool:
    return is_junk("", exe) or bool(_PART_EXE.search(os.path.basename(exe)))


def _app(name, action, icon, exe=None, publisher="", kind="desktop", game=False, appid="") -> dict:
    exe = os.path.normpath(exe) if exe else None
    return {"name": " ".join(name.split()), "exe": exe, "action": action, "icon": icon,
            "publisher": publisher.strip(), "kind": kind, "game": game, "used": 0, "appid": appid, "args": "", "weak": False}


def _launch(path: str) -> dict:
    return {"type": "launch", "path": path}


def links_in(folder: str, kind: str = "desktop") -> list[dict]:
    """One app per useful shortcut in a folder and the folders inside it."""
    out = []
    for root, _, files in os.walk(folder):
        inner = {p.lower() for p in Path(root).relative_to(folder).parts}
        for f in files:
            stem, ext = os.path.splitext(f)
            path = os.path.join(root, f)
            if ext.lower() == ".url":
                url = _url_of(path)      # Steam and Epic put games in the Start menu as web-style links
                if url.lower().startswith(("steam://rungameid/", "com.epicgames.launcher://apps/")):
                    out.append(_app(stem, {"type": "open_url", "url": url}, path, kind=kind, game=True))
                continue
            if ext.lower() not in (".lnk", ".appref-ms") or is_junk(stem):
                continue
            if inner & _TOOL_FOLDERS and stem.lower() not in _TOOLS_KEPT:
                continue
            target, args = read_link(path) if ext.lower() == ".lnk" else ("", "")
            if target:
                if os.path.isdir(target) or not target.lower().endswith(PROGRAMS) or is_junk("", target):
                    continue
                if target[1:2] == ":" and not os.path.exists(target):
                    continue        # left behind by a program that is gone
            installer_icon = "\\windows\\installer\\" in target.lower()    # an MSI shortcut: not the program itself
            a = _app(stem, _launch(path), path, None if installer_icon else target, kind=kind)
            a["args"] = args
            out.append(a)
    return out


def _url_of(path: str) -> str:
    try:
        text = Path(path).read_text(encoding="utf-8", errors="ignore")
    except OSError:
        return ""
    m = re.search(r"^URL=(.+)$", text, re.M | re.I)
    return m.group(1).strip() if m else ""


# ---- Start menu list and Store apps -------------------------------------------------------------------------
_PS = """
$ErrorActionPreference='SilentlyContinue'
[Console]::OutputEncoding=New-Object Text.UTF8Encoding $false
@{ start=@(Get-StartApps | ForEach-Object { @{ n=[string]$_.Name; i=[string]$_.AppID } });
   packages=@(Get-AppxPackage | ForEach-Object {
     @{ f=[string]$_.PackageFamilyName; d=[string]$_.InstallLocation; p=[string]$_.Publisher } }) } |
 ConvertTo-Json -Depth 4 -Compress
"""


def _start_apps() -> tuple[list[dict], dict[str, dict]]:
    """(Start menu entries, installed Store packages by family name)."""
    shell = os.path.join(os.environ.get("SystemRoot", r"C:\Windows"), "System32", "WindowsPowerShell", "v1.0",
                         "powershell.exe")
    env = {k: v for k, v in os.environ.items() if k.upper() != "PSMODULEPATH"}   # PowerShell 7's would break this one
    try:
        r = subprocess.run([shell, "-NoProfile", "-NonInteractive", "-Command", _PS], capture_output=True,
                           stdin=subprocess.DEVNULL, timeout=60, env=env, creationflags=CREATE_NO_WINDOW)
        data = json.loads(r.stdout.decode("utf-8", "replace"))
        return data.get("start") or [], {p["f"]: p for p in data.get("packages") or [] if p.get("f")}
    except (OSError, subprocess.SubprocessError, ValueError, KeyError, AttributeError) as e:
        log.warning("Could not list the Store apps: %s", e)
        return [], {}


def _local(tag: str) -> str:
    return tag.rsplit("}", 1)[-1]


def _package_info(pkg: dict, app_id: str) -> tuple[str | None, str, bool]:
    """(exe, publisher, is a game) from a Store app's manifest."""
    folder = pkg.get("d") or ""
    publisher, exe = "", None
    try:
        root = ET.parse(os.path.join(folder, "AppxManifest.xml")).getroot()
        for el in root.iter():
            if _local(el.tag) == "PublisherDisplayName":
                publisher = (el.text or "").strip()
            elif _local(el.tag) == "Application" and el.get("Id") == app_id and el.get("Executable"):
                exe = os.path.join(folder, el.get("Executable"))
    except (OSError, ET.ParseError):
        pass
    if not publisher or publisher.startswith("ms-resource"):
        m = re.search(r"\bO=(?:\"([^\"]+)\"|([^,]+))", pkg.get("p") or "")
        publisher = (m.group(1) or m.group(2)) if m else ""
    return exe, publisher, os.path.isfile(os.path.join(folder, "MicrosoftGame.config"))


def _expand_appid(appid: str) -> str:
    """Start menu ids can begin with a known folder's GUID: {6D809377-...}\\Git\\git-bash.exe"""
    m = re.match(r"^(\{[0-9A-Fa-f-]{36}\})\\(.+)$", appid)
    if not m:
        return appid
    base = guid_folder(m.group(1))
    return os.path.join(base, m.group(2)) if base else appid


def start_list() -> tuple[list[dict], dict[str, str]]:
    """(apps in the Start menu list, lower-case name -> app id)."""
    entries, packages = _start_apps()
    out, ids = [], {}
    for e in entries:
        name, appid = e.get("n") or "", e.get("i") or ""
        if not name or not appid or name.startswith("ms-resource") or is_junk(name):
            continue
        target = f"shell:AppsFolder\\{appid}"
        pkg = packages.get(appid.split("!")[0]) if "!" in appid else None
        if pkg:
            exe, publisher, game = _package_info(pkg, appid.split("!", 1)[1])
            out.append(_app(name, _launch(target), target, exe, publisher, "store", game, appid))
            continue
        if appid.lower().startswith(("http:", "https:")):
            continue
        ids[name.lower()] = appid
        path = _expand_appid(appid)
        is_file = path[1:3] == ":\\"
        if is_file and (not path.lower().endswith(PROGRAMS) or is_junk("", path) or not os.path.exists(path)):
            continue
        tools = path.lower()
        if tools.endswith(".msc") and name.lower() not in _TOOLS_KEPT:
            continue
        out.append(_app(name, _launch(target), target, path if is_file else None, appid=appid))
    return out, ids


# ---- registry ------------------------------------------------------------------------------------------------
def _values(key) -> dict:
    out, i = {}, 0
    while True:
        try:
            name, value, _ = winreg.EnumValue(key, i)
        except OSError:
            return out
        out[name.lower()] = value
        i += 1


def _subkeys(root, path, view=0):
    try:
        with winreg.OpenKey(root, path, 0, winreg.KEY_READ | view) as k:
            for i in range(winreg.QueryInfoKey(k)[0]):
                try:
                    name = winreg.EnumKey(k, i)
                    with winreg.OpenKey(k, name) as sub:
                        yield name, _values(sub)
                except OSError:
                    continue
    except OSError:
        return


def installed() -> list[dict]:
    """What Windows lists under "Installed apps": name, publisher, folder, icon file, registry key name."""
    out = []
    for root, view in ((winreg.HKEY_LOCAL_MACHINE, winreg.KEY_WOW64_64KEY),
                       (winreg.HKEY_LOCAL_MACHINE, winreg.KEY_WOW64_32KEY), (winreg.HKEY_CURRENT_USER, 0)):
        for key, v in _subkeys(root, UNINSTALL, view):
            name = v.get("displayname")
            if not isinstance(name, str) or not name.strip() or v.get("systemcomponent") == 1 \
                    or v.get("parentkeyname") or v.get("releasetype"):
                continue
            icon = os.path.expandvars(str(v.get("displayicon") or "")).strip().strip('"')
            icon = re.sub(r',\s*-?\d+$', "", icon).strip().strip('"')
            folder = os.path.expandvars(str(v.get("installlocation") or "")).strip().strip('"').rstrip("\\/")
            if not folder and icon.lower().endswith(".exe") and "\\windows\\installer\\" not in icon.lower():
                folder = os.path.dirname(icon)
            out.append({"key": key, "name": name.strip(), "publisher": str(v.get("publisher") or "").strip(),
                        "folder": folder, "icon": icon})
    return out


def _clean_name(name: str) -> str:
    """'7-Zip 24.08 (x64 edition)' -> '7-Zip'"""
    name = re.sub(r"\s*\((?:[^)]*(?:x64|x86|64-bit|32-bit|user|machine|en-us)[^)]*)\)", "", name, flags=re.I)
    name = re.sub(r"\s+(?:version\s+)?v?\d+(?:\.\d+)+\S*$", "", name, flags=re.I)
    return name.strip(" -") or name


def epic_games() -> list[dict]:
    out = []
    folder = Path(os.environ.get("ProgramData", r"C:\ProgramData"), "Epic", "EpicGamesLauncher", "Data", "Manifests")
    for f in folder.glob("*.item") if folder.is_dir() else ():
        try:
            d = json.loads(f.read_text(encoding="utf-8"))
            exe = os.path.join(d["InstallLocation"], d["LaunchExecutable"]) if d.get("LaunchExecutable") else ""
            if not exe or not os.path.exists(exe) or not d.get("DisplayName"):
                continue
            url = f"com.epicgames.launcher://apps/{d['AppName']}?action=launch&silent=true"
            out.append(_app(d["DisplayName"], {"type": "open_url", "url": url}, exe, exe, game=True))
        except (OSError, ValueError, KeyError, TypeError):
            continue
    return out


def game_exes() -> set[str]:
    """Programs Windows itself has recognised as games."""
    return {str(v["matchedexefullpath"]).lower()
            for _, v in _subkeys(winreg.HKEY_CURRENT_USER, r"System\GameConfigStore\Children")
            if v.get("matchedexefullpath")}


def last_used() -> dict[str, float]:
    """When Explorer last started each program: lower-case path or app id -> Unix time."""
    out: dict[str, float] = {}
    base = r"Software\Microsoft\Windows\CurrentVersion\Explorer\UserAssist"
    for group in ("{CEBFF5CD-ACE2-4F4F-9178-9926F41749EA}", "{F4E57C4B-2036-45F0-A9AB-443BCFE33D9F}"):
        try:
            with winreg.OpenKey(winreg.HKEY_CURRENT_USER, rf"{base}\{group}\Count") as k:
                for i in range(winreg.QueryInfoKey(k)[1]):
                    name, data, _ = winreg.EnumValue(k, i)
                    if not isinstance(data, bytes) or len(data) < 68:
                        continue
                    ticks = struct.unpack_from("<Q", data, 60)[0]
                    if ticks:
                        path = _expand_appid(codecs.decode(name, "rot13")).lower()
                        out[path] = max(out.get(path, 0), ticks / 1e7 - 11644473600)
        except OSError:
            continue
    return out


# ---- folders -------------------------------------------------------------------------------------------------
def _letters(s: str) -> str:
    return re.sub(r"[^a-z0-9]", "", s.lower())


def main_exe(folder: str, name: str, depth: int = 2) -> str | None:
    """The program in an app's folder that is named like the app."""
    want, found = _letters(name), []
    for root, dirs, files in os.walk(folder):
        level = len(Path(root).relative_to(folder).parts)
        if level >= depth:
            dirs.clear()
        for f in files:
            if f.lower().endswith(".exe") and not is_part(f) and not _PARTS.search(f.replace("_", " ")):
                stem = _letters(f[:-4])
                if stem and (stem == want or (len(stem) >= 3 and (stem in want or want in stem))):
                    found.append((stem != want, level, abs(len(stem) - len(want)), os.path.join(root, f)))
    return min(found)[3] if found else None


def portable(folder: str) -> list[dict]:
    """Programs in a folder the user added, up to two folders deep. Shortcuts count too."""
    out = links_in(folder, "portable")
    for root, dirs, files in os.walk(folder):
        if len(Path(root).relative_to(folder).parts) >= 2:
            dirs.clear()
        for f in files:
            if f.lower().endswith(".exe") and not is_junk(f[:-4], f):
                path = os.path.join(root, f)
                out.append(_app(f[:-4], _launch(path), path, path, kind="portable"))
    return out


def scan(folders: list[str]) -> list[dict]:
    """Everything, best source first. discovery.apps merges the duplicates."""
    apps: list[dict] = []
    for name in ("start_menu", "start_menu_all"):
        if root := known_folder(name):
            apps += links_in(root)
    listed, ids = start_list()
    have = {a["name"].lower() for a in apps}
    for a in apps:
        a["appid"] = ids.get(a["name"].lower(), "")
    apps += [a for a in listed if a["kind"] == "store" or a["name"].lower() not in have]
    apps += epic_games()

    entries = installed()
    covered = [a["exe"].lower() for a in apps if a["exe"]]

    def inside(folder: str) -> bool:
        prefix = folder.lower().rstrip("\\") + "\\"
        return any(e.startswith(prefix) for e in covered)

    for e in entries:
        steam = re.match(r"^Steam App (\d+)$", e["key"])
        if steam:
            url = f"steam://rungameid/{steam.group(1)}"
            apps.append(_app(e["name"], {"type": "open_url", "url": url}, e["icon"], publisher=e["publisher"], game=True))
            continue
        name = _clean_name(e["name"])
        if not e["folder"] or not os.path.isdir(e["folder"]) or is_junk(name) or _PARTS.search(name) or inside(e["folder"]):
            continue
        exe = e["icon"] if e["icon"].lower().endswith(".exe") and not is_part(e["icon"]) else None
        exe = os.path.normpath(exe) if exe and os.path.exists(exe) else main_exe(e["folder"], name)
        if exe and "\\windows\\" not in exe.lower() and "\\package cache\\" not in exe.lower():
            apps.append({**_app(name, _launch(exe), exe, exe, e["publisher"]), "weak": True})
            covered.append(exe.lower())

    for name in ("program_files", "program_files_x86"):
        root = known_folder(name)
        try:
            tops = [d for d in os.scandir(root) if d.is_dir() and not _PF_SKIP.match(d.name)] if root else []
        except OSError:
            tops = []
        for d in tops:
            if not inside(d.path) and (exe := main_exe(d.path, d.name)):
                apps.append({**_app(d.name, _launch(exe), exe, exe), "weak": True})
                covered.append(exe.lower())
    for f in folders:
        if os.path.isdir(f):
            apps += portable(f)

    # Publishers, games and last use.
    folders_by_len = sorted((e for e in entries if e["folder"] and len(e["folder"]) > 3 and e["publisher"]),
                            key=lambda e: -len(e["folder"]))
    games, used = game_exes(), last_used()
    windir = os.environ.get("SystemRoot", r"C:\Windows").lower() + "\\"
    for a in apps:
        exe = (a["exe"] or "").lower()
        if exe and not a["publisher"]:
            a["publisher"] = next((e["publisher"] for e in folders_by_len
                                   if exe.startswith(e["folder"].lower() + "\\")), "") \
                or ("Microsoft" if exe.startswith(windir) else company_of(a["exe"]))
        a["game"] = a["game"] or (exe in games and not exe.startswith(windir))
        keys = [a["appid"].lower(), _expand_appid(a["appid"]).lower(), str(a["action"].get("path", "")).lower()]
        if exe and not a["args"]:
            keys.append(exe)
        a["used"] = int(max((used.get(k, 0) for k in keys if k), default=0))
    return apps
