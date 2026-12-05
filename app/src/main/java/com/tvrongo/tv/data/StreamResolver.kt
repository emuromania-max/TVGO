package com.tvrongo.tv.data

import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Aduce fluxurile posibile pentru un canal, în ordinea în care merită încercate:
 *  1. fluxurile HLS/TS directe verificate din aplicație (`assets/streams.json`)
 *  2. serverele descoperite live în pagina de embed a site-ului (dacă e accesibilă)
 *
 * Fiecare candidat primește headerele HTTP specifice CDN-ului său (Origin,
 * Referer, User-Agent) și este testat rapid în paralel, astfel încât playerul
 * pornește direct pe primul link activ.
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

    /** Thread-uri „daemon” pentru testarea în paralel a candidaților. */
    private val probePool = Executors.newFixedThreadPool(6) { runnable ->
        Thread(runnable, "tvro-probe").apply { isDaemon = true }
    }

    data class Resolution(
        val candidates: List<ResolvedCandidate>,
        val source: Source,
        val log: List<String>,
    )

    /**
     * Întoarce instantaneu candidații din `assets/streams.json` pentru pornire
     * imediată a playerului, fără nicio așteptare de rețea.
     */
    fun instantCandidates(channel: Channel): List<ResolvedCandidate> {
        val known = assets.directStreams(channel.pageUrl)
        return known.mapIndexed { index, url ->
            ResolvedCandidate(
                label = "Server ${index + 1}",
                candidate = StreamCandidate(
                    url = url,
                    headers = streamHeaders(channel, url),
                    kind = if (url.lowercase().contains(".m3u8") || url.lowercase().contains("rundle.tv/proxy5.php")) {
                        StreamKind.HLS
                    } else {
                        StreamKind.PROGRESSIVE
                    },
                ),
            )
        }
    }

    fun resolve(
        channel: Channel,
        onLog: (String) -> Unit = {},
    ): Resolution {
        val log = mutableListOf<String>()

        fun log(message: String) {
            synchronized(log) { log += message }
            onLog(message)
        }

        val ordered = LinkedHashMap<String, ResolvedCandidate>()
        var source = Source.NONE

        // --------------------------------------------------------- 1. assets (prioritar & rapid)
        val known = assets.directStreams(channel.pageUrl)
        known.forEachIndexed { index, url ->
            ordered[url] = ResolvedCandidate(
                label = "Server ${index + 1}",
                candidate = StreamCandidate(
                    url = url,
                    headers = streamHeaders(channel, url),
                    kind = if (url.lowercase().contains(".m3u8") || url.lowercase().contains("rundle.tv/proxy5.php")) {
                        StreamKind.HLS
                    } else {
                        StreamKind.PROGRESSIVE
                    },
                ),
            )
        }
        if (known.isNotEmpty()) {
            source = Source.ASSETS
            log("Fluxuri directe în aplicație: ${known.size}")
        }

        // --------------------------------------------------------- 2. live (suplimentar, timeout scurt)
        val page = api.fetchText(
            url = channel.pageUrl,
            connectTimeoutMs = 4_000,
            readTimeoutMs = 5_000,
        )
        if (!page.ok) {
            log("Pagina canalului ${channel.name}: HTTP ${page.code} ${page.error.orEmpty()}".trim())
        } else {
            val embedId = parser.embedId(page.body.orEmpty())
            if (!embedId.isNullOrBlank()) {
                val embed = api.fetchText(
                    url = "https://tvron.me/embed_player.php?id=$embedId",
                    headers = mapOf("Referer" to channel.pageUrl),
                    connectTimeoutMs = 4_000,
                    readTimeoutMs = 5_000,
                )
                if (embed.ok) {
                    val found = preferredServers(channel, parser.servers(embed.body.orEmpty()))
                    if (found.isNotEmpty()) {
                        if (source == Source.NONE) source = Source.LIVE
                        found.forEach { option ->
                            if (!ordered.containsKey(option.url)) {
                                val nextNum = ordered.size + 1
                                ordered[option.url] = ResolvedCandidate(
                                    label = "Server $nextNum",
                                    candidate = StreamCandidate(
                                        url = option.url,
                                        headers = streamHeaders(channel, option.url),
                                        kind = StreamKind.HLS,
                                    ),
                                )
                            }
                        }
                        log("Servere găsite pe site: ${found.size}")
                    }
                }
            }
        }

        // --------------------------------------------------------- 3. testare paralelă
        val probed = ordered.values.toList()
        val toTest = probed.take(MAX_PROBES)
        val untried = probed.drop(MAX_PROBES)

        val deadline = System.currentTimeMillis() + PROBE_BUDGET_MS
        val working = arrayOfNulls<ResolvedCandidate>(toTest.size)
        val failed = arrayOfNulls<ResolvedCandidate>(toTest.size)
        val futures = toTest.mapIndexed { index, candidate ->
            probePool.submit {
                if (System.currentTimeMillis() > deadline) return@submit
                val probe = api.probe(candidate.candidate.url, candidate.candidate.headers)
                if (probe.ok) {
                    working[index] = candidate
                    log("${candidate.label}: OK (${probe.code}, ${probe.elapsedMs} ms) ${candidate.candidate.url}")
                } else {
                    failed[index] = candidate
                    log(
                        "${candidate.label}: eșec " +
                            "(HTTP ${probe.code} ${probe.contentType.orEmpty()} " +
                            "${probe.error.orEmpty()}) ${candidate.candidate.url}".trim(),
                    )
                }
            }
        }
        futures.forEach { future ->
            val left = deadline - System.currentTimeMillis()
            if (left <= 0) {
                future.cancel(true)
            } else {
                runCatching { future.get(left, TimeUnit.MILLISECONDS) }
            }
        }

        val okList = working.filterNotNull()
        // Punem serverele confirmate OK primele, dar păstrăm și restul ca rezervă în caz de timeout temporar la probe
        val finalCandidates = if (okList.isNotEmpty()) {
            okList + untried + failed.filterNotNull()
        } else {
            probed
        }

        return Resolution(
            candidates = finalCandidates,
            source = source,
            log = log,
        )
    }

    private fun preferredServers(channel: Channel, found: List<ServerOption>): List<ServerOption> {
        val wanted = PREFERRED_SERVERS[channel.key] ?: return found
        val kept = found.filter { it.number in wanted }
        if (kept.isEmpty()) return found
        return kept
    }

    /**
     * Headerele necesare serverului de flux: adaptează `Origin` și `Referer`
     * în funcție de CDN (`dokagents.site`, `voyo.ro`/`cra.cz`, `rundle.tv`,
     * `antenaplay.ro`, `kanald.ro`, etc.) pentru ca niciun server să nu răspundă 403.
     */
    fun streamHeaders(channel: Channel, streamUrl: String? = null): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        out["User-Agent"] = TvroApi.USER_AGENT
        if (streamUrl.isNullOrBlank()) {
            out["Referer"] = channel.pageUrl
            out["Origin"] = "https://tvron.me"
            out["X-Device-Referer"] = TvroApi.BASE_REFERER
            return out
        }

        val host = runCatching { URL(streamUrl).host?.lowercase().orEmpty() }.getOrDefault("")
        when {
            host.endsWith("dokagents.site") || host.contains("tvron.") -> {
                out["Referer"] = channel.pageUrl.ifBlank { TvroApi.BASE_REFERER }
                out["Origin"] = "https://tvron.me"
                out["X-Device-Referer"] = TvroApi.BASE_REFERER
            }

            host.contains("cra.cz") || host.contains("voyo.ro") -> {
                out["Referer"] = "https://www.voyo.ro/"
                out["Origin"] = "https://www.voyo.ro"
            }

            host.contains("rundle.tv") || host.contains("sanseny001") || host.contains("syndula001") ||
                host.contains("mofta001") || host.contains("thobias001") || host.contains("mangora1") ||
                host.contains("aquax001") || host.contains("bogulus1") -> {
                out["Referer"] = "https://rundle.tv/"
                out["Origin"] = "https://rundle.tv"
            }

            host.contains("antenaplay.ro") -> {
                out["Referer"] = "https://antenaplay.ro/"
                out["Origin"] = "https://antenaplay.ro"
            }

            host.contains("protv.ro") || host.contains("protv.md") -> {
                out["Referer"] = "https://protv.ro/"
            }

            host.contains("kanald.ro") -> {
                out["Referer"] = "https://www.kanald.ro/"
            }

            host.contains("rcs-rds.ro") || host.contains("digi24.ro") -> {
                out["Referer"] = "https://www.digi24.ro/"
            }

            host.contains("realitatea.net") -> {
                out["Referer"] = "https://www.realitatea.net/"
            }

            else -> {
                out["Referer"] = channel.pageUrl.ifBlank { TvroApi.BASE_REFERER }
            }
        }
        return out
    }

    companion object {
        const val MAX_PROBES = 10
        const val PROBE_BUDGET_MS = 7_000L

        val PREFERRED_SERVERS: Map<String, Set<Int>> = mapOf(
            "pro-tv-hd-live" to setOf(2, 4),
        )
    }
}
