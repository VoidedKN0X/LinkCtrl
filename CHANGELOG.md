# Changelog

What changed in each LinkCtrl release. Every release on the [Releases page](https://github.com/VoidedKN0X/LinkCtrl/releases) also lists the exact changes in that build.

To publish a new version: bump `versionCode` and `versionName` in `app/build.gradle.kts`, add a section here, and push to `main`. Pushes without a version bump only build; they don't make a release.

## v0.1.4 (2026-12-23)

Checked before this release was published: automatic tests with two copies of LinkCtrl's connection code pairing with each other, and test builds on a Samsung Galaxy S9: updating from 0.1.3 with the app lock on, and the pages opened by tap. On the phone no other device was involved: the app was kept off the network.

### Fixed
- **Accepting a pairing could, rarely, undo it at once.** When the other device sent something the very moment it was accepted, LinkCtrl could still see it as a stranger and answer "not paired", which made the other device forget the pairing. The same split second could swallow a new request right after you declined one.

## v0.1.3 (2026-12-23)

Checked before this release was published, with test builds on a Samsung Galaxy S9: updating from 0.1.2 with the app lock on, and going back to the top on Devices (bar and side rail) and Remote (side rail). No other device was involved: the app was kept off the network.

### Fixed
- **Tap the tab you're on to go back to the top** of its page, in the bar at the bottom and in the side rail in landscape. Until now that did nothing.

## v0.1.2 (2026-12-16)

### Security
- **A newly paired computer starts with less.** Text messages, contacts, remote input, run commands and the computer's clipboard coming to this phone are off for a new pairing. Right after pairing LinkCtrl asks "What may this device do?", about five taps once per new computer. Devices you paired before keep exactly what they had.
- New per-device switch **Clipboard from this device**: whether what the other device copies comes to this phone's clipboard.
- Text LinkCtrl puts on the clipboard is marked sensitive, so Android shows no preview of it.
- The keyboard is asked not to learn from what you type in LinkCtrl. Words it already knows are still suggested.
- Releases are signed with APK Signature Scheme v3 as well as v2, with the same key: updates install as before.

### Fixed
- Single-line texts end in an ellipsis or shrink instead of being cut off; tiles next to each other are the same height, and a tile's second line may wrap.

## v0.1.1 (2026-12-15)

### Changed
- The **bottom bar** sits lower, closer to the bottom edge, like the other Ctrl apps.

### Fixed
- A notification or app shortcut tapped after Android had closed LinkCtrl in the background is no longer ignored.
- **Back** tapped twice quickly could close the main screen too and leave an empty screen.
- **Phone on its side:** screens keep clear of the navigation buttons and the camera cutout at the left or right edge.
- **Large text:** the "Allow notifications" card puts its button under the message instead of squeezing it to a word a line; a switch's explanation in Settings ("Run in the background") is never cut short; the bottom bar shows the selected tab's name only when it fits whole; empty screens keep clear of the bar.

## v0.1.0 (2026-12-15)

The first Android version of LinkCtrl, the Ctrl series' KDE Connect client (until now only on Linux phones).

### New
- **KDE Connect protocol 8**, written from scratch: finds devices by UDP broadcast and mDNS, or by address; encrypted TLS links with this phone's own certificate; pairing both ways with the verification key on both screens and the paired device's certificate pinned. Works with KDE Connect, GSConnect, Valent and the KDE Connect apps.
- **Share** files (with progress and cancel), text and links both ways; received files go to Download/LinkCtrl or a folder you choose. **Share to LinkCtrl** in other apps' share menus.
- **Clipboard** both ways, **battery**, **ping** and **find my phone** (rings at full volume, also in silent mode).
- **Notifications** both ways: this phone's from the apps you allow (the computer can dismiss them, press their buttons and reply), and the computer's on the phone with buttons and a reply field.
- **Remote tab:** the computer's music with album art, seek and volume, its commands and audio outputs, and the phone as **touchpad**, **keyboard** and **presenter**.
- **This phone for the computer:** its music and video apps, media volume, text messages (read and send), calls with the caller's name (the computer can mute the ringer), contacts and mobile signal.
- **Run in the background** (off by default) as a connected-device foreground service that only wakes for the network; starts with the phone when on.
- **Settings backup** in the same format as LinkCtrl for Linux, the **app lock** with PIN and fingerprint, **Hide in screenshots** and **Hide in recent apps**.
- English, Dutch, French and German.
