import com.sun.net.httpserver.HttpServer
import java.io.OutputStream
import java.net.InetSocketAddress

/** Server HTTP local pentru testarea clientului HTTP (doar pentru teste). */
class LocalServer {

    private var server: HttpServer? = null

    val baseUrl: String get() = "http://127.0.0.1:${server?.address?.port}"

    fun start() {
        val http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        http.createContext("/pagina.html") { exchange ->
            val body = "<html><body>salut tvron</body></html>".toByteArray()
            exchange.responseHeaders.add("Content-Type", "text/html; charset=utf-8")
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { out: OutputStream -> out.write(body) }
        }
        http.createContext("/live.m3u8") { exchange ->
            val body = "#EXTM3U\n#EXT-X-VERSION:3\n".toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/vnd.apple.mpegurl")
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { out: OutputStream -> out.write(body) }
        }
        http.executor = null
        http.start()
        server = http
    }

    fun stop() {
        server?.stop(0)
        server = null
    }
}
