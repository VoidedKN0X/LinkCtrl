# Changelog

What changed in each LinkCtrl release. Every release on the [Releases page](https://github.com/VoidedKN0X/LinkCtrl/releases) also lists the exact changes in that build.

To publish a new version: bump `versionCode` and `versionName` in `app/build.gradle.kts`, add a section here, and push to `main`. Pushes without a version bump only build; they don't make a release.

## v0.1.9 (2027-01-01)

Checked before this release was published, with builds that can't use the network, with builds shrunk like the released one, and without a crash. **On a Samsung Galaxy S9:** updated from 0.1.8 with the app lock on, where a wrong PIN was refused and the right one opened the app. Also there: the list "Lock again" of the app lock, in six text sizes on its side and in three upright: opened, an entry tapped, scrolled to its last line and closed with Back. Not tried: a real computer to connect to and a real fingerprint.

### Fixed
- **LinkCtrl starts without the network permission.** Some phones let you take that permission away from an app, and LinkCtrl would then close as soon as you open it. We saw that only in a test copy built without the permission. Now it opens, and the list of devices says that it couldn't listen for connections.
- **A panel that fills almost the whole screen reacts to taps.** In two of the Ctrl apps, such a panel took no tap and didn't close with Back, with the phone on its side or with large text. LinkCtrl has the same kind of panel; a narrow strip above it stays free now.

## v0.1.8 (2026-12-31)

Checked before this release was published, with builds shrunk like the released one that can't use the network, and without a crash. **On a Samsung Galaxy S9:** updated from 0.1.7 with the app lock on, where a wrong PIN was refused and the PIN and the paired devices stayed; the app lock turned off and on again, with a restart after each; and in "Add a device by address", with the phone on its side and its own keyboard open, in English with normal text and in German with the largest, a typed character could be read, one swipe brought the buttons, and "Add" refused what wasn't an address. "Forgot PIN?" was read to its end in German with the largest text, upright and on its side, and left with "Cancel". **On an Android emulator,** in the same question: the typed text and the place in it stayed when the buttons were swiped to, when the keyboard closed and opened again, and when the phone was turned upright and back with the keyboard open, and the question stood still before and after typing. No device was added, and no other device was reached.

### Fixed
- **With the phone on its side and the keyboard open, the field you type in stays in sight.** The buttons come after it, one swipe further. In 0.1.7 the buttons stood above the keyboard and took the field's place, so you typed without seeing it.

## v0.1.7 (2026-12-31)

Checked before this release was published, without a crash. **On a Samsung Galaxy S9,** with a build shrunk like the released one that can't use the network: updated from 0.1.6 with the app lock on, where the PIN and the devices stayed and a wrong PIN was refused; a made-up pair request, where the key stood above the buttons with normal text and in German with the largest, upright and on its side, while 0.1.6 left it out of sight on its side with the largest text; Reject and Accept, which did what they say; the lock turned off and on again, each with a restart. **On an Android emulator,** with a build shrunk like the released one and a made-up computer that speaks the same protocol: pairing begun there and begun here, accepted, refused and given up, with the same key on both sides each time; the touchpad on its side with normal and with the largest text, also turned while it was open: the made-up computer got the movements, a click and a key, and every key could be reached; the page for presentations the same; a question with a field, with the keyboard open, upright and on its side. With builds that measure the pages: the key above the buttons in English, Dutch, German and French with the largest text, with a short and a 30-letter name, and every page in German with the largest text, upright and on its side. **Not tried:** a real second device on the network, and a real finger.

### Fixed
- **The key you compare when pairing stands right under the title.** With large text, and with the phone on its side, it could be below the edge of the question and out of reach, while "Accept" was in sight, so you could accept without comparing.
- **With large text or the phone on its side, a question uses more of the screen and scrolls as a whole,** so that a long one can be read to its end. Buttons that don't fit beside each other stand under each other.
- **The touchpad works with the phone on its side.** The keys took the whole height and left no pad to move the pointer with, and with large text the last keys were below the screen. The pad stands beside the keys now. The page for presentations has the same order.
- **With large text, the names of a device's actions can be read.** "Send clipboard", for example, was cut after its first letters. They stand two to a row now, and a word that's too wide gets smaller instead of breaking. The same goes for the keys and buttons of the touchpad.
- With large text, titles get more lines instead of ending in dots.
- **A question with a field stays above the keyboard.** With the phone on its side, the keyboard covered its buttons.
- While a list is open at the bottom of the screen, the letters of the status bar follow a change between light and dark.

## v0.1.6 (2026-12-27)

Checked before this release was published, with test builds shrunk like the released ones that can't use the network, and without a crash. **On a Samsung Galaxy S9:** updating from 0.1.5 with the app lock on, where the PIN and the devices stayed and a wrong PIN was refused; the lock turned off and on again, each with a restart; Cancel and Back tapped while it was being saved; the PIN page with the phone on its side, in Dutch and German with large text; "Forgot PIN?" to the end. **A made-up pair request** while LinkCtrl was locked: 0.1.5 accepted it from the notification without a PIN; in 0.1.6 the notification only had Reject, and tapping it asked for the PIN and then showed the key beside Accept. Accept and Reject there, and Reject in the notification, did what they say. **With LinkCtrl ended by Android while the file page was open:** the settings were saved whole, also over an earlier, longer file; and when they couldn't be read, no new file was left and an earlier one stayed as it was. **Looks:** the pages in the light theme and with large and the largest text, the icon tiles of the rows with a switch, and the first page in Dutch, German and French. **On an Android emulator:** the lock rows again, and the fingerprint with Android's own question: the PIN first, a finger that wasn't saved refused, and Cancel leaving it off. Two files chosen while Android had ended LinkCtrl behind the file page: after the PIN, both were still readable and sending them began, also when the made-up device came back only five seconds later; when it didn't come back, LinkCtrl said they weren't sent. The other side was made up, so nothing really arrived anywhere. **Not tried:** a real second device on the network, and a real finger.

### Changed
- **Turning on fingerprint unlock asks for your PIN first.** That way nobody can add their own finger while the app happens to be open. If it is on already, nothing changes.

### Fixed
- Files you choose for a device are also sent when Android closes LinkCtrl meanwhile: it waits until the device is connected again, and says so when it isn't. Before, nothing happened. Found by reading the code.
- **Pairing is only accepted on the page that shows the key.** The notification about a pair request had an Accept button, so a computer could be paired without comparing the keys, and without your PIN. Tap the notification: it opens the page with the key, Accept and Reject. Reject is still in the notification too.
- Turning the lock off is refused when the app locks at that same moment.
- Back and Cancel no longer leave a PIN page while your PIN is being checked or saved. The page says "Saving…" meanwhile.
- The PIN keys no longer move when a longer message comes or goes.
- With the phone on its side, the PIN keys are beside the title. Before, some or all of them were below the edge of the screen.
- The message when "Forgot PIN?" couldn't delete everything is short enough to be read whole.
- After a wrong PIN, some of the keys you had pressed lost their background.
- When your settings can't be read, saving them to a file says so and leaves no empty file behind.
- In Settings, the rows with a switch have the same icon tile as the other rows.
- With large text, long texts in the settings are no longer cut off with dots.

## v0.1.5 (2026-12-25)

Some phones no longer give apps the keys they keep in the phone's separate security chip after a system update. LinkCtrl then made itself a new identity, and your paired devices no longer knew it.

Checked before this release was published, on a Samsung Galaxy S9 with test builds shrunk like the released ones, made-up devices and stand-ins for a busy and a lost key and for the fingerprint, without network permission and without a crash: updating from 0.1.4 with the app lock on, where the paired devices stayed; turning the lock off and on again; a busy key, which was said, and the devices were back once it worked; a lost key, which was said, with "Start again" as a choice that keeps the old data on the phone; the way back in with a fingerprint when the PIN's key was lost; damaged settings, which 0.1.4 silently replaced by the standard ones and this version says and keeps, with "Try again" and "Start over"; a damaged lock file, where the PIN still worked; and "Forgot PIN?" to the end. **Only in automatic tests:** a full storage, a lock that can't be turned off or reset because nothing can be saved, and both lock files damaged. **Not tried:** pairing with or sending to another device, turning the phone while typing, a phone that really lost its keys, and a real fingerprint.

### Fixed
- **Your PIN works again after a phone update that broke its key.** Some phones lose the key behind the PIN when the system is updated, and then refuse the right PIN. LinkCtrl now says so, and lets you in with your fingerprint or by resetting the lock with your phone's screen lock. What the app keeps stays.
- **LinkCtrl's identity and your paired devices are never replaced when they can't be opened.** LinkCtrl now says so on Devices and keeps trying. Starting again as a new device is your own choice, only offered when trying again didn't help, and keeps the old data on the phone.
- The list of devices is never saved unencrypted.
- **Turning the phone keeps what you were typing** and the page as it was, instead of building the page anew.
- **A save that can't be put in its place no longer removes the copy that was there.**
- A received file that the phone's library doesn't take, and a file that changed while it was being sent, are no longer called finished.
- **A damaged settings file no longer silently turns your settings back to the standard ones,** which would send your clipboard, notifications and texts to paired devices again after you had turned that off. LinkCtrl now says that it can't read them, with "Try again" and "Start over", changes nothing, and stays off the network until then.
- "Forgot PIN?" only turns the app lock off once everything it deletes is gone from the phone. When something can't be deleted, the lock stays on and LinkCtrl says so.
- Turning the app lock off only counts once that is saved. When it can't be, the lock stays on, your PIN keeps working and LinkCtrl says so.

### Changed
- What can still be opened moves by itself to a new key that isn't in the separate security chip, one step per start, so another system update can't lock it the same way.

### Good to know
- What was encrypted with a key the phone really lost can't be opened by any version of LinkCtrl. It is kept on the phone in case the key comes back.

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
