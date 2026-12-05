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

# Verificare structurală a patch-urilor din cele trei variante, fără emulator.
import struct
original_dex = base.read('classes6.dex')
for path, dex_name in [('dist/tvgov1++.apk', 'classes6.dex'),
                       ('dist/RoTvEm-debug.apk', 'classes7.dex'),
                       ('dist/TVRON-GO-TV-v1.11-extra-servers.apk', 'classes6.dex')]:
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
assert int(xml.value(xml.elements('manifest')[0], 'versionCode')) >= 12
actual = [x for x in xml.elements('activity') if xml.value(x, 'name') == 'com.tvrongo.app.ui.ServerPlayerActivity']
alias = [x for x in xml.elements('activity-alias') if xml.value(x, 'name') == 'com.tvrongo.app.ui.PlayerActivity']
assert len(actual) == len(alias) == 1
assert xml.value(alias[0], 'targetActivity') == 'com.tvrongo.app.ui.ServerPlayerActivity'
assert xml.nodes.index(actual[0]) < xml.nodes.index(alias[0])

extension = updated.read('classes8.dex')
assert (b'ServerPlayerActivity' in extension
        and b'SiteServers' in extension
        and b'DirectHls' in extension
        and b'LocalHlsProxy' in extension)
assert b'Origin' in extension and b'Referer' in extension and b'#EXT-X-ENDLIST' in extension
assert b'SiteServersTest' not in extension

count, errors = assembler.check_alignment('dist/tvgov1++.apk')
assert not errors, errors
print('OK: verificari structurale (%d canale, %d URL-uri, apeluri browser patchate, alias, semnatura dex, aliniere ZIP %d intrari)'
      % (len(channels), sum(len(v) for v in streams.values()), count))
