#!/usr/bin/env python3
"""
Aplică toate reparațiile față de starea comisă în git.

Rulează după orice reset al sandbox-ului:
    python3 tools/apply-fixes.py

Ce face:
  1. `patch-manifest-roTvEm.py` — păstrează toate componentele originale din
     <application> și redenumește permisiunea + autoritatea providerului sub
     noul pachet (erau ciocniri globale cu aplicația originală instalată).
  2. `assemble-from-original.py` — aliniază la 4 octeți TOATE intrările.
  3. `PlayerActivity.kt` — bara de servere mereu vizibilă, sus, cu focus
     automat pe serverul care rulează și feedback la fiecare comutare.
"""
import io
import os
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))


def read(rel):
    with io.open(os.path.join(ROOT, rel), encoding='utf-8') as fh:
        return fh.read()


def write(rel, text):
    with io.open(os.path.join(ROOT, rel), 'w', encoding='utf-8') as fh:
        fh.write(text)


# ---------------------------------------------------------------- 1. patcher

HELPERS = '''
def remove_element(axml, element):
    """\u0218terge un element din lista plat\u0103 de noduri, \u00eempreun\u0103 cu \u00eenchiderea lui."""
    closings = closing_index_map(axml)
    index = axml.nodes.index(element)
    close = closings[index]
    del axml.nodes[index:close + 1]


def drop_launcher_categories(axml, activity):
    """Scoate categoriile LAUNCHER/LEANBACK_LAUNCHER dintr-un <intent-filter>.

    Activitatea original\u0103 r\u0103m\u00e2ne declarat\u0103 (ca s\u0103 nu dispar\u0103 nicio component\u0103 din
    manifest), dar nu mai apare ca pictogram\u0103 \u00een lansator \u2014 acolo r\u0103m\u00e2ne doar
    activitatea noastr\u0103.
    """
    closings = closing_index_map(axml)
    start = axml.nodes.index(activity)
    end = closings[start]
    for node in list(axml.nodes[start + 1:end]):
        # `name` e un index \u00een pool-ul de stringuri, nu textul \u00een sine.
        if not isinstance(node, Element) or axml.s(node.name) != 'category':
            continue
        name = axml.attr(node, 'name', ANDROID_NS)
        if name is not None and axml.s(name.raw_value) in (LAUNCHER, LEANBACK):
            remove_element(axml, node)


def repoint_strings(axml, mapping):
    """Rescrie valorile de string din manifest, redenumind ce e global.

    Permisiunile \u0219i autorit\u0103\u021bile unui ContentProvider sunt unice pe \u00eentreng
    dispozitiv: dac\u0103 aplica\u021bia original\u0103 (com.tvrongo.app) e instalat\u0103 pe
    televizor, declararea aceleia\u0219i permisiuni \u0219i a aceleia\u0219i autorit\u0103\u021bi \u00een pachetul
    nou face instalarea s\u0103 e\u0219ueze. Le mut\u0103m deci sub noul pachet.

    Schimb\u0103m DOAR numele globale, pe egalitate exact\u0103. Numele de clase din
    activit\u0103\u021bi (com.tvrongo.app.ui.*) r\u0103m\u00e2n neatinse: acele clase exist\u0103 \u00een
    dex-urile originale, pe care le p\u0103str\u0103m.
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
            # Un atribut de string are indexul \u00een ambele c\u00e2mpuri; dac\u0103
            # schimb\u0103m doar unul, parserul cite\u0219te valoarea veche.
            attribute.raw_value = index
            attribute.data = index
            changed.append(text)
    return changed


def patch(data):'''


def fix_patcher():
    p = 'tools/patch-manifest-roTvEm.py'
    src = read(p)
    if 'def drop_launcher_categories' in src:
        print('  1. patcher: deja aplicat')
        return

    if '\ndef patch(data):' not in src:
        raise SystemExit('nu gasesc patch(data) in ' + p)
    src = src.replace('\ndef patch(data):', HELPERS, 1)

    old = """    # banner-ul are nevoie de un id de resurs\u0103 care nu e \u00een manifestul original
    add_res_id(axml, 'banner', 0x0101003D)
    set_attr(axml, app, 'banner', BANNER_RES, TYPE_REFERENCE)
    # f\u0103r\u0103 asta, AndroidX ar \u00eencerca s\u0103 ini\u021bializeze WorkManager/EmojiCompat
    set_attr(axml, app, 'appComponentFactory', None, TYPE_STRING) if False else None

    # --- scoatem tot ce avea aplica\u021bia original\u0103 --------------------------
    closings = closing_index_map(axml)
    open_index = axml.nodes.index(app)
    close_index = closings[open_index]
    del axml.nodes[open_index + 1:close_index]
    print('  elemente scoase din <application>: %d' % (close_index - open_index - 1))
"""
    new = """    # banner-ul are nevoie de un id de resurs\u0103 care nu e \u00een manifestul original
    add_res_id(axml, 'banner', 0x0101003D)
    set_attr(axml, app, 'banner', BANNER_RES, TYPE_REFERENCE)

    # --- p\u0103str\u0103m TOT ce avea aplica\u021bia original\u0103 --------------------------
    # Aici era gre\u0219eala care f\u0103cea aplica\u021bia s\u0103 nu se instaleze: scriptul \u0219tergea
    # toate copiii din <application> \u0219i scria doar componentele noastre. Disp\u0103reau
    # providerul androidx.startup.InitializationProvider, cele 3 servicii
    # WorkManager, serviciul Room, cele 8 receivere WorkManager \u0219i meta-data-urile
    # EmojiCompat/WorkManager/ProcessLifecycle/ProfileInstaller \u2014 deci manifestul
    # ajungea cu 29 de elemente \u00een loc de 68. Acum nu se \u0219terge nimic: originalul
    # r\u0103m\u00e2ne intact, iar componenta noastr\u0103 se adaug\u0103 la coad\u0103.
    closings = closing_index_map(axml)
    app_start = axml.nodes.index(app)
    app_end = closings[app_start]
    print('  componente p\u0103strate din <application>: %d elemente originale' %
          len([n for n in axml.nodes[app_start + 1:app_end]
               if isinstance(n, Element)]))

    # Activitatea original\u0103 nu mai e lansator: r\u0103m\u00e2ne doar a noastr\u0103. Se face
    # \u00eenaintea redenumirii, altfel numele claselor originale ar fi schimbat deja
    # \u0219i nu le-am mai recunoa\u0219te.
    for activity in axml.elements('activity'):
        name = axml.attr(activity, 'name', ANDROID_NS)
        if name is not None and axml.s(name.raw_value).startswith('com.tvrongo.app.'):
            drop_launcher_categories(axml, activity)

    # Permisiunea \u0219i autoritatea providerului trebuie redenumite sub noul
    # pachet, altfel instalarea e\u0219ueaz\u0103 c\u00e2nd aplica\u021bia original\u0103 e deja pe televizor.
    renamed = repoint_strings(axml, {
        'com.tvrongo.app.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION':
            PACKAGE + '.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION',
        'com.tvrongo.app.androidx-startup':
            PACKAGE + '.androidx-startup',
    })
    print('  nume globale redenumite sub %s: %d' % (PACKAGE, len(renamed)))
"""
    if old not in src:
        raise SystemExit('nu gasesc blocul de sters din patch()')
    src = src.replace(old, new, 1)

    old2 = """    axml.insert_after(app, nodes)
    print('  activit\u0103\u021bi: %d, receiver-e: %d' % (len(ACTIVITIES), len(grouped)))"""
    new2 = """    # Le punem la sf\u00e2r\u0219itul <application>, dup\u0103 toate componentele originale.
    # `closings` se recalculeaz\u0103 aici: \u0219tergerea categoriilor a mic\u0219orat lista
    # de noduri, deci indexul calculat mai devreme nu mai e valabil.
    closings = closing_index_map(axml)
    axml.insert_before(axml.nodes[closings[app_start]], nodes)
    print('  ad\u0103ugate: %d activit\u0103\u021bi, %d receiver-e' % (len(ACTIVITIES), len(grouped)))"""
    if old2 not in src:
        raise SystemExit('nu gasesc insert_after')
    src = src.replace(old2, new2, 1)
    write(p, src)
    print('  1. patcher: componente originale p\u0103strate + nume globale redenumite')


# ------------------------------------------------------------- 2. aliniere

def fix_alignment():
    p = 'tools/assemble-from-original.py'
    src = read(p)
    if 'Aliniem TOATE' in src:
        print('  2. aliniere: deja aplicat\u0103')
        return
    old = """        # C\u00e2\u021bi octeti de padding trebuie ad\u0103uga\u021bi ca datele s\u0103 \u00eenceap\u0103 la 4.
        padding = 0
        if stored:
            padding = (-(len(out) + 30 + len(encoded))) % 4
        extra = b'\\x00' * padding"""
    new = """        # C\u00e2\u021bi octeti de padding trebuie ad\u0103uga\u021bi ca datele s\u0103 \u00eenceap\u0103 la 4.
        # Aliniem TOATE intr\u0103rile, nu doar cele necomprimate \u2014 a\u0219a face \u0219i
        # `zipalign`, iar Android nu are nicio problem\u0103 cu padding \u00een plus.
        padding = (-(len(out) + 30 + len(encoded))) % 4
        extra = b'\\x00' * padding"""
    if old not in src:
        raise SystemExit('nu gasesc blocul de aliniere')
    write(p, src.replace(old, new, 1))
    print('  2. aliniere: toate intrarile la 4 octeti')


# ------------------------------------------------------------------- 3. UI

def fix_player_ui():
    p = 'app/src/main/java/com/tvrongo/tv/ui/PlayerActivity.kt'
    src = read(p)
    if 'serverBarHost' in src:
        print('  3. UI player: deja aplicat')
        return

    old = "    private lateinit var serverBar: LinearLayout"
    new = ("    private lateinit var serverBar: LinearLayout\n"
           "    private lateinit var serverBarHost: LinearLayout\n"
           "    private lateinit var serverBarTitle: TextView")
    if old not in src:
        raise SystemExit('nu gasesc declaratia serverBar')
    src = src.replace(old, new, 1)

    old = """            addView(statusView)
            addView(View(context), LinearLayout.LayoutParams(1, 14.dp()))
            addView(serverBar)
            addView(View(context), LinearLayout.LayoutParams(1, 14.dp()))
            addView(bottomRow)"""
    new = """            addView(statusView)
            addView(View(context), LinearLayout.LayoutParams(1, 14.dp()))
            addView(bottomRow)"""
    if old not in src:
        raise SystemExit('nu gasesc blocul din controlsView')
    src = src.replace(old, new, 1)

    old = """        serverBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            id = ViewIds.playerServerBar
            visibility = View.GONE
        }"""
    new = """        serverBarTitle = TvUi.label(
            context,
            "SERVER",
            13f,
            Color.parseColor("#FF00E5C7"),
            bold = true,
        ).apply {
            setPadding(18.dp(), 0, 10.dp(), 0)
        }
        serverBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            id = ViewIds.playerServerBar
            visibility = View.GONE
        }
        // Bara st\u0103 sus, mereu vizibil\u0103: titlu + butoanele cu serverele.
        serverBarHost = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#99000000"))
            setPadding(24.dp(), 14.dp(), 24.dp(), 14.dp())
            visibility = View.GONE
            addView(serverBarTitle)
            addView(serverBar)
        }"""
    if old not in src:
        raise SystemExit('nu gasesc constructia serverBar')
    src = src.replace(old, new, 1)

    old = """            addView(
                controlsView,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                ),
            )
        }
        return root"""
    new = """            addView(
                controlsView,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                ),
            )
            // Bara de servere st\u0103 permanent sus, peste video: se vede \u00eentotdeauna
            // pe ce server ruleaz\u0103 \u0219i se poate schimba f\u0103r\u0103 s\u0103 apar\u0103 meniul.
            addView(
                serverBarHost,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP or Gravity.CENTER_HORIZONTAL,
                ),
            )
        }
        return root"""
    if old not in src:
        raise SystemExit('nu gasesc blocul root')
    src = src.replace(old, new, 1)

    old = """        if (candidates.isEmpty()) {
            serverBar.visibility = View.GONE
            return
        }
        serverBar.visibility = View.VISIBLE"""
    new = """        if (candidates.isEmpty()) {
            serverBarHost.visibility = View.GONE
            serverBar.visibility = View.GONE
            return
        }
        serverBarHost.visibility = View.VISIBLE
        serverBar.visibility = View.VISIBLE"""
    if old not in src:
        raise SystemExit('nu gasesc refreshServerBar')
    src = src.replace(old, new, 1)

    old = "            if (serverBar.visibility == View.VISIBLE && handleServerBarKey(event)) {"
    new = """            // Bara de servere e mereu sus: SUS duce focusul pe ea de oriunde.
            if (serverBarHost.visibility == View.VISIBLE &&
                event.keyCode == KeyEvent.KEYCODE_DPAD_UP &&
                currentFocus?.id != ViewIds.playerServerBar
            ) {
                (serverBar.getChildAt(candidateIndex) ?: serverBar.getChildAt(0))
                    ?.requestFocus()
                return true
            }
            if (serverBarHost.visibility == View.VISIBLE && handleServerBarKey(event)) {"""
    if old not in src:
        raise SystemExit('nu gasesc dispatchKeyEvent')
    src = src.replace(old, new, 1)

    old = """        serverButton.nextFocusUpId = ViewIds.playerServerBar
        webButton.nextFocusUpId = ViewIds.playerServerBar
        refreshServerBar()
    }"""
    new = """        serverButton.nextFocusUpId = ViewIds.playerServerBar
        webButton.nextFocusUpId = ViewIds.playerServerBar
        refreshServerBar()
        // Focusul porne\u0219te pe serverul care ruleaz\u0103, ca s\u0103 se poat\u0103 schimba
        // imediat cu st\u00e2nga/dreapta, f\u0103r\u0103 s\u0103 mai caute bara.
        (serverBar.getChildAt(candidateIndex) ?: serverBar.getChildAt(0))
            ?.requestFocus()
    }"""
    if old not in src:
        raise SystemExit('nu gasesc rebuildServerBar')
    src = src.replace(old, new, 1)

    old = """            text = "Server ${index + 1}"
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding((16 * density).toInt(), (9 * density).toInt(), (16 * density).toInt(), (9 * density).toInt())
            isFocusable = true
            isClickable = true
            setOnFocusChangeListener { view, hasFocus -> view.alpha = if (hasFocus) 1f else 0.8f }"""
    new = """            text = "Server ${index + 1}"
            textSize = 16f
            setTextColor(Color.parseColor("#FF9AACBB"))
            gravity = Gravity.CENTER
            minWidth = (104 * density).toInt()
            setPadding((22 * density).toInt(), (13 * density).toInt(), (22 * density).toInt(), (13 * density).toInt())
            isFocusable = true
            isClickable = true
            isSingleLine = true
            setOnFocusChangeListener { view, hasFocus ->
                view.alpha = if (hasFocus) 1f else 0.92f
            }"""
    if old not in src:
        raise SystemExit('nu gasesc serverChip')
    src = src.replace(old, new, 1)

    old = """            chip.text = buildString {
                append("Server ")
                append(index + 1)
                when (state) {
                    ServerState.WORKING -> append("  \u2713")
                    ServerState.FAILED -> append("  \u2715")
                    else -> {}
                }
                if (isCurrent) append("  \u25b6")
            }"""
    new = """            chip.text = buildString {
                append(index + 1)
                append(". ")
                when (state) {
                    ServerState.WORKING -> append("merge")
                    ServerState.FAILED -> append("picat")
                    ServerState.CURRENT -> append("RULEAZ\u0102")
                    ServerState.UNKNOWN -> append("server")
                }
                if (isCurrent) append("  \u25b6")
            }"""
    if old not in src:
        raise SystemExit('nu gasesc textul butonului')
    src = src.replace(old, new, 1)

    old = """        serverView.text = if (candidates.isNotEmpty()) {
            "Server ${candidateIndex + 1} din ${candidates.size}"
        } else {
            Strings.STREAM_PROBLEM
        }"""
    new = """        serverView.text = if (candidates.isNotEmpty()) {
            "Server ${candidateIndex + 1} din ${candidates.size} \u2014 apas\u0103 SUS pentru bara de servere"
        } else {
            Strings.STREAM_PROBLEM
        }"""
    if old not in src:
        raise SystemExit('nu gasesc serverView')
    src = src.replace(old, new, 1)

    old = """        candidateIndex = (candidateIndex + 1) % candidates.size
        startPlayback(candidates[candidateIndex])
    }"""
    new = """        candidateIndex = (candidateIndex + 1) % candidates.size
        startPlayback(candidates[candidateIndex])
        announceServer()
    }

    /**
     * Spune clar pe ce server s-a comutat, ca s\u0103 nu r\u0103m\u00e2n\u0103 niciodat\u0103 neclar\u0103
     * starea: dac\u0103 unul merge greu, se trece la urm\u0103torul \u0219i se vede imediat
     * schimbarea, sus \u00een bar\u0103.
     */
    private fun announceServer() {
        val label = "Server ${candidateIndex + 1} din ${candidates.size}"
        setStatus(label)
        serverView.text = label
        Toast.makeText(this, label, Toast.LENGTH_SHORT).show()
        refreshServerBar()
        (serverBar.getChildAt(candidateIndex) ?: serverBar.getChildAt(0))?.requestFocus()
    }"""
    if old not in src:
        raise SystemExit('nu gasesc switchToNextServer')
    src = src.replace(old, new, 1)

    old = """        candidateIndex = index
        markCurrentServer()
        startPlayback(candidates[index])
    }"""
    new = """        candidateIndex = index
        markCurrentServer()
        startPlayback(candidates[index])
        announceServer()
    }"""
    if old not in src:
        raise SystemExit('nu gasesc playServer')
    src = src.replace(old, new, 1)

    write(p, src)
    print('  3. UI player: bar\u0103 de servere permanent\u0103 sus + feedback la comutare')


def main():
    print('==> aplic repara\u021biile')
    fix_patcher()
    fix_alignment()
    fix_player_ui()
    print('Gata. Ruleaz\u0103: ./tools/build-final.sh')
    return 0


if __name__ == '__main__':
    sys.exit(main())
