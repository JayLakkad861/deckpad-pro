"""The PC window's side of the deck: which phone shows what, switching profiles, looking for files, the tray menu."""
import asyncio
import sys
from types import SimpleNamespace

import pytest

from test_m2 import png_bytes
from test_m5 import comp  # noqa: F401  (a fixture)


async def test_switching_the_profile_of_the_phones(comp):  # noqa: F811
    app = comp.app
    pid = app.config.get()["profiles"][0]["id"]
    assert await comp("POST", "profile", json={"id": pid}) == {"phones": 0}
    assert "no longer exists" in (await comp("POST", "profile", 400, json={"id": "gone"}))["error"]
    token = app.devices.add("phone-x-000001", "Realme")
    async with comp.session.ws_connect(f"https://127.0.0.1:{app.server.port}/ws", ssl=False) as ws:
        await ws.send_json({"t": "hello", "v": 1, "device": "phone-x-000001", "token": token, "have": 0})
        assert (await ws.receive_json(timeout=5))["profiles"] is True
        await ws.send_json({"t": "profile.shown", "id": pid})
        for _ in range(50):
            phone = (await comp("GET", "state"))["phones"][0]
            if phone.get("profile"):
                break
            await asyncio.sleep(0.02)
        assert phone["online"] is True and phone["profile"] == pid and phone["link"] in ("usb", "wifi")
        assert app.status_text().startswith("Realme connected")
        assert await comp("POST", "profile", json={"id": pid}) == {"phones": 1}
        while (msg := await ws.receive_json(timeout=5))["t"] != "profile.show":
            pass
        assert msg["id"] == pid
    for _ in range(50):
        if not app.server.online():
            break
        await asyncio.sleep(0.02)
    assert app.status_text().startswith("No phone connected")
    assert (await comp("GET", "state"))["phones"][0]["online"] is False


async def test_the_window_sees_folders_the_phone_does_not(comp, tmp_path):  # noqa: F811
    folder = tmp_path / "somewhere"
    folder.mkdir()
    (folder / "note.txt").write_text("x")
    seen = await comp("POST", "library/files.list", json={"path": str(folder)})
    assert [e["name"] for e in seen["entries"]] == ["note.txt"]
    comp.app.config.save_server_settings({"browse_folders": ["desktop"]})
    with pytest.raises(Exception, match="(?i)allowed|place|folder|shared"):
        await comp.app.library.ask("files.list", {"path": str(folder)})
    await comp("POST", "library/nonsense", 404, json={})


async def test_a_background_picture_may_be_larger_than_an_icon(comp):  # noqa: F811
    big = png_bytes((1600, 720))
    name = (await comp("POST", "icons?kind=background", data=big))["icon"][4:]
    small = (await comp("POST", "icons", data=big))["icon"][4:]
    assert len(await comp("GET", f"icons/{name}")) > len(await comp("GET", f"icons/{small}"))


@pytest.mark.skipif(sys.platform != "win32", reason="the tray is made for Windows")
def test_tray_menu():
    from deckpad.tray.tray import Tray
    calls, online = [], {}
    app = SimpleNamespace(
        status_text=lambda: "No phone connected", open_companion=lambda page="": calls.append(("open", page)),
        show_pairing=lambda: calls.append("pair"), config=SimpleNamespace(get=lambda: {"profiles": [
            {"id": "a", "name": "Main"}, {"id": "b", "name": ""}]}),
        server=SimpleNamespace(online=lambda: online, show_profile_threadsafe=lambda p: calls.append(("show", p))))
    tray = Tray(app)
    items = {str(i.text): i for i in tray.icon.menu.items}
    assert list(items)[0] == "No phone connected" and {"Open editor", "Switch profile", "Pair a phone…", "Quit DeckPad Pro"} <= set(items)
    tray.icon()                      # a left click
    assert calls == [("open", "layout")]
    profiles = [i for i in items["Switch profile"].submenu.items if i.text in ("Main", "b")]
    assert [i.enabled for i in profiles] == [False, False]
    online["phone"] = {"link": "usb", "profile": "b"}
    profiles = list(items["Switch profile"].submenu.items)
    assert [(i.text, i.enabled, i.checked) for i in profiles] == [("Main", True, False), ("b", True, True)]
    profiles[0](tray.icon)
    assert calls[-1] == ("show", "a")
