#!/usr/bin/env python3
"""Create a side-by-side TV variant from the unchanged tvgov1++ APK."""
import argparse
import importlib.util
import os
import sys
import zipfile

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), '../..'))
sys.path.insert(0, os.path.join(ROOT, 'tools'))
from axml import Axml, Attribute, Element, NO_ENTRY, TYPE_STRING, TYPE_INT_DEC, TYPE_INT_BOOLEAN


def module(name, path):
    spec = importlib.util.spec_from_file_location(name, os.path.join(ROOT, path))
    result = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(result)
    return result

assembler = module('assembler_tv', 'tools/assemble-from-original.py')
manifest_util = module('manifest_util_tv', 'tools/patch-manifest-roTvEm.py')
NS = 'http://schemas.android.com/apk/res/android'
PACKAGE = 'com.tvrongo.tvgotv'
HOME = 'com.tvrongo.app.ui.TvHomeActivity'
PLAYER = 'com.tvrongo.app.ui.TvPlayerActivity'


def put(xml, element, name, value):
    attr = xml.attr(element, name, NS)
    assert attr is not None, (name, xml.s(element.name))
    idx = xml.si(value)
    attr.raw_value = idx
    attr.data_type = TYPE_STRING
    attr.data = idx


def patch_manifest(blob):
    xml = Axml(blob)
    manifest = xml.elements('manifest')[0]
    manifest_util.set_plain_attr(xml, manifest, 'package', PACKAGE)
    put(xml, manifest, 'versionName', 'TV 1.0')
    code = xml.attr(manifest, 'versionCode', NS)
    code.raw_value = NO_ENTRY
    code.data_type = TYPE_INT_DEC
    code.data = 1
    app = xml.elements('application')[0]
    put(xml, app, 'label', 'TVGO TV')
    activities = xml.elements('activity')
    home = [a for a in activities if xml.value(a, 'name', NS) == 'com.tvrongo.app.ui.MainActivity']
    player = [a for a in activities if xml.value(a, 'name', NS) == 'com.tvrongo.app.ui.ServerPlayerActivity']
    alias = [a for a in xml.elements('activity-alias') if xml.value(a, 'name', NS) == 'com.tvrongo.app.ui.PlayerActivity']
    assert len(home) == len(player) == len(alias) == 1
    put(xml, home[0], 'name', HOME)
    put(xml, player[0], 'name', PLAYER)
    put(xml, alias[0], 'targetActivity', PLAYER)
    # Retain the old screen for internal intents, without a launcher filter.
    closing = manifest_util.closing_index_map(xml)
    home_close = xml.nodes[closing[xml.nodes.index(home[0])]]
    n = xml.si('activity')
    other = Element(NO_ENTRY, n, [
        Attribute(xml.si(NS), xml.si('name'), xml.si('com.tvrongo.app.ui.MainActivity'), TYPE_STRING, xml.si('com.tvrongo.app.ui.MainActivity')),
        Attribute(xml.si(NS), xml.si('exported'), NO_ENTRY, TYPE_INT_BOOLEAN, 0),
    ])
    xml.insert_after(home_close, [other, Element(NO_ENTRY, n, [], closing=True)])
    manifest_util.repoint_strings(xml, {
        'com.tvrongo.app.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION': PACKAGE + '.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION',
        'com.tvrongo.app.androidx-startup': PACKAGE + '.androidx-startup',
    })
    return xml.encode()


def main():
    p = argparse.ArgumentParser()
    p.add_argument('--base', required=True)
    p.add_argument('--extension', required=True)
    p.add_argument('--out', required=True)
    args = p.parse_args()
    entries = []
    with zipfile.ZipFile(args.base) as z:
        for info in z.infolist():
            if info.filename.startswith('META-INF/'): continue
            content = z.read(info.filename)
            if info.filename == 'AndroidManifest.xml': content = patch_manifest(content)
            if info.filename == 'classes8.dex':
                with open(args.extension, 'rb') as f: content = f.read()
            entries.append((info.filename, content, info.compress_type == zipfile.ZIP_STORED,
                            info.date_time, info.external_attr))
    assembler.write_zip(args.out, entries)
    _, errors = assembler.check_alignment(args.out)
    assert not errors, errors

if __name__ == '__main__':
    main()
