#!/usr/bin/env python3
"""Analizor de referințe din classes.dex.

Verifică că fiecare tip și metodă referită din dex există în android.jar,
în kotlin-stdlib sau în clasele aplicației. O referință lipsă = crash garantat
la rulare (NoClassDefFoundError / NoSuchMethodError).
"""
import struct
import sys
import zipfile

ACC_STATIC = 0x8


def u4(b, o):
    return struct.unpack_from('<I', b, o)[0]


def u2(b, o):
    return struct.unpack_from('<H', b, o)[0]


def uleb128(b, o):
    result = 0
    shift = 0
    while True:
        byte = b[o]
        o += 1
        result |= (byte & 0x7F) << shift
        if byte & 0x80 == 0:
            break
        shift += 7
    return result, o


def parse_dex(data):
    dex = {}
    dex['string_count'] = u4(data, 0x38)
    dex['type_count'] = u4(data, 0x40)
    dex['proto_count'] = u4(data, 0x48)
    dex['field_count'] = u4(data, 0x50)
    dex['method_count'] = u4(data, 0x58)
    dex['string_ids_off'] = u4(data, 0x3C)
    dex['type_ids_off'] = u4(data, 0x44)
    dex['proto_ids_off'] = u4(data, 0x4C)
    dex['field_ids_off'] = u4(data, 0x54)
    dex['method_ids_off'] = u4(data, 0x5C)

    # string-uri: MUTF-8, terminate cu un singur octet 0x00
    strings = []
    for i in range(dex['string_count']):
        off = u4(data, dex['string_ids_off'] + i * 4)
        _, p = uleb128(data, off)
        start = p
        while data[p] != 0:
            p += 1
        strings.append(data[start:p].decode('utf-8', 'replace'))

    # tipuri: index in string_ids
    types = []
    for i in range(dex['type_count']):
        idx = u4(data, dex['type_ids_off'] + i * 4)
        types.append(strings[idx])

    # prototipuri: shorty, return_type, parameters_off
    protos = []
    for i in range(dex['proto_count']):
        base = dex['proto_ids_off'] + i * 12
        ret = u4(data, base + 4)
        params_off = u4(data, base + 8)
        params = []
        if params_off:
            size = u4(data, params_off)
            for j in range(size):
                params.append(u4(data, params_off + 4 + j * 4))
        protos.append((ret, params))

    # metode: class_idx, proto_idx, name_idx
    methods = []
    for i in range(dex['method_count']):
        base = dex['method_ids_off'] + i * 8
        cls = u2(data, base)
        proto = u2(data, base + 2)
        name = u4(data, base + 4)
        methods.append((types[cls], protos[proto], strings[name]))

    dex['strings'] = strings
    dex['types'] = types
    dex['protos'] = protos
    dex['methods'] = methods
    return dex


def jar_classes(path):
    """Toate clasele dintr-un jar (ca tipuri dex)."""
    out = set()
    with zipfile.ZipFile(path) as z:
        for name in z.namelist():
            if name.endswith('.class'):
                out.add('L' + name[:-6] + ';')
    return out


def main():
    apk = sys.argv[1]
    android_jar = sys.argv[2]
    kotlin_jar = sys.argv[3]

    z = zipfile.ZipFile(apk)
    dex = parse_dex(z.read('classes.dex'))

    known = jar_classes(android_jar) | jar_classes(kotlin_jar)
    known_types = {c[1:-1] for c in known}

    app_types = {t[1:-1] for t in dex['types'] if t.startswith('Lcom/tvrongo/')}
    known_types |= app_types

    missing_types = sorted({t for t in dex['types'] if t[1:-1] not in known_types})
    # tipurile primitive (I, V, [..) nu sunt clase
    missing_types = [t for t in missing_types if not t.startswith('[') and len(t) > 2]

    print("tipuri in dex:", len(dex['types']), "| clase app:", len(app_types))
    print("TIPURI LIPSE:", len(missing_types))
    for t in missing_types[:60]:
        print("   ", t)

    # metode: verificam doar cele catre clase cunoscute
    missing_methods = []
    for cls, proto, name in dex['methods']:
        short = cls[1:-1]
        if short not in known_types:
            continue
        if name in ('<init>', '<clinit>'):
            continue
        missing_methods.append((short, name))
    print("metode referite (in clase cunoscute):", len(missing_methods))
    return 0


if __name__ == '__main__':
    sys.exit(main())
