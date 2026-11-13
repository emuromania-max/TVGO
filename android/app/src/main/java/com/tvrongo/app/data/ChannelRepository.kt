package com.tvrongo.app.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Punctul central de date: combină canalele și sursele din APK cu sursele
 * salvate de utilizator / extrase din tvron.me (Room).
 */
class ChannelRepository private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val db = AppDatabase.get(appContext)
    private val sourceDao = db.sourceDao()

    @Volatile
    private var channelsCache: List<Channel>? = null

    /** Toate canalele (din assets). */
    suspend fun channels(): List<Channel> = withContext(Dispatchers.IO) {
        channelsCache ?: DirectStreams.channels(appContext).also { channelsCache = it }
    }

    /** Canale pentru o singură categorie (în ordinea din fișier). */
    suspend fun channelsFor(category: String): List<Channel> =
        channels().filter { it.c == category }

    /**
     * Lista completă, selectabilă, de surse pentru un canal:
     * surse din APK (mai întâi), apoi cele adăugate/extrase de utilizator,
     * apoi candidații (netestați). Sursele "ascunse" (șterse de utilizator) lipsesc.
     */
    suspend fun sourcesFor(channelKey: String): List<StreamSource> = withContext(Dispatchers.IO) {
        val bundled = DirectStreams.bundled(appContext)[channelKey].orEmpty()
        val candidates = DirectStreams.candidates(appContext)[channelKey].orEmpty()
        val rows = sourceDao.forChannel(channelKey)

        val hidden = rows.filter { it.origin == "HIDDEN" }.map { it.url }.toSet()
        val userRows = rows.filter { it.origin != "HIDDEN" }

        val result = ArrayList<StreamSource>()
        for (s in bundled) if (s.url !in hidden) result.add(s)
        for (r in userRows) {
            if (result.none { it.url == r.url }) {
                val origin = if (r.origin == "EXTRACTED") SourceOrigin.EXTRACTED else SourceOrigin.USER
                result.add(
                    StreamSource(
                        label = r.label ?: DirectStreams.autoName(r.url, result.size, origin),
                        url = r.url,
                        origin = origin
                    )
                )
            }
        }
        for (s in candidates) if (s.url !in hidden && result.none { it.url == s.url }) result.add(s)
        result
    }

    /** Numărul de surse (pt. badge-ul din lista de canale). */
    suspend fun sourceCount(channelKey: String): Int = sourcesFor(channelKey).size

    /** Adaugă o sursă manuală. */
    suspend fun addUserSource(channelKey: String, label: String, url: String) {
        withContext(Dispatchers.IO) {
            // elimină orice rând vechi (inclusiv „mormântul" HIDDEN) pentru acest URL
            sourceDao.deleteAnyByUrl(channelKey, url)
            sourceDao.insert(
                SourceEntity(
                    channelKey = channelKey,
                    url = url.trim(),
                    label = label.trim().ifEmpty { null },
                    origin = "USER",
                    sortOrder = 100
                )
            )
        }
    }

    /** Modifică o sursă existentă (doar cele USER/EXTRACTED). */
    suspend fun updateSource(entity: SourceEntity) = withContext(Dispatchers.IO) {
        sourceDao.update(entity)
    }

    /**
     * Șterge o sursă. Se elimină orice rând pentru URL-ul respectiv și se
     * adaugă un „mormânt" (HIDDEN) ca sursele din APK cu același URL să nu
     * reapară. „Restaură implicite" elimină mormintele.
     */
    suspend fun deleteSource(channelKey: String, source: StreamSource) =
        withContext(Dispatchers.IO) {
            sourceDao.deleteAnyByUrl(channelKey, source.url)
            sourceDao.insert(
                SourceEntity(
                    channelKey = channelKey,
                    url = source.url,
                    label = null,
                    origin = "HIDDEN"
                )
            )
        }

    /** Resetează la sursele implicite (elimină ascunderile). */
    suspend fun restoreDefaults(channelKey: String) = withContext(Dispatchers.IO) {
        sourceDao.clearHidden(channelKey)
    }

    /** Salvează surse extrase din tvron.me (evită duplicatele). */
    suspend fun addExtractedSources(channelKey: String, urls: List<String>): Int =
        withContext(Dispatchers.IO) {
            val existing = sourcesFor(channelKey).map { it.url }.toSet()
            var added = 0
            for (u in urls) {
                if (u in existing) continue
                sourceDao.deleteAnyByUrl(channelKey, u)
                sourceDao.insert(
                    SourceEntity(
                        channelKey = channelKey,
                        url = u,
                        label = null,
                        origin = "EXTRACTED",
                        sortOrder = 200
                    )
                )
                added++
            }
            added
        }

    /** Toate sursele salvate local (pt. export). */
    suspend fun allUserSources(): List<SourceEntity> = withContext(Dispatchers.IO) {
        sourceDao.all().filter { it.origin != "HIDDEN" }
    }

    /** Importă un set de surse (ex. din fișier JSON exportat). */
    suspend fun importSources(entities: List<SourceEntity>): Int = withContext(Dispatchers.IO) {
        var n = 0
        for (e in entities) {
            sourceDao.deleteAnyByUrl(e.channelKey, e.url)
            sourceDao.insert(e.copy(id = 0))
            n++
        }
        n
    }

    suspend fun userSourceRows(channelKey: String): List<SourceEntity> =
        withContext(Dispatchers.IO) { sourceDao.forChannel(channelKey).filter { it.origin != "HIDDEN" } }

    companion object {
        @Volatile
        private var instance: ChannelRepository? = null

        fun get(context: Context): ChannelRepository =
            instance ?: synchronized(this) {
                instance ?: ChannelRepository(context).also { instance = it }
            }
    }
}
