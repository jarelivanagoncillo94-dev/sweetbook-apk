#!/usr/bin/env bash
set -eu
cd "$(dirname "$0")"
dest=${SB_OUT:-$PWD/out}
mkdir -p "$dest"
dest=$(cd "$dest" && pwd)
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
# One manifest, one Java tree, one versionName. Existing version codes are offset
# from the Bubbles release counter to preserve each package's prior sequence.
variant(){
 local name=$1 offset label icons icon
 case "$name" in
 online) offset=13; label=Sweetbook; icons=heart-icon; icon=@mipmap/sweetbook;;
 messenger) offset=3; label="Momo Messenger"; icons=messenger-icon; icon=@drawable/sweetbook;;
 bubbles) offset=0; label="Sweetbook Bubbles"; icons=heart-icon; icon=@mipmap/sweetbook;;
 *) exit 2;;
 esac
 local path="$tmp/$name"
 mkdir -p "$path/app/src"
 cp -r "$icons" "$path/heart-icon"
 cp -r momo-dialer-assets "$path/"
 cp app/build.sh "$path/app/"
 for f in app/src/*.java;do
  sed "1s/^package com.sweetbook.bubbles;/package com.sweetbook.$name;/" "$f" >"$path/$f"
 done
 python3 - "$path" "$name" "$offset" "$label" "$icon" <<'PY'
import sys,re
from pathlib import Path
path,name,offset,label,icon=sys.argv[1:]
s=Path('app/AndroidManifest.xml').read_text()
s=s.replace('package="com.sweetbook.bubbles"',f'package="com.sweetbook.{name}"').replace('Sweetbook Bubbles',label).replace('@mipmap/sweetbook',icon)
s=re.sub(r'versionCode="(\d+)"',lambda m:f'versionCode="{int(m[1])+int(offset)}"',s)
if name=='messenger':
 s=re.sub(r'<activity android:name=".ProfileLink".*?</activity>', '', s, flags=re.S)
Path(path,'app/AndroidManifest.xml').write_text(s)
PY
 SB_OUT="$dest/$name" bash "$path/app/build.sh" "${2:-}"
}
if [[ ${1:-all} == all ]];then
 if [[ $# -gt 1 ]];then echo "Sign one package at a time with its matching identity." >&2;exit 2;fi
 for v in online messenger bubbles;do variant "$v";done
 (cd .. && python3 tests/unified-android.py "$dest")
else
 variant "$1" "${2:-}"
fi
