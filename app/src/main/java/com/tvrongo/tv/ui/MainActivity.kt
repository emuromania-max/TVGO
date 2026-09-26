package com.tvrongo.tv.ui

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.AdapterView
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import com.tvrongo.tv.R
import com.tvrongo.tv.data.CatalogResult
import com.tvrongo.tv.data.Channel
import com.tvrongo.tv.data.ChannelDetail
import com.tvrongo.tv.util.Bg
import com.tvrongo.tv.util.CrashLog
import com.tvrongo.tv.util.Favorites
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Ecranul principal: categorii în stânga, canale în dreapta.
 *
 * Navigarea se face exclusiv cu telecomanda (D-pad + OK):
 *  - stânga/dreapta: comută între lista de categorii și grila de canale
 *  - sus/jos: navighează în listă sau în grilă
 *  - OK: pornește canalul focusat
 *  - MENU / apas lung: adaugă canalul la favorite
 */
class MainActivity : Activity() {

    private lateinit var app: com.tvrongo.tv.TvroApplication
    private lateinit var sidebar: ListView
    private lateinit var grid: GridView
    private lateinit var headerTitle: TextView
    private lateinit var headerCount: TextView
    private lateinit var headerClock: TextView
    private lateinit var statusLine: TextView
    private lateinit var emptyView: TextView

    private var catalog: CatalogResult? = null
    private var entries: List<SidebarEntry> = emptyList()
    private var visibleChannels: List<Channel> = emptyList()
    private var selectedEntry = 0
    private var loading = false
    private var nowPlaying: MutableMap<String, String> = mutableMapOf()
    private var guideRequests = 0
    private var crashReportVisible = false
    private var refreshing = false

    private val clockFormat = SimpleDateFormat("HH:mm", Locale.ROOT)
    private val clockHandler = Handler(Looper.getMainLooper())

    private data class SidebarEntry(val id: String?, val title: String, val count: Int)

    // ------------------------------------------------------------ adaptoare

    private val sidebarAdapter = object : BaseAdapter() {
        override fun getCount(): Int = entries.size
        override fun getItem(position: Int): SidebarEntry = entries[position]
        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val view = (convertView as? TextView) ?: TextView(this@MainActivity).apply {
                textSize = 16f
                gravity = Gravity.CENTER_VERTICAL
                includeFontPadding = false
                setPadding(20.dp(), 14.dp(), 16.dp(), 14.dp())
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
                isFocusable = true
                isFocusableInTouchMode = true
                layoutParams = AbsListView.LayoutParams(
                    AbsListView.LayoutParams.MATCH_PARENT,
                    AbsListView.LayoutParams.WRAP_CONTENT,
                )
            }
            val entry = entries[position]
            view.text = entry.title
            view.contentDescription = entry.title
            val active = position == selectedEntry
            view.setTextColor(
                if (active) Color.parseColor("#FF00201C") else Color.parseColor("#FFF3F7FA"),
            )
            view.setTypeface(view.typeface, if (active) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
            view.background = TvUi.rounded(
                if (active) Color.parseColor("#FF00E5C7") else Color.TRANSPARENT,
                12,
            )
            return view
        }
    }

    private val channelAdapter = object : BaseAdapter() {
        override fun getCount(): Int = visibleChannels.size
        override fun getItem(position: Int): Channel = visibleChannels[position]
        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val card = convertView as? ChannelCardView ?: ChannelCardView(this@MainActivity)
            val channel = visibleChannels[position]
            card.layoutParams = AbsListView.LayoutParams(
                ChannelCardView.CARD_WIDTH_DP.dp(),
                ChannelCardView.CARD_HEIGHT_DP.dp(),
            )
            card.bind(
                channel = channel,
                nowLabel = nowPlaying[channel.key],
                isFavorite = app.favorites.isFavorite(channel.key),
                images = app.images,
            )
            // În prima coloană, stânga duce în mod explicit la lista de categorii.
            card.nextFocusLeftId = if (position % COLUMNS == 0) ViewIds.categoryList else View.NO_ID
            card.setOnClickListener { openChannel(channel) }
            card.setOnLongClickListener {
                toggleFavorite(channel)
                true
            }
            return card
        }
    }

    // ------------------------------------------------------------- ciclu

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = com.tvrongo.tv.TvroApplication.from(this)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // Daca rularea anterioara s-a incheiat cu o eroare, afisam doar raportul:
        // `sidebar` si `grid` nu sunt initializate in acest caz, deci nu le atingem.
        if (showCrashReportIfAny()) {
            return
        }
        setContentView(buildContentView())
        sidebar.adapter = sidebarAdapter
        sidebar.onItemClickListener = AdapterView.OnItemClickListener { _, _, position, _ ->
            selectEntry(position)
        }
        grid.adapter = channelAdapter
        grid.setOnItemClickListener { _, _, position, _ ->
            openChannel(visibleChannels[position])
        }
        loadCatalog(forceRefresh = false)
        startClock()
        requestNotificationPermissionIfNeeded()
    }

    override fun onResume() {
        super.onResume()
        if (crashReportVisible) return
        channelAdapter.notifyDataSetChanged()
    }

    /**
     * Dacă rularea anterioară s-a încheiat cu o eroare, o afișăm pe tot ecranul
     * (în loc de interfața normală) și oferim posibilitatea de a continua.
     */
    private fun showCrashReportIfAny(): Boolean {
        val report = CrashLog.read(this)
        if (report.isBlank()) return false
        crashReportVisible = true
        val scroll = android.widget.ScrollView(this)
        scroll.isFocusable = true
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20.dp(), 20.dp(), 20.dp(), 20.dp())
        }
        box.addView(TextView(this).apply {
            text = "Aplicația s-a închis neașteptat. Mai jos este motivul:"
            textSize = 16f
            setTextColor(0xFFFFD166.toInt())
        })
        box.addView(TextView(this).apply {
            text = report
            textSize = 12f
            setTextColor(0xFFFF6B6B.toInt())
            typeface = android.graphics.Typeface.MONOSPACE
            setTextIsSelectable(true)
        })
        box.addView(TextView(this).apply {
            text = "Apasă OK pentru a continua (jurnalul se șterge)."
            textSize = 15f
            setTextColor(0xFF7FD8BE.toInt())
            setPadding(0, 12.dp(), 0, 0)
        })
        scroll.addView(box)
        scroll.setOnKeyListener { _, keyCode, event ->
            if (keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                true
            } else if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER
                && event.action == KeyEvent.ACTION_UP) {
                CrashLog.clear(this@MainActivity)
                crashReportVisible = false
                setContentView(buildContentView())
                true
            } else {
                false
            }
        }
        setContentView(scroll)
        scroll.requestFocus()
        return true
    }

    override fun onDestroy() {
        clockHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    // ------------------------------------------------------------- UI

    private fun Int.dp(): Int = TvUi.px(this@MainActivity, this)

    private fun buildContentView(): View {
        val context = this

        headerTitle = TvUi.label(context, getString(R.string.app_name), 24f, Color.parseColor("#FFF3F7FA"), bold = true)
        headerCount = TvUi.label(context, "", 14f, Color.parseColor("#FF9AACBB"))
        headerClock = TvUi.label(context, clockFormat.format(Date()), 20f, Color.parseColor("#FF00E5C7"), bold = true)

        val topBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(
                LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(headerTitle)
                    addView(headerCount)
                },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
            )
            addView(headerClock)
        }

        val chipFavorites = TvUi.chip(
            context,
            getString(R.string.favorites),
            Color.parseColor("#FF1C2734"),
            Color.parseColor("#FF00E5C7"),
            Color.parseColor("#FF00201C"),
            R.drawable.ic_bell,
        ).apply {
            id = ViewIds.chipFavorites
            nextFocusRightId = ViewIds.chipRefresh
            setOnClickListener { toggleFavoritesFilter() }
        }
        val chipRefresh = TvUi.chip(
            context,
            getString(R.string.refresh),
            Color.parseColor("#FF1C2734"),
            Color.parseColor("#FF00E5C7"),
            Color.parseColor("#FF00201C"),
            R.drawable.ic_refresh,
        ).apply {
            id = ViewIds.chipRefresh
            nextFocusLeftId = ViewIds.chipFavorites
            nextFocusRightId = ViewIds.chipGuide
            setOnClickListener {
                if (!loading) loadCatalog(forceRefresh = true)
            }
        }
        val chipGuide = TvUi.chip(
            context,
            getString(R.string.guide),
            Color.parseColor("#FF1C2734"),
            Color.parseColor("#FF00E5C7"),
            Color.parseColor("#FF00201C"),
            R.drawable.ic_guide,
        ).apply {
            id = ViewIds.chipGuide
            nextFocusLeftId = ViewIds.chipRefresh
            nextFocusRightId = ViewIds.chipDiagnostics
            setOnClickListener { openGuideForFocused() }
        }
        val chipDiagnostics = TvUi.chip(
            context,
            getString(R.string.diagnostics),
            Color.parseColor("#FF1C2734"),
            Color.parseColor("#FF00E5C7"),
            Color.parseColor("#FF00201C"),
            R.drawable.ic_diag,
        ).apply {
            id = ViewIds.chipDiagnostics
            nextFocusLeftId = ViewIds.chipGuide
            setOnClickListener {
                startActivity(Intent(context, DiagnosticsActivity::class.java))
            }
        }

        val chipRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(chipFavorites)
            addView(
                View(context),
                LinearLayout.LayoutParams(12.dp(), 1),
            )
            addView(chipRefresh)
            addView(
                View(context),
                LinearLayout.LayoutParams(12.dp(), 1),
            )
            addView(chipGuide)
            addView(
                View(context),
                LinearLayout.LayoutParams(12.dp(), 1),
            )
            addView(chipDiagnostics)
        }

        statusLine = TvUi.label(context, "", 13f, Color.parseColor("#FF9AACBB"))

        val sidebarTitle = TvUi.label(
            context,
            getString(R.string.categories),
            13f,
            Color.parseColor("#FF9AACBB"),
            bold = true,
        )
        sidebar = ListView(context).apply {
            id = ViewIds.categoryList
            divider = null
            dividerHeight = 0
            setPadding(8.dp(), 0, 8.dp(), 0)
            clipToPadding = false
            nextFocusRightId = ViewIds.channelGrid
            setSelector(android.R.color.transparent)
        }

        val sidebarPanel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#FF0D131A"))
            setPadding(16.dp(), 24.dp(), 16.dp(), 24.dp())
            addView(sidebarTitle)
            addView(sidebar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        }

        emptyView = TvUi.label(
            context,
            getString(R.string.loading_channels),
            16f,
            Color.parseColor("#FF9AACBB"),
            maxLines = 4,
        ).apply {
            gravity = Gravity.CENTER
            visibility = View.GONE
        }

        grid = GridView(context).apply {
            id = ViewIds.channelGrid
            numColumns = COLUMNS
            columnWidth = ChannelCardView.CARD_WIDTH_DP.dp()
            stretchMode = GridView.STRETCH_COLUMN_WIDTH
            gravity = Gravity.CENTER
            verticalSpacing = 14.dp()
            horizontalSpacing = 12.dp()
            clipToPadding = false
            setPadding(8.dp(), 4.dp(), 8.dp(), 24.dp())
            nextFocusLeftId = ViewIds.categoryList
            setSelector(android.R.color.transparent)
        }

        val contentArea = FrameLayout(context).apply {
            addView(
                emptyView,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER,
                ),
            )
            addView(
                grid,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                ),
            )
        }

        val contentPanel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(topBar)
            addView(chipRow)
            addView(statusLine)
            addView(
                contentArea,
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f),
            )
        }

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.parseColor("#FF070B10"))
            addView(
                sidebarPanel,
                LinearLayout.LayoutParams(300.dp(), LinearLayout.LayoutParams.MATCH_PARENT),
            )
            addView(
                contentPanel,
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f),
            )
        }
        return TvUi.horizontalMargin(context, root)
    }

    private fun startClock() {
        clockHandler.post(object : Runnable {
            override fun run() {
                headerClock.text = clockFormat.format(Date())
                clockHandler.postDelayed(this, 20_000L)
            }
        })
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            val permission = android.Manifest.permission.POST_NOTIFICATIONS
            if (checkSelfPermission(permission) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(permission), REQUEST_NOTIFICATIONS)
            }
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_NOTIFICATIONS) {
            app.notifications.ensureChannel()
        }
    }

    // -------------------------------------------------------------- date

    /**
     * Afișează lista imediat (cea inclusă în aplicație), apoi, dacă e cazul,
     * o reîmprospătează de pe site în fundal.
     *
     * Pe televizor e important ca lista să apară instant: dacă așteptăm
     * rețeaua înainte de a desena ceva, utilizatorul vede un ecran gol și
     * crede că aplicația nu funcționează.
     */
    private fun loadCatalog(forceRefresh: Boolean) {
        loading = true
        emptyView.visibility = View.VISIBLE
        emptyView.text = getString(R.string.loading_channels)
        grid.visibility = View.GONE
        statusLine.text = ""

        Bg.compute(
            task = { app.repository.loadCatalog(forceRefresh) },
            onResult = { result ->
                showCatalog(result, forceRefresh)
                refreshInBackground(notifyUser = forceRefresh)
            },
        )
    }

    /**
     * Reîmprospătare silențioasă: lista locală rămâne afișată, iar canalele
     * noi apar doar dacă site-ul chiar răspunde (buget ~15 s, în paralel).
     */
    private fun refreshInBackground(notifyUser: Boolean) {
        if (refreshing) return
        refreshing = true
        Bg.compute(
            task = { app.repository.refreshFromSite() },
            onResult = { merged ->
                refreshing = false
                when {
                    merged == null -> {
                        statusLine.text = "Site-ul nu a răspuns; rămâne lista inclusă în aplicație."
                        if (notifyUser) {
                            Toast.makeText(this, "Reîmprospătare eșuată", Toast.LENGTH_SHORT).show()
                        }
                    }

                    merged.channels.size != catalog?.channels?.size ->
                        showCatalog(merged, notifyUser)

                    else -> {
                        statusLine.text = merged.note
                        if (notifyUser) {
                            Toast.makeText(
                                this,
                                merged.note ?: getString(R.string.refresh),
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    }
                }
            },
            onError = {
                refreshing = false
                statusLine.text = "Reîmprospătare eșuată; lista inclusă în aplicație rămâne afișată."
            },
        )
    }

    private fun showCatalog(result: CatalogResult, forceRefresh: Boolean) {
        loading = false
        catalog = result
        val favorites = app.favorites.all()
        val favoriteChannels = result.channels.filter { favorites.contains(it.key) }
        val built = mutableListOf<SidebarEntry>()
        if (favoriteChannels.isNotEmpty()) {
            built += SidebarEntry(
                id = FAVORITES_ID,
                title = "★ ${getString(R.string.favorites)} (${favoriteChannels.size})",
                count = favoriteChannels.size,
            )
        }
        result.categories.forEach { category ->
            val count = result.channels.count { it.categoryId == category.id }
            built += SidebarEntry(
                id = category.id,
                title = "${category.title} ($count)",
                count = count,
            )
        }
        entries = built
        selectedEntry = 0
        sidebarAdapter.notifyDataSetChanged()
        if (entries.isNotEmpty()) {
            selectEntry(0)
        } else {
            visibleChannels = emptyList()
            channelAdapter.notifyDataSetChanged()
            emptyView.visibility = View.VISIBLE
            emptyView.text = getString(R.string.load_failed)
            grid.visibility = View.GONE
        }
        statusLine.text = result.note.orEmpty()
        if (forceRefresh) {
            Toast.makeText(this, result.note ?: getString(R.string.refresh), Toast.LENGTH_SHORT).show()
        }
    }

    private fun selectEntry(position: Int) {
        if (position !in entries.indices) return
        selectedEntry = position
        sidebar.setSelection(position)
        sidebarAdapter.notifyDataSetChanged()
        val entry = entries[position]
        val result = catalog ?: return
        visibleChannels = if (entry.id == FAVORITES_ID) {
            result.channels.filter { app.favorites.isFavorite(it.key) }
        } else {
            result.channels.filter { it.categoryId == entry.id }
        }
        headerTitle.text = entry.title.substringBefore(" (")
        headerCount.text = getString(R.string.category_count, entry.count)
        nowPlaying.clear()
        guideRequests = 0
        channelAdapter.notifyDataSetChanged()
        emptyView.visibility = if (visibleChannels.isEmpty()) View.VISIBLE else View.GONE
        emptyView.text = getString(R.string.no_results)
        grid.visibility = if (visibleChannels.isEmpty()) View.GONE else View.VISIBLE
        if (visibleChannels.isNotEmpty()) {
            grid.post {
                grid.setSelection(0)
                grid.requestFocus()
            }
            prefetchNowPlaying()
        }
    }

    /** Aduce „Acum:” pentru primele canale din categorie (în fundal). */
    private fun prefetchNowPlaying() {
        val sample = visibleChannels.take(PREFETCH_GUIDE)
        sample.forEach { channel ->
            Bg.compute(
                task = { app.repository.loadDetail(channel) },
                onResult = { detail -> onGuideLoaded(detail) },
            )
        }
    }

    private fun onGuideLoaded(detail: ChannelDetail) {
        val now = detail.now ?: return
        nowPlaying[detail.channel.key] = now.title
        channelAdapter.notifyDataSetChanged()
    }

    private fun toggleFavoritesFilter() {
        val index = entries.indexOfFirst { it.id == FAVORITES_ID }
        if (index < 0) {
            Toast.makeText(this, R.string.no_favorites_yet, Toast.LENGTH_SHORT).show()
            return
        }
        selectEntry(index)
    }

    private fun toggleFavorite(channel: Channel) {
        val added = app.favorites.toggle(channel.key)
        channelAdapter.notifyDataSetChanged()
        val favorites = app.favorites.all()
        val favoriteChannels = catalog?.channels?.filter { favorites.contains(it.key) }.orEmpty()
        val currentIndex = entries.indexOfFirst { it.id == FAVORITES_ID }
        if (favoriteChannels.isNotEmpty() && currentIndex < 0) {
            val entry = SidebarEntry(
                id = FAVORITES_ID,
                title = "★ ${getString(R.string.favorites)} (${favoriteChannels.size})",
                count = favoriteChannels.size,
            )
            entries = listOf(entry) + entries
            sidebarAdapter.notifyDataSetChanged()
        } else if (favoriteChannels.isEmpty() && currentIndex >= 0) {
            entries = entries.filterIndexed { index, _ -> index != currentIndex }
            if (selectedEntry > currentIndex) selectedEntry -= 1
            sidebarAdapter.notifyDataSetChanged()
        }
        Toast.makeText(
            this,
            if (added) R.string.favorite_added else R.string.favorite_removed,
            Toast.LENGTH_SHORT,
        ).show()
    }

    private fun openChannel(channel: Channel) {
        val intent = Intent(this, PlayerActivity::class.java)
        intent.putExtra(PlayerActivity.EXTRA_PAGE_URL, channel.pageUrl)
        intent.putExtra(PlayerActivity.EXTRA_NAME, channel.name)
        intent.putExtra(PlayerActivity.EXTRA_LOGO, channel.logoUrl.orEmpty())
        startActivity(intent)
    }

    private fun openGuideForFocused() {
        val position = grid.selectedItemPosition
        if (position == GridView.INVALID_POSITION || position !in visibleChannels.indices) {
            Toast.makeText(this, R.string.select_channel_first, Toast.LENGTH_SHORT).show()
            return
        }
        val channel = visibleChannels[position]
        val intent = Intent(this, GuideActivity::class.java)
        intent.putExtra(GuideActivity.EXTRA_PAGE_URL, channel.pageUrl)
        intent.putExtra(GuideActivity.EXTRA_NAME, channel.name)
        intent.putExtra(GuideActivity.EXTRA_LOGO, channel.logoUrl.orEmpty())
        startActivity(intent)
    }

    // ---------------------------------------------------- telecomandă

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_INFO, KeyEvent.KEYCODE_BUTTON_Y -> {
                    val position = grid.selectedItemPosition
                    if (position in visibleChannels.indices) {
                        toggleFavorite(visibleChannels[position])
                        return true
                    }
                }

                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    val focused = currentFocus
                    val position = if (focused != null) grid.getPositionForView(focused) else GridView.INVALID_POSITION
                    if (position != GridView.INVALID_POSITION && position % COLUMNS == 0) {
                        sidebar.setSelection(selectedEntry)
                        sidebar.requestFocus()
                        return true
                    }
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private companion object {
        const val COLUMNS = 4
        const val FAVORITES_ID = "__favorites__"
        const val PREFETCH_GUIDE = 5
        const val REQUEST_NOTIFICATIONS = 41
    }
}
