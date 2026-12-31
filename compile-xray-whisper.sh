#!/bin/bash
# Builds V2rayNG/app/libs/libv2ray.aar as AndroidLibXrayLite does, from the same Xray commit plus
# the Whisper and Echo masks in the folder xray-whisper. The aar that AndroidLibXrayLite
# releases has stock Xray, which cannot connect to a Whisper server.
#
#   compile-xray-whisper.sh prepare   get, patch and test Xray; needs git and Go
#   compile-xray-whisper.sh server    the same, then build/xray-whisper/xray: a server for
#                                     WhisperOnDeviceTest, for linux/amd64
#   compile-xray-whisper.sh           the same, then the aar; also needs the Android SDK and NDK
#                                     (ANDROID_HOME, ANDROID_NDK_HOME)
set -o errexit
set -o pipefail
set -o nounset

root="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
work="$root/build/xray-whisper"
lib="$work/lib"
xray="$work/Xray-core"
mask="$root/xray-whisper"

mkdir -p "$work"

# The patch is made for one Xray commit, which has to be the library's.
xray_commit="$(sed -n 's/^commit=//p' "$mask/build.sh")"
xray_ref="$(sed -n 's/^ref=//p' "$mask/build.sh")"
if ! grep -Eq "github.com/xtls/xray-core v[^ ]*-$xray_commit\$" "$root/AndroidLibXrayLite/go.mod"; then
  echo "AndroidLibXrayLite uses another Xray than $xray_commit, which the Whisper patch is for:" >&2
  grep "github.com/xtls/xray-core" "$root/AndroidLibXrayLite/go.mod" >&2
  exit 1
fi
if [[ ! -d "$xray" ]]; then
  git -c advice.detachedHead=false clone -q --depth 1 --branch "$xray_ref" https://github.com/XTLS/Xray-core "$xray"
fi
if [[ "$(git -C "$xray" rev-parse HEAD)" != "$xray_commit"* ]]; then
  echo "$xray is not at $xray_commit ($xray_ref)" >&2
  exit 1
fi
git -C "$xray" checkout -q -- .
rm -rf "$xray/common/whisper" "$xray/transport/internet/finalmask/whisper"
cp -r "$mask/whisper" "$xray/common/whisper"
cp -r "$mask/mask" "$xray/transport/internet/finalmask/whisper"
git -C "$xray" apply "$mask/xray.patch"
# VLESS through Whisper, client and server. The tunnel itself is tested where it is kept.
(cd "$xray" && go test -count=1 ./transport/internet/finalmask/whisper ./infra/conf)

# A copy of the library, so that the folder stays as it is.
rm -rf "$lib"
cp -r "$root/AndroidLibXrayLite" "$lib"
rm -f "$lib/.git"
cd "$lib"
go mod edit -replace "github.com/xtls/xray-core=$xray"
go vet .
if [[ "${1:-}" == prepare ]]; then
  exit
fi
if [[ "${1:-}" == server ]]; then
  (cd "$xray" && GOOS=linux GOARCH=amd64 CGO_ENABLED=0 go build -trimpath -ldflags="-s -w" -o "$work/xray" ./main)
  exit
fi

bash gen_assets.sh download
cp data/*.dat assets/
bin="$work/bin"
mkdir -p "$bin"
mobile="$(go list -m -f '{{.Version}}' golang.org/x/mobile)"
GOBIN="$bin" go install "golang.org/x/mobile/cmd/gomobile@$mobile" "golang.org/x/mobile/cmd/gobind@$mobile"
export PATH="$bin:$PATH"
gomobile init
go mod tidy
# As AndroidLibXrayLite builds it; the build name shows in the app's "about".
gomobile bind -v -androidapi 24 -trimpath \
  -ldflags="-X github.com/xtls/xray-core/core.build=whisper-${xray_commit:0:7} -s -w -buildid= -checklinkname=0" ./
mkdir -p "$root/V2rayNG/app/libs"
cp libv2ray.aar "$root/V2rayNG/app/libs/libv2ray.aar"
echo "$root/V2rayNG/app/libs/libv2ray.aar"
