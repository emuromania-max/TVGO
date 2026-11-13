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
    private val probePool = Executors.newFixedThreadPool(6) { runnable ->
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

        // Serverele de pe site și fluxurile din aplicație se adună separat,
        // apoi se așază în ordinea de încercare: pe site primează serverele
        // lui, dar la canalele unde știm că rezervele din aplicație sunt mai
        // stabile (fereastră live mai mare), acestea se încearcă primele.
        val fromSite = LinkedHashMap<String, ResolvedCandidate>()
        val fromAssets = LinkedHashMap<String, ResolvedCandidate>()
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
                            fromSite[option.url] = ResolvedCandidate(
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
            fromAssets[url] = ResolvedCandidate(
                label = "Rezervă ${index + 1}",
                candidate = StreamCandidate(url = url, headers = streamHeaders(channel)),
            )
        }
        if (servers.isEmpty() && known.isNotEmpty() && source == Source.NONE) {
            source = Source.ASSETS
            log("Folosesc fluxurile cunoscute din aplicație (${known.size}).")
        }

        // Ordonare (logica 1.14): site + rezerve, apoi sursele suplimentare.
        val ordered = LinkedHashMap<String, ResolvedCandidate>()
        if (channel.key in ASSETS_FIRST) {
            log("Pentru ${channel.name} încerc întâi rezervele din aplicație (${fromAssets.size}).")
            fromAssets.forEach { (url, candidate) -> ordered[url] = candidate }
            fromSite.forEach { (url, candidate) -> if (!ordered.containsKey(url)) ordered[url] = candidate }
        } else {
            fromSite.forEach { (url, candidate) -> ordered[url] = candidate }
            fromAssets.forEach { (url, candidate) -> if (!ordered.containsKey(url)) ordered[url] = candidate }
        }

        // -------------------------------------------- 2b. surse suplimentare
        // Candidați incluși în APK + surse adăugate de utilizator (aceleași
        // fișiere ca în update-ul tvgov1++): etichetați și testați ca restul.
        val extras = assets.extraStreams(channel.pageUrl)
        extras.forEach { extra ->
            if (ordered.containsKey(extra.url)) return@forEach
            ordered[extra.url] = ResolvedCandidate(
                label = extra.label,
                candidate = StreamCandidate(
                    url = extra.url,
                    headers = streamHeaders(channel) + extraHeaderOverrides(extra),
                ),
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

        // Numerotare finală: „Server N” și „Rezervă N” rămân (sursele principale),
        // tot ce e suplimentar devine „Sursa 1, Sursa 2…” per canal.
        var extraNumber = 1
        ordered.replaceAll { _, candidate ->
            if (candidate.label.startsWith("Server") || candidate.label.startsWith("Rezervă")) {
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
        //
        // Pentru playlist-uri (.m3u8) testarea e mai amănunțită: se descarcă
        // playlist-ul, se numără segmentele și se cere ultimul segment. Un
        // server care răspunde 200 la playlist dar nu mai are segmente vii
        // (sau le dă 403 fără Referer/Origin) este exact cel care „pornește și
        // se blochează” — de aceea nu se mai acceptă doar după codul HTTP.
        val deadline = System.currentTimeMillis() + PROBE_BUDGET_MS
        val working = arrayOfNulls<ResolvedCandidate>(toTest.size)
        val futures = toTest.mapIndexed { index, candidate ->
            probePool.submit {
                if (System.currentTimeMillis() > deadline) return@submit
                val url = candidate.candidate.url
                val headers = candidate.candidate.headers
                if (url.substringBefore('?').endsWith(".m3u8", ignoreCase = true)) {
                    val playlist = api.probePlaylist(url, headers)
                    if (playlist.ok) {
                        working[index] = candidate
                        log(
                            "${candidate.label}: OK (${playlist.segments} segmente × " +
                                "${playlist.targetDuration} s = ${playlist.windowSeconds} s fereastră, " +
                                "segment HTTP ${playlist.segmentCode}) $url",
                        )
                    } else {
                        log("${candidate.label}: eșec (${playlist.error.orEmpty()}) $url".trim())
                    }
                } else {
                    val probe = api.probe(url, headers)
                    if (probe.ok) {
                        working[index] = candidate
                        log("${candidate.label}: OK (${probe.code}, ${probe.elapsedMs} ms) $url")
                    } else {
                        log(
                            "${candidate.label}: eșec " +
                                "(HTTP ${probe.code} ${probe.contentType.orEmpty()} " +
                                "${probe.error.orEmpty()}) $url".trim(),
                        )
                    }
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
    /** Suprascrieri de headere pentru o sursă suplimentară (ex. User-Agent cerut de server). */
    fun extraHeaderOverrides(extra: LabeledUrl): Map<String, String> =
        extra.userAgent?.let { mapOf("User-Agent" to it) } ?: emptyMap()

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
        const val MAX_PROBES = 16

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

        /**
         * Canale pentru care rezervele din aplicație (`assets/streams.json`)
         * se încearcă **înaintea** serverelor de pe site.
         *
         * La PRO TV serverele site-ului sunt fluxuri „mono”, cu fereastră de
         * doar ~25 s (5 segmente × 5 s) și durate reale neuniforme; pe
         * televizor, playerul cade repede în afara ferestrei și imaginea se
         * blochează. Rezerva din aplicație are segmente de 10 s și o fereastră
         * de ~40 s, deci pornește mai sigur. Dacă și ea pică, se trece automat
         * la serverele site-ului.
         */
        val ASSETS_FIRST: Set<String> = setOf("pro-tv-hd-live")
    }
}
