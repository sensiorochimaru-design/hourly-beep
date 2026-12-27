#!/usr/bin/env bash
# Build Hourly Beep debug APK without Gradle.
# Needs: JDK 17, Android SDK platform 34 + build-tools 34.0.0, kotlinc 1.9.x
set -euo pipefail
cd "$(dirname "$0")"

ANDROID_SDK="${ANDROID_SDK:-$HOME/workspace/android-sdk}"
KOTLINC="${KOTLINC:-$HOME/workspace/kotlinc/bin/kotlinc}"
PLATFORM="$ANDROID_SDK/platforms/android-34/android.jar"
BT="$ANDROID_SDK/build-tools/34.0.0"
SRC=app/src/main
OUT=build
rm -rf "$OUT" && mkdir -p "$OUT/classes" "$OUT/dex" "$OUT/res"

echo "== aapt2 compile resources =="
"$BT/aapt2" compile --dir "$SRC/res" -o "$OUT/res/compiled.zip"

echo "== aapt2 link =="
"$BT/aapt2" link \
  -o "$OUT/unsigned.apk" \
  -I "$PLATFORM" \
  --manifest "$SRC/AndroidManifest.xml" \
  --min-sdk-version 26 \
  --target-sdk-version 34 \
  --version-code 9 \
  --version-name 1.8 \
  -A "$SRC/assets" \
  "$OUT/res/compiled.zip"

echo "== kotlinc =="
# shellcheck disable=SC2046
"$KOTLINC" -classpath "$PLATFORM" -d "$OUT/classes" \
  $(find "$SRC/java" -name '*.kt')

echo "== d8 dex =="
# Include kotlin-stdlib so the app runs standalone
KOTLIN_LIB="$(dirname "$KOTLINC")/../lib/kotlin-stdlib.jar"
"$BT/d8" --lib "$PLATFORM" --min-api 26 --output "$OUT/dex" \
  $(find "$OUT/classes" -name '*.class') "$KOTLIN_LIB"

echo "== package dex into apk =="
cp "$OUT/unsigned.apk" "$OUT/with-dex.apk"
(cd "$OUT/dex" && zip -q ../with-dex.apk classes.dex)

echo "== zipalign =="
"$BT/zipalign" -f 4 "$OUT/with-dex.apk" "$OUT/aligned.apk"

echo "== sign (debug key) =="
if [ ! -f debug.keystore ]; then
  keytool -genkeypair -keystore debug.keystore -storepass android \
    -alias androiddebugkey -keypass android -keyalg RSA -keysize 2048 \
    -validity 10000 -dname "CN=Android Debug,O=Android,C=US"
fi
"$BT/apksigner" sign --ks debug.keystore --ks-pass pass:android \
  --key-pass pass:android --out hourly-beep.apk "$OUT/aligned.apk"

echo "== verify =="
"$BT/apksigner" verify --verbose hourly-beep.apk | head -5
"$BT/aapt2" dump badging hourly-beep.apk | head -8
ls -lh hourly-beep.apk
echo "DONE: hourly-beep.apk"
