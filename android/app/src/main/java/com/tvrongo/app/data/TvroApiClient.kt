package com.tvrongo.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/** Client HTTP pentru paginile tvron.me (listă canale, detalii canal, grilă). */
object TvroApiClient {

    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 13) TVRON-GO/1.8 (KHTML, like Gecko) Chrome/120 Mobile Safari/537.36"

    /** Descarcă textul unei pagini. Returnează null la orice eroare. */
    suspend fun fetchPage(url: String): String? = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .header("Accept", "text/html,application/xhtml+xml,*/*")
                .build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) resp.body?.string() else null
            }
        } catch (e: Exception) {
            null
        }
    }

    /** Verifică dacă gazda răspunde (folosit în diagnoză). */
    suspend fun ping(url: String): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        try {
            val start = System.currentTimeMillis()
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .head()
                .build()
            client.newCall(req).execute().use { resp ->
                val ms = System.currentTimeMillis() - start
                (resp.isSuccessful || resp.code in 300..499) to "HTTP ${resp.code} în ${ms}ms"
            }
        } catch (e: Exception) {
            false to (e.javaClass.simpleName + ": " + (e.message ?: "eroare necunoscută"))
        }
    }
}
