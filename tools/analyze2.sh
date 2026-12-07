#!/usr/bin/env bash
set -uo pipefail
SDK=/home/vitor/android-sdk
BT=$(ls -d "$SDK"/build-tools/* | tail -1)
AAPT="$BT/aapt2"
OUT=/mnt/c/Scripts/auto-clicker/apks
U=$OUT/_unzipped

echo "########## APP1 (com.ksxkq.autoclick) estrutura ##########"
ls "$U/com.ksxkq.autoclick"
echo "--- res dirs ---"; ls "$U/com.ksxkq.autoclick/res" 2>/dev/null | head
echo "--- resources dump amostra ---"
"$AAPT" dump resources "$OUT/com.ksxkq.autoclick/base.apk" 2>&1 | head -20
echo "--- contagem por tipo ---"
"$AAPT" dump resources "$OUT/com.ksxkq.autoclick/base.apk" 2>/dev/null | grep -oE "^\s+(string|layout|xml|drawable|id)/" | sort | uniq -c
echo
echo "--- strings app1 (últimos 120, pt/en) ---"
"$AAPT" dump resources "$OUT/com.ksxkq.autoclick/base.apk" 2>/dev/null | grep -E "string/" -A1 | grep -E "^\s+\"" | head -150

echo
echo "########## APP2 strings pt-BR ##########"
"$AAPT" dump resources "$OUT/autoclicker.clicker.autoclickerapp.autoclickerforgames/base.apk" 2>/dev/null \
  | grep -E "^\s+\(|string/" -A2 > /tmp/a2.txt
grep -c . /tmp/a2.txt
grep -iE "gravar|gravac|clique|cliques|multi|sequenc|intervalo|velocidade|loop|repet|alvo|arrast|ocult|painel|toque|longo|autom" /tmp/a2.txt | head -80

echo
echo "########## APP2 layouts próprios (sem libs/ads) ##########"
ls "$U/autoclicker.clicker.autoclickerapp.autoclickerforgames/res/layout" \
  | grep -viE "^(abc_|ad_|admob|applovin|bigo|inmobi|mraid|unity|ironsource|vungle|fyber|mintegral|pangle|bytedance|moloco|chartboost|smaato|facebook|fb_|com_|tt_|mbridge|native|gnt_|layout_notification|item_)" 

echo
echo "########## APP2 accessibility config ##########"
cat "$U/autoclicker.clicker.autoclickerapp.autoclickerforgames/res/xml/accessibilityservice.xml"

echo
echo "########## APP2 assets/contents e permission ##########"
find "$U/autoclicker.clicker.autoclickerapp.autoclickerforgames/assets/contents" "$U/autoclicker.clicker.autoclickerapp.autoclickerforgames/assets/permission" -maxdepth 2 2>/dev/null | head -30
