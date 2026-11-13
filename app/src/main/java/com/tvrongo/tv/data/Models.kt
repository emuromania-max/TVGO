package com.tvrongo.tv.data

/** Un canal TV din catalog. */
data class Channel(
    val id: String,
    val name: String,
    val logoUrl: String?,
    val pageUrl: String,
    val categoryId: String,
) {
    /** Cheie stabilă folosită pentru amintiri și cache. */
    val key: String get() = pageUrl.trimEnd('/').substringAfterLast('/')
}

/** Categorie de canale (ex. Sport, Filme). */
data class Category(val id: String, val title: String)

/** O sursă suplimentară de stream, cu etichetă (candidat inclus sau adăugată de utilizator). */
data class LabeledUrl(
    val label: String,
    val url: String,
    val fromUser: Boolean = false,
    val userAgent: String? = null,
)

/** Un server de flux descoperit în pagina de embed. */
data class ServerOption(
    val number: Int,
    val label: String,
    val url: String,
)

/** Tipul de flux reprezentat de un candidat. */
enum class StreamKind { HLS, PROGRESSIVE, WEB }

/**
 * Un posibil flux de redat, împreună cu headerele necesare
 * (site-ul verifică Referer-ul și User-Agent-ul).
 */
data class StreamCandidate(
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val kind: StreamKind = StreamKind.HLS,
)

/** O emisiune din grila de program. */
data class ProgramItem(
    val title: String,
    val startLabel: String,
    val endLabel: String,
    val startMillis: Long? = null,
    val isNow: Boolean = false,
)

/** Detalii complete despre un canal: grilă + servere. */
data class ChannelDetail(
    val channel: Channel,
    val programs: List<ProgramItem> = emptyList(),
    val servers: List<ServerOption> = emptyList(),
) {
    val now: ProgramItem? get() = programs.firstOrNull { it.isNow }
    val next: ProgramItem? get() = programs.firstOrNull { !it.isNow }
}

/** Rezultatul încărcării catalogului. */
data class CatalogResult(
    val channels: List<Channel>,
    val categories: List<Category>,
    val fromNetwork: Boolean,
    val note: String? = null,
)
