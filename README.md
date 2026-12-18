# DeckPad Pro

DeckPad Pro turns an old Android phone into a wired (USB) or wireless control deck for your PC. It is open source (MIT).

**Needs:** Windows 10 or 11 (64-bit) and an Android 7.0 or newer phone. Tested on Windows 11 with a Realme 6i (Android 11).

**Just want to use it?** Download the setup program from [Releases](../../releases), then follow sections 1a, 2, 3 and 4.
If there is no release yet, build it yourself (section 8).

```
deckpad-pro/
├── pc/                    Python companion app (tray, HTTPS + WebSocket server, actions)
│   ├── deckpad/           the package (core/, server/, actions/, plugins/, companion/, platform/, tray/)
│   ├── tests/             pytest suite, including a full pair → connect → press round trip
│   ├── tools/             sim_phone.py (a pretend phone for testing), release.py (signs updates)
│   ├── packaging/         builds the Windows setup program
│   └── deckpad_tray.pyw   no-console launcher (also used by "Start with Windows")
├── android/               Kotlin + Jetpack Compose app (Gradle wrapper included)
├── dist/                  build results (not in the repository)
├── docs/protocol.md       wire protocol and config format
├── docs/plugins.md        how to write a plugin
└── tools/usb-connect.ps1  manual USB tunnel helper
```

## What M1 does

- **USB connection.** The PC app keeps `adb reverse tcp:8765 tcp:8765` applied to the phone and re-applies it after re-plugging, an adb restart or sleep. The phone connects to its own `127.0.0.1:8765`.
- **Security.**
  - TLS with a self-signed certificate. The phone pins its SHA-256 fingerprint from the QR code.
  - Pairing uses a 6-digit code that works once, for 2 minutes, with 5 tries.
  - Each phone gets a 256-bit device token. The PC stores only a hash of it.
  - Phones can be unpaired from the tray menu, which disconnects them immediately.
  - Nothing touches the internet.
- **PC tray app.** Status, open the DeckPad window, pair a new phone, unpair, open the log, start with Windows, quit.
- **Phone app:**
  - QR or manual pairing.
  - Full-screen deck with multiple pages (swipe between them), tiles spanning cells (2×1, 2×2…), and emoji icons.
  - Long-press actions, haptics, keep screen on, and auto-reconnect.
  - The config is cached, so the deck appears instantly.
- **Actions:** open website, open file/folder, launch app, media play/pause/next/prev/stop, volume up/down/set/mute, mic mute, keyboard shortcuts.
- **Live config.** Edit `config.json` and the phone updates within about 1 second. A broken edit is ignored and the last good config is kept.

## New in M2: the layout editor

- **Edit on the phone.** Tap the ✏️ pencil in the status bar (or Settings → Edit layout).
  - Tap **+** in an empty cell to add a tile. Tap a tile to edit it.
  - Long-press a tile and drag it to move it. Drop it on another tile to swap the two.
  - **Pinch** the grid to change rows and columns (out = more cells, in = fewer). A shrink that would cut off a tile is refused.
  - Page tabs at the bottom: tap the current tab (or ⚙ Tune) for page name, exact rows/columns, order, and delete. **+ Page** adds one.
  - **Undo/redo** (up to 100 steps), copy/paste, and duplicate tiles.
- **Tile inspector** with three tabs: Look, Tap action, Long press.
  - Label, label position (below, above, hidden, label only), and bold.
  - Icon: any emoji or text, ~110 built-in Material icons with search, or **your own picture** (resized to 256 px and stored on the PC, so every phone sees it).
  - Per-tile icon size.
  - Colours: background, gradient, text/icon, pressed, and border plus width. Each has a palette and a hex field; "theme" means it follows the theme.
  - Width/height steppers for spans.
  - The action editors don't require JSON knowledge. Custom JSON is still available.
- **Deck style** (🎨 Palette button).
  - Themes: AMOLED black, Dark, Light, Material You (Android 12+), or Custom with 4 colours. Export/import themes via the clipboard.
  - Sizes: icon and label size, corner radius, tile spacing, page padding.
  - Tile shape: fill the screen, square, or a custom ratio.
  - Behaviour: show labels, vibration, click sound, keep screen on, trigger on touch-down. Everything previews live.
- **Saving.** Nothing reaches the PC until you tap **Save**, and then every connected phone updates.
  - If `config.json` was edited on the PC meanwhile, you choose **Overwrite with mine** or **Discard mine**.
  - The PC validates everything first, so a bad save is rejected and nothing is written.
- **Editing PIN.** Settings → Set PIN (4–8 digits) locks the editor on that phone; pressing tiles still works. Only a salted hash is stored.

## New in M3: live PC vitals

- **Any tile can show live data.** In the editor, tap a tile → **Live data** and choose:
  - **Gauge**: a ring.
  - **Bar**.
  - **Graph**: the last 10–120 s.
  - **Number**.
  Then pick what it shows from the list your PC reports. A live tile can still have a tap action; for example, the CPU gauge opens Task Manager.
- **Ready-made dashboard.** New installs get a **Vitals** page. On an existing deck, open the editor and tap **+ Vitals page** at the bottom.
  It only uses metrics your PC actually reports. For example, without LibreHardwareMonitor, the CPU-temperature tile becomes VRAM used.
- **What's measured:**
  - CPU load (total and per core).
  - RAM and page file.
  - Each drive's usage and free space, plus disk read/write speed.
  - Download/upload speed, battery and charger, uptime.
  - From the **GTX 1650** (through NVIDIA's own driver library): load, VRAM, temperature, power draw, clock and video-encoder load.
- **Warning colours.** Each live tile has a warning (amber) and a critical (red) level. Sensible defaults are filled in, e.g. GPU temperature 75/85 °C.
  For things where low is bad, like battery, set critical below warning.
- **Light on both devices.**
  - The phone only asks for data while a page with live tiles is on screen, so other pages cost nothing.
  - The PC samples once a second only while a phone is watching: about 0.1% CPU on a Ryzen 5 4600H. When nobody is watching, nothing is measured.
  - Change the rate with `server.vitals_interval_ms` in `config.json`.

### CPU temperature (optional): LibreHardwareMonitor

Windows has no standard way for apps to read the CPU temperature, so DeckPad borrows it from LibreHardwareMonitor (free, open source):
1. Download it from https://github.com/LibreHardwareMonitor/LibreHardwareMonitor/releases and extract it anywhere.
2. Run `LibreHardwareMonitor.exe` **as administrator**. Ryzen temperatures need admin rights.
3. Menu **Options → Remote Web Server → Run**. Leave the port at 8085.
   Also tick **Options → Start Minimized**, **Minimize To Tray** and **Run On Windows Startup** if you want it always on.
4. Within 30 s DeckPad picks up **CPU temp**, **CPU power** and **CPU clock** (logged as "LibreHardwareMonitor found").

The web server only needs to be reachable from this PC. If Windows Firewall asks, you can choose **Cancel**.

## New in M4: advanced actions

All of these are set up in the phone's editor. Tap a tile → **Tap action**, **Long press** or **Double tap**.

- **Multi-action (macros).** Several steps run in order, with **Delay** steps between them (up to 50 steps).
  Choose whether to stop at the first failing step. Steps can be anything below except toggles and folders.
- **Type text.** Types any text into the app in front: any language, emoji, and new lines (Enter). Optionally presses Enter at the end.
- **Toggles (on/off tiles).** The tile shows its state: an "on" label, icon and colour (Look tab), or an accent outline.
  - **Speaker mute** and **Mic mute** toggles follow the *real* Windows state. Mute with the keyboard and the tile flips within about 2 s.
  - **Its own state**: two actions of your choice, e.g. OBS "start recording" / "stop recording" hotkeys. The PC remembers the state, also across restarts.
- **Window control.** Bring an app to the front, minimize, maximize, maximize/restore, restore or close it, by exe name (`spotify.exe`), or the window in front.
  "Bring to front" can start the app when it isn't running.
- **Scripts.** PowerShell, Command Prompt, Python, or a `.ps1` / `.bat` / `.cmd` / `.py` file. Scripts run hidden.
  Fire-and-forget by default. With **Wait for it to finish**, a failure shows on the phone with the script's last output.
- **Power / lock.** Lock, screen off, sleep, hibernate, sign out, restart and shut down (with an optional countdown), and **cancel shutdown**.
- **Ask before running.** A per-tile switch: the phone asks "Are you sure?" first. The default Power tiles that sleep, restart or shut down have it on.
- **Double tap.** A second action per tile. Only tiles that have one wait about 0.3 s after a tap, so every other tile stays instant.
- **Folders.** Mark a page as a **Folder page** (page settings). It disappears from swiping and opens from an **Open folder** tile.
  Close it with the ← arrow, the phone's Back gesture, or a **Close folder** tile.
- **Profiles.** Separate decks, e.g. *Default*, *Streaming*, *Photoshop*. Tap the profile name at the top of the editor to add, rename or delete profiles, and to choose which one opens first.
  - On the deck, tap the profile chip in the status bar to switch.
  - A **Switch profile** action does it from a tile.
  - **Automatic switching.** List exe names under "Switch to it when these PC apps are in front", e.g. `obs64.exe`.
    When that app comes to the front on the PC, the deck switches within about 1 s (marked with ⟳ in the chip).
    When you go to another app, it returns to the profile you picked. Clicking the desktop or taskbar doesn't count.
- **New default deck** (fresh installs only, so your current deck is untouched):
  - Sound/Mic are real toggles.
  - The second page has a Spotify tile (front / start; long press minimizes).
  - A **Power** tile opens a folder with Lock, Screen off, Sleep, Restart and Shut down. Long-press Shut down to cancel.

  To get the new defaults on an existing install, rename `%APPDATA%\DeckPadPro\config.json` (the PC writes a fresh one at start). Or build the same tiles in the editor.

## New in M5: the PC window and plugins

**The DeckPad window.** Click the tray icon (or right-click → **Open DeckPad Pro**).

- **Deck.** Edit the deck with mouse and keyboard, on a preview that looks like the phone.
  - Click an empty cell to add a button. Drag a button to move or swap it, and drag its corner to resize it.
  - Ctrl+C/V/D, Ctrl+Z/Y, Delete, arrows to move and Shift+arrows to resize. **Record** captures a keyboard shortcut.
  - **Test on this PC** runs an action without saving. Keyboard, text and window actions wait 3 s so you can click the right app.
  - **Save** (Ctrl+S) updates the phone at once. If the deck was changed on the phone meanwhile, you choose which version stays.
- **Phones.** Pair with a QR code, see who is connected, unpair.
- **Plugins.** Switch plugins on, fill in their settings, create your own.
- **Log.** Live, with a filter. Failed actions show up here with the reason.
- **Settings.** Start with Windows, USB, Wi-Fi, port, adb path, vitals speed, LibreHardwareMonitor address. They apply without a restart.
  - **Backup:** one zip with your profiles, style and pictures. Restoring can replace your deck or add the profiles next to your own.
    It warns you when a backup contains scripts or starts programs.

**Built-in plugins** (all off until you switch them on; afterwards their actions also appear in the phone's editor):

| Plugin | What it does | Setup |
|---|---|---|
| Web request | Calls any URL: webhooks, IFTTT, your own services. Can show the reply on the phone | None |
| OBS Studio | Switch scene, stream, record, mute a source, show/hide a source, virtual camera, replay. Live frame rate and CPU | OBS 28+: Tools → WebSocket Server Settings → enable, then copy the password |
| Home Assistant | Toggle any device, call any action (scenes, scripts), one sensor as a live value | Address and a long-lived access token |

**Your own plugins** are single Python files. See [docs/plugins.md](docs/plugins.md).

## New in M6: installer, PC shortcuts, updates, security

- **Setup program.** Installs for your Windows account without administrator rights or Python. Uninstalling keeps your deck in `%APPDATA%\DeckPadPro`.
- **PC shortcuts.** In the DeckPad window: select a button → **Action → Tap** → **Keyboard shortcut on this PC**.
  It runs the button from any program, without the phone. You see a warning if the shortcut is already taken.
- **Install the app on the phone** with one click: DeckPad window → **Phones**.
- **Updates.** Only in builds with an update channel (section 8). They are signed, and checking is off until you switch it on in Settings.
- **Encrypted plugin passwords**, with your Windows account.
- **Phones may edit the deck** (Settings): switch it off and phones can only press buttons.
- Starting DeckPad again opens the window of the one that is running. `DeckPadPro.exe --quit` closes it.

What is protected and what isn't: [SECURITY.md](SECURITY.md).

---

## 1. PC setup (Windows 11)

### a. adb
**Android platform-tools** provide `adb`, which DeckPad needs for USB. Download "SDK Platform-Tools for Windows" from
https://developer.android.com/tools/releases/platform-tools and extract it to `C:\platform-tools`.
DeckPad finds it there automatically, even while it is running. It also checks your PATH and `%LOCALAPPDATA%\Android\Sdk\platform-tools`.
If you put it somewhere else, set it in the DeckPad window under Settings.

### b. Install
Run the `DeckPadPro-…-Setup.exe` from [Releases](../../releases). Windows SmartScreen warns about an unknown publisher, because the program has no paid signing certificate:
choose **More info → Run anyway**. Or extract the portable zip to a short path such as `C:\DeckPad` and start `DeckPadPro.exe`.

If you ran DeckPad from source before: quit it first. The installed app uses the same data, so your deck and paired phone stay.

### c. Or run from source
Needs Python 3.10 or newer (3.12 recommended) from https://www.python.org, with "Add python.exe to PATH" ticked.
```powershell
cd deckpad-pro\pc
python -m venv .venv
.\.venv\Scripts\Activate.ps1
pip install -r requirements.txt
python -m deckpad
```
- A tray icon (blue 2×2 grid) appears. On the first run the DeckPad window opens with a QR code for pairing.
- Data lives in `%APPDATA%\DeckPadPro\`: `config.json`, `devices.json`, `tls\`, `logs\deckpad.log`.
- To run without a console window, double-click `pc\deckpad_tray.pyw` (or use `pythonw deckpad_tray.pyw`).
- Tray → **Start with Windows** adds a per-user Run entry, so no admin rights are needed.

Useful flags: `--no-tray` (console mode), `--dry-run` (log actions instead of doing them),
`--pair` (open the pairing page), `--quit` (close the running DeckPad), `--port 8800`, `--data-dir <folder>`, `-v` (debug log).

## 2. Phone setup (Realme 6i, Android 11 / realme UI 2.0)

1. **Developer options.** Go to Settings → About phone → Version and tap **Build number** 7 times.
2. **USB debugging.** Go to Settings → Additional settings → Developer options and turn on **USB debugging**.
3. Plug the phone into the PC. When "Allow USB debugging?" appears, tick **Always allow from this computer** and tap **Allow**.
   On the PC, `adb devices` should list the phone as `device`, not `unauthorized`.
4. Set the USB mode to "File transfer" or "Charging only". Both work.

## 3. Install the Android app

**Quickest:** with the phone plugged in and USB debugging allowed, open the DeckPad window → **Phones** → **Install the app on the phone**.
Or by hand, with the APK from Releases:
```powershell
adb install -r DeckPadPro-1.0.0.apk
```
This is an optimized release build (1.9 MB) signed with a development key. Updating from an earlier version keeps your pairing.
If Android refuses the update because the signature differs (this happens if you mix APKs built on different PCs),
uninstall the old app first (`adb uninstall dev.deckpad.pro`) and pair again.

**Build it yourself with Android Studio:**
1. Install **Android Studio** (current stable): https://developer.android.com/studio
2. **File → Open** and choose the `deckpad-pro\android` folder. Let Gradle sync. The first sync downloads Gradle 8.10.2 and the libraries.
   If Studio offers to upgrade the Android Gradle Plugin, you can accept or skip; both work.
3. With the phone plugged in, pick it in the device dropdown and press **Run ▶**.

**Build from the command line** (needs JDK 17+ and the Android SDK; Android Studio's terminal has both):
```powershell
cd deckpad-pro\android
.\gradlew installDebug          # build and install on the plugged-in phone
.\gradlew testDebugUnitTest     # unit tests
```

## 4. Pair
1. Start the PC app. Tray → status should say **USB tunnel active (1 phone)**.
2. Open DeckPad Pro on the phone and tap **Scan QR code**. Scan the pairing page.
   No QR handy? Tap **Enter code manually**, keep `127.0.0.1` and `8765`, and type the 6-digit code from the page or the log.
   Then check that the fingerprint the phone shows matches the one on the PC page.
3. The deck appears. Status bar shows a green dot and **PC-NAME · USB**.

Code expired? Use Tray → **Pair a new phone…**.

## 5. Customize
The easiest way is the DeckPad window on the PC ("New in M5") or the editor on the phone ("New in M2"). You can also edit the file
by hand: DeckPad window → Settings → **Open config.json**. Save the file and the phone updates within about 1 second. All style fields are listed in
[docs/protocol.md](docs/protocol.md). Example tiles:

```jsonc
{ "id": "spotify", "row": 0, "col": 0, "label": "Spotify", "icon": "🎵", "bg": "#1DB954",
  "action": { "type": "launch", "path": "%APPDATA%\\Spotify\\Spotify.exe" } },
{ "id": "vol30", "row": 0, "col": 1, "label": "Vol 30%", "icon": "🔈", "bg": "#00695C",
  "action": { "type": "volume", "op": "set", "value": 30 } },
{ "id": "lock", "row": 0, "col": 2, "label": "Lock", "icon": "🔒", "bg": "#B71C1C",
  "action": { "type": "hotkey", "keys": ["win", "l"] } },
{ "id": "vscode", "row": 1, "col": 0, "colSpan": 2, "label": "Project", "icon": "💻", "bg": "#0D47A1",
  "action": { "type": "launch", "path": "code", "args": ["C:\\Projects\\deckpad"] } }
```

**Action types:**

| Type | Fields |
|---|---|
| `open_url` | `url`: `https://…`, `ms-settings:sound`, `spotify:`, `mailto:` |
| `open_path` | `path`: file or folder; `%VARS%` expanded |
| `launch` | `path` (exe, name on PATH, `.lnk`, App Paths name like `chrome`), `args` [list], `cwd` |
| `media` | `op`: `play_pause`, `next`, `prev`, `stop` |
| `volume` | `op`: `up` or `down` (+ `step`); `set` (+ `value` 0–100); `mute`, `unmute`, `toggle_mute`; `mic_mute`, `mic_unmute`, `mic_toggle_mute` |
| `hotkey` | `keys`: e.g. `["ctrl","shift","esc"]`. Key names include letters, digits, f1–f24, ctrl/shift/alt/win, arrows, home/end, pgup/pgdn, `media_*`, `volume_*` |
| `text` | `text` (up to 5000 characters), `enter`: true to press Enter afterwards |
| `multi` | `steps`: [actions] (max 50, nesting up to 4 deep), `stopOnError` (default true) |
| `delay` | `ms`: 0–10000 (inside a `multi`) |
| `toggle` | `sense`: `mute` / `mic_mute` (follows the real state), or `on` + `off`: the action a tap runs when off / when on |
| `window` | `op`: `focus`, `minimize`, `maximize`, `toggle_maximize`, `restore`, `close`; `app`: exe name (omit = window in front); `launch` (focus only): start this if not running |
| `script` | `shell`: `powershell` / `cmd` / `python` + `code`, **or** `path` to a .ps1/.bat/.cmd/.py; `cwd`; `wait` (default false) + `timeout` 1–120 s |
| `system` | `op`: `lock`, `display_off`, `sleep`, `hibernate`, `logoff`, `restart`, `shutdown`, `cancel_shutdown`; `delay` 0–600 s for restart/shutdown |
| `folder` / `back` / `profile` | Run on the phone: `page` (a folder page's id) / nothing / `profile` (a profile's id) |

Any tile can also have a `holdAction` (long press) and a `doubleAction` (double tap), and `"confirm": true` to ask before the tap action.
A toggle's "on" look: `onLabel`, `onIcon`, `onBg`. A page with `"folder": true` is a folder.
A profile's `"apps": ["obs64.exe"]` switches the deck to it automatically.

```jsonc
{ "id": "rec", "row": 0, "col": 0, "label": "Record", "icon": "⏺", "onLabel": "REC", "onBg": "#C62828",
  "action": { "type": "toggle",
              "on":  { "type": "hotkey", "keys": ["ctrl", "f9"] },
              "off": { "type": "hotkey", "keys": ["ctrl", "f10"] } } },
{ "id": "notes", "row": 0, "col": 1, "label": "Quick note", "icon": "🗒",
  "action": { "type": "multi", "steps": [
      { "type": "window", "op": "focus", "app": "notepad.exe", "launch": "notepad.exe" },
      { "type": "delay", "ms": 800 },
      { "type": "hotkey", "keys": ["ctrl", "end"] },
      { "type": "text", "text": "\n— note —\n" } ] } },
{ "id": "backup", "row": 0, "col": 2, "label": "Backup", "icon": "💾", "confirm": true,
  "action": { "type": "script", "shell": "powershell", "wait": true, "timeout": 60,
              "code": "robocopy $env:USERPROFILE\\Documents D:\\Backup /MIR /R:1 /W:1; if ($LASTEXITCODE -lt 8) { exit 0 }" } }
```

## 6. Testing

**Automated tests (PC):**
```powershell
cd deckpad-pro\pc
pip install -r requirements-dev.txt
python -m pytest -q
```
There are 118 tests (the PC window's layout logic is tested with Node.js; without Node that one test is skipped):
- **M1:** config validation and hand edits, pairing code rules, token hashing, action validation, TLS pinning (a wrong fingerprint is rejected), the full pair → hello → press → ack flow, config push, revoke, and reconnect with a cached config.
- **M2:** saving from the phone (including conflicts) and icon uploads.
- **M3:**
  - Reading LibreHardwareMonitor output (new and old formats, plus a real HTTP round trip).
  - Real psutil readings on your PC, and a broken source not stopping the others.
  - Widget validation.
  - Streaming only while subscribed, two phones at once, and cleanup on disconnect.
- **M4:**
  - Macros (order, delays, stop-on-error, nesting and size limits).
  - Real PowerShell, cmd and Python scripts (output, exit codes, timeouts).
  - Window/system/text validation.
  - Toggle state flipping, saving and broadcasting, and a sensed mute that changes outside the deck.
  - Double tap, automatic profile switching from the foreground app, and validation of the new config fields.
- **M5:**
  - Loading plugins (broken ones don't hurt the rest), settings, secrets and live values.
  - Web request, Home Assistant and OBS, against simulated servers.
  - The window's API: the access key, editing and conflicts, test button, pairing, settings, log and backup.
- **M6:**
  - Malformed requests, messages, config files and backups; too many unknown connections; the phone-editing switch.
  - Encrypted passwords, PC shortcuts (really registered with Windows), single instance.
  - Updates against a pretend GitHub: wrong signature, changed file, older version.

**Without a phone** (safe dry-run mode, which logs actions instead of doing them):
```powershell
python -m deckpad --no-tray --dry-run --no-browser --port 8799 --data-dir $env:TEMP\dp-test
# in a second terminal; the pairing code is printed in the first one:
python tools\sim_phone.py --port 8799 --data-dir $env:TEMP\dp-test pair --code 123456
python tools\sim_phone.py --port 8799 --data-dir $env:TEMP\dp-test list
python tools\sim_phone.py --port 8799 --data-dir $env:TEMP\dp-test bench vol_up -n 100
python tools\sim_phone.py --port 8799 --data-dir $env:TEMP\dp-test vitals --seconds 10
```
For real actions, drop `--dry-run`. Measured on the dev machine in dry-run: median round trip 1.3 ms, p95 1.8 ms over 100 presses.

**Android unit tests:** in Android Studio, right-click `app/src/test` → Run tests (or `.\gradlew test`). There are 29: layout operations, models, plugin actions, vitals formatting, and deck navigation (folders, profiles, toggles, gestures).

**On-device checklist:**
1. Tap Play/Pause while music plays: it pauses. Long-press it: playback stops.
2. Vol + / Vol −: the Windows volume changes by 5%. Long-press Vol +: volume goes to 100%.
3. Mute and Mic: Windows speaker and microphone mute toggle.
4. Google, Notepad, Calculator, Downloads, Task Mgr, Desktop and Snip: each one opens or happens.
5. Swipe left: the "Web" page appears, with a 2-wide GitHub tile.
6. Edit a label in config.json and save: the phone updates within about 1 s.
7. Unplug the USB cable: the status dot turns amber. Re-plug: it is green again within a few seconds, with no re-pairing.
8. Tray → Paired phones → Unpair: the phone shows "Pair again".

**M4 checklist** (fresh default deck):
1. Tap **Sound**: Windows mutes and the tile turns red ("Muted"). Press the keyboard's mute key: the tile follows within about 2 s.
2. Second page → **Power**: the folder opens, and it is not reachable by swiping. **Back** or the ← arrow closes it.
3. **Lock** locks the PC. **Restart** first asks "Are you sure?". Tap Run, then long-press **Shut down** (cancel shutdown) within 10 s to abort the restart.
4. **Spotify** brings Spotify to the front, or starts it. Long press minimizes it.
5. Editor → profile name → **+ New profile** "Notes", add `notepad.exe` under apps, add a tile, and save. Focus Notepad on the PC: the deck switches to "Notes". Click another app: it goes back.
6. Give a tile a **Double tap** action: one tap runs the tap action and a quick double tap runs the other.

**M5 checklist:**
1. Click the tray icon: the window opens and shows your own deck. Rename a button and press Ctrl+S: the phone changes at once.
2. Edit the deck on the phone and save: the window follows within about 2 s.
3. Plugins → switch on **Web request**. Make a button with it (address `http://127.0.0.1:8765`, for example) and press it on the phone.
4. If you use OBS: switch the plugin on, enter the password, and make a "switch scene" button.
5. Settings → **Save a backup**, then **Restore or import…** → **Add its profiles**: a second copy of your profile appears.

**M6 checklist:**
1. Install with the setup program, then start DeckPad from the Start menu. Your deck is there. Start it again: the window opens, with no second tray icon.
2. Phones → **Install the app on the phone**: the phone app updates and stays paired.
3. Give Play/Pause the shortcut Ctrl+Alt+F1 and save. Press it in any program: the music pauses.
4. Settings → switch off **Phones may edit the deck**: saving on the phone is refused, and buttons still work.

## 7. Using Wi-Fi as well (optional)
Turn on **Allow Wi-Fi** in the DeckPad window under Settings.
- Allow DeckPad (or Python, when running from source) on **Private** networks when the Windows Firewall asks.
- Pair again so the QR code includes the PC's LAN address. The phone tries USB first, then Wi-Fi.

## 8. Building and publishing
```powershell
cd deckpad-pro\pc
pip install -r requirements-build.txt
python packaging\build.py
```
This makes the portable zip, and the setup program if [Inno Setup 6](https://jrsoftware.org/isdl.php) is installed. The newest APK in `dist` is packed in.

**Updates** need a public GitHub repository and a signing key. Once, before the first public build:
```powershell
python tools\release.py init --repo owner/name --key C:\safe\place\deckpad-update.key
```
For each release: raise the version in `pc\deckpad\__init__.py`, build, then sign. Attach the setup program, `update.json` and `update.json.sig` to a GitHub release.
```powershell
python tools\release.py sign --key C:\safe\place\deckpad-update.key --setup ..\dist\DeckPadPro-1.0.1-Setup.exe --notes "What changed"
```
Keep the key private and backed up. Without it, installed copies can't be updated any more.

**Your own Android signing key:** copy `android\keystore.properties.example` to `keystore.properties` and fill it in. Do this before you share the APK:
without it, releases are signed with this PC's development key. Changing the key later means uninstalling the app and pairing again.

## Troubleshooting
| Symptom | Fix |
|---|---|
| Tray says "adb not found" | Install platform-tools (section 1a) or set the path in the DeckPad window under Settings. |
| "USB debugging not allowed yet" | Unlock the phone and accept the RSA prompt. If it never appears, revoke USB debugging authorizations in Developer options and re-plug. |
| Phone stuck on "Reconnecting… (Failed to connect to /127.0.0.1:8765)" | Check the tunnel: `adb reverse --list` should show `tcp:8765`. Run `tools\usb-connect.ps1`. |
| Hotkeys do nothing in some apps | Windows blocks input into apps running as administrator (Task Manager, some games) unless DeckPad also runs as administrator. |
| Realme kills the app in the background | That only matters when the app is not on screen. The deck stays connected while visible. Optionally go to Settings → Battery → DeckPad Pro and allow background activity. |
