package com.tvrongo.app.data

import java.text.Normalizer

/** Importă canale/surse din playlist-uri M3U / M3U8. */
object M3uImporter {

    data class Entry(val name: String, val url: String)

    /** Parsează textul unui playlist M3U în (nume, url). */
    fun parse(text: String): List<Entry> {
        val out = ArrayList<Entry>()
        var pendingName: String? = null
        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim()
            when {
                line.startsWith("#EXTINF") -> {
                    val name = line.substringAfterLast(",").trim()
                    pendingName = name.ifEmpty { null }
                }
                line.isEmpty() || line.startsWith("#") -> Unit
                line.startsWith("http://") || line.startsWith("https://") -> {
                    out.add(Entry(pendingName ?: "Canal ${out.size + 1}", line))
                    pendingName = null
                }
            }
        }
        return out
    }

    /** Normalizează un nume de canal pentru potrivire (fără diacritice, spații, majuscule). */
    fun normalize(name: String): String {
        val noDiacritics = Normalizer.normalize(name, Normalizer.Form.NFD)
            .replace(Regex("""[\u0300-\u036f]"""), "")
        return noDiacritics.lowercase()
            .replace(Regex("""[^a-z0-9]"""), "")
    }

    /** Potrivește un nume din M3U cu un canal din grilă (sau null). */
    fun matchChannel(name: String, channels: List<Channel>): Channel? {
        val target = normalize(name)
        if (target.isEmpty()) return null
        return channels.firstOrNull { normalize(it.n) == target }
            ?: channels.firstOrNull {
                val n = normalize(it.n)
                n.isNotEmpty() && (target.contains(n) || n.contains(target))
            }
    }
}
