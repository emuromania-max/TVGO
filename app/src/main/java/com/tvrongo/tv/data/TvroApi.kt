package com.tvrongo.tv.data

import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Client HTTP pentru tvron.me și pentru serverele de flux.
 *
 * Păstrează un User-Agent de browser și trimite Referer-ul site-ului, pentru că
 * majoritatea serverelor de flux resping cererile fără aceste headere.
 */
class TvroApi {

    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(CONNECT_TIMEOUT_SEC, TimeUnit.SECONDS)
            .readTimeout(READ_TIMEOUT_SEC, TimeUnit.SECONDS)
            .callTimeout(CALL_TIMEOUT_SEC, TimeUnit.SECONDS)
            .followRedirects(true)
            .retryOnConnectionFailure(true)
            .build()
    }

    /** Rezultatul descărcării unei pagini. */
    data class Page(
        val code: Int,
        val body: String?,
        val error: String? = null,
        val elapsedMs: Long = 0,
    ) {
        val ok: Boolean get() = code in 200..299 && body != null
    }

    /** Rezultatul testării rapide a unui flux. */
    data class Probe(
        val code: Int,
        val contentType: String?,
        val ok: Boolean,
        val error: String? = null,
        val elapsedMs: Long = 0,
    )

    /**
     * Descarcă o pagină HTML/JSON. Întoarce [Page] cu codul HTTP,
     * corpul (limitat la [maxChars]) sau motivul eșecului.
     */
    fun fetchText(
        url: String,
        headers: Map<String, String> = emptyMap(),
        maxChars: Int = 500_000,
    ): Page {
        val started = System.currentTimeMillis()
        return runCatching {
            val request = Request.Builder()
                .url(url)
                .headers(defaultHeaders(headers))
                .get()
                .build()
            client.newCall(request).execute().use { response ->
                val body = response.body?.string()?.take(maxChars)
                Page(
                    code = response.code,
                    body = body,
                    elapsedMs = System.currentTimeMillis() - started,
                )
            }
        }.getOrElse { error ->
            Page(
                code = -1,
                body = null,
                error = error.message ?: error.javaClass.simpleName,
                elapsedMs = System.currentTimeMillis() - started,
            )
        }
    }

    /**
     * Testează rapid dacă un flux răspunde: primește doar primele KB
     * și verifică tipul de conținut. Nu descarcă tot stream-ul.
     */
    fun probe(url: String, headers: Map<String, String> = emptyMap()): Probe {
        val started = System.currentTimeMillis()
        return runCatching {
            val builder = Request.Builder()
                .url(url)
                .headers(defaultHeaders(headers))
                .header("Range", "bytes=0-4095")
                .get()
            client.newCall(builder.build()).execute().use { response ->
                val contentType = response.header("Content-Type")
                Probe(
                    code = response.code,
                    contentType = contentType,
                    ok = response.isSuccessful && looksLikeStream(contentType, url),
                    elapsedMs = System.currentTimeMillis() - started,
                )
            }
        }.getOrElse { error ->
            Probe(
                code = -1,
                contentType = null,
                ok = false,
                error = error.message ?: error.javaClass.simpleName,
                elapsedMs = System.currentTimeMillis() - started,
            )
        }
    }

    private fun looksLikeStream(contentType: String?, url: String): Boolean {
        val type = contentType?.lowercase().orEmpty()
        val isPlaylist = type.contains("mpegurl") || type.contains("m3u") || type.contains("x-mpegurl")
        val isVideo = type.startsWith("video/") || type.contains("octet-stream") || type.contains("mp2t")
        return isPlaylist || isVideo || url.substringBefore('?').endsWith(".m3u8", ignoreCase = true)
    }

    private fun defaultHeaders(extra: Map<String, String>): okhttp3.Headers {
        val builder = okhttp3.Headers.Builder()
            .set("User-Agent", USER_AGENT)
            .set("Accept-Language", "ro-RO,ro;q=0.9,en;q=0.8")
        builder.set("Referer", extra["Referer"] ?: BASE_REFERER)
        extra.forEach { (key, value) ->
            if (!key.equals("Referer", ignoreCase = true)) builder.set(key, value)
        }
        return builder.build()
    }

    companion object {
        const val BASE_URL = "https://tvron.me/"
        const val BASE_REFERER = "https://tvron.me/"
        const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 12; Android TV) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/124.0.0.0 Safari/537.36"
        private const val CONNECT_TIMEOUT_SEC = 12L
        private const val READ_TIMEOUT_SEC = 20L
        private const val CALL_TIMEOUT_SEC = 25L
    }
}
