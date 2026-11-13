package com.tvrongo.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.tvrongo.app.BuildConfig
import com.tvrongo.app.R
import com.tvrongo.app.data.ChannelRepository
import com.tvrongo.app.data.DirectStreams
import com.tvrongo.app.data.StreamTester
import com.tvrongo.app.data.TvroApiClient
import com.tvrongo.app.databinding.ActivityDiagBinding
import kotlinx.coroutines.launch

/** Ecran de diagnostic: conectivitate, canale, surse, test rapid de stream. */
class DiagActivity : AppCompatActivity() {

    private lateinit var binding: ActivityDiagBinding
    private val log = StringBuilder()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityDiagBinding.inflate(layoutInflater)
        setContentView(binding.root)

        supportActionBar?.title = getString(R.string.diag_title)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        binding.btnRun.setOnClickListener { runDiagnostics() }
        binding.btnCopy.setOnClickListener { copyLog() }
        binding.btnWeb.setOnClickListener {
            startActivity(
                android.content.Intent(this, WebViewActivity::class.java)
                    .putExtra(WebViewActivity.EXTRA_URL, "https://tvron.me")
            )
        }

        runDiagnostics()
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    private fun append(line: String) {
        log.append(line).append('\n')
        binding.log.text = log.toString()
    }

    private fun runDiagnostics() {
        log.clear()
        binding.progress.visibility = View.VISIBLE
        append("=== TVRON GO - Diagnostic ===")
        append("Versiune aplicație: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        append("")

        lifecycleScope.launch {
            append("[1] Conectivitate tvron.me ...")
            val (ok, msg) = TvroApiClient.ping("https://tvron.me")
            append("    ${if (ok) "OK" else "EȘEC"} — $msg")
            if (!ok) {
                append("    ~~~ NU S-A PUTUT CONECTA la tvron.me (timeout/DNS/blocat de rețea)")
            }

            append("[2] Canale din assets ...")
            val channels = ChannelRepository.get(this@DiagActivity).channels()
            append("    ${channels.size} canale încărcate")

            append("[3] Surse din assets ...")
            val bundled = DirectStreams.bundled(this@DiagActivity)
            val candidates = DirectStreams.candidates(this@DiagActivity)
            val totalUrls = bundled.values.sumOf { it.size } + candidates.values.sumOf { it.size }
            val withSources = channels.count {
                bundled.containsKey(it.u) || candidates.containsKey(it.u)
            }
            append("    ${bundled.size} canale cu surse incluse, ${candidates.size} cu candidați")
            append("    $totalUrls URL-uri de stream în total")
            append("    $withSources / ${channels.size} canale au măcar o sursă posibilă")

            append("[4] Surse salvate local ...")
            val userRows = ChannelRepository.get(this@DiagActivity).allUserSources()
            append("    ${userRows.size} surse adăugate/extrase de utilizator")

            append("[5] Test rapid stream (prima sursă inclusă) ...")
            val sample = bundled.values.firstOrNull()?.firstOrNull()
            if (sample == null) {
                append("    nicio sursă de testat")
            } else {
                val r = StreamTester.test(sample.url)
                append("    ${sample.url}")
                append("    ${if (r.ok) "OK" else "EȘEC"} (${r.latencyMs}ms) — ${r.message}")
            }

            append("")
            append("Gata. Dacă un canal nu merge: deschide canalul → Surse → testează sursele sau extrage altele din tvron.me.")
            binding.progress.visibility = View.GONE
        }
    }

    private fun copyLog() {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("TVRON GO diag", log.toString()))
        Toast.makeText(this, R.string.diag_copied, Toast.LENGTH_SHORT).show()
    }
}
