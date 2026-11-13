package com.tvrongo.app.ui

import android.content.pm.ActivityInfo
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.tvrongo.app.R
import com.tvrongo.app.data.ChannelRepository
import com.tvrongo.app.data.Prefs
import com.tvrongo.app.data.StreamSource
import com.tvrongo.app.databinding.ActivityPlayerBinding
import kotlinx.coroutines.launch

/**
 * Player cu ExoPlayer (HLS) și SELECTARE DE SURSE:
 *  - butonul „Surse" deschide lista de surse ale canalului (radio) — alegerea se aplică imediat;
 *  - dacă o sursă pică, aplicația trece automat la următoarea (failover) și anunță;
 *  - ultima sursă aleasă rămâne memorată per canal.
 */
@UnstableApi
class PlayerActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPlayerBinding
    private val repo get() = ChannelRepository.get(this)
    private val prefs get() = Prefs.get(this)

    private var player: ExoPlayer? = null
    private var sources: List<StreamSource> = emptyList()
    private var currentIndex = -1
    private var userSelected = false // dacă utilizatorul a ales explicit sursa

    private lateinit var channelKey: String
    private lateinit var channelName: String

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPlayerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        channelKey = intent.getStringExtra(EXTRA_KEY).orEmpty()
        channelName = intent.getStringExtra(EXTRA_NAME).orEmpty()
        val logo = intent.getStringExtra(EXTRA_LOGO).orEmpty()

        if (channelKey.isEmpty()) {
            finish()
            return
        }

        binding.title.text = channelName
        binding.subtitle.text = getString(R.string.player_loading)
        binding.btnSources.setOnClickListener { showSourcePicker() }
        binding.btnSchedule.setOnClickListener {
            startActivity(
                Intent(this, ScheduleActivity::class.java)
                    .putExtra(ScheduleActivity.EXTRA_KEY, channelKey)
                    .putExtra(ScheduleActivity.EXTRA_NAME, channelName)
            )
        }
        binding.btnReload.setOnClickListener { reload() }
        binding.btnRotate.setOnClickListener {
            requestedOrientation =
                if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE)
                    ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                else
                    ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        }
        binding.errorOverlay.setOnClickListener { /* consumă click-uri */ }

        startLoad()
    }

    private fun startLoad() {
        binding.errorOverlay.visibility = View.GONE
        binding.progress.visibility = View.VISIBLE
        lifecycleScope.launch {
            sources = repo.sourcesFor(channelKey)
            if (sources.isEmpty()) {
                binding.progress.visibility = View.GONE
                showError(getString(R.string.player_no_sources))
                return@launch
            }
            val lastUrl = prefs.getLastSourceUrl(channelKey)
            val idx = sources.indexOfFirst { it.url == lastUrl }
            userSelected = idx >= 0
            play(idx.coerceAtLeast(0))
        }
    }

    private fun reload() {
        userSelected = false
        releasePlayer()
        startLoad()
    }

    private fun play(index: Int) {
        if (index !in sources.indices) return
        currentIndex = index
        val source = sources[index]
        binding.subtitle.text = source.label
        binding.btnSources.text = getString(R.string.player_sources_btn, index + 1, sources.size)
        binding.errorOverlay.visibility = View.GONE
        binding.progress.visibility = View.VISIBLE

        val p = player ?: buildPlayer().also { player = it }
        p.setMediaItem(MediaItem.fromUri(source.url))
        p.playWhenReady = true
        p.prepare()
    }

    private fun buildPlayer(): ExoPlayer {
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(com.tvrongo.app.data.TvroApiClient.USER_AGENT)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(15_000)
        val dataSourceFactory = DefaultDataSource.Factory(this, httpFactory)
        val exo = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .build()
        exo.addListener(playerListener)
        binding.playerView.player = exo
        return exo
    }

    private val playerListener = object : Player.Listener {
        override fun onPlaybackStateChanged(state: Int) {
            when (state) {
                Player.STATE_BUFFERING -> {
                    binding.progress.visibility = View.VISIBLE
                }
                Player.STATE_READY -> {
                    binding.progress.visibility = View.GONE
                    binding.errorOverlay.visibility = View.GONE
                }
                Player.STATE_ENDED -> {
                    binding.progress.visibility = View.GONE
                }
                Player.STATE_IDLE -> Unit
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            binding.progress.visibility = View.GONE
            val triedManual = userSelected
            val next = currentIndex + 1
            when {
                triedManual -> {
                    showError(
                        getString(R.string.player_source_failed, sources[currentIndex].label, error.errorCodeName)
                    )
                }
                next in sources.indices -> {
                    Toast.makeText(
                        this@PlayerActivity,
                        getString(R.string.player_trying_next, sources[next].label),
                        Toast.LENGTH_SHORT
                    ).show()
                    play(next)
                }
                else -> {
                    showError(getString(R.string.player_all_failed, error.errorCodeName))
                }
            }
        }
    }

    private fun showSourcePicker() {
        if (sources.isEmpty()) {
            Toast.makeText(this, R.string.player_no_sources, Toast.LENGTH_SHORT).show()
            return
        }
        val labels = sources.map { "${it.label}  [${originLabel(it)}]" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(R.string.player_pick_source)
            .setSingleChoiceItems(labels, currentIndex) { dialog, which ->
                dialog.dismiss()
                userSelected = true
                prefs.setLastSourceUrl(channelKey, sources[which].url)
                releasePlayer()
                play(which)
            }
            .setPositiveButton(R.string.action_sources) { dialog, _ ->
                dialog.dismiss()
                startActivity(
                    Intent(this, SourcesActivity::class.java)
                        .putExtra(SourcesActivity.EXTRA_KEY, channelKey)
                        .putExtra(SourcesActivity.EXTRA_NAME, channelName)
                )
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun originLabel(s: StreamSource): String = when (s.origin) {
        com.tvrongo.app.data.SourceOrigin.BUNDLED -> getString(R.string.origin_bundled)
        com.tvrongo.app.data.SourceOrigin.CANDIDATE -> getString(R.string.origin_candidate)
        com.tvrongo.app.data.SourceOrigin.USER -> getString(R.string.origin_user)
        com.tvrongo.app.data.SourceOrigin.EXTRACTED -> getString(R.string.origin_extracted)
    }

    private fun showError(message: String) {
        binding.errorMessage.text = message
        binding.errorOverlay.visibility = View.VISIBLE
        binding.progress.visibility = View.GONE
        binding.btnErrorSources.setOnClickListener {
            binding.errorOverlay.visibility = View.GONE
            showSourcePicker()
        }
        binding.btnErrorReload.setOnClickListener {
            binding.errorOverlay.visibility = View.GONE
            reload()
        }
    }

    private fun releasePlayer() {
        player?.let {
            it.removeListener(playerListener)
            it.release()
        }
        player = null
        binding.playerView.player = null
    }

    override fun onStart() {
        super.onStart()
        if (player == null && sources.isNotEmpty() && currentIndex >= 0) {
            play(currentIndex)
        } else {
            player?.playWhenReady = true
        }
    }

    override fun onStop() {
        super.onStop()
        player?.playWhenReady = false
    }

    override fun onDestroy() {
        releasePlayer()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_KEY = "channel_key"
        const val EXTRA_NAME = "channel_name"
        const val EXTRA_LOGO = "channel_logo"
    }
}
