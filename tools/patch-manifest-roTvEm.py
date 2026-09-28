#!/usr/bin/env python3
"""
Adaptă manifestul APK-ului original TVRON GO v1.7 pentru aplicația RoTvEm.

Aplicația finală pornește de la APK-ul original: păstrăm tabela lui de resurse,
resursele, assets-urile și toate dex-urile (deci și bibliotecile: ExoPlayer,
Room, WorkManager, Coil, OkHttp, corutine, AndroidX). Ce schimbăm este doar
manifestul și adăugăm propriul nostru dex cu interfața.

Ce face scriptul:
  1. `application@android:name`  -> com.tvrongo.tv.TvroApplication
  2. `application@android:label` -> "RoTvEm"
  3. `application@android:banner`-> iconița originalului (ca să apară în lansatorul TV)
  4. scoate activitățile/providerii/serviciile/receiver-ele originalului
  5. adaugă activitățile și receiver-ele RoTvEm (MainActivity cu LEANBACK_LAUNCHER)

Utilizare:
    python3 tools/patch-manifest-roTvEm.py apk-original.apk manifest-out.xml
"""
import sys
import zipfile

sys.path.insert(0, __file__.rsplit('/', 1)[0])
from axml import Axml, Attribute, Element, NO_ENTRY, TYPE_INT_BOOLEAN, TYPE_STRING  # noqa: E402

ANDROID_NS = 'http://schemas.android.com/apk/res/android'
TYPE_REFERENCE = 0x01
TYPE_INT_DEC = 0x10
TYPE_INT_HEX = 0x11

APP_CLASS = 'com.tvrongo.tv.TvroApplication'
APP_LABEL = 'RoTvEm'
# Banner-ul: folosim o resursă drawable din original (abc_scrubber_control_off_mtrl_alpha,
# 0x7f08005d) al cărei fișier PNG îl înlocuim cu un banner 320x180. Astfel nu
# modificăm tabela de resurse, doar conținutul unui fișier pe care aplicația
# noastră nu-l folosește niciodată.
BANNER_RES = 0x7F08005D

PACKAGE = 'com.tvrongo.tv'
VERSION_CODE = 23
VERSION_NAME = '1.14'

# Cerința de Android coboară de la 7.0 (24) la 5.0 (21).
#
# Motivul e instalarea: cu minSdkVersion=24, orice televizor sau telefon mai
# vechi de Android 7.0 refuză pachetul cu „există o problemă cu pachetul”,
# deși aplicația ar merge. Codul nostru folosește doar API-uri de la 21 în sus
# (MediaSession, PendingIntent, WebView), iar apelurile de pe versiuni mai noi
# (canal de notificări, alarme exacte) sunt deja protejate cu verificări
# Build.VERSION.SDK_INT. 21 e și pragul de la care Android încarcă nativ mai
# multe fișiere dex — APK-ul are 8, deci sub 21 nu ar porni oricum.
MIN_SDK = 21

# android:screenOrientation (0x0101001e), valoarea sensorLandscape = 6.
# Pe telefon aplicatia pornește landscape, ca pe televizor; pe TV nu schimba nimic.
ORIENTATION_ATTR = 0x0101001E
ORIENTATION_SENSOR_LANDSCAPE = 6

MAIN_ACTION = 'android.intent.action.MAIN'
LAUNCHER = 'android.intent.category.LAUNCHER'
LEANBACK = 'android.intent.category.LEANBACK_LAUNCHER'
BOOT = 'android.intent.action.BOOT_COMPLETED'
REPLACED = 'android.intent.action.MY_PACKAGE_REPLACED'

CONFIG_CHANGES = ('keyboard|keyboardHidden|orientation|screenSize|'
                  'screenLayout|smallestScreenSize|uiMode')

# (nume clasă, exported, intent-filter)
ACTIVITIES = [
    ('com.tvrongo.tv.ui.MainActivity', True, 'main'),
    ('com.tvrongo.tv.ui.PlayerActivity', False, None),
    ('com.tvrongo.tv.ui.GuideActivity', False, None),
    ('com.tvrongo.tv.ui.DiagnosticsActivity', False, None),
    ('com.tvrongo.tv.ui.WebFallbackActivity', False, None),
]

RECEIVERS = [
    ('com.tvrongo.tv.notify.ReminderReceiver', 'com.tvrongo.tv.action.REMINDER'),
    ('com.tvrongo.tv.notify.BootReceiver', BOOT),
    ('com.tvrongo.tv.notify.BootReceiver', REPLACED),
]


def closing_index_map(axml):
    """Pentru fiecare element deschis, indexul etichetei sale de închidere."""
    stack, result = [], {}
    for index, node in enumerate(axml.nodes):
        if isinstance(node, Element):
            if node.closing:
                if stack:
                    result[stack.pop()] = index
            else:
                stack.append(index)
    return result


def set_attr(axml, element, name, value, data_type=TYPE_STRING):
    """Setează (sau adaugă) un atribut în namespace-ul android."""
    existing = axml.attr(element, name, ANDROID_NS)
    if existing is not None:
        raw = axml.si(value) if data_type == TYPE_STRING else NO_ENTRY
        existing.raw_value = raw
        existing.data_type = data_type
        existing.data = raw if data_type == TYPE_STRING else value
        return
    ns_index = axml.si(ANDROID_NS)
    name_index = axml.si(name)
    if data_type == TYPE_STRING:
        raw = axml.si(value)
        attr = Attribute(ns_index, name_index, raw, TYPE_STRING, raw)
    else:
        attr = Attribute(ns_index, name_index, NO_ENTRY, data_type, value)
    element.attributes.append(attr)


def make(axml, name, attributes, children=None):
    """
    Nodurile AXML pentru un element, în ordinea: deschidere, copii, închidere.

    Lista de noduri e plată, iar imbricarea vine din ordinea etichetelor de
    deschidere/închidere — de aceea copiii trebuie pui între ele, nu după.

    Elementele din AXML nu au namespace: `ns` este -1. Doar atributele sunt în
    namespace-ul android. Dacă elementul primește namespace, parser-ul Android
    nu-l mai recunoaște (de ex. `activity` nu mai e activitate).
    """
    ns_index = NO_ENTRY
    built = []
    for attr_name, value, kind in attributes:
        name_index = axml.si(attr_name)
        if kind == 'bool':
            built.append(Attribute(ns_index, name_index, NO_ENTRY,
                                   TYPE_INT_BOOLEAN, 0xFFFFFFFF if value else 0))
        else:
            raw = axml.si(value)
            built.append(Attribute(ns_index, name_index, raw, TYPE_STRING, raw))
    name_index = axml.si(name)
    nodes = [Element(ns_index, name_index, built)]
    if children:
        nodes += children
    nodes.append(Element(ns_index, name_index, [], closing=True))
    return nodes


def set_plain_attr(axml, element, name, value):
    """Setează un atribut fără namespace (de ex. `package` pe <manifest>)."""
    for attr in element.attributes:
        if axml.s(attr.name) == name and attr.ns == NO_ENTRY:
            raw = axml.si(value)
            attr.raw_value = raw
            attr.data_type = TYPE_STRING
            attr.data = raw
            return
    raise SystemExit('Nu am găsit atributul %s fără namespace.' % name)


def add_res_id(axml, name, res_id):
    """
    Înregistrează un atribut android nou (nume + id de resursă).

    Harta de resurse din AXML este indexată cu indexul din string pool, deci
    pentru un nume adăugat la coadă trebuie să completăm harta cu zero până la
    poziția lui și apoi cu id-ul său.
    """
    index = axml.si(name)
    if index < len(axml.res_ids):
        return
    axml.res_ids.extend([0] * (index - len(axml.res_ids)))
    axml.res_ids.append(res_id)


def remove_element(axml, element):
    """Șterge un element din lista plată de noduri, împreună cu închiderea lui."""
    closings = closing_index_map(axml)
    index = axml.nodes.index(element)
    close = closings[index]
    del axml.nodes[index:close + 1]


def drop_launcher_categories(axml, activity):
    """Scoate categoriile LAUNCHER/LEANBACK_LAUNCHER dintr-un <intent-filter>.

    Activitatea originală rămâne declarată (ca să nu dispară nicio componentă din
    manifest), dar nu mai apare ca pictogramă în lansator — acolo rămâne doar
    activitatea noastră.
    """
    closings = closing_index_map(axml)
    start = axml.nodes.index(activity)
    end = closings[start]
    for node in list(axml.nodes[start + 1:end]):
        # `name` e un index în pool-ul de stringuri, nu textul în sine.
        if not isinstance(node, Element) or axml.s(node.name) != 'category':
            continue
        name = axml.attr(node, 'name', ANDROID_NS)
        if name is not None and axml.s(name.raw_value) in (LAUNCHER, LEANBACK):
            remove_element(axml, node)


def repoint_strings(axml, mapping):
    """Rescrie valorile de string din manifest, redenumind ce e global.

    Permisiunile și autoritățile unui ContentProvider sunt unice pe întreng
    dispozitiv: dacă aplicația originală (com.tvrongo.app) e instalată pe
    televizor, declararea aceleiași permisiuni și a aceleiași autorități în pachetul
    nou face instalarea să eșueze. Le mutăm deci sub noul pachet.

    Schimbăm DOAR numele globale, pe egalitate exactă. Numele de clase din
    activități (com.tvrongo.app.ui.*) rămân neatinse: acele clase există în
    dex-urile originale, pe care le păstrăm.
    """
    changed = []
    for node in axml.nodes:
        if not isinstance(node, Element) or node.closing:
            continue
        for attribute in node.attributes:
            if attribute.raw_value == NO_ENTRY:
                continue
            text = axml.s(attribute.raw_value)
            if text not in mapping:
                continue
            index = axml.si(mapping[text])
            # Un atribut de string are indexul în ambele câmpuri; dacă
            # schimbăm doar unul, parserul citește valoarea veche.
            attribute.raw_value = index
            attribute.data = index
            changed.append(text)
    return changed


def patch(data):
    axml = Axml(data)
    apps = axml.elements('application')
    if not apps:
        raise SystemExit('Nu există elementul <application> în manifest.')
    app = apps[0]

    # --- atributele aplicației -------------------------------------------
    set_attr(axml, app, 'name', APP_CLASS)
    set_attr(axml, app, 'label', APP_LABEL)

    # Pachetul si versiunea: aplicatia se instaleaza separat de originala
    # (com.tvrongo.tv), ca sa nu o inlocuiasca pe cea existenta pe televizor.
    manifests = axml.elements('manifest')
    if manifests:
        set_plain_attr(axml, manifests[0], 'package', PACKAGE)
        set_attr(axml, manifests[0], 'versionName', VERSION_NAME)
        version_code = axml.attr(manifests[0], 'versionCode', ANDROID_NS)
        if version_code is not None:
            version_code.data_type = TYPE_INT_DEC
            version_code.raw_value = NO_ENTRY
            version_code.data = VERSION_CODE
    # <uses-sdk>: aceeași cerință de Android ca mai sus.
    for uses_sdk in axml.elements('uses-sdk'):
        min_sdk = axml.attr(uses_sdk, 'minSdkVersion', ANDROID_NS)
        if min_sdk is not None:
            min_sdk.data_type = TYPE_INT_DEC
            min_sdk.raw_value = NO_ENTRY
            min_sdk.data = MIN_SDK

    # banner-ul are nevoie de un id de resursă care nu e în manifestul original
    add_res_id(axml, 'banner', 0x0101003D)
    set_attr(axml, app, 'banner', BANNER_RES, TYPE_REFERENCE)

    # --- păstrăm TOT ce avea aplicația originală --------------------------
    # Aici era greșeala care făcea aplicația să nu se instaleze: scriptul ștergea
    # toate copiii din <application> și scria doar componentele noastre. Dispăreau
    # providerul androidx.startup.InitializationProvider, cele 3 servicii
    # WorkManager, serviciul Room, cele 8 receivere WorkManager și meta-data-urile
    # EmojiCompat/WorkManager/ProcessLifecycle/ProfileInstaller — deci manifestul
    # ajungea cu 29 de elemente în loc de 68. Acum nu se șterge nimic: originalul
    # rămâne intact, iar componenta noastră se adaugă la coadă.
    closings = closing_index_map(axml)
    app_start = axml.nodes.index(app)
    app_end = closings[app_start]
    print('  componente păstrate din <application>: %d elemente originale' %
          len([n for n in axml.nodes[app_start + 1:app_end]
               if isinstance(n, Element)]))

    # Activitatea originală nu mai e lansator: rămâne doar a noastră. Se face
    # înaintea redenumirii, altfel numele claselor originale ar fi schimbat deja
    # și nu le-am mai recunoaște.
    for activity in axml.elements('activity'):
        name = axml.attr(activity, 'name', ANDROID_NS)
        if name is not None and axml.s(name.raw_value).startswith('com.tvrongo.app.'):
            drop_launcher_categories(axml, activity)

    # Permisiunea și autoritatea providerului trebuie redenumite sub noul
    # pachet, altfel instalarea eșuează când aplicația originală e deja pe televizor.
    renamed = repoint_strings(axml, {
        'com.tvrongo.app.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION':
            PACKAGE + '.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION',
        'com.tvrongo.app.androidx-startup':
            PACKAGE + '.androidx-startup',
    })
    print('  nume globale redenumite sub %s: %d' % (PACKAGE, len(renamed)))

    # --- activitățile noastre ---------------------------------------------
    # Orientarea landscape pe toate activitățile: interfața e desenată pentru
    # telecomandă și ecran lat, iar pe telefon ar arăta stramb în portret.
    add_res_id(axml, 'screenOrientation', ORIENTATION_ATTR)

    nodes = []
    for cls, exported, kind in ACTIVITIES:
        attrs = [('name', cls, 'str'), ('exported', exported, 'bool'),
                 ('configChanges', CONFIG_CHANGES, 'str')]
        children = []
        if kind == 'main':
            children += make(axml, 'intent-filter', [], [
                *make(axml, 'action', [('name', MAIN_ACTION, 'str')]),
                *make(axml, 'category', [('name', LEANBACK, 'str')]),
                *make(axml, 'category', [('name', LAUNCHER, 'str')]),
            ])
        activity = make(axml, 'activity', attrs, children)
        set_attr(axml, activity[0], 'screenOrientation',
                 ORIENTATION_SENSOR_LANDSCAPE, TYPE_INT_DEC)
        nodes += activity

    # Receiver-e: BootReceiver are două acțiuni, deci le grupăm.
    grouped = {}
    for cls, action in RECEIVERS:
        grouped.setdefault(cls, []).append(action)
    for cls, actions in grouped.items():
        children = []
        if len(actions) == 1:
            children += make(axml, 'action', [('name', actions[0], 'str')])
        else:
            action_nodes = []
            for a in actions:
                action_nodes += make(axml, 'action', [('name', a, 'str')])
            children += make(axml, 'intent-filter', [], action_nodes)
        nodes += make(axml, 'receiver',
                      [('name', cls, 'str'), ('exported', False, 'bool')], children)

    # Le punem la sfârșitul <application>, după toate componentele originale.
    # `closings` se recalculează aici: ștergerea categoriilor a micșorat lista
    # de noduri, deci indexul calculat mai devreme nu mai e valabil.
    closings = closing_index_map(axml)
    axml.insert_before(axml.nodes[closings[app_start]], nodes)
    print('  adăugate: %d activități, %d receiver-e' % (len(ACTIVITIES), len(grouped)))

    return axml.encode()


def main():
    apk, out = sys.argv[1], sys.argv[2]
    with zipfile.ZipFile(apk) as z:
        data = z.read('AndroidManifest.xml')
    patched = patch(data)
    with open(out, 'wb') as fh:
        fh.write(patched)
    print('  manifest scris: %s (%d -> %d octeți)' % (out, len(data), len(patched)))


if __name__ == '__main__':
    main()
