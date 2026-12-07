#!/usr/bin/env bash
set -uo pipefail
SDK=/home/vitor/android-sdk
BT=$(ls -d "$SDK"/build-tools/* | tail -1)
AAPT="$BT/aapt2"
OUT=/mnt/c/Scripts/auto-clicker/apks
WORK=/mnt/c/Scripts/auto-clicker/apks/_unzipped
mkdir -p "$WORK"

for p in com.ksxkq.autoclick autoclicker.clicker.autoclickerapp.autoclickerforgames; do
  echo "############ $p ############"
  d="$WORK/$p"; rm -rf "$d"; mkdir -p "$d"
  unzip -qo "$OUT/$p/base.apk" -d "$d" 2>/dev/null

  echo "--- assets (top level) ---"
  find "$d/assets" -maxdepth 2 2>/dev/null | head -40
  echo "--- DEX/libs ---"
  ls "$d"/*.dex 2>/dev/null | wc -l; du -sh "$d"/*.dex 2>/dev/null
  ls "$d/lib" 2>/dev/null
  echo "--- res/layout ---"
  ls "$d/res/layout" 2>/dev/null | head -60
  echo "--- res/xml (prefs/config) ---"
  ls "$d/res/xml" 2>/dev/null | head -40
  echo "--- res/raw ---"
  ls "$d/res/raw" 2>/dev/null | head -40
  echo
  echo "--- strings (pt/en, filtradas por features) ---"
  "$AAPT" dump resources "$OUT/$p/base.apk" 2>/dev/null | grep -E "^\s+string/" -A1 > /tmp/res_$p.txt
  grep -i -E "record|grav|gesture|swipe|multi|sequence|macro|play|loop|speed|interval|random|opacity|hide|panel|floating|drag|target|touch|long" /tmp/res_$p.txt | head -70
  echo
  echo "--- dimens/drawable indicando UI ---"
  ls "$d/res/drawable" 2>/dev/null | grep -i -E "panel|float|icon|target|btn" | head -30
  echo
done
