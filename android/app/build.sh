#!/bin/bash
set -euo pipefail
root=$(cd "$(dirname "$0")" && pwd)
sdk=${SB_BUILD_TOOLS:-${ANDROID_SDK_ROOT:?}/build-tools/35.0.1}
platform=${SB_PLATFORM:-${ANDROID_SDK_ROOT:?}/platforms/android-35/android.jar}
out=${SB_OUT:-"$root/out"}
mkdir -p "$out"
out=$(cd "$out" && pwd)
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
cd "$tmp"
mkdir classes dex
java -jar "${ECJ_JAR:?absolute path to ECJ jar}" -proc:none -nowarn -1.8 -bootclasspath "$platform" -cp "$sdk/core-lambda-stubs.jar" -d classes "$root"/src/*.java
python3 - <<'PY'
from zipfile import ZipFile
from pathlib import Path
with ZipFile('classes.jar','w') as z:
 for p in Path('classes').rglob('*.class'):z.write(p,p.relative_to('classes'))
PY
"$sdk/d8" --min-api 23 --lib "$platform" --output dex classes.jar
"$sdk/aapt" package -f -M "$root/AndroidManifest.xml" -I "$platform" -S "$root/../heart-icon/res" -S "$root/../momo-dialer-assets/res" -F unsigned.apk
python3 - <<'PY'
from zipfile import ZipFile
with ZipFile('unsigned.apk','a') as a:a.write('dex/classes.dex','classes.dex')
PY
"$sdk/zipalign" -f 4 unsigned.apk aligned.apk
"$sdk/zipalign" -c 4 aligned.apk
cp aligned.apk "$out/aligned.apk"
if [[ ${1:-} == --sign ]]; then
 "$sdk/apksigner" sign --ks "${SB_KEYSTORE:?}" --ks-key-alias "${SB_ALIAS:?}" --out signed.apk aligned.apk
 "$sdk/apksigner" verify --print-certs signed.apk >cert.txt
 case "$("$sdk/aapt" dump badging signed.apk | sed -n "1p" | cut -d"'" -f2)" in
  com.sweetbook.bubbles) fingerprint=dd3139b2f431c65bf377389b77ed75e483e9698dc8edc718b5576f56512e8a3c;;
  com.sweetbook.online|com.sweetbook.messenger) fingerprint=b7adba01b2716482edfdb5dcaa8ccdd9102d2c01d6d59394c7ec774d2a8b3501;;
  *) exit 1;;
 esac
 grep -Fix "Signer #1 certificate SHA-256 digest: $fingerprint" cert.txt
 cp signed.apk "$out/signed.apk"
fi
