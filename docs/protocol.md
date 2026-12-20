# DeckPad protocol v1

Transport: TLS (self-signed certificate, pinned by SHA-256 fingerprint) on one port, default 8765.
Over USB the phone connects to `127.0.0.1:8765`, which `adb reverse` forwards to the PC.

## Pairing (HTTPS)

1. The PC opens a pairing window. It makes a 6-digit code that works once, for 120 s, and is
   cancelled after 5 wrong tries. The QR code holds:
   `{"app":"deckpad","v":1,"name":"PC-NAME","port":8765,"hosts":["127.0.0.1",...],"code":"123456","fp":"<sha256 hex>"}`
2. The phone sends `POST /api/pair` with body `{"code","deviceId","deviceName"}`.
   - `200 {"token","name"}`: the token is 256 bits, and the PC stores only its SHA-256.
   - `403 {"error":"pairing_closed" | "wrong_code"}`, `400 {"error":"bad_device_id"}`.
3. `GET /api/info` returns `{"app","version","protocol","name","pairing"}`. It needs no auth and is used for diagnostics.

## Live connection (WebSocket `/ws`)

All messages are JSON objects with a `t` (type) field.

| Direction | Message | Notes |
|---|---|---|
| phone → PC | `{"t":"hello","v":1,"device":ID,"token":TOKEN,"have":REV}` | Must be the first message, within 5 s. `have` is the revision of the phone's cached config (0 if none). |
| PC → phone | `{"t":"welcome","v":1,"server":NAME,"version":"1.2.0","revision":REV,"configSame":bool,"profiles":true}` | `profiles`: this PC understands `profile.shown`. |
| PC → phone | `{"t":"config","revision":REV,"config":{...}}` | Sent after welcome unless `configSame`, and again whenever config.json changes. |
| phone → PC | `{"t":"press","id":N,"tile":TILE_ID,"trigger":"press"\|"hold"\|"double"}` | `hold` runs the tile's `holdAction`, `double` its `doubleAction` (both fall back to `action`). A `toggle` action is resolved by the PC: it runs `off` when the tile is on, else `on`, then flips the state. Its ack carries `"value":{"on":bool}`. |
| PC → phone | `{"t":"ack","id":N,"ok":bool,"ms":1.2,"error":null\|"msg","value":any}` | `ms` is the action's execution time on the PC. |
| phone → PC | `{"t":"ping","ts":X}` / `{"t":"config.get"}` | Replies: `{"t":"pong","ts":X}` / a `config` message. |
| PC → phone | `{"t":"error","code":"unauthorized"\|"protocol_version"\|"bad_json"\|"unknown_type"\|"bad_message"}` | |
| phone → PC | `{"t":"config.put","id":N,"base":REV,"force":bool,"config":{...}}` | Saves the phone's edited layout. `base` is the revision the edit started from. The PC keeps its own `server` section. |
| PC → phone | `{"t":"config.result","id":N,"ok":true,"revision":REV}` | Then the new config is pushed to **every** connected phone. |
| PC → phone | `{"t":"config.result","id":N,"ok":false,"code":"conflict","revision":REV,"error":"…"}` | `config.json` changed since `base`. The phone offers Overwrite (`force:true`) or Discard. `code:"invalid"` means validation failed, or editing from phones is switched off (`server.phone_edit: false`). Nothing was written. |
| phone → PC | `{"t":"action.test","id":N,"tile":TILE_ID,"action":{…}}` | Runs an action that is not saved yet (**Test on the PC** in the editor). Refused while `phone_edit` is off. |
| PC → phone | `{"t":"action.tested","id":N,"ok":bool,"error","value"}` | |
| phone → PC | `{"t":"icon.put","id":N,"data":BASE64,"kind":"background"}` | Uploads an image (max 4 MB). The PC re-encodes it to a PNG of at most 256 px, or at most 1600 px when the optional `kind` is `background`. |
| PC → phone | `{"t":"icon.saved","id":N,"ok":true,"icon":"img:<20 hex>.png"}` | The name is the content hash. Put it in a tile's `icon`. |
| phone → PC | `{"t":"icon.get","id":N,"name":"<20 hex>.png"}` | The phone fetches icons it does not have cached. |
| PC → phone | `{"t":"icon","id":N,"name":…,"ok":bool,"data":BASE64}` | |
| phone → PC | `{"t":"vitals.sub","on":bool}` | Start or stop live vitals. The phone subscribes only while a page with live tiles (or the editor) is on screen, and unsubscribes 3 s after it leaves. The PC measures nothing while nobody is subscribed. |
| PC → phone | `{"t":"vitals.meta","metrics":[{"key","label","unit","max","group"}]}` | Sent on subscribe and whenever the list changes (e.g. LibreHardwareMonitor is started). `max` 0 = no natural maximum. |
| PC → phone | `{"t":"vitals","ts":MS,"m":{"cpu.usage":12.5,…}}` | One sample every `server.vitals_interval_ms` (default 1000). A missing key means "no reading this time". |
| PC → phone | `{"t":"state","tiles":{"mute":true,"rec":false}}` | On/off of every toggle tile. Sent after welcome (and `config`), and again to every phone whenever one changes: by a press, or when a sensed state (`mute`, `mic_mute`) changes on the PC (checked every 2 s while a phone is connected). Saved in `states.json`. |
| PC → phone | `{"t":"profile","id":PROFILE_ID\|null,"app":"obs64.exe"\|null}` | The profile whose `apps` lists the app in front on the PC, checked every second while a phone is connected. Sent after welcome and when the matching profile changes. `null` id = no profile claims the app: the phone goes back to the profile the user picked. The Windows shell (desktop, taskbar, Start) is ignored. |
| PC → phone | `{"t":"profile.show","id":PROFILE_ID}` | Chosen in the PC window or the tray. The phone switches as if it had been picked there. |
| phone → PC | `{"t":"profile.shown","id":PROFILE_ID}` | The profile on the phone's screen, after welcome and whenever it changes. Only sent when welcome has `profiles`. |
| phone → PC | `{"t":"actions.get"}` | Asks which plugin actions exist. |
| PC → phone | `{"t":"actions","plugins":[{"type":"obs.scene","label","plugin","hint","fields":[{"key","label","kind","default",…}]}]}` | The answer, and again to every phone that asked whenever plugins change. `kind` is `text`, `multiline`, `number`, `choice` (with `options`) or `switch`. If an ack's `value` is a string, the phone shows it. |

### Picking apps, files and websites

Questions a picker asks while a tile is made. Each is `{"t":TYPE,"id":N,…}` and is answered with the same `t` and `id` plus
`"ok":true` and the fields below, or `"ok":false,"error":"…"`. Answers can come in any order, and presses never wait for them.
A phone can have 24 questions open. All are refused while `server.phone_edit` is `false`.

| `t` | Asked with | Answer |
|---|---|---|
| `apps.get` | `have`: version of the cached list | `version`, `scanned` (Unix s), `scanning`, and `apps` unless `have` is current: `[{"id","name","publisher","kind":"desktop"\|"store"\|"portable","game","used","fav"}]` |
| `apps.refresh` | | Searches the PC again, then answers like `apps.get` |
| `apps.icons` | `ids` (max 60) | `icons`: `{id: BASE64 PNG of 96 px, or null}` |
| `apps.pick` | `ids` (max 60) | `items`: `[{"id","label","icon":"img:…","action"}]` in the same order, ready for tiles. `icon` is `""` if the app has none. |
| `apps.favorite` | `app`, `on` | |
| `files.list` | `path` (`""` = start), `programs`: only show programs | Start: `places`, `pinned`, `recent`. Folder: `path`, `crumbs`, `entries`: `[{"name","path","dir","size","modified"}]` (folders first, max 2000, then `more` is true), `pinned` |
| `files.pin` | `path`, `on` | |
| `files.pick` | `path` | `label`, `icon`, `action` |
| `web.lookup` | `url` | `url`, `label`, `icon`, `reached`. The PC asks the website itself. |
| `web.bookmarks` | | `bookmarks`: `[{"title","url","folder","browser"}]` |
| `audio.list` | | `outputs`: `[{"id","name","default"}]` |
| `media.list` | | `apps`: `[{"app","name","title","playing","png"}]`, the apps that have something to play |
| `templates.list` | | `templates`: the starter decks, and `changed`: whether the deck is no longer the one DeckPad came with. |
| `windows.list` | | `windows`: `[{"app","name","title","png"}]`, the one in front first. `app` is the exe name. |
| `keys.record` | | `keys`: the shortcut pressed on the PC's keyboard, `[]` when none came within 10 seconds. Those key presses reach no other program. One phone at a time. |
| `keys.cancel` | | Ends the recording. |

`{"t":"apps.changed"}` goes to phones that asked for the list when a search finds something new.

The list is also there over HTTPS: `GET /apps` and `GET /apps/{id}/icon` (PNG), with the headers `Authorization: Bearer TOKEN` and
`X-DeckPad-Device: ID`.

Close codes: `4001` unauthorized, `4002` protocol version mismatch, `4003` device unpaired on the PC.
Both sides also send WebSocket-level pings (PC every 20 s, phone every 15 s) to detect dead links.

## Config (config.json, schema 1)

```jsonc
{
  "schema": 1, "revision": 3,
  "server": { "port": 8765, "lan_enabled": false, "adb_reverse": true, "adb_path": "" },  // PC only
  "deck": {
    "haptics": true, "clickSound": false, "keepScreenOn": true, "fireOnDown": false,
    "tileRadius": 16,      // 0-64 dp
    "tileSpacing": 10,     // 0-48 dp
    "pagePadding": 8,      // 0-64 dp
    "iconScale": 0.34,     // 0.05-0.9, icon size as a fraction of the tile's short side
    "labelScale": 0.14,    // 0.04-0.4
    "tileAspect": 0.0,     // 0 = fill the screen, otherwise width/height of a cell (1 = square), max 4
    "showLabels": true,
    "tileStyle": "flat",   // flat, glass, neumorphic, outlined
    "glow": false,         // a soft light around tiles that are on
    "ripple": false,       // a wave from the finger while pressing
    "backdrop": { "type": "theme", "color": "", "color2": "", "image": "", "dim": 0.35 },
                           // type: theme, solid, gradient, image ("img:…", darkened by dim 0-0.9), animated
    "dashboard": [],       // cards in order: { "metric": "cpu.usage", "type": "ring", "warn": 75, "crit": 90 }
                           // type: ring, gauge, line, bar, value. [] = chosen automatically
    "theme": { "mode": "dark",     // dark | amoled | light | dynamic (Android 12+) | custom
               "accent": "blue",  // "" = the theme's own; blue, mint, violet, coral, amber, or "#RRGGBB"
               "custom": { "background": "#0B1020", "tile": "#1C2541", "text": "#FFFFFF", "accent": "#5BC0BE" } }
  },
  "activeProfile": "default",
  "profiles": [{ "id": "default", "name": "Default", "pages": [
    { "id": "main", "name": "Main", "rows": 3, "cols": 5, "tiles": [
      { "id": "play", "row": 0, "col": 1, "rowSpan": 1, "colSpan": 1,
        "label": "Play/Pause", "icon": "⏯", "bg": "#37474F", "fg": "#FFFFFF",
        "action": { "type": "media", "op": "play_pause" },
        "holdAction": { "type": "media", "op": "stop" } }
    ]}
  ]}]
}
```

Tile style fields (all optional; `""` means "use the theme"):

| Field | Meaning |
|---|---|
| `icon` | Emoji or short text, `mi:<name>` (built-in Material icon, e.g. `mi:volume_up`), or `img:<hash>.png` (uploaded image, stored in `%APPDATA%\DeckPadPro\icons`) |
| `bg`, `bg2` | Background colour; with `bg2`, a top-to-bottom gradient |
| `fg` | Label and icon colour |
| `pressedBg` | Background while pressed |
| `border`, `borderWidth` | Border colour and width (0-8 dp) |
| `iconScale` | Overrides the deck's icon size for this tile |
| `style` | Overrides the deck's `tileStyle`; `""` = like the deck |
| `radius` | Overrides the deck's corners, 0-64; `-1` = like the deck |
| `labelPos` | `bottom`, `top`, `hidden`, or `only` (label only, large) |
| `bold` | Bold label |

Colours are `#RRGGBB` or `#AARRGGBB`. A config from the first versions (with `deck.background`) is upgraded automatically.

### Advanced tiles, pages and profiles

| Where | Field | Meaning |
|---|---|---|
| tile | `doubleAction` | Action for a double tap. Only tiles with one delay single taps (~300 ms) |
| tile | `confirm` | `true`: the phone asks before running the tap action |
| tile | `pcHotkey` | Keyboard shortcut on the PC for the tap action, e.g. `["ctrl","alt","f1"]`. Phones keep it unchanged |
| tile | `onLabel`, `onIcon`, `onBg` | A toggle tile's look while on. With neither `onBg` nor `bg`, the tile is filled with the accent (style `outlined`: outlined in it) |
| page | `folder` | `true`: not reachable by swiping; opened by a `folder` action |
| profile | `apps` | Exe names, e.g. `["obs64.exe"]`. The deck switches to this profile while one is in front on the PC |

Action types `folder` (`page`), `back` and `profile` (`profile`) are carried out by the phone and never sent to the PC.
For the types the PC runs (`multi`, `delay`, `text`, `script`, `window`, `system`, `toggle`), see [configuration.md](configuration.md).
Inside the editor, `activeProfile` means the profile being edited. On save, the phone writes back the profile marked "opens first".

### Live-data tiles

```jsonc
{ "id": "cpu", "row": 0, "col": 0, "label": "CPU",
  "widget": { "type": "gauge",        // gauge | bar | graph | value
              "metric": "cpu.usage",
              "max": 100,             // optional full scale; default = the metric's natural max, else automatic
              "warn": 70, "crit": 90, // optional: amber / red from here; crit < warn means "low is bad"
              "color": "",            // optional normal colour, "" = theme accent
              "span": 60 },           // graph: seconds shown (10-120)
  "action": { "type": "hotkey", "keys": ["ctrl", "shift", "esc"] } }   // optional, as for any tile
```

Metric keys:

| Source | Keys |
|---|---|
| psutil (always) | `cpu.usage`, `cpu.core.N`, `ram.usage`, `ram.used`, `swap.usage`, `disk.read`, `disk.write`, `disk.<drive>.usage`, `disk.<drive>.free` (drive = `C`, `D`…), `net.down`, `net.up`, `uptime`, `battery.level`, `battery.plugged` |
| NVIDIA (NVML) | `gpu.usage`, `gpu.mem.usage`, `gpu.mem.used`, `gpu.temp`, `gpu.power`, `gpu.clock`, `gpu.fan`, `gpu.encoder` (second GPU: `gpu1.*`). A key the GPU doesn't support is left out. |
| LibreHardwareMonitor | `cpu.temp`, `cpu.power`, `cpu.clock` |

Units: `%`, `°C`, `W`, `MHz`, `B` (bytes), `B/s`, `s` (seconds). The phone scales bytes to KB/MB/GB.

PC-only settings in `server`: `vitals_interval_ms` (250-10000, default 1000) and `lhm_url`
(default `http://127.0.0.1:8085/data.json`; `""` turns it off).

Tile ids must be unique across the whole file. Built-in action types are listed in
`pc/deckpad/actions/builtin.py`.

## The PC window's local API

The window is a web page served on `http://127.0.0.1:8766` (or a free port if that one is taken). It is separate from the phone's
server and never listens on the network. Every `/api` call needs the header `X-DeckPad-Key`, a random key made at each start and
handed to the window in the URL fragment. Requests with another `Host` are refused, so a website can't reach it.
It is internal and can change between versions; the routes are in `pc/deckpad/companion/server.py`.
