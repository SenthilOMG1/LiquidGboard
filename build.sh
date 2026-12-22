#!/usr/bin/env bash
# LiquidGboard: build the keyboard from YOUR OWN copy of Gboard 18.4.1.985164140.
#
#   ./build.sh <gboard.apkm | split-apk-folder | merged.apk> [--package com.liquidgboard.keyboard] [--extra-libs DIR]
#
# Input: the full APKMirror bundle (.apkm) is best: it includes the dictation split Rambler needs.
#        A folder of split APKs (base + splits) or an already merged APK also work.
# Needs: java 17+, apktool 2.9+ (on PATH or APKTOOL_JAR), python3, an Android SDK (ANDROID_HOME)
#        with platforms/android-36 and build-tools 35+, and APKEditor (APKEDITOR_JAR) for bundles.
# Signing: keystore/liquidgboard.jks is created on first run (you choose the password; keep it,
#          updates must be signed with the same key). LIQUIDGBOARD_KS_PASS skips the prompts.
set -euo pipefail

IN="${1:?usage: ./build.sh <gboard.apkm | split folder | merged.apk> [patcher options]}"; shift || true
ROOT="$(cd "$(dirname "$0")" && pwd)"
[ -e "$IN" ] || { echo "no such file or folder: $IN"; exit 1; }
OUT="$ROOT/out"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/android-sdk}}"
BT="$(ls -d "$SDK"/build-tools/* 2>/dev/null | sort -V | tail -1 || true)"
ANDROID_JAR="$SDK/platforms/android-36/android.jar"
AAPT2="${AAPT2:-$BT/aapt2}"
APKTOOL=(apktool); [ -n "${APKTOOL_JAR:-}" ] && APKTOOL=(java -jar "$APKTOOL_JAR")
# build-tools ship d8/apksigner as shell scripts: run them through bash so they work without +x (Termux)
tool() { if head -c2 "$1" 2>/dev/null | grep -q '#!'; then echo bash "$1"; else echo "$1"; fi; }
read -r -a D8 <<<"$(tool "$BT/d8")"
read -r -a APKSIGNER <<<"$(tool "$BT/apksigner")"

[ -n "$BT" ] || { echo "no Android build-tools under $SDK"; exit 1; }
[ -f "$ANDROID_JAR" ] || { echo "missing $ANDROID_JAR (install platform 36)"; exit 1; }
# a private folder per run: never touches your input, and two builds can't clash
mkdir -p "$ROOT/work" "$OUT"
WORK="$(mktemp -d "$ROOT/work/build.XXXXXX")"
trap 'rc=$?; if [ $rc -eq 0 ]; then rm -rf "$WORK"; else echo "failed: logs kept in $WORK"; fi' EXIT

echo "== 1/7 input"
if [ -d "$IN" ] || [[ "$IN" == *.apkm || "$IN" == *.xapk || "$IN" == *.apks ]]; then
  [ -n "${APKEDITOR_JAR:-}" ] && [ -f "$APKEDITOR_JAR" ] || {
    echo "bundle/splits need APKEditor: download APKEditor-1.4.x.jar from github.com/REAndroid/APKEditor/releases"
    echo "and run again with APKEDITOR_JAR=/path/to/APKEditor.jar"; exit 1; }
  echo "   merging splits with APKEditor"
  java -jar "$APKEDITOR_JAR" m -i "$IN" -o "$WORK/merged.apk" >"$WORK/merge.log" 2>&1 \
    || { tail -20 "$WORK/merge.log"; exit 1; }
  APK="$WORK/merged.apk"
else
  APK="$IN"
fi
SHA="$( (sha256sum "$APK" 2>/dev/null || shasum -a 256 "$APK") | cut -c1-16)"
echo "   sha256 $SHA…  (tested with Gboard 18.4.1.985164140)"
python3 - "$APK" <<'EOF'
import sys, zipfile
names = zipfile.ZipFile(sys.argv[1]).namelist()
if not any(n.endswith('libdictation_jni.so') for n in names):
    print('   note: no libdictation_jni.so (dictation split missing): Rambler will not start.')
    print('         Use the full .apkm bundle, or pass --extra-libs DIR (a folder containing lib/arm64-v8a/libdictation_jni.so)')
EOF

echo "== 2/7 decode"
"${APKTOOL[@]}" d -f -o "$WORK/decoded" "$APK" >"$WORK/decode.log" 2>&1 || { tail -20 "$WORK/decode.log"; exit 1; }

echo "== 3/7 patch"
python3 "$ROOT/patcher/liquidgboard_patch.py" "$WORK/decoded" "$@"

echo "== 4/7 helper (liquid glass, haptics, Rambler/AI flags, smart features)"
mkdir -p "$WORK/stubs" "$WORK/classes" "$WORK/dex"
javac -nowarn -source 11 -target 11 -cp "$ANDROID_JAR" -d "$WORK/stubs" $(find "$ROOT/helper/stubs" -name '*.java')
javac -nowarn -source 11 -target 11 -cp "$ANDROID_JAR:$WORK/stubs" -d "$WORK/classes" "$ROOT"/helper/src/com/liquidglass/kb/*.java
"${D8[@]}" --min-api 32 --lib "$ANDROID_JAR" --classpath "$WORK/stubs" --output "$WORK/dex" $(find "$WORK/classes" -name '*.class')

echo "== 5/7 rebuild"
"${APKTOOL[@]}" b "$WORK/decoded" -o "$WORK/rebuilt.apk" --aapt "$AAPT2" >"$WORK/build.log" 2>&1 \
  || { tail -20 "$WORK/build.log"; exit 1; }

echo "== 6/7 package (original compiled layouts kept, helper dex added, native libs aligned)"
"$AAPT2" dump resources "$APK" 2>"$WORK/resmap.log" | python3 "$ROOT/patcher/resmap.py" "$WORK/resmap_orig.json"
"$AAPT2" dump resources "$WORK/rebuilt.apk" 2>>"$WORK/resmap.log" | python3 "$ROOT/patcher/resmap.py" "$WORK/resmap_new.json"
python3 "$ROOT/patcher/package.py" "$WORK/rebuilt.apk" "$APK" "$WORK/dex/classes.dex" \
  "$WORK/resmap_orig.json" "$WORK/resmap_new.json" "$WORK/aligned.apk"

echo "== 7/7 sign"
KS="$ROOT/keystore/liquidgboard.jks"
PASS=(); [ -n "${LIQUIDGBOARD_KS_PASS:-}" ] && PASS=(-storepass:env LIQUIDGBOARD_KS_PASS -keypass:env LIQUIDGBOARD_KS_PASS)   # by name: never on a command line
SPASS=(); [ -n "${LIQUIDGBOARD_KS_PASS:-}" ] && SPASS=(--ks-pass "env:LIQUIDGBOARD_KS_PASS" --key-pass "env:LIQUIDGBOARD_KS_PASS")
if [ ! -f "$KS" ]; then
  mkdir -p "$ROOT/keystore"
  echo "   creating your signing key (keep it: updates must be signed with the same key)"
  keytool -genkeypair -keystore "$KS" -alias liquidgboard -keyalg RSA -keysize 4096 -validity 36500 \
    -dname "CN=LiquidGboard" "${PASS[@]}"
fi
# --alignment-preserved: keeps the 16 KB alignment of the native libraries
"${APKSIGNER[@]}" sign --alignment-preserved --ks "$KS" --ks-key-alias liquidgboard "${SPASS[@]}" \
  --out "$OUT/LiquidGboard.apk" "$WORK/aligned.apk"
"${APKSIGNER[@]}" verify "$OUT/LiquidGboard.apk"
echo "== done: $OUT/LiquidGboard.apk"
echo "   install it, then Settings > Keyboard > enable LiquidGboard (it installs next to Gboard)."
