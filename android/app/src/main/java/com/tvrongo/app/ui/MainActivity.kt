package com.tvrongo.app.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SearchView
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.tvrongo.app.R
import com.tvrongo.app.data.Channel
import com.tvrongo.app.data.ChannelRepository
import com.tvrongo.app.data.M3uImporter
import com.tvrongo.app.data.SourceEntity
import com.tvrongo.app.data.TvroApiClient
import com.tvrongo.app.data.TvronParser
import com.tvrongo.app.databinding.ActivityMainBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val repo get() = ChannelRepository.get(this)
    private val adapter = ChannelsAdapter(
        onClick = { channel -> openPlayer(channel) },
        onLongClick = { channel -> showChannelMenu(channel) }
    )

    private var allRows: List<ChannelsAdapter.Row> = emptyList()
    private var query: String = ""

    private val exportLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri -> uri?.let { exportSources(it) } }

    private val importJsonLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let { importJson(it) } }

    private val importM3uLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let { importM3u(it) } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.recycler.layoutManager = LinearLayoutManager(this)
        binding.recycler.adapter = adapter
        binding.swipe.setColorSchemeResources(R.color.primary)
        binding.swipe.setOnRefreshListener { loadChannels() }

        loadChannels()
    }

    private fun loadChannels() {
        binding.swipe.isRefreshing = true
        lifecycleScope.launch {
            val channels = repo.channels()
            val counts = HashMap<String, Int>()
            for (c in channels) counts[c.u] = repo.sourceCount(c.u)
            allRows = buildRows(channels, counts)
            applyFilter()
            binding.swipe.isRefreshing = false
            binding.empty.visibility = if (channels.isEmpty()) View.VISIBLE else View.GONE
        }
    }

    private fun buildRows(channels: List<Channel>, counts: Map<String, Int>): List<ChannelsAdapter.Row> {
        val rows = ArrayList<ChannelsAdapter.Row>()
        for (cat in CATEGORIES) {
            val items = channels.filter { it.c == cat.key }
            if (items.isEmpty()) continue
            rows.add(ChannelsAdapter.Row.Header(getString(cat.value)))
            for (c in items) {
                rows.add(ChannelsAdapter.Row.Item(c, counts[c.u] ?: 0))
            }
        }
        return rows
    }

    private fun applyFilter() {
        val q = query.trim()
        val rows = if (q.isEmpty()) allRows else {
            val filtered = ArrayList<ChannelsAdapter.Row>()
            var lastHeader: ChannelsAdapter.Row.Header? = null
            val pending = ArrayList<ChannelsAdapter.Row.Item>()
            fun flush() {
                if (pending.isNotEmpty()) {
                    lastHeader?.let { filtered.add(it) }
                    filtered.addAll(pending)
                    pending.clear()
                }
            }
            for (row in allRows) {
                when (row) {
                    is ChannelsAdapter.Row.Header -> {
                        flush()
                        lastHeader = row
                    }
                    is ChannelsAdapter.Row.Item -> {
                        if (row.channel.n.contains(q, ignoreCase = true)) pending.add(row)
                    }
                }
            }
            flush()
            filtered
        }
        adapter.submit(rows)
        binding.empty.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun openPlayer(channel: Channel) {
        startActivity(
            Intent(this, PlayerActivity::class.java)
                .putExtra(PlayerActivity.EXTRA_KEY, channel.u)
                .putExtra(PlayerActivity.EXTRA_NAME, channel.n)
                .putExtra(PlayerActivity.EXTRA_LOGO, channel.l)
        )
    }

    private fun showChannelMenu(channel: Channel) {
        val options = arrayOf(
            getString(R.string.action_sources),
            getString(R.string.action_schedule),
            getString(R.string.action_open_site)
        )
        AlertDialog.Builder(this)
            .setTitle(channel.n)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> openSources(channel)
                    1 -> openSchedule(channel)
                    2 -> openInBrowser(channel.u)
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun openSources(channel: Channel) {
        startActivity(
            Intent(this, SourcesActivity::class.java)
                .putExtra(SourcesActivity.EXTRA_KEY, channel.u)
                .putExtra(SourcesActivity.EXTRA_NAME, channel.n)
        )
    }

    private fun openSchedule(channel: Channel) {
        startActivity(
            Intent(this, ScheduleActivity::class.java)
                .putExtra(ScheduleActivity.EXTRA_KEY, channel.u)
                .putExtra(ScheduleActivity.EXTRA_NAME, channel.n)
        )
    }

    private fun openInBrowser(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (e: Exception) {
            startActivity(
                Intent(this, WebViewActivity::class.java)
                    .putExtra(WebViewActivity.EXTRA_URL, url)
            )
        }
    }

    // ---------- meniu ----------

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_main, menu)
        val searchItem = menu.findItem(R.id.action_search)
        val searchView = searchItem.actionView as SearchView
        searchView.queryHint = getString(R.string.search_hint)
        searchView.setOnQueryTextListener(object : SearchView.OnQueryTextListener {
            override fun onQueryTextSubmit(q: String?): Boolean = true
            override fun onQueryTextChange(q: String?): Boolean {
                query = q.orEmpty()
                applyFilter()
                return true
            }
        })
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean = when (item.itemId) {
        R.id.action_refresh -> {
            loadChannels(); true
        }
        R.id.action_diag -> {
            startActivity(Intent(this, DiagActivity::class.java)); true
        }
        R.id.action_web -> {
            startActivity(
                Intent(this, WebViewActivity::class.java)
                    .putExtra(WebViewActivity.EXTRA_URL, "https://tvron.me")
            ); true
        }
        R.id.action_export -> {
            exportLauncher.launch("tvgo-surse.json"); true
        }
        R.id.action_import_json -> {
            importJsonLauncher.launch(arrayOf("application/json", "text/plain", "*/*")); true
        }
        R.id.action_import_m3u -> {
            importM3uLauncher.launch(arrayOf("audio/x-mpegurl", "application/x-mpegURL", "text/plain", "*/*")); true
        }
        R.id.action_try_remote -> {
            tryRemoteSync(); true
        }
        else -> super.onOptionsItemSelected(item)
    }

    // ---------- export / import ----------

    private fun exportSources(uri: Uri) {
        lifecycleScope.launch {
            val rows = repo.allUserSources()
            val root = JSONObject()
            for (row in rows) {
                val arr = root.optJSONArray(row.channelKey) ?: JSONArray().also { root.put(row.channelKey, it) }
                arr.put(JSONObject().put("label", row.label ?: "").put("url", row.url))
            }
            val text = root.toString(2)
            withContext(Dispatchers.IO) {
                contentResolver.openOutputStream(uri)?.use {
                    it.write(text.toByteArray(Charsets.UTF_8))
                }
            }
            Toast.makeText(
                this@MainActivity,
                getString(R.string.toast_exported, rows.size),
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun importJson(uri: Uri) {
        lifecycleScope.launch {
            val text = withContext(Dispatchers.IO) {
                contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
            }
            if (text == null) {
                Toast.makeText(this@MainActivity, R.string.toast_import_fail, Toast.LENGTH_SHORT).show()
                return@launch
            }
            try {
                val entities = ArrayList<SourceEntity>()
                val root = JSONObject(text)
                for (key in root.keys()) {
                    val arr = root.optJSONArray(key) ?: continue
                    for (i in 0 until arr.length()) {
                        when (val item = arr.get(i)) {
                            is String -> entities.add(SourceEntity(channelKey = key, url = item, label = null, origin = "USER"))
                            is JSONObject -> entities.add(
                                SourceEntity(
                                    channelKey = key,
                                    url = item.optString("url").ifEmpty { item.optString("u") },
                                    label = item.optString("label").ifEmpty { null },
                                    origin = "USER"
                                )
                            )
                        }
                    }
                }
                val n = repo.importSources(entities)
                Toast.makeText(this@MainActivity, getString(R.string.toast_imported, n), Toast.LENGTH_SHORT).show()
                loadChannels()
            } catch (e: Exception) {
                Toast.makeText(this@MainActivity, R.string.toast_import_fail, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun importM3u(uri: Uri) {
        lifecycleScope.launch {
            val text = withContext(Dispatchers.IO) {
                contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
            }
            if (text == null) {
                Toast.makeText(this@MainActivity, R.string.toast_import_fail, Toast.LENGTH_SHORT).show()
                return@launch
            }
            val entries = M3uImporter.parse(text)
            val channels = repo.channels()
            var matched = 0
            var unmatched = 0
            for (e in entries) {
                val ch = M3uImporter.matchChannel(e.name, channels)
                if (ch != null) {
                    repo.addUserSource(ch.u, e.name, e.url)
                    matched++
                } else {
                    unmatched++
                }
            }
            Toast.makeText(
                this@MainActivity,
                getString(R.string.toast_m3u_imported, matched, unmatched),
                Toast.LENGTH_LONG
            ).show()
            loadChannels()
        }
    }

    /** Încearcă să sincronizeze lista de canale din tvron.me (opțional; calea de rezervă rămâne assets). */
    private fun tryRemoteSync() {
        binding.swipe.isRefreshing = true
        lifecycleScope.launch {
            val html = TvroApiClient.fetchPage(Prefs_url())
            val remote = html?.let { TvronParser.extractChannels(it, "https://tvron.me") }.orEmpty()
            binding.swipe.isRefreshing = false
            if (remote.isEmpty()) {
                Toast.makeText(this@MainActivity, R.string.toast_remote_none, Toast.LENGTH_LONG).show()
            } else {
                Toast.makeText(this@MainActivity, getString(R.string.toast_remote_found, remote.size), Toast.LENGTH_LONG).show()
                // momentan păstrăm lista din assets ca sursă de adevăr; canalele noi găsite se pot adăuga manual
            }
        }
    }

    private fun Prefs_url(): String = com.tvrongo.app.data.Prefs.get(this).baseUrl

    companion object {
        val CATEGORIES = listOf(
            "tv-generale" to R.string.cat_tv_generale,
            "stiri" to R.string.cat_stiri,
            "sport" to R.string.cat_sport,
            "filme" to R.string.cat_filme,
            "copii" to R.string.cat_copii,
            "documentare" to R.string.cat_documentare,
            "muzica" to R.string.cat_muzica,
            "lifestyle" to R.string.cat_lifestyle
        )
    }
}
