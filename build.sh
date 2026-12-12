#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"
SDK="${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}"
BT="$SDK/build-tools/37.0.0"
JAR="$SDK/platforms/android-37/android.jar"
SRC="$ROOT/src"
STUBS="$ROOT/xposed-stubs"
ASSETS="$ROOT/assets"
OUT="$ROOT/build"
KEYSTORE="${KEYSTORE:-$HOME/.android/debug.keystore}"
APK="$ROOT/TransparentRecentsScrim.apk"

rm -rf "$OUT"
mkdir -p "$OUT/classes" "$OUT/dex"

find "$SRC" "$STUBS" -name '*.java' > "$OUT/sources.txt"
javac -source 8 -target 8 -Xlint:-options \
  -classpath "$JAR" \
  -d "$OUT/classes" \
  @"$OUT/sources.txt"

find "$OUT/classes/com/custom" -name '*.class' > "$OUT/classes.txt"
"$BT/d8" --lib "$JAR" --min-api 31 --output "$OUT/dex" @"$OUT/classes.txt"

"$BT/aapt2" link \
  -o "$OUT/unsigned.apk" \
  -I "$JAR" \
  --manifest "$ROOT/AndroidManifest.xml" \
  -A "$ASSETS" \
  --min-sdk-version 31 \
  --target-sdk-version 36 \
  --version-code 3 \
  --version-name 1.2

python3 - "$OUT/unsigned.apk" "$OUT/dex/classes.dex" <<'PY'
import sys, zipfile
apk, dex = sys.argv[1], sys.argv[2]
with zipfile.ZipFile(apk, "a", zipfile.ZIP_DEFLATED) as z:
    z.write(dex, "classes.dex")
PY

"$BT/zipalign" -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"

"$BT/apksigner" sign --ks "$KEYSTORE" --ks-key-alias androiddebugkey \
  --ks-pass pass:android --key-pass pass:android \
  --out "$APK" "$OUT/aligned.apk"
"$BT/apksigner" verify --print-certs "$APK"
echo "Built: $APK"
