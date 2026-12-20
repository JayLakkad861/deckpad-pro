# DeckPad Pro

**Turn an old Android phone into a control deck for your Windows PC.** Tap a button on the phone to open an app, mute your microphone, type a text,
switch an OBS scene or run a whole list of actions. It is a free, open-source alternative to a Stream Deck.

![A deck with buttons for media, volume, websites and apps](docs/images/deck.png)

**[Download the latest version](https://github.com/JayLakkad861/deckpad-pro/releases/latest)** · Windows 10 or 11 (64-bit) · Android 7.0 or newer

## What you can do with it

- **Control your PC.** Open apps, websites, files and folders. Control music, volume and the microphone. Press keyboard shortcuts, type text, manage
  windows, lock or shut down.
- **Run several actions with one tap**, with pauses in between, or run your own PowerShell, batch or Python scripts.
- **See your PC live.** CPU, graphics card, memory, disks, network and battery, as gauges, bars, graphs or numbers with warning colours.
- **Make it yours.** Any grid size, buttons of any size, colours, emoji, built-in icons or your own pictures, and themes. Use as many pages as you like.
- **One deck per app.** Make profiles that switch by themselves when you open a certain program on the PC.
- **More on one button.** Tap, long press and double tap can each do something different. On/off buttons show their current state.
- **Use plugins** for OBS Studio, Home Assistant and web requests, or [write your own](docs/plugins.md) in Python.
- **Use it from the keyboard too.** Any PC action can have a shortcut that works in every program.

It works over a USB cable or Wi-Fi, without an account and without the cloud. Your deck stays on your PC.

## Set it up

You need about 10 minutes, once.

**1. Install DeckPad on the PC.** Download `DeckPadPro-…-Setup.exe` from [Releases](https://github.com/JayLakkad861/deckpad-pro/releases/latest) and run it.
Windows warns about an unknown publisher, because the program has no paid signing certificate: choose **More info → Run anyway**.

**2. Add Google's phone tools.** Download [SDK Platform-Tools for Windows](https://developer.android.com/tools/releases/platform-tools) and extract the zip to
`C:\platform-tools`. DeckPad uses them to talk to the phone over USB, and finds them there by itself.

**3. Prepare the phone.**
- Open **Settings → About phone** and tap **Build number** 7 times. On some phones it is under **Version** or **Software information**.
- Open **Developer options** and switch on **USB debugging**.
- Plug the phone into the PC. When it asks, tick **Always allow from this computer** and tap **Allow**.

**4. Install the phone app.** In the DeckPad window, choose **Devices → Install the app on the phone**.

**5. Pair.** Click **Pair a phone**, open DeckPad Pro on the phone, tap **Scan QR code** and scan the code. Your deck appears.

## Make your own buttons

![The layout editor on the PC: the sidebar on the left, the deck in the middle, the settings of the page on the right](docs/images/editor.png)

1. Click the DeckPad icon next to the clock.
2. Click an empty cell to add a button. Drag a button to move it, or drag its corner to resize it.
3. Choose its look under **Look** and what it does under **Action**. **Test on this PC** tries it out.
4. The phone shows every change a moment later. Switch **Live sync** off to save yourself with **Ctrl+S**.

You can also edit on the phone: hold a button for **Edit**, **Duplicate**, **Move** and **Delete**, or open the menu in the top right corner
and choose **Edit deck**. A PIN can lock editing there. The same menu has:

- **Dashboard:** how hard the PC is working. **Edit** changes the order of the cards and the warning levels.
- **Profiles:** different decks for different programs, also ready-made ones for gaming, streaming, productivity or development.
- **Settings:** theme, accent colour, button style and background. **Clean look** (PC window, **Layout editor → Style**) gives a colourful deck plain dark buttons with white icons in one click.

**Good to know**
- **Wi-Fi:** switch on **Settings → Allow Wi-Fi**, then pair the phone again.
- **Backup:** **Settings → Save a backup** puts your profiles, style and pictures in one file.
- **CPU temperature:** Windows doesn't offer it to apps. Run [LibreHardwareMonitor](https://github.com/LibreHardwareMonitor/LibreHardwareMonitor) as
  administrator and switch on **Options → Remote Web Server → Run**. DeckPad then shows it by itself.
- **Graphics card values** need an NVIDIA card.
- **Updates:** switch on **Settings → Look for updates once a day**, or click **Check now**. It is off at first.

## Is it safe?

The connection is encrypted, and only phones you have paired can use it. Over USB, nothing is open to your network. DeckPad collects no data about you.

A paired phone can do whatever its buttons do, and can also change the buttons. Unpair a phone you have lost, and switch off **Settings → Phones may edit the deck**
if other people use it. Details: [SECURITY.md](SECURITY.md).

## If something doesn't work

| Problem | What to do |
|---|---|
| "adb not found" | Extract Platform-Tools to `C:\platform-tools`, or enter the folder under **Settings → Path to adb**. |
| "USB debugging not allowed yet" | Unlock the phone and accept the message. If it never appears, choose **Revoke USB debugging authorizations** in Developer options and plug the phone in again. |
| The phone refuses the installation | Switch on **Install via USB** in Developer options, if your phone has it. |
| The phone app can't be updated | If it came from somewhere else, uninstall it once, install it again and pair. Your deck is stored on the PC. |
| The phone stays on "Reconnecting…" | Plug the cable in again, and check that DeckPad is running on the PC. |
| Shortcuts do nothing in some programs | Windows blocks them in programs that run as administrator, unless DeckPad does too. |
| A button does nothing | Open **Logs** in the DeckPad window. It shows the reason. |

Still stuck? [Open an issue](https://github.com/JayLakkad861/deckpad-pro/issues).

## For developers

- [Build it yourself, run the tests, publish](docs/development.md)
- [Write a plugin](docs/plugins.md)
- [Edit config.json by hand](docs/configuration.md)
- [How the phone and the PC talk](docs/protocol.md)
- [What changed in each version](CHANGELOG.md)

## Licence

[MIT](LICENSE). Use it, change it and share it freely.
