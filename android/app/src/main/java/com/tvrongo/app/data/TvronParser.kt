package com.tvrongo.app.data

import java.net.URLDecoder
import java.util.Calendar

/**
 * Parser defensiv pentru paginile tvron.me.
 *
 * Markup-ul site-ului se poate schimba în timp; regex-urile de mai jos extrag
 * ce se poate fără să crape la modificări. Dacă parsarea eșuează, aplicația
 * rămâne funcțională cu sursele din assets + cele adăugate manual.
 */
object TvronParser {

    private val URL_REGEX = Regex("""https?://[^\s"'<>\\]+""")

    /** Extrage URL-uri de stream dintr-o pagină HTML (sau dintr-un text oarecare). */
    fun extractStreamUrls(html: String): List<String> {
        val seen = LinkedHashSet<String>()
        for (m in URL_REGEX.findAll(html)) {
            var raw = m.value
            // curăță caractere lipite de regex (paranteze, virgule de JS etc.)
            raw = raw.trimEnd(',', ')', ']', '}', ';', '\'')
            if (looksLikeStream(raw)) {
                seen.add(htmlDecode(raw))
            }
        }
        return seen.toList()
    }

    private fun looksLikeStream(url: String): Boolean {
        val u = url.lowercase()
        return u.contains(".m3u8") ||
                u.contains("proxy.php") ||
                u.contains("stream.php") ||
                u.contains(".mpd") ||
                u.contains("/live/") && u.contains(".ts")
    }

    /**
     * Extrage grila de programe: perechi (oră, titlu).
     * Funcționează pe HTML redus la text: caută modele "HH:MM titlu".
     */
    fun extractSchedule(html: String): List<ProgramItem> {
        val text = html
            .replace(Regex("""<script[\s\S]*?</script>"""), " ")
            .replace(Regex("""<style[\s\S]*?</style>"""), " ")
            .replace(Regex("""<[^>]+>"""), " ")
            .replace(Regex("""&nbsp;"""), " ")
            .replace(Regex("""&amp;"""), "&")
            .replace(Regex("""&#?\w+;"""), " ")
            .replace(Regex("""\s+"""), " ")

        val out = ArrayList<ProgramItem>()
        val timeRegex = Regex("""(?:^|\s)([01]?\d|2[0-3]):([0-5]\d)\s*[-–:.]?\s*([^0-9]{2,80})""")
        for (m in timeRegex.findAll(text)) {
            val time = String.format("%02d:%s", m.groupValues[1].toInt(), m.groupValues[2])
            val title = m.groupValues[3].trim().trim('-', '–', ':', '.', ' ')
            if (title.length < 2) continue
            out.add(ProgramItem(time = time, title = title, startEpochMs = epochFor(time)))
        }
        // deduplicate: aceeași oră + titlu
        return out.distinctBy { it.time to it.title }
    }

    /** Extrage canale din pagina principală tvron.me (link + logo + nume). */
    fun extractChannels(html: String, baseUrl: String): List<Channel> {
        val out = ArrayList<Channel>()
        val anchorRegex = Regex(
            """<a[^>]+href="((?:https?://)?[^"]*(?:tvron\.(?:me|ro))?/[^"]+)"[^>]*>[\s\S]{0,600}?<img[^>]+src="([^"]+)"[^>]*alt="([^"]*)"[\s\S]{0,300}?</a>""",
            RegexOption.IGNORE_CASE
        )
        val seen = HashSet<String>()
        for (m in anchorRegex.findAll(html)) {
            var href = m.groupValues[1]
            val logo = m.groupValues[2]
            val alt = htmlDecode(m.groupValues[3]).trim()
            if (!href.startsWith("http")) {
                href = baseUrl.trimEnd('/') + "/" + href.trimStart('/')
            }
            if (href.contains("uploads") || href.contains(".webp") || href.contains(".png")) continue
            if (!seen.add(href)) continue
            if (alt.isEmpty()) continue
            out.add(Channel(n = alt, l = logo, u = href, c = "tv-generale"))
        }
        return out
    }

    /** Titlurile surselor dintr-o pagină (ex. "Server 1", "Server 2" de lângă linkuri). */
    fun extractServerLabels(html: String): Map<String, String> {
        val out = HashMap<String, String>()
        val labelRegex = Regex("""(?i)(server\s*[0-9a-z]{0,10})[^<]{0,200}?(https?://[^\s"'<>\\]+)""")
        for (m in labelRegex.findAll(html)) {
            val url = m.groupValues[2].trimEnd(',', ')', ']', '}', ';')
            if (looksLikeStream(url)) {
                out[htmlDecode(url)] = m.groupValues[1].trim()
            }
        }
        return out
    }

    /** Ora "HH:MM" -> epoch (azi; dacă ora e deja trecută, mâine). */
    fun epochFor(time: String, now: Long = System.currentTimeMillis()): Long? {
        val parts = time.split(":")
        if (parts.size != 2) return null
        val h = parts[0].toIntOrNull() ?: return null
        val min = parts[1].toIntOrNull() ?: return null
        val cal = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, h)
            set(Calendar.MINUTE, min)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (cal.timeInMillis < now - 60_000) {
            cal.add(Calendar.DAY_OF_MONTH, 1)
        }
        return cal.timeInMillis
    }

    private fun htmlDecode(s: String): String =
        s.replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&nbsp;", " ")

    fun urlDecode(s: String): String = try {
        URLDecoder.decode(s, "UTF-8")
    } catch (e: Exception) {
        s
    }
}
