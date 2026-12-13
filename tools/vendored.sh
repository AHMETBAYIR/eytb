#!/data/data/com.termux/files/usr/bin/bash
# Vendor'lanmış Flow kodunun envanteri ve upstream'e göre kayması.
# Kullanım: tools/vendored.sh [--drift]
set -euo pipefail
cd "$(dirname "$0")/.."
FLOW=references/flow
PIN=$(git -C "$FLOW" rev-parse --short HEAD 2>/dev/null || echo "?")
# İki kök: UI kopyaları (`:app`) ve akış sıralama hattı (`:data-index`, ticket 35).
# İkincisi bilinçli olarak `:app` dışında: Android'siz modül sınırı "ağ yok" iddiasını
# derleme zamanında tutuyor (`OfflineRankerNoNetworkTest`).
OURS_ROOTS=(
  app/src/main/kotlin/dev/eytb/ui/flow
  data-index/src/main/kotlin/dev/eytb/index/feed
)

echo "Flow pin: $PIN  ($(git -C "$FLOW" log -1 --format=%ad --date=short 2>/dev/null))"
echo

#: eytb'de dosya adı uyarlanmış olabilir (kopya, çıkarımdan sonra farklı iş yapıyor).
#: Eşleme açıkça yazılı: upstream dosyası olmadan "yeni" görünmesin.
declare -A UPSTREAM_OF=(
  [ChannelNameRound.kt]=HomeChannelEnricher.kt
  [FeedAssembly.kt]=HomeFeedAssembly.kt
  [FeedCache.kt]=HomeFeedCache.kt
  [FeedFilters.kt]=HomeFeedFilters.kt
)

n=0; total=0; drift=0
printf "%-46s %6s %6s\n" "DOSYA (bizde)" "SATIR" "FARK"
while IFS= read -r f; do
  base=$(basename "$f")
  needle="${UPSTREAM_OF[$base]:-$base}"
  up=$(find "$FLOW" -name "$needle" -path "*flow*" 2>/dev/null | head -1)
  lines=$(wc -l < "$f")
  total=$((total+lines)); n=$((n+1))
  if [ -n "$up" ]; then
    d=$(diff -u "$up" "$f" 2>/dev/null | grep -cE '^[+-][^+-]' || true)
    drift=$((drift+d))
    printf "%-46s %6s %6s\n" "$base" "$lines" "$d"
  else
    printf "%-46s %6s %6s\n" "$base" "$lines" "yeni"
  fi
done < <(find "${OURS_ROOTS[@]}" -name "*.kt" | sort)

echo
echo "toplam: $n dosya · $total satır · upstream'e göre $drift satır fark"
echo "uyarı eşiği: kopya payı >%50 veya veri katmanı ithali → ilişki 'fork' olarak yeniden adlandırılır (ADR-0005)"
