#!/usr/bin/env bash
# 直接用 Android SDK 命令行工具打包，不依赖 Gradle / Android Studio。
#   ANDROID_JAR   API 34 的 android.jar
#   BUILD_TOOLS   build-tools 目录（需含 aapt2 / d8 / zipalign / apksigner）
set -euo pipefail

ROOT=$(cd "$(dirname "$0")" && pwd)
ANDROID_JAR=${ANDROID_JAR:-/opt/android-sdk/android-34-ext12/android.jar}
BUILD_TOOLS=${BUILD_TOOLS:-/opt/android-sdk/android-14}

AAPT2=$BUILD_TOOLS/aapt2
D8=$BUILD_TOOLS/d8
ZIPALIGN=$BUILD_TOOLS/zipalign
APKSIGNER=$BUILD_TOOLS/apksigner

KS=$ROOT/keystore/release.jks
KS_PASS=ebook123456
KS_ALIAS=ebook
APK_NAME=${APK_NAME:-ebook-reader-1.0.apk}

# javac 需要 JDK 11/17：JDK 21+ 会写入 d8 尚不支持的 class 属性
JAVAC=${JAVAC:-}
if [ -z "$JAVAC" ]; then
  JAVAC=javac
  for c in \
    "$HOME/.local/share/mise/installs/java/17.0.21.1+2/bin/javac" \
    "$HOME/.local/share/mise/installs/java/11.0.33.1+1/bin/javac" \
    /usr/lib/jvm/java-17-openjdk-amd64/bin/javac \
    /usr/lib/jvm/java-11-openjdk-amd64/bin/javac \
    ${JAVA_HOME:+"$JAVA_HOME/bin/javac"}; do
    if [ -x "$c" ]; then JAVAC=$c; break; fi
  done
fi
echo "    javac: $JAVAC ($("$JAVAC" -version 2>&1))"

OUT=$ROOT/build
DIST=$ROOT/dist
rm -rf "$OUT"
mkdir -p "$OUT/gen" "$OUT/classes" "$OUT/dex" "$DIST"

echo "==> aapt2 compile"
"$AAPT2" compile --dir "$ROOT/res" -o "$OUT/res.zip"

echo "==> aapt2 link"
"$AAPT2" link \
  -o "$OUT/base.apk" \
  -I "$ANDROID_JAR" \
  --manifest "$ROOT/AndroidManifest.xml" \
  -R "$OUT/res.zip" \
  --java "$OUT/gen" \
  --auto-add-overlay

echo "==> javac"
"$JAVAC" --release 11 -encoding UTF-8 -nowarn \
  -classpath "$ANDROID_JAR" \
  -d "$OUT/classes" \
  $(find "$ROOT/src" "$OUT/gen" -name '*.java')

echo "==> d8"
"$D8" --release --min-api 23 --lib "$ANDROID_JAR" --output "$OUT/dex" \
  $(find "$OUT/classes" -name '*.class')

echo "==> package dex"
(cd "$OUT/dex" && zip -q "$OUT/base.apk" classes.dex)

echo "==> zipalign"
"$ZIPALIGN" -f -p 4 "$OUT/base.apk" "$OUT/aligned.apk"

echo "==> sign"
if [ ! -f "$KS" ]; then
  echo "   生成签名证书"
  mkdir -p "$(dirname "$KS")"
  keytool -genkeypair -keystore "$KS" -alias "$KS_ALIAS" \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -storepass "$KS_PASS" -keypass "$KS_PASS" \
    -dname "CN=Offline Ebook Reader, OU=Mobile, O=Personal, L=Beijing, ST=Beijing, C=CN" >/dev/null 2>&1
fi
"$APKSIGNER" sign --ks "$KS" --ks-key-alias "$KS_ALIAS" \
  --ks-pass "pass:$KS_PASS" --key-pass "pass:$KS_PASS" \
  --out "$DIST/$APK_NAME" "$OUT/aligned.apk"

echo "==> 完成: $DIST/$APK_NAME"
"$BUILD_TOOLS/aapt2" dump badging "$DIST/$APK_NAME" | head -3
