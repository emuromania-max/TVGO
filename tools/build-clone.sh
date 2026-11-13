#!/usr/bin/env bash
# Clonează APK-ul original TVRON GO v1.7 și îi adaugă servere în plus.
#
# Se schimbă DOAR assets/streams.json — dex-urile, resursele, resources.arsc,
# manifestul și semnătura rămân cele ale originalului. De aceea varianta asta
# nu poate avea probleme de instalare venite din structura pachetului.
set -euo pipefail
cd "$(dirname "$0")/.."

source tools/env.sh
JAVA="$JAVA_HOME/bin/java"
ORIGINAL=dist/TVRON-GO-TV-v1.7-leanback.apk
OUT=dist/TVRON-GO-TV-v1.11-extra-servers.apk

echo "==> 1. clonesc pachetul original și adaug serverele"
mkdir -p build
rm -f build/clone-unsigned.apk
python3 tools/clone-and-add-servers.py --original "$ORIGINAL" --out build/clone-unsigned.apk

echo "==> 2. semnez"
cp build/clone-unsigned.apk "$OUT"
"$JAVA" -jar "$APKSIGNER" sign --ks "$KEYSTORE" \
    --ks-pass pass:android --key-pass pass:android "$OUT"

echo "==> 3. verific"
"$JAVA" -jar "$APKSIGNER" verify --verbose "$OUT" | head -2
python3 - << 'PY'
import zipfile, hashlib
a = zipfile.ZipFile('dist/TVRON-GO-TV-v1.7-leanback.apk')
b = zipfile.ZipFile('dist/TVRON-GO-TV-v1.11-extra-servers.apk')
na = [n for n in a.namelist() if not n.startswith('META-INF/')]
nb = [n for n in b.namelist() if not n.startswith('META-INF/')]
diff = [n for n in na
        if hashlib.sha256(a.read(n)).hexdigest() != hashlib.sha256(b.read(n)).hexdigest()]
print('    intrări identice cu originalul: %d/%d' % (len(na) - len(diff), len(na)))
print('    schimbate: %s' % (diff or 'nimic'))
print('    integritate ZIP: %s' % ('OK, %d intrări' % len(b.namelist())
                                  if not b.testzip() else 'CORUPT'))
PY

echo "==> 4. canalele care primesc servere noi"
python3 - << 'PY'
import zipfile, json
a = json.loads(zipfile.ZipFile('dist/TVRON-GO-TV-v1.7-leanback.apk').read('assets/streams.json'))
b = json.loads(zipfile.ZipFile('dist/TVRON-GO-TV-v1.11-extra-servers.apk').read('assets/streams.json'))
for k in sorted(b):
    if k in a and len(b[k]) > len(a[k]):
        print('    %-32s %d -> %d servere' % (k.split('/')[-1], len(a[k]), len(b[k])))
PY

echo
echo "GATA: $OUT ($(stat -c%s "$OUT") octeți)"
