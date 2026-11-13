package com.tvrongo.tv.data

import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Surasa unică de date pentru interfață.
 *
 * Catalogul inclus în aplicație (`assets`) este afișat **imediat**, fără să se
 * atingă rețeaua: pe televizor, o listă goală timp de zeci de secunde arată ca
 * și că aplicația nu funcționează. Reîmprospătarea de pe site se face separat,
 * în paralel, cu un buget de timp limitat, iar rezultatul se îmbină cu lista
 * deja afișată.
 *
 * Detaliile unui canal (grilă + servere) se iau întotdeauna de pe site.
 *
 * Apelurile sunt blocante: rulează-le pe un thread de fundal (vezi
 * [com.tvrongo.tv.util.Bg]).
 */
class ChannelRepository(
    private val api: TvroApi,
    private val assets: AssetsCatalog,
    private val parser: TvronParser,
    private val refreshBudgetMs: Long = REFRESH_BUDGET_MS,
) {

    @Volatile
    private var cache: CatalogResult? = null

    /**
     * Thread-uri „daemon”: dacă o cerere de rețea rămâne blocată, thread-ul nu
     * împiedică închiderea procesului.
     */
    private val pool = Executors.newFixedThreadPool(4) { runnable ->
        Thread(runnable, "tvro-refresh").apply { isDaemon = true }
    }

    /**
     * Catalogul local, disponibil instant. Nu atinge rețeaua.
     *
     * Rezultatul se păstrează în cache, deci apelurile repetate sunt gratuite.
     */
    fun loadCatalog(forceRefresh: Boolean = false): CatalogResult {
        if (!forceRefresh) {
            cache?.let { return it }
        }
        val base = assets.channels()
        val result = CatalogResult(
            channels = base,
            categories = assets.categoriesOf(base),
            fromNetwork = false,
            note = if (base.isEmpty()) {
                "Catalogul inclus în aplicație lipsește."
            } else {
                "Lista inclusă în aplicație (${base.size} canale)."
            },
        )
        cache = result
        return result
    }

    /**
     * Împrospătează lista de pe site și o îmbină cu cea inclusă în aplicație.
     *
     * Categoriile sunt descărcate **în paralel** (max 4 odată) și întregul
     * demers are un buget de [REFRESH_BUDGET_MS]; dacă site-ul nu răspunde la
     * timp, rezultatul este `null` și interfața rămâne cu lista locală.
     */
    fun refreshFromSite(): CatalogResult? {
        val base = loadCatalog()
        val remote = runCatching { fetchRemoteCatalog() }.getOrNull().orEmpty()
        if (remote.isEmpty()) return null

        val merged = LinkedHashMap<String, Channel>()
        base.channels.forEach { merged[it.pageUrl] = it }
        var added = 0
        remote.forEach { channel ->
            // Fără Map.putIfAbsent (cere Android 7): aplicația merge de la 5.0.
            if (!merged.containsKey(channel.pageUrl)) {
                merged[channel.pageUrl] = channel
                added++
            }
        }
        val result = CatalogResult(
            channels = merged.values.toList(),
            categories = assets.categoriesOf(merged.values.toList()),
            fromNetwork = true,
            note = when {
                added > 0 -> "Adăugate $added canale noi de pe site."
                else -> "Lista este la zi."
            },
        )
        cache = result
        return result
    }

    /** Grila de program și serverele unui canal. */
    fun loadDetail(channel: Channel): ChannelDetail {
        var programs: List<ProgramItem> = emptyList()
        var servers: List<ServerOption> = emptyList()

        runCatching {
            val page = api.fetchText(channel.pageUrl)
            if (page.ok) {
                val body = page.body.orEmpty()
                programs = parser.programs(body)
                val embedId = parser.embedId(body)
                if (!embedId.isNullOrBlank()) {
                    val embed = api.fetchText(
                        url = "https://tvron.me/embed_player.php?id=$embedId",
                        headers = mapOf("Referer" to channel.pageUrl),
                    )
                    if (embed.ok) servers = parser.servers(embed.body.orEmpty())
                }
            }
        }

        return ChannelDetail(channel = channel, programs = programs, servers = servers)
    }

    /**
     * Descarcă paginile de categorie în paralel.
     *
     * Fiecare cerere are timeout scurt, iar totalul nu depășește bugetul; dacă
     * site-ul e lent sau inaccesibil, listările reușite rămân, restul se
     * abandonează.
     */
    private fun fetchRemoteCatalog(): List<Channel> {
        val ids = (assets.categories().map { it.id } + AssetsCatalog.CATEGORY_ORDER).distinct()
        val deadline = System.currentTimeMillis() + refreshBudgetMs
        val tasks = ids.map { categoryId ->
            pool.submit<List<Channel>> {
                if (System.currentTimeMillis() > deadline) return@submit emptyList()
                val page = api.fetchText(
                    url = "https://tvron.me/category/$categoryId",
                    connectTimeoutMs = 6_000,
                    readTimeoutMs = 8_000,
                )
                if (page.ok) parser.channelsFromListing(page.body.orEmpty(), categoryId)
                else emptyList()
            }
        }
        val result = mutableListOf<Channel>()
        tasks.forEach { future ->
            val left = deadline - System.currentTimeMillis()
            if (left <= 0) {
                future.cancel(true)
            } else {
                runCatching { result += future.get(left, TimeUnit.MILLISECONDS) }
            }
        }
        return result.distinctBy { it.pageUrl }
    }

    private companion object {
        /** Cât așteptăm în total reîmprospătarea de pe site. */
        const val REFRESH_BUDGET_MS = 15_000L
    }
}
