#!/usr/bin/env bash
# Builds the LiquidGboard Installer APK (on Linux/macOS/Termux).
# Needs: java 17+, Android SDK (platforms/android-36, build-tools 35+), APKEditor jar (ARSCLib), and the
# compiled helper dex (build.sh step 4 output, or pass it as $2).
#   ./build-installer.sh <APKEditor.jar> <helper classes.dex> [out.apk]
set -euo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"
ARSC="${1:?APKEditor jar}"; HELPER="${2:?helper dex}"; OUT="${3:-$ROOT/out/LiquidGboard-Installer.apk}"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/android-sdk}}"
BT="$(ls -d "$SDK"/build-tools/* 2>/dev/null | sort -V | tail -1 || true)"
AJ="$SDK/platforms/android-36/android.jar"
SIGNJAR="$BT/lib/apksigner.jar"
tool() { if head -c2 "$1" 2>/dev/null | grep -q '#!'; then echo bash "$1"; else echo "$1"; fi; }
read -r -a D8 <<<"$(tool "$BT/d8")"; read -r -a APKSIGNER <<<"$(tool "$BT/apksigner")"
W="$ROOT/work-installer"; rm -rf "$W"; mkdir -p "$W/classes" "$W/dex" "$W/flat" "$W/assets" "$(dirname "$OUT")"
cp "$HELPER" "$W/assets/helper.dex"
cp -r "$ROOT/app/assets/." "$W/assets/"     # icon layers for the patched keyboard
cp "$ROOT/../NOTICE" "$W/assets/"; cp -r "$ROOT/../licenses" "$W/assets/"     # the bundled libraries' licences travel with the APK

echo "== resources"
"$BT/aapt2" compile --dir "$ROOT/app/res" -o "$W/flat/res.zip"
"$BT/aapt2" link -I "$AJ" --manifest "$ROOT/app/AndroidManifest.xml" -A "$W/assets" "$W/flat/res.zip" -o "$W/base.apk"

echo "== code"
javac -nowarn -source 11 -target 11 -cp "$AJ:$ARSC:$SIGNJAR" -d "$W/classes" \
  $(find "$ROOT/engine/src" "$ROOT/app/src" -name '*.java' ! -name Main.java ! -name Probe.java)
"${D8[@]}" --min-api 31 --release --lib "$AJ" --output "$W/dex" $(find "$W/classes" -name '*.class') "$ARSC" "$SIGNJAR"

echo "== package"
python3 - "$W/base.apk" "$W/dex" "$ARSC" "$W/unsigned.apk" <<'PY'
import sys, zipfile, os, shutil
base, dexdir, arsc, out = sys.argv[1:]
shutil.copy(base, out)
with zipfile.ZipFile(out, 'a', zipfile.ZIP_DEFLATED) as z:
    for f in sorted(os.listdir(dexdir)):
        if f.endswith('.dex'): z.write(os.path.join(dexdir, f), f)
    # ARSCLib's own runtime resources (framework tables, version info)
    with zipfile.ZipFile(arsc) as j:
        for n in j.namelist():
            if n == 'arsclib.properties' or (n.startswith('frameworks/android/android-') and int(n.rsplit('-',1)[1].split('.')[0]) >= 31):
                z.writestr(n, j.read(n))
print('packaged')
PY
if ! "$BT/zipalign" -f -P 16 4 "$W/unsigned.apk" "$W/aligned.apk" 2>/dev/null; then
  echo "   (zipalign not runnable here: packaging unaligned; the installer has no native libraries, so this is fine)"
  cp "$W/unsigned.apk" "$W/aligned.apk"
fi

echo "== sign"
KS="$ROOT/../keystore/installer.jks"
if [ ! -f "$KS" ] && [ "${LIQUIDGBOARD_NEW_KEY:-}" != "1" ]; then
  echo "!! $KS is missing. A new key means existing installs can never update in place."
  echo "   Restore the key from your backup, or set LIQUIDGBOARD_NEW_KEY=1 to create a new one on purpose."
  exit 1
fi
if [ ! -f "$KS" ]; then
  mkdir -p "$(dirname "$KS")"
  keytool -genkeypair -keystore "$KS" -alias installer -keyalg RSA -keysize 4096 -validity 36500 -dname "CN=LiquidGboard Installer" \
    ${LIQUIDGBOARD_KS_PASS:+-storepass:env LIQUIDGBOARD_KS_PASS -keypass:env LIQUIDGBOARD_KS_PASS}
fi
"${APKSIGNER[@]}" sign --ks "$KS" --ks-key-alias installer ${LIQUIDGBOARD_KS_PASS:+--ks-pass env:LIQUIDGBOARD_KS_PASS --key-pass env:LIQUIDGBOARD_KS_PASS} --out "$OUT" "$W/aligned.apk"
echo "== done: $OUT"
