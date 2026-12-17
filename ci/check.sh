#!/bin/bash
set -euo pipefail
pkg=io.woomi.vpn.personal
mkdir -p captures
adb install -r WOOMI-VPN-0.1.0.apk
adb shell wm size 1080x2340
adb shell wm density 420
adb shell cmd uimode night no
adb shell cmd locale set-app-locales "$pkg" --user 0 --locales ru-RU || true
adb shell settings put system font_scale 1
adb shell am start -W -n "$pkg/io.woomi.vpn.MainActivity"
sleep 6
capture() {
  adb shell pidof "$pkg" >/dev/null || { adb logcat -d -b crash | tail -65; exit 1; }
  adb exec-out screencap -p > "captures/$1.png"
}
capture 01-home
adb shell input tap 540 1930
sleep 2
capture 02-servers
adb shell input keyevent BACK
sleep 1
adb shell input tap 960 150
sleep 2
capture 03-settings
adb shell input keyevent BACK
sleep 1
adb shell cmd uimode night yes
sleep 5
capture 04-night
adb uninstall "$pkg"
adb install -r app/build/outputs/apk/personal/debug/*.apk
adb install -r app/build/outputs/apk/androidTest/personal/debug/*.apk
adb shell appops set "$pkg" ACTIVATE_VPN allow
adb shell pm grant "$pkg" android.permission.POST_NOTIFICATIONS
umask 077
private=$(mktemp)
wg genkey > "$private"
server=$(wg pubkey < "$private")
sudo ip link add dev woomi0 type wireguard
trap 'sudo ip link del woomi0; rm -f "$private"' EXIT
sudo ip addr add 10.77.66.1/24 dev woomi0
sudo wg set woomi0 listen-port 49983 private-key "$private"
rm -f "$private"
sudo ip link set woomi0 up
python3 -u ci/echo.py &
(
  for attempt in {1..60};do
    if pub=$(adb exec-out run-as "$pkg" cat files/client.pub 2>/dev/null) && [[ "$pub" =~ ^[A-Za-z0-9+/]{43}=$ ]]; then
      sudo wg set woomi0 peer "$pub" allowed-ips 10.77.66.2/32
      echo "Emulator public key installed"
      exit 0
    fi
    sleep 1
  done
) &
adb shell am instrument -w -e publicKey "$server" "$pkg.test/androidx.test.runner.AndroidJUnitRunner" | tee /tmp/instrument.log
sudo wg show woomi0 transfer | cut -f2-
adb logcat -d -b crash | tail -35
grep 'OK (1 test)' /tmp/instrument.log
