#!/usr/bin/env bash
#
# Arată ce servere de flux folosește site-ul tvron.me pentru un canal.
#
# Pagina canalului conține un iframe către embed_player.php?id=NNN, iar în
# pagina de embed stă lista `serversData` — exact lista pe care o citește și
# aplicația pentru bara de servere. Scriptul le afișează ca text simplu, ca să
# se poată compara cu sursele verificate de tools/check-streams.sh.
#
# Rulare:
#   tools/dump-site-servers.sh https://tvron.me/pro-tv-hd-live
#   tools/dump-site-servers.sh https://tvron.me/cha-canald-gratis https://tvron.me/dgspo123
#
set -uo pipefail

UA="Mozilla/5.0 (Linux; Android 12; Android TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
TIMEOUT=20

[[ $# -eq 0 ]] && set -- "https://tvron.me/pro-tv-hd-live"

for page in "$@"; do
    echo "=================================================================="
    echo "Canal: $page"
    html="$(curl -sS -L --max-time "$TIMEOUT" -A "$UA" -H "Referer: https://tvron.me/" "$page" 2>/dev/null || true)"
    if [[ -z "$html" ]]; then
        echo "  pagina nu a răspuns"
        continue
    fi
    id="$(printf '%s' "$html" | grep -oE 'embed_player\.php\?id=[0-9]+' | head -1 | grep -oE '[0-9]+$')"
    echo "  embed id: ${id:-lipsă}"
    if [[ -z "$id" ]]; then
        printf '%s' "$html" | grep -oE 'embed_player[^"]{0,80}' | head -3
        continue
    fi
    embed="$(curl -sS -L --max-time "$TIMEOUT" -A "$UA" \
        -H "Referer: $page" -H "X-Device-Referer: https://tvron.me/" \
        "https://tvron.me/embed_player.php?id=$id" 2>/dev/null || true)"
    if [[ -z "$embed" ]]; then
        echo "  embed-ul nu a răspuns"
        continue
    fi
    flat="$(printf '%s' "$embed" | tr '\n' ' ')"
    list="$(printf '%s' "$flat" | grep -oE 'serversData[[:space:]]*[:=][[:space:]]*\[[^]]*\]' | head -1)"
    if [[ -z "$list" ]]; then
        echo "  serversData: nu a fost găsit în embed"
        printf '%s' "$flat" | grep -oE '(player|iframe|source)[^ ]{0,120}' | head -5
        continue
    fi
    echo "  serversData:"
    printf '%s\n' "$list" | sed 's/},{/}\n    {/g; s/^/    /'
done
echo "=================================================================="
