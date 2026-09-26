package com.tvrongo.tv.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Catalogul inclu în aplicație (assets).
 *
 * Fișierele sunt copiate din APK-ul original, astfel că lista de canale și
 * serverele cunoscute funcționează și fără conexiune la internet.
 */
class AssetsCatalog(context: Context) {

    private val appContext = context.applicationContext

    @Volatile
    private var channelsCache: List<Channel>? = null

    @Volatile
    private var categoriesCache: List<Category>? = null

    @Volatile
    private var streamsCache: Map<String, List<String>>? = null

    /** Toate canalele din `assets/channels_fallback.json`. */
    fun channels(): List<Channel> =
        channelsCache ?: loadChannels().also { channelsCache = it }

    /** Categoriile, în ordinea preferată de interfață. */
    fun categories(): List<Category> =
        categoriesCache ?: categoriesOf(channels()).also { categoriesCache = it }

    /** Construiește lista de categorii pentru orice listă de canale. */
    fun categoriesOf(channels: List<Channel>): List<Category> {
        val present = channels.map { it.categoryId }.distinct()
        val ordered = CATEGORY_ORDER.filter { it in present } +
            present.filterNot { it in CATEGORY_ORDER }.sorted()
        return ordered.map { categoryId ->
            Category(categoryId, CATEGORY_TITLES[categoryId] ?: categoryId.replaceFirstChar { c -> c.uppercaseChar() })
        }
    }

    /** Fluxuri HLS cunoscute pentru pagina unui canal (cheie = URL pagină). */
    fun directStreams(pageUrl: String): List<String> =
        streams()[pageUrl.trimEnd('/')] ?: streams()[pageUrl].orEmpty()

    /** Toate intrările din `assets/streams.json`. */
    fun streams(): Map<String, List<String>> =
        streamsCache ?: loadStreams().also { streamsCache = it }

    private fun loadChannels(): List<Channel> {
        val raw = readAsset(ASSET_CHANNELS) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { i ->
                val obj = array.optJSONObject(i) ?: return@mapNotNull null
                val name = obj.optString("n").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val pageUrl = obj.optString("u").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                Channel(
                    id = pageUrl.trimEnd('/').substringAfterLast('/'),
                    name = name,
                    logoUrl = obj.optString("l").takeIf { it.isNotBlank() },
                    pageUrl = pageUrl,
                    categoryId = obj.optString("c").takeIf { it.isNotBlank() } ?: "altele",
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun loadStreams(): Map<String, List<String>> {
        val raw = readAsset(ASSET_STREAMS) ?: return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            obj.keys().asSequence().associateWith { key ->
                val arr = obj.optJSONArray(key) ?: JSONArray()
                (0 until arr.length()).mapNotNull { arr.optString(it).takeIf(String::isNotBlank) }
            }
        }.getOrDefault(emptyMap())
    }

    private fun readAsset(name: String): String? = runCatching {
        appContext.assets.open(name).bufferedReader().use { it.readText() }
    }.getOrNull()

    companion object {
        private const val ASSET_CHANNELS = "channels_fallback.json"
        private const val ASSET_STREAMS = "streams.json"

        val CATEGORY_TITLES: Map<String, String> = mapOf(
            "tv-generale" to "Canale generale",
            "stiri" to "Știri",
            "sport" to "Sport",
            "filme" to "Filme",
            "copii" to "Copii",
            "documentare" to "Documentare",
            "muzica" to "Muzică",
            "lifestyle" to "Lifestyle",
        )

        val CATEGORY_ORDER: List<String> = listOf(
            "tv-generale", "stiri", "sport", "filme", "copii", "documentare", "muzica", "lifestyle",
        )
    }
}
