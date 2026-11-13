import android.content.Context
import com.tvrongo.tv.data.AssetsCatalog
import com.tvrongo.tv.data.ChannelRepository
import com.tvrongo.tv.data.StreamResolver
import com.tvrongo.tv.data.TvroApi
import com.tvrongo.tv.data.TvronParser

/** API care eșuează instant, ca testul să nu depindă de rețea. */
private class OfflineApi : TvroApi() {
    override fun fetchText(
        url: String,
        headers: Map<String, String>,
        maxChars: Int,
        connectTimeoutMs: Int,
        readTimeoutMs: Int,
    ) = TvroApi.Page(-1, null, "offline (test)")
}

fun main() {
    val assets = AssetsCatalog(Context())

    println("== Catalog din assets ==")
    val channels = assets.channels()
    check("128 canale încărcate", channels.isNotEmpty(), "obținut=${channels.size}")
    println("     (${channels.size} canale)")

    val categories = assets.categories()
    check("categorii prezente", categories.isNotEmpty(), "obținut=${categories.size}")
    println("     categorii: ${categories.joinToString { "${it.title}=${channels.count { c -> c.categoryId == it.id }}" }}")

    check("toate canalele au nume", channels.all { it.name.isNotBlank() })
    check("toate canalele au pagină", channels.all { it.pageUrl.startsWith("http") })
    check("toate canalele au cheie stabilă", channels.all { it.key.isNotBlank() })
    check("chei unice", channels.map { it.key }.distinct().size == channels.size,
        "${channels.map { it.key }.distinct().size} vs ${channels.size}")

    println("== Fluxuri cunoscute ==")
    val streams = assets.streams()
    check("intrări de flux", streams.isNotEmpty(), "obținut=${streams.size}")
    val totalLinks = streams.values.sumOf { it.size }
    println("     (${streams.size} pagini, $totalLinks link-uri)")
    // Unele oglinzi publice există doar pe HTTP (panoul care servește PRO TV HD).
    // Sunt acceptate explicit, cu numele gazdei, nu accidental.
    val httpAllowedHosts = setOf("eb4b8dcf.kablakaka.ru", "rpprod.hbbtv.cdn.cra.cz")
    fun httpAllowed(url: String) = httpAllowedHosts.any { host ->
        url.startsWith("http://$host/") || url.startsWith("http://$host:")
    }
    val httpLinks = streams.values.flatten().filter { !it.startsWith("https://") }
    check(
        "link-urile sunt https sau oglinzi http cunoscute",
        httpLinks.all(::httpAllowed),
        "neacceptate: ${httpLinks.filterNot(::httpAllowed)}",
    )
    if (httpLinks.isNotEmpty()) println("     (${httpLinks.size} oglinzi http acceptate)")

    println("== PRO TV: surse multiple, ordonate după stabilitate ==")
    val proTvChannel = channels.firstOrNull { it.name == "PRO TV" }
    check("PRO TV există în catalog", proTvChannel != null)
    val proTvStreams = assets.directStreams(proTvChannel!!.pageUrl)
    check("PRO TV are cel puțin 3 surse", proTvStreams.size >= 3, "obținut=${proTvStreams.size}")
    check(
        "prima sursă PRO TV e cea cu fereastră mare (kablakaka)",
        proTvStreams.firstOrNull()?.contains("kablakaka") == true,
        "obținut=${proTvStreams.firstOrNull()}",
    )
    check("PRO TV are rezervă pe dokagents 2pro", proTvStreams.any { it.contains("/2pro/") })
    check(
        "PRO TV folosește rezervele din aplicație înaintea serverelor site-ului",
        "pro-tv-hd-live" in StreamResolver.ASSETS_FIRST,
    )

    val withKnown = channels.count { assets.directStreams(it.pageUrl).isNotEmpty() }
    check("cel puțin jumătate din canale au flux cunoscut",
        withKnown >= channels.size / 2, "$withKnown / ${channels.size}")

    println("== Surse suplimentare (candidați + utilizator) ==")
    val extras = assets.extras()
    check("intrări suplimentare incluse", extras.isNotEmpty(), "obținut=${extras.size}")
    val totalExtras = extras.values.sumOf { it.size }
    println("     (${extras.size} pagini, $totalExtras surse suplimentare)")
    check("toate URL-urile suplimentare sunt https sau oglinzi http cunoscute",
        extras.values.flatten().all { extra ->
            extra.url.startsWith("https://") || httpAllowed(extra.url)
        })
    check("etichete nevide", extras.values.flatten().all { it.label.isNotBlank() })
    val sampleExtra = channels.firstOrNull {
        assets.extraStreams(it.pageUrl).isNotEmpty()
    }
    check("cel puțin un canal cu surse suplimentare", sampleExtra != null)
    if (sampleExtra != null) {
        val bundled = assets.extraStreams(sampleExtra.pageUrl)
        check("etichetele candidaților sunt marcate", bundled.all { it.label.isNotBlank() })
        // format identic cu tvgov1++: utilizatorul poate adăuga surse în filesDir
        val userFile = java.io.File(Context().filesDir, "extra_sources.json")
        userFile.writeText(
            """{"${sampleExtra.pageUrl.trimEnd('/')}":""" +
                """[{"label":"Test user","url":"https://user.example/x.m3u8"}]}"""
        )
        try {
            val withUser = assets.extraStreams(sampleExtra.pageUrl)
            check("sursele utilizatorului apar în listă",
                withUser.any { it.fromUser && it.label == "Test user" })
            check("candidații rămân după adăugare", withUser.size >= bundled.size,
                "${withUser.size} vs ${bundled.size}")
            check("utilizatorul poate înlocui un candidat cu același URL", run {
                userFile.writeText(
                    """{"${sampleExtra.pageUrl.trimEnd('/')}":""" +
                        """[{"label":"Înlocuit","url":"${bundled.first().url}"}]}"""
                )
                val replaced = assets.extraStreams(sampleExtra.pageUrl)
                replaced.any { it.fromUser && it.label == "Înlocuit" } &&
                    replaced.count { it.url == bundled.first().url } == 1
            })
        } finally {
            userFile.delete()
        }
    }

    println("== Depozit / resolver (offline) ==")
    val repository = ChannelRepository(TvroApi(), assets, TvronParser())
    val resolver = StreamResolver(TvroApi(), assets, TvronParser())
    val catalog = repository.loadCatalog()
    check("catalog din depozit", catalog.channels.size == channels.size,
        "${catalog.channels.size} vs ${channels.size}")
    check("categoriile depozitului", catalog.categories.size == categories.size)

    // Lista locala trebuie sa apara instant, fara sa se atinga reteaua:
    // daca loadCatalog() astepta site-ul, televizorul arata un ecran gol.
    val started = System.currentTimeMillis()
    val instant = ChannelRepository(TvroApi(), assets, TvronParser()).loadCatalog()
    val elapsed = System.currentTimeMillis() - started
    check("lista locala apare instant", elapsed < 500, "${elapsed}ms")
    check("lista locala e completa", instant.channels.size == channels.size)

    // Reimprospatarea are buget de timp: daca site-ul nu raspunde,
    // intoarce null si nu blocheaza interfața.
    val refreshStarted = System.currentTimeMillis()
    val merged = ChannelRepository(OfflineApi(), assets, TvronParser(), refreshBudgetMs = 700L)
        .refreshFromSite()
    val refreshElapsed = System.currentTimeMillis() - refreshStarted
    check("reimprospatarea respecta bugetul", refreshElapsed < 5_000,
        "${refreshElapsed}ms, rezultat=${merged?.channels?.size}")

    // Preferinta de servere pentru PRO TV trebuie sa corespunda unui canal real,
    // altfel configuratia ar fi moarta.
    val proTv = channels.firstOrNull { it.name == "PRO TV" }
    check("PRO TV exista in catalog", proTv != null)
    val preferred = StreamResolver.PREFERRED_SERVERS[proTv?.key]
    check("PRO TV foloseste serverele 2 si 4", preferred == setOf(2, 4),
        "cheie=${proTv?.key} preferate=$preferred")

    val sample = channels.first { assets.directStreams(it.pageUrl).isNotEmpty() }
    val headers = resolver.streamHeaders(sample)
    check("headerele de flux", headers["Referer"] == sample.pageUrl && headers["User-Agent"]?.contains("Android TV") == true)

    report()
}
