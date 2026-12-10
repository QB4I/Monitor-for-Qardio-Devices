#!/bin/sh
set -eu
ROOT=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd -P)
EXPECTED_HOST=PUBLIC_BUILD_HOST
SCRATCH_ROOT=/tmp/qardio-private-build
MARKER_TEXT="qardiocore-compute-build-root-v1
host=PUBLIC_BUILD_HOST
path=/tmp/qardio-private-build"
[ "$(hostname -s)" = "$EXPECTED_HOST" ] || { echo "Wrong build host; refusing build" >&2; exit 1; }
case "$ROOT" in "$SCRATCH_ROOT"|"$SCRATCH_ROOT"/*) ;; *) echo "Build root is outside approved compute scratch; refusing build" >&2; exit 1 ;; esac
[ -f "$ROOT/.codex-compute-build-root" ] && [ "$(cat "$ROOT/.codex-compute-build-root")" = "$MARKER_TEXT" ] || { echo "Compute scratch marker missing or invalid; refusing build" >&2; exit 1; }
export TMPDIR="$ROOT/tmp"
export GRADLE_USER_HOME="$ROOT/cache/gradle"
export ANDROID_USER_HOME="$ROOT/cache/android"
export JAVA_HOME="$ROOT/tools/jdk-21.0.13+9"
export PATH="$JAVA_HOME/bin:$PATH"
export JAVA_TOOL_OPTIONS="-Djava.io.tmpdir=$ROOT/tmp -Xmx512m"
BT="$ROOT/tools/build-tools-35"
ANDROID_JAR="$ROOT/tools/platform/android-36/android.jar"
mkdir -p "$ROOT/build/classes" "$ROOT/build/dex" "$ROOT/cache/android" "$ROOT/cache/gradle" "$ROOT/artifacts"
find "$ROOT/build/classes" -type f -name "*.class" -delete
find "$ROOT/build/dex" -type f -name "*.dex" -delete
mkdir -p "$ROOT/build/generated"
"$BT/aapt" package -f -m -J "$ROOT/build/generated" -M "$ROOT/AndroidManifest.xml" -I "$ANDROID_JAR" -S "$ROOT/res"
find "$ROOT/src" "$ROOT/build/generated" -name '*.java' > "$ROOT/build/sources.txt"
javac -encoding UTF-8 -source 8 -target 8 -classpath "$ANDROID_JAR" -d "$ROOT/build/classes" @"$ROOT/build/sources.txt"
jar cf "$ROOT/build/classes.jar" -C "$ROOT/build/classes" .
"$BT/d8" --release --min-api 21 --lib "$ANDROID_JAR" --output "$ROOT/build/dex" "$ROOT/build/classes.jar"
FLEET_SEED=exclude
mkdir -p "$ROOT/build/package-assets"
find "$ROOT/build/package-assets" -type f -delete
for asset in "$ROOT/assets/"*; do
  [ -f "$asset" ] || continue
  cp "$asset" "$ROOT/build/package-assets/"
done
if [ "$FLEET_SEED" = exclude ]; then rm -f "$ROOT/build/package-assets/"fleet*.jsonl "$ROOT/build/package-assets/fleet-schema.sql"; fi
"$BT/aapt" package -f -M "$ROOT/AndroidManifest.xml" -I "$ANDROID_JAR" -A "$ROOT/build/package-assets" -S "$ROOT/res" -F "$ROOT/build/base.apk"
python3 "$ROOT/package_dex.py"
"$BT/zipalign" -f -p 4 "$ROOT/build/unsigned.apk" "$ROOT/build/aligned.apk"
"$BT/apksigner" sign --ks "$ROOT/signing/lab.p12" --ks-key-alias qardiocore-lab --ks-pass "file:$ROOT/signing/password.txt" --out "$ROOT/artifacts/QardioCore-Lab-0.0.0.1-alpha.apk" "$ROOT/build/aligned.apk"
"$BT/apksigner" verify --verbose --print-certs "$ROOT/artifacts/QardioCore-Lab-0.0.0.1-alpha.apk" > "$ROOT/artifacts/0.0.0.1-alpha-signature.txt"
"$BT/aapt" dump badging "$ROOT/artifacts/QardioCore-Lab-0.0.0.1-alpha.apk" > "$ROOT/artifacts/0.0.0.1-alpha-badging.txt"
sha256sum "$ROOT/artifacts/QardioCore-Lab-0.0.0.1-alpha.apk" > "$ROOT/artifacts/0.0.0.1-alpha-SHA256SUMS"
