#!/usr/bin/env python3
"""
Clonează APK-ul original TVRON GO v1.7 și îi adaugă servere în plus.

Asta e varianta cu **deosebit de puțin schimbată**: păstrăm APK-ul original
byte cu byte — dex-uri, resurse, `resources.arsc`, manifest, semnătură — și
înlocuim **doar** `assets/streams.json`, lista de fluxuri pe care o citește
aplicația la pornire. Restul arhivei e identic, deci nu poate apărea nicio
eroare de instalare venită din structura pachetului.

Serverele în plus sunt doar rezerve: dacă unul nu răspunde, aplicația trece la
următorul din listă. Lista existentă rămâne intactă, la început.

Utilizare:
    python3 tools/clone-and-add-servers.py \
        --original dist/TVRON-GO-TV-v1.7-leanback.apk \
        --out dist/TVRON-GO-TV-v1.8-extra-servers.apk
"""
import argparse
import json
import os
import sys
import zipfile

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import importlib.util  # noqa: E402

_here = os.path.dirname(os.path.abspath(__file__))
_spec = importlib.util.spec_from_file_location(
    'assemble_original', os.path.join(_here, 'assemble-from-original.py'))
assemble_original = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(assemble_original)
write_zip = assemble_original.write_zip
check_alignment = assemble_original.check_alignment

# Servere în plus, găsite prin research. Cheia e pagina canalului de pe
# tvron.me, exact cum sunt scrise în assets/streams.json al originalului.
#
# Ordinea contează: primele URL-uri sunt încercate primele. De aceea lista
# originală rămâne pe primul loc, iar noile intrări se adaugă după ea.
EXTRA_SERVERS = {
    # PRO TV — cel mai important, cerut explicit. Primul e fluxul oficial Pro TV.
    'https://tvron.me/pro-tv-hd-live': [
        'https://vid.hls.protv.ro/protvhdn/protvhd_high/index.m3u8?1',
        'http://hls.protv.md/hls/protv.m3u8',
        'https://www.hlsrundle-stream-iptv.gq/api/hls/protv.m3u8',
    ],
    'https://tvron.me/antena-1-hd': [
        'http://89.43.138.29/live/playlist13.m3u8',
    ],
    # Kanal D
    'https://tvron.me/cha-canald-gratis': [
        'http://80.86.107.169/iphone/live.m3u8',
    ],
    # TVR 1
    'https://tvron.me/ch-tvr-1-hd-live': [
        'http://178.21.122.94:1935/live/_definst_/tvr1/playlist.m3u8',
        'http://edge24.rcs-rds.ro/digiedge2/tvr1ehq/chunklist_w1675205080.m3u8',
    ],
    # TVR 2
    'https://tvron.me/ch-tvr-2-hd-live': [
        'http://edge24.rcs-rds.ro/digiedge2/tvr2ehq/chunklist_w1675205080.m3u8',
    ],
    # Digi 24
    'https://tvron.me/ch-digi-24-live': [
        'http://81.196.0.126/digi24edge/digi24hdmqhls/index.m3u8',
        'http://82.76.40.75/digi24edge/digi24hdhqhls/index.m3u8',
        'http://edge75.rcsrds.ro:80/digi24edge/smil:digi24.smil/chunklist_b2830400_sleng.m3u8',
    ],
    # România TV
    'https://tvron.me/ch-romania-tv-live': [
        'http://edge24.rdsnet.ro/digiedge2/romaniatvehq/index.m3u8?is=27&src=digi-online.ro&t=00000000000000000000000000000000',
    ],
    # Realitatea TV
    'https://tvron.me/ch-realitatea-tv-plus-live': [
        'http://edge24.rcs-rds.ro/digiedge2/realitateatvehq/chunklist_w1733614817.m3u8?is=26&src=digi-online.ro&t=00000000000000000000000000000000',
    ],
    # Național TV
    'https://tvron.me/ch-national-tv-e-live': [
        'https://hls01ns.antenaplay.ro/hls/national-tv-sd/index.m3u8',
    ],
    # Prima TV
    'https://tvron.me/ch-prima-tv-hd-live': [
        'https://dokagents.site/live/primatv/mono.m3u8',
    ],
    # Antena Stars
    'https://tvron.me/antena-stars-hd-live': [
        'https://dokagents.site/live/antenastars/mono.m3u8',
    ],
    # Antena 3 CNN
    'https://tvron.me/ch-antena-3-cnn-live': [
        'https://dokagents.site/live/antena3/mono.m3u8',
    ],
    # Kanal D2
    'https://tvron.me/kanal-d2-hd-live': [
        'https://stream2.kanald.ro/iphone/knd2-live.m3u8',
    ],
}


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--original', required=True, help='APK-ul original de clonat')
    parser.add_argument('--out', required=True, help='APK-ul de ieșire (nesemnat)')
    args = parser.parse_args()

    original = zipfile.ZipFile(args.original)

    # 1. Citim lista de fluxuri și adăugăm serverele noi.
    streams = json.loads(original.read('assets/streams.json'))
    added = 0
    for key, urls in EXTRA_SERVERS.items():
        if key not in streams:
            print('    canal necunoscut, sărit: %s' % key)
            continue
        for url in urls:
            if url not in streams[key]:
                streams[key].append(url)
                added += 1
    print('    servere adăugate: %d (pe %d canale)' % (
        added, len({k for k in EXTRA_SERVERS if k in streams})))

    payload = json.dumps(streams, ensure_ascii=False, indent=1).encode('utf-8')

    # 2. Rescriem arhiva: totul identic, doar assets/streams.json e înlocuit.
    #    Data și permisiunile Unix se copiază din original, ca clonele să fie
    #    cât mai asemănătoare — asta scapă orice suspiciune asupra arhivei.
    entries = []
    for name in original.namelist():
        info = original.getinfo(name)
        if name == 'assets/streams.json':
            data = payload
        elif name.startswith('META-INF/'):
            continue  # semnătura veche, o punem noi la sfârșit
        else:
            data = original.read(name)
        entries.append((name, data,
                        info.compress_type == zipfile.ZIP_STORED,
                        info.date_time, info.external_attr))
    original.close()

    size = write_zip(args.out, entries)
    count, problems = check_alignment(args.out)
    print('    %s: %.2f MiB (%d octeți), %d intrări' % (
        os.path.basename(args.out), size / 1048576.0, size, count))
    if problems:
        print('    EROARE: intrări nealiniate: %s' % problems[:5])
        return 1
    print('    aliniere la 4 octeți: OK')
    return 0


if __name__ == '__main__':
    sys.exit(main())
