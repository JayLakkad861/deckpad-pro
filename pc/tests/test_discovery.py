"""Finding apps, files and websites, and asking for them from a phone and from the PC window."""
import asyncio
import base64
import io
import json
import os
import sys
import threading
from http.server import BaseHTTPRequestHandler, HTTPServer

import pytest
from PIL import Image

from deckpad.actions import ActionRunner
from deckpad.core.config_store import ConfigError
from deckpad.core.icons import IconStore
from deckpad.discovery import AppCatalog, FileBrowser, FileError, WebLookup, bookmarks
from deckpad.discovery.apps import merge
from deckpad.discovery.web import normalize
from deckpad.platform.dryrun import DryRunPlatform
from deckpad.server import library as library_module
from deckpad.server.library import Library, LibraryError
from test_e2e import env, pair  # noqa: F401 - env is a fixture

windows = pytest.mark.skipif(sys.platform != "win32", reason="Windows only")


def png(color="red", size=64):
    out = io.BytesIO()
    Image.new("RGB", (size, size), color).save(out, "PNG")
    return out.getvalue()


def found(name, path, exe=None, **more):
    return {"name": name, "exe": exe, "action": {"type": "launch", "path": path}, "icon": path, "publisher": "",
            "kind": "desktop", "game": False, "used": 0, **more}


class FakePC(DryRunPlatform):
    """A PC with two apps and folders under tmp."""

    def __init__(self, tmp):
        super().__init__()
        self.tmp, self.scans, self.gate = tmp, 0, None
        self.apps = [found("Editor", "C:\\e.lnk", "C:\\e.exe", publisher="Example"), found("notes", "shell:AppsFolder\\n!App", kind="store")]
        for d in ("desktop", "documents", "recent"):
            (tmp / d).mkdir(exist_ok=True)

    def scan_apps(self, folders):
        self.scans += 1
        if self.gate:
            self.gate.wait(5)
        return self.apps

    def shell_icon(self, target):
        return Image.new("RGBA", (256, 256), "blue") if "n!App" not in target else None

    def known_folder(self, name):
        p = self.tmp / name
        return str(p) if p.is_dir() else None


# ---- merging ----------------------------------------------------------------------------------------------------
def test_the_same_app_from_several_places_is_listed_once():
    apps = merge([
        found("Steam", "C:\\Start\\Steam.lnk", "C:\\Steam\\steam.exe"),
        found("Steam", "shell:AppsFolder\\x", "c:\\steam\\STEAM.exe", publisher="Valve", used=5),
        found("Copy of Steam", "C:\\Desk\\s.lnk", "C:\\Steam\\steam.exe", game=True),
        found("steam", "C:\\Steam\\other.exe", "C:\\Steam\\other.exe", weak=True),
    ])
    assert len(apps) == 1
    a = apps[0]
    assert (a["name"], a["publisher"], a["used"], a["game"]) == ("Steam", "Valve", 5, True)
    assert a["action"]["path"] == "C:\\Start\\Steam.lnk", "the best source decides how it starts"


def test_shortcuts_to_one_program_with_different_arguments_stay_apart():
    apps = merge([found("IDLE", "a.lnk", "C:\\python.exe", args="-m idlelib"), found("Docs", "b.lnk", "C:\\python.exe", args="-m pydoc"),
                  found("Python", "c.lnk", "C:\\python.exe"), found("Copilot", "c1", "C:\\c.exe"),
                  found("Copilot", "shell:AppsFolder\\c!App", "C:\\w\\c.exe", kind="store")])
    assert [a["name"] for a in apps] == ["Copilot", "Copilot", "Docs", "IDLE", "Python"]
    assert len({a["id"] for a in apps}) == 5


# ---- the app list --------------------------------------------------------------------------------------------------
def test_catalog_remembers_apps_icons_and_favorites(tmp_path):
    pc = FakePC(tmp_path)
    cat = AppCatalog(pc, tmp_path / "lib")
    assert cat.refresh().result(5) is True and cat.refresh().result(5) is False, "nothing new the second time"
    editor, notes = cat.list()
    assert (editor["name"], notes["kind"], editor["fav"]) == ("Editor", "store", False)
    assert "action" not in editor and "exe" not in editor
    assert Image.open(io.BytesIO(cat.icon_png(editor["id"]))).size == (96, 96)
    assert cat.icon_png(notes["id"]) is None and cat.icon_png("../../config") is None
    assert cat.set_favorite(editor["id"], True) and not cat.set_favorite("0" * 16, True)
    cat.close()

    again = AppCatalog(pc, tmp_path / "lib")
    assert [a["name"] for a in again.list() if a["fav"]] == ["Editor"]
    pc.shell_icon = None                          # must come from the disk now
    assert again.icon_png(editor["id"], small=False)
    again.close()


def test_a_failed_scan_or_broken_cache_is_survived(tmp_path):
    pc = FakePC(tmp_path)
    (tmp_path / "lib").mkdir()
    (tmp_path / "lib" / "apps.json").write_text('{"v": 1, "apps": [{"id": 3}]}')
    cat = AppCatalog(pc, tmp_path / "lib")
    assert cat.list() == []
    cat.refresh().result(5)
    pc.apps = None
    assert cat.refresh().result(5) is False and len(cat.list()) == 2, "the old list stays"
    cat.close()


# ---- files --------------------------------------------------------------------------------------------------------
@pytest.fixture
def files(tmp_path):
    pc = FakePC(tmp_path)
    docs = tmp_path / "documents"
    (docs / "Sub" / "Deep").mkdir(parents=True)
    (docs / "b.txt").write_text("secret")
    (docs / "A.exe").write_text("x")
    (docs / ".hidden").write_text("x")
    (tmp_path / "private").mkdir()
    (tmp_path / "private" / "key.txt").write_text("x")
    (tmp_path / "documents-old").mkdir()
    return FileBrowser(pc, tmp_path, lambda: ["desktop", "documents", "C:\\does\\not\\exist"])


def test_folders_come_first_and_crumbs_start_at_the_allowed_folder(files, tmp_path):
    start = files.start()
    assert [p["name"] for p in start["places"]] == ["Desktop", "Documents"]
    docs = start["places"][1]["path"]
    out = files.list(docs)
    assert [e["name"] for e in out["entries"]] == ["Sub", "A.exe", "b.txt"]
    assert "secret" not in json.dumps(out)
    assert [e["name"] for e in files.list(docs, programs=True)["entries"]] == ["Sub", "A.exe"]
    assert [c["name"] for c in files.list(os.path.join(docs, "Sub", "Deep"))["crumbs"]] == ["Documents", "Sub", "Deep"]


def test_nothing_outside_the_allowed_folders_can_be_reached(files, tmp_path):
    docs = str(tmp_path / "documents")
    tries = [str(tmp_path), str(tmp_path / "private"), os.path.join(docs, "..", "private"), str(tmp_path / "documents-old"),
             "documents", "", None, 5, docs + "\0", "\\\\server\\share", str(tmp_path / "nothing"), os.path.join(docs, "b.txt:x")]
    for path in tries:
        with pytest.raises(FileError):
            files.list(path)
        with pytest.raises(FileError):
            files.pick(path)
        with pytest.raises(FileError):
            files.pin(path, True)
    messages = set()
    for path in (str(tmp_path / "private"), str(tmp_path / "nothing")):
        with pytest.raises(FileError) as e:
            files.list(path)
        messages.add(str(e.value))
    assert len(messages) == 1, "the answer must not tell whether a folder exists"


def test_a_link_out_of_an_allowed_folder_is_refused(files, tmp_path):
    link = tmp_path / "documents" / "way out"
    try:
        if sys.platform == "win32":
            import _winapi
            _winapi.CreateJunction(str(tmp_path / "private"), str(link))
        else:
            link.symlink_to(tmp_path / "private")
    except OSError:
        pytest.skip("links can't be made here")
    with pytest.raises(FileError):
        files.list(str(link))
    with pytest.raises(FileError):
        files.pick(str(link / "key.txt"))


def test_pins_and_picks(files, tmp_path):
    docs = tmp_path / "documents"
    files.pin(str(docs / "Sub"), True)
    assert [p["name"] for p in files.start()["pinned"]] == ["Sub"] and files.list(str(docs / "Sub"))["pinned"]
    files.pin(str(docs / "Sub"), False)
    assert files.start()["pinned"] == []
    assert files.pick(str(docs / "A.exe"))["action"]["type"] == "launch"
    assert files.pick(str(docs / "A.exe"))["label"] == "A"
    assert files.pick(str(docs / "b.txt"))["action"]["type"] == "open_path"
    assert files.pick(str(docs / "Sub")) == {"label": "Sub", "target": None,
                                              "action": {"type": "open_path", "path": os.path.realpath(docs / "Sub")}}


# ---- websites -------------------------------------------------------------------------------------------------------
def test_addresses():
    assert normalize(" github.com ") == "https://github.com"
    assert normalize("localhost:8080/x") == "https://localhost:8080/x"
    assert normalize("http://192.168.1.1") == "http://192.168.1.1"
    for bad in ("", "hello", "mailto:a@b.com", "file:///C:/x", "javascript:alert(1)", "ftp://a.com", "a b.com"):
        with pytest.raises(ValueError):
            normalize(bad)


@pytest.fixture
def site():
    pages = {}

    class H(BaseHTTPRequestHandler):
        def do_GET(self):
            status, kind, body = pages.get(self.path, (404, "text/html", b"no"))
            self.send_response(status)
            self.send_header("Content-Type", kind)
            self.end_headers()
            self.wfile.write(body)

        def log_message(self, *a):
            pass

    srv = HTTPServer(("127.0.0.1", 0), H)
    threading.Thread(target=srv.serve_forever, daemon=True).start()
    yield pages, f"http://127.0.0.1:{srv.server_port}"
    srv.shutdown()


def test_a_site_gives_its_name_and_best_icon(site, tmp_path):
    pages, base = site
    pages["/"] = (200, "text/html; charset=utf-8", b"""<title>Long title</title><meta property="og:site_name" content="My  Site">
        <link rel="icon" type="image/svg+xml" href="/v.svg"><link rel="icon" sizes="16x16" href="/16.png">
        <link rel="apple-touch-icon" href="/broken.png"><link rel="icon" sizes="192x192" href="/192.png">""")
    pages["/broken.png"] = (200, "image/png", b"not an image")
    pages["/192.png"] = (200, "image/png", png("red", 192))
    pages["/16.png"] = (200, "image/png", png("blue", 16))
    icons = IconStore(tmp_path)
    out = WebLookup(icons.put).look_up(base)
    assert out["label"] == "My Site" and out["reached"]
    assert Image.open(io.BytesIO(icons.get(out["icon"][4:]))).size == (192, 192)


def test_a_site_without_icon_or_answer_still_works(site, tmp_path):
    pages, base = site
    web = WebLookup(IconStore(tmp_path).put)
    assert web.look_up(base) == {"url": base, "label": "127.0.0.1", "icon": "", "reached": True}
    assert web.look_up("http://127.0.0.1:1")["reached"] is False


def test_bookmarks_of_chrome(tmp_path):
    f = tmp_path / "Google/Chrome/User Data/Default/Bookmarks"
    f.parent.mkdir(parents=True)
    f.write_text(json.dumps({"roots": {"bar": {"children": [
        {"type": "url", "name": "Zed", "url": "https://z.com"},
        {"type": "folder", "name": "Work", "children": [{"type": "url", "name": "apple", "url": "https://a.com"},
                                                          {"type": "url", "name": "js", "url": "javascript:x"}]}]}, "v": 1}}))
    assert [(b["title"], b["folder"], b["browser"]) for b in bookmarks({"LOCALAPPDATA": str(tmp_path)})] \
        == [("apple", "Work", "Chrome"), ("Zed", "", "Chrome")]


# ---- from the phone ----------------------------------------------------------------------------------------------------
@pytest.fixture
async def phone(env, tmp_path):  # noqa: F811
    """A connected phone: ask(type, **fields) -> the answer."""
    pc = FakePC(tmp_path)
    server = env["server"]
    lib = Library(ActionRunner(pc, workers=1), env["config"], IconStore(tmp_path / "icons"), tmp_path / "lib")
    server.library = lib
    lib.apps.on_change = server.push_apps_threadsafe
    token = await pair(env)
    ws = await env["session"].ws_connect(f"{env['base']}/ws", ssl=env["pin"])
    await ws.send_json({"t": "hello", "v": 1, "device": "test-device-01", "token": token, "have": env["config"].revision})

    class Phone:
        pass
    p = Phone()
    p.pc, p.lib, p.ws, p.env, p.token, p.n = pc, lib, ws, env, token, 0

    async def until(t, id=None):
        while True:
            m = await ws.receive_json(timeout=5)
            if m["t"] == t and (id is None or m.get("id") == id):
                return m

    async def ask(t, **fields):
        p.n += 1
        await ws.send_json({"t": t, "id": p.n, **fields})
        return await until(t, p.n)
    p.ask, p.until = ask, until
    yield p
    await ws.close()
    lib.close()


async def test_phone_lists_and_picks_apps(phone):
    a = await phone.ask("apps.get")
    assert a["ok"] and [x["name"] for x in a["apps"]] == ["Editor", "notes"], "the first question waits for the first scan"
    assert "apps" not in await phone.ask("apps.get", have=a["version"])
    editor, notes = (x["id"] for x in a["apps"])
    icons = (await phone.ask("apps.icons", ids=[editor, notes, "nope", 3]))["icons"]
    assert icons[notes] is None and base64.b64decode(icons[editor]).startswith(b"\x89PNG")
    items = (await phone.ask("apps.pick", ids=[notes, "gone", editor]))["items"]
    assert [i["label"] for i in items] == ["notes", "Editor"] and items[0]["icon"] == ""
    assert items[0]["action"] == {"type": "launch", "path": "shell:AppsFolder\\n!App"}
    assert phone.lib.icons.get(items[1]["icon"][4:])
    assert (await phone.ask("apps.favorite", app=editor, on=True))["ok"]
    assert not (await phone.ask("apps.favorite", app="gone", on=True))["ok"]


async def test_buttons_work_while_the_pc_is_still_searching(phone):
    await phone.ask("apps.get")
    phone.pc.gate = threading.Event()
    phone.pc.apps = [*phone.pc.apps, found("New", "C:\\new.lnk")]
    await phone.ws.send_json({"t": "apps.refresh", "id": 50})
    await phone.ws.send_json({"t": "press", "id": 51, "tile": "nope"})
    assert (await phone.until("ack", 51))["ok"] is False
    phone.pc.gate.set()
    seen = [await phone.ws.receive_json(timeout=5) for _ in range(2)]
    assert {m["t"] for m in seen} == {"apps.refresh", "apps.changed"}
    assert len(next(m for m in seen if m["t"] == "apps.refresh")["apps"]) == 3


async def test_phone_files_and_websites(phone, tmp_path):
    (tmp_path / "documents" / "a.exe").write_text("x")
    start = await phone.ask("files.list")
    docs = next(p["path"] for p in start["places"] if p["name"] == "Documents")
    assert [e["name"] for e in (await phone.ask("files.list", path=docs))["entries"]] == ["a.exe"]
    picked = await phone.ask("files.pick", path=os.path.join(docs, "a.exe"))
    assert picked["label"] == "a" and picked["icon"].startswith("img:") and "target" not in picked
    phone.pc.program_name = lambda path: "Program A"
    assert (await phone.ask("files.pick", path=os.path.join(docs, "a.exe")))["label"] == "Program A"
    refused = await phone.ask("files.list", path=str(tmp_path))
    assert not refused["ok"] and "settings on the PC" in refused["error"]
    assert "web address" in (await phone.ask("web.lookup", url="nonsense"))["error"]


async def test_nothing_is_shown_when_editing_from_phones_is_off(phone):
    phone.env["config"].save_server_settings({"phone_edit": False})
    for t in library_module.QUESTIONS:
        r = await phone.ask(t)
        assert not r["ok"] and "switched off" in r["error"]


async def test_rest_needs_a_paired_phone(phone):
    s, base, pin = phone.env["session"], phone.env["base"], phone.env["pin"]
    good = {"Authorization": f"Bearer {phone.token}", "X-DeckPad-Device": "test-device-01"}
    for headers in ({}, {**good, "Authorization": "Bearer wrong"}, {**good, "X-DeckPad-Device": "other-device"}):
        async with s.get(f"{base}/apps", ssl=pin, headers=headers) as r:
            assert r.status == 401
    async with s.get(f"{base}/apps", ssl=pin, headers=good) as r:
        editor, notes = (a["id"] for a in (await r.json())["apps"])
    async with s.get(f"{base}/apps/{editor}/icon", ssl=pin, headers=good) as r:
        assert r.content_type == "image/png" and (await r.read()).startswith(b"\x89PNG")
    async with s.get(f"{base}/apps/{notes}/icon", ssl=pin, headers=good) as r:
        assert r.status == 404


async def test_one_phone_cannot_flood_the_pc(phone):
    phone.pc.gate = threading.Event()
    for i in range(40):
        await phone.ws.send_json({"t": "apps.refresh", "id": 100 + i})
    assert "Too many" in (await phone.until("apps.refresh"))["error"]
    phone.pc.gate.set()


def test_folder_settings_are_checked(tmp_path, env):  # noqa: F811
    with pytest.raises(ConfigError):
        env["config"].save_server_settings({"browse_folders": "C:\\"})
    assert env["config"].save_server_settings({"browse_folders": ["desktop"]})["browse_folders"] == ["desktop"]


# ---- the real PC ----------------------------------------------------------------------------------------------------------
@windows
def test_windows_shortcuts_junk_and_icons(tmp_path):
    import subprocess

    from deckpad.platform.windows import WindowsPlatform, appscan
    pc = WindowsPlatform()
    pc.thread_init()
    cmd = os.path.join(os.environ["SystemRoot"], "System32", "cmd.exe")
    make = "$s=New-Object -ComObject WScript.Shell;" + "".join(
        f"$l=$s.CreateShortcut('{tmp_path}\\{n}.lnk');$l.TargetPath='{t}';$l.Arguments='{a}';$l.Save();"
        for n, t, a in (("Tool", cmd, "/k hi"), ("Uninstall Tool", cmd, ""), ("Gone", "C:\\no\\x.exe", ""), ("Page", str(tmp_path), "")))
    subprocess.run(["powershell", "-NoProfile", "-Command", make], check=True, timeout=60)
    (tmp_path / "Game.url").write_text("[InternetShortcut]\nURL=steam://rungameid/7\n")
    apps = {a["name"]: a for a in appscan.links_in(str(tmp_path))}
    assert set(apps) == {"Tool", "Game"}
    assert apps["Tool"]["exe"].lower() == cmd.lower() and apps["Tool"]["args"] == "/k hi"
    assert apps["Game"]["game"] and apps["Game"]["action"] == {"type": "open_url", "url": "steam://rungameid/7"}
    assert pc.shell_icon(cmd).mode == "RGBA" and pc.shell_icon("C:\\no\\x.exe") is None
    assert "Microsoft" in appscan.company_of(cmd)
    assert os.path.isdir(pc.known_folder("downloads")) and pc.known_folder("nonsense") is None


@windows
@pytest.mark.parametrize("exe,junk", [("unins000.exe", True), ("Update.exe", False), ("crashpad_handler.exe", True),
                                      ("obs64.exe", False), ("vc_redist.x64.exe", True)])
def test_windows_junk_programs(exe, junk):
    from deckpad.platform.windows.appscan import is_junk
    assert is_junk("", exe) is junk


# ---- what is there right now ------------------------------------------------------------------------------------------------
async def test_phone_lists_outputs_windows_and_media_apps(phone):
    phone.pc.audio_outputs = lambda: [{"id": "a", "name": "Headphones", "default": True}]
    phone.pc.open_windows = lambda: [{"app": "x.exe", "path": "C:\\x.exe", "name": "X", "title": "Doc"}]
    phone.pc.media_apps = lambda: [{"app": "n!App", "name": "N", "title": "", "playing": False}]
    assert (await phone.ask("audio.list"))["outputs"][0]["name"] == "Headphones"
    w = (await phone.ask("windows.list"))["windows"][0]
    assert "path" not in w and base64.b64decode(w["png"]).startswith(b"\x89PNG")
    assert (await phone.ask("media.list"))["apps"] == [{"app": "n!App", "name": "N", "title": "", "playing": False, "png": None}]


async def test_recording_keys_can_be_cancelled_and_ends_with_the_connection(phone):
    got = []

    def record(cancel, timeout):
        got.append(cancel)
        return ["ctrl", "m"] if len(got) == 1 else (cancel.wait(5) and [])
    phone.pc.record_keys = record
    assert (await phone.ask("keys.record"))["keys"] == ["ctrl", "m"]
    await phone.ws.send_json({"t": "keys.record", "id": 70})
    assert "already being recorded" in (await phone.ask("keys.record"))["error"]
    assert (await phone.ask("keys.cancel"))["ok"]
    await phone.ws.send_json({"t": "keys.record", "id": 71})
    while len(got) < 3:
        await asyncio.sleep(0.01)
    await phone.ws.close()
    assert await asyncio.to_thread(got[2].wait, 3), "a lost phone must not leave the keyboard blocked"


def test_audio_output_and_media_app_actions():
    runner = ActionRunner(DryRunPlatform(), workers=1)
    try:
        assert runner.run_sync({"type": "audio_output", "device": "d1", "name": "Headset"}).ok
        assert runner.run_sync({"type": "media", "op": "next", "app": "Spotify.exe"}).ok
        assert runner.run_sync({"type": "media", "op": "next"}).ok
        assert not runner.run_sync({"type": "audio_output"}).ok
        assert not runner.run_sync({"type": "media", "op": "next", "app": 3}).ok
        assert runner.platform.calls == [("audio_output", "d1"), ("media", "next", "Spotify.exe"), ("media", "next")]
    finally:
        runner.shutdown()


@windows
def test_a_combination_is_recorded_until_every_key_is_up():
    from deckpad.platform.windows.keyrec import Combo, key_name
    from deckpad.platform.windows.keys import VK
    c = Combo()
    assert c.event(0x41, False) is False, "a key held before recording still reaches its app"
    for vk, down in ((0x4D, True), (0xA3, True), (0xA3, True), (0xA0, True), (0x4D, False), (0xA3, False)):
        assert c.event(vk, down) and not c.done
    assert c.event(0xA0, False) and c.done
    assert c.keys() == ["ctrl", "shift", "m"]
    assert all(key_name(vk) in VK for vk in set(VK.values()))
