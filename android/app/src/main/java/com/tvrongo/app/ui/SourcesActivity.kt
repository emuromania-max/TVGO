package com.tvrongo.app.ui

import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuItem
import android.view.ViewGroup
import android.widget.EditText
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.tvrongo.app.R
import com.tvrongo.app.data.ChannelRepository
import com.tvrongo.app.data.M3uImporter
import com.tvrongo.app.data.SourceOrigin
import com.tvrongo.app.data.StreamSource
import com.tvrongo.app.data.StreamTester
import com.tvrongo.app.data.TestResult
import com.tvrongo.app.data.TvroApiClient
import com.tvrongo.app.data.TvronParser
import com.tvrongo.app.databinding.ActivitySourcesBinding
import com.tvrongo.app.databinding.ItemSourceBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Manager de surse pentru un canal:
 *  - vezi toate sursele (inclusiv candidații) cu originea lor;
 *  - adaugi / editezi / ștergi surse;
 *  - testezi fiecare sursă (HTTP + verificare playlist);
 *  - extragi automat surse din pagina canalului de pe tvron.me;
 *  - importi din M3U sau exporti în JSON.
 */
class SourcesActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySourcesBinding
    private val repo get() = ChannelRepository.get(this)

    private lateinit var channelKey: String
    private lateinit var channelName: String
    private val items = ArrayList<StreamSource>()
    private val results = HashMap<String, TestResult>()

    private val adapter = SourceAdapter()

    private val exportLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri -> uri?.let { exportChannel(it) } }

    private val importM3uLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let { importM3u(it) } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySourcesBinding.inflate(layoutInflater)
        setContentView(binding.root)

        channelKey = intent.getStringExtra(EXTRA_KEY).orEmpty()
        channelName = intent.getStringExtra(EXTRA_NAME).orEmpty()
        if (channelKey.isEmpty()) {
            finish()
            return
        }

        supportActionBar?.title = getString(R.string.sources_title, channelName)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        binding.recycler.layoutManager = LinearLayoutManager(this)
        binding.recycler.adapter = adapter
        binding.fabAdd.setOnClickListener { showEditDialog(null) }
        binding.btnExtract.setOnClickListener { extractFromSite() }

        reload()
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    private fun reload() {
        lifecycleScope.launch {
            items.clear()
            items.addAll(repo.sourcesFor(channelKey))
            adapter.notifyDataSetChanged()
            binding.empty.visibility =
                if (items.isEmpty()) android.view.View.VISIBLE else android.view.View.GONE
        }
    }

    // ---------- acțiuni pe surse ----------

    private fun showEditDialog(existing: StreamSource?) {
        val view = layoutInflater.inflate(R.layout.dialog_source_edit, null)
        val labelInput = view.findViewById<EditText>(R.id.input_label)
        val urlInput = view.findViewById<EditText>(R.id.input_url)
        labelInput.setText(existing?.label ?: "")
        urlInput.setText(existing?.url ?: "")

        val dialog = AlertDialog.Builder(this)
            .setTitle(if (existing == null) R.string.sources_add else R.string.sources_edit)
            .setView(view)
            .setPositiveButton(R.string.action_save, null)
            .setNegativeButton(android.R.string.cancel, null)
            .setNeutralButton(R.string.action_test, null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val url = urlInput.text.toString().trim()
                if (!url.startsWith("http")) {
                    urlInput.error = getString(R.string.sources_url_invalid)
                    return@setOnClickListener
                }
                lifecycleScope.launch {
                    if (existing == null || existing.origin == SourceOrigin.USER || existing.origin == SourceOrigin.EXTRACTED) {
                        repo.addUserSource(channelKey, labelInput.text.toString(), url)
                    }
                    dialog.dismiss()
                    reload()
                }
            }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                val url = urlInput.text.toString().trim()
                if (!url.startsWith("http")) {
                    urlInput.error = getString(R.string.sources_url_invalid)
                    return@setOnClickListener
                }
                lifecycleScope.launch {
                    val r = StreamTester.test(url)
                    Toast.makeText(
                        this@SourcesActivity,
                        if (r.ok) getString(R.string.test_ok, r.latencyMs, r.message)
                        else getString(R.string.test_fail, r.message),
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
        dialog.show()
    }

    private fun confirmDelete(source: StreamSource) {
        AlertDialog.Builder(this)
            .setTitle(R.string.sources_delete_title)
            .setMessage(getString(R.string.sources_delete_msg, source.label))
            .setPositiveButton(R.string.action_delete) { _, _ ->
                lifecycleScope.launch {
                    repo.deleteSource(channelKey, source)
                    reload()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun testSource(source: StreamSource) {
        lifecycleScope.launch {
            val r = StreamTester.test(source.url)
            results[source.url] = r
            adapter.notifyDataSetChanged()
            Toast.makeText(
                this@SourcesActivity,
                if (r.ok) getString(R.string.test_ok, r.latencyMs, r.message)
                else getString(R.string.test_fail, r.message),
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun testAll() {
        lifecycleScope.launch {
            for (s in items) {
                val r = StreamTester.test(s.url)
                results[s.url] = r
                adapter.notifyDataSetChanged()
            }
            val ok = items.count { results[it.url]?.ok == true }
            Toast.makeText(
                this@SourcesActivity,
                getString(R.string.test_all_done, ok, items.size),
                Toast.LENGTH_LONG
            ).show()
        }
    }

    /** Extrage surse din pagina canalului de pe tvron.me. */
    private fun extractFromSite() {
        binding.progress.visibility = android.view.View.VISIBLE
        lifecycleScope.launch {
            val html = TvroApiClient.fetchPage(channelKey)
            binding.progress.visibility = android.view.View.GONE
            if (html == null) {
                AlertDialog.Builder(this@SourcesActivity)
                    .setTitle(R.string.extract_fail_title)
                    .setMessage(R.string.extract_fail_msg)
                    .setPositiveButton(R.string.action_open_site) { _, _ ->
                        startActivity(
                            android.content.Intent(this@SourcesActivity, WebViewActivity::class.java)
                                .putExtra(WebViewActivity.EXTRA_URL, channelKey)
                        )
                    }
                    .setNegativeButton(android.R.string.cancel, null)
                    .show()
                return@launch
            }
            val urls = TvronParser.extractStreamUrls(html)
            val added = repo.addExtractedSources(channelKey, urls)
            Toast.makeText(
                this@SourcesActivity,
                getString(R.string.extract_done, urls.size, added),
                Toast.LENGTH_LONG
            ).show()
            reload()
        }
    }

    private fun importM3u(uri: Uri) {
        lifecycleScope.launch {
            val text = withContext(Dispatchers.IO) {
                contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
            }
            val entries = text?.let { M3uImporter.parse(it) }.orEmpty()
            var n = 0
            for (e in entries) {
                repo.addUserSource(channelKey, e.name, e.url)
                n++
            }
            Toast.makeText(this@SourcesActivity, getString(R.string.toast_imported, n), Toast.LENGTH_SHORT).show()
            reload()
        }
    }

    private fun exportChannel(uri: Uri) {
        lifecycleScope.launch {
            val arr = JSONArray()
            for (s in items) {
                arr.put(JSONObject().put("label", s.label).put("url", s.url))
            }
            val root = JSONObject().put(channelKey, arr)
            withContext(Dispatchers.IO) {
                contentResolver.openOutputStream(uri)?.use {
                    it.write(root.toString(2).toByteArray(Charsets.UTF_8))
                }
            }
            Toast.makeText(this@SourcesActivity, R.string.toast_exported_channel, Toast.LENGTH_SHORT).show()
        }
    }

    // ---------- meniu ----------

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.menu_sources, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean = when (item.itemId) {
        R.id.action_test_all -> { testAll(); true }
        R.id.action_import_m3u -> { importM3uLauncher.launch(arrayOf("audio/x-mpegurl", "application/x-mpegURL", "text/plain", "*/*")); true }
        R.id.action_export_channel -> { exportLauncher.launch("tvgo-surse-canal.json"); true }
        R.id.action_restore -> {
            lifecycleScope.launch {
                repo.restoreDefaults(channelKey)
                reload()
            }
            true
        }
        else -> super.onOptionsItemSelected(item)
    }

    // ---------- adapter ----------

    inner class SourceAdapter : RecyclerView.Adapter<SourceAdapter.VH>() {

        inner class VH(val b: ItemSourceBinding) : RecyclerView.ViewHolder(b.root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(ItemSourceBinding.inflate(LayoutInflater.from(parent.context), parent, false))

        override fun getItemCount(): Int = items.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val s = items[position]
            val b = holder.b
            b.label.text = s.label
            b.url.text = s.url
            b.badge.text = when (s.origin) {
                SourceOrigin.BUNDLED -> getString(R.string.origin_bundled)
                SourceOrigin.CANDIDATE -> getString(R.string.origin_candidate)
                SourceOrigin.USER -> getString(R.string.origin_user)
                SourceOrigin.EXTRACTED -> getString(R.string.origin_extracted)
            }
            b.badge.setBackgroundResource(
                when (s.origin) {
                    SourceOrigin.BUNDLED -> R.drawable.badge_ok
                    SourceOrigin.USER -> R.drawable.badge_user
                    SourceOrigin.CANDIDATE -> R.drawable.badge_warn
                    SourceOrigin.EXTRACTED -> R.drawable.badge_user
                }
            )

            val test = results[s.url]
            b.testResult.text = when {
                test == null -> ""
                test.ok -> getString(R.string.test_ok, test.latencyMs, test.message)
                else -> getString(R.string.test_fail, test.message)
            }
            b.testResult.setTextColor(
                getColor(if (test?.ok == true) R.color.ok else R.color.error)
            )

            b.btnTest.setOnClickListener { testSource(s) }
            b.btnDelete.setOnClickListener { confirmDelete(s) }
            b.btnEdit.setOnClickListener {
                if (s.origin == SourceOrigin.USER || s.origin == SourceOrigin.EXTRACTED) {
                    showEditDialog(s)
                } else {
                    Toast.makeText(this@SourcesActivity, R.string.sources_builtin_hint, Toast.LENGTH_SHORT).show()
                }
            }
            b.root.setOnClickListener { testSource(s) }
        }
    }

    companion object {
        const val EXTRA_KEY = "channel_key"
        const val EXTRA_NAME = "channel_name"
    }
}
