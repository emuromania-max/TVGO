package com.tvrongo.tv.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.widget.EditText
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.tvrongo.tv.R
import com.tvrongo.tv.appGraph
import com.tvrongo.tv.data.Category
import com.tvrongo.tv.data.Channel
import com.tvrongo.tv.data.ChannelRepository
import com.tvrongo.tv.databinding.ActivityMainBinding
import com.tvrongo.tv.databinding.DialogSearchBinding
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Ecranul principal: canalele grupate pe categorii, navigabile doar cu
 * telecomanda (sus/jos între categorii, stânga/dreapta între canale).
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var rowsAdapter: RowsAdapter

    private val repository: ChannelRepository by lazy { appGraph.repository }
    private val reminderManager by lazy { appGraph.reminderManager }

    private var channels: List<Channel> = emptyList()
    private var categories: List<Category> = emptyList()
    private var query: String? = null
    private var focusedChannel: Channel? = null

    private var loadJob: Job? = null
    private var detailJob: Job? = null
    private val nowLabels = mutableMapOf<String, String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        rowsAdapter = RowsAdapter(
            onChannelClick = ::openPlayer,
            onChannelFocused = ::onChannelFocused,
        )
        binding.rowsRecycler.apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = rowsAdapter
            setHasFixedSize(true)
            itemAnimator = null
        }

        binding.chipSearch.setOnClickListener { showSearchDialog() }
        binding.chipRefresh.setOnClickListener { loadCatalog(forceRefresh = true) }
        binding.chipGuide.setOnClickListener { openGuideForFocusedChannel() }
        binding.chipDiagnostics.setOnClickListener {
            startActivity(Intent(this, DiagnosticsActivity::class.java))
        }
        binding.retryButton.setOnClickListener { loadCatalog(forceRefresh = true) }

        // La prima afișare, dacă nimeni nu are focus, îl dăm primului canal.
        binding.rowsRecycler.addOnChildAttachStateChangeListener(
            object : RecyclerView.OnChildAttachStateChangeListener {
                override fun onChildViewAttachedToWindow(view: View) {
                    if (binding.rowsRecycler.hasFocus() || focusedChannel != null) return
                    if (!focusFirstCardIn(view)) view.post { focusFirstCardIn(view) }
                }

                override fun onChildViewDetachedFromWindow(view: View) = Unit
            },
        )

        requestNotificationPermissionIfNeeded()
        lifecycleScope.launch { reminderManager.cleanup() }

        loadCatalog(forceRefresh = false)
    }

    // ------------------------------------------------------------ încărcare

    private fun loadCatalog(forceRefresh: Boolean) {
        loadJob?.cancel()
        setLoading(true)
        loadJob = lifecycleScope.launch {
            val result = repository.loadCatalog(forceRefresh = forceRefresh)
            channels = result.channels
            categories = result.categories
            setLoading(false)
            if (result.channels.isEmpty()) {
                showError(result.note ?: getString(R.string.load_failed))
            } else {
                binding.errorState.visibility = View.GONE
                binding.rowsRecycler.visibility = View.VISIBLE
                renderRows()
                binding.rowsRecycler.post { focusFirstCard() }
            }
        }
    }

    private fun renderRows() {
        val rows = buildRows()
        rowsAdapter.submitItems(rows)
        binding.rowsRecycler.visibility = if (rows.isEmpty()) View.GONE else View.VISIBLE
        if (rows.isEmpty()) showError(getString(R.string.no_results))
    }

    private fun buildRows(): List<RowItem> {
        val trimmed = query?.trim()?.lowercase().orEmpty()
        if (trimmed.isNotEmpty()) {
            val filtered = channels.filter { it.name.lowercase().contains(trimmed) }
            return listOf(
                RowItem(
                    title = getString(R.string.search_title),
                    subtitle = getString(R.string.category_count, filtered.size),
                    channels = filtered,
                ),
            )
        }
        return categories
            .map { category ->
                val list = channels.filter { it.categoryId == category.id }
                RowItem(category.title, getString(R.string.category_count, list.size), list)
            }
            .filter { it.channels.isNotEmpty() }
    }

    private fun setLoading(loading: Boolean) {
        binding.progress.visibility = if (loading) View.VISIBLE else View.GONE
        if (loading) {
            binding.rowsRecycler.visibility = View.GONE
            binding.errorState.visibility = View.GONE
        }
    }

    private fun showError(message: String) {
        binding.errorText.text = message
        binding.errorState.visibility = View.VISIBLE
        binding.rowsRecycler.visibility = View.GONE
    }

    // ---------------------------------------------------------------- focus

    /** Dă focus primului card din primul rând vizibil. */
    private fun focusFirstCard() {
        if (channels.isEmpty()) return
        focusFirstCardIn(binding.rowsRecycler.getChildAt(0) ?: return)
    }

    private fun focusFirstCardIn(rowView: View): Boolean {
        val rowList = rowView.findViewById<RecyclerView>(R.id.rowChannels) ?: return false
        val firstCard = rowList.getChildAt(0) ?: return false
        firstCard.requestFocus()
        return true
    }

    /** La focus pe un canal, îi aduce și emisiunea care rulează acum. */
    private fun onChannelFocused(channel: Channel, holder: ChannelCardAdapter.ChannelCardViewHolder) {
        focusedChannel = channel
        val cached = nowLabels[channel.key]
        if (cached != null) {
            holder.setNowText(channel.key, cached)
            return
        }
        detailJob?.cancel()
        detailJob = lifecycleScope.launch {
            val detail = repository.loadDetail(channel)
            val program = detail.now ?: return@launch
            val label = getString(R.string.now_playing, program.title)
            nowLabels[channel.key] = label
            holder.setNowText(channel.key, label)
        }
    }

    // -------------------------------------------------------------- acțiuni

    private fun openPlayer(channel: Channel) {
        startActivity(PlayerActivity.intent(this, channel))
    }

    private fun openGuideForFocusedChannel() {
        val channel = focusedChannel ?: channels.firstOrNull() ?: return
        startActivity(GuideActivity.intent(this, channel))
    }

    private fun showSearchDialog() {
        val dialogBinding = DialogSearchBinding.inflate(layoutInflater)
        query?.let { dialogBinding.searchInput.setText(it) }

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.search_title)
            .setView(dialogBinding.root)
            .setPositiveButton(R.string.search) { _, _ ->
                query = dialogBinding.searchInput.text?.toString()
                renderRows()
                binding.rowsRecycler.post { focusFirstCard() }
            }
            .setNeutralButton(R.string.all_channels) { _, _ ->
                query = null
                renderRows()
                binding.rowsRecycler.post { focusFirstCard() }
            }
            .setNegativeButton(R.string.close, null)
            .create()

        dialog.setOnShowListener { dialogBinding.searchInput.requestFocus() }
        dialog.show()
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIFICATIONS)
        }
    }

    // --------------------------------------------------- taste de telecomandă

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        return when (keyCode) {
            KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_SEARCH -> {
                showSearchDialog()
                true
            }

            KeyEvent.KEYCODE_GUIDE, KeyEvent.KEYCODE_BOOKMARK -> {
                openGuideForFocusedChannel()
                true
            }

            else -> super.onKeyDown(keyCode, event)
        }
    }

    private companion object {
        const val REQ_NOTIFICATIONS = 1001
    }
}
