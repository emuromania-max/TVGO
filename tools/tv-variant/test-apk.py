#!/usr/bin/env python3
"""Offline structural checks, not an on-device or live-stream test."""
import hashlib
import os
import subprocess
import sys
import zipfile
from pathlib import Path
sys.path.insert(0, 'tools')
from axml import Axml
from dexrefs import parse_dex, u4
from apk_zip import check_alignment
import original_patch

basepath, path = 'vendor/tvron-original.zip', 'dist/TVRomania.apk'
assert hashlib.sha256(Path(basepath).read_bytes()).hexdigest() == 'da2c84ecff7543300b51b1363c0b5476854b744179fba0676e871be45837244c'
with zipfile.ZipFile(basepath) as base, zipfile.ZipFile(path) as apk:
    assert apk.testzip() is None
    def entries(z): return {n for n in z.namelist() if not n.startswith('META-INF/')}
    assert entries(apk) == entries(base) | {'assets/streams.json', 'assets/channels_fallback.json', 'classes8.dex'}
    modified = {'AndroidManifest.xml', 'classes6.dex', 'assets/streams.json', 'assets/channels_fallback.json',
                'res/drawable/ic_launcher_foreground.xml', 'res/drawable-anydpi-v21/exo_edit_mode_logo.xml'}
    modified |= {n for n in entries(base) if n.startswith('res/mipmap-') and n.endswith(('/ic_launcher.png', '/ic_launcher_round.png'))}
    assert len([n for n in modified if n.endswith('.png')]) == 10
    for n in entries(base) - modified:
        assert base.read(n) == apk.read(n), n
    assert apk.read('classes6.dex') == original_patch.patch_player_class(base.read('classes6.dex'), defer_start_load=True)
    for name in ('streams.json', 'channels_fallback.json'):
        assert apk.read('assets/' + name) == Path('assets/' + name).read_bytes()
    for name in modified:
        if name.endswith('.png'):
            assert apk.read(name) == Path('build/tvromania/branding/legacy/' + name.removeprefix('res/')).read_bytes()
    xml = Axml(apk.read('AndroidManifest.xml'))
    ns = 'http://schemas.android.com/apk/res/android'
    manifest, app = xml.elements('manifest')[0], xml.elements('application')[0]
    assert xml.value(manifest, 'package') == 'com.tvrongo.tvgotv'
    assert xml.value(manifest, 'versionName', ns) == '1.1'
    assert xml.attr(manifest, 'versionCode', ns).data == 2
    assert xml.value(app, 'label', ns) == 'TVRomania'
    assert xml.attr(app, 'banner', ns).data == 0x7f08008a
    activities = [xml.value(x, 'name', ns) for x in xml.elements('activity')]
    assert all('com.tvrongo.app.ui.' + n in activities for n in ('TvHomeActivity', 'TvPlayerActivity', 'MainActivity'))
    home = next(x for x in xml.elements('activity') if xml.value(x, 'name', ns) == 'com.tvrongo.app.ui.TvHomeActivity')
    assert xml.attr(home, 'banner', ns).data == 0x7f08008a
    alias = [x for x in xml.elements('activity-alias') if xml.value(x, 'name', ns) == 'com.tvrongo.app.ui.PlayerActivity']
    assert len(alias) == 1 and xml.value(alias[0], 'targetActivity', ns) == 'com.tvrongo.app.ui.TvPlayerActivity'
    assert 'com.tvrongo.tvgotv.androidx-startup' in [xml.value(x, 'authorities', ns) for x in xml.elements('provider')]
    dex = apk.read('classes8.dex')
    assert hashlib.sha1(dex[32:]).digest() == dex[12:32]
    parsed = parse_dex(dex)
    defined = {parsed['types'][u4(dex, u4(dex, 0x64) + 32 * i)] for i in range(u4(dex, 0x60))}
    for cls in ('TvHomeActivity', 'TvPlayerActivity', 'TvChannelList', 'TvCatalog', 'TvSources', 'TvGuide'):
        assert 'Lcom/tvrongo/app/ui/' + cls + ';' in defined, cls
    assert 'Lcom/tvrongo/app/ui/PlayerActivity;' not in defined
    assert b'channel_url' in dex and b'channel_name' in dex
count, problems = check_alignment(path)
assert not problems, problems
binary = os.environ.get('AAPT2', os.path.expanduser('~/toolchain/android/aapt2'))
badging = subprocess.check_output([binary, 'dump', 'badging', path], text=True)
assert "leanback-launchable-activity: name='com.tvrongo.app.ui.TvHomeActivity'" in badging
for res in ('res/drawable/ic_launcher_foreground.xml', 'res/drawable-anydpi-v21/exo_edit_mode_logo.xml'):
    tree = subprocess.check_output([binary, 'dump', 'xmltree', path, '--file', res], text=True)
    assert 'E: vector' in tree and '#ff002b7f' in tree.lower() and '#fffcd116' in tree.lower() and '#ffce1126' in tree.lower(), res
source = Path('tools/tv-variant/TvPlayerActivity.java').read_text(encoding='utf-8')
assert 'KEYCODE_DPAD_CENTER' in source and 'showChannels();' in source
assert 'KEYCODE_DPAD_UP' in source and 'focusCurrentServer();' in source
assert 'KEYCODE_BACK) { finish(); return true;' in source
assert 'catalog.refresh(target)' in source
print('OK: TVRomania, manifest, DEX, resurse, navigare structurală și aliniere:', count)
