#!/usr/bin/env bash
#
# Verifică dacă sursele HLS sunt VII, nu doar dacă răspund cu HTTP 200.
#
# Un server poate răspunde perfect la playlist și totuși să fie inutil: fie
# playlist-ul nu avansează (este înghețat, deci redarea moare după fereastra
# de câteva secunde), fie segmentele cer headere speciale (Referer/Origin) și
# răspund 403 fără ele. Scriptul verifică toate acestea:
#
#   1. descarcă playlist-ul de două ori, la N secunde distanță, și compară
#      EXT-X-MEDIA-SEQUENCE (dacă nu crește, sursa e moartă/înghețată);
#   2. descarcă ultimul segment, o dată cu headerele din listă și o dată fără
#      ele (ca să se vadă dacă serverul cere Referer/Origin);
#   3. raportează câte segmente are fereastra live și cât de lungi sunt.
#
# Rulare:
#   tools/check-streams.sh                        # toți candidații din listă
#   tools/check-streams.sh --seconds 10           # probe mai scurte
#   tools/check-streams.sh --only "PRO TV"        # doar candidații care conțin textul
#   tools/check-streams.sh --file alta-lista.txt
#
set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
FILE="$ROOT/tools/stream-candidates.txt"
SECONDS_WAIT=15
ONLY=""
UA="Mozilla/5.0 (Linux; Android 12) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
TIMEOUT=20

while [[ $# -gt 0 ]]; do
    case "$1" in
        --seconds) SECONDS_WAIT="$2"; shift 2 ;;
        --file)    FILE="$2"; shift 2 ;;
        --only)    ONLY="$2"; shift 2 ;;
        -h|--help) sed -n '2,24p' "$0"; exit 0 ;;
        *) echo "Argument necunoscut: $1" >&2; exit 2 ;;
    esac
done

command -v curl >/dev/null || { echo "Lipsește curl." >&2; exit 1; }
[[ -f "$FILE" ]] || { echo "Lipsește lista de candidați: $FILE" >&2; exit 1; }

TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

field() { printf '%s' "$1" | awk -F'|' -v n="$2" '{gsub(/^[ \t]+|[ \t]+$/, "", $n); print $n}'; }

# Completează tabloul global HDRS cu argumentele -H pentru curl.
HDRS=()
build_headers() {
    HDRS=()
    local pair
    local IFS=';'
    for pair in $1; do
        [[ -z "${pair// }" ]] && continue
        HDRS+=(-H "$pair")
    done
}

# Rezolvă o adresă relativă din playlist față de adresa playlist-ului.
resolve_url() {
    local candidate="$1" playlist="$2"
    local base="${playlist%%\?*}"
    case "$candidate" in
        http://*|https://*) printf '%s' "$candidate" ;;
        //*) printf 'https:%s' "$candidate" ;;
        /*) printf '%s://%s%s' \
                "$(printf '%s' "$base" | cut -d: -f1)" \
                "$(printf '%s' "$base" | cut -d/ -f3)" "$candidate" ;;
        *) printf '%s/%s' "$(dirname "$base")" "$candidate" ;;
    esac
}

# Cod HTTP pentru o adresă, cu headerele date (HDRS). Scrie corpul în $2.
http_get() {
    local url="$1" body="$2" out
    out="$(curl -sS -L --max-time "$TIMEOUT" -A "$UA" ${HDRS[@]+"${HDRS[@]}"} \
        -o "$body" -w '%{http_code}' "$url" 2>/dev/null)" || true
    printf '%s' "${out:-000}"
}

# Descarcă playlist-ul (urmează master playlist până la lista de segmente).
# Întoarce: cod|targetduration|numar_segmente|media_sequence|ultimul_segment|adresa_reala
read_playlist() {
    local url="$1"
    local body="$TMP/p0.m3u8"
    local code
    code="$(http_get "$url" "$body")"
    if [[ "$code" != "200" ]]; then
        printf '%s|||||%s' "$code" "$url"
        return
    fi
    if grep -q 'EXT-X-STREAM-INF' "$body"; then
        local variant variant_url vbody vcode
        variant="$(grep -v '^#' "$body" | grep -v '^$' | head -1 | tr -d '\r')"
        variant_url="$(resolve_url "$variant" "$url")"
        vbody="$TMP/p1.m3u8"
        vcode="$(http_get "$variant_url" "$vbody")"
        if [[ "$vcode" != "200" ]]; then
            printf '%s|||||%s' "$vcode" "$variant_url"
            return
        fi
        body="$vbody"
        url="$variant_url"
    fi
    local target seq count last
    target="$(grep -m1 'EXT-X-TARGETDURATION' "$body" | cut -d: -f2 | tr -d '\r')"
    seq="$(grep -m1 'EXT-X-MEDIA-SEQUENCE' "$body" | cut -d: -f2 | tr -d '\r')"
    count="$(grep -c '^#EXTINF' "$body")"
    last="$(grep -v '^#' "$body" | grep -v '^$' | tail -1 | tr -d '\r')"
    printf '200|%s|%s|%s|%s|%s' "$target" "$count" "${seq:-0}" "$last" "$url"
}

printf '\n== Verificare surse HLS (fereastră de %s s între probe) ==\n' "$SECONDS_WAIT"
printf '%-36s %-5s %-4s %-6s %-14s %-8s %-7s %-6s %-6s %s\n' \
    "SURSA" "HTTP" "SEG" "TARGET" "SECVENTA" "SEGMENT" "KB" "SEC" "FARA-H" "VERDICT"
printf '%s\n' "--------------------------------------------------------------------------------------------------------------"

REPORT="${REPORT:-$ROOT/reports/stream-report.txt}"
mkdir -p "$(dirname "$REPORT")"
{
    echo "Raport surse HLS — $(date -u '+%Y-%m-%d %H:%M UTC')"
    echo
} > "$REPORT"

TOTAL=0
HEALTHY=0
while IFS= read -r line; do
    [[ -z "${line// }" ]] && continue
    [[ "$line" == \#* ]] && continue
    name="$(field "$line" 1)"
    url="$(field "$line" 2)"
    headers="$(field "$line" 3)"
    [[ -z "$url" ]] && continue
    [[ -n "$ONLY" && "$name" != *"$ONLY"* ]] && continue
    TOTAL=$((TOTAL + 1))

    build_headers "$headers"

    p1="$(read_playlist "$url")"
    code="$(printf '%s' "$p1" | cut -d'|' -f1)"
    target="$(printf '%s' "$p1" | cut -d'|' -f2)"
    segcount="$(printf '%s' "$p1" | cut -d'|' -f3)"
    seq1="$(printf '%s' "$p1" | cut -d'|' -f4)"
    realurl="$(printf '%s' "$p1" | cut -d'|' -f6)"

    sleep "$SECONDS_WAIT"

    p2="$(read_playlist "${realurl:-$url}")"
    seq2="$(printf '%s' "$p2" | cut -d'|' -f4)"
    last2="$(printf '%s' "$p2" | cut -d'|' -f5)"

    advance="?"
    if [[ "$seq1" =~ ^[0-9]+$ && "$seq2" =~ ^[0-9]+$ ]]; then
        advance="$((seq2 - seq1))"
    fi

    segcode="-"; segkb="-"; segsecs="-"; nohdr="-"
    if [[ -n "$last2" ]]; then
        segurl="$(resolve_url "$last2" "${realurl:-$url}")"
        body="$TMP/seg.ts"
        start=$(date +%s%N)
        segcode="$(http_get "$segurl" "$body")"
        end=$(date +%s%N)
        segsecs="$(awk -v a="$start" -v b="$end" 'BEGIN{printf "%.1f", (b-a)/1000000000}')"
        segbytes=0
        [[ -f "$body" ]] && segbytes="$(wc -c < "$body")"
        segkb="$(awk -v b="$segbytes" 'BEGIN{printf "%.0f", b/1024}')"
        HDRS=()
        nohdr="$(http_get "$segurl" "$TMP/seg-nohdr.ts")"
    fi

    if [[ "$code" != "200" ]]; then
        verdict="HTTP $code"
    elif [[ "$advance" == "0" ]]; then
        verdict="ÎNGHEȚATĂ"
    elif [[ "$segcode" == "200" && "${segkb:-0}" -gt 5 ]]; then
        verdict="OK"
        HEALTHY=$((HEALTHY + 1))
    elif [[ "$segcode" == "200" ]]; then
        verdict="SEGMENT GOL"
    elif [[ "$segcode" == "403" && "$nohdr" == "403" ]]; then
        verdict="403 (headere insuficiente)"
    else
        verdict="SEGMENT $segcode"
    fi

    printf '%-36s %-5s %-4s %-6s %-14s %-8s %-7s %-6s %-6s %s\n' \
        "${name:0:36}" "$code" "${segcount:--}" "${target:--}" \
        "${seq1}->${seq2} (+${advance})" "$segcode" "$segkb" "$segsecs" "$nohdr" "$verdict"
    {
        printf '%s\n' "$name"
        printf '  url: %s\n' "$url"
        printf '  headere: %s\n' "${headers:--}"
        printf '  playlist: HTTP %s, %s segmente, target %s s\n' "$code" "${segcount:--}" "${target:--}"
        printf '  secventa: %s -> %s (+%s)\n' "$seq1" "$seq2" "$advance"
        printf '  ultimul segment: HTTP %s, %s KB in %s s (fara headere: %s)\n' \
            "$segcode" "$segkb" "$segsecs" "$nohdr"
        printf '  verdict: %s\n\n' "$verdict"
    } >> "$REPORT"
done < "$FILE"

printf '%s\n' "--------------------------------------------------------------------------------------------------------------"
printf 'Total: %s surse verificate, %s OK.\n' "$TOTAL" "$HEALTHY"
echo "Raport complet: $REPORT"
