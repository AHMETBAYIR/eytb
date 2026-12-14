#!/usr/bin/env bash
# tools/ui.test.sh — `ui.sh`'in **çözüm sırası** (ticket 67) ve bayrakları, cihazsız.
#
# Neden var: 67'nin kusuru cihazda "İçe aktar" yerine kart başlığını tutmaktı; kural artık
# saf bir fonksiyonda (`resolve_node`) duruyor, dolayısıyla emülatör/cihaz olmadan tabloyla
# kanıtlanabiliyor. Cihaz kanıtı yine `tools/ui.sh tap` ile alınır — bu betik onun yerine
# geçmez, "hangi düğüm seçilir" sorusunu deterministik olarak sabitler.
#
#   tools/ui.test.sh            # hepsi; kırmızı varsa çıkış 1
set -u
cd "$(dirname "$0")/.." || exit 1
export EYTB_UI_LIB=1
# shellcheck source=/dev/null
. tools/ui.sh

FAIL=0
ok() { printf 'ok   %s\n' "$1"; }
bad() { printf 'FAIL %s\n' "$1"; FAIL=$((FAIL + 1)); }

# Fixture A — cihazdaki ebeveyn ekranının ölçülen şekli: bölüm başlığı (text),
# düğme (button) ve alan (field). Düğmenin metni ayrı bir düğümde de duruyor.
A='{"screen":"ebeveyn","nodes":[
{"label":"Liste içe aktar","role":"text","bounds":[62,1300,1018,1340]},
{"label":"İçe aktar","role":"button","bounds":[62,1371,1018,1474]},
{"label":"JSON ya da satır listesi","role":"field","bounds":[62,1130,1018,1210]}]}'
A=$(printf '%s' "$A" | tr -d '\n')

# Fixture B — aynı etiket iki rolde: tam eşleşmede eylemli rol kazanmalı (adım 2).
B='{"screen":"x","nodes":[{"label":"Ara","role":"text","bounds":[0,0,10,10]},{"label":"Ara","role":"field","bounds":[0,10,10,20]}]}'

# 1) tam eşleşme + rol yeğlemesi: düğme, başlık **değil**.
node=$(resolve_node "$A" "İçe aktar"); rc=$?
if [ "$rc" = 0 ] && printf '%s' "$node" | grep -q '"role":"button"' &&
    [ "$(node_label "$node")" = "İçe aktar" ]; then
    ok "1 tam eşleşme → button ('İçe aktar')"
else
    bad "1 tam eşleşme button olmalıydı (rc=$rc node=$node)"
fi

# 2) Türkçe katlama: İ/ı/I aynı; diyakritikler yazıldığı gibi (ç ≠ c).
node=$(resolve_node "$A" "içe AKTAR") && printf '%s' "$node" | grep -q '"role":"button"' &&
    ok "2 katlama: 'içe AKTAR' → button" || bad "2 katlama çalışmadı"
node=$(resolve_node "$A" "ice aktar"); rc=$?
[ "$rc" = 3 ] && ok "2b 'ice aktar' eşleşmez (ı≠i katlanır ama e↔i değil): diyakritik harf harf" ||
    bad "2b 'ice aktar' bulunmamalıydı (rc=$rc)"

# 3) belirsizlik: "aktar" **iki** düğümü tutuyor (başlık + düğme) → çıkış 2, mesaj, düğüm yok.
out=$(resolve_node "$A" "aktar"); rc=$?
if [ "$rc" = 2 ] && ! printf '%s' "$out" | grep -q '"role"' &&
    printf '%s' "$out" | grep -q '^belirsiz: 2 eşleşme: ' &&
    printf '%s' "$out" | grep -q 'İçe aktar'; then
    ok "3 'aktar' → belirsiz (2), düğüm dönmedi: $out"
else
    bad "3 'aktar' belirsiz olmalıydı (rc=$rc out=$out)"
fi

# 4) tam eşleşmede rol yeğlemesi: aynı etiket iki rolde → alan (text değil).
node=$(resolve_node "$B" "Ara"); rc=$?
[ "$rc" = 0 ] && printf '%s' "$node" | grep -q '"role":"field"' &&
    ok "4 tam eşleşmede eylemli rol (field) yeğlendi" || bad "4 rol yeğlemesi çalışmadı (rc=$rc)"

# 5) tek alt metin eşleşmesi → çözülür (belirsiz değil).
node=$(resolve_node "$A" "JSON ya da"); rc=$?
[ "$rc" = 0 ] && printf '%s' "$node" | grep -q '"role":"field"' &&
    ok "5 tek alt metin eşleşmesi → alan" || bad "5 tek alt metin eşleşmesi çözülmedi (rc=$rc)"

# 6) hiç yok → çıkış 3 (çağıran `bulunamadı` + çıkış 1 yazar).
node=$(resolve_node "$A" "yok böyle bir şey"); rc=$?
[ "$rc" = 3 ] && ok "6 bulunamadı → 3" || bad "6 bulunamadı 3 dönmeliydi (rc=$rc)"

# 7) dedupe: aynı düğüm iki kez yazılırsa iki aday sayılmaz (yanlış belirsizlik olmasın).
C='{"screen":"x","nodes":[{"label":"Geçmiş","role":"tab","bounds":[0,0,10,10]},{"label":"Geçmiş","role":"tab","bounds":[0,0,10,10]}]}'
node=$(resolve_node "$C" "Geçmiş"); rc=$?
[ "$rc" = 0 ] && ok "7 aynı düğümün kopyası belirsizlik üretmez" ||
    bad "7 dedupe çalışmadı (rc=$rc out=$node)"

# 8) `dump --text` kullanım metninde görünür (bayrak gerçekten bağlı mı).
( unset EYTB_UI_LIB; bash tools/ui.sh ) 2>&1 | grep -q -- '--text' &&
    ok "8 kullanım metni --text'i anıyor" || bad "8 kullanım metni --text'i anmalı"

printf '\n%s test, %s kırmızı\n' "$((8 + 1))" "$FAIL"
[ "$FAIL" = 0 ]
