# Developing DeckPad Pro

| Folder | What is in it |
|---|---|
| `pc/deckpad/` | The PC app (Python): server, actions, plugins, window, tray |
| `pc/tests/` | Automated tests |
| `pc/tools/` | `sim_phone.py`, a pretend phone, and `release.py`, which signs updates |
| `pc/packaging/` | Builds the Windows setup program |
| `android/` | The phone app (Kotlin, Jetpack Compose) |
| `tools/` | Scripts for signing keys, releases and a manual USB connection |

See also: [protocol.md](protocol.md) (how phone and PC talk), [plugins.md](plugins.md) and [configuration.md](configuration.md).

## Run the PC app from source
Needs Python 3.10 or newer (3.12 recommended) from https://www.python.org, with "Add python.exe to PATH" ticked.
```powershell
cd pc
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

## Run the tests
```powershell
cd pc
pip install -r requirements-dev.txt
python -m pytest -q
```
The layout logic of the PC window is tested with Node.js. Without Node, that one test is skipped.

```powershell
cd android
.\gradlew testDebugUnitTest
```

## Try it without a phone
**Dry run** logs actions instead of doing them:
```powershell
python -m deckpad --no-tray --dry-run --no-browser --port 8799 --data-dir $env:TEMP\dp-test
# in a second terminal; the pairing code is printed in the first one:
python tools\sim_phone.py --port 8799 --data-dir $env:TEMP\dp-test pair --code 123456
python tools\sim_phone.py --port 8799 --data-dir $env:TEMP\dp-test list
python tools\sim_phone.py --port 8799 --data-dir $env:TEMP\dp-test bench vol_up -n 100
python tools\sim_phone.py --port 8799 --data-dir $env:TEMP\dp-test vitals --seconds 10
```
For real actions, drop `--dry-run`. Measured on the dev machine in dry-run: median round trip 1.3 ms, p95 1.8 ms over 100 presses.

## Build the Android app
With Android Studio:
1. Install **Android Studio** (current stable): https://developer.android.com/studio
2. **File → Open** and choose the `android` folder. Let Gradle sync. The first sync downloads Gradle 8.10.2 and the libraries.
   If Studio offers to upgrade the Android Gradle Plugin, you can accept or skip; both work.
3. With the phone plugged in, pick it in the device dropdown and press **Run ▶**.

**Build from the command line** (needs JDK 17+ and the Android SDK; Android Studio's terminal has both):
```powershell
cd android
.\gradlew installDebug          # build and install on the plugged-in phone
.\gradlew testDebugUnitTest     # unit tests
```

## Build the Windows app
```powershell
cd pc
pip install -r requirements-build.txt
python packaging\build.py
```
This makes the portable zip, and the setup program if [Inno Setup 6](https://jrsoftware.org/isdl.php) is installed. The newest APK in `dist` is packed in.

## Publish a release
Publishing needs two keys: one for the Android app and one for updates of the PC app. Make them once, before the first public build, in the main folder:
```powershell
powershell -ExecutionPolicy Bypass -File tools\make-keys.ps1 -Repo owner/name
```
For each release, raise the version in `pc\deckpad\__init__.py` and `android\app\build.gradle.kts` (also `versionCode`), build the Android app, then:
```powershell
powershell -ExecutionPolicy Bypass -File tools\release.ps1 -Notes "What changed"
```
It signs the Android app, builds the Windows app with it inside, and signs the update. Attach all five files from `dist` to a GitHub release
tagged with the version, such as `v1.1.0`.

Keep the keys private and backed up. Without them, installed copies can't be updated any more. If you publish your own version,
make your own keys, and change `applicationId` so that both apps can be installed.
