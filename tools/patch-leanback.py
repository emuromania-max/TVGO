#!/usr/bin/env python3
"""
Adaugă suportul Android TV (categoria LEANBACK_LAUNCHER) într-un APK deja compilat.

Aplicațiile făcute pentru telefon (ca TVRON-GO-v1.7-debug.apk) rulează pe
televizor, dar nu apar în lansatorul Android TV: lansatorul TV listează doar
activitățile care au categoria `android.intent.category.LEANBACK_LAUNCHER`.

Scriptul:
  1. citește AndroidManifest.xml (format binar AXML) din APK
  2. adaugă `<category android:name="android.intent.category.LEANBACK_LAUNCHER"/>`
     în intent-filter-ul MAIN/LAUNCHER al activității de lansare
  3. adaugă `uses-feature` cu `required="false"` pentru touchscreen și leanback
  4. rescrie APK-ul păstrând resursele, dex-urile și asset-urile neatinse
  5. șterge semnătura veche și semnează cu cheia de debug

Utilizare:
    KEYSTORE=... APKSIGNER=... python3 tools/patch-leanback.py \
        TVRON-GO-v1.7-debug.apk dist/TVRON-GO-TV-v1.7-leanback.apk
"""
import os
import struct
import subprocess
import sys
import zipfile
import zlib

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from axml import Axml, Attribute, Element, NO_ENTRY, TYPE_INT_BOOLEAN, TYPE_STRING  # noqa: E402

ANDROID_NS = 'http://schemas.android.com/apk/res/android'

LEANBACK_CATEGORY = 'android.intent.category.LEANBACK_LAUNCHER'
LAUNCHER_CATEGORY = 'android.intent.category.LAUNCHER'
MAIN_ACTION = 'android.intent.action.MAIN'

SIGNATURE_NAMES = ('META-INF/MANIFEST.MF',)
SIGNATURE_SUFFIXES = ('.SF', '.RSA', '.DSA', '.EC')


# --------------------------------------------------------------------- AXML

def closing_map(axml):
    """Pentru fiecare element deschis, indexul etichetei sale de închidere."""
    stack = []
    result = {}
    for index, node in enumerate(axml.nodes):
        if isinstance(node, Element):
            if node.closing:
                if stack:
                    result[stack.pop()] = index
            else:
                stack.append(index)
    return result


def launcher_categories(axml):
    """
    Etichetele de închidere ale elementelor `category` cu LAUNCHER,
    din intent-filter-ele care conțin acțiunea MAIN.

    Noua categorie se inserează imediat după ele, ca frate, nu ca copil.
    """
    nodes = axml.nodes
    closings = closing_map(axml)
    result = []
    index = 0
    while index < len(nodes):
        node = nodes[index]
        if isinstance(node, Element) and not node.closing and axml.s(node.name) == 'intent-filter':
            children = []
            depth = 1
            cursor = index + 1
            while cursor < len(nodes) and depth > 0:
                child = nodes[cursor]
                if isinstance(child, Element):
                    if child.closing:
                        depth -= 1
                    else:
                        depth += 1
                        children.append(cursor)
                cursor += 1
            has_main = any(axml.s(nodes[c].name) == 'action'
                           and axml.value(nodes[c], 'name') == MAIN_ACTION
                           for c in children)
            launchers = [c for c in children if axml.s(nodes[c].name) == 'category'
                         and axml.value(nodes[c], 'name') == LAUNCHER_CATEGORY]
            if has_main and launchers:
                result.append(closings[launchers[0]])
            index = cursor
        index += 1
    return result


def make_element(axml, name, attributes, line=1):
    """
    Construiește (start, end) pentru un element cu atribute în namespace-ul android.

    Elementele din AXML nu au namespace (`ns` = -1); doar atributele sunt în
    namespace-ul android. Dacă elementul primește namespace, parser-ul Android
    nu-l mai recunoaște ca element de manifest.
    """
    ns_index = NO_ENTRY
    built = []
    for attr_name, value, is_boolean in attributes:
        name_index = axml.si(attr_name)
        if is_boolean:
            raw = NO_ENTRY
            data_type = TYPE_INT_BOOLEAN
            data = 0xFFFFFFFF if value else 0
        else:
            raw = axml.si(value)
            data_type = TYPE_STRING
            data = raw
        built.append(Attribute(ns_index, name_index, raw, data_type, data))
    name_index = axml.si(name)
    return [Element(ns_index, name_index, built, line),
            Element(ns_index, name_index, [], line, closing=True)]


def patch_manifest(data):
    """Întoarce manifestul patchat (bytes AXML)."""
    axml = Axml(data)

    filters = launcher_categories(axml)
    if not filters:
        raise SystemExit('Nu am găsit niciun intent-filter MAIN/LAUNCHER în manifest.')

    has_leanback = any(isinstance(n, Element) and not n.closing
                       and axml.s(n.name) == 'category'
                       and axml.value(n, 'name') == LEANBACK_CATEGORY
                       for n in axml.nodes)
    added = 0
    if not has_leanback:
        for closing_index in filters:
            nodes = make_element(axml, 'category', [('name', LEANBACK_CATEGORY, False)])
            axml.insert_after(axml.nodes[closing_index], nodes)
            added += 1
    print('  categorii LEANBACK_LAUNCHER adăugate: %d' % added)

    manifest = axml.elements('manifest')
    if manifest:
        existing = {axml.value(e, 'name') for e in axml.elements('uses-feature')}
        extras = []
        for feature in ('android.hardware.touchscreen', 'android.software.leanback'):
            if feature not in existing:
                extras += make_element(axml, 'uses-feature',
                                       [('name', feature, False), ('required', False, True)])
        if extras:
            anchor = axml.elements('application')
            if anchor:
                axml.insert_before(anchor[0], extras)
            else:
                axml.insert_before(axml.nodes[-1], extras)
            print('  uses-feature adăugate: touchscreen, leanback (required=false)')

    return axml.encode()


# ---------------------------------------------------------------------- ZIP

def _dos_datetime(info):
    date_time = info.date_time
    if date_time[0] < 1980:
        date_time = (1980, 1, 1, 0, 0, 0)
    dos_date = ((date_time[0] - 1980) << 9) | (date_time[1] << 5) | date_time[2]
    dos_time = (date_time[3] << 11) | (date_time[4] << 5) | (date_time[5] // 2)
    return dos_time, dos_date


def rebuild_apk(source, target, new_manifest):
    """Rescrie APK-ul cu noul manifest, păstrând alinierea la 4 octeți."""
    with zipfile.ZipFile(source) as z:
        infos = z.infolist()
        entries = []
        for info in infos:
            if info.filename in SIGNATURE_NAMES or info.filename.endswith(SIGNATURE_SUFFIXES):
                continue
            if info.filename == 'AndroidManifest.xml':
                payload = new_manifest
                method = info.compress_type
            else:
                payload = z.read(info.filename)
                method = info.compress_type
            entries.append((info, payload, method))

    out = bytearray()
    central = []
    offset = 0
    for info, payload, method in entries:
        name = info.filename.encode('utf-8')
        dos_time, dos_date = _dos_datetime(info)
        crc = zlib.crc32(payload) & 0xFFFFFFFF
        if method == zipfile.ZIP_STORED:
            stored = payload
        else:
            compressor = zlib.compressobj(6, zlib.DEFLATED, -15)
            stored = compressor.compress(payload) + compressor.flush()
        extra = info.extra or b''
        header_size = 30 + len(name) + len(extra)
        if method == zipfile.ZIP_STORED:
            # Datele necomprimate trebuie aliniate la 4 octeți (Android 11+).
            padding = (-(offset + header_size)) % 4
            extra = extra + b'\x00' * padding
            header_size += padding
        out += struct.pack('<IHHHHHIIIHH', 0x04034b50, 20, 0, method,
                           dos_time, dos_date, crc, len(stored), len(payload),
                           len(name), len(extra))
        out += name
        out += extra
        out += stored
        central.append((info, name, dos_time, dos_date, crc, len(stored), len(payload),
                        method, offset, extra))
        offset += header_size + len(stored)

    central_start = len(out)
    for (info, name, dos_time, dos_date, crc, csize, usize, method,
         local_offset, extra) in central:
        out += struct.pack('<IHHHHHHIIIHHHHHII', 0x02014b50, 20, 20, 0, method,
                           dos_time, dos_date, crc, csize, usize,
                           len(name), len(extra), 0, 0, info.internal_attr,
                           info.external_attr, local_offset)
        out += name
        out += extra
    central_size = len(out) - central_start
    out += struct.pack('<IHHHHIIH', 0x06054b50, 0, 0, len(central), len(central),
                       central_size, central_start, 0)

    directory = os.path.dirname(os.path.abspath(target))
    if directory:
        os.makedirs(directory, exist_ok=True)
    with open(target, 'wb') as handle:
        handle.write(bytes(out))
    return len(out)


# --------------------------------------------------------------------- main

def main():
    if len(sys.argv) < 3:
        print(__doc__)
        return 2
    source, target = sys.argv[1], sys.argv[2]
    keystore = os.environ.get('KEYSTORE', '')
    apksigner = os.environ.get('APKSIGNER', '')
    java = os.environ.get('JAVA_BIN', 'java')

    print('Citesc %s' % source)
    with zipfile.ZipFile(source) as z:
        original = z.read('AndroidManifest.xml')
    patched = patch_manifest(original)
    print('  manifest binar: %d -> %d bytes' % (len(original), len(patched)))

    size = rebuild_apk(source, target, patched)
    print('  APK rescris: %d bytes (%d intrari)' % (size, len(zipfile.ZipFile(target).namelist())))

    if apksigner and keystore:
        print('Semnez %s' % target)
        subprocess.run([java, '-jar', apksigner, 'sign',
                        '--ks', keystore, '--ks-pass', 'pass:android',
                        '--key-pass', 'pass:android', target], check=True)
    print('Gata: %s' % target)
    return 0


if __name__ == '__main__':
    sys.exit(main())
