#!/usr/bin/env python3
"""Structural TV APK checks; does not claim on-device UI or live playback testing."""
import hashlib
import os
import subprocess
import sys
import zipfile
sys.path.insert(0, 'tools')
from axml import Axml
from dexrefs import parse_dex, u4
from importlib.util import spec_from_file_location, module_from_spec
spec = spec_from_file_location('asm', 'tools/assemble-from-original.py')
asm = module_from_spec(spec)
spec.loader.exec_module(asm)
basepath = 'dist/tvgov1++.apk'
path = 'dist/TVGO-TV-liquid.apk'
with zipfile.ZipFile(basepath) as base, zipfile.ZipFile(path) as apk:
    assert apk.testzip() is None
    def entries(z): return {n for n in z.namelist() if not n.startswith('META-INF/')}
    assert entries(base) == entries(apk)
    changed = {n for n in entries(base) if base.read(n) != apk.read(n)}
    assert changed == {'AndroidManifest.xml', 'classes8.dex'}, changed
    xml = Axml(apk.read('AndroidManifest.xml'))
    ns = 'http://schemas.android.com/apk/res/android'
    assert xml.value(xml.elements('manifest')[0], 'package') == 'com.tvrongo.tvgotv'
    assert xml.value(xml.elements('application')[0], 'label', ns) == 'TVGO TV'
    activities = [xml.value(x, 'name', ns) for x in xml.elements('activity')]
    assert 'com.tvrongo.app.ui.TvHomeActivity' in activities
    assert 'com.tvrongo.app.ui.TvPlayerActivity' in activities
    assert 'com.tvrongo.app.ui.MainActivity' in activities
    alias = [x for x in xml.elements('activity-alias') if xml.value(x, 'name', ns) == 'com.tvrongo.app.ui.PlayerActivity']
    assert len(alias) == 1 and xml.value(alias[0], 'targetActivity', ns) == 'com.tvrongo.app.ui.TvPlayerActivity'
    providers = [xml.value(x, 'authorities', ns) for x in xml.elements('provider')]
    assert 'com.tvrongo.tvgotv.androidx-startup' in providers
    dex = apk.read('classes8.dex')
    assert hashlib.sha1(dex[32:]).digest() == dex[12:32]
    parsed = parse_dex(dex)
    defined = {parsed['types'][u4(dex, u4(dex, 0x64) + 32 * i)] for i in range(u4(dex, 0x60))}
    for cls in ('TvHomeActivity', 'TvPlayerActivity', 'TvChannelList', 'TvCatalog', 'TvSources', 'TvGuide'):
        assert 'Lcom/tvrongo/app/ui/' + cls + ';' in defined, cls
    assert 'Lcom/tvrongo/app/ui/PlayerActivity;' not in defined, 'compiler stub leaked into APK'
    assert b'channel_url' in dex and b'channel_name' in dex
count, problems = asm.check_alignment(path)
assert not problems, problems
binary = os.environ.get('AAPT2', os.path.expanduser('~/toolchain/android/aapt2'))
badging = subprocess.check_output([binary, 'dump', 'badging', path], text=True)
assert "leanback-launchable-activity: name='com.tvrongo.app.ui.TvHomeActivity'" in badging
source = open('tools/tv-variant/TvPlayerActivity.java', encoding='utf-8').read()
assert 'KEYCODE_DPAD_CENTER' in source and 'showChannels();' in source
assert 'KEYCODE_DPAD_UP' in source and 'focusCurrentServer();' in source
assert 'KEYCODE_BACK) { finish(); return true;' in source
assert 'catalog.refresh(target)' in source
print('OK: APK TV separat, manifest, dex, resurse, navigare structurală și aliniere:', count)
