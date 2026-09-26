package com.tvrongo.tv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Aduce fluxurile posibile pentru un canal, în ordinea în care merită încercate:
 *  1. serverele descoperite live în pagina de embed a site-ului
 *  2. fluxurile HLS cunoscute, incluse în aplicație (assets)
 *
 * Fiecare candidat este testat rapid (se cer doar primele KB), astfel că
 * player-ul pornește de la primul link care chiar răspunde.
 */
class StreamResolver(
    private val api: TvroApi,
    private val assets: AssetsCatalog,
    private val parser: TvronParser,
) {

    /** Un candidat gata de redare, cu eticheta afișată în interfață. */
    data class ResolvedCandidate(
        val label: String,
        val candidate: StreamCandidate,
    )

    enum class Source { LIVE, ASSETS, NONE }

    data class Resolution(
        val candidates: List<ResolvedCandidate>,
        val source: Source,
        val log: List<String>,
    )

    /**
     * @param onLog primeste, pe parcurs, liniile de diagnostic (folosite de
     *   ecranul de diagnostică și de mesajele din player).
     */
    suspend fun resolve(
        channel: Channel,
        onLog: (String) -> Unit = {},
    ): Resolution = withContext(Dispatchers.IO) {
        val log = mutableListOf<String>()

        fun log(message: String) {
            log += message
            onLog(message)
        }

        val ordered = LinkedHashMap<String, ResolvedCandidate>()
        val servers = mutableListOf<ServerOption>()
        var source = Source.NONE

        // ---------------------------------------------------------- 1. live
        val page = api.fetchText(channel.pageUrl)
        if (!page.ok) {
            log("Pagina canalului ${channel.name}: HTTP ${page.code} ${page.error.orEmpty()}".trim())
        } else {
            val embedId = parser.embedId(page.body.orEmpty())
            if (embedId.isNullOrBlank()) {
                log("Nu am găsit embed_player pe pagina canalului.")
            } else {
                val embed = api.fetchText(
                    url = "https://tvron.me/embed_player.php?id=$embedId",
                    headers = mapOf("Referer" to channel.pageUrl),
                )
                if (!embed.ok) {
                    log("Embed player: HTTP ${embed.code} ${embed.error.orEmpty()}".trim())
                } else {
                    val found = parser.servers(embed.body.orEmpty())
                    if (found.isEmpty()) {
                        log("Embed player: nicio listă de servere găsită.")
                    } else {
                        servers += found
                        source = Source.LIVE
                        found.forEach { option ->
                            ordered[option.url] = ResolvedCandidate(
                                label = "Server ${option.number}",
                                candidate = StreamCandidate(
                                    url = option.url,
                                    headers = streamHeaders(channel),
                                    kind = StreamKind.HLS,
                                ),
                            )
                        }
                        log("Servere găsite: ${found.size}")
                    }
                }
            }
        }

        // --------------------------------------------------------- 2. assets
        val known = assets.directStreams(channel.pageUrl)
        known.forEachIndexed { index, url ->
            if (ordered.containsKey(url)) return@forEachIndexed
            ordered[url] = ResolvedCandidate(
                label = "Server ${servers.size + index + 1}",
                candidate = StreamCandidate(url = url, headers = streamHeaders(channel)),
            )
        }
        if (servers.isEmpty() && known.isNotEmpty() && source == Source.NONE) {
            source = Source.ASSETS
            log("Folosesc fluxurile cunoscute din aplicație (${known.size}).")
        }

        // --------------------------------------------------------- 3. testare
        val probed = ordered.values.toList()
        val working = mutableListOf<ResolvedCandidate>()
        val untried = mutableListOf<ResolvedCandidate>()
        var tested = 0
        for (candidate in probed) {
            if (tested >= MAX_PROBES || working.size >= MAX_WORKING) {
                untried += candidate
                continue
            }
            tested++
            val probe = api.probe(candidate.candidate.url, candidate.candidate.headers)
            if (probe.ok) {
                working += candidate
                log("${candidate.label}: OK (${probe.code}, ${probe.elapsedMs} ms)")
            } else {
                log(
                    "${candidate.label}: eșec " +
                        "(HTTP ${probe.code} ${probe.contentType.orEmpty()} ${probe.error.orEmpty()})"
                        .trim(),
                )
            }
        }

        Resolution(
            candidates = working + untried,
            source = source,
            log = log,
        )
    }

    /** Headerele necesare serverelor de flux ale site-ului. */
    fun streamHeaders(channel: Channel): Map<String, String> = mapOf(
        "Referer" to channel.pageUrl,
        "X-Device-Referer" to TvroApi.BASE_REFERER,
        "User-Agent" to TvroApi.USER_AGENT,
    )

    companion object {
        /** Câte link-uri testăm înainte să dăm drumul la redare. */
        const val MAX_PROBES = 6

        /** Ne oprim din testat după atâtea linkuri funcționale. */
        const val MAX_WORKING = 3
    }
}
