#!/bin/bash
# Capture the installed, signed APK without any profile or traffic on screen.
set -euo pipefail
pkg=io.woomi.vpn.alive205
mkdir -p captures
adb install -r WOOMI-VPN-2.0.5.apk
adb shell wm size 1080x2340
adb shell wm density 420
adb shell cmd uimode night no
adb shell cmd locale set-app-locales "$pkg" --user 0 --locales ru-RU || true
adb shell settings put system font_scale 1
sleep 5
focus(){
  adb shell dumpsys window | grep -m1 'mCurrentFocus=' || true
}
ready(){
  local top
  for i in {1..10}; do
    top=$(focus)
    echo "$top"
    if [[ "$top" == *"Not Responding"*launcher* || "$top" == *"Not Responding"*Launcher* ]]; then
      adb shell am force-stop com.google.android.apps.nexuslauncher
      adb shell am force-stop com.android.launcher3
      sleep 2
      adb shell am start -W -n "$pkg/io.woomi.vpn.MainActivity"
    elif [[ "$top" == *"$pkg/io.woomi.vpn.MainActivity"* ]]; then
      return 0
    elif [[ -z "$top" ]]; then
      if adb shell dumpsys activity activities | grep -E 'mResumedActivity|topResumedActivity' | grep -F "$pkg/" >/dev/null; then return 0; fi
    fi
    sleep 1
  done
  adb logcat -d -b crash | tail -35
  exit 1
}
capture(){
  adb shell pidof "$pkg" >/dev/null || { adb logcat -d -b crash | tail -45; exit 1; }
  ready
  adb exec-out screencap -p > "captures/$1.png"
}
adb shell am start -W -n "$pkg/io.woomi.vpn.MainActivity"
sleep 8
for pass in {1..8}; do
  capture 00-welcome
  if (( $(stat -c%s captures/00-welcome.png) > 100000 )); then break; fi
  sleep 2
done
test "$(stat -c%s captures/00-welcome.png)" -gt 100000
# Use accessibility labels so a new layout cannot silently skip the tested screen.
touch_label(){
  for attempt in {1..4}; do
    adb shell uiautomator dump /sdcard/woomi-ui.xml >/dev/null || true
    if coords=$(adb exec-out cat /sdcard/woomi-ui.xml | python3 ci/label.py "$@"); then
      adb shell input tap $coords
      return 0
    fi
    sleep 1
  done
  return 1
}
touch_label 'Продолжить без почты' 'Continue without email'
sleep 5
capture 01-home
touch_label 'Подключить' 'Connect'
sleep 1
capture 02-servers
touch_label 'Добавить' 'Add'
sleep 2
capture 02-import
adb shell uiautomator dump /sdcard/woomi-ui.xml >/dev/null
adb exec-out cat /sdcard/woomi-ui.xml | python3 ci/label.py 'Импорт' 'Import'
adb shell input keyevent BACK
sleep 1
adb shell input keyevent BACK
sleep 3
touch_label 'Настройки' 'Settings'
sleep 3
capture 03-settings
adb shell input keyevent BACK
sleep 2
adb shell cmd uimode night yes
sleep 6
capture 04-night
adb shell input tap 498 814
sleep 0.2
capture 05-idle
touch_label 'Статистика' 'Statistics'
sleep 3
capture 06-statistics
adb shell input keyevent BACK
sleep 2
touch_label 'Профиль' 'Profile'
sleep 5
capture 07-id
adb uninstall "$pkg"
adb shell wm size 720x1560
adb shell wm density 280
adb install -r app/build/outputs/apk/personal/debug/*.apk
adb install -r app/build/outputs/apk/androidTest/personal/debug/*.apk
adb shell appops set "$pkg" ACTIVATE_VPN allow
adb shell pm grant "$pkg" android.permission.POST_NOTIFICATIONS
# Check the virtual radio before starting a real WireGuard handshake. Newer
# emulator Wi-Fi can lack a route to the special host address (10.0.2.2).
python3 -u ci/radio.py
timeout 115 adb shell am instrument -w -e class io.woomi.vpn.SwipeTest "$pkg.test/androidx.test.runner.AndroidJUnitRunner" | tee /tmp/swipe.log
grep 'OK (1 test)' /tmp/swipe.log
umask 077
echo "Create isolated WireGuard device"
sudo ip link add dev woomi0 type wireguard
trap 'kill "${echopid:-}" "${peerpid:-}" "${outagepid:-}" 2>/dev/null || true; sudo ip link del woomi0' EXIT
sudo ip addr add 10.77.66.1/24 dev woomi0
sudo sh -c 'wg genkey | wg set woomi0 listen-port 49983 private-key /dev/stdin'
server=$(sudo wg show woomi0 public-key)
echo "Ephemeral test peer ready"
sudo ip link set woomi0 up
python3 -u ci/echo.py &
echopid=$!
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
peerpid=$!
# Only the temporary peer can use NAT. No public VPN directory is contacted.
uplink=$(ip -4 route show default | awk 'NR==1{print $5}')
sudo sysctl -w net.ipv4.ip_forward=1
sudo iptables -t nat -A POSTROUTING -s 10.77.66.2/32 -o "$uplink" -j MASQUERADE
sudo iptables -I FORWARD -i woomi0 -s 10.77.66.2/32 -o "$uplink" -j ACCEPT
sudo iptables -I FORWARD -o woomi0 -d 10.77.66.2/32 -m conntrack --ctstate RELATED,ESTABLISHED -j ACCEPT
sudo dnsmasq --conf-file=/dev/null --bind-interfaces --listen-address=10.77.66.1 --except-interface=lo --pid-file=/tmp/woomi-dns.pid
# Fail the internet check while the controlled peer is still alive.
(
  marker(){ adb exec-out run-as "$pkg" cat files/test-outage 2>/dev/null | grep -q '^block$'; }
  for attempt in {1..135}; do
    if marker; then
      # The marker is created only after the emulator verified its full tunnel.
      sleep 1
      adb exec-out screencap -p > captures/08-verified.png
      rule=(-i woomi0 -s 10.77.66.2/32 -j REJECT)
      sudo iptables -I FORWARD "${rule[@]}"
      echo "Blocked the test peer uplink"
      for i in {1..72}; do marker || break; sleep 1; done
      sudo iptables -D FORWARD "${rule[@]}"
      echo "Restored the test peer uplink"
      exit 0
    fi
    sleep 1
  done
  exit 1
) &
outagepid=$!
timeout 275 adb shell am instrument -w -e outage yes -e full yes -e class io.woomi.vpn.LocalTest#kernelPeerEcho -e publicKey "$server" "$pkg.test/androidx.test.runner.AndroidJUnitRunner" | tee /tmp/instrument.log
sudo wg show woomi0 transfer | cut -f2-
adb logcat -d -b crash | tail -35
# Keep the UI evidence even if an external probe later failed. The assertions
# below are still mandatory for release.
# Reopen the app with the real test sessions saved by Control. No sample traffic.
adb shell am start -W -n "$pkg/io.woomi.vpn.MainActivity"
sleep 5
touch_label 'Статистика' 'Statistics'
sleep 3
capture 09-traffic
adb shell input swipe 165 502 605 502 720
sleep 1
capture 10-interval
grep 'OK (1 test)' /tmp/instrument.log
wait "$outagepid"
