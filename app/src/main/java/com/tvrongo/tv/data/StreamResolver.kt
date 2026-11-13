package com.tvrongo.tv.data

import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Aduce fluxurile posibile pentru un canal, în ordinea în care merită încercate:
 *  1. serverele descoperite live în pagina de embed a site-ului
 *  2. fluxurile HLS cunoscute, incluse în aplicație (assets)
 *
 * Fiecare candidat este testat rapid (se cer doar primele KB), astfel că
 * player-ul pornește de la primul link care chiar răspunde.
 *
 * Apelurile sunt blocante: rulează-le pe un thread de fundal (vezi [com.tvrongo.tv.util.Bg]).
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

    /**
     * Thread-uri „daemon” pentru testarea în paralel a candidaților.
     */
    private val probePool = Executors.newFixedThreadPool(4) { runnable ->
        Thread(runnable, "tvro-probe").apply { isDaemon = true }
    }

    data class Resolution(
        val candidates: List<ResolvedCandidate>,
        val source: Source,
        val log: List<String>,
    )

    /**
     * @param onLog primeste, pe parcurs, liniile de diagnostic (folosite de
     *   ecranul de diagnostică și de mesajele din player).
     */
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
        var servers = mutableListOf<ServerOption>()
        var source = Source.NONE
        var embedIdRef: String? = null
        var embedBody = ""
        var foundServers: List<ServerOption> = emptyList()

        // ---------------------------------------------------------- 1. live
        val page = api.fetchText(
            url = channel.pageUrl,
            connectTimeoutMs = 6_000,
            readTimeoutMs = 10_000,
        )
        if (!page.ok) {
            log("Pagina canalului ${channel.name}: HTTP ${page.code} ${page.error.orEmpty()}".trim())
        } else {
            val embedId = parser.embedId(page.body.orEmpty())
            embedIdRef = embedId
            if (embedId.isNullOrBlank()) {
                log("Nu am găsit embed_player pe pagina canalului.")
            } else {
                val embed = api.fetchText(
                    url = "https://tvron.me/embed_player.php?id=$embedId",
                    headers = mapOf("Referer" to channel.pageUrl),
                    connectTimeoutMs = 6_000,
                    readTimeoutMs = 10_000,
                )
                if (!embed.ok) {
                    log("Embed player: HTTP ${embed.code} ${embed.error.orEmpty()}".trim())
                } else {
                    embedBody = embed.body.orEmpty()
                    val found = parser.servers(embedBody)
                    foundServers = found
                    if (found.isEmpty()) {
                        log("Embed player: nicio listă de servere găsită.")
                    } else {
                        servers += preferredServers(channel, found)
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

        // -------------------------------------------- 2b. surse suplimentare
        // Candidați incluși în APK + surse adăugate de utilizator (aceleași
        // fișiere ca în update-ul tvgov1++): etichetați și testați ca restul.
        val extras = assets.extraStreams(channel.pageUrl)
        extras.forEach { extra ->
            if (ordered.containsKey(extra.url)) return@forEach
            ordered[extra.url] = ResolvedCandidate(
                label = extra.label,
                candidate = StreamCandidate(url = extra.url, headers = streamHeaders(channel)),
            )
        }
        if (extras.isNotEmpty()) {
            log("Surse suplimentare: ${extras.size} (${extras.count { it.fromUser }} adăugate de utilizator).")
        }

        // ------------------------------- 2c. import direct din paginile site-ului
        // URL-urile reale ale fluxurilor — din pagina canalului, din embed și din
        // paginile player.php ale serverelor — devin „Sursa N” suplimentare,
        // numerotate după candidați. Site-ul este sursa lor de adevăr.
        val siteUrls = LinkedHashSet<String>()
        parser.extractStreamUrls(page.body.orEmpty()).forEach { siteUrls.add(it) }
        if (embedBody.isNotBlank()) {
            parser.extractStreamUrls(embedBody).forEach { siteUrls.add(it) }
            val embedId = embedIdRef
            if (embedId != null) {
                foundServers.take(6).forEach { option ->
                    val playerUrl = "https://tvron.me/player.php?id=$embedId&f=" +
                        java.net.URLEncoder.encode(option.url, "UTF-8")
                    val playerPage = api.fetchText(
                        url = playerUrl,
                        headers = mapOf("Referer" to channel.pageUrl),
                        connectTimeoutMs = 5_000,
                        readTimeoutMs = 8_000,
                    )
                    if (playerPage.ok) {
                        parser.extractStreamUrls(playerPage.body.orEmpty()).forEach { siteUrls.add(it) }
                    }
                }
            }
        }
        var nextExtra = extras.size + 1
        val firstImported = nextExtra
        siteUrls.forEach { url ->
            if (ordered.containsKey(url)) return@forEach
            ordered[url] = ResolvedCandidate(
                label = "Sursa $nextExtra",
                candidate = StreamCandidate(url = url, headers = streamHeaders(channel)),
            )
            nextExtra++
        }
        val imported = nextExtra - firstImported
        if (imported > 0) {
            log("Import din site: $imported URL-uri directe (Sursa $firstImported…${nextExtra - 1}).")
        }

        // Numerotare finală: ce funcționează e „Server N” (principal),
        // tot ce e suplimentar devine „Sursa 1, Sursa 2…” per canal.
        var extraNumber = 1
        ordered.replaceAll { _, candidate ->
            if (candidate.label.startsWith("Server")) {
                candidate
            } else {
                val suffix = if (candidate.label.startsWith("Sursa")) "" else " · ${candidate.label}"
                candidate.copy(label = "Sursa ${extraNumber++}$suffix")
            }
        }

        // --------------------------------------------------------- 3. testare
        val probed = ordered.values.toList()
        val toTest = probed.take(MAX_PROBES)
        val untried = probed.drop(MAX_PROBES)

        // Testăm candidații în paralel: unul după altul, cu 8 s timeout fiecare,
        // ar însemna până la un minut de așteptare înainte de redare.
        val deadline = System.currentTimeMillis() + PROBE_BUDGET_MS
        val working = arrayOfNulls<ResolvedCandidate>(toTest.size)
        val futures = toTest.mapIndexed { index, candidate ->
            probePool.submit {
                if (System.currentTimeMillis() > deadline) return@submit
                val probe = api.probe(candidate.candidate.url, candidate.candidate.headers)
                if (probe.ok) {
                    working[index] = candidate
                    log("${candidate.label}: OK (${probe.code}, ${probe.elapsedMs} ms) ${candidate.candidate.url}")
                } else {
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

        return Resolution(
            candidates = working.filterNotNull() + untried,
            source = source,
            log = log,
        )
    }

    /**
     * Păstrează doar serverele care știu că merg pentru acest canal.
     *
     * Dacă filtrul ar lăsa lista goală (site-ul și-a schimbat numerotarea),
     * se întorc toate serverele găsite, ca să nu rămânem fără nimic.
     */
    private fun preferredServers(channel: Channel, found: List<ServerOption>): List<ServerOption> {
        val wanted = PREFERRED_SERVERS[channel.key] ?: return found
        val kept = found.filter { it.number in wanted }
        if (kept.isEmpty()) return found
        return kept
    }

    /** Headerele necesare serverelor de flux ale site-ului. */
    fun streamHeaders(channel: Channel): Map<String, String> = mapOf(
        "Referer" to channel.pageUrl,
        "X-Device-Referer" to TvroApi.BASE_REFERER,
        "User-Agent" to TvroApi.USER_AGENT,
    )

    companion object {
        /**
         * Câte link-uri testăm înainte să dăm drumul la redare.
         *
         * Ridicat la 10: site-ul poate oferi până la 4 servere live, plus
         * fluxurile cunoscute din aplicație, și le testăm pe toate în paralel.
         */
        const val MAX_PROBES = 10

        /** Cât așteptăm în total testarea candidaților. */
        const val PROBE_BUDGET_MS = 12_000L

        /**
         * Canale pentru care știm, din folosire, că doar anumite servere
         * funcționează. Cheia este [Channel.key] (slug-ul paginii canalului),
         * valoarea este mulțimea numerelor de server care se vor încerca.
         *
         * Dacă pe site apar și dispar servere, lista se schimbă: de aceea, dacă
         * niciunul dintre numerele preferate nu mai există în lista live, se
         * revine automat la toate serverele găsite.
         */
        val PREFERRED_SERVERS: Map<String, Set<Int>> = mapOf(
            // PRO TV: pe tvron.me doar serverele 2 și 4 merg.
            "pro-tv-hd-live" to setOf(2, 4),
        )
    }
}
