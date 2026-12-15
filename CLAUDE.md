# LinkCtrl

KDE Connect client (protocol 8) in the VKNXWorks Ctrl series. The Android port of LinkCtrl-Linux (Rust/GTK, `~/LinkCtrl-Linux` on the dev PC): same features, strings and settings file format where Android allows. Kotlin, Jetpack Compose, Material 3, manual DI (`AppContainer`), DataStore for settings (one JSON blob with the Linux settings.json names), sealed files for the identity and paired devices. Template: DocCtrl.

## Layout

- `net/` is pure Kotlin (no Android imports), tested on the JVM and against the official daemon:
  - `Packet.kt`: packets (one JSON object per line), device ID and name rules.
  - `Der.kt`: reading a certificate's common name and public key, writing the self-signed P-256 certificate (CN = device ID, O = KDE, OU = KDE Connect).
  - `Tls.kt`: `Identity`, fingerprints, the verification key (SHA-256 over both public keys, larger first, and the timestamp), an `SSLContext` that takes any certificate (who it is gets checked after the handshake: CN and the pin).
  - `Engine.kt`: discovery (UDP 1716, announcing, rate limits), links (opener sends the identity line, then TLS with the opener as server, identity inside TLS, duplicate-link tie-break by device ID), pairing (30 s timeout, 30 min clock check), payloads (sender listens on 1739–1764, receiver connects; both check the pinned certificate), cancelling. Threads, no Android.
- `data/`: `Logic.kt` (plugin logic: packet → plugin, remote media/sinks/commands reducers, typing diff, call tracker, vCards, SMS JSON), `Stores.kt` (identity and paired devices, sealed with the data key), `settings/` (settings, capabilities, `linkctrl-settings` v1 backups compatible with Linux).
- `link/`: Android runtime. `LinkHub` (owns the engine; runs it while the app is visible or `LinkService` runs; state flows for the screens; event dispatch), `LinkService` (connected-device FGS for "Run in the background" and running transfers, `BootReceiver`, `NetworkWatch`), `Notifier`, `ActionReceiver` (notification buttons), `ShareActivity` (share target, enabled by the setting), `ClipboardActivity` (invisible, reads the clipboard for the background notification's button), `plugins/` (battery, clipboard, find my phone, share/MediaStore, notifications + `LinkNotificationListener`, media sessions, volume, phone: SMS/calls/contacts/connectivity, mDNS via NsdManager).
- `ui/`: `devices/` (Devices tab, device screen, plugins, pair prompt, Found it overlay), `remote/` (Remote tab, touchpad/keyboard/presenter, commands, volume), `settings/` (Settings, notification apps, addresses, touchpad, You, backup).

## Hard rules

- **Local network only.** INTERNET is for KDE Connect on the LAN; never add anything that contacts the internet. Only paired devices get anything but pairing packets; pinned certificates are never relaxed.
- **Background only with "Run in the background"** (or while a transfer runs), as the connected-device FGS; no timers or polling: event-driven (sockets, broadcasts, content observers, callbacks).
- **Google-free**, telemetry-free. arm64-v8a only (`-Pctrl.emulatorAbi=x86_64` exists for local emulator tests only).
- Every user-facing string in `strings.xml` in en/nl/fr/de. New strings: add them to `~/ctrl-android-tools/linkctrl-strings.py` and run `android-strings.py` (translations from LinkCtrl-Linux's `data/i18n`); plurals are added by hand in all four files.
- Settings open only from the profile picture. Settings file format `linkctrl-settings` v1 stays compatible with LinkCtrl-Linux.

## Tests

- `./gradlew testDebugUnitTest`: packets, DER/certificates, verification key vector, hostile file names, two engines on 127.0.0.1 (ports 28716–28899: discovery, pairing, decline/cancel, files both ways, cancel halfway, pinned-certificate mismatch, bad announcements), plugin logic, settings files (including one written by LinkCtrl for Linux). CI runs them.
- `scripts/interop-test.sh`: the engine (`InteropPeer.kt`, test sources) against the official `kdeconnectd` in private network namespaces; 30 checks across every plugin.
- Emulator checks: run `InteropPeer` with `emu` (127.0.0.1 only, payload ports 28760–28763) and reach the app through `adb forward tcp:28726 tcp:1716`, `adb forward tcp:2873x tcp:173x` and `adb reverse tcp:2876x tcp:2876x`; the peer connects with `discover 127.0.0.1:28726 <app device ID>`. Run the whole session inside `unshare -rn` so nothing reaches a real network (the emulator's own UDP redirection doesn't reach the app).

## Build, signing, releasing, changelog

Exactly as the template (see DocCtrl's CLAUDE.md): AGP 9.5.1, Gradle 9.9.2, Kotlin 2.4.21, Compose BOM 2026.09.00, compileSdk 37, minSdk 35, targetSdk 36; dependency verification in `gradle/verification-metadata.xml` (same dependencies as the template); `build.yml` with an unsigned build job and a separate sign job checking `EXPECTED_CERT_SHA256` (must match README.md and SECURITY.md); a release only when `versionName` is bumped, with a CHANGELOG section for it.
