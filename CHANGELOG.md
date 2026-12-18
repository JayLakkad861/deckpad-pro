# Changelog

## 1.0.4
- The update check works on PCs where it failed with "can't reach GitHub: certificate verify failed". If you have 1.0.3, download this version yourself.
- The same certificate problem is fixed for plugins that open web addresses.

## 1.0.3
First public release.
- The Android app is signed with the project's own key. If you have an older test build on your phone, uninstall it once and pair again.
- Updates can be checked and installed from Settings. The automatic check is off until you switch it on.

## 1.0.2
- USB comes back by itself when adb's background service has to start again. DeckPad gave it too little time, so it never finished
  and the window showed "adb error: Command [...]".

## 1.0.1
- DeckPad finds adb when you add it while DeckPad is running. No restart needed.
- adb is also found in `C:\platform-tools\platform-tools`, and the path in Settings can be a folder.

## 1.0.0
- Windows setup program and portable zip. No Python needed.
- Keyboard shortcuts on the PC for any button.
- Install the Android app from the DeckPad window.
- Signed updates from GitHub releases, for builds that have an update channel. Checking is off until you switch it on.
- Plugin passwords are encrypted with your Windows account. Existing ones are converted at the next start.
- "Phones may edit the deck" can be switched off.
- Starting DeckPad twice opens the window of the one that is running.
- Hardening: malformed messages, backups and config files, and too many unknown connections. See SECURITY.md.

## 0.5.0
The PC window, plugins (OBS Studio, Home Assistant, web requests, your own), backup and restore.

## 0.4.0
Macros, scripts, toggles, window control, power actions, folders, profiles, double tap.

## 0.3.0
Live PC vitals: gauges, bars, graphs and numbers.

## 0.2.0
Layout editor on the phone, themes, own icons, editing PIN.

## 0.1.0
Pairing, encrypted connection over USB and Wi-Fi, basic actions.
