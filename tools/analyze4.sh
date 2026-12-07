#!/usr/bin/env bash
set -uo pipefail
echo "--- device ---"
adb shell getprop ro.product.model; adb shell getprop ro.build.version.release; adb shell getprop ro.build.version.sdk
adb shell wm size; adb shell wm density

echo
echo "--- APP1: configurações/painel ---"
grep -iE "panel|opacity|transparen|size|show_|hide_|duration|speed|frequency|battery|vibrat|sound|count|limit|screen_off|keep" /tmp/s1.txt | head -70

echo
echo "--- APP2: configurações ---"
grep -iE "panel|opacity|transparen|hide|show|duration|speed|frequency|vibrat|sound|count|limit|stop after|page|bar" /tmp/s2.txt | head -70
