#!/usr/bin/env bash
# Fetch selected Google Android SDK packages, only inside this project.
set -euo pipefail
ROOT=$(cd "$(dirname "$0")/.." && pwd -P)
DEST="$ROOT/tooling/android-sdk"
CACHE="$ROOT/tooling/downloads"
mkdir -p "$DEST" "$CACHE"
download() {
  local archive="$1" sum="$2" dest="$3" index="$4"
  if [[ -f "$dest/$index" ]]; then return; fi
  local tmpdir
  tmpdir=$(mktemp -d "$CACHE/unzip.XXXXXX")
  if [[ ! -f "$CACHE/$archive" ]]; then
    curl --fail --location --retry 3 -o "$CACHE/$archive.part" "https://dl.google.com/android/repository/$archive"
    mv "$CACHE/$archive.part" "$CACHE/$archive"
  fi
  # Checksums from Google's HTTPS repository2-3.xml package metadata.
  (cd "$CACHE"; printf '%s  %s\n' "$sum" "$archive" | sha1sum -c)
  unzip -qq "$CACHE/$archive" -d "$tmpdir"
  local src
  src=$(find "$tmpdir" -mindepth 1 -maxdepth 1 -type d | head -1)
  [[ -n "$src" && -f "$src/$index" ]]
  mkdir -p "$(dirname "$dest")"
  mv "$src" "$dest"
  rmdir "$tmpdir"
}
download platform-37.0_r02.zip ed8ebf7f8822a4de5686d427f237d2fa30ff7410 "$DEST/platforms/android-37.0" android.jar &
p1=$!
download build-tools_r37_linux.zip 70954e99f4c3d9d46ee70fa32624672fe7cd6ebe "$DEST/build-tools/37.0.0" aapt2 &
p2=$!
download platform-tools_r37.0.4-linux.zip ea47cb02c83c6194957d618fe62c3d68bccd7f38 "$DEST/platform-tools" adb &
p3=$!
rc=0
wait "$p1" || rc=1; wait "$p2" || rc=1; wait "$p3" || rc=1
[[ $rc == 0 ]] || exit $rc
"$DEST/build-tools/37.0.0/aapt2" version
"$DEST/build-tools/37.0.0/apksigner" version
"$DEST/platform-tools/adb" version | head -2
