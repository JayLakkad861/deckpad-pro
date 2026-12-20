"""Stage 3: tile styles, backgrounds, dashboard cards, starter decks, testing an action from the phone."""
import copy
import io

import pytest
from PIL import Image

from deckpad.actions import ActionRunner
from deckpad.companion import backup
from deckpad.core.config_store import ConfigError, ConfigStore, is_untouched, validate
from deckpad.core.defaults import default_config
from deckpad.core.icons import IconStore
from deckpad.core.templates import templates
from deckpad.platform.dryrun import DryRunPlatform
from test_m2 import conn, png_bytes  # noqa: F401  (conn is a fixture)

STYLE = {"tileStyle": "glass", "glow": True, "ripple": True,
         "backdrop": {"type": "gradient", "color": "#112233", "color2": "#000000", "image": "", "dim": 0.2},
         "dashboard": [{"metric": "cpu.usage", "type": "ring", "warn": 70, "crit": 90}]}


@pytest.mark.parametrize("key,value", [
    ("tileStyle", "shiny"), ("glow", 1), ("ripple", None), ("backdrop", "red"), ("backdrop", {"type": "video"}),
    ("backdrop", {"type": "image", "image": 4}), ("backdrop", {"type": "image", "dim": 2}), ("dashboard", {}),
    ("dashboard", [{"metric": "cpu.usage", "type": "pie"}]), ("dashboard", [{"type": "ring"}]),
    ("dashboard", [{"metric": "cpu.usage", "type": "ring", "warn": "x"}]), ("dashboard", [3])])
def test_bad_style_is_refused(key, value):
    cfg = default_config()
    cfg["deck"][key] = value
    assert any(key in e for e in validate(cfg))


def test_good_style_is_accepted():
    cfg = default_config()
    cfg["deck"].update(copy.deepcopy(STYLE))
    cfg["profiles"][0]["pages"][0]["tiles"][0].update(style="outlined", radius=0)
    assert validate(cfg) == []
    cfg["profiles"][0]["pages"][0]["tiles"][0].update(style="round", radius=99)
    assert len(validate(cfg)) == 2


def test_an_older_phone_app_does_not_lose_the_new_settings(tmp_path):
    store = ConfigStore(tmp_path / "config.json")
    cfg = store.load()
    cfg["deck"].update(copy.deepcopy(STYLE))
    cfg["deck"]["theme"]["accent"] = "violet"
    cfg["profiles"][0]["pages"][0]["tiles"][0].update(style="outlined", radius=2)
    now = store.save(cfg)

    old = copy.deepcopy(now)                        # what a 1.0.4 phone sends back after an edit
    for k in STYLE:
        del old["deck"][k]
    del old["deck"]["theme"]["accent"]
    tile = old["profiles"][0]["pages"][0]["tiles"][0]
    del tile["style"], tile["radius"]
    tile["label"] = "Edited"
    saved = store.save_from_client(old, now["revision"])
    assert {k: saved["deck"][k] for k in STYLE} == STYLE and saved["deck"]["theme"]["accent"] == "violet"
    tile = saved["profiles"][0]["pages"][0]["tiles"][0]
    assert (tile["label"], tile["style"], tile["radius"]) == ("Edited", "outlined", 2)

    new = copy.deepcopy(saved)                      # a current phone can still switch them off
    new["deck"].update(tileStyle="flat", dashboard=[])
    saved = store.save_from_client(new, saved["revision"])
    assert saved["deck"]["tileStyle"] == "flat" and saved["deck"]["dashboard"] == []
    for junk in ({"deck": 3}, {"profiles": [3]}, {"profiles": [{"pages": [{"tiles": ["x"]}]}]}):
        with pytest.raises(ConfigError):
            store.save_from_client({**new, **junk}, None, force=True)


def test_untouched_until_something_is_changed(tmp_path):
    store = ConfigStore(tmp_path / "config.json")
    cfg = store.load()
    assert is_untouched(cfg)
    cfg["deck"]["tileRadius"] = 3
    assert not is_untouched(store.save(cfg))


# ---- starter decks ---------------------------------------------------------------------------------------------
def test_starter_decks_are_valid_and_every_action_runs():
    runner = ActionRunner(DryRunPlatform(), workers=1)
    names = []
    for t in templates():
        names.append(t["name"])
        cfg = default_config()
        cfg["profiles"] = [{"id": t["id"], "name": t["name"], "pages": t["pages"]}]
        cfg["activeProfile"] = t["id"]
        assert validate(cfg) == [], t["id"]
        for tile in (x for p in t["pages"] for x in p["tiles"]):
            assert tile.get("action") or tile.get("widget"), tile["label"]
            if tile.get("action") and tile["action"]["type"] != "toggle":     # toggles are run by the server
                r = runner.run_sync(tile["action"])
                assert r.ok or "does not exist" in r.error, r.error
    assert names == ["Gaming", "Streaming", "Productivity", "Developer", "Minimal"]


# ---- background pictures ---------------------------------------------------------------------------------------
def test_backgrounds_stay_large_and_survive_a_backup(tmp_path):
    icons = IconStore(tmp_path / "icons")
    name = icons.put(png_bytes((3000, 1500)), background=True)
    assert name.endswith(".jpg")
    with Image.open(io.BytesIO(icons.get(name))) as img:
        assert img.size == (1600, 800)
    store = ConfigStore(tmp_path / "config.json")
    cfg = store.load()
    cfg["deck"]["backdrop"] = {"type": "image", "image": f"img:{name}"}
    store.save(cfg)
    data = backup.make_backup(store, icons)

    other = IconStore(tmp_path / "icons2")
    fresh = ConfigStore(tmp_path / "config2.json")
    fresh.load()
    restored = backup.restore(fresh, other, data, "replace")
    assert other.get(restored["deck"]["backdrop"]["image"][4:])[:2] == b"\xff\xd8"


# ---- testing an action ------------------------------------------------------------------------------------------
async def test_phone_can_try_an_action_unless_editing_is_off(conn):  # noqa: F811
    a, store = conn["a"], conn["store"]
    await a.send_json({"t": "action.test", "id": 1, "action": {"type": "media", "op": "next"}})
    assert await a.receive_json(timeout=5) == {"t": "action.tested", "id": 1, "ok": True, "error": None, "value": None}
    await a.send_json({"t": "action.test", "id": 2, "action": "x"})
    assert (await a.receive_json(timeout=5))["ok"] is False
    store.save_server_settings({"phone_edit": False})
    await a.send_json({"t": "action.test", "id": 3, "action": {"type": "media", "op": "next"}})
    r = await a.receive_json(timeout=5)
    assert r["ok"] is False and "switched off" in r["error"]
