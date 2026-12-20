# Changelog

## 1.2.0
- **Clean look:** one click in the PC window (Layout editor, Style) gives the whole deck dark buttons, white icons and a blue accent.
  Names, actions, places and app icons stay, and Undo brings the old look back.
- New decks and the starter decks have this look from the start. Decks you already have don't change by themselves.
- A button that is switched on and has no colour of its own lights up in the accent colour.
- The dark theme uses the same dark blue-grey as the rest of the app. New calculator icon.
- PC window: rounder page tabs, "Page" to add one, and a short help text below the phone.

## 1.1.0
- **New look for the phone app**, with a menu for Deck, Dashboard, Profiles and Settings. Dark, AMOLED black, light and Material You
  themes, five accent colours, four button styles and five kinds of background. Changes show at once.
- **Dashboard** with rings, gauges and graphs for the PC. Choose the cards, their order and when they warn.
- Hold a button to edit, duplicate, move or delete it. Deleting can be undone.
- New editor on the phone: drag buttons to move them, drag the corner to resize, and test an action before you save it.
- Starter decks for gaming, streaming, productivity and development, and a short setup the first time.
- The PC finds your installed apps with their icons: Start menu, Windows' list of programs, Microsoft Store apps, Epic games and
  folders with portable programs that you choose.
- **Pick instead of type.** On the phone you choose apps from a searchable list, files and folders by browsing the PC, and websites
  from your bookmarks. The button gets the name and icon by itself. You can add several apps at once, also while the PC is off.
- Shortcuts can be tapped together or recorded from the PC's keyboard.
- New action "Sound output" switches between speakers and headphones. Media buttons can control one chosen app.
- Windows and profile apps can be chosen from the apps that are open on the PC.
- Phones can look through Desktop, Documents, Downloads and Program Files to pick a file. You choose the folders in Settings.
- Website buttons can get the site's name and icon, and your browser bookmarks can be listed.
- The Android app always runs in landscape.
- **New window on the PC** with a sidebar: Devices, Layout editor, Actions library, Profiles, Plugins, Logs and Settings. It takes the
  theme and accent of your deck, or the colours you choose.
- **Live sync:** what you change in the window is on the phone a moment later. Switch it off to save by hand.
- Actions library: search for an action, then click it or drag it onto the deck.
- The window has the same pickers as the phone for apps, files, websites, sound outputs, media apps and open windows.
- Profiles are shown as small pictures of the deck. New ones can start from a starter deck.
- Buttons glide to their new place when you move them, on the phone and in the window. Gauges move smoothly between values, and a
  button shakes when its action fails. Nothing moves when animations are switched off in Android or Windows.
- The moving background needs far less work from the phone.
- Tray menu: see which phone is connected, switch its profile, open the editor. Unpairing is now under Devices.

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
