#!/usr/bin/env python3
"""
Asamblează APK-ul final pornind de la APK-ul original TVRON GO v1.7.

Structura rezultatului:
  AndroidManifest.xml   -> manifestul RoTvEm (patchat, vezi patch-manifest-roTvEm.py)
  classes.dex           -> dex-ul RoTvEm (interfața + proxy-ul de fluxuri)
  classes2..8.dex       -> dex-urile originale; classes6.dex este patchat și devine classes7.dex
  resources.arsc        -> tabela de resurse a originalului, nemodificată
  res/, assets/         -> resursele originale și catalogul local actualizat

Păstrând dex-urile și tabela de resurse originale, aplicația finală conține
aceleași biblioteci (ExoPlayer/Media3, Room, WorkManager, Coil, OkHttp,
corutine, AndroidX) și aceleași resurse ca originalul — de aceea are aceeași
ordine de mărime, nu 823 KB.

De ce scriem ZIP-ul de mână: de la Android 11 (API 30), `resources.arsc`
trebuie să fie necomprimat **și aliniat la 4 octeți**. Dacă nu e aliniat,
PackageManager dă „A apărut o problemă la analizarea pachetului” și aplicația
nu se instalează. `zipfile` din Python nu aliniază, deci calculăm noi
deplasarea fiecărei intrări și umplem câmpul `extra` cu zerouri până când
datele încep la un multiplu de 4 — exact cum face `zipalign`.

Utilizare:
    python3 tools/assemble-from-original.py \
        --mine-dex build/final/dex/classes.dex \
        --manifest build/final/AndroidManifest.xml \
        --original dist/TVRON-GO-TV-v1.7-leanback.apk \
        --banner app/src/main/res/drawable-xhdpi/banner.png \
        --out build/final/base-unsigned.apk
"""
import argparse
import os
import struct
import sys
import zipfile
import zlib

# Resursa drawable ale cărei fișiere le înlocuim cu banner-ul 320x180.
BANNER_RESOURCE = 'abc_scrubber_control_off_mtrl_alpha.png'

LOCAL_SIG = 0x04034B50
CENTRAL_SIG = 0x02014B50
EOCD_SIG = 0x06054B50


def dex_sort_key(name):
    """classes.dex, classes2.dex, ... în ordinea numerică."""
    digits = ''.join(c for c in name[len('classes'):-len('.dex')] if c.isdigit())
    return int(digits) if digits else 0


def deflate(data):
    """Deflate brut, ca în arhivele ZIP obișnuite (fără antet zlib)."""
    compressor = zlib.compressobj(zlib.Z_DEFAULT_COMPRESSION, zlib.DEFLATED, -15)
    return compressor.compress(data) + compressor.flush()


def dos_stamp(date_time):
    """Întoarce (oră, dată) în formatul DOS al ZIP-ului.

    Dacă nu se dă dată, se folosește aceeași valoare pe care o are pachetul
    original (1981-01-01 01:01:02) — Gradle o normalizează așa la build.
    """
    if not date_time:
        return 0x821, 0x221
    year, month, day, hour, minute, second = date_time
    if year < 1980:
        return 0x821, 0x221
    return ((hour << 11) | (minute << 5) | (second // 2),
            ((year - 1980) << 9) | (month << 5) | day)


def write_zip(path, entries):
    """
    Scrie o arhivă ZIP, aliniind la 4 octeți datele intrărilor necomprimate.

    `entries` este o listă de (nume, date, necomprimat) sau, opțional,
    (nume, date, necomprimat, dată, permisiuni). Cele din urmă se copiază din
    arhiva de plecare, ca clonele să rămână identice byte cu byte.
    Alinierea se face umplând câmpul `extra` al antetului local cu zerouri;
    aceleași octete se pun și în antetul din directorul central, ca parser-ul
    să nu se plângă.
    """
    out = bytearray()
    central = bytearray()

    for entry in entries:
        name, data, stored = entry[0], entry[1], entry[2]
        date_time = entry[3] if len(entry) > 3 else None
        external_attr = entry[4] if len(entry) > 4 else 0
        encoded = name.encode('utf-8')
        crc = zlib.crc32(data) & 0xFFFFFFFF
        if stored:
            method = 0
            payload = data
        else:
            method = 8
            payload = deflate(data)

        # Câți octeti de padding trebuie adăugați ca datele să înceapă la 4.
        # Aliniem TOATE intrările, nu doar cele necomprimate — așa face și
        # `zipalign`, iar Android nu are nicio problemă cu padding în plus.
        padding = (-(len(out) + 30 + len(encoded))) % 4
        extra = b'\x00' * padding
        offset = len(out)
        modtime, moddate = dos_stamp(date_time)

        # Antetul local: 30 octeți + nume + extra, apoi datele.
        out += struct.pack('<IHHHHHIIIHH', LOCAL_SIG, 20, 0, method,
                           modtime, moddate, crc, len(payload), len(data),
                           len(encoded), len(extra))
        out += encoded + extra + payload

        # Antetul din directorul central: 46 octeți + nume + extra.
        central += struct.pack('<IHHHHHHIIIHHHHHII', CENTRAL_SIG, 20, 20, 0, method,
                               modtime, moddate, crc, len(payload), len(data),
                               len(encoded), len(extra), 0, 0, 0, external_attr, offset)
        central += encoded + extra

    directory_offset = len(out)
    out += central
    out += struct.pack('<IHHHHIIH', EOCD_SIG, 0, 0, len(entries), len(entries),
                       len(central), directory_offset, 0)

    with open(path, 'wb') as handle:
        handle.write(bytes(out))
    return len(out)


def check_alignment(path):
    """Verifică că toate intrările necomprimate încep la un multiplu de 4."""
    with open(path, 'rb') as handle:
        blob = handle.read()
    problems = []
    position = 0
    count = 0
    while position + 4 <= len(blob) and blob[position:position + 4] == b'PK\x03\x04':
        (_sig, _ver, _flags, method, _time, _date, _crc, csize, _usize,
         name_len, extra_len) = struct.unpack_from('<IHHHHHIIIHH', blob, position)
        name = blob[position + 30:position + 30 + name_len].decode('utf-8')
        data_offset = position + 30 + name_len + extra_len
        if method == 0 and data_offset % 4 != 0:
            problems.append((name, data_offset))
        position = data_offset + csize
        count += 1
    return count, problems


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--mine-dex', required=True, help='dex-ul compilat din codul RoTvEm')
    parser.add_argument('--manifest', required=True, help='AndroidManifest.xml patchat')
    parser.add_argument('--original', required=True, help='APK-ul original TVRON GO v1.7')
    parser.add_argument('--out', required=True, help='APK-ul de ieșire (nesemnat)')
    parser.add_argument('--banner', help='PNG 320x180 pus peste o resursă drawable nefolosită')
    args = parser.parse_args()

    original = zipfile.ZipFile(args.original)

    # 1. Dex-urile originale, redenumite classes2..classesN.
    original_dexes = sorted(
        (n for n in original.namelist()
         if n.startswith('classes') and n.endswith('.dex')),
        key=dex_sort_key,
    )
    renamed = {name: 'classes%d.dex' % (index + 2)
               for index, name in enumerate(original_dexes)}
    print('    dex originale: %s' % ', '.join(
        '%s -> %s' % (old, new) for old, new in zip(original_dexes, renamed.values())))

    # 2. Ce păstrăm din original, afară de dex-uri, manifest și semnătură.
    keep = [n for n in original.namelist()
            if not (n.startswith('classes') and n.endswith('.dex'))]
    keep = [n for n in keep
            if n != 'AndroidManifest.xml'
            and not n.startswith('META-INF/')
            and not n.startswith('kotlin/')
            and not n.startswith('okhttp3/')
            and n != 'DebugProbesKt.bin']

    banner = None
    banner_files = [n for n in keep if n.endswith('/' + BANNER_RESOURCE)]
    if args.banner and banner_files:
        with open(args.banner, 'rb') as handle:
            banner = handle.read()
        keep = [n for n in keep if not n.endswith('/' + BANNER_RESOURCE)]
        print('    banner 320x180 pus peste %d fișiere %s' % (len(banner_files), BANNER_RESOURCE))

    entries = []

    # 3. Manifestul patchat, primul în arhivă.
    with open(args.manifest, 'rb') as handle:
        entries.append(('AndroidManifest.xml', handle.read(), False))

    # 4. Dex-ul RoTvEm devine classes.dex, apoi cele originale (cu classes6.dex curățat de ACTION_VIEW).
    import importlib.util as _ilu
    _sp = _ilu.spec_from_file_location('patch_player', os.path.join(os.path.dirname(__file__), 'patch-original-player.py'))
    _pp = _ilu.module_from_spec(_sp)
    _sp.loader.exec_module(_pp)
    with open(args.mine_dex, 'rb') as handle:
        entries.append(('classes.dex', handle.read(), False))
    for old, new in renamed.items():
        raw_dex = original.read(old)
        if old == 'classes6.dex':
            raw_dex = _pp.patch_player_class(raw_dex)
        entries.append((new, raw_dex, False))

    # 5. Resursele, tabela de resurse și assets-urile (cu streams.json & channels_fallback.json actualizate).
    repo_root = os.path.abspath(os.path.join(os.path.dirname(__file__), '..'))
    fresh_assets = {
        'assets/streams.json': os.path.join(repo_root, 'app/src/main/assets/streams.json'),
        'assets/channels_fallback.json': os.path.join(repo_root, 'app/src/main/assets/channels_fallback.json'),
    }
    print('    resurse + assets păstrate din original: %d intrări (cu catalog actualizat)' % len(keep))
    seen_fresh = set()
    for name in keep:
        info = original.getinfo(name)
        if name in fresh_assets and os.path.isfile(fresh_assets[name]):
            with open(fresh_assets[name], 'rb') as fh:
                entries.append((name, fh.read(), False))
            seen_fresh.add(name)
        else:
            entries.append((name, original.read(name), info.compress_type == zipfile.ZIP_STORED))
    for name, fpath in fresh_assets.items():
        if name not in seen_fresh and os.path.isfile(fpath):
            with open(fpath, 'rb') as fh:
                entries.append((name, fh.read(), False))

    # 6. Banner-ul, în locul resursei pe care am înlocuit-o.
    if banner is not None:
        for name in banner_files:
            entries.append((name, banner, True))

    original.close()

    size = write_zip(args.out, entries)
    count, problems = check_alignment(args.out)
    print('    %s: %.2f MiB (%d octeți), %d intrări' % (
        os.path.basename(args.out), size / 1048576.0, size, count))
    if problems:
        print('    EROARE: %d intrări nealiniate la 4 octeți: %s' % (
            len(problems), problems[:5]))
        return 1
    print('    aliniere la 4 octeți: OK pentru toate cele %d intrări necomprimate' % count)
    return 0


if __name__ == '__main__':
    sys.exit(main())
