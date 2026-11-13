#!/usr/bin/env python3
"""
Parser + encoder pentru AndroidManifest.xml în format binar (AXML).

Folosit pentru a patcha manifestul unui APK deja compilat (de exemplu pentru a
adăuga categoria LEANBACK_LAUNCHER), fără a atinge resursele (resources.arsc)
sau dex-ul. Păstrează string pool-ul și ordinea sa, adăugând doar la coadă.
"""
import struct

AXML_MAGIC = 0x00080003

RES_STRING_POOL_TYPE = 0x0001
RES_XML_RESOURCE_MAP_TYPE = 0x0180
RES_XML_START_NAMESPACE_TYPE = 0x0100
RES_XML_END_NAMESPACE_TYPE = 0x0101
RES_XML_START_ELEMENT_TYPE = 0x0102
RES_XML_END_ELEMENT_TYPE = 0x0103
RES_XML_CDATA_TYPE = 0x0104

TYPE_STRING = 0x03
TYPE_INT_DEC = 0x10
TYPE_INT_HEX = 0x11
TYPE_INT_BOOLEAN = 0x12

NO_ENTRY = -1


def _read_utf16(data, off):
    value = struct.unpack_from('<H', data, off)[0]
    off += 2
    if value & 0x8000:
        value = ((value & 0x7FFF) << 16) | struct.unpack_from('<H', data, off)[0]
        off += 2
    chars = value
    raw = data[off:off + chars * 2]
    off += chars * 2
    if chars > 0:
        off += 2
    return raw.decode('utf-16-le', 'replace'), off


def _read_utf8(data, off):
    value = data[off]
    off += 1
    if value & 0x80:
        value = ((value & 0x7F) << 8) | data[off]
        off += 1
    value = data[off]
    off += 1
    if value & 0x80:
        value = ((value & 0x7F) << 8) | data[off]
        off += 1
    length = value
    raw = data[off:off + length]
    off += length
    if length > 0:
        off += 1
    return raw.decode('utf-8', 'replace'), off


def _write_utf16(text):
    encoded = text.encode('utf-16-le')
    chars = len(encoded) // 2
    out = struct.pack('<H', chars) + encoded
    if chars > 0:
        out += b'\x00\x00'
    return out


def _write_utf8(text):
    encoded = text.encode('utf-8')
    utf16_len = len(text.encode('utf-16-le')) // 2
    out = bytearray()
    for value in (utf16_len, len(encoded)):
        if value <= 0x7F:
            out.append(value)
        else:
            out.append(0x80 | ((value >> 8) & 0x7F))
            out.append(value & 0xFF)
    out += encoded
    if encoded:
        out.append(0)
    return bytes(out)


class StringPool:
    """String pool AXML: păstrează ordinea și octeții originali, adaugă doar la coadă."""

    def __init__(self, data):
        (self.chunk_type, self.header_size, self.size, self.string_count,
         self.style_count, self.flags, self.strings_start,
         self.styles_start) = struct.unpack_from('<HHIIIIII', data, 0)
        self.utf8 = bool(self.flags & 0x100)
        offsets = struct.unpack_from('<%dI' % self.string_count, data, self.header_size)
        self.strings = []
        for off in offsets:
            position = self.strings_start + off
            text = (_read_utf8 if self.utf8 else _read_utf16)(data, position)[0]
            self.strings.append(text)
        self.original_area = data[self.strings_start:self.size]
        self.original_offsets = sorted(offsets)
        self.added = []  # (offset, bytes)

    def index_of(self, text):
        try:
            return self.strings.index(text)
        except ValueError:
            return -1

    def add(self, text):
        """Adaugă un string la coadă și Întoarce indexul lui."""
        existing = self.index_of(text)
        if existing >= 0:
            return existing
        encoded = _write_utf8(text) if self.utf8 else _write_utf16(text)
        offset = len(self.original_area)
        for previous_offset, previous_bytes in self.added:
            offset = max(offset, previous_offset + len(previous_bytes))
        offset += (-offset) % 4  # aliniere la 4 octeți
        self.added.append((offset, encoded))
        self.strings.append(text)
        return len(self.strings) - 1

    def _data_area(self):
        area = bytearray(self.original_area)
        for offset, encoded in self.added:
            if len(area) < offset:
                area += b'\x00' * (offset - len(area))
            area += encoded
        # Dimensiunea chunk-ului trebuie să fie multiplu de 4.
        padding = (-len(area)) % 4
        if padding:
            area += b'\x00' * padding
        return bytes(area)

    def _offsets(self):
        return list(self.original_offsets) + [off for off, _ in self.added]

    def encode(self):
        new_count = len(self.strings)
        new_strings_start = self.header_size + 4 * new_count
        area = self._data_area()
        chunk_size = new_strings_start + len(area)
        out = bytearray()
        out += struct.pack('<HHIIIIII', self.chunk_type, self.header_size, chunk_size,
                           new_count, self.style_count, self.flags,
                           new_strings_start, self.styles_start)
        out += struct.pack('<%dI' % new_count, *self._offsets())
        out += area
        assert len(out) == chunk_size, (len(out), chunk_size)
        assert chunk_size % 4 == 0, 'dimensiune chunk nealiniată: %d' % chunk_size
        return bytes(out)


class Attribute:
    def __init__(self, ns, name, raw_value, data_type, data):
        self.ns = ns
        self.name = name
        self.raw_value = raw_value
        self.data_type = data_type
        self.data = data

    def encode(self):
        return struct.pack('<iiiHBBI', self.ns, self.name, self.raw_value,
                           8, 0, self.data_type, self.data)


class Element:
    def __init__(self, ns, name, attributes, line=1, closing=False):
        self.ns = ns
        self.name = name
        self.attributes = attributes
        self.line = line
        self.closing = closing

    def encode(self):
        if self.closing:
            out = bytearray()
            out += struct.pack('<HHI', RES_XML_END_ELEMENT_TYPE, 0x0010, 0x0018)
            out += struct.pack('<ii', self.line, -1)
            out += struct.pack('<ii', self.ns, self.name)
            return bytes(out)
        out = bytearray()
        out += struct.pack('<HHI', RES_XML_START_ELEMENT_TYPE, 0x0010,
                           0x0024 + 20 * len(self.attributes))
        out += struct.pack('<ii', self.line, -1)
        out += struct.pack('<iiHHHHHH', self.ns, self.name, 0x0014, 0x0014,
                           len(self.attributes), 0, 0, 0)
        for attr in self.attributes:
            out += attr.encode()
        return bytes(out)


class Namespace:
    def __init__(self, prefix, uri, line=2, closing=False):
        self.prefix = prefix
        self.uri = uri
        self.line = line
        self.closing = closing

    def encode(self):
        chunk_type = (RES_XML_END_NAMESPACE_TYPE if self.closing
                      else RES_XML_START_NAMESPACE_TYPE)
        out = bytearray()
        out += struct.pack('<HHI', chunk_type, 0x0010, 0x0018)
        out += struct.pack('<ii', self.line, -1)
        out += struct.pack('<ii', self.prefix, self.uri)
        return bytes(out)


class Axml:
    """Manifest binar: string pool + resource map + flux de noduri."""

    def __init__(self, data):
        magic, size = struct.unpack_from('<II', data, 0)
        if magic != AXML_MAGIC:
            raise ValueError('nu este AXML (magic=0x%08x)' % magic)
        self.total_size = size
        pos = 8
        self.pool = None
        self.res_ids = []
        self.nodes = []
        while pos < size:
            ctype, hsize, csize = struct.unpack_from('<HHI', data, pos)
            if ctype == RES_STRING_POOL_TYPE:
                self.pool = StringPool(data[pos:pos + csize])
            elif ctype == RES_XML_RESOURCE_MAP_TYPE:
                count = (csize - hsize) // 4
                self.res_ids = list(struct.unpack_from('<%dI' % count, data, pos + hsize))
            elif ctype in (RES_XML_START_NAMESPACE_TYPE, RES_XML_END_NAMESPACE_TYPE):
                line, _comment, prefix, uri = struct.unpack_from('<iiii', data, pos + 8)
                self.nodes.append(Namespace(prefix, uri, line,
                                            closing=(ctype == RES_XML_END_NAMESPACE_TYPE)))
            elif ctype in (RES_XML_START_ELEMENT_TYPE, RES_XML_END_ELEMENT_TYPE):
                line, _comment, ns, name = struct.unpack_from('<iiii', data, pos + 8)
                attributes = []
                if ctype == RES_XML_START_ELEMENT_TYPE:
                    astart, asize, acount = struct.unpack_from('<HHH', data, pos + 24)
                    base = pos + 16 + astart
                    for i in range(acount):
                        a_ns, a_name, a_raw = struct.unpack_from('<iii', data, base + i * asize)
                        _vsize, _vres0, vtype, vdata = struct.unpack_from(
                            '<HBBI', data, base + i * asize + 12)
                        attributes.append(Attribute(a_ns, a_name, a_raw, vtype, vdata))
                self.nodes.append(Element(ns, name, attributes, line,
                                          closing=(ctype == RES_XML_END_ELEMENT_TYPE)))
            elif ctype == RES_XML_CDATA_TYPE:
                line, _comment, data_ref = struct.unpack_from('<iii', data, pos + 8)
                self.nodes.append(('cdata', data_ref, line))
            else:
                raise ValueError('chunk necunoscut 0x%04x la %d' % (ctype, pos))
            pos += csize
        if self.pool is None:
            raise ValueError('lipsește string pool-ul')

    # ---------------------------------------------------------------- helperi

    def s(self, index):
        if 0 <= index < len(self.pool.strings):
            return self.pool.strings[index]
        return None

    def si(self, text):
        """Index pentru un string, adăugându-l în pool dacă e nevoie."""
        return self.pool.add(text)

    def elements(self, name):
        return [n for n in self.nodes if isinstance(n, Element)
                and not n.closing and self.s(n.name) == name]

    def attr(self, element, name, ns=None):
        for a in element.attributes:
            if self.s(a.name) != name:
                continue
            if ns is not None and self.s(a.ns) != ns:
                continue
            return a
        return None

    def value(self, element, name, ns=None):
        a = self.attr(element, name, ns)
        if a is None:
            return None
        if a.raw_value != NO_ENTRY:
            return self.s(a.raw_value)
        if a.data_type == TYPE_INT_BOOLEAN:
            return 'true' if a.data else 'false'
        if a.data_type in (TYPE_INT_DEC, TYPE_INT_HEX, TYPE_INT_BOOLEAN):
            return str(a.data)
        if a.data_type == TYPE_STRING:
            return self.s(a.data)
        return None

    def insert_after(self, node, new_nodes):
        position = self.nodes.index(node)
        for offset, item in enumerate(new_nodes):
            self.nodes.insert(position + 1 + offset, item)

    def insert_before(self, node, new_nodes):
        position = self.nodes.index(node)
        for offset, item in enumerate(new_nodes):
            self.nodes.insert(position + offset, item)

    def encode(self):
        pool_bytes = self.pool.encode()
        map_bytes = struct.pack('<HHI', RES_XML_RESOURCE_MAP_TYPE, 8, 8 + 4 * len(self.res_ids))
        map_bytes += struct.pack('<%dI' % len(self.res_ids), *self.res_ids)
        body = bytearray()
        for node in self.nodes:
            if isinstance(node, (Element, Namespace)):
                body += node.encode()
            else:
                _kind, data_ref, line = node
                body += struct.pack('<HHI', RES_XML_CDATA_TYPE, 0x001C, 0x001C)
                body += struct.pack('<ii', line, -1)
                body += struct.pack('<ii', data_ref, 0)
                body += struct.pack('<BBHI', 8, 0, TYPE_STRING, data_ref)
        total = 8 + len(pool_bytes) + len(map_bytes) + len(body)
        out = bytearray()
        out += struct.pack('<II', AXML_MAGIC, total)
        out += pool_bytes
        out += map_bytes
        out += body
        return bytes(out)
