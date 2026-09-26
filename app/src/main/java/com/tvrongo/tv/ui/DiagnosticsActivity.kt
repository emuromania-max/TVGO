package com.tvrongo.tv.ui

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import com.tvrongo.tv.R
import com.tvrongo.tv.data.TvroApi
import com.tvrongo.tv.util.Bg

/**
 * Ecran de diagnostică: verifică pașii prin care trece descoperirea unui flux
 * (catalog local, pagini ale site-ului, embed player, probe de flux).
 *
 * Ajută la a înțelege de ce un canal nu pornește, fără a conecta telefonul la ADB.
 */
class DiagnosticsActivity : Activity() {

    private data class Row(val label: String, val detail: String, val state: State) {
        enum class State { RUNNING, OK, FAIL }
    }

    private val rows = mutableListOf<Row>()
    private lateinit var listView: ListView
    private lateinit var summaryView: TextView
    private val api = TvroApi()

    private val adapter = object : BaseAdapter() {
        override fun getCount(): Int = rows.size
        override fun getItem(position: Int): Row = rows[position]
        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val row = convertView as? LinearLayout ?: buildRow()
            val state = rows[position]
            val icon = row.getChildAt(0) as TextView
            val label = row.getChildAt(1) as TextView
            val detail = row.getChildAt(2) as TextView
            val (symbol, color) = when (state.state) {
                Row.State.OK -> "✔" to Color.parseColor("#FF4ADE80")
                Row.State.FAIL -> "✕" to Color.parseColor("#FFFF6B6B")
                Row.State.RUNNING -> "…" to Color.parseColor("#FFFFB300")
            }
            icon.text = symbol
            icon.setTextColor(color)
            label.text = state.label
            detail.text = state.detail
            return row
        }

        private fun buildRow(): LinearLayout {
            val context = this@DiagnosticsActivity
            val icon = TvUi.label(context, "…", 16f, Color.parseColor("#FFFFB300"), bold = true)
            val label = TvUi.label(context, "", 15f, Color.parseColor("#FFF3F7FA"), maxLines = 2)
            val detail = TvUi.label(context, "", 13f, Color.parseColor("#FF9AACBB"), maxLines = 3)
            return LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(18.dp(), 14.dp(), 18.dp(), 14.dp())
                layoutParams = AbsListView.LayoutParams(
                    AbsListView.LayoutParams.MATCH_PARENT,
                    AbsListView.LayoutParams.WRAP_CONTENT,
                )
                addView(icon)
                addView(
                    LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(label)
                        addView(detail)
                    },
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
                )
            }
        }

        private fun Int.dp(): Int = TvUi.px(this@DiagnosticsActivity, this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val context = this
        summaryView = TvUi.label(
            context,
            getString(R.string.diagnostics_running),
            16f,
            Color.parseColor("#FF9AACBB"),
            bold = true,
        )
        listView = ListView(context).apply {
            divider = null
            dividerHeight = 0
            clipToPadding = false
            setPadding(0, 8.dp(), 0, 24.dp())
            setSelector(android.R.color.transparent)
            adapter = this@DiagnosticsActivity.adapter
        }

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#FF070B10"))
            setPadding(48.dp(), 32.dp(), 48.dp(), 24.dp())
            addView(
                TvUi.label(context, getString(R.string.diagnostics), 22f, Color.WHITE, bold = true),
            )
            addView(View(context), LinearLayout.LayoutParams(1, 8.dp()))
            addView(summaryView)
            addView(View(context), LinearLayout.LayoutParams(1, 16.dp()))
            addView(
                FrameLayout(context).apply {
                    addView(
                        listView,
                        FrameLayout.LayoutParams(
                            FrameLayout.LayoutParams.MATCH_PARENT,
                            FrameLayout.LayoutParams.MATCH_PARENT,
                        ),
                    )
                },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f),
            )
        }
        setContentView(root)
        runChecks()
    }

    // ------------------------------------------------------------ verificări

    private fun Int.dp(): Int = TvUi.px(this@DiagnosticsActivity, this)

    /**
     * Adaugă sau înlocuiește un rând de diagnostic. Postarea pe thread-ul
     * principal păstrează ordinea în care verificările au rulat.
     */
    private fun addRow(label: String, detail: String, state: Row.State) {
        Bg.main {
            val index = rows.indexOfFirst { it.label == label }
            if (index >= 0) {
                rows[index] = Row(label, detail, state)
            } else {
                rows += Row(label, detail, state)
            }
            adapter.notifyDataSetChanged()
            listView.setSelection(rows.size - 1)
        }
    }

    private fun runChecks() {
        val app = com.tvrongo.tv.TvroApplication.from(this)
        val assets = app.assets
        val parser = app.parser

        Bg.io {
            // 1. Catalog local
            val channels = assets.channels()
            addRow(
                "Catalog inclus în aplicație",
                "${channels.size} canale, ${assets.categories().size} categorii",
                if (channels.isEmpty()) Row.State.FAIL else Row.State.OK,
            )

            val streams = assets.streams()
            addRow(
                "Fluxuri cunoscute (assets)",
                "${streams.size} pagini cu link-uri HLS",
                if (streams.isEmpty()) Row.State.FAIL else Row.State.OK,
            )

            // 2. Pagina principală
            addRow("Pagina principală tvron.me", "se testează…", Row.State.RUNNING)
            val home = api.fetchText(TvroApi.BASE_URL)
            addRow(
                "Pagina principală tvron.me",
                "HTTP ${home.code} în ${home.elapsedMs} ms ${home.error.orEmpty()}".trim(),
                if (home.ok) Row.State.OK else Row.State.FAIL,
            )

            // 3. O pagină de categorie
            val categoryId = assets.categories().firstOrNull()?.id ?: "sport"
            addRow("Pagina categorie ($categoryId)", "se testează…", Row.State.RUNNING)
            val category = api.fetchText("https://tvron.me/category/$categoryId")
            val parsed = if (category.ok) parser.channelsFromListing(category.body.orEmpty(), categoryId).size else 0
            addRow(
                "Pagina categorie ($categoryId)",
                "HTTP ${category.code}, $parsed canale extrase, ${category.elapsedMs} ms",
                if (parsed > 0) Row.State.OK else Row.State.FAIL,
            )

            // 4. Pagina unui canal + embed player
            val sample = channels.firstOrNull()
            if (sample == null) {
                addRow("Pagina canal", "catalog gol", Row.State.FAIL)
            } else {
                addRow("Pagina canal (${sample.name})", "se testează…", Row.State.RUNNING)
                val page = api.fetchText(sample.pageUrl)
                val embedId = if (page.ok) parser.embedId(page.body.orEmpty()) else null
                addRow(
                    "Pagina canal (${sample.name})",
                    "HTTP ${page.code}, embed id: ${embedId ?: "lipsește"}",
                    if (page.ok && embedId != null) Row.State.OK else Row.State.FAIL,
                )

                if (embedId != null) {
                    addRow("Embed player", "se testează…", Row.State.RUNNING)
                    val embed = api.fetchText(
                        url = "https://tvron.me/embed_player.php?id=$embedId",
                        headers = mapOf("Referer" to sample.pageUrl),
                    )
                    val servers = if (embed.ok) parser.servers(embed.body.orEmpty()).size else 0
                    addRow(
                        "Embed player",
                        "HTTP ${embed.code}, $servers servere găsite",
                        if (servers > 0) Row.State.OK else Row.State.FAIL,
                    )
                }
            }

            // 5. Probele de flux
            val known = sample?.let { assets.directStreams(it.pageUrl) }.orEmpty()
            if (known.isEmpty()) {
                addRow("Test flux", "niciun link cunoscut pentru canalul exemplu", Row.State.FAIL)
            } else {
                known.take(3).forEachIndexed { index, url ->
                    addRow("Test flux ${index + 1}", "se testează…", Row.State.RUNNING)
                    val probe = api.probe(url, mapOf("Referer" to sample?.pageUrl.orEmpty()))
                    addRow(
                        "Test flux ${index + 1}",
                        "HTTP ${probe.code}, ${probe.contentType.orEmpty()}, ${probe.elapsedMs} ms " +
                            probe.error.orEmpty(),
                        if (probe.ok) Row.State.OK else Row.State.FAIL,
                    )
                }
            }

            val failures = rows.count { it.state == Row.State.FAIL }
            Bg.main {
                summaryView.text = if (failures == 0) {
                    getString(R.string.diagnostics_ok)
                } else {
                    getString(R.string.diagnostics_failures, failures)
                }
            }
        }
    }
}
