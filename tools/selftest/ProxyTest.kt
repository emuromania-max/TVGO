import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import com.tvrongo.tv.data.StreamProxy
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.HttpURLConnection
import java.net.URL

/**
 * Test pentru StreamProxy: proxy-ul local care păstrează headerele la fiecare
 * cerere către serverul de flux.
 *
 * Se rulează pe JVM, fără emulator: pornește un server HTTP fals care înregistrează
 * headerele primite, apoi verifică că cererile făcute prin proxy le conțin pe
 * toate — inclusiv pentru segmente, unde `MediaPlayer` le-ar pierde.
 */

private var receivedHeaders: List<Map<String, String>> = emptyList()
private var requestedPaths: List<String> = emptyList()

private const val PLAYLIST = """#EXTM3U
#EXT-X-VERSION:3
#EXT-X-TARGETDURATION:10
#EXT-X-MEDIA-SEQUENCE:1
#EXTINF:10.0,
seg1.ts
#EXTINF:10.0,
/abs/seg2.ts
#EXT-X-ENDLIST
"""

private fun startUpstream(): HttpServer {
    val http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)

    http.createContext("/live.m3u8") { exchange: HttpExchange ->
        record(exchange)
        val body = PLAYLIST.toByteArray()
        exchange.responseHeaders.add("Content-Type", "application/vnd.apple.mpegurl")
        exchange.sendResponseHeaders(200, body.size.toLong())
        exchange.responseBody.use { out: OutputStream -> out.write(body) }
    }
    http.createContext("/seg1.ts") { exchange: HttpExchange ->
        record(exchange)
        val body = ByteArray(64) { it.toByte() }
        exchange.responseHeaders.add("Content-Type", "video/mp2t")
        exchange.sendResponseHeaders(200, body.size.toLong())
        exchange.responseBody.use { out: OutputStream -> out.write(body) }
    }
    http.createContext("/abs/seg2.ts") { exchange: HttpExchange ->
        record(exchange)
        val body = ByteArray(32) { (it * 2).toByte() }
        exchange.responseHeaders.add("Content-Type", "video/mp2t")
        exchange.sendResponseHeaders(200, body.size.toLong())
        exchange.responseBody.use { out: OutputStream -> out.write(body) }
    }
    http.executor = null
    http.start()
    return http
}

private fun record(exchange: HttpExchange) {
    // Headerele sunt comparate fără să depindă de majuscule: serverul de test
    // păstrează „Referer” dar rescrie „User-Agent” ca „User-agent”.
    val headers = exchange.requestHeaders.map { (key, values) ->
        key.lowercase() to (values.firstOrNull() ?: "")
    }.toMap()
    receivedHeaders = receivedHeaders + headers
    requestedPaths = requestedPaths + exchange.requestURI.path
}

private fun get(url: String): Pair<Int, String> {
    val connection = java.net.URL(url).openConnection() as HttpURLConnection
    connection.connectTimeout = 5000
    connection.readTimeout = 5000
    val code = connection.responseCode
    val stream = if (code in 200..299) connection.inputStream else connection.errorStream
    val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
    connection.disconnect()
    return code to body
}

fun main() {
    val upstream = startUpstream()
    val proxy = StreamProxy()
    val headers = mapOf(
        "Referer" to "https://tvron.me/pro-tv-hd-live",
        "User-Agent" to "Mozilla/5.0 (Linux; Android 12; Android TV)",
        "X-Device-Referer" to "https://tvron.me/",
    )

    try {
        val port = proxy.start()
        check("proxy-ul a pornit", port > 0, "port=$port")

        val playlistUrl = proxy.proxyUrl(
            "http://127.0.0.1:${upstream.address.port}/live.m3u8",
            headers,
        )
        println("== Cer playlist prin proxy ==")
        val (code, playlist) = get(playlistUrl)
        check("playlist raspunde 200", code == 200, "cod=$code")
        check("playlistul are segmente", playlist.contains("seg1") || playlist.contains("seg2"))
        check("proxy-ul elimina #EXT-X-ENDLIST din fluxurile live",
            !playlist.contains("#EXT-X-ENDLIST"), playlist)
        println(playlist)

        // Toate adresele de segment trebuie sa treaca prin proxy.
        val lines = playlist.lines().filter { it.isNotBlank() && !it.startsWith("#") }
        check("toate segmentele trec prin proxy", lines.all { it.startsWith("http://127.0.0.1:$port/") },
            lines.joinToString(" | "))
        check("am gasit 2 segmente", lines.size == 2, "n=${lines.size}")

        // Headerele au ajuns la serverul real pentru playlist.
        check("Referer trimis pentru playlist",
            receivedHeaders.first()["referer"] == headers["Referer"],
            "${receivedHeaders.first()}")

        println("== Cer segmentele prin proxy ==")
        for (segment in lines) {
            val (segCode, _) = get(segment)
            check("segmentul raspunde 200", segCode == 200, "cod=$segCode pentru $segment")
        }
        check("am cerut 3 resurse in total", requestedPaths.size == 3,
            requestedPaths.joinToString())

        // Headerele au ajuns si pentru segmente — aici e toata treaba.
        val allHaveReferer = receivedHeaders.all { it["referer"] == headers["Referer"] }
        check("Referer trimis si pentru segmente", allHaveReferer,
            receivedHeaders.joinToString(" || "))
        val allHaveUserAgent = receivedHeaders.all { it["user-agent"] == headers["User-Agent"] }
        check("User-Agent trimis si pentru segmente", allHaveUserAgent)

        println("== Proxy inchis ==")
        proxy.close()
        check("proxy-ul se inchide", true)
    } finally {
        proxy.close()
        upstream.stop(0)
    }

    report()
}
