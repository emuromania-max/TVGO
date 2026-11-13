#!/usr/bin/env python3
"""Regresii structurale ale update-ului TVRON GO (fara emulator)."""
import hashlib
import os
import struct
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
assert set(updated.namelist()) - set(base.namelist()) == {'classes8.dex', 'assets/streams_extra.json'}
changed = {n for n in base.namelist() if n in updated.namelist()
           and not n.startswith('META-INF/') and base.read(n) != updated.read(n)}
assert changed == {'AndroidManifest.xml', 'classes6.dex'}, changed
assert base.read('assets/streams.json') == updated.read('assets/streams.json')
assert base.read('resources.arsc') == updated.read('resources.arsc')
assert len(base.read('classes6.dex')) == len(updated.read('classes6.dex'))
assert hashlib.sha1(updated.read('classes6.dex')[32:]).digest() == updated.read('classes6.dex')[12:32]
xml = Axml(updated.read('AndroidManifest.xml'))
assert xml.value(xml.elements('manifest')[0], 'package') == 'com.tvrongo.app'
assert xml.value(xml.elements('manifest')[0], 'versionCode') == '12'
actual = [x for x in xml.elements('activity') if xml.value(x, 'name') == 'com.tvrongo.app.ui.ServerPlayerActivity']
alias = [x for x in xml.elements('activity-alias') if xml.value(x, 'name') == 'com.tvrongo.app.ui.PlayerActivity']
assert len(actual) == len(alias) == 1
assert xml.value(alias[0], 'targetActivity') == 'com.tvrongo.app.ui.ServerPlayerActivity'
assert xml.nodes.index(actual[0]) < xml.nodes.index(alias[0])
extension = updated.read('classes8.dex')
assert b'ServerPlayerActivity' in extension and b'SiteServers' in extension and b'DirectHls' in extension
assert b'ExtraSources' in extension and b'streams_extra.json' in extension and b'extra_sources.json' in extension
assert b'2pro/mono.m3u8' in extension and b'Origin' in extension and b'Referer' in extension
assert b'Sursa ' in extension and b'extractStreamUrls' in extension and b'player.php' in extension
assert b'SiteServersTest' not in extension and b'ExtraSourcesTest' not in extension
with open('app/src/main/assets/streams_extra.json', 'rb') as handle:
    assert updated.read('assets/streams_extra.json') == handle.read()
count, errors = assembler.check_alignment('dist/tvgov1++.apk')
assert not errors, errors
print('OK: originalul intact (minus flag final); alias, versiune, surse extra, semnatura dex, aliniere ZIP (%d intrari)' % count)
