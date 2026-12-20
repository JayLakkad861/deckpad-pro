# Writing a DeckPad plugin

A plugin is one Python file. It can add actions (things a button does) and live values (numbers for gauge, bar, graph and
number tiles). Both appear in the PC window and in the phone's editor, with a form built from the fields you list.

> A plugin runs with your full Windows rights. Only switch on plugins you wrote or trust.

## Quick start

1. Open DeckPad Pro from the tray and go to **Plugins → New plugin**. This creates `my_plugin.py` in
   `%APPDATA%\DeckPadPro\plugins`.
2. Switch it on. Go to **Deck**, pick a button, and choose "Say hello" under **Action**. Press **Test on this PC**.
3. Edit the file, then press **Reload** on the Plugins page.

## Example

```python
"""dice.py"""
import random
from deckpad.plugin import Plugin, PluginError, number, switch

plugin = Plugin("Dice", description="Roll dice from your deck", version="1.0", author="You",
                settings=[switch("loud", "Shout the result")])


@plugin.action("roll", "Roll dice", fields=[number("sides", "Sides", default=6, min=2, max=100)])
def roll(args, ctx):
    result = random.randint(1, int(args["sides"]))
    ctx.log.info("rolled %s", result)
    if result == 1:
        raise PluginError("You rolled a 1!")            # the button fails, and the phone shows this text
    return f"{result}{'!!!' if ctx.settings['loud'] else ''}"   # a returned string is shown on the phone


@plugin.metric("luck", "Today's luck", unit="%", max=100, every=5)
def luck(settings):
    return random.random() * 100
```

The file name is the plugin's id, so this action has the type `dice.roll` and the live value has the key `dice.luck`.
In `config.json` the action looks like `{"type": "dice.roll", "sides": 20}`.

## Reference

**`Plugin(name, description="", version="1.0", author="", settings=())`**: create exactly one, called `plugin`.
Write the name and description as plain strings. DeckPad reads them without running the file while the plugin is off.

**`@plugin.action(name, label, fields=(), hint="")`**: the function receives `(args, ctx)`.
- `args` holds every field, already checked and filled in with defaults.
- Return a string to show it on the phone, or nothing.
- Raise `PluginError("…")` for expected problems. Any other exception also fails the button, and its traceback goes to the Logs page.
- It runs on a worker thread, so waiting for a network reply is fine. Always set timeouts.

**`ctx`**

| | |
|---|---|
| `ctx.settings` | The plugin's settings, with defaults filled in |
| `ctx.log` | A standard Python logger; its output is on the Logs page |
| `ctx.run(action)` | Runs any other action, e.g. `ctx.run({"type": "media", "op": "next"})` |
| `ctx.device` | The id of the phone that pressed the button |
| `ctx.platform` | Keyboard, volume and window functions; see `pc/deckpad/platform/base.py` |

**`@plugin.metric(name, label, unit="", max=0, every=2)`**: the function receives the settings and returns a number, or `None`
for "no value". It is called every `every` seconds in the background, and only while something shows live values.
`max=0` means there is no natural maximum.

**Fields**: the first two arguments are always the key and the label.

| Field | Extra arguments | Value |
|---|---|---|
| `text`, `multiline` | `default`, `hint`, `required` | string |
| `number` | `default`, `min`, `max`, `hint` | int or float |
| `choice` | `options=[("value", "Shown text"), …]`, `default`, `hint` | string |
| `switch` | `default`, `hint` | bool |
| `secret` | `hint` | string; only allowed in `settings` |

## Good to know

- **Secrets** are encrypted with your Windows account in `%APPDATA%\DeckPadPro\plugins.json` (on other systems they are plain text). They are not sent to phones, shown again in the
  window, or put in backups. Action fields, however, are part of the deck, so phones and backups do contain them.
- **Names** use letters, digits and `_`, for the file as well as for actions and live values.
- **Third-party packages** work only when you run DeckPad from source, with the package installed in the same Python environment.
  The installed app has Python's standard library (without tkinter) and what DeckPad itself uses, such as `aiohttp`.
- **Loading** has 10 seconds. Don't connect to anything at import time; do it in the action.
- **Dry run** (`--dry-run`) only replaces keyboard, volume and app control. Plugin code really runs.
- A button that uses a plugin which is off or missing shows an error when pressed. Nothing else breaks.

The three built-in plugins in `pc/deckpad/plugins/bundled/` are good examples: `http_request.py` (short), `home_assistant.py`
(settings and a live value) and `obs.py` (a WebSocket connection).
