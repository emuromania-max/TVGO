#!/usr/bin/env python3
"""Regresii structurale ale update-ului TVRON GO (tvgov1++), RoTvEm si clonei (fara emulator)."""
import hashlib
import json
import os
import sys
import zipfile

sys.path.insert(0, os.path.dirname(__file__))
from axml import Axml
from importlib.util import module_from_spec, spec_from_file_location
spec = spec_from_file_location('assembler', os.path.join(os.path.dirname(__file__), 'assemble-from-original.py'))
assembler = module_from_spec(spec)
spec.loader.exec_module(assembler)

base = zipfile.ZipFile('dist/TVRON-GO-TV-v1.7-leanback.apk')
updated = zipfile.ZipFile('dist/tvgov1++.apk')
assert updated.testzip() is None
assert set(updated.namelist()) - set(base.namelist()) == {'classes8.dex'}

changed = {n for n in base.namelist() if n in updated.namelist()
           and not n.startswith('META-INF/') and base.read(n) != updated.read(n)}
assert changed == {
    'AndroidManifest.xml',
    'classes6.dex',
    'assets/streams.json',
    'assets/channels_fallback.json',
}, changed

assert base.read('resources.arsc') == updated.read('resources.arsc')
assert len(base.read('classes6.dex')) == len(updated.read('classes6.dex'))
assert hashlib.sha1(updated.read('classes6.dex')[32:]).digest() == updated.read('classes6.dex')[12:32]

# Verificare structurală a patch-urilor doar în tvgov1++, fără emulator.
import struct
original_dex = base.read('classes6.dex')
for path, dex_name in [('dist/tvgov1++.apk', 'classes6.dex')]:
    with zipfile.ZipFile(path) as apk:
        dex = apk.read(dex_name)
        assert b'android.intent.action.VIEW' not in dex
        assert hashlib.sha1(dex[32:]).digest() == dex[12:32]
        for code_off, start, expected in [(31008, 19, (0x206e, 0x0173, 0x0021)),
                                          (36404, 33, (0x206e, 0x01c5, 0x0004)),
                                          (43072, 52, (0x206e, 0x021c, 0x0020)),
                                          (43368, 23, (0x206e, 0x021c, 0x0006))]:
            at = code_off + 16 + 2 * start
            assert struct.unpack_from('<3H', original_dex, at) == expected
            assert struct.unpack_from('<3H', dex, at) == (0, 0, 0), (path, code_off)

# Verificare offline: toate canalele au URL în catalog, nu neapărat flux live.
channels = json.loads(updated.read('assets/channels_fallback.json').decode('utf-8'))
streams = json.loads(updated.read('assets/streams.json').decode('utf-8'))
assert len(channels) >= 140, len(channels)
assert len(streams) == len(channels), (len(streams), len(channels))
for ch in channels:
    urls = streams.get(ch['u'], [])
    assert len(urls) >= 1, f"Canal fara flux: {ch['n']} ({ch['u']})"
    for u in urls:
        assert 'akamed.site' not in u, f"Domeniu mort akamed.site in {u}"

xml = Axml(updated.read('AndroidManifest.xml'))
assert xml.value(xml.elements('manifest')[0], 'package') == 'com.tvrongo.app'
assert int(xml.value(xml.elements('manifest')[0], 'versionCode')) == 14
assert xml.value(xml.elements('manifest')[0], 'versionName') == '1++.5'
actual = [x for x in xml.elements('activity') if xml.value(x, 'name') == 'com.tvrongo.app.ui.ServerPlayerActivity']
alias = [x for x in xml.elements('activity-alias') if xml.value(x, 'name') == 'com.tvrongo.app.ui.PlayerActivity']
assert len(actual) == len(alias) == 1
assert xml.value(alias[0], 'targetActivity') == 'com.tvrongo.app.ui.ServerPlayerActivity'
assert xml.nodes.index(actual[0]) < xml.nodes.index(alias[0])

extension = updated.read('classes8.dex')
assert (b'ServerPlayerActivity' in extension
        and b'SiteServers' in extension
        and b'DirectHls' in extension
        and b'LocalHlsProxy' in extension
        and b'PlaybackMonitor' in extension)
assert b'Origin' in extension and b'Referer' in extension and b'#EXT-X-ENDLIST' in extension
assert b'SiteServersTest' not in extension

# Resource IDs must match the original compiled layout; otherwise the selector
# silently disappears and the direct player never attaches.
import re
import subprocess
from pathlib import Path
source = Path('tools/original-player/ServerPlayerActivity.java').read_text(encoding='utf-8')
aapt = os.environ.get('AAPT2', os.path.expanduser('~/toolchain/android/aapt2'))
resources = subprocess.check_output([aapt, 'dump', 'resources', 'dist/TVRON-GO-TV-v1.7-leanback.apk'], text=True)
layout = subprocess.check_output([aapt, 'dump', 'xmltree', 'dist/TVRON-GO-TV-v1.7-leanback.apk', '--file', 'res/layout/activity_player.xml'], text=True)
for const, name in {'ID_TOP_BAR': 'topBar', 'ID_CHANNEL_TITLE': 'channelTitle',
                    'ID_PLAYER_VIEW': 'playerView', 'ID_SCHEDULE': 'btnSchedule',
                    'ID_SITE': 'btnSite', 'ID_FULLSCREEN': 'btnFullscreen',
                    'ID_LOADING_PANEL': 'loadingOverlay', 'ID_ERROR_PANEL': 'offlineOverlay',
                    'ID_SCHEDULE_ROW': 'scheduleRow'}.items():
    m = re.search(r'private static final int ' + const + r'\s*=\s*(0x[0-9a-fA-F]+)', source)
    assert m, const
    rid = m.group(1).lower()
    assert f'resource {rid} id/{name}' in resources, (const, name, rid)
    assert f'={"@" + rid}' in layout, (const, rid)
assert 'HorizontalScrollView' in source and 'chip.setText("S" + (i + 1))' in source
assert 'CONTROLS_TIMEOUT_MS = 3000L' in source
# The real original activity receives these exact extras, not "url"/"name".
for key in ('channel_name', 'channel_url', 'channel_logo', 'channel_category'):
    assert f'in.getStringExtra("{key}")' in source, key
    assert f'next.putExtra("{key}"' in source, key
    assert key.encode() + b'\x00' in original_dex, key
assert streams['https://tvron.me/ch-tvr-1-hd-live'] and len(streams['https://tvron.me/ch-tvr-1-hd-live']) >= 3
# The original coroutine would replace our selected player. It is deferred
# only in tvgov1++; the subclass explicitly invokes it as a web/empty fallback.
start_call = 35568 + 16 + 346 * 2
assert struct.unpack_from('<3H', original_dex, start_call) == (0x1070, 0x01c6, 0x000a)
assert struct.unpack_from('<3H', updated.read('classes6.dex'), start_call) == (0, 0, 0)
assert 'getDeclaredMethod("startLoad")' in source

count, errors = assembler.check_alignment('dist/tvgov1++.apk')
assert not errors, errors
print('OK: verificari structurale (%d canale, %d URL-uri, apeluri browser patchate, alias, semnatura dex, aliniere ZIP %d intrari)'
      % (len(channels), sum(len(v) for v in streams.values()), count))
