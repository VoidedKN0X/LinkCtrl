# Security policy

Thank you for helping keep LinkCtrl and its users safe.

## Reporting a problem

**Please don't report security problems in a public issue.** Report them privately instead:

1. Go to the [Security tab](https://github.com/VoidedKN0X/LinkCtrl/security) of this repo.
2. Click **Report a vulnerability** and describe what you found, how to reproduce it, and which version of LinkCtrl you used.

Only the maintainer can see the report. I'll reply as soon as I can, work on a fix, and credit you in the changelog if you'd like.

## Supported versions

Only the latest release gets security fixes. Please update before reporting, and check the [changelog](CHANGELOG.md) to see whether it's already fixed.

## What counts

LinkCtrl has no server and never goes online: it only talks to devices on your local network. So these count:

- Any way for a device that isn't paired to get anything but a pairing request through, or to pose as a paired device (the pinned certificate), or to read or change what goes over the TLS links
- A packet or file from another device that makes LinkCtrl run code, write outside the folder for received files, crash or hang in a way that could be abused, or do something the plugin it belongs to shouldn't
- Notifications, messages, contacts, the clipboard or files reaching a device you didn't pair, or going out while their plugin or the app's allow-list says no
- This phone's private key or the paired devices leaving the phone, or being readable by another app
- Ways around the app lock, or protected screens showing up in screenshots when they shouldn't
- Another app on the phone being able to read LinkCtrl's data or make LinkCtrl do something you didn't ask for
- Weaknesses in the app lock PIN

## How releases are protected

Every release is built from this repo by GitHub Actions and signed with the same release key. Its SHA-256 certificate fingerprint is:

```
06:EF:9A:EE:91:7A:BA:8A:32:F5:A2:FB:81:C1:BC:4E:9A:0C:87:88:47:00:E7:BC:B0:B0:58:29:0A:F7:28:71
```

The key never meets the build: the job that runs Gradle (and with it every plugin and library) has no secrets and produces an unsigned APK. A separate job that checks out nothing and runs no build code signs that APK, then refuses to pass it on unless it is signed by exactly this certificate and its contents are unchanged.

The [CtrlF-Droid repo](https://voidedkn0x.github.io/CtrlF-Droid/) only accepts APKs signed with this key.
