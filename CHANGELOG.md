# Changelog

What changed in each LinkCtrl release. Every release on the [Releases page](https://github.com/VoidedKN0X/LinkCtrl/releases) also lists the exact changes in that build.

To publish a new version: bump `versionCode` and `versionName` in `app/build.gradle.kts`, add a section here, and push to `main`. Pushes without a version bump only build; they don't make a release.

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
