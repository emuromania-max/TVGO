package com.tvrongo.tv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Surasa unică de date pentru interfață.
 *
 * Ordinea de încercare:
 *  1. catalogul din `assets` (mereu disponibil, funcționează offline)
 *  2. reîmprospătare de pe site (pagini de categorie) la cerere
 *
 * Detaliile unui canal (grilă + servere) se iau întotdeauna de pe site.
 */
class ChannelRepository(
    private val api: TvroApi,
    private val assets: AssetsCatalog,
    private val parser: TvronParser,
) {

    @Volatile
    private var cache: CatalogResult? = null

    /** Catalogul de canale, grupat pe categorii. */
    suspend fun loadCatalog(forceRefresh: Boolean = false): CatalogResult =
        withContext(Dispatchers.IO) {
            cache?.takeIf { !forceRefresh }?.let { return@withContext it }

            val base = assets.channels()
            if (base.isEmpty()) {
                val failure = CatalogResult(
                    channels = emptyList(),
                    categories = emptyList(),
                    fromNetwork = false,
                    note = "Catalogul inclus în aplicație lipsește.",
                )
                cache = failure
                return@withContext failure
            }

            val merged = LinkedHashMap<String, Channel>()
            base.forEach { merged[it.pageUrl] = it }

            var fromNetwork = false
            var note: String? = null

            runCatching { fetchRemoteCatalog() }
                .onSuccess { remote ->
                    when {
                        remote.isEmpty() ->
                            note = "Lista vine din aplicație (site-ul nu a răspuns la reîmprospătare)."

                        else -> {
                            var added = 0
                            remote.forEach { channel ->
                                if (merged.putIfAbsent(channel.pageUrl, channel) == null) added++
                            }
                            fromNetwork = added > 0
                            note = if (added > 0) {
                                "Adăugate $added canale noi de pe site."
                            } else {
                                "Lista este la zi."
                            }
                        }
                    }
                }
                .onFailure { error ->
                    note = "Reîmprospătare eșuată (${error.message ?: "eroare"}). Lista vine din aplicație."
                }

            val result = CatalogResult(
                channels = merged.values.toList(),
                categories = assets.categoriesOf(merged.values.toList()),
                fromNetwork = fromNetwork,
                note = note,
            )
            cache = result
            result
        }

    /** Grila de program și serverele unui canal. */
    suspend fun loadDetail(channel: Channel): ChannelDetail = withContext(Dispatchers.IO) {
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

        ChannelDetail(channel = channel, programs = programs, servers = servers)
    }

    private fun fetchRemoteCatalog(): List<Channel> {
        val result = mutableListOf<Channel>()
        val categoryIds = (assets.categories().map { it.id } + AssetsCatalog.CATEGORY_ORDER).distinct()
        categoryIds.forEach { categoryId ->
            val page = api.fetchText("https://tvron.me/category/$categoryId")
            if (page.ok) {
                result += parser.channelsFromListing(page.body.orEmpty(), categoryId)
            }
        }
        return result.distinctBy { it.pageUrl }
    }
}
