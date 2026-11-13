#!/usr/bin/env python3
"""Patch minimal pentru TVRON GO v1.7: manifest, final flag, dex nou.

Pastreaza packageId com.tvrongo.app, activitatile, resursele si datele
originale. Alias-ul redirectioneaza Intent-urile explicite catre extensia
PlayerActivity. Nu modifica clasele originalului in afara flag-ului final.
"""
import argparse
import hashlib
import os
import struct
import sys
import zipfile
import zlib

sys.path.insert(0, os.path.dirname(__file__))
from axml import Axml, Attribute, Element, NO_ENTRY, TYPE_STRING, TYPE_INT_DEC
from importlib.util import module_from_spec, spec_from_file_location
spec = spec_from_file_location('assembler', os.path.join(os.path.dirname(__file__), 'assemble-from-original.py'))
assembler = module_from_spec(spec)
spec.loader.exec_module(assembler)

ORIGINAL = 'com.tvrongo.app.ui.PlayerActivity'
EXTENDED = 'com.tvrongo.app.ui.ServerPlayerActivity'
NS = 'http://schemas.android.com/apk/res/android'


def put_attr(xml, element, name, value):
    attribute = xml.attr(element, name, NS)
    if attribute is None:
        name_index = xml.si(name)
        attribute = Attribute(xml.si(NS), name_index, NO_ENTRY, TYPE_STRING, 0)
        element.attributes.append(attribute)
    index = xml.si(value)
    attribute.raw_value = index
    attribute.data_type = TYPE_STRING
    attribute.data = index


def patch_manifest(blob):
    xml = Axml(blob)
    activities = [node for node in xml.elements('activity')
                  if xml.value(node, 'name', NS) == ORIGINAL]
    assert len(activities) == 1, 'Activitatea originala lipseste sau este ambigua'
    node = activities[0]
    # Activitatea adevarata devine subclasa. Alias-ul poarta numele ORIGINAL,
    # asa incat Intent-urile explicite din MainActivity raman compatibile.
    put_attr(xml, node, 'name', EXTENDED)
    alias_name = xml.si('activity-alias')
    target_index = xml.si('targetActivity')
    if target_index >= len(xml.res_ids):
        xml.res_ids.extend([0] * (target_index - len(xml.res_ids) + 1))
    xml.res_ids[target_index] = 0x01010202  # android.R.attr.targetActivity
    alias = Element(NO_ENTRY, alias_name, [
        Attribute(xml.si(NS), xml.si('name'), xml.si(ORIGINAL), TYPE_STRING, xml.si(ORIGINAL)),
        Attribute(xml.si(NS), target_index, xml.si(EXTENDED), TYPE_STRING, xml.si(EXTENDED)),
        Attribute(xml.si(NS), xml.si('exported'), NO_ENTRY, 0x12, 0),
    ])
    end = Element(NO_ENTRY, alias_name, [], closing=True)
    xml.insert_after(xml.nodes[xml.nodes.index(node) + 1], [alias, end])
    manifest = xml.elements('manifest')[0]
    version = xml.attr(manifest, 'versionCode', NS)
    version.raw_value = NO_ENTRY
    version.data_type = TYPE_INT_DEC
    version.data = 12  # update peste 1++.2 (11): surse suplimentare selectabile
    put_attr(xml, manifest, 'versionName', '1++.3')
    return xml.encode()


def patch_player_class(blob):
    dex = bytearray(blob)
    def u32(offset): return struct.unpack_from('<I', dex, offset)[0]
    strings = []
    for index in range(u32(0x38)):
        offset = u32(u32(0x3c) + index * 4)
        while dex[offset] & 0x80: offset += 1
        offset += 1
        end = dex.index(0, offset)
        strings.append(dex[offset:end].decode('utf-8', 'replace'))
    types = [strings[u32(u32(0x44) + i * 4)] for i in range(u32(0x40))]
    target = 'L' + ORIGINAL.replace('.', '/') + ';'
    count = 0
    for index in range(u32(0x60)):
        offset = u32(0x64) + index * 32
        if types[u32(offset)] != target: continue
        flags = u32(offset + 4)
        assert flags & 0x10, 'PlayerActivity nu mai este final'
        struct.pack_into('<I', dex, offset + 4, flags & ~0x10)
        count += 1
    assert count == 1, 'PlayerActivity lipseste din classes6.dex'
    dex[12:32] = hashlib.sha1(dex[32:]).digest()
    struct.pack_into('<I', dex, 8, zlib.adler32(dex[12:]) & 0xffffffff)
    return bytes(dex)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--original', required=True)
    ap.add_argument('--extension-dex', required=True)
    ap.add_argument('--extra-asset', default=None,
                    help='streams_extra.json de inclus in assets (surse suplimentare)')
    ap.add_argument('--out', required=True)
    args = ap.parse_args()
    with zipfile.ZipFile(args.original) as base:
        names = base.namelist()
        assert 'classes7.dex' in names and 'classes8.dex' not in names
        assert 'assets/streams_extra.json' not in names
        entries = []
        for info in base.infolist():
            name = info.filename
            if name.startswith('META-INF/'): continue
            data = base.read(name)
            if name == 'AndroidManifest.xml': data = patch_manifest(data)
            if name == 'classes6.dex': data = patch_player_class(data)
            entries.append((name, data, info.compress_type == zipfile.ZIP_STORED,
                            info.date_time, info.external_attr))
        with open(args.extension_dex, 'rb') as handle:
            entries.append(('classes8.dex', handle.read(), False))
        if args.extra_asset:
            with open(args.extra_asset, 'rb') as handle:
                entries.append(('assets/streams_extra.json', handle.read(), False))
    assembler.write_zip(args.out, entries)
    _, errors = assembler.check_alignment(args.out)
    assert not errors, errors
    print('Patch: manifest (alias + versiune), classes6.dex (final), classes8.dex (selector), assets/streams_extra.json')


if __name__ == '__main__':
    main()
