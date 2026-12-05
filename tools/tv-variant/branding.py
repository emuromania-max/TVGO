#!/usr/bin/env python3
"""Generate the Romanian tricolour launcher icons and a TV launcher banner.
Only Python's standard library is required; XML vector drawables are compiled by aapt2.
"""
import os
import struct
import sys
import zlib
from pathlib import Path

BLUE, YELLOW, RED = (0, 43, 127), (252, 209, 22), (206, 17, 38)
FONT = {
    'T': ('11111','00100','00100','00100','00100','00100','00100'),
    'V': ('10001','10001','10001','10001','10001','01010','00100'),
    'R': ('11110','10001','10001','11110','10100','10010','10001'),
    'O': ('01110','10001','10001','10001','10001','10001','01110'),
    'M': ('10001','11011','10101','10101','10001','10001','10001'),
    'A': ('01110','10001','10001','11111','10001','10001','10001'),
    'N': ('10001','11001','10101','10011','10001','10001','10001'),
    'I': ('11111','00100','00100','00100','00100','00100','11111'),
}


def chunk(kind, data):
    return struct.pack('>I', len(data)) + kind + data + struct.pack('>I', zlib.crc32(kind + data) & 0xffffffff)


def png_flag(size, round_icon):
    raw = bytearray()
    for y in range(size):
        raw.append(0)
        for x in range(size):
            color = (BLUE, YELLOW, RED)[min(2, x * 3 // size)]
            # Transparent corners for legacy launchers. Adaptive launchers apply their own mask.
            r = size * (0.50 if round_icon else 0.20)
            cx = min(max(x + .5, r), size - r)
            cy = min(max(y + .5, r), size - r)
            alpha = 255 if (x + .5 - cx)**2 + (y + .5 - cy)**2 <= r*r else 0
            raw.extend((*color, alpha))
    header = struct.pack('>IIBBBBB', size, size, 8, 6, 0, 0, 0)
    return b'\x89PNG\r\n\x1a\n' + chunk(b'IHDR', header) + chunk(b'IDAT', zlib.compress(bytes(raw), 9)) + chunk(b'IEND', b'')


def vector(width, height, paths):
    return ('<vector xmlns:android="http://schemas.android.com/apk/res/android" '
            f'android:width="{width}dp" android:height="{height}dp" '
            f'android:viewportWidth="{width}" android:viewportHeight="{height}">' +
            ''.join(f'<path android:fillColor="{color}" android:pathData="{path}" />' for color, path in paths) + '</vector>')


def banner_vector():
    paths = [('#0C1B30','M0,0h320v180h-320z'), ('#002B7F','M20,42h18v96h-18z'),
             ('#FCD116','M38,42h18v96h-18z'), ('#CE1126','M56,42h18v96h-18z')]
    letters = []
    for i, char in enumerate('TVROMANIA'):
        for y, row in enumerate(FONT[char]):
            for x, pixel in enumerate(row):
                if pixel == '1': letters.append(f'M{86+i*25+x*4},{76+y*4}h4v4h-4z')
    paths.append(('#FFFFFF', ''.join(letters)))
    return vector(320, 180, paths)


def main(out):
    root = Path(out)
    drawable = root / 'res' / 'drawable'
    drawable.mkdir(parents=True, exist_ok=True)
    (drawable / 'ic_launcher_foreground.xml').write_text(vector(108, 108, [
        ('#002B7F','M0,0h36v108h-36z'), ('#FCD116','M36,0h36v108h-36z'),
        ('#CE1126','M72,0h36v108h-36z')]), encoding='utf-8')
    (drawable / 'exo_edit_mode_logo.xml').write_text(banner_vector(), encoding='utf-8')
    for density, size in [('mdpi',48),('hdpi',72),('xhdpi',96),('xxhdpi',144),('xxxhdpi',192)]:
        directory = root / 'legacy' / ('mipmap-' + density + '-v4')
        directory.mkdir(parents=True, exist_ok=True)
        for round_icon in (False, True):
            name = 'ic_launcher_round.png' if round_icon else 'ic_launcher.png'
            (directory / name).write_bytes(png_flag(size, round_icon))

if __name__ == '__main__':
    if len(sys.argv) != 2: raise SystemExit('usage: branding.py OUTPUT_DIR')
    main(sys.argv[1])
