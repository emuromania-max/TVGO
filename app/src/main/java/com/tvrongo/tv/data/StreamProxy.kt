package com.tvrongo.tv.data

import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Proxy HTTP local care adaugă headerele cerute de serverele de flux.
 *
 * ## De ce e nevoie
 *
 * `MediaPlayer` din framework trimite headerele personalizate (Referer,
 * User-Agent, X-Device-Referer) **doar la prima cerere**. Când playlist-ul
 * redirecționează, când segmentele stau pe alt host sau când playlist-ul live
 * este reîncărcat, cererile pleacă fără headere — iar serverele de flux ale
 * site-ilor românești răspund 403. ExoPlayer (Media3), folosit de aplicația
 * originală, reface cererea cu headerele de fiecare dată; de acolo și
 * diferența de comportament.
 *
 * Proxy-ul nostru stă pe `127.0.0.1`, ia cererile lui `MediaPlayer`, reface
 * cererea către serverul real **cu headerele corecte**, și înlocuiește în
 * playlist adresele segmentelor cu adrese care trec tot prin proxy. Rezultatul:
 * `MediaPlayer` se comportă ca și cum ar fi ExoPlayer.
 *
 * ```
 * MediaPlayer ──► 127.0.0.1:PORT/x?u=…&h=… ──► serverul real (cu headere)
 * ```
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
        val encodedHeaders = headers.entries.joinToString("&") { (key, value) ->
            "${URLEncoder.encode(key, "UTF-8")}=${URLEncoder.encode(value, "UTF-8")}"
        }
        return "http://127.0.0.1:$port/x?u=${URLEncoder.encode(url, "UTF-8")}" +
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

        // Citim headerele până la linia goală (le ignorăm, dar trebuie consumate).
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

        val body = fetch(upstream, headers)
        if (body == null) {
            respond(output, 502, "text/plain", "upstream indisponibil".toByteArray(), method)
            return
        }

        val isPlaylist = looksLikePlaylist(upstream, body.contentType)
        val payload = if (isPlaylist) {
            rewritePlaylist(String(body.bytes, Charsets.UTF_8), headers, upstream)
        } else {
            body.bytes
        }
        val contentType = if (isPlaylist) "application/vnd.apple.mpegurl" else body.contentType
        respond(output, 200, contentType, payload, method)
    }

    // ------------------------------------------------------------- client

    private data class Upstream(val bytes: ByteArray, val contentType: String)

    private fun fetch(url: String, headers: Map<String, String>): Upstream? {
        return try {
            val connection = java.net.URL(url).openConnection() as java.net.HttpURLConnection
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.instanceFollowRedirects = true
            connection.setRequestProperty("User-Agent", headers["User-Agent"] ?: TvroApi.USER_AGENT)
            headers.forEach { (key, value) -> connection.setRequestProperty(key, value) }
            if (connection.responseCode !in 200..299) {
                connection.disconnect()
                return null
            }
            val bytes = connection.inputStream.use { it.readBytes() }
            val contentType = connection.contentType ?: "application/octet-stream"
            connection.disconnect()
            Upstream(bytes, contentType)
        } catch (_: IOException) {
            null
        }
    }

    /**
     * Rescrie playlist-ul: fiecare adresă de segment (relativă sau absolută)
     * devine o adresă care trece prin proxy, ca și segmentele să poarte
     * headerele corecte.
     */
    private fun rewritePlaylist(
        playlist: String,
        headers: Map<String, String>,
        playlistUrl: String,
    ): ByteArray {
        val base = proxyBase()
        val out = StringBuilder(playlist.length + 512)
        playlist.lineSequence().forEach { line ->
            val trimmed = line.trim()
            when {
                trimmed.isEmpty() || trimmed.startsWith("#") -> {
                    // Atributele URI din tag-uri (EXT-X-KEY, EXT-X-MAP) trec și ele prin proxy.
                    out.append(rewriteUriAttributes(trimmed, headers, playlistUrl))
                }

                else -> {
                    val absolute = resolveUrl(trimmed, playlistUrl)
                    out.append(
                        "$base/x?u=${URLEncoder.encode(absolute, "UTF-8")}" +
                            "&h=${URLEncoder.encode(encodeHeaders(headers), "UTF-8")}",
                    )
                }
            }
            out.append('\n')
        }
        return out.toString().toByteArray(Charsets.UTF_8)
    }

    private fun rewriteUriAttributes(
        line: String,
        headers: Map<String, String>,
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
            val encodedHeaders = URLEncoder.encode(encodeHeaders(headers), "UTF-8")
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
     * playlist-ului însuși, ca la orice URL din HTTP.
     */
    private fun resolveUrl(candidate: String, playlistUrl: String): String {
        if (candidate.startsWith("http://", true) || candidate.startsWith("https://", true)) {
            return candidate
        }
        if (candidate.startsWith("//")) return "https:$candidate"
        // Directorul playlist-ului: tot ce e înaintea ultimului '/'.
        val directory = playlistUrl.substringBeforeLast('/', "")
        return when {
            candidate.startsWith("/") -> {
                val schemeAndHost = playlistUrl.substringBefore("://", "") +
                    "://" + playlistUrl.substringAfter("://").substringBefore('/')
                schemeAndHost + candidate
            }

            directory.isEmpty() -> candidate
            else -> "$directory/$candidate"
        }
    }

    private fun looksLikePlaylist(url: String, contentType: String?): Boolean {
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
        const val READ_TIMEOUT_MS = 12_000
        const val CLIENT_TIMEOUT_MS = 15_000
        const val LINE_FEED = 10
        const val CARRIAGE_RETURN = 13
    }
}
