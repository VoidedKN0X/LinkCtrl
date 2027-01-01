# LinkCtrl

**Connect your phone and computer, privately: a KDE Connect client.**

[![Latest release](https://img.shields.io/github/v/release/VoidedKN0X/LinkCtrl?label=download)](https://github.com/VoidedKN0X/LinkCtrl/releases/latest) ![Android 15+](https://img.shields.io/badge/Android-15%2B-3DDC84?logo=android&logoColor=white) [![License: GPL-3.0](https://img.shields.io/badge/license-GPL--3.0-blue)](LICENSE) ![Telemetry-free](https://img.shields.io/badge/telemetry-none-brightgreen) ![Local network only](https://img.shields.io/badge/internet-none-brightgreen) [![Sponsor](https://img.shields.io/badge/sponsor-GitHub-ea4aaa?logo=githubsponsors&logoColor=white)](https://github.com/sponsors/VoidedKN0X)

LinkCtrl links your phone with your computer over your own Wi-Fi: files and links both ways, a shared clipboard, the phone's notifications on the computer, the computer's music on the phone, a touchpad and presenter, find my phone and more. It speaks the **KDE Connect protocol (version 8)**, so it pairs with KDE Connect on Linux, Windows and macOS, GSConnect (GNOME), Valent and the KDE Connect apps. Everything stays on your local network, encrypted, and only goes to devices you paired.

Part of the [Ctrl series](#the-ctrl-series) by VKNXWorks. It's the Android version of [LinkCtrl for Linux phones](https://github.com/VoidedKN0X/LinkCtrl-Linux), with the same features where Android allows; settings files move between the two. LinkCtrl is not made by or affiliated with KDE.

<a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/VoidedKN0X/LinkCtrl"><img src=".github/assets/badge_obtainium.png" alt="Get it on Obtainium" height="80"></a> <a href="https://voidedkn0x.github.io/CtrlF-Droid/"><img src=".github/assets/badge_ctrlf-droid.png" alt="Get it from our F-Droid repo" height="80"></a>

## Screenshots

<p>
<img src=".github/assets/screenshots/1-devices.png" width="200" alt="Devices">
<img src=".github/assets/screenshots/2-remote.png" width="200" alt="Remote">
<img src=".github/assets/screenshots/3-commands.png" width="200" alt="Commands">
<img src=".github/assets/screenshots/4-touchpad.png" width="200" alt="Touchpad">
<img src=".github/assets/screenshots/5-device.png" width="200" alt="Device">
<img src=".github/assets/screenshots/6-devices-light.png" width="200" alt="Devices light">
</p>

## Features

**Connection and pairing**
- **Finds devices** on your network by UDP broadcast (port 1716) and by mDNS (`_kdeconnect._udp`, as KDE Connect 24.08+), and announces itself the same ways. Devices can also be **added by IP address**, for networks that drop broadcasts
- **Encrypted links** over TLS 1.2/1.3 with a self-signed certificate (P-256) made on first start; its private key is sealed with a key held in the phone's secure hardware
- **Pairing both ways** with the 8-character verification key both screens show, a 30-second timeout and the clock check. A paired device's certificate is pinned: a different one later is refused and reported. Both SHA-256 fingerprints are on the device's screen

**Plugins** (each one can be turned off for every device in Settings, or per device on its screen)
- **Share:** send files (several at once, with progress and cancel), text and links; receive files into **Download/LinkCtrl** (or a folder you choose), text to the clipboard and links as a notification (or opened right away). **Share to LinkCtrl** in other apps' share menus, once you turn it on
- **Clipboard** both ways, with the newest-wins exchange on connecting
- **A new pairing starts small:** text messages, contacts, remote input, run commands and the computer's clipboard coming to this phone are off for a newly paired device, and LinkCtrl asks about them right after pairing. Change them any time under Plugins.
- **Notifications:** this phone's notifications go to paired devices from the apps you allow (an allow-list, every app starts off), with or without their text and with the app's icon. The computer can dismiss them, press their buttons and answer chats. Paired devices' notifications show on the phone with their icon, buttons and a reply field; swiping one away here dismisses it there too
- **Battery:** this phone's charge to paired devices, theirs on the device screen, and a notification when theirs runs low
- **Ping** both ways, with an optional message
- **Find my phone:** paired devices ring the phone at full volume, also in silent mode, until you tap **Found it**; ring the other device from here
- **Media control:** the computer's players on the Remote tab (album art, title, play/pause, previous/next, seek, volume, player choice); and this phone's music and video apps for the computer to control, with live updates and album art
- **System volume:** the computer's audio outputs (volume, mute, which one is used); and this phone's media volume for the computer
- **Run commands** set up on the computer, with one tap
- **Remote input:** the phone as **touchpad** (move, tap, two-finger tap for right click, three for middle, two-finger scroll, hold to drag) and **keyboard** (typed text, special keys, Ctrl/Alt/Shift/Super), and as **presenter** (next/previous slide, start/stop, zoom, laser pointer)
- **Messages (SMS):** the phone's text messages for KDE Connect SMS on the computer, new ones pushed as they arrive; messages written on the computer are sent from the phone
- **Calls:** ringing, talking and missed calls to the computer with the contact's name; **mute** on the computer silences the ringer until the call ends
- **Contacts:** the address book (read only) for names in the computer's messages and call notifications
- **Mobile network:** signal strength and network type for the computer's tray

**The app**
- **Devices** and **Remote** on the floating tab bar, a screen per device, and the You page (this phone's identity and certificate fingerprint, received files, Settings, About)
- **Run in the background** (off by default): stays connected with LinkCtrl closed and starts with the phone, as a connected-device foreground service. It wakes only for network events; nothing runs on a timer. Off, devices connect while LinkCtrl is open (and while a transfer runs)
- **Settings backup:** save and restore LinkCtrl's settings as a file, in the same format as LinkCtrl for Linux (never the app lock, this phone's certificate or the paired devices; privacy settings only get stricter)
- **App lock** with its own PIN and optional fingerprint unlock, and **Hide in screenshots** / **Hide in recent apps** (both off until you turn them on). Connections keep working while the app is locked
- **English, Dutch, French and German**, following your phone's language
- **Ctrl look**, shared by every Ctrl app: dark and light, following your phone's dark theme setting, one accent colour per app (LinkCtrl's is rose, or your wallpaper's), your phone's own fonts; landscape, tablet and foldable layouts
- **Short vibrations** when you switch tabs, flip a switch, press a special key or a presentation button, or type your PIN; a firmer one when you hold to drag on the touchpad and after a wrong PIN. They are Android's own touch feedback, which has its setting in Android

## Requirements

- Android 15 or newer, on a 64-bit ARM phone (nearly every phone from the last several years)
- A computer (or another phone) with **KDE Connect**, **GSConnect** or **Valent**, on the same network
- **Google-free and de-Googled:** no Google Play services, Firebase or other Google libraries, and the app never contacts Google or anything else on the internet. It works the same on de-Googled phones (GrapheneOS, CalyxOS, /e/OS, LineageOS without Google apps).

## Install

1. Open the [latest release](https://github.com/VoidedKN0X/LinkCtrl/releases/latest) on your phone, scroll down to **Assets** and tap the file that ends in `.apk` (for example `LinkCtrl-v0.1.0.apk`). The "Source code" zip and tar.gz files are not the app; you don't need them.
2. Open it on your phone. Android may ask you to allow installing apps from your browser or file manager.
3. Updates install over the old version. Your paired devices and settings are kept.

**Automatic updates:** on your phone, tap one of the buttons above.

- **Obtainium:** install [Obtainium](https://github.com/ImranR98/Obtainium) first. The button adds LinkCtrl and installs every new release for you.
- **F-Droid:** adds the [CtrlF-Droid repo](https://voidedkn0x.github.io/CtrlF-Droid/) to F-Droid, Droid-ify or Neo Store, with every Ctrl app and automatic updates.

If the Obtainium button doesn't open the app, add `https://github.com/VoidedKN0X/LinkCtrl` in Obtainium by hand.

**Messages and calls:** Android only lets apps installed through an app store (F-Droid, Obtainium) ask for SMS and call-log access straight away. If you installed the APK from your browser and the permission prompt doesn't appear, open Settings > Apps > LinkCtrl, tap ⋮ > **Allow restricted settings**, and try again.

## Is it safe to install?

- **Open source.** All of LinkCtrl's code is in this repo, under the GPL-3.0 licence. Anyone can read it.
- **Built by GitHub, not on a personal computer.** Every release on the Releases page is built by [the build workflow](.github/workflows/build.yml) on GitHub Actions, straight from the code in this repo. Each build also runs the unit tests (the KDE Connect protocol among them) and checks that the app has no Google libraries. The signing key is kept away from the build: one job builds the APK without any secrets, and a separate job that runs no code from this repo signs it and checks the signature against the fingerprint below.
- **Always signed with the same key.** Android refuses to install an update signed with a different key over LinkCtrl, and the CtrlF-Droid repo only accepts APKs signed with this key. The SHA-256 fingerprint of LinkCtrl's signing certificate is:

  ```
  06:EF:9A:EE:91:7A:BA:8A:32:F5:A2:FB:81:C1:BC:4E:9A:0C:87:88:47:00:E7:BC:B0:B0:58:29:0A:F7:28:71
  ```

  Advanced users can check it with [AppVerifier](https://github.com/soupslurpr/AppVerifier).

**Check a download.** Every release is built and published by GitHub Actions, never on a personal computer:

- The release notes end with the APK's **SHA-256** checksum. Compare it with `sha256sum LinkCtrl-vX.Y.Z.apk` (or `Get-FileHash` on Windows).
- Each release APK has a signed **build provenance attestation**. With the [GitHub CLI](https://cli.github.com/), `gh attestation verify LinkCtrl-vX.Y.Z.apk -R VoidedKN0X/LinkCtrl` proves it was built by this repo's workflow from the tagged commit.
- The signing-certificate fingerprint above stays the same for every release.

**Permissions.** The ones marked *asked* only come up when you turn that plugin on; the rest are granted on install.

| Permission | What LinkCtrl uses it for |
| --- | --- |
| Network access (`INTERNET`) | KDE Connect itself: finding devices (UDP 1716, mDNS) and the encrypted links and file transfers (TCP 1714–1764), all on your local network. LinkCtrl never contacts anything on the internet. |
| View network connections | Announcing this phone again when it joins a Wi-Fi network. |
| Change network connectivity | Required by Android for a connected-device foreground service; LinkCtrl changes no network setting with it. |
| Run foreground service (connected device) | **Run in the background**, and finishing a file transfer when you leave the app. A quiet notification shows while it runs. |
| Run at startup | Starts the background connection after the phone restarts, only when **Run in the background** is on. |
| Notifications (*asked*) | Pair requests, received files and links, pings, find my phone and paired devices' notifications. |
| Read and send SMS (*asked*) | KDE Connect SMS: the conversations for the computer, and sending the messages you write there. |
| Phone state and call log (*asked*) | Calls: who's calling (the call log permission gives the number) and the mobile network's type. |
| Contacts (*asked*) | Names for the computer's messages and call notifications, and its contact list. Read only. |
| Use biometric hardware | Optional fingerprint unlock for the app lock. |
| Hide other apps' floating windows over the PIN screen | While the lock or PIN screen, a pair request or a confirmation is showing, other apps' floating windows are hidden over it, so nothing can cover or imitate it. |
| App-internal broadcasts (`com.vknxworks.linkctrl.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`) | Added by AndroidX so that only LinkCtrl itself can send to its own internal receivers. It isn't something you grant and gives no access to anything. |

**Notification access** (a separate switch in Android's settings, off until you allow it) lets LinkCtrl see this phone's notifications and media players for the paired computer. No location, camera, microphone or storage permission: received files go to Download/LinkCtrl through Android's media store, and files you send come from Android's file picker or another app's share menu.

See [Privacy](#privacy) for what happens to your data.

## Getting started

1. Open KDE Connect, GSConnect or Valent on your computer, on the same Wi-Fi as the phone.
2. Open LinkCtrl. The **Devices** tab shows this phone (name, address, whether others can see it) and the devices nearby. Tap the computer and **Pair**, or pair from the computer; check that both screens show the same key and accept.
3. On the device's screen: send files or text, send the clipboard, ring it, ping it, and open the touchpad, presenter, commands or volume. The **Remote** tab has the computer's music and the same controls.
4. For this phone's notifications and media on the computer: **Settings > Notifications > Notification access**, then allow the apps you want under **Apps allowed to send**.
5. To stay connected with the app closed, turn on **Settings > Background > Run in the background**.

Settings and About are behind your profile picture at the top right of every tab.

## App lock

Turn it on under **Settings > Privacy and security > App lock** (tap your profile picture at the top right, then **Settings**). It's off until you turn it on.

- **Its own app PIN** of at least 6 digits, separate from your phone's screen lock. Very obvious PINs such as 111111 or 123456 are refused.
- **Unlock with fingerprint** (optional) only accepts strong biometrics, checked by the phone's secure hardware. The PIN is still needed after the phone restarts and at least every 72 hours.
- **The PIN is never stored.** It's stretched with 600,000 rounds of PBKDF2 and mixed with a key held in the phone's secure hardware.
- **Wrong PINs:** after 5 tries you wait 30 seconds, doubling up to 15 minutes. Restarting the app or the phone, or changing the clock, doesn't skip the wait.
- **Lock again:** as soon as you leave the app (the default), after 1, 5 or 15 minutes or 1 hour away, or only when the app restarts.
- **Connections keep working** while the app is locked: the lock protects the app's screens, not the link to your paired devices.
- **Forgot your PIN?** It can't be recovered. The lock screen offers to turn the lock off and forget every paired device (they have to pair again); received files stay where they are. If your phone has a screen lock (PIN, pattern or password), it asks for that first, so someone who picks up your unlocked phone can't reset LinkCtrl's lock and get in.

**Hide in screenshots** and **Hide in recent apps** (both off by default): the first keeps LinkCtrl out of screenshots and screen recordings, the second shows a blank card in the recent-apps view while screenshots still work. With the app lock on, the recent-apps view always shows a blank card.

## Privacy

**Telemetry-free.** LinkCtrl has no analytics, crash reporting, usage stats or tracking of any kind, and never contacts anything on the internet: no account, no cloud, no relay server.

- **Only your devices.** LinkCtrl talks to devices on your own network. Everything goes through TLS, and nothing but pairing goes to a device you haven't paired. A paired device's certificate is pinned, so another device can't pretend to be it.
- **You choose what goes out:** every plugin can be turned off for all devices or for one; notifications only from the apps you allow (and without their text if you like); messages, calls and contacts only after you grant Android's permission, and only to a paired computer that asks.
- **At rest:** this phone's private key and the list of paired devices are sealed with AES-256-GCM, with a key protected by the phone's secure hardware. Settings are an ordinary file.
- LinkCtrl is left out of Android's cloud backup and its phone-to-phone transfer, so nothing leaves the phone that way.
- The Support, Report a bug, Source code and Licence links on the You page open in your browser, only when you tap them.

## Security

Found a security problem? Please don't open a public issue: [report it privately](https://github.com/VoidedKN0X/LinkCtrl/security/advisories/new). [SECURITY.md](SECURITY.md) says what counts, which versions get fixes and how releases are built and protected.

## What LinkCtrl can't do on Android

- **Browse this phone's files from the computer** (KDE Connect's "Browse this device"): it needs an SSH server inside the app, a large library LinkCtrl doesn't ship to stay small and simple. Send files with Share instead.
- **Commands on this phone for the computer to run** (LinkCtrl for Linux has them): Android apps can't run commands that do anything useful outside the app. Running the computer's commands from the phone works.
- **Sending the clipboard in the background:** Android lets only the app in front read the clipboard. What you copy goes out while LinkCtrl is open, from **Send clipboard** on a device, or from the button on the background notification. Receiving works any time.
- **Opening links or files right away from the background:** Android doesn't let apps start other apps from the background, so with LinkCtrl closed they arrive as a notification to tap.
- **MMS:** only text messages (SMS) go to the computer; picture messages and group MMS don't.
- **The phone's own input from the computer** (KDE Connect's remote keyboard and mouse the other way round): that needs an accessibility service with control over every app, which LinkCtrl doesn't ask for.
- **All of this phone's audio outputs:** Android gives apps the volume streams, not the outputs, so the computer sees one output, the media volume.

## How LinkCtrl is made

LinkCtrl is a one-person project by VoidedKN0X (VKNXWorks). Much of the code is written with the help of AI (Claude, by Anthropic). I decide what the app does, review the changes and use the app myself. Every change is listed in the [changelog](CHANGELOG.md), and you can read every line of code here.

The KDE Connect protocol is implemented from scratch in plain Kotlin (`app/src/main/java/.../net`): no KDE Connect code and no extra libraries. It's tested on every build (two engines talking to each other) and checked against the official KDE Connect daemon with [`scripts/interop-test.sh`](scripts/interop-test.sh) (private network namespaces, nothing touches your network).

## Build from source

You need [Android Studio](https://developer.android.com/studio), or JDK 17 and the Android SDK.

1. Clone the repo:
   ```bash
   git clone https://github.com/VoidedKN0X/LinkCtrl.git
   cd LinkCtrl
   ```
2. Build the app and run the unit tests:
   ```bash
   ./gradlew assembleDebug testDebugUnitTest
   ```
   On Windows, use `gradlew.bat assembleDebug`.
3. The APK is in `app/build/outputs/apk/debug/`. Copy it to your phone and install it.

Or open the folder in Android Studio and press **Run** with your phone connected.

**Dependency verification.** Every library and build plugin download is checked against the sha256 checksums in `gradle/verification-metadata.xml`, and the build fails on any mismatch. When you change a dependency, a plugin or the Gradle version, run the **Dependency verification metadata** workflow (Actions tab, *Run workflow*), check the diff of the file it prints and commit it in the same push.

## Support the project

LinkCtrl is free and open source. If it's useful to you, you can support development on [GitHub Sponsors](https://github.com/sponsors/VoidedKN0X). In the app, tap your profile picture: **About** at the bottom of the You page has **Support LinkCtrl** and **Report a bug**, which opens the [issue tracker](https://github.com/VoidedKN0X/LinkCtrl/issues). Please report bugs and ideas with the [bug report and feature request forms](https://github.com/VoidedKN0X/LinkCtrl/issues/new/choose). Starring the repo helps too.

## The Ctrl series

Native apps for self-hosted services and everyday tools, all with the same design. Most of them exist for Android and for Linux phones (postmarketOS / Phosh). The Android apps install from their Releases page or the [CtrlF-Droid](https://github.com/VoidedKN0X/CtrlF-Droid) F-Droid repo, the Linux apps with apk from the [Ctrl apk repository](https://github.com/VoidedKN0X/ctrl-apk).

| App | What it's for | Android | Linux |
| --- | --- | --- | --- |
| AdCtrl | Control your AdGuard Home DNS server | [AdCtrl](https://github.com/VoidedKN0X/AdCtrl) | [AdCtrl-Linux](https://github.com/VoidedKN0X/AdCtrl-Linux) |
| ArrCtrl | Radarr, Sonarr, Prowlarr, Bazarr, qBittorrent, autobrr and Cleanuparr in one app | [ArrCtrl](https://github.com/VoidedKN0X/ArrCtrl) | [ArrCtrl-Linux](https://github.com/VoidedKN0X/ArrCtrl-Linux) |
| AskCtrl | Chat with Claude, OpenAI and your own AI servers, with your own keys | [AskCtrl](https://github.com/VoidedKN0X/AskCtrl) | [AskCtrl-Linux](https://github.com/VoidedKN0X/AskCtrl-Linux) |
| AuthCtrl | Offline two-factor authenticator with an encrypted vault | [AuthCtrl](https://github.com/VoidedKN0X/AuthCtrl) | [AuthCtrl-Linux](https://github.com/VoidedKN0X/AuthCtrl-Linux) |
| BeamCtrl | TV remote for phones with an IR blaster | [BeamCtrl](https://github.com/VoidedKN0X/BeamCtrl) | – |
| BinCtrl | Waste collection calendar for Belgium, with reminders | [BinCtrl](https://github.com/VoidedKN0X/BinCtrl) | [BinCtrl-Linux](https://github.com/VoidedKN0X/BinCtrl-Linux) |
| CallCtrl | Phone app: dialer, call history and in-call screen | [CallCtrl](https://github.com/VoidedKN0X/CallCtrl) | – |
| CameraCtrl | Private camera with RAW (DNG) on every lens | [CameraCtrl](https://github.com/VoidedKN0X/CameraCtrl) | [CameraCtrl-Linux](https://github.com/VoidedKN0X/CameraCtrl-Linux) |
| ChatCtrl | Matrix chat client for matrix.org and self-hosted Synapse | [ChatCtrl](https://github.com/VoidedKN0X/ChatCtrl) | [ChatCtrl-Linux](https://github.com/VoidedKN0X/ChatCtrl-Linux) |
| ClockCtrl | Alarms, timers, stopwatch and world clock | [ClockCtrl](https://github.com/VoidedKN0X/ClockCtrl) | [ClockCtrl-Linux](https://github.com/VoidedKN0X/ClockCtrl-Linux) |
| ContactCtrl | Contacts: browse, edit, import and export | [ContactCtrl](https://github.com/VoidedKN0X/ContactCtrl) | – |
| CordCtrl | Unofficial, native Discord client | [CordCtrl](https://github.com/VoidedKN0X/CordCtrl) | [CordCtrl-Linux](https://github.com/VoidedKN0X/CordCtrl-Linux) |
| CraftyCtrl | Manage Minecraft servers on Crafty Controller | [CraftyCtrl](https://github.com/VoidedKN0X/CraftyCtrl) | [CraftyCtrl-Linux](https://github.com/VoidedKN0X/CraftyCtrl-Linux) |
| DateCtrl | Calendar for the calendars on your phone and your accounts | [DateCtrl](https://github.com/VoidedKN0X/DateCtrl) | [DateCtrl-Linux](https://github.com/VoidedKN0X/DateCtrl-Linux) |
| DiagCtrl | Offline phone tests and reports | [DiagCtrl](https://github.com/VoidedKN0X/DiagCtrl) | – |
| DocCtrl | Private, offline viewer for PDFs, e-books and comics | [DocCtrl](https://github.com/VoidedKN0X/DocCtrl) | [DocCtrl-Linux](https://github.com/VoidedKN0X/DocCtrl-Linux) |
| FilesCtrl | File manager with NFS, SMB, SFTP, FTP and WebDAV | [FilesCtrl](https://github.com/VoidedKN0X/FilesCtrl) | [FilesCtrl-Linux](https://github.com/VoidedKN0X/FilesCtrl-Linux) |
| FluxCtrl | Native Fluxer chat client with voice and video calls | [FluxCtrl](https://github.com/VoidedKN0X/FluxCtrl) | [FluxCtrl-Linux](https://github.com/VoidedKN0X/FluxCtrl-Linux) |
| FrigateCtrl | Watch and review your Frigate NVR cameras | [FrigateCtrl](https://github.com/VoidedKN0X/FrigateCtrl) | [FrigateCtrl-Linux](https://github.com/VoidedKN0X/FrigateCtrl-Linux) |
| GalleryCtrl | Private, offline gallery with an encrypted vault | [GalleryCtrl](https://github.com/VoidedKN0X/GalleryCtrl) | [GalleryCtrl-Linux](https://github.com/VoidedKN0X/GalleryCtrl-Linux) |
| HomeCtrl | Native app for your Home Assistant | [HomeCtrl](https://github.com/VoidedKN0X/HomeCtrl) | [HomeCtrl-Linux](https://github.com/VoidedKN0X/HomeCtrl-Linux) |
| ImmichCtrl | Photos and backup for your Immich server | [ImmichCtrl](https://github.com/VoidedKN0X/ImmichCtrl) | [ImmichCtrl-Linux](https://github.com/VoidedKN0X/ImmichCtrl-Linux) |
| JellyCtrl | Movies, shows, music and Live TV from Jellyfin | [JellyCtrl](https://github.com/VoidedKN0X/JellyCtrl) | [JellyCtrl-Linux](https://github.com/VoidedKN0X/JellyCtrl-Linux) |
| LijnCtrl | Live De Lijn bus and tram departures | [LijnCtrl](https://github.com/VoidedKN0X/LijnCtrl) | [LijnCtrl-Linux](https://github.com/VoidedKN0X/LijnCtrl-Linux) |
| **LinkCtrl** (this app) | Connect your phone and computer (KDE Connect) | [LinkCtrl](https://github.com/VoidedKN0X/LinkCtrl) | [LinkCtrl-Linux](https://github.com/VoidedKN0X/LinkCtrl-Linux) |
| LumenCtrl | Private, offline photo and video editor | [LumenCtrl](https://github.com/VoidedKN0X/LumenCtrl) | [LumenCtrl-Linux](https://github.com/VoidedKN0X/LumenCtrl-Linux) |
| MailCtrl | Email for Gmail and Proton Mail | [MailCtrl](https://github.com/VoidedKN0X/MailCtrl) | [MailCtrl-Linux](https://github.com/VoidedKN0X/MailCtrl-Linux) |
| MapsCtrl | Private, offline maps and navigation | [MapsCtrl](https://github.com/VoidedKN0X/MapsCtrl) | [MapsCtrl-Linux](https://github.com/VoidedKN0X/MapsCtrl-Linux) |
| MemoCtrl | Notes on your Memos server | [MemoCtrl](https://github.com/VoidedKN0X/MemoCtrl) | [MemoCtrl-Linux](https://github.com/VoidedKN0X/MemoCtrl-Linux) |
| NaviCtrl | Music player for Navidrome servers | [NaviCtrl](https://github.com/VoidedKN0X/NaviCtrl) | [NaviCtrl-Linux](https://github.com/VoidedKN0X/NaviCtrl-Linux) |
| NtfyCtrl | Shared ntfy push service for the Ctrl apps, with topics and history | – | [NtfyCtrl-Linux](https://github.com/VoidedKN0X/NtfyCtrl-Linux) |
| PaperCtrl | Scan and browse documents on Paperless-ngx | [PaperCtrl](https://github.com/VoidedKN0X/PaperCtrl) | [PaperCtrl-Linux](https://github.com/VoidedKN0X/PaperCtrl-Linux) |
| PrintCtrl | Bambu Lab printers through Bambuddy, and Spoolman spools | [PrintCtrl](https://github.com/VoidedKN0X/PrintCtrl) | [PrintCtrl-Linux](https://github.com/VoidedKN0X/PrintCtrl-Linux) |
| ProxCtrl | Manage your Proxmox VE server | [ProxCtrl](https://github.com/VoidedKN0X/ProxCtrl) | [ProxCtrl-Linux](https://github.com/VoidedKN0X/ProxCtrl-Linux) |
| RecorderCtrl | Private, offline voice recorder | [RecorderCtrl](https://github.com/VoidedKN0X/RecorderCtrl) | [RecorderCtrl-Linux](https://github.com/VoidedKN0X/RecorderCtrl-Linux) |
| ReelCtrl | Video and music player for the files on your phone and network streams | [ReelCtrl](https://github.com/VoidedKN0X/ReelCtrl) | [ReelCtrl-Linux](https://github.com/VoidedKN0X/ReelCtrl-Linux) |
| RideCtrl | Offline maintenance, fuel and mod log for your vehicles | [RideCtrl](https://github.com/VoidedKN0X/RideCtrl) | [RideCtrl-Linux](https://github.com/VoidedKN0X/RideCtrl-Linux) |
| SeerrCtrl | Request movies and shows on Seerr / Jellyseerr | [SeerrCtrl](https://github.com/VoidedKN0X/SeerrCtrl) | [SeerrCtrl-Linux](https://github.com/VoidedKN0X/SeerrCtrl-Linux) |
| SendCtrl | Send files and text to nearby devices with LocalSend | [SendCtrl](https://github.com/VoidedKN0X/SendCtrl) | [SendCtrl-Linux](https://github.com/VoidedKN0X/SendCtrl-Linux) |
| ShutterCtrl | Remote control and photo transfer for Canon cameras | [ShutterCtrl](https://github.com/VoidedKN0X/ShutterCtrl) | – |
| SkyCtrl | Weather, air quality, pollen and warnings for your places | [SkyCtrl](https://github.com/VoidedKN0X/SkyCtrl) | [SkyCtrl-Linux](https://github.com/VoidedKN0X/SkyCtrl-Linux) |
| SoundCtrl | JBL headphones and speakers, without the account | [SoundCtrl](https://github.com/VoidedKN0X/SoundCtrl) | – |
| SumCtrl | Offline calculator, unit converter and work tools | [SumCtrl](https://github.com/VoidedKN0X/SumCtrl) | [SumCtrl-Linux](https://github.com/VoidedKN0X/SumCtrl-Linux) |
| SynapseCtrl | Administer your Matrix Synapse server | [SynapseCtrl](https://github.com/VoidedKN0X/SynapseCtrl) | [SynapseCtrl-Linux](https://github.com/VoidedKN0X/SynapseCtrl-Linux) |
| TalkCtrl | Cardo intercom settings, radio and updates | [TalkCtrl](https://github.com/VoidedKN0X/TalkCtrl) | – |
| TapoCtrl | Tapo plugs, bulbs and cameras on your home network | [TapoCtrl](https://github.com/VoidedKN0X/TapoCtrl) | [TapoCtrl-Linux](https://github.com/VoidedKN0X/TapoCtrl-Linux) |
| TextCtrl | Private SMS and MMS messaging | [TextCtrl](https://github.com/VoidedKN0X/TextCtrl) | – |
| TrueCtrl | Monitor and manage your TrueNAS server | [TrueCtrl](https://github.com/VoidedKN0X/TrueCtrl) | [TrueCtrl-Linux](https://github.com/VoidedKN0X/TrueCtrl-Linux) |
| TubeCtrl | YouTube without ads, with SponsorBlock, Return YouTube Dislike and DeArrow | [TubeCtrl](https://github.com/VoidedKN0X/TubeCtrl) | [TubeCtrl-Linux](https://github.com/VoidedKN0X/TubeCtrl-Linux) |
| VaultCtrl | Bitwarden and Vaultwarden password manager | [VaultCtrl](https://github.com/VoidedKN0X/VaultCtrl) | [VaultCtrl-Linux](https://github.com/VoidedKN0X/VaultCtrl-Linux) |
| WakeCtrl | Keep the screen awake, per app or while charging | [WakeCtrl](https://github.com/VoidedKN0X/WakeCtrl) | – |
| WrtCtrl | Manage your OpenWrt router | [WrtCtrl](https://github.com/VoidedKN0X/WrtCtrl) | [WrtCtrl-Linux](https://github.com/VoidedKN0X/WrtCtrl-Linux) |

## License

LinkCtrl is licensed under the [GNU General Public License v3.0](LICENSE). © VKNXWorks

KDE Connect is a KDE project; LinkCtrl only speaks its protocol and isn't made by or affiliated with KDE. LinkCtrl uses your phone's own fonts; nothing is downloaded.
