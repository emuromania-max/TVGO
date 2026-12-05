package com.tvrongo.tv.data

import java.io.CharArrayWriter
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.Charset
import java.util.zip.GZIPInputStream

/**
 * Client HTTP pentru tvron.me și pentru serverele de flux.
 *
 * Folosește doar `HttpURLConnection` din framework, ca aplicația să nu aibă
 * nicio dependență externă. Păstrează un User-Agent de browser și trimite
 * Referer-ul site-ului, pentru că majoritatea serverelor de flux resping
 * cererile fără aceste headere.
 */
open class TvroApi {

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
    open fun fetchText(
        url: String,
        headers: Map<String, String> = emptyMap(),
        maxChars: Int = 500_000,
        connectTimeoutMs: Int = CONNECT_TIMEOUT_MS,
        readTimeoutMs: Int = READ_TIMEOUT_MS,
    ): Page {
        val started = System.currentTimeMillis()
        var connection: HttpURLConnection? = null
        return try {
            connection = open(url, headers, connectTimeoutMs, readTimeoutMs)
            val code = connection.responseCode
            val charset = charsetOf(connection.getHeaderField("Content-Type"))
            val body = if (code in 200..299) {
                readBody(connection.inputStream, charset, maxChars)
            } else {
                connection.errorStream?.let { readBody(it, charset, maxChars) }
            }
            Page(
                code = code,
                body = body,
                elapsedMs = System.currentTimeMillis() - started,
            )
        } catch (error: Exception) {
            Page(
                code = -1,
                body = null,
                error = error.message ?: error.javaClass.simpleName,
                elapsedMs = System.currentTimeMillis() - started,
            )
        } finally {
            connection?.disconnect()
        }
    }

    /**
     * Testează rapid dacă un flux răspunde: primește doar primele KB
     * și verifică tipul de conținut. Nu descarcă tot stream-ul.
     */
    fun probe(url: String, headers: Map<String, String> = emptyMap()): Probe {
        val started = System.currentTimeMillis()
        var connection: HttpURLConnection? = null
        return try {
            connection = open(url, headers, PROBE_TIMEOUT_MS, PROBE_TIMEOUT_MS)
            val code = connection.responseCode
            val contentType = connection.contentType
            val sample = if (code in 200..299) drainSample(connection.inputStream) else ByteArray(0)
            val ok = code in 200..299 && looksLikeStream(contentType, url, sample)
            Probe(
                code = code,
                contentType = contentType,
                ok = ok,
                elapsedMs = System.currentTimeMillis() - started,
            )
        } catch (error: Exception) {
            Probe(
                code = -1,
                contentType = null,
                ok = false,
                error = error.message ?: error.javaClass.simpleName,
                elapsedMs = System.currentTimeMillis() - started,
            )
        } finally {
            connection?.disconnect()
        }
    }

    // ------------------------------------------------------------- intern

    private fun open(
        url: String,
        headers: Map<String, String>,
        connectTimeoutMs: Int = CONNECT_TIMEOUT_MS,
        readTimeoutMs: Int = READ_TIMEOUT_MS,
    ): HttpURLConnection {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = connectTimeoutMs
        connection.readTimeout = readTimeoutMs
        connection.instanceFollowRedirects = true
        connection.useCaches = false
        connection.setRequestProperty("User-Agent", USER_AGENT)
        connection.setRequestProperty("Accept-Language", "ro-RO,ro;q=0.9,en;q=0.8")
        connection.setRequestProperty("Accept-Encoding", "identity")
        connection.setRequestProperty("Referer", headers["Referer"] ?: BASE_REFERER)
        headers.forEach { (key, value) ->
            if (!key.equals("Referer", ignoreCase = true)) {
                connection.setRequestProperty(key, value)
            }
        }
        return connection
    }

    private fun readBody(stream: java.io.InputStream, charset: Charset, maxChars: Int): String {
        val reader = stream.bufferedReader(charset)
        val buffer = CharArray(16 * 1024)
        val out = CharArrayWriter(maxChars.coerceAtMost(64 * 1024))
        var read = reader.read(buffer)
        while (read > 0 && out.size() < maxChars) {
            out.write(buffer, 0, read)
            read = reader.read(buffer)
        }
        reader.close()
        return out.toString()
    }

    private fun drainSample(stream: java.io.InputStream?): ByteArray {
        if (stream == null) return ByteArray(0)
        val out = java.io.ByteArrayOutputStream(1024)
        val buffer = ByteArray(1024)
        try {
            while (out.size() < 2048) {
                val read = stream.read(buffer)
                if (read <= 0) break
                out.write(buffer, 0, read)
            }
        } catch (_: Exception) {
            // Un flux tăiat brusc după primii octeți este acceptabil la testare.
        } finally {
            try {
                stream.close()
            } catch (_: Exception) {
            }
        }
        return out.toByteArray()
    }

    private fun charsetOf(contentType: String?): Charset {
        val raw = contentType?.substringAfter("charset=", "")?.substringBefore(';')?.trim()
        if (!raw.isNullOrBlank()) {
            val named = runCatching { Charset.forName(raw) }.getOrNull()
            if (named != null) return named
        }
        return Charsets.UTF_8
    }

    private fun looksLikeStream(contentType: String?, url: String, sample: ByteArray = ByteArray(0)): Boolean {
        if (sample.size >= 7) {
            val head = String(sample, 0, sample.size.coerceAtMost(64), Charsets.UTF_8).trimStart()
            if (head.startsWith("#EXTM3U")) return true
            if (sample[0] == 0x47.toByte()) return true // MPEG-TS sync byte 0x47
        }
        val type = contentType?.lowercase().orEmpty()
        val isPlaylist = type.contains("mpegurl") || type.contains("m3u") || type.contains("x-mpegurl")
        val isVideo = type.startsWith("video/") || type.contains("octet-stream") || type.contains("mp2t")
        return isPlaylist || isVideo || url.substringBefore('?').endsWith(".m3u8", ignoreCase = true)
    }

    companion object {
        const val BASE_URL = "https://tvron.me/"
        const val BASE_REFERER = "https://tvron.me/"
        const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 12; Android TV) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/124.0.0.0 Safari/537.36"
        private const val CONNECT_TIMEOUT_MS = 12_000
        private const val READ_TIMEOUT_MS = 20_000
        private const val PROBE_TIMEOUT_MS = 8_000
    }
}
