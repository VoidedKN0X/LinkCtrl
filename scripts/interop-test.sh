#!/bin/sh
# Checks LinkCtrl's KDE Connect engine (the same Kotlin code the app runs, on the JVM) against the official KDE
# Connect daemon, without touching your network, your KDE Connect or your session:
#   - two private network namespaces (user namespaces, no root) joined by a veth pair;
#   - in A: kdeconnectd with its own D-Bus and home, a fake MPRIS player and notification server;
#   - in B: InteropPeer (app/src/test/.../net/InteropPeer.kt), driven through a FIFO. It answers SMS and
#     contacts requests with synthetic data in the shapes the Android plugins send.
#
#   scripts/interop-test.sh          build, run every check, print PASS/FAIL, clean up
#   KEEP=1 scripts/interop-test.sh   leave everything running
#
# Needs: kdeconnect (kdeconnectd, kdeconnect-cli), gdbus, python3 with PyGObject, unshare and nsenter, a JDK 17.
set -u
cd "$(dirname "$0")/.."
ROOT=$PWD
. ~/ctrl-android-tools/env.sh 2>/dev/null || true
nice -n 10 ./gradlew --no-daemon -q compileDebugUnitTestKotlin || exit 1
jar() { find ~/.gradle/caches/modules-2/files-2.1 -name "$1" | grep -v sources | head -1; }
CP="$ROOT/app/build/intermediates/built_in_kotlinc/debug/compileDebugKotlin/classes:$ROOT/app/build/intermediates/built_in_kotlinc/debugUnitTest/compileDebugUnitTestKotlin/classes"
CP="$CP:$(find app/build/intermediates -name R.jar | head -1):$(jar 'kotlin-stdlib-2.4.21.jar'):$(jar 'kotlinx-serialization-core-jvm-1.13.0.jar'):$(jar 'kotlinx-serialization-json-jvm-1.13.0.jar')"
W=$(mktemp -d /tmp/linkctrl-android-interop.XXXXXX)
mkdir -p "$W/kde/run" "$W/peer"
chmod 700 "$W/kde/run"
cp scripts/test/mock_mpris.py scripts/test/mock_notifd.py "$W/"
PASS=0; FAIL=0
ok() { PASS=$((PASS + 1)); echo "PASS  $1"; }
bad() { FAIL=$((FAIL + 1)); echo "FAIL  $1"; }
check() { if eval "$2"; then ok "$1"; else bad "$1"; fi; }

# ---------------------------------------------------------------- namespaces
unshare -rn sh -c '
  ip link set lo up
  unshare -n sh -c "ip link set lo up; echo \$\$ > '"$W"'/pidB; exec sleep infinity" &
  while [ ! -s '"$W"'/pidB ]; do sleep 0.1; done
  ip link add va type veth peer name vb netns $(cat '"$W"'/pidB)
  ip addr add 10.77.0.1/24 dev va; ip link set va up
  echo $$ > '"$W"'/pidA
  exec sleep infinity' &
for _ in $(seq 50); do [ -s "$W/pidA" ] && break; sleep 0.1; done
inA() { nsenter --preserve-credentials -U -n -t "$(cat "$W/pidA")" "$@"; }
inB() { nsenter --preserve-credentials -U -t "$(cat "$W/pidA")" -n -t "$(cat "$W/pidB")" "$@"; }
inB sh -c 'ip addr add 10.77.0.2/24 dev vb; ip link set vb up'
envA="HOME=$W/kde XDG_CONFIG_HOME=$W/kde/config XDG_DATA_HOME=$W/kde/data XDG_CACHE_HOME=$W/kde/cache XDG_RUNTIME_DIR=$W/kde/run XDG_STATE_HOME=$W/kde/state DBUS_SESSION_BUS_ADDRESS=unix:path=$W/kde/run/bus QT_QPA_PLATFORM=offscreen QT_FORCE_STDERR_LOGGING=1"
A() { inA env -u DISPLAY -u WAYLAND_DISPLAY -u PULSE_SERVER -u PIPEWIRE_REMOTE $envA "$@"; }

# ---------------------------------------------------------------- B: the engine
mkfifo "$W/in"
inB sh -c "'$JAVA_HOME/bin/java' -cp '$CP' com.vknxworks.linkctrl.net.InteropPeer '$W/peer' 10.77.0.1 < '$W/in' > '$W/peer.log' 2>&1 & echo \$! >> '$W/pids'"
exec 3>"$W/in"
sleep 2
LC=$(sed -n 's/^ID //p' "$W/peer.log")
cmd() { echo "$1" >&3; sleep "${2:-1}"; }
seen() { grep -q "$1" "$W/peer.log"; }

# ---------------------------------------------------------------- A: KDE Connect
A dbus-daemon --session --fork --address="unix:path=$W/kde/run/bus" --print-pid=3 3>"$W/pids-dbusA"
A sh -c "python3 -I $W/mock_mpris.py 'PC Player' >$W/mprisA.log 2>&1 & echo \$! >> $W/pids; python3 -I $W/mock_notifd.py A >$W/notifdA.log 2>&1 & echo \$! >> $W/pids"
mkdir -p "$W/kde/config/kdeconnect/$LC/kdeconnect_runcommand"
printf '[General]\ncommands="{\\"cmd1\\":{\\"name\\":\\"Say hello\\",\\"command\\":\\"echo hello > %s/ran.txt\\"}}"\n' "$W/kde" > "$W/kde/config/kdeconnect/$LC/kdeconnect_runcommand/config"
A sh -c "cd $W/kde; QT_LOGGING_RULES='kdeconnect.*.debug=true' kdeconnectd >$W/kded.log 2>&1 & echo \$! >> $W/pids"
sleep 3
A gdbus call --session -d org.kde.kdeconnect -o /modules/kdeconnect -m org.kde.kdeconnect.daemon.setAnnouncedName "Test PC" >/dev/null
PC=$(A kdeconnect-cli --my-id)
cmd announce 3
kdbus() { A gdbus call --session -d org.kde.kdeconnect "$@"; }
dev=/modules/kdeconnect/devices/$LC

# ---------------------------------------------------------------- checks
check "discovery and TLS link (KDE Connect sees the Android engine)" 'A kdeconnect-cli -l | grep -q "LinkCtrl Android test.*reachable"'
A kdeconnect-cli --pair -d "$LC" >/dev/null; sleep 1
KEY_PC=$(kdbus -o "$dev" -m org.freedesktop.DBus.Properties.Get org.kde.kdeconnect.device verificationKey | tr -dc 'A-F0-9')
check "pair request: the same verification key on both sides ($KEY_PC)" '[ -n "$KEY_PC" ] && grep -q "PairRequest(id=$PC, key=$KEY_PC)" "$W/peer.log"'
cmd "accept $PC" 2
check "pairing accepted (both sides paired)" 'A kdeconnect-cli -l | grep -q "paired and reachable" && seen "EVENT Paired"'
sleep 2
check "contacts: KDE Connect stored the vCard (Android format)" 'grep -qs "Alex Example" "$W"/kde/data/kpeoplevcard/*/*.vcf'
A kdeconnect-cli --ping-msg "hi phone" -d "$LC" >/dev/null; sleep 1
check "ping from KDE Connect" 'seen "PACKET kdeconnect.ping {\"message\":\"hi phone\"}"'
cmd "send $PC kdeconnect.ping {\"message\":\"hello pc\"}"
check "ping to KDE Connect" 'grep -q "hello pc" "$W/notifdA.log"'
echo "shared file" > "$W/kde/sample.txt"
A kdeconnect-cli --share "$W/kde/sample.txt" -d "$LC" >/dev/null; sleep 2
check "share: file from KDE Connect" 'cmp -s "$W/kde/sample.txt" "$W/peer/sample.txt"'
head -c 3000000 /dev/urandom > "$W/big.bin"
cmd "share $PC $W/big.bin" 4
check "share: 3 MB file to KDE Connect" 'cmp -s "$W/big.bin" "$W/kde/Downloads/big.bin"'
A kdeconnect-cli --share https://example.org/page -d "$LC" >/dev/null; sleep 1
check "share: link from KDE Connect" 'seen "\"url\":\"https://example.org/page\""'
cmd "send $PC kdeconnect.share.request {\"text\":\"some text for the computer\"}" 2
check "share: text to KDE Connect" 'grep -q "some text for the computer" "$W/notifdA.log" "$W/kded.log"'
cmd "send $PC kdeconnect.clipboard {\"content\":\"copied on the phone\"}"
A kdeconnect-cli --send-clipboard -d "$LC" >/dev/null; sleep 1
check "clipboard both ways (round trip through KDE Connect)" 'seen "PACKET kdeconnect.clipboard {\"content\":\"copied on the phone\"}"'
cmd "send $PC kdeconnect.notification {\"id\":\"0|org.example|1|null|10001\",\"appName\":\"Test App\",\"title\":\"Hello from the phone\",\"text\":\"Body text\",\"ticker\":\"Hello from the phone: Body text\",\"isClearable\":true,\"time\":\"1765700000000\",\"silent\":false,\"actions\":[\"Archive\"],\"requestReplyId\":\"r-1\"}" 2
N=$(kdbus -o "$dev/notifications" -m org.kde.kdeconnect.device.notifications.activeNotifications | grep -o "'[^']*'" | head -1 | tr -d "'")
check "notifications: the phone's notification on KDE Connect" '[ -n "$N" ] && kdbus -o "$dev/notifications/$N" -m org.freedesktop.DBus.Properties.Get org.kde.kdeconnect.device.notifications.notification title | grep -q "Hello from the phone"'
kdbus -o "$dev/notifications/$N" -m org.kde.kdeconnect.device.notifications.notification.reply >/dev/null 2>&1
kdbus -o "$dev/notifications/$N" -m org.kde.kdeconnect.device.notifications.notification.sendReply "on my way" >/dev/null 2>&1; sleep 1
check "notifications: reply from KDE Connect" 'seen "PACKET kdeconnect.notification.reply .*on my way"'
kdbus -o "$dev/notifications/$N" -m org.kde.kdeconnect.device.notifications.notification.dismiss >/dev/null; sleep 1
check "notifications: dismissed on the computer" 'seen "PACKET kdeconnect.notification.request {\"cancel\":\"0|org.example|1|null|10001\"}"'
kdbus -o "$dev" -m org.kde.kdeconnect.device.setPluginEnabled kdeconnect_sendnotifications true >/dev/null; sleep 1
A gdbus call --session --dest org.freedesktop.Notifications --object-path /org/freedesktop/Notifications --method org.freedesktop.Notifications.Notify "Mail" 0 "" "New mail" "Meeting moved" '[]' '{}' 5000 >/dev/null; sleep 2
check "notifications: the computer's reach the phone" 'seen "PACKET kdeconnect.notification .*New mail"'
cmd "send $PC kdeconnect.mpris.request {\"requestPlayerList\":true}" 2
check "media: the computer's player list" 'seen "PACKET kdeconnect.mpris .*PC Player"'
cmd "send $PC kdeconnect.mpris.request {\"player\":\"PC Player\",\"action\":\"PlayPause\"}"
cmd "send $PC kdeconnect.mpris.request {\"player\":\"PC Player\",\"setVolume\":80}"
cmd "send $PC kdeconnect.mpris.request {\"player\":\"PC Player\",\"SetPosition\":60000}" 2
check "media: the phone controls the computer's player" 'grep -q PlayPause "$W/mprisA.log" && grep -q "SET Volume 0.8" "$W/mprisA.log" && grep -q Seek "$W/mprisA.log"'
cmd "send $PC kdeconnect.mpris {\"playerList\":[\"Phone Player\"],\"supportAlbumArtPayload\":true}"
cmd "send $PC kdeconnect.mpris {\"player\":\"Phone Player\",\"title\":\"Song\",\"artist\":\"Artist\",\"isPlaying\":true,\"canPause\":true,\"canPlay\":true,\"length\":200000,\"pos\":1000,\"volume\":50}" 2
kdbus -o "$dev/mprisremote" -m org.freedesktop.DBus.Properties.Set org.kde.kdeconnect.device.mprisremote player '<"Phone Player">' >/dev/null
kdbus -o "$dev/mprisremote" -m org.kde.kdeconnect.device.mprisremote.sendAction PlayPause >/dev/null; sleep 2
check "media: the computer controls the phone's player" 'seen "PACKET kdeconnect.mpris.request .*\"action\":\"PlayPause\""'
cmd "send $PC kdeconnect.runcommand.request {\"requestCommandList\":true}" 2
check "run command: the computer's list" 'seen "PACKET kdeconnect.runcommand .*Say hello"'
cmd "send $PC kdeconnect.runcommand.request {\"key\":\"cmd1\"}" 2
check "run command on the computer" 'grep -qs hello "$W/kde/ran.txt"'
cmd "send $PC kdeconnect.systemvolume {\"sinkList\":[{\"name\":\"linkctrl-media\",\"description\":\"Media\",\"volume\":5,\"maxVolume\":15,\"muted\":false,\"enabled\":true}]}" 2
kdbus -o "$dev/remotesystemvolume" -m org.kde.kdeconnect.device.remotesystemvolume.sendVolume linkctrl-media 10 >/dev/null 2>&1; sleep 1
check "volume: the computer changes the phone's output" 'seen "PACKET kdeconnect.systemvolume.request .*\"name\":\"linkctrl-media\".*\"volume\":10"'
cmd "send $PC kdeconnect.mousepad.request {\"dx\":10.0,\"dy\":5.0}"
cmd "send $PC kdeconnect.presenter {\"dx\":0.1,\"dy\":0.05}"
check "remote input and presenter accepted (KDE Connect can't act without a display)" '[ "$(grep -c "SENT true" "$W/peer.log")" -ge 10 ]'
cmd "send $PC kdeconnect.battery {\"currentCharge\":42,\"isCharging\":true,\"thresholdEvent\":0}" 2
check "battery shown by KDE Connect" 'kdbus -o "$dev/battery" -m org.freedesktop.DBus.Properties.Get org.kde.kdeconnect.device.battery charge | grep -q 42'
cmd "send $PC kdeconnect.connectivity_report {\"signalStrengths\":{\"1\":{\"networkType\":\"LTE\",\"signalStrength\":3}}}" 2
check "mobile network shown by KDE Connect" 'kdbus -o "$dev/connectivity_report" -m org.freedesktop.DBus.Properties.Get org.kde.kdeconnect.device.connectivity_report cellularNetworkType | grep -q LTE'
cmd "send $PC kdeconnect.telephony {\"event\":\"ringing\",\"phoneNumber\":\"+15550100\",\"contactName\":\"Alex Example\"}" 2
check "calls: ringing shown by KDE Connect" 'grep -q "Alex Example" "$W/notifdA.log"'
A kdeconnect-cli --ring -d "$LC" >/dev/null; sleep 1
check "find my phone: ring from KDE Connect" 'seen "PACKET kdeconnect.findmyphone.request"'
kdbus -o "$dev/sms" -m org.kde.kdeconnect.device.sms.requestAllConversations >/dev/null; sleep 2
check "SMS: conversations (Android format) on KDE Connect" 'kdbus -o "$dev" -m org.kde.kdeconnect.device.conversations.activeConversations | grep -q "Lunch tomorrow"'
A kdeconnect-cli --send-sms "test reply" --destination +15550100 -d "$LC" >/dev/null; sleep 1
check "SMS: send request from KDE Connect" 'seen "PACKET kdeconnect.sms.request .*test reply"'
A kdeconnect-cli --unpair -d "$LC" >/dev/null; sleep 1
check "unpair from KDE Connect" 'seen "EVENT Unpaired(id=$PC)"'
cmd "pair $PC" 1
kdbus -o "$dev" -m org.kde.kdeconnect.device.acceptPairing >/dev/null; sleep 1
check "pairing from the phone, accepted on KDE Connect" 'A kdeconnect-cli -l | grep -q "paired and reachable"'

echo "$PASS passed, $FAIL failed"
if [ -n "${KEEP:-}" ]; then
    echo "Left running in $W. Stop with: kill \$(cat $W/pids $W/pids-dbusA) \$(cat $W/pidA $W/pidB); rm -rf $W"
    exit "$FAIL"
fi
cmd quit 1
exec 3>&-
kill $(cat "$W/pids" "$W/pids-dbusA") 2>/dev/null
kill $(cat "$W/pidA" "$W/pidB") 2>/dev/null
sleep 1
rm -rf "$W"
exit "$FAIL"
