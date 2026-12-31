#!/bin/bash
# Runs WhisperOnDeviceTest on the one device that adb sees: an emulator that lets adb be root.
# $1 is the server that "compile-xray-whisper.sh server" builds. It runs on the device too, as root,
# and gets every page from a web server on this machine.
set -o errexit
set -o nounset
set -o pipefail
server="$(realpath "$1")"
root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
work="$(mktemp -d)"

mkdir "$work/www"
echo ok > "$work/www/ok"
head -c 20000000 /dev/urandom > "$work/www/big"
sha="$(sha256sum "$work/www/big" | cut -d' ' -f1)"
python3 -m http.server 18080 --bind 127.0.0.1 --directory "$work/www" > "$work/http.log" 2>&1 &
web=$!
trap 'kill "$web"' EXIT

inbound() {
  echo "{\"listen\":\"0.0.0.0\",\"port\":$1,\"protocol\":\"vless\",\"settings\":{\"clients\":[{\"id\":\"01234567-89ab-cdef-0123-456789abcdef\"}],\"decryption\":\"none\"},\"streamSettings\":{\"network\":\"raw\",\"finalmask\":{\"tcp\":[{\"type\":\"$2\"}]}}}"
}
cat > "$work/server.json" << JSON
{"log":{"loglevel":"info"},"inbounds":[$(inbound 53 echo),$(inbound 20053 whisper)],
 "outbounds":[{"protocol":"freedom","settings":{"redirect":"10.0.2.2:18080","finalRules":[{"action":"allow","ip":["10.0.2.2"]}]}}]}
JSON

adb root
sleep 3
adb wait-for-device
adb push "$server" /data/local/tmp/xray
adb push "$work/server.json" /data/local/tmp/server.json
adb shell "chmod 755 /data/local/tmp/xray"
adb shell "cd /data/local/tmp && (nohup ./xray run -c server.json > server.log 2>&1 &)"
sleep 3
adb shell "pidof xray" || { adb shell "cat /data/local/tmp/server.log"; exit 1; }
adb shell "cat /data/local/tmp/server.log; cat /proc/sys/net/ipv4/ping_group_range; cat /proc/sys/net/ipv4/icmp_echo_ignore_all; getenforce; uname -r"

cd "$root/V2rayNG"
result=0
./gradlew :app:connectedPlaystoreDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=com.v2ray.ang.core.WhisperOnDeviceTest \
  -Pandroid.testInstrumentationRunnerArguments.whisperFileSha256="$sha" || result=$?
adb shell "tail -n 30 /data/local/tmp/server.log"
adb logcat -d | grep -iE "avc:.*(icmp|v2ray)|GoLog|TestRunner" | tail -n 60 || true
cat "$work/http.log"
grep -h -A 6 '<failure' app/build/outputs/androidTest-results/connected/debug/flavors/playstore/*.xml || true
# Skipped tests are not passed ones.
passed="$(cat app/build/outputs/androidTest-results/connected/debug/flavors/playstore/*.xml | grep -o 'tests="[0-9]*" failures="[0-9]*" errors="[0-9]*" skipped="[0-9]*"' | head -n 1)"
echo "$passed"
[[ $result == 0 && "$passed" == 'tests="2" failures="0" errors="0" skipped="0"' ]]
