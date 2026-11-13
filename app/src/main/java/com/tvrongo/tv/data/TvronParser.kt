package com.tvrongo.tv.data

import java.util.Calendar
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/**
 * Extrage informații utile din HTML-ul site-ului tvron.me:
 *  - id-ul player-ului de embed (`embed_player.php?id=...`)
 *  - lista de servere din variabila JS `serversData`
 *  - grila de program
 *  - lista de canale de pe paginile de categorie
 *
 * Parser-ul este defensiv: dacă site-ul își schimbă structura, întoarce liste
 * goale iar aplicația folosește datele incluse în `assets`.
 */
class TvronParser {

    // ---------------------------------------------------------------- embed

    /** Id-ul numeric al player-ului de embed, dacă există în pagină. */
    fun embedId(pageHtml: String): String? =
        EMBED_ID_REGEX.find(pageHtml)?.groupValues?.getOrNull(1)

    /** Lista de servere găsite în pagina de embed. */
    fun servers(embedHtml: String): List<ServerOption> {
        val array = findServersArray(embedHtml) ?: return emptyList()
        return runCatching { parseServers(array) }.getOrDefault(emptyList())
    }

    private fun findServersArray(html: String): JSONArray? {
        SERVERS_KEYS.forEach { key ->
            val index = html.indexOf(key)
            if (index >= 0) {
                val raw = extractJsonArray(html, index) ?: return@forEach
                runCatching { return JSONArray(raw) }.getOrNull()
            }
        }
        return null
    }

    private fun parseServers(array: JSONArray): List<ServerOption> {
        val result = mutableListOf<ServerOption>()
        for (i in 0 until array.length()) {
            when (val element = array.opt(i)) {
                is JSONObject -> {
                    val url = firstString(element, URL_KEYS)
                    if (!url.isNullOrBlank()) {
                        val number = element.optInt("number", i + 1)
                        val label = firstString(element, LABEL_KEYS)?.takeIf { it.isNotBlank() }
                            ?: "Server $number"
                        result += ServerOption(number = number, label = label, url = url)
                    }
                }

                is JSONArray -> {
                    // Forme posibile: [număr, url] sau [număr, etichetă, url]
                    val url = (0 until element.length())
                        .mapNotNull { element.optString(it).takeIf(String::isNotBlank) }
                        .lastOrNull { it.startsWith("http") }
                    if (url != null) {
                        result += ServerOption(number = i + 1, label = "Server ${i + 1}", url = url)
                    }
                }

                is String -> if (element.startsWith("http")) {
                    result += ServerOption(number = i + 1, label = "Server ${i + 1}", url = element)
                }
            }
        }
        return result
    }

    /**
     * Toate URL-urile de stream găsite într-un HTML (pagina canalului, embed,
     * player.php). Sunt sursele reale ale site-ului — numerotate „Sursa N”.
     */
    fun extractStreamUrls(html: String): List<String> {
        val found = LinkedHashSet<String>()
        STREAM_URL_REGEX.findAll(html).forEach { match ->
            var url = match.value
            while (url.isNotEmpty() && ",)]};'\"".contains(url.last())) {
                url = url.dropLast(1)
            }
            if (url.startsWith("http")) found.add(url)
        }
        return found.toList()
    }

    // ------------------------------------------------------------- programe

    /**
     * Grila de program a canalului. Încearcă mai întâi structuri JSON,
     * apoi rânduri HTML. Marchează emisiunea care rulează acum.
     */
    fun programs(html: String, nowMillis: Long = System.currentTimeMillis()): List<ProgramItem> {
        val parsed = programsFromJson(html).ifEmpty { programsFromHtml(html) }
        if (parsed.isEmpty()) return emptyList()
        return markCurrent(parsed, nowMillis)
    }

    private fun programsFromJson(html: String): List<ProgramItem> {
        val items = mutableListOf<ProgramItem>()
        PROGRAMS_KEYS.forEach { key ->
            if (items.isNotEmpty()) return@forEach
            val index = html.indexOf(key)
            if (index < 0) return@forEach
            val raw = extractJsonArray(html, index) ?: return@forEach
            val array = runCatching { JSONArray(raw) }.getOrNull() ?: return@forEach
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val title = firstString(obj, TITLE_KEYS)?.takeIf { it.isNotBlank() } ?: continue
                val startLabel = firstString(obj, START_KEYS)?.let(::timeLabelOf) ?: continue
                val endLabel = firstString(obj, END_KEYS)?.let(::timeLabelOf)
                items += ProgramItem(
                    title = title,
                    startLabel = startLabel,
                    endLabel = endLabel.orEmpty(),
                    startMillis = startMillisToday(startLabel),
                )
            }
        }
        return items
    }

    private fun programsFromHtml(html: String): List<ProgramItem> {
        val items = mutableListOf<ProgramItem>()
        val seenTimes = mutableSetOf<String>()
        // Împarte HTML-ul în blocuri care arată ca rânduri de grilă.
        val blocks = html.split("<li", "<tr", "<div")
        blocks.forEach { block ->
            if (block.length > 4000) return@forEach
            val times = TIME_REGEX.findAll(block).map { it.value }.toList()
            if (times.isEmpty()) return@forEach
            val startLabel = times.first()
            if (!seenTimes.add(startLabel)) return@forEach
            val text = stripTags(block)
                .replace(TIME_REGEX, " ")
                .replace(WHITESPACE_REGEX, " ")
                .trim()
                .trim('|', '-', '·', '•', ',')
            if (text.isBlank()) return@forEach
            items += ProgramItem(
                title = text,
                startLabel = startLabel,
                endLabel = times.getOrNull(1).orEmpty(),
                startMillis = startMillisToday(startLabel),
            )
        }
        return items.sortedBy { it.startMillis ?: Long.MAX_VALUE }
    }

    /** Marchează emisiunea care rulează în acest moment. */
    private fun markCurrent(items: List<ProgramItem>, nowMillis: Long): List<ProgramItem> {
        val sorted = items.sortedBy { it.startMillis ?: Long.MAX_VALUE }
        return sorted.mapIndexed { index, item ->
            val start = item.startMillis ?: return@mapIndexed item
            val nextStart = sorted.getOrNull(index + 1)?.startMillis
            val isNow = start <= nowMillis && (nextStart == null || nextStart > nowMillis)
            item.copy(isNow = isNow)
        }
    }

    // -------------------------------------------------------------- canale

    /**
     * Canalele dintr-o pagină de listare (categorie sau pagina principală).
     * Recunoaște linkurile care au logo din `/uploads/`.
     */
    fun channelsFromListing(html: String, categoryId: String): List<Channel> {
        val result = mutableListOf<Channel>()
        ANCHOR_REGEX.findAll(html).forEach { match ->
            val rawUrl = match.groupValues[1]
            val url = if (rawUrl.startsWith("http")) rawUrl else "https://tvron.me$rawUrl"
            val inner = match.groupValues[2]
            val path = url.trimEnd('/').substringAfterLast('/')
            if (path.isBlank()) return@forEach
            // Verificăm toate segmentele din cale, nu doar ultimul: un link de
            // categorie (/category/sport) nu trebuie interpretat ca canal.
            val segments = url.trimEnd('/').substringAfter("://").split('/')
            if (BLOCKED_PATHS.any { blocked -> segments.any { segment -> segment.startsWith(blocked) } }) {
                return@forEach
            }
            val logo = IMG_SRC_REGEX.find(inner)?.groupValues?.get(1)?.takeIf { image ->
                image.contains("/uploads/") || image.endsWith(".webp") || image.endsWith(".png")
            } ?: return@forEach
            val alt = IMG_ALT_REGEX.find(inner)?.groupValues?.get(1)?.takeIf { it.isNotBlank() }
            val name = alt ?: stripTags(inner)
                .replace(WHITESPACE_REGEX, " ")
                .trim()
                .takeIf { it.isNotBlank() && it.length <= 60 }
                ?: prettifySlug(path)
            result += Channel(
                id = path,
                name = name,
                logoUrl = logo,
                pageUrl = url,
                categoryId = categoryId,
            )
        }
        return result.distinctBy { it.pageUrl }
    }

    /** Transformă un slug de tip `ch-antena-1-hd-live` în `Antena 1 HD`. */
    fun prettifySlug(slug: String): String =
        slug.removePrefix("ch-")
            .removeSuffix("-live")
            .split('-', '_')
            .filter { it.isNotBlank() }
            .joinToString(" ") { word ->
                if (word.equals("tv", true) || word.equals("hd", true) || word.equals("cnn", true)) {
                    word.uppercase(Locale.ROOT)
                } else {
                    word.replaceFirstChar { it.uppercaseChar() }
                }
            }

    // ------------------------------------------------------------ utilități

    /** Extrage primul array JSON echilibrat care începe după [fromIndex]. */
    internal fun extractJsonArray(text: String, fromIndex: Int): String? {
        val start = text.indexOf('[', fromIndex)
        if (start < 0) return null
        var depth = 0
        var inString = false
        var escaped = false
        for (i in start until text.length) {
            val c = text[i]
            when {
                escaped -> escaped = false
                inString && c == '\\' -> escaped = true
                c == '"' -> inString = !inString
                inString -> Unit
                c == '[' -> depth++
                c == ']' -> {
                    depth--
                    if (depth == 0) return text.substring(start, i + 1)
                }
            }
        }
        return null
    }

    internal fun stripTags(html: String): String = html.replace(TAG_REGEX, " ")

    /** Normalizează valori de tip "21:00", "21:00:00" sau ISO în "HH:mm". */
    internal fun timeLabelOf(value: String): String? {
        val trimmed = value.trim()
        return TIME_REGEX.find(trimmed)?.value
    }

    /** Millisecunde pentru ora `HH:mm` în ziua curentă. */
    internal fun startMillisToday(
        label: String,
        nowMillis: Long = System.currentTimeMillis(),
    ): Long? {
        val match = TIME_REGEX.find(label) ?: return null
        val hour = match.groupValues[1].toIntOrNull() ?: return null
        val minute = match.groupValues[2].toIntOrNull() ?: return null
        val calendar = Calendar.getInstance().apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return calendar.timeInMillis
    }

    private fun firstString(json: JSONObject, keys: List<String>): String? =
        keys.firstNotNullOfOrNull { key ->
            when (val value = json.opt(key)) {
                is String -> value.takeIf { it.isNotBlank() }
                is Number -> value.toString()
                else -> null
            }
        }

    companion object {
        private val EMBED_ID_REGEX = Regex("""embed_player\.php\?id=(\d+)""")
        private val STREAM_URL_REGEX = Regex(
            """https?://[^\s"'<>\\]+?(?:\.m3u8|\.mpd|proxy\.php\?[^\s"'<>\\]*|stream\.php\?[^\s"'<>\\]*)""",
            RegexOption.IGNORE_CASE,
        )
        private val SERVERS_KEYS = listOf("serversData", "servers =", "var servers", "\"servers\"")
        private val PROGRAMS_KEYS = listOf(
            "programsData", "programList", "\"programs\"", "var programs", "programs =",
        )
        private val URL_KEYS = listOf("url", "src", "file", "link", "href", "stream", "source")
        private val LABEL_KEYS = listOf("label", "name", "title", "server")
        private val TITLE_KEYS = listOf("title", "name", "nume", "program", "show", "emisiune")
        private val START_KEYS =
            listOf("start", "start_time", "startTime", "hour", "ora", "time", "begin")
        private val END_KEYS = listOf("end", "end_time", "endTime", "stop", "duration")
        private val TIME_REGEX = Regex("""\b([01]\d|2[0-3]):([0-5]\d)\b""")
        private val TAG_REGEX = Regex("""<[^>]*>""")
        private val WHITESPACE_REGEX = Regex("""\s+""")
        private val IMG_SRC_REGEX =
            Regex("""<img[^>]+src=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
        private val IMG_ALT_REGEX =
            Regex("""<img[^>]+alt=["']([^"']*)["']""", RegexOption.IGNORE_CASE)
        private val ANCHOR_REGEX = Regex(
            """<a[^>]+href=["']((?:https?://tvron\.me)?/[^"'#?]+)["'][^>]*>(.*?)</a>""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
        )
        private val BLOCKED_PATHS = listOf(
            "category", "categorie", "search", "cauta", "login", "cont", "register",
            "contact", "privacy", "termeni", "dmca", "sitemap", "despre", "embed_player",
            "player.php", "admin", "tag", "tags",
        )
    }
}
