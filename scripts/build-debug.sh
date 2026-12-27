#!/usr/bin/env bash
# Build a self-contained pure-Java Android APK with official CLI tools.
set -euo pipefail
export LC_ALL=C.UTF-8
ROOT=$(cd "$(dirname "$0")/.." && pwd -P)
SDK="${ANDROID_SDK_ROOT:-$ROOT/tooling/android-sdk}"
BUILD_TOOLS="${BUILD_TOOLS:-$SDK/build-tools/37.0.0}"
ANDROID_JAR="$SDK/platforms/android-37.0/android.jar"
SOURCE="${APP_DIR:-$ROOT/app}/src/main"
OUT="${OUT_DIR:-$ROOT/build/1.0.0}"
for f in "$BUILD_TOOLS/aapt2" "$BUILD_TOOLS/zipalign" "$BUILD_TOOLS/apksigner" "$BUILD_TOOLS/lib/d8.jar" "$ANDROID_JAR"; do
  test -e "$f" || { echo "Not available: $f. Run scripts/bootstrap-android.sh first." >&2; exit 2; }
done
mkdir -p "$OUT"
WORK=$(mktemp -d "$OUT/work.XXXXXX")
cleanup() { if [[ "$WORK" == "$OUT"/work.* ]]; then rm -rf -- "$WORK"; fi; }
trap cleanup EXIT
mkdir -p "$WORK"/{classes,dex,gen}
AAPT_FLAGS=()
if [[ -d "$SOURCE/res" ]] && find "$SOURCE/res" -type f -print -quit | grep -q .; then
  "$BUILD_TOOLS/aapt2" compile --dir "$SOURCE/res" -o "$WORK/resources.zip"
  AAPT_FLAGS+=("$WORK/resources.zip")
fi
if [[ -d "$SOURCE/assets" ]]; then AAPT_FLAGS+=(-A "$SOURCE/assets"); fi
"$BUILD_TOOLS/aapt2" link -o "$WORK/base.apk" -I "$ANDROID_JAR" \
    --manifest "$SOURCE/AndroidManifest.xml" --min-sdk-version "${MIN_SDK:-36}" --target-sdk-version "${TARGET_SDK:-37}" \
    --version-code "${VERSION_CODE:-100}" --version-name "${VERSION_NAME:-1.0.0}" \
    --java "$WORK/gen" --auto-add-overlay "${AAPT_FLAGS[@]}"
mapfile -d '' SOURCES < <(find "$SOURCE/java" "$WORK/gen" -type f -name '*.java' -print0)
if [[ "${#SOURCES[@]}" -eq 0 ]]; then echo 'No Java sources.' >&2; exit 3; fi
# Compile against Android's own API stubs rather than host-JDK classes.
java -m jdk.compiler/com.sun.tools.javac.Main -source 8 -target 8 -Xlint:-options -encoding UTF-8 \
    -bootclasspath "$BUILD_TOOLS/core-lambda-stubs.jar:$ANDROID_JAR" -d "$WORK/classes" "${SOURCES[@]}"
java -m jdk.jartool/sun.tools.jar.Main --create --file "$WORK/classes.jar" -C "$WORK/classes" .
java -cp "$BUILD_TOOLS/lib/d8.jar" com.android.tools.r8.D8 --min-api "${MIN_SDK:-36}" --lib "$ANDROID_JAR" \
    --output "$WORK/dex" "$WORK/classes.jar"
(cd "$WORK/dex"; zip -q -0 "$WORK/base.apk" classes*.dex)
"$BUILD_TOOLS/zipalign" -f -p 4 "$WORK/base.apk" "$WORK/aligned.apk"
# This key is for private test builds only: never ship or commit it. For
# reproducible signed builds across machines, supply your own keystore path.
KEY_DIR="$ROOT/tooling/private"
KEYSTORE="${KEYSTORE:-${DEBUG_KEYSTORE:-$KEY_DIR/debug.keystore}}"
KEY_ALIAS="${KEY_ALIAS:-androiddebugkey}"
KEY_PASS="${KEY_PASS:-android}"
if [[ ! -f "$KEYSTORE" ]]; then
  (umask 077; mkdir -p "$(dirname "$KEYSTORE")"; keytool -genkeypair -keystore "$KEYSTORE" \
     -alias androiddebugkey -storetype PKCS12 -storepass android -keypass android -keyalg RSA \
     -keysize 3072 -validity 3650 -dname 'CN=Local Debug, O=Test, C=CN' >/dev/null)
fi
APK="$OUT/${APK_NAME:-ujing-shower-1.0.0.apk}"
"$BUILD_TOOLS/apksigner" sign --ks "$KEYSTORE" --ks-key-alias "$KEY_ALIAS" \
    --ks-pass "pass:$KEY_PASS" --key-pass "pass:$KEY_PASS" --out "$WORK/signed.apk" "$WORK/aligned.apk"
"$BUILD_TOOLS/apksigner" verify --verbose --print-certs "$WORK/signed.apk" > "$WORK/verify.txt"
"$BUILD_TOOLS/zipalign" -c -p 4 "$WORK/signed.apk"
"$BUILD_TOOLS/aapt2" dump badging "$WORK/signed.apk" > "$WORK/badging.txt"
mv -f "$WORK/signed.apk" "$APK"
mv -f "$WORK/verify.txt" "$OUT/verify.txt"
mv -f "$WORK/badging.txt" "$OUT/badging.txt"
(cd "$OUT"; sha256sum "$(basename "$APK")" | tee SHA256SUMS)
grep -E '^package:|^minSdkVersion:|^sdkVersion:|^targetSdkVersion:|^launchable-activity:' "$OUT/badging.txt"
