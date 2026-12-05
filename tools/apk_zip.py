"""APK ZIP writing and 4-byte alignment utilities."""
import struct
import zlib

LOCAL_SIG = 0x04034B50
CENTRAL_SIG = 0x02014B50
EOCD_SIG = 0x06054B50


def dex_sort_key(name):
    """classes.dex, classes2.dex, ... în ordinea numerică."""
    digits = ''.join(c for c in name[len('classes'):-len('.dex')] if c.isdigit())
    return int(digits) if digits else 0


def deflate(data):
    """Deflate brut, ca în arhivele ZIP obișnuite (fără antet zlib)."""
    compressor = zlib.compressobj(zlib.Z_DEFAULT_COMPRESSION, zlib.DEFLATED, -15)
    return compressor.compress(data) + compressor.flush()


def dos_stamp(date_time):
    """Întoarce (oră, dată) în formatul DOS al ZIP-ului.

    Dacă nu se dă dată, se folosește aceeași valoare pe care o are pachetul
    original (1981-01-01 01:01:02) — Gradle o normalizează așa la build.
    """
    if not date_time:
        return 0x821, 0x221
    year, month, day, hour, minute, second = date_time
    if year < 1980:
        return 0x821, 0x221
    return ((hour << 11) | (minute << 5) | (second // 2),
            ((year - 1980) << 9) | (month << 5) | day)


def write_zip(path, entries):
    """
    Scrie o arhivă ZIP, aliniind la 4 octeți datele intrărilor necomprimate.

    `entries` este o listă de (nume, date, necomprimat) sau, opțional,
    (nume, date, necomprimat, dată, permisiuni). Cele din urmă se copiază din
    arhiva de plecare, ca clonele să rămână identice byte cu byte.
    Alinierea se face umplând câmpul `extra` al antetului local cu zerouri;
    aceleași octete se pun și în antetul din directorul central, ca parser-ul
    să nu se plângă.
    """
    out = bytearray()
    central = bytearray()

    for entry in entries:
        name, data, stored = entry[0], entry[1], entry[2]
        date_time = entry[3] if len(entry) > 3 else None
        external_attr = entry[4] if len(entry) > 4 else 0
        encoded = name.encode('utf-8')
        crc = zlib.crc32(data) & 0xFFFFFFFF
        if stored:
            method = 0
            payload = data
        else:
            method = 8
            payload = deflate(data)

        # Câți octeti de padding trebuie adăugați ca datele să înceapă la 4.
        # Aliniem TOATE intrările, nu doar cele necomprimate — așa face și
        # `zipalign`, iar Android nu are nicio problemă cu padding în plus.
        padding = (-(len(out) + 30 + len(encoded))) % 4
        extra = b'\x00' * padding
        offset = len(out)
        modtime, moddate = dos_stamp(date_time)

        # Antetul local: 30 octeți + nume + extra, apoi datele.
        out += struct.pack('<IHHHHHIIIHH', LOCAL_SIG, 20, 0, method,
                           modtime, moddate, crc, len(payload), len(data),
                           len(encoded), len(extra))
        out += encoded + extra + payload

        # Antetul din directorul central: 46 octeți + nume + extra.
        central += struct.pack('<IHHHHHHIIIHHHHHII', CENTRAL_SIG, 20, 20, 0, method,
                               modtime, moddate, crc, len(payload), len(data),
                               len(encoded), len(extra), 0, 0, 0, external_attr, offset)
        central += encoded + extra

    directory_offset = len(out)
    out += central
    out += struct.pack('<IHHHHIIH', EOCD_SIG, 0, 0, len(entries), len(entries),
                       len(central), directory_offset, 0)

    with open(path, 'wb') as handle:
        handle.write(bytes(out))
    return len(out)


def check_alignment(path):
    """Verifică că toate intrările necomprimate încep la un multiplu de 4."""
    with open(path, 'rb') as handle:
        blob = handle.read()
    problems = []
    position = 0
    count = 0
    while position + 4 <= len(blob) and blob[position:position + 4] == b'PK\x03\x04':
        (_sig, _ver, _flags, method, _time, _date, _crc, csize, _usize,
         name_len, extra_len) = struct.unpack_from('<IHHHHHIIIHH', blob, position)
        name = blob[position + 30:position + 30 + name_len].decode('utf-8')
        data_offset = position + 30 + name_len + extra_len
        if method == 0 and data_offset % 4 != 0:
            problems.append((name, data_offset))
        position = data_offset + csize
        count += 1
    return count, problems
