#!/usr/bin/env python3
"""Build TVRomania from the inherited TVRON base, TV sources and branding."""
import argparse
import os
import sys
import zipfile

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), '../..'))
sys.path.insert(0, os.path.join(ROOT, 'tools'))
from axml import Axml, Attribute, Element, NO_ENTRY, TYPE_STRING, TYPE_INT_DEC, TYPE_INT_BOOLEAN
from apk_zip import write_zip, check_alignment
import manifest_utils
import original_patch

NS = 'http://schemas.android.com/apk/res/android'
PACKAGE = 'com.tvrongo.tvgotv'  # unchanged: upgrades TVGO TV in place
HOME = 'com.tvrongo.app.ui.TvHomeActivity'
PLAYER = 'com.tvrongo.app.ui.TvPlayerActivity'


def put(xml, element, name, value):
    attr = xml.attr(element, name, NS)
    assert attr is not None, (name, xml.s(element.name))
    idx = xml.si(value)
    attr.raw_value = idx
    attr.data_type = TYPE_STRING
    attr.data = idx


def add_banner(xml, app):
    # Reuse ExoPlayer's edit-mode-only logo resource (not used during playback).
    # The anydpi vector is replaced with our 320x180 TVRomania banner.
    name_idx = xml.si('banner')
    if name_idx >= len(xml.res_ids): xml.res_ids.extend([0] * (name_idx + 1 - len(xml.res_ids)))
    xml.res_ids[name_idx] = 0x010103f2  # android.R.attr.banner
    banner = Attribute(xml.si(NS), name_idx, NO_ENTRY, 0x01, 0x7f08008a)
    for i, attr in enumerate(app.attributes):
        resid = xml.res_ids[attr.name] if 0 <= attr.name < len(xml.res_ids) else 0
        if resid > 0x010103f2:
            app.attributes.insert(i, banner)
            break
    else:
        app.attributes.append(banner)


def patch_manifest(blob):
    xml = Axml(original_patch.patch_manifest(blob))
    manifest = xml.elements('manifest')[0]
    manifest_utils.set_plain_attr(xml, manifest, 'package', PACKAGE)
    put(xml, manifest, 'versionName', '1.1')
    code = xml.attr(manifest, 'versionCode', NS)
    code.raw_value = NO_ENTRY
    code.data_type = TYPE_INT_DEC
    code.data = 2  # update over TVGO TV 1.0
    app = xml.elements('application')[0]
    put(xml, app, 'label', 'TVRomania')
    add_banner(xml, app)
    activities = xml.elements('activity')
    home = [a for a in activities if xml.value(a, 'name', NS) == 'com.tvrongo.app.ui.MainActivity']
    player = [a for a in activities if xml.value(a, 'name', NS) == 'com.tvrongo.app.ui.ServerPlayerActivity']
    alias = [a for a in xml.elements('activity-alias') if xml.value(a, 'name', NS) == 'com.tvrongo.app.ui.PlayerActivity']
    assert len(home) == len(player) == len(alias) == 1
    put(xml, home[0], 'name', HOME)
    add_banner(xml, home[0])
    put(xml, player[0], 'name', PLAYER)
    put(xml, alias[0], 'targetActivity', PLAYER)
    closing = manifest_utils.closing_index_map(xml)
    home_close = xml.nodes[closing[xml.nodes.index(home[0])]]
    n = xml.si('activity')
    other = Element(NO_ENTRY, n, [
        Attribute(xml.si(NS), xml.si('name'), xml.si('com.tvrongo.app.ui.MainActivity'), TYPE_STRING, xml.si('com.tvrongo.app.ui.MainActivity')),
        Attribute(xml.si(NS), xml.si('exported'), NO_ENTRY, TYPE_INT_BOOLEAN, 0),
    ])
    xml.insert_after(home_close, [other, Element(NO_ENTRY, n, [], closing=True)])
    manifest_utils.repoint_strings(xml, {
        'com.tvrongo.app.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION': PACKAGE + '.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION',
        'com.tvrongo.app.androidx-startup': PACKAGE + '.androidx-startup',
    })
    return xml.encode()


def main():
    p = argparse.ArgumentParser()
    p.add_argument('--base', required=True)
    p.add_argument('--extension', required=True)
    p.add_argument('--branding-apk', required=True)
    p.add_argument('--branding-dir', required=True)
    p.add_argument('--out', required=True)
    args = p.parse_args()
    entries = []
    seen = set()
    assets = {
        'assets/streams.json': os.path.join(ROOT, 'assets/streams.json'),
        'assets/channels_fallback.json': os.path.join(ROOT, 'assets/channels_fallback.json'),
    }
    with zipfile.ZipFile(args.base) as z, zipfile.ZipFile(args.branding_apk) as branding:
        assert 'classes7.dex' in z.namelist() and 'classes8.dex' not in z.namelist()
        for info in z.infolist():
            name = info.filename
            if name.startswith('META-INF/'): continue
            content = z.read(name)
            if name == 'AndroidManifest.xml': content = patch_manifest(content)
            elif name == 'classes6.dex': content = original_patch.patch_player_class(content, defer_start_load=True)
            elif name in assets:
                with open(assets[name], 'rb') as f: content = f.read()
                seen.add(name)
            elif name == 'res/drawable/ic_launcher_foreground.xml':
                content = branding.read('res/drawable/ic_launcher_foreground.xml')
            elif name == 'res/drawable-anydpi-v21/exo_edit_mode_logo.xml':
                content = branding.read('res/drawable/exo_edit_mode_logo.xml')
            elif name.startswith('res/mipmap-') and name.endswith(('/ic_launcher.png', '/ic_launcher_round.png')):
                path = os.path.join(args.branding_dir, 'legacy', name.removeprefix('res/'))
                with open(path, 'rb') as f: content = f.read()
            entries.append((name, content, info.compress_type == zipfile.ZIP_STORED, info.date_time, info.external_attr))
        for name, path in assets.items():
            if name not in seen:
                with open(path, 'rb') as f: entries.append((name, f.read(), False))
        with open(args.extension, 'rb') as f: entries.append(('classes8.dex', f.read(), False))
    write_zip(args.out, entries)
    _, errors = check_alignment(args.out)
    assert not errors, errors

if __name__ == '__main__':
    main()
