#!/usr/bin/env bash
set -euo pipefail

PROJECT_DIR="$(cd "$(dirname "$0")" && pwd)"

# Auto-detect Android SDK
SDK_DIR="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [ -z "$SDK_DIR" ]; then
  for candidate in \
    "$PROJECT_DIR/../android-sdk" \
    "$HOME/Library/Android/sdk" \
    "$HOME/Android/Sdk"; do
    if [ -d "$candidate" ]; then
      SDK_DIR="$candidate"
      break
    fi
  done
fi

if [ -z "$SDK_DIR" ] || [ ! -d "$SDK_DIR" ]; then
  echo "Error: Android SDK not found. Set ANDROID_HOME or ANDROID_SDK_ROOT." >&2
  exit 1
fi

# Pick newest installed build-tools & Android platform jar (API 28+)
BUILD_TOOLS="$(ls -d "$SDK_DIR"/build-tools/* 2>/dev/null | sort -V | tail -n 1)"
ANDROID_JAR="$SDK_DIR/platforms/android-28/android.jar"
if [ ! -f "$ANDROID_JAR" ]; then
  ANDROID_JAR="$(ls -d "$SDK_DIR"/platforms/android-*/android.jar 2>/dev/null | sort -V | tail -n 1)"
fi

if [ -z "$BUILD_TOOLS" ] || [ ! -f "$ANDROID_JAR" ]; then
  echo "Error: Missing Android build-tools or platform android.jar in $SDK_DIR" >&2
  exit 1
fi

if [ -z "${JAVA_HOME:-}" ] && [ -d "/opt/homebrew/opt/openjdk" ]; then
  JAVA_HOME="/opt/homebrew/opt/openjdk"
  export JAVA_HOME
fi
export PATH="${JAVA_HOME:+$JAVA_HOME/bin:}$BUILD_TOOLS:$PATH"

BUILD="$PROJECT_DIR/build"
rm -rf "$BUILD"
mkdir -p "$BUILD/res_compiled" "$BUILD/gen" "$BUILD/classes" "$BUILD/dex"

# 1. Compile resources with aapt2
aapt2 compile --dir "$PROJECT_DIR/res" -o "$BUILD/res_compiled/resources.zip"

# 2. Link resources and generate R.java + unsigned APK
aapt2 link \
  -o "$BUILD/unsigned.apk" \
  -I "$ANDROID_JAR" \
  --manifest "$PROJECT_DIR/AndroidManifest.xml" \
  --java "$BUILD/gen" \
  "$BUILD/res_compiled/resources.zip"

# 3. Compile Java sources targeting Java 8 bytecode for Android 8/9+ compatibility
javac \
  -source 8 -target 8 \
  -classpath "$ANDROID_JAR" \
  -d "$BUILD/classes" \
  $(find "$BUILD/gen" "$PROJECT_DIR/src" -name "*.java")

# 4. Dex with d8
d8 \
  --min-api 26 \
  --lib "$ANDROID_JAR" \
  --output "$BUILD/dex" \
  $(find "$BUILD/classes" -name "*.class")

# 5. Package classes.dex into APK
(cd "$BUILD/dex" && zip -q "$BUILD/unsigned.apk" classes.dex)

# 6. Zipalign
zipalign -f 4 "$BUILD/unsigned.apk" "$BUILD/aligned.apk"

# 7. Sign APK (generates local debug keystore if none provided)
KEYSTORE="${NUVIO_KEYSTORE:-$PROJECT_DIR/debug.keystore}"
if [ ! -f "$KEYSTORE" ]; then
  keytool -genkeypair -v \
    -keystore "$KEYSTORE" \
    -storepass android \
    -alias androiddebugkey \
    -keypass android \
    -keyalg RSA \
    -keysize 2048 \
    -validity 10000 \
    -dname "CN=NuvioAmbient,O=NuvioAmbient,C=US" >/dev/null 2>&1
fi

OUT_APK="$BUILD/nuvio-ambient.apk"
apksigner sign \
  --ks "$KEYSTORE" \
  --ks-pass pass:android \
  --key-pass pass:android \
  --ks-key-alias androiddebugkey \
  --out "$OUT_APK" \
  "$BUILD/aligned.apk"

apksigner verify "$OUT_APK"
ls -lh "$OUT_APK"
