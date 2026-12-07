#!/usr/bin/env bash
# Extrai os APKs do dispositivo e gera metadados (label, componentes, permissões).
set -uo pipefail

OUT=/mnt/c/Scripts/auto-clicker/apks
mkdir -p "$OUT"

SDK=/home/vitor/android-sdk
BT=$(ls -d "$SDK"/build-tools/* | tail -1)
AAPT="$BT/aapt2"
export PATH="$SDK/platform-tools:$PATH"

PKGS="com.ksxkq.autoclick autoclicker.clicker.autoclickerapp.autoclickerforgames"

for p in $PKGS; do
  echo "=============== $p ==============="
  paths=$(adb shell pm path "$p" | tr -d '\r' | sed 's/^package://')
  echo "--- arquivos ---"
  echo "$paths"

  mkdir -p "$OUT/$p"
  i=0
  for dev in $paths; do
    i=$((i+1))
    name="base.apk"
    case "$dev" in *split*) name="split-$i.apk" ;; esac
    adb pull "$dev" "$OUT/$p/$name" >/dev/null 2>&1 && echo "pull -> $name ($(du -h "$OUT/$p/$name" | cut -f1))"
  done

  echo "--- label / package ---"
  "$AAPT" dump badging "$OUT/$p/base.apk" 2>/dev/null | grep -E "^package:|^application-label|^application:" 
  echo "--- launches ---"
  "$AAPT" dump badging "$OUT/$p/base.apk" 2>/dev/null | grep -E "launchable-activity|^native-code|sdkVersion|targetSdkVersion"
  echo "--- permissões ---"
  "$AAPT" dump permissions "$OUT/$p/base.apk" 2>/dev/null | grep -E "uses-permission" | sort -u
  echo "--- activities/services/receivers ---"
  "$AAPT" dump xmltree "$OUT/$p/base.apk" --file AndroidManifest.xml 2>/dev/null \
    | grep -E "E: (activity|activity-alias|service|receiver|provider)|A: http://schemas.android.com/apk/res/android:name" \
    | sed 's/^ *//' | head -80
  echo "--- accessibility service ---"
  "$AAPT" dump xmltree "$OUT/$p/base.apk" --file AndroidManifest.xml 2>/dev/null | grep -i -B2 -A6 "accessibilityservice" | head -40
  echo
done

echo "=============== ARQUIVOS EXTRAIDOS ==============="
ls -lh "$OUT"/*/*.apk
