# Security

DeckPad runs programs on your PC when a paired phone asks for it, so pairing is the important boundary.

## What protects you
- **Only this PC by default.** The server listens on 127.0.0.1; the phone gets there through the USB cable. Wi-Fi is off until you switch it on.
- **Encrypted and pinned.** TLS everywhere. The phone accepts only the certificate whose fingerprint it saw while pairing.
- **Pairing** needs a 6-digit code that works once, for 2 minutes, with 5 tries. After that each phone has its own 256-bit token. The PC stores only its hash.
- **Unpairing** disconnects that phone at once.
- **The PC window** answers only on 127.0.0.1 and only with a random key made at each start, so web sites you visit can't use it.
- **Plugin passwords** are encrypted with your Windows account (DPAPI). They are never sent to a phone or put in a backup.
- **Updates** must be signed with the publisher's Ed25519 key, and never go back to an older version. The check is off by default.
- **PC shortcuts** are registered with Windows. DeckPad does not read your typing.

## What to know
- **A paired phone can do what its buttons do, and can change the buttons**, which includes adding scripts. Unpair a lost phone, and switch off
  Settings → *Phones may edit the deck* if other people use the phone. The phone's editing PIN stops curious hands; it is not a barrier against an attacker.
- **A paired phone can see the names of your apps, your browser bookmarks, and the names of files** in the folders listed under
  `browse_folders` (Desktop, Documents, Downloads and Program Files unless you change it). Browsing never sends what is in the files.
- **A paired phone can see the titles of open windows and of what is playing, and can ask for one key press on the PC** to record a
  shortcut. The recording ends with the first shortcut or after 10 seconds.
  Switching off *Phones may edit the deck* stops this too.
- **Plugins are programs** with the same rights as you. Read one before you switch it on.
- **Backups from others** can contain scripts. DeckPad warns you when one does.
- **Other programs running under your Windows account** can read DeckPad's files, including its TLS key, and can ask Windows to decrypt the plugin
  passwords. DeckPad can't protect against those.
- **USB debugging** gives a trusted PC control over the phone. Trust only your own PC, and switch it off if you use only Wi-Fi.
- The setup program has no paid code-signing certificate, so Windows SmartScreen warns about an unknown publisher.

## Reporting a problem
Please report it privately through the repository's *Security → Report a vulnerability* page, not in a public issue.
