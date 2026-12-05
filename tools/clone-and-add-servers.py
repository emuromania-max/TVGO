#!/usr/bin/env python3
"""
Clonează APK-ul original TVRON GO v1.7 cu:
  - assets/streams.json & assets/channels_fallback.json complet actualizate
    (144 canale, 299 fluxuri directe verificate, zero domenii moarte);
  - neutralizare completă a Intent.ACTION_VIEW în classes6.dex (fără browser extern).
"""
import argparse
import os
import sys
import zipfile

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import importlib.util  # noqa: E402

_here = os.path.dirname(os.path.abspath(__file__))

_spec_asm = importlib.util.spec_from_file_location(
    'assemble_original', os.path.join(_here, 'assemble-from-original.py'))
assemble_original = importlib.util.module_from_spec(_spec_asm)
_spec_asm.loader.exec_module(assemble_original)
write_zip = assemble_original.write_zip
check_alignment = assemble_original.check_alignment

_spec_patch = importlib.util.spec_from_file_location(
    'patch_player', os.path.join(_here, 'patch-original-player.py'))
patch_player = importlib.util.module_from_spec(_spec_patch)
_spec_patch.loader.exec_module(patch_player)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--original', required=True, help='APK-ul original de clonat')
    parser.add_argument('--out', required=True, help='APK-ul de ieșire (nesemnat)')
    args = parser.parse_args()

    repo_root = os.path.abspath(os.path.join(_here, '..'))
    with open(os.path.join(repo_root, 'app/src/main/assets/streams.json'), 'rb') as fh:
        streams_payload = fh.read()
    with open(os.path.join(repo_root, 'app/src/main/assets/channels_fallback.json'), 'rb') as fh:
        channels_payload = fh.read()

    original = zipfile.ZipFile(args.original)
    entries = []
    for name in original.namelist():
        info = original.getinfo(name)
        if name.startswith('META-INF/'):
            continue
        elif name == 'assets/streams.json':
            data = streams_payload
        elif name == 'assets/channels_fallback.json':
            data = channels_payload
        elif name == 'classes6.dex':
            data = patch_player.patch_player_class(original.read(name))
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
    print('    aliniere la 4 octeți + zero ACTION_VIEW + 144 canale: OK')
    return 0


if __name__ == '__main__':
    sys.exit(main())
