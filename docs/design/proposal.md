# DeckPad Pro redesign: proposal

Status: waiting for approval. No interface code has been written. The only app change so far is landscape-only, in `AndroidManifest.xml`.
Open `preview.html` next to this file to see the colours and main screens.

## 1. Rationale

- **The tiles are the product.** On the deck, everything except tiles is kept quiet: one thin status row, page dots, no permanent menu.
- **Landscape only.** The phone app opens in landscape and stays there, either way up. Every phone screen puts controls on the left and content on the right, because height is scarce.
- **One accent at a time.** The accent marks what is on, selected or the main button. Amber and red are kept for warnings, always with an icon or text as well.
- **Depth from tone, not effects.** Surfaces get lighter as they come forward. Android 11 has no live blur, and large shadows are slow on old phones, so "glass" is a translucent fill with a light edge.
- **Pick, don't type.** Apps, files, sites, keys, devices and windows all use the same picker. Typing remains as a fallback.
- **The PC and the phone share tokens.** Names and values below are the same in Kotlin and CSS.
- **System fonts.** Roboto on the phone and Segoe UI Variable on the PC: nothing to download, and text follows the phone's size setting.

## 2. Tokens

### Colour

| Token | Dark (default) | AMOLED | Light | Use |
|---|---|---|---|---|
| bg | `#0E1116` | `#000000` | `#F3F5F8` | screen |
| surface1 | `#161B22` | `#0C0E12` | `#FFFFFF` | cards, bars, sheets |
| surface2 | `#1F2630` | `#15191F` | `#E9EDF2` | tiles, fields |
| surface3 | `#2A323E` | `#20262F` | `#DCE2EA` | pressed, selected |
| line | `#677487` | `#5C6878` | `#76828F` | control outlines |
| text | `#F2F5F9` | `#F2F5F9` | `#12161C` | main text |
| textMuted | `#A3AEBD` | `#A3AEBD` | `#4B5666` | secondary text |
| ok | `#4ADE80` | `#4ADE80` | `#116B33` | connected |
| warn | `#FBBF24` | `#FBBF24` | `#8A4B00` | warning threshold |
| error | `#FF7B72` | `#FF7B72` | `#B3261E` | errors, critical |

| Accent | Dark and AMOLED | Light |
|---|---|---|
| Signal blue (default) | `#6CB6FF` | `#0B5CAD` |
| Mint | `#4FD8B4` | `#00695A` |
| Violet | `#B79CFF` | `#6240C4` |
| Coral | `#FF9478` | `#AD3517` |
| Amber | `#F5C04E` | `#7A5000` |

Text on an accent is `#0B0F14` (dark themes) or `#FFFFFF` (light).
Calculated contrast: every text, status and accent colour is at least 4.9:1 on bg and all three surfaces.
`line` is at least 3:1 on bg, surface1 and surface2 only; on surface3, controls use `textMuted` for their outline.

Material You takes its colours from the wallpaper and needs Android 12. The existing "custom" theme stays.
Your own tile colours can't be guaranteed readable, so the editor warns when the label is hard to read.

### Type

| Role | Size / line | Weight | Use |
|---|---|---|---|
| display | 32 / 40 | 600 | large vitals |
| title | 22 / 28 | 600 | screen titles |
| heading | 18 / 24 | 600 | sheets, cards |
| body | 16 / 24 | 400 | text, list rows (14 / 20 on the PC) |
| label | 14 / 20 | 500 | buttons, chips |
| caption | 12 / 16 | 500 | publisher, status |

Numbers that change use equal-width digits. Tile labels scale with the tile, as they do now.

### Space, shape, motion

- Space: 4, 8, 12, 16, 24, 32, 48
- Radius: small 8, medium 12, tile 16 (adjustable 0-64), card 20, sheet 28, pill
- Icons: 18, 24, 32. Touch targets: at least 48 dp
- Elevation: level 0 bg, 1 surface1, 2 surface2, 3 surface3. Only a dragged tile has a shadow
- Glow (optional): accent at 35%, 12 dp, only on tiles that are on
- Motion: press 90 ms, small change 150 ms, sheet 260 ms in / 180 ms out, page follows the finger
- Sheets slide in from the right edge
- Easing: arrive `0.05, 0.7, 0.1, 1`; leave `0.3, 0, 0.8, 0.15`; a dropped tile settles with a spring
- With "Remove animations" on in Android, movement becomes a short fade

## 3. Wireframes: phone

### Deck
```
+--------------------------------------------------------------+
| * USB                                   Streaming v     [=]  |
| +--------+ +--------+ +-------------------+ +--------+       |
| |  Live  | |  Mic   | |    Now playing    | | Volume |       |
| +--------+ +--------+ +-------------------+ +--------+       |
| +--------+ +--------+ +--------+ +--------+ +--------+       |
| | Browser| | Editor | |Projects| |Terminal| |CPU 42% |       |
| +--------+ +--------+ +--------+ +--------+ +--------+       |
|                          (=) o o                             |
+--------------------------------------------------------------+
```
- `[=]` opens the menu: Deck, Dashboard, Profiles, Settings. It is a rail on the left edge, always shown on the other screens and hidden on the deck.
- Connection: green dot "USB" or "Wi-Fi"; amber "Reconnecting..."; grey "PC offline" with tiles dimmed. Each state has words, not only colour.
- Nothing received yet: outlines of tiles. Empty page: a drawing and "Add your first tile".

### Quick actions (long press)
```
+------------------+
| Browser          |
|  Edit            |
|  Duplicate       |
|  Move            |
|  Delete          |   -> "Deleted. UNDO"
+------------------+
```

### Edit mode
```
+--------------------------------------------------------------+
| X   Streaming v         undo  redo   [Style]  [Page]  [Save] |
|  +--------+ +========+ +- - - - + +- - - - +                 |
|  | Browser| ‖ Mic   o‖ |   +    | |   +    |   o = resize    |
|  +--------+ +=======o+ +- - - - + +- - - - +                 |
|  Main | Audio | + Page                              ( + )    |
+--------------------------------------------------------------+
```
Dragging shows where the tile will land. Move and resize also exist as buttons in the tile sheet.

### Tile sheet
```
+----------------------+---------------------------------------+
|                      |  Action | Look | More                 |
|   [ live preview ]   |  When tapped                          |
|                      |  [icon] Launch app: Code editor     > |
|                      |  Name  [ Editor                    ]  |
|  [ Test ]  [ Done ]  |  Icon  [ App icon v ]                 |
+----------------------+---------------------------------------+
```
"More" holds the hold and double-tap actions, "ask before running", move and size.

### App picker
```
+--------------------+---------------------------------------+-+
| <- Choose an app   | C                                     |A|
| ( search         ) | [C] Calculator     [C] Code editor  * |B|
| [All]  [Recent]    |     Microsoft          Example        |C|
| [Favorites][Store] | M                                     |D|
| [Desktop] [Games]  | [M] Music player   [M] Mail           |.|
| [ Browse for .exe ]|     Example            Example        |.|
| [ Enter path ]     | 3 selected            [ Add 3 tiles ] |Z|
+--------------------+---------------------------------------+-+
```
- Fuzzy search: "vsc" finds "Visual Studio Code". Runs on the phone, so it works offline.
- PC offline: "Showing the list from 10:42. Connect to refresh."
- No icon: coloured letter. Not enough free cells: offers to add a page.

### Files
```
+--------------------+-----------------------------------------+
| <- Choose a file   | This PC > D: > Projects                 |
| Desktop            | [folder] Website                      > |
| Documents          | [folder] Pictures                     > |
| Downloads          | [file]   notes.txt                      |
| Recent             |                                         |
| Pinned             |                    [ Use this folder ]  |
+--------------------+-----------------------------------------+
```

### Browse for .exe (from the app picker)
```
+--------------------+-----------------------------------------+
| <- Choose a program| Program Files > Example Studio > Recorder
| [Program Files]    | [folder] data                         > |
| Desktop            | [folder] plugins                      > |
| Downloads          | [R] recorder.exe                 148 MB |
| Documents          | [H] helper.exe                     2 MB |
| Recent             |                                         |
| Pinned             |                    [ Use recorder.exe ] |
+--------------------+-----------------------------------------+
```
Shows folders and programs (.exe, .lnk, .bat, .cmd) only. Using one fills in the tile's name and icon.

### Website, keys, devices, windows
```
Website:   [ https://example.com    ]  icon found   |  Bookmarks: search + list
Keys:      [Ctrl][Shift][Alt][Win]  + key grid      |  Record on PC: "Press the keys now"  -> Ctrl + Shift + M
Audio:     ( ) Speakers   (o) Headset               |  Windows: icon + app + window title
```

### Dashboard
```
+------+-------------------------------------------------------+
| Deck | Dashboard                                       edit  |
|[Dash]| +----------+ +----------+ +-------------------------+ |
| Prof | | ( 42% )  | | ( 81 C )!| | GPU load            63% | |
| Set  | |   CPU    | | GPU hot  | |  /\_/\__/\              | |
|      | +----------+ +----------+ +-------------------------+ |
|      | | RAM 11.2 GB          | | Network down    24 Mbps  | |
+------+-------------------------------------------------------+
```
Edit: drag or use up/down to reorder, switch cards on or off, set warning levels. A card with no sensor says why.

### Profiles
```
+------+-------------------------------------------------------+
| Deck | Profiles                                      + New   |
| Dash | [mini deck]        [mini deck]        [mini deck]     |
|[Prof]| Streaming  :       Work  :            Gaming  :       |
| Set  | active             opens with Code                    |
+------+-------------------------------------------------------+
```

### Settings and style
```
+------+---------------------+---------------------------------+
| Deck |                     | Theme  (Dark)(AMOLED)(Light)... |
| Dash |  [ live preview     | Accent o o o o o                |
| Prof |    stays here ]     | Rows - 3 +     Columns - 5 +    |
|[Set] |                     | Icon size, label size, spacing, |
|      | Theme | Deck |      | corners: sliders                |
|      | Phone | PC          | Tiles (Flat)(Glass)(Neu)(Outl.) |
|      |                     | Background, Glow                |
+------+---------------------+---------------------------------+
```

### First run
```
+---------------------------+----------------------------------+
| 1 of 3  Connect           |  [ Scan QR code ]                |
| (drawing)                 |  Enter code instead              |
+---------------------------+----------------------------------+
| 2 of 3  Look              |  theme, accent                   |
| [ live preview ]          |                         [ Next ] |
+---------------------------+----------------------------------+
| 3 of 3  Starter deck      |  Gaming  Streaming  Productivity |
| [ preview of the choice ] |  Developer  Minimal   Keep mine  |
+---------------------------+----------------------------------+
```
If the PC already has a deck you changed, "Keep mine" is selected and nothing is overwritten.

## 4. Wireframes: PC

```
+-----------------+--------------------------------------+-----------------+
| DeckPad Pro     | Main | Audio | + Page    undo redo   | Mic off         |
|  Devices        | +----------------------------------+ | When tapped  >  |
| [Layout editor] | |  mirrored phone deck             | | Name            |
|  Actions library| |  drag, resize, arrow keys        | | Icon            |
|  Profiles       | +----------------------------------+ | Size, colours   |
|  Plugins        |  Phone: Realme 6i v                  |                 |
|  Logs           |                            [ Save ]  | [Test on this PC]
|  Settings       |                                      |                 |
| * 1 phone       |                                      |                 |
+-----------------+--------------------------------------+-----------------+
```
- **Devices**: each phone with USB/Wi-Fi state, last seen, unpair; a pair card with the QR code; install the phone app.
- **Actions library**: searchable list of actions and plugin actions; drag one onto the deck, or press Enter to place it.
- **Profiles**: cards, apps that switch to each one, duplicate, starter templates.
- **Plugins / Logs / Settings**: what exists today in the new style. Logs gain search and a level filter. Settings gain app folders and browsable folders.
- **Tray**: status line, Switch profile, Open editor, Pair a phone, Start with Windows, Quit.

Saving sends the layout to the phone at once, as today. "Live" goes further: a changed layout is sent shortly after each edit, with undo.

## 5. Files

### PC, new (in `pc/deckpad/`)
| File | Purpose |
|---|---|
| `discovery/__init__.py`, `discovery/apps.py` | merge, deduplicate, filter, cache, background refresh |
| `discovery/files.py` | folder browsing inside the allowed folders |
| `discovery/web.py` | site icons, browser bookmarks |
| `platform/windows/appscan.py` | Start menu, registry, Store, Program Files, portable folders |
| `platform/windows/shellicons.py` | icons to PNG |
| `server/library.py` | phone messages and `GET /apps`, `GET /apps/{id}/icon` |
| `core/templates.py` | the five starter decks |
| `companion/web/tokens.css`, `picker.js`, `library.js`, `profiles.js` | shared look, picker, two new pages |
| `tests/test_discovery.py`, `test_files.py`, `test_library.py` | tests |

### PC, changed
`app.py`, `server/app_server.py`, `companion/server.py`, `companion/web/{index.html,main,deck,actions,face,model,pages,ui}.js`, `style.css`, `core/{config_store,defaults,paths}.py`, `actions/{builtin,advanced}.py`, `platform/{base,dryrun}.py`, `platform/windows/{__init__,audio,winops,keys}.py`, `tray/tray.py`, `packaging/deckpad.spec`

### Phone, new (in `android/app/src/main/java/dev/deckpad/`)
| File | Purpose |
|---|---|
| `ui/theme/Tokens.kt`, `Motion.kt` | tokens |
| `ui/components/*.kt` | Slider, Toggle, ColorPicker, BottomSheet, Chip, SearchBar, EmptyState, Toast, Skeleton, LetterIcon |
| `ui/shell/AppShell.kt` | menu rail |
| `ui/dashboard/{DashboardScreen,VitalCards}.kt` | dashboard |
| `ui/profiles/ProfilesScreen.kt`, `ui/settings/SettingsScreen.kt`, `ui/settings/StylePanel.kt` | screens |
| `ui/onboarding/OnboardingScreen.kt` | first run |
| `ui/picker/{AppPicker,FilePicker,WebsitePicker,KeyPicker,DevicePicker,WindowPicker}.kt`, `PickerViewModel.kt` | pickers |
| `ui/deck/{QuickActions,DeckBackground}.kt` | long-press menu, backgrounds |
| `data/model/Library.kt`, `data/store/LibraryCache.kt`, `domain/Fuzzy.kt` | app list, offline copy, search |
| Tests: `FuzzyTest.kt`, `LibraryTest.kt`, `TokensContrastTest.kt` | tests |

### Phone, changed or replaced
Changed: `MainActivity.kt`, `DeckPadApp.kt`, `Models.kt`, `DeckConnection.kt`, `SettingsStore.kt`, `LayoutOps.kt`, `DeckViewModel.kt`, `EditorViewModel.kt`, `Theme.kt`, `DeckScreen.kt`, `TileView.kt`, `TileGrid.kt`, `VitalWidget.kt`, `EditorScreen.kt`, `ActionEditor.kt`, `TileInspector.kt`, `EditorWidgets.kt`, `IconPicker.kt`, `PageDialog.kt`, `PairingScreen.kt`.
Replaced: `SettingsDialog.kt`, `ProfileDialog.kt`, `StyleSheet.kt`.

`docs/protocol.md`, `docs/configuration.md`, `README.md` and `CHANGELOG.md` are updated with each stage.

## 6. How existing features stay safe

- New settings are optional and their defaults look like today's deck. Existing actions, tiles and pairing are unchanged.
- A picked app is saved as the same `launch` action used now. Store apps use `shell:AppsFolder\<id>`.
- An older phone app would drop the new style fields when it saves. The PC will put them back, so mixing versions loses nothing.
- All current tests must pass after every stage.

## 7. Security, permissions and setup

- `GET /apps` needs a paired phone's token, like everything else.
- Browsing lists names only; it never sends file contents. Default folders: Desktop, Documents, Downloads, Program Files. Other drives are added in the PC settings. Links that lead outside an allowed folder are refused.
- Site icons are fetched by the PC from the site itself, not through an icon service. Bookmarks are read only when you open that list.
- Recording keys runs only after you press Record, stops by itself, and is never logged.
- Android: no new permissions. The photo picker supplies background images.
- Python: icons and app scanning are planned with the packages already used (comtypes, Pillow). Choosing one media app needs no new package either.
- Windows has no official way to switch the audio output. The usual method is unofficial and could stop working after a Windows update.
- Windows doesn't give a category for most apps. "Games" will come from Steam, Epic, Xbox and Windows' own game list, so it may miss some.

## 8. Stages

1. App discovery on the PC
2. Pickers on the phone
3. Phone redesign
4. PC window redesign
5. Polish, speed check on the Realme 6i
