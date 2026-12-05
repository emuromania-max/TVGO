package com.tvrongo.tv.data

import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Proxy HTTP local care:
 *  1) adaugă headerele cerute de serverele de flux (Origin, Referer, User-Agent)
 *     la FIECARE cerere (inclusiv segmentele .ts și redirecturile cross-host);
 *  2) elimină `#EXT-X-ENDLIST` și `#EXT-X-PLAYLIST-TYPE:VOD` din fluxurile live
 *     care le includ din greșeală (ex. `rundle.tv/proxy5.php` `*-got.htm`), ca
 *     `MediaPlayer` să nu oprească redarea după 3 segmente;
 *  3) face streaming în timp real pentru fluxuri MPEG-TS progresive continue
 *     (ex. `http://89.44.231.73:7000/primatv`) fără a bloca în memorie.
 */
class StreamProxy : Closeable {

    private val running = AtomicBoolean(false)
    private var server: ServerSocket? = null
    private val pool = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "tvro-proxy").apply { isDaemon = true }
    }

    /** Portul pe care ascultă proxy-ul, sau -1 dacă nu a pornit. */
    @Volatile
    var port: Int = -1
        private set

    /** Pornește proxy-ul. Idempotent: al doilea apel nu face nimic. */
    fun start(): Int {
        if (running.get()) return port
        synchronized(this) {
            if (running.get()) return port
            return try {
                val socket = ServerSocket()
                socket.reuseAddress = true
                socket.bind(InetSocketAddress("127.0.0.1", 0))
                server = socket
                port = socket.localPort
                running.set(true)
                pool.execute { acceptLoop(socket) }
                port
            } catch (error: IOException) {
                -1
            }
        }
    }

    /**
     * Adresa pe care o dă lui `MediaPlayer` pentru [url], cu headerele
     * [headers] aplicate la fiecare cerere către serverul real.
     */
    fun proxyUrl(url: String, headers: Map<String, String>): String {
        val encodedHeaders = encodeHeaders(headers)
        val path = if (url.lowercase().contains(".m3u8") || url.lowercase().contains("rundle.tv/proxy5.php")) {
            "/live.m3u8"
        } else {
            "/x"
        }
        return "http://127.0.0.1:$port$path?u=${URLEncoder.encode(url, "UTF-8")}" +
            "&h=${URLEncoder.encode(encodedHeaders, "UTF-8")}"
    }

    override fun close() {
        running.set(false)
        runCatching { server?.close() }
        server = null
        port = -1
    }

    // ------------------------------------------------------------- server

    private fun acceptLoop(socket: ServerSocket) {
        while (running.get()) {
            val client = try {
                socket.accept()
            } catch (_: IOException) {
                if (running.get()) continue else break
            }
            pool.execute { runCatching { serve(client) }.also { runCatching { client.close() } } }
        }
    }

    private fun serve(client: Socket) {
        client.tcpNoDelay = true
        client.soTimeout = CLIENT_TIMEOUT_MS
        val input = client.getInputStream()
        val output = client.getOutputStream()

        val requestLine = readLine(input) ?: return
        val parts = requestLine.split(' ')
        if (parts.size < 2) return
        val method = parts[0].uppercase()
        val target = parts[1]

        // Citim headerele până la linia goală.
        while (true) {
            val line = readLine(input) ?: break
            if (line.isEmpty()) break
        }

        val query = target.substringAfter('?', "")
        val params = parseQuery(query)
        val upstream = params["u"] ?: return
        val headers = params["h"]
            ?.split('&')
            ?.mapNotNull { pair ->
                val index = pair.indexOf('=')
                if (index <= 0) null
                else URLDecoder.decode(pair.substring(0, index), "UTF-8") to
                    URLDecoder.decode(pair.substring(index + 1), "UTF-8")
            }
            ?.toMap()
            .orEmpty()

        var connection: HttpURLConnection? = null
        try {
            connection = openWithRedirects(upstream, headers)
            if (connection == null) {
                respond(output, 502, "text/plain", "upstream indisponibil".toByteArray(), method)
                return
            }
            val finalUrl = connection.url?.toString() ?: upstream
            val contentType = connection.contentType ?: "application/octet-stream"
            val contentLen = connection.contentLengthLong

            // Citim primii octeți pentru a detecta sigur dacă răspunsul este un playlist #EXTM3U
            // (de ex. rundle.tv/proxy5.php nu se termină în .m3u8 în URL).
            val upstreamStream = connection.inputStream
            val peek = ByteArray(256)
            var peekLen = 0
            while (peekLen < peek.size) {
                val r = upstreamStream.read(peek, peekLen, peek.size - peekLen)
                if (r <= 0) break
                peekLen += r
            }

            val isPlaylist = looksLikePlaylist(finalUrl, contentType, peek, peekLen)
            if (isPlaylist) {
                val rest = upstreamStream.use { it.readBytes() }
                val all = ByteArray(peekLen + rest.size)
                System.arraycopy(peek, 0, all, 0, peekLen)
                System.arraycopy(rest, 0, all, peekLen, rest.size)
                val rewritten = rewritePlaylist(String(all, Charsets.UTF_8), headers, finalUrl)
                respond(output, 200, "application/vnd.apple.mpegurl", rewritten, method)
            } else if (contentLen > 0 && contentLen <= MAX_SEGMENT_BUFFER_BYTES) {
                // Segment .ts cu lungime cunoscută
                val rest = upstreamStream.use { it.readBytes() }
                val all = ByteArray(peekLen + rest.size)
                System.arraycopy(peek, 0, all, 0, peekLen)
                System.arraycopy(rest, 0, all, peekLen, rest.size)
                respond(output, 200, contentType, all, method)
            } else {
                // Flux continuu (ex. MPEG-TS direct fără Content-Length sau segment mare):
                // transmitem în timp real fără a aștepta EOF!
                val head = buildString {
                    append("HTTP/1.1 200 OK\r\n")
                    append("Content-Type: ").append(contentType).append("\r\n")
                    append("Connection: close\r\n\r\n")
                }
                output.write(head.toByteArray(Charsets.UTF_8))
                if (method != "HEAD") {
                    if (peekLen > 0) output.write(peek, 0, peekLen)
                    output.flush()
                    val buf = ByteArray(16 * 1024)
                    upstreamStream.use { ins ->
                        while (running.get()) {
                            val n = ins.read(buf)
                            if (n <= 0) break
                            output.write(buf, 0, n)
                            output.flush()
                        }
                    }
                }
            }
        } catch (_: IOException) {
            // Conexiunea închisă de player la schimbarea canalului/serverului este normală.
        } finally {
            connection?.disconnect()
        }
    }

    // ------------------------------------------------------------- client

    /**
     * Urmărește manual și redirecturile HTTP<->HTTPS (pe care `HttpURLConnection`
     * standard nu le urmărește automat), păstrând toate headerele la fiecare salt.
     */
    private fun openWithRedirects(url: String, headers: Map<String, String>): HttpURLConnection? {
        var current = url
        repeat(6) {
            val conn = URL(current).openConnection() as HttpURLConnection
            conn.connectTimeout = CONNECT_TIMEOUT_MS
            conn.readTimeout = READ_TIMEOUT_MS
            conn.instanceFollowRedirects = false
            conn.useCaches = false
            conn.setRequestProperty("User-Agent", headers["User-Agent"] ?: TvroApi.USER_AGENT)
            headers.forEach { (key, value) -> conn.setRequestProperty(key, value) }
            val code = conn.responseCode
            if (code in 300..399) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                if (loc.isNullOrBlank()) return null
                current = resolveUrl(loc, current)
            } else if (code in 200..299) {
                return conn
            } else {
                conn.disconnect()
                return null
            }
        }
        return null
    }

    /**
     * Rescrie playlist-ul:
     *  - elimină `#EXT-X-ENDLIST` și `#EXT-X-PLAYLIST-TYPE:VOD` pentru ca
     *    fluxurile live să nu se oprească după câteva secunde;
     *  - trece fiecare adresă de segment sau sub-playlist prin proxy.
     */
    private fun rewritePlaylist(
        playlist: String,
        headers: Map<String, String>,
        playlistUrl: String,
    ): ByteArray {
        val base = proxyBase()
        val encHeaders = URLEncoder.encode(encodeHeaders(headers), "UTF-8")
        val out = StringBuilder(playlist.length + 512)
        playlist.lineSequence().forEach { line ->
            val trimmed = line.trim()
            when {
                trimmed.equals("#EXT-X-ENDLIST", ignoreCase = true) -> {
                    // Ignorăm ENDLIST pe streamurile live TV.
                    return@forEach
                }

                trimmed.startsWith("#EXT-X-PLAYLIST-TYPE:VOD", ignoreCase = true) -> {
                    return@forEach
                }

                trimmed.isEmpty() || trimmed.startsWith("#") -> {
                    out.append(rewriteUriAttributes(trimmed, encHeaders, playlistUrl))
                }

                else -> {
                    val absolute = resolveUrl(trimmed, playlistUrl)
                    val path = if (absolute.lowercase().contains(".m3u8")) "/sub.m3u8" else "/x"
                    out.append(
                        "$base$path?u=${URLEncoder.encode(absolute, "UTF-8")}&h=$encHeaders",
                    )
                }
            }
            out.append('\n')
        }
        return out.toString().toByteArray(Charsets.UTF_8)
    }

    private fun rewriteUriAttributes(
        line: String,
        encodedHeaders: String,
        playlistUrl: String,
    ): String {
        val regex = Regex("""URI="([^"]+)"""")
        return regex.replace(line) { match ->
            val value = match.groupValues[1]
            if (!value.startsWith("http", ignoreCase = true) && !value.startsWith("/")) {
                return@replace match.value
            }
            val absolute = resolveUrl(value, playlistUrl)
            val encoded = URLEncoder.encode(absolute, "UTF-8")
            """URI="http://127.0.0.1:$port/x?u=$encoded&h=$encodedHeaders""""
        }
    }

    private fun proxyBase(): String = "http://127.0.0.1:$port"

    private fun encodeHeaders(headers: Map<String, String>): String =
        headers.entries.joinToString("&") { (key, value) ->
            "${URLEncoder.encode(key, "UTF-8")}=${URLEncoder.encode(value, "UTF-8")}"
        }

    /**
     * Rezolvă o adresă din playlist (relativă sau absolută) față de adresa
     * playlist-ului însuși, ținând cont și de eventualii parametri `?query`.
     */
    private fun resolveUrl(candidate: String, playlistUrl: String): String {
        if (candidate.startsWith("http://", true) || candidate.startsWith("https://", true)) {
            return candidate
        }
        if (candidate.startsWith("//")) return "https:$candidate"
        val cleanBase = playlistUrl.substringBefore('?')
        val directory = cleanBase.substringBeforeLast('/', "")
        return when {
            candidate.startsWith("/") -> {
                val schemeAndHost = cleanBase.substringBefore("://", "") +
                    "://" + cleanBase.substringAfter("://").substringBefore('/')
                schemeAndHost + candidate
            }

            directory.isEmpty() -> candidate
            else -> "$directory/$candidate"
        }
    }

    private fun looksLikePlaylist(
        url: String,
        contentType: String?,
        peek: ByteArray,
        peekLen: Int,
    ): Boolean {
        if (peekLen >= 7) {
            val head = String(peek, 0, peekLen.coerceAtMost(64), Charsets.UTF_8).trimStart()
            if (head.startsWith("#EXTM3U")) return true
        }
        if (url.substringBefore('?').endsWith(".m3u8", ignoreCase = true)) return true
        val type = contentType?.lowercase().orEmpty()
        return type.contains("mpegurl") || type.contains("x-mpegurl") || type.contains("m3u")
    }

    // ------------------------------------------------------------- http

    private fun parseQuery(query: String): Map<String, String> {
        if (query.isEmpty()) return emptyMap()
        return query.split('&').mapNotNull { pair ->
            val index = pair.indexOf('=')
            if (index <= 0) null
            else URLDecoder.decode(pair.substring(0, index), "UTF-8") to
                URLDecoder.decode(pair.substring(index + 1), "UTF-8")
        }.toMap()
    }

    private fun readLine(input: InputStream): String? {
        val out = ByteArrayOutputStream()
        while (true) {
            val byte = input.read()
            if (byte == -1) {
                return if (out.size() == 0) null else out.toString("UTF-8")
            }
            if (byte == LINE_FEED) {
                val raw = out.toByteArray()
                val end = if (raw.isNotEmpty() && raw.last().toInt() == CARRIAGE_RETURN) {
                    raw.size - 1
                } else {
                    raw.size
                }
                return String(raw, 0, end, Charsets.UTF_8)
            }
            out.write(byte)
        }
    }

    private fun respond(
        output: OutputStream,
        code: Int,
        contentType: String,
        body: ByteArray,
        method: String,
    ) {
        val head = buildString {
            append("HTTP/1.1 ")
            append(code)
            append(if (code == 200) " OK" else " Error")
            append("\r\n")
            append("Content-Type: ").append(contentType).append("\r\n")
            append("Content-Length: ").append(body.size).append("\r\n")
            append("Accept-Ranges: none\r\n")
            append("Connection: close\r\n")
            append("\r\n")
        }
        output.write(head.toByteArray(Charsets.UTF_8))
        if (method != "HEAD") {
            output.write(body)
        }
        output.flush()
    }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 8_000
        const val READ_TIMEOUT_MS = 14_000
        const val CLIENT_TIMEOUT_MS = 15_000
        const val MAX_SEGMENT_BUFFER_BYTES = 16L * 1024L * 1024L
        const val LINE_FEED = 10
        const val CARRIAGE_RETURN = 13
    }
}
