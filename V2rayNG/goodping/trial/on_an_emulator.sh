#!/bin/bash
# Starts an emulator with the given Android, and has use_the_app.py use the apps on it, one after the other.
#
#   on_an_emulator.sh APKS NEWER_APKS XRAY API_LEVEL BRAND...
#
# In the folders APKS and NEWER_APKS are BRAND-test.apk.
set -o errexit
set -o nounset
set -o pipefail
here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
apks="$(realpath "$1")" newer="$(realpath "$2")" xray="$(realpath "$3")" level="$4"
shift 4
chmod 755 "$xray"
pictures="$PWD/pictures"

echo 'KERNEL=="kvm", GROUP="kvm", MODE="0666", OPTIONS+="static_node=kvm"' | sudo tee /etc/udev/rules.d/99-kvm4all.rules > /dev/null
sudo udevadm control --reload-rules
sudo udevadm trigger --name-match=kvm

export ANDROID_AVD_HOME="$HOME/.android/avd"
mkdir -p "$ANDROID_AVD_HOME"
tools="$ANDROID_HOME/cmdline-tools/latest/bin"
image="system-images;android-$level;google_apis;x86_64"
yes 2> /dev/null | "$tools/sdkmanager" --install emulator "$image" > /dev/null || true
echo no | "$tools/avdmanager" create avd -n "trial$level" -k "$image" -d pixel_5 --force > /dev/null
sed -i '/^disk.dataPartition.size/d' "$ANDROID_AVD_HOME/trial$level.avd/config.ini"
echo 'disk.dataPartition.size=4G' >> "$ANDROID_AVD_HOME/trial$level.avd/config.ini"
nohup "$ANDROID_HOME/emulator/emulator" -avd "trial$level" -no-window -no-audio -no-boot-anim -no-snapshot \
  -gpu swiftshader_indirect -memory 3072 > "emulator$level.log" 2>&1 &
emulator=$!
stop() {
  adb emu kill > /dev/null 2>&1 || true
  sleep 5
  kill -9 "$emulator" 2> /dev/null || true
}
trap stop EXIT
sleep 10
kill -0 "$emulator" || { tail -n 50 "emulator$level.log"; exit 1; }
timeout 300 adb wait-for-device shell 'while [ "$(getprop sys.boot_completed)" != 1 ]; do sleep 2; done' \
  || { tail -n 50 "emulator$level.log"; exit 1; }

failed=
for brand in "$@"; do
  echo "---------- $brand ----------"
  cd "$(mktemp -d)"
  python3 -u "$here/use_the_app.py" "$brand" "$apks/$brand-test.apk" "$newer/$brand-test.apk" "$xray" "$pictures" || failed="$failed $brand"
done
[ -z "$failed" ] || { echo "failed:$failed"; exit 1; }
