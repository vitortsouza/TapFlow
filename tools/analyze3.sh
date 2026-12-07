#!/usr/bin/env bash
set -uo pipefail
SDK=/home/vitor/android-sdk
BT=$(ls -d "$SDK"/build-tools/* | tail -1)
AAPT="$BT/aapt2"
OUT=/mnt/c/Scripts/auto-clicker/apks

dump_strings() {
  local apk="$1" out="$2"
  "$AAPT" dump resources "$apk" 2>/dev/null | awk '
    /^    resource 0x[0-9a-f]+ string\// { name=$3; sub(/^string\//,"",name); cur=name; next }
    /^    resource 0x/ { cur="" }
    cur != "" && /\(\)/ { v=$0; sub(/^ *\(\) /,"",v); gsub(/^"|"$/,"",v); print cur " | " v; next }
    cur != "" && /\(pt|pt-BR|pt-PT\)/ { v=$0; sub(/^ *\([^)]*\) /,"",v); gsub(/^"|"$/,"",v); print cur " | " v; next }
  ' > "$out"
}

echo "=========== APP1 strings (amostra PT/EN) ==========="
dump_strings "$OUT/com.ksxkq.autoclick/base.apk" /tmp/s1.txt
wc -l /tmp/s1.txt
grep -iE "grav|record|clicar|clique|multi|swipe|arrast|ocult|painel|velocid|intervalo|alvo|toque|auto" /tmp/s1.txt | head -120

echo
echo "=========== APP2 strings (amostra PT/EN) ==========="
dump_strings "$OUT/autoclicker.clicker.autoclickerapp.autoclickerforgames/base.apk" /tmp/s2.txt
wc -l /tmp/s2.txt
grep -iE "grav|record|clicar|clique|multi|swipe|arrast|ocult|painel|velocid|intervalo|alvo|toque|script|preview" /tmp/s2.txt | head -160

echo
echo "=========== APP1 dex features (palavras-chave) ==========="
strings -a "$OUT/_unzipped/com.ksxkq.autoclick/classes"*.dex 2>/dev/null \
 | grep -iE "^(record|recording|replay|gesture|swipe|multiTouch|trajectory|sequence|macro|autoclick|overlay|opacity)$" | sort -u | head -40
echo "--- app1 classes pacote ui/service ---"
strings -a "$OUT/_unzipped/com.ksxkq.autoclick/classes"*.dex | grep -oE "Lcom/ksxkq/autoclick/[a-z/]+/[A-Za-z]+;" | sort -u | head -80

echo
echo "=========== APP2 dex features ==========="
strings -a "$OUT/_unzipped/autoclicker.clicker.autoclickerapp.autoclickerforgames/classes"*.dex \
 | grep -oE "Lautoclicker/clicker/clickerapp/autoclickerforgames/[a-z/]+/[A-Za-z]+\$?[A-Za-z]*;" | sort -u | head -120
