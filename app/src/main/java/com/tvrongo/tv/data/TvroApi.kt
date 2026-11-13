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
            connection = open(url, headers)
            connection.setRequestProperty("Range", "bytes=0-4095")
            connection.connectTimeout = PROBE_TIMEOUT_MS
            connection.readTimeout = PROBE_TIMEOUT_MS
            val code = connection.responseCode
            val contentType = connection.contentType
            val ok = code in 200..299 && looksLikeStream(contentType, url)
            // Golim câteva octeți ca să fim siguri că serverul chiar servește date.
            if (ok) drain(connection.inputStream)
            Probe(code = code, contentType = contentType, ok = ok)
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

    /** Rezultatul verificării unui playlist HLS (nu doar „răspunde cu 200”). */
    data class PlaylistProbe(
        val ok: Boolean,
        val code: Int,
        val mediaSequence: Long = -1,
        val segments: Int = 0,
        val targetDuration: Int = 0,
        val segmentCode: Int = -1,
        val error: String? = null,
    ) {
        /** Câte secunde de flux sunt în fereastra live. */
        val windowSeconds: Int get() = segments * targetDuration
    }

    /**
     * Verifică un candidat HLS cum trebuie, nu doar dacă răspunde cu 200.
     *
     * Descarcă playlist-ul (urmează și un master playlist până la lista de
     * segmente), numără segmentele și apoi cere **ultimul segment** cu
     * `Range: bytes=0-4095`. Se prind exact cazurile care strică redarea pe
     * televizor: playlist înghețat, segmente care răspund 403 fără
     * Referer/Origin, fereastră live prea mică sau flux terminat.
     */
    fun probePlaylist(url: String, headers: Map<String, String> = emptyMap()): PlaylistProbe {
        return try {
            val first = fetchText(
                url = url,
                headers = headers,
                maxChars = 256_000,
                connectTimeoutMs = PROBE_TIMEOUT_MS,
                readTimeoutMs = PROBE_TIMEOUT_MS,
            )
            if (!first.ok) {
                return PlaylistProbe(ok = false, code = first.code, error = first.error ?: "HTTP ${first.code}")
            }
            var body = first.body.orEmpty()
            var base = url
            if (body.contains("#EXT-X-STREAM-INF")) {
                val variant = body.lineSequence()
                    .map { it.trim() }
                    .firstOrNull { it.isNotEmpty() && !it.startsWith("#") }
                    ?: return PlaylistProbe(ok = false, code = first.code, error = "master fără variante")
                val variantUrl = resolveUrl(variant, base)
                val second = fetchText(
                    url = variantUrl,
                    headers = headers,
                    maxChars = 256_000,
                    connectTimeoutMs = PROBE_TIMEOUT_MS,
                    readTimeoutMs = PROBE_TIMEOUT_MS,
                )
                if (!second.ok) {
                    return PlaylistProbe(ok = false, code = second.code, error = "variantă HTTP ${second.code}")
                }
                body = second.body.orEmpty()
                base = variantUrl
            }
            val target = Regex("(?m)^#EXT-X-TARGETDURATION:\\s*(\\d+)")
                .find(body)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            val sequence = Regex("(?m)^#EXT-X-MEDIA-SEQUENCE:\\s*(\\d+)")
                .find(body)?.groupValues?.get(1)?.toLongOrNull() ?: -1L
            val segments = body.lineSequence().count { it.startsWith("#EXTINF") }
            if (body.contains("#EXT-X-ENDLIST")) {
                return PlaylistProbe(ok = false, code = first.code, segments = segments, error = "flux terminat (are ENDLIST)")
            }
            if (segments < MIN_SEGMENTS) {
                return PlaylistProbe(ok = false, code = first.code, segments = segments, error = "doar $segments segmente")
            }
            val last = body.lineSequence()
                .map { it.trim() }
                .lastOrNull { it.isNotEmpty() && !it.startsWith("#") }
                ?: return PlaylistProbe(ok = false, code = first.code, segments = segments, error = "fără adresă de segment")
            val segmentCode = segmentStatus(resolveUrl(last, base), headers)
            PlaylistProbe(
                ok = segmentCode in 200..299,
                code = first.code,
                mediaSequence = sequence,
                segments = segments,
                targetDuration = target,
                segmentCode = segmentCode,
                error = if (segmentCode in 200..299) null else "ultimul segment: HTTP $segmentCode",
            )
        } catch (error: Exception) {
            PlaylistProbe(ok = false, code = -1, error = error.message ?: error.javaClass.simpleName)
        }
    }

    /** Cere doar primii octeți dintr-un segment și întoarce codul HTTP. */
    private fun segmentStatus(url: String, headers: Map<String, String>): Int {
        var connection: HttpURLConnection? = null
        return try {
            connection = open(url, headers, PROBE_TIMEOUT_MS, PROBE_TIMEOUT_MS)
            connection.setRequestProperty("Range", "bytes=0-4095")
            val code = connection.responseCode
            if (code in 200..299) drain(connection.inputStream)
            code
        } catch (_: Exception) {
            -1
        } finally {
            connection?.disconnect()
        }
    }

    // ------------------------------------------------------------- intern

    /** Rezolvă o adresă relativă din playlist față de adresa playlist-ului. */
    private fun resolveUrl(candidate: String, playlistUrl: String): String {
        if (candidate.startsWith("http://", true) || candidate.startsWith("https://", true)) return candidate
        if (candidate.startsWith("//")) return "https:$candidate"
        val base = playlistUrl.substringBefore('?')
        return when {
            candidate.startsWith("/") -> {
                val scheme = base.substringBefore("://", "")
                val host = base.substringAfter("://", "").substringBefore('/')
                "$scheme://$host$candidate"
            }

            else -> "${base.substringBeforeLast('/', "")}/$candidate"
        }
    }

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

    private fun drain(stream: java.io.InputStream?) {
        if (stream == null) return
        val buffer = ByteArray(2048)
        var total = 0
        try {
            while (total < 8192) {
                val read = stream.read(buffer)
                if (read <= 0) break
                total += read
            }
        } catch (_: Exception) {
            // Un flux tăiat brusc după primele octeți este acceptabil la testare.
        } finally {
            try {
                stream.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun charsetOf(contentType: String?): Charset {
        val raw = contentType?.substringAfter("charset=", "")?.substringBefore(';')?.trim()
        if (!raw.isNullOrBlank()) {
            val named = runCatching { Charset.forName(raw) }.getOrNull()
            if (named != null) return named
        }
        return Charsets.UTF_8
    }

    private fun looksLikeStream(contentType: String?, url: String): Boolean {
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

        /** Sub atâtea segmente, fereastra live e prea mică pentru redare stabilă. */
        private const val MIN_SEGMENTS = 3
    }
}
