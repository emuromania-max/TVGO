package com.tvrongo.tv.ui

import android.os.Bundle
import android.view.KeyEvent
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.tvrongo.tv.R
import com.tvrongo.tv.appGraph
import com.tvrongo.tv.data.AssetsCatalog
import com.tvrongo.tv.data.Channel
import com.tvrongo.tv.data.ServerOption
import com.tvrongo.tv.data.StreamResolver
import com.tvrongo.tv.data.TvroApi
import com.tvrongo.tv.data.TvronParser
import com.tvrongo.tv.databinding.ActivityDiagnosticsBinding
import kotlinx.coroutines.launch

/**
 * Ecran de diagnostică: verifică, pas cu pas, drumul parcurs de un flux
 * (rețea → pagină → categorie → canal → embed → servere → date reale).
 * Util când TV-ul nu mai redă și vrei să știi unde se rupe lanțul.
 */
class DiagnosticsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityDiagnosticsBinding
    private lateinit var adapter: DiagnosticsAdapter

    private val api: TvroApi by lazy { appGraph.api }
    private val assets: AssetsCatalog by lazy { appGraph.assets }
    private val parser: TvronParser by lazy { appGraph.parser }
    private val resolver: StreamResolver by lazy { appGraph.resolver }

    private val testNames: List<String> by lazy {
        listOf(
            getString(R.string.diag_test_dns),
            getString(R.string.diag_test_home),
            getString(R.string.diag_test_category),
            getString(R.string.diag_test_channel),
            getString(R.string.diag_test_embed),
            getString(R.string.diag_test_servers),
            getString(R.string.diag_test_stream),
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityDiagnosticsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        adapter = DiagnosticsAdapter()
        binding.diagList.apply {
            layoutManager = LinearLayoutManager(this@DiagnosticsActivity)
            adapter = this@DiagnosticsActivity.adapter
            itemAnimator = null
        }

        binding.diagRun.setOnClickListener { runTests() }
        binding.diagRun.requestFocus()
        runTests()
    }

    private fun runTests() {
        binding.diagFooter.setText(R.string.diag_running)
        adapter.submitItems(testNames.map { DiagItem(it) })

        lifecycleScope.launch {
            val channel = pickTestChannel()

            step(0) { describe(api.fetchText(TvroApi.BASE_URL)) }

            step(1) {
                val home = api.fetchText(TvroApi.BASE_URL)
                if (!home.ok) {
                    "pagina principală nu răspunde" to false
                } else {
                    val found = parser.channelsFromListing(home.body.orEmpty(), "tv-generale")
                    "${found.size} canale recunoscute" to true
                }
            }

            step(2) {
                val category = assets.categories().firstOrNull()?.id ?: "sport"
                describe(api.fetchText("https://tvron.me/category/$category"))
            }

            step(3) { describe(api.fetchText(channel.pageUrl)) }

            var servers: List<ServerOption> = emptyList()
            step(4) {
                val page = api.fetchText(channel.pageUrl)
                if (!page.ok) {
                    "pagina canalului nu răspunde" to false
                } else {
                    val embedId = parser.embedId(page.body.orEmpty())
                    if (embedId.isNullOrBlank()) {
                        "niciun embed_player pe pagină" to false
                    } else {
                        val embed = api.fetchText(
                            url = "https://tvron.me/embed_player.php?id=$embedId",
                            headers = mapOf("Referer" to channel.pageUrl),
                        )
                        if (!embed.ok) {
                            "embed: ${describeError(embed)}" to false
                        } else {
                            servers = parser.servers(embed.body.orEmpty())
                            if (servers.isEmpty()) {
                                "nicio listă de servere" to false
                            } else {
                                "${servers.size} servere găsite" to true
                            }
                        }
                    }
                }
            }

            val resolution = resolver.resolve(channel)
            step(5) {
                if (resolution.candidates.isEmpty()) {
                    "niciun candidat de flux" to false
                } else {
                    var working = 0
                    resolution.candidates.forEach { candidate ->
                        if (api.probe(candidate.candidate.url, candidate.candidate.headers).ok) working++
                    }
                    "$working din ${resolution.candidates.size} răspund" to (working > 0)
                }
            }

            step(6) {
                val first = resolution.candidates.firstOrNull()
                if (first == null) {
                    "niciun flux de testat" to false
                } else {
                    val probe = api.probe(first.candidate.url, first.candidate.headers)
                    if (probe.ok) {
                        "redabil · ${probe.contentType ?: "tip necunoscut"} · ${probe.elapsedMs} ms" to true
                    } else {
                        "nu se poate citi: ${describeError(probe)}" to false
                    }
                }
            }

            binding.diagFooter.setText(R.string.diag_done)
        }
    }

    /** Rulează un test și afișează rezultatul în listă. */
    private suspend fun step(index: Int, block: suspend () -> Pair<String, Boolean>) {
        val name = testNames.getOrNull(index) ?: return
        adapter.update(index, DiagItem(name, "…", DiagState.RUNNING))
        val (detail, ok) = runCatching { block() }
            .getOrElse { (it.message ?: it.javaClass.simpleName) to false }
        adapter.update(index, DiagItem(name, detail, if (ok) DiagState.OK else DiagState.FAIL))
    }

    private fun describe(page: TvroApi.Page): Pair<String, Boolean> =
        if (page.ok) "HTTP ${page.code} · ${page.elapsedMs} ms" to true
        else describeError(page) to false

    private fun describeError(response: Any): String = when (response) {
        is TvroApi.Page -> "HTTP ${response.code} ${response.error.orEmpty()}".trim()
            .ifEmpty { "fără răspuns" }

        is TvroApi.Probe -> "HTTP ${response.code} ${response.error.orEmpty()}".trim()
            .ifEmpty { "fără răspuns" }

        else -> "eroare necunoscută"
    }

    private suspend fun pickTestChannel(): Channel {
        val channels = appGraph.repository.loadCatalog().channels
        return channels.firstOrNull { it.name.contains("TVR 1", ignoreCase = true) }
            ?: channels.firstOrNull()
            ?: Channel(
                id = "test",
                name = "Canal de test",
                logoUrl = null,
                pageUrl = "https://tvron.me/ch-tvr-1-hd-live",
                categoryId = "tv-generale",
            )
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            finish()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }
}
