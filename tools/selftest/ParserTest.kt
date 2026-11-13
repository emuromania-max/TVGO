import com.tvrongo.tv.data.TvroApi
import com.tvrongo.tv.data.TvronParser

fun main() {
    val parser = TvronParser()

    println("== 1. embed_player.php ==")
    val page = """
        <html><body>
        <div class="player"><iframe src="https://tvron.me/embed_player.php?id=45123"></iframe></div>
        </body></html>
    """.trimIndent()
    val embedId = parser.embedId(page)
    check("embedId extras", embedId == "45123", "obținut=$embedId")

    println("== 2. serversData din pagina de embed ==")
    val embed = """
        <script>
        var serversData = [
          {"number":1,"label":"Server 1","url":"https://s1.example.com/hls/stream1/index.m3u8"},
          {"number":2,"label":"Server 2","url":"https://s2.example.com/hls/stream2/index.m3u8"},
          {"number":3,"label":"Server 3","url":"https://s3.example.com/hls/stream3/index.m3u8"}
        ];
        var programsData = [];
        </script>
    """.trimIndent()
    val servers = parser.servers(embed)
    check("3 servere găsite", servers.size == 3, "obținut=${servers.size}")
    check("primul server corect", servers.firstOrNull()?.url?.endsWith("stream1/index.m3u8") == true)
    check("eticheta serverului", servers.firstOrNull()?.label == "Server 1")

    println("== 3. serversData cu array-uri simple ==")
    val embed2 = """
        <script>var servers = [[1,"https://a.example.com/a.m3u8"],[2,"https://b.example.com/b.m3u8"]];</script>
    """.trimIndent()
    val servers2 = parser.servers(embed2)
    check("2 servere din array-uri", servers2.size == 2, "obținut=${servers2.size}")

    // Import direct din paginile site-ului: URL-uri de stream din HTML.
    val messy = """<script>var s={file:"https://dokagents.site/live/2pro/mono.m3u8"};""" +
        """var a='https://akamed.site/proxy.php?id=x';</script>"""
    val extracted = parser.extractStreamUrls(messy)
    check("URL-uri de stream extrase din HTML", extracted.size == 2, "obținut=$extracted")
    check("m3u8 extras", extracted.any { it.endsWith("2pro/mono.m3u8") })
    check("proxy.php extras", extracted.any { it.contains("proxy.php?id=x") })
    check("fără URL-uri de pagină", parser.extractStreamUrls("""<a href="https://x.example/page.html">""").isEmpty())

    println("== 4. grila de program (JSON) ==")
    val now = System.currentTimeMillis()
    val calendar = java.util.Calendar.getInstance().apply { timeInMillis = now }
    val currentHour = calendar.get(java.util.Calendar.HOUR_OF_DAY)
    val fmtHour = { offset: Int ->
        val h = (currentHour + offset + 24) % 24
        String.format("%02d:00", h)
    }
    val programsJson = """
        <script>
        var programsData = [
          {"title":"Știrela","start":"${fmtHour(-1)}","end":"${fmtHour(0)}"},
          {"title":"Jurnalul","start":"${fmtHour(0)}","end":"${fmtHour(1)}"},
          {"title":"Filmul serii","start":"${fmtHour(1)}","end":"${fmtHour(2)}"}
        ];
        </script>
    """.trimIndent()
    val programs = parser.programs(programsJson, now)
    check("3 emisiuni", programs.size == 3, "obținut=${programs.size}")
    val current = programs.firstOrNull { it.isNow }
    check("emisiunea curentă e Jurnalul", current?.title == "Jurnalul", "obținut=${current?.title}")
    check("orele normalizate", programs.all { it.startLabel.matches(Regex("\\d{2}:\\d{2}")) })

    println("== 5. grila de program (HTML) ==")
    val htmlGrid = """
        <div class="programs">
          <li><span class="time">06:00</span> Dimineața la TVRON <span>07:00</span></li>
          <li><span class="time">12:30</span> Jurnalul de amiază <span>13:00</span></li>
          <li><span class="time">20:00</span> Jurnalul de seară <span>21:00</span></li>
        </div>
    """.trimIndent()
    val htmlPrograms = parser.programs(htmlGrid, now)
    check("3 emisiuni din HTML", htmlPrograms.size == 3, "obținut=${htmlPrograms.size}")
    check("titlu fără tag-uri", htmlPrograms.any { it.title.contains("Jurnalul de seară") })

    println("== 6. canale din pagina de categorie ==")
    val listing = """
        <a href="/ch-antena-1-hd-live"><img src="https://tvron.me/uploads/antena1.webp" alt="Antena 1 HD"></a>
        <a href="/ch-pro-tv-live"><img src="https://tvron.me/uploads/protv.png" alt="PRO TV"></a>
        <a href="/category/sport"><img src="/logo.png" alt="Sport"></a>
        <a href="/login"><img src="/uploads/x.png" alt="Login"></a>
    """.trimIndent()
    val channels = parser.channelsFromListing(listing, "tv-generale")
    check("2 canale valide (fără categorie/login)", channels.size == 2, "obținut=${channels.size} -> ${channels.map { it.name }}")
    check("logo păstrat", channels.firstOrNull()?.logoUrl?.contains("/uploads/") == true)
    check("categoria setată", channels.all { it.categoryId == "tv-generale" })

    println("== 7. prettifySlug ==")
    check("slug -> nume", parser.prettifySlug("ch-antena-1-hd-live") == "Antena 1 HD", parser.prettifySlug("ch-antena-1-hd-live"))
    check("slug tv mare", parser.prettifySlug("ch-romania-tv-live") == "Romania TV", parser.prettifySlug("ch-romania-tv-live"))

    println("== 8. TvroApi pe server local ==")
    val api = TvroApi()
    val server = LocalServer()
    server.start()
    try {
        val page = api.fetchText("${server.baseUrl}/pagina.html")
        check("fetchText 200", page.ok && page.code == 200, "code=${page.code}")
        check("corp descărcat", page.body?.contains("salut") == true)
        check("timp măsurat", page.elapsedMs >= 0)

        val missing = api.fetchText("${server.baseUrl}/lipseste.html")
        check("404 raportat", missing.code == 404 && !missing.ok, "code=${missing.code}")

        val stream = api.probe("${server.baseUrl}/live.m3u8", mapOf("Referer" to "https://tvron.me/"))
        check("probe HLS OK", stream.ok, "code=${stream.code} type=${stream.contentType} err=${stream.error}")

        val badHost = api.fetchText("http://127.0.0.1:1/nu")
        check("eșec conexiune prins", !badHost.ok && badHost.error != null, "err=${badHost.error}")
    } finally {
        server.stop()
    }

    report()
}
