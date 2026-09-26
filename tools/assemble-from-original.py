#!/usr/bin/env python3
"""
Asamblează APK-ul final pornind de la APK-ul original TVRON GO v1.7.

Structura rezultată:
  AndroidManifest.xml   -> manifestul RoTvEm (patchat, vezi patch-manifest-roTvEm.py)
  classes.dex           -> dex-ul RoTvEm (interfața + proxy-ul de fluxuri)
  classes2..8.dex       -> dex-urile originale, nemodificate, byte cu byte
  resources.arsc        -> tabela de resurse a originalului, nemodificată
  res/, assets/         -> resursele și assets-urile originalului, nemodificate

Păstrând dex-urile și tabela de resurse originale, aplicația finală conține
aceleași biblioteci (ExoPlayer/Media3, Room, WorkManager, Coil, OkHttp,
corutine, AndroidX) și aceleași resurse ca originalul — de aceea are aceeași
ordine de mărime, nu 823 KB.

Utilizare:
    python3 tools/assemble-from-original.py \
        --mine-dex build/final/dex/classes.dex \
        --manifest build/final/AndroidManifest.xml \
        --original dist/TVRON-GO-TV-v1.7-leanback.apk \
        --out build/final/base-unsigned.apk
"""
import argparse
import os
import sys
import zipfile


def dex_sort_key(name):
    """classes.dex, classes2.dex, ... în ordinea numerică."""
    digits = ''.join(c for c in name[len('classes'):-len('.dex')] if c.isdigit())
    return int(digits) if digits else 0


def copy_entry(src_zip, dst_zip, name, new_name=None):
    """Copiază o intrare, aliniind datele STORED la 4 octeți."""
    new_name = new_name or name
    info = src_zip.getinfo(name)
    data = src_zip.read(name)

    out = zipfile.ZipInfo(new_name, date_time=info.date_time)
    out.compress_type = info.compress_type
    out.external_attr = info.external_attr
    out.internal_attr = info.internal_attr
    out.create_system = info.create_system

    if info.compress_type == zipfile.ZIP_STORED:
        # Antetul local = 30 octeți + nume + extra; datele trebuie să înceapă
        # la un multiplu de 4, altfel semnarea/încărcarea se plângă.
        padding = (-(30 + len(new_name.encode('utf-8')))) % 4
        out.extra = b'\x00' * padding
    dst_zip.writestr(out, data)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--mine-dex', required=True, help='dex-ul compilat din codul RoTvEm')
    ap.add_argument('--manifest', required=True, help='AndroidManifest.xml patchat')
    ap.add_argument('--original', required=True, help='APK-ul original TVRON GO v1.7')
    ap.add_argument('--out', required=True, help='APK-ul de ieșire (nesemnat)')
    ap.add_argument('--banner', help='PNG 320x180 pus peste o resursă drawable nefolosită')
    args = ap.parse_args()

    # Resursa drawable ale cărei fișiere le înlocuim cu banner-ul.
    banner_name = 'abc_scrubber_control_off_mtrl_alpha.png'

    original = zipfile.ZipFile(args.original)

    # 1. Dex-urile originale, redenumite classes2..classesN.
    original_dexes = sorted(
        (n for n in original.namelist()
         if n.startswith('classes') and n.endswith('.dex')),
        key=dex_sort_key,
    )
    renamed = {name: 'classes%d.dex' % (i + 2) for i, name in enumerate(original_dexes)}
    print('    dex originale: %s' % ', '.join(
        '%s -> %s' % (k, v) for k, v in zip(original_dexes, renamed.values())))

    # 2. Ce păstrăm din original, afară de dex-uri, manifest și semnătură.
    keep = [n for n in original.namelist()
            if not n.startswith('classes') or not n.endswith('.dex')]
    keep = [n for n in keep
            if n != 'AndroidManifest.xml'
            and not n.startswith('META-INF/')
            and not n.startswith('kotlin/')
            and not n.startswith('okhttp3/')
            and n != 'DebugProbesKt.bin']

    banner_files = [n for n in keep if n.endswith('/' + banner_name)]
    if args.banner and banner_files:
        with open(args.banner, 'rb') as fh:
            banner = fh.read()
        keep = [n for n in keep if not n.endswith('/' + banner_name)]
        print('    banner 320x180 pus peste %d fișiere %s' % (len(banner_files), banner_name))
    else:
        banner = None
    print('    resurse + assets păstrate din original: %d intrări' % len(keep))

    with zipfile.ZipFile(args.out, 'w', zipfile.ZIP_DEFLATED) as out:
        with open(args.manifest, 'rb') as fh:
            manifest = fh.read()
        # Manifestul primul, ca de obicei.
        info = zipfile.ZipInfo('AndroidManifest.xml', (1980, 1, 1, 0, 0, 0))
        info.compress_type = zipfile.ZIP_DEFLATED
        out.writestr(info, manifest)

        # Dex-ul RoTvEm devine classes.dex (primul), apoi cele originale.
        with open(args.mine_dex, 'rb') as fh:
            mine = fh.read()
        info = zipfile.ZipInfo('classes.dex', (1980, 1, 1, 0, 0, 0))
        info.compress_type = zipfile.ZIP_DEFLATED
        out.writestr(info, mine)

        for old, new in renamed.items():
            copy_entry(original, out, old, new)

        for name in keep:
            copy_entry(original, out, name)

        if banner is not None:
            for name in banner_files:
                info = zipfile.ZipInfo(name, (1980, 1, 1, 0, 0, 0))
                info.compress_type = zipfile.ZIP_DEFLATED
                out.writestr(info, banner)

    original.close()
    size = os.path.getsize(args.out)
    print('    %s: %.2f MiB (%d octeți)' % (
        os.path.basename(args.out), size / 1048576.0, size))
    return 0


if __name__ == '__main__':
    sys.exit(main())
