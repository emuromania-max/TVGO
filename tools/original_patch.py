"""Transform the TVRON base manifest and player DEX for the TV app."""
import hashlib
import struct
import zlib
from axml import Axml, Attribute, Element, NO_ENTRY, TYPE_STRING, TYPE_INT_DEC

ORIGINAL = 'com.tvrongo.app.ui.PlayerActivity'
EXTENDED = 'com.tvrongo.app.ui.ServerPlayerActivity'
NS = 'http://schemas.android.com/apk/res/android'


def put_attr(xml, element, name, value):
    attribute = xml.attr(element, name, NS)
    if attribute is None:
        name_index = xml.si(name)
        attribute = Attribute(xml.si(NS), name_index, NO_ENTRY, TYPE_STRING, 0)
        element.attributes.append(attribute)
    index = xml.si(value)
    attribute.raw_value = index
    attribute.data_type = TYPE_STRING
    attribute.data = index


def patch_manifest(blob):
    xml = Axml(blob)
    activities = [node for node in xml.elements('activity')
                  if xml.value(node, 'name', NS) == ORIGINAL]
    assert len(activities) == 1, 'Activitatea originala lipseste sau este ambigua'
    node = activities[0]
    put_attr(xml, node, 'name', EXTENDED)
    alias_name = xml.si('activity-alias')
    target_index = xml.si('targetActivity')
    if target_index >= len(xml.res_ids):
        xml.res_ids.extend([0] * (target_index - len(xml.res_ids) + 1))
    xml.res_ids[target_index] = 0x01010202  # android.R.attr.targetActivity
    alias = Element(NO_ENTRY, alias_name, [
        Attribute(xml.si(NS), xml.si('name'), xml.si(ORIGINAL), TYPE_STRING, xml.si(ORIGINAL)),
        Attribute(xml.si(NS), target_index, xml.si(EXTENDED), TYPE_STRING, xml.si(EXTENDED)),
        Attribute(xml.si(NS), xml.si('exported'), NO_ENTRY, 0x12, 0),
    ])
    end = Element(NO_ENTRY, alias_name, [], closing=True)
    xml.insert_after(xml.nodes[xml.nodes.index(node) + 1], [alias, end])
    manifest = xml.elements('manifest')[0]
    version = xml.attr(manifest, 'versionCode', NS)
    version.raw_value = NO_ENTRY
    version.data_type = TYPE_INT_DEC
    version.data = 14  # update peste 1++.4 (13)
    put_attr(xml, manifest, 'versionName', '1++.5')
    return xml.encode()


def _read_uleb(buf, pos):
    res, shift = 0, 0
    while True:
        b = buf[pos]
        pos += 1
        res |= (b & 0x7f) << shift
        if not (b & 0x80):
            return res, pos
        shift += 7


def _nop_instructions(dex, code_off, start_word, end_word):
    """Suprascrie cu nop (0x0000) instructiunile din intervalul [start_word, end_word)."""
    base = code_off + 16
    for w in range(start_word, end_word):
        struct.pack_into('<H', dex, base + w * 2, 0x0000)


def patch_player_class(blob, defer_start_load=False):
    dex = bytearray(blob)
    def u32(offset): return struct.unpack_from('<I', dex, offset)[0]

    strings = []
    str_offsets = []
    for index in range(u32(0x38)):
        offset = u32(u32(0x3c) + index * 4)
        p = offset
        while dex[p] & 0x80:
            p += 1
        p += 1
        end = dex.index(0, p)
        strings.append(dex[p:end].decode('utf-8', 'replace'))
        str_offsets.append((p, end))

    types = [strings[u32(u32(0x44) + i * 4)] for i in range(u32(0x40))]
    methods = []
    for i in range(u32(0x58)):
        c_idx, p_idx, n_idx = struct.unpack_from('<HHI', dex, u32(0x5c) + i * 8)
        methods.append((types[c_idx], strings[n_idx]))

    target = 'L' + ORIGINAL.replace('.', '/') + ';'
    count = 0
    patched_methods = []
    deferred_start = False

    for index in range(u32(0x60)):
        offset = u32(0x64) + index * 32
        cname = types[u32(offset)]
        if cname == target:
            flags = u32(offset + 4)
            assert flags & 0x10, 'PlayerActivity nu mai este final'
            struct.pack_into('<I', dex, offset + 4, flags & ~0x10)
            count += 1

        # Neutralizam apelurile la browser extern in MainActivity & WebViewActivity
        if cname in (target, 'Lcom/tvrongo/app/ui/MainActivity;',
                     'Lcom/tvrongo/app/ui/WebViewActivity;',
                     'Lcom/tvrongo/app/ui/WebViewActivity$onCreate$5;'):
            data_off = u32(offset + 24)
            if data_off == 0:
                continue
            p = data_off
            sf, p = _read_uleb(dex, p)
            if_, p = _read_uleb(dex, p)
            dm, p = _read_uleb(dex, p)
            vm, p = _read_uleb(dex, p)
            for _ in range(sf + if_):
                _, p = _read_uleb(dex, p)
                _, p = _read_uleb(dex, p)
            for _ in range(dm):
                pass
            # Parcurgem direct + virtual methods impreuna dar resetand mid pe fiecare lista
            p = data_off
            sf, p = _read_uleb(dex, p)
            if_, p = _read_uleb(dex, p)
            dm, p = _read_uleb(dex, p)
            vm, p = _read_uleb(dex, p)
            for _ in range(sf + if_):
                _, p = _read_uleb(dex, p)
                _, p = _read_uleb(dex, p)
            for cnt in (dm, vm):
                mid = 0
                for _ in range(cnt):
                    d, p = _read_uleb(dex, p)
                    mid += d
                    _, p = _read_uleb(dex, p)
                    code_off, p = _read_uleb(dex, p)
                    if not code_off:
                        continue
                    _, mname = methods[mid]
                    insns_size = u32(code_off + 12)
                    if cname == target and mname == 'onCreate' and defer_start_load:
                        # Subclasa pornește catalogul direct sau apelează vechiul
                        # startLoad prin reflecție pentru posturile fără flux direct.
                        # Fără acest patch cele două playere concurează pe PlayerView.
                        assert code_off == 35568 and insns_size == 350
                        assert struct.unpack_from('<3H', dex, code_off + 16 + 346 * 2) == (0x1070, 0x01c6, 0x000a)
                        _nop_instructions(dex, code_off, 346, 349)
                        deferred_start = True
                    elif cname == target and mname == 'openInBrowser':
                        # Verificăm apelul exact înainte de a-l neutraliza: patch-ul
                        # este destinat exclusiv APK-ului original v1.7.
                        assert insns_size == 52
                        assert struct.unpack_from('<3H', dex, code_off + 16 + 33 * 2) == (0x206e, 0x01c5, 0x0004)
                        _nop_instructions(dex, code_off, 33, 36)
                        patched_methods.append('PlayerActivity.openInBrowser')
                    elif cname == 'Lcom/tvrongo/app/ui/MainActivity;' and mname == 'maybeShowDisclaimer$lambda$4':
                        # const-string checkNotNullParameter -> return-void imediat (nu lanseaza browser)
                        assert insns_size >= 24
                        struct.pack_into('<H', dex, code_off + 16 + 6 * 2, 0x000e)  # return-void
                        _nop_instructions(dex, code_off, 7, 24)
                        patched_methods.append('MainActivity.maybeShowDisclaimer$lambda$4')
                    elif cname == 'Lcom/tvrongo/app/ui/WebViewActivity$onCreate$5;' and mname == 'shouldOverrideUrlLoading':
                        # Blocheaza lansarea browserului pe URL-uri externe si returneaza true (consumat in-app)
                        assert insns_size >= 60
                        _nop_instructions(dex, code_off, 41, 56)
                        patched_methods.append('WebViewActivity$onCreate$5.shouldOverrideUrlLoading')
                    elif cname == 'Lcom/tvrongo/app/ui/WebViewActivity;' and mname == 'onMenuItem':
                        # Ramura R.id.btnExternal nu mai apeleaza startActivity(ACTION_VIEW)
                        assert insns_size >= 30
                        _nop_instructions(dex, code_off, 10, 27)
                        patched_methods.append('WebViewActivity.onMenuItem')

    assert count == 1, 'PlayerActivity lipseste din classes6.dex'
    assert not defer_start_load or deferred_start, 'Nu s-a găsit PlayerActivity.onCreate/startLoad'
    assert len(patched_methods) == 4, f'Nu s-au gasit toate metodele ACTION_VIEW: {patched_methods}'

    # Păstrăm lungimea și ordinea lexicală a string_ids din DEX. Metodele
    # de mai sus sunt neutralizate separat; aceasta nu este o acțiune validă.
    action_idx = strings.index('android.intent.action.VIEW')
    s_start, s_end = str_offsets[action_idx]
    replacement = b'android.intent.action.VIEV'
    assert len(replacement) == (s_end - s_start) == 26
    assert strings[action_idx - 1] < replacement.decode('ascii') < strings[action_idx + 1]
    dex[s_start:s_end] = replacement

    dex[12:32] = hashlib.sha1(dex[32:]).digest()
    struct.pack_into('<I', dex, 8, zlib.adler32(dex[12:]) & 0xffffffff)
    return bytes(dex)
