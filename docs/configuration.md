# Editing config.json

You can set up everything in the DeckPad window or on the phone. This page is for people who prefer a text editor.

Open the file from the DeckPad window: **Settings → Open config.json**. Save it and the phone updates within about a second. If the file has a mistake,
DeckPad ignores the change and keeps the last good version. Style fields and live-data tiles are listed in [protocol.md](protocol.md).

## What phones can look through

While you make a button, a phone can list the PC's apps and look through a few folders. It sees names, sizes and dates, never
what is in a file. These are in the `server` section:

| Setting | Meaning |
|---|---|
| `browse_folders` | Folders phones may look through, with everything in them. `desktop`, `documents`, `downloads` and `program_files` stand for the Windows folders; any other folder is a full path, e.g. `"D:\\Games"`. `[]` switches browsing off. Also in the window: **Settings → Folders**. |
| `app_folders` | Extra folders to search for portable programs, e.g. `["D:\\Tools"]` |

With `"phone_edit": false` phones can't see any of this.

## Example buttons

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
| `media` | `op`: `play_pause`, `next`, `prev`, `stop`; `app`: only this media app (omit = any) |
| `volume` | `op`: `up` or `down` (+ `step`); `set` (+ `value` 0–100); `mute`, `unmute`, `toggle_mute`; `mic_mute`, `mic_unmute`, `mic_toggle_mute` |
| `audio_output` | `device`: id of the speakers or headphones that get the PC's sound (the phone's picker fills it in) |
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
