package com.tvrongo.tv.ui

import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.util.Rational
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.session.MediaSession
import com.tvrongo.tv.R
import com.tvrongo.tv.appGraph
import com.tvrongo.tv.data.Channel
import com.tvrongo.tv.data.StreamResolver
import com.tvrongo.tv.data.TvroApi
import com.tvrongo.tv.databinding.ActivityPlayerBinding
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Player fullscreen pentru fluxul live al unui canal.
 *
 * Dacă serverul curent pică, trece automat la următorul (exact comportamentul
 * cerut pe TV, unde nu vrei să cauți cu telecomanda prin meniuri). Dacă toate
 * serverele eșuează, oferă deschiderea playerului web al site-ului.
 */
@OptIn(UnstableApi::class)
class PlayerActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPlayerBinding

    private val resolver: StreamResolver by lazy { appGraph.resolver }
    private val repository by lazy { appGraph.repository }

    private var player: ExoPlayer? = null
    private var mediaSession: MediaSession? = null

    private var channel: Channel? = null
    private var candidates: List<StreamResolver.ResolvedCandidate> = emptyList()
    private var currentIndex = 0

    private var resolveJob: Job? = null
    private var detailJob: Job? = null

    private val playerListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            when (playbackState) {
                Player.STATE_BUFFERING -> showStatus(getString(R.string.resolving_stream), true)
                Player.STATE_READY -> showStatus(null, false)
                Player.STATE_ENDED -> tryNextOrFail()
                Player.STATE_IDLE -> Unit
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            Log.w(TAG, "Eroare player: ${error.errorCodeName}", error)
            tryNextOrFail()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPlayerBinding.inflate(layoutInflater)
        setContentView(binding.root)
        window.addFlags(WindowManager.LayoutParams.KEEP_SCREEN_ON)

        channel = readChannel(intent)
        binding.playerChannelName.text = channel?.name.orEmpty()

        binding.openWebPlayer.setOnClickListener { openWebFallback() }
        binding.playerView.requestFocus()

        startLoad()
    }

    // ----------------------------------------------------------- încărcare

    private fun startLoad() {
        val current = channel ?: return
        showStatus(getString(R.string.resolving_stream), loading = true)

        resolveJob?.cancel()
        resolveJob = lifecycleScope.launch {
            val resolution = resolver.resolve(current)
            candidates = resolution.candidates
            if (candidates.isEmpty()) {
                showFailure()
                return@launch
            }
            ensurePlayer()
            playCandidate(0)
        }

        detailJob?.cancel()
        detailJob = lifecycleScope.launch {
            val detail = repository.loadDetail(current)
            detail.now?.let { program ->
                binding.playerNowProgram.text = getString(R.string.now_playing, program.title)
            }
        }
    }

    private fun ensurePlayer() {
        if (player != null) return
        val exoPlayer = ExoPlayer.Builder(this).build().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .setUsage(C.USAGE_MEDIA)
                    .build(),
                /* handleAudioFocus = */ true,
            )
            addListener(playerListener)
        }
        player = exoPlayer
        binding.playerView.player = exoPlayer
        mediaSession = MediaSession.Builder(this, exoPlayer).build()
    }

    private fun playCandidate(position: Int) {
        val item = candidates.getOrNull(position) ?: return showFailure()
        currentIndex = position
        binding.playerServer.text = item.label
        binding.playerServer.visibility = View.VISIBLE

        val dataSourceFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(TvroApi.USER_AGENT)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(15_000)
            .setDefaultRequestProperties(requestProperties(item))

        val mediaSource: MediaSource = HlsMediaSource.Factory(dataSourceFactory)
            .createMediaSource(MediaItem.fromUri(item.candidate.url))

        val exoPlayer = player ?: return showFailure()
        exoPlayer.setMediaSource(mediaSource)
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
        showStatus(null, false)
    }

    private fun requestProperties(item: StreamResolver.ResolvedCandidate): Map<String, String> {
        val properties = mutableMapOf(
            "User-Agent" to TvroApi.USER_AGENT,
            "Referer" to (item.candidate.headers["Referer"] ?: TvroApi.BASE_REFERER),
        )
        item.candidate.headers.forEach { (key, value) ->
            if (!key.equals("User-Agent", ignoreCase = true)) properties[key] = value
        }
        return properties
    }

    /** Trece la serverul următor; dacă s-au terminat, arată fallback-ul. */
    private fun tryNextOrFail() {
        val next = currentIndex + 1
        if (next < candidates.size) {
            showStatus(getString(R.string.trying_server, next + 1, candidates.size), loading = true)
            playCandidate(next)
        } else {
            showFailure()
        }
    }

    private fun showFailure() {
        showStatus(getString(R.string.stream_failed_all), loading = false)
        binding.openWebPlayer.visibility = View.VISIBLE
        binding.openWebPlayer.requestFocus()
    }

    private fun showStatus(message: String?, loading: Boolean) {
        binding.playerStatus.text = message.orEmpty()
        binding.playerStatus.visibility = if (message.isNullOrBlank()) View.GONE else View.VISIBLE
        binding.playerProgress.visibility = if (loading) View.VISIBLE else View.GONE
        binding.statusPanel.visibility =
            if (message.isNullOrBlank() && !loading) View.GONE else View.VISIBLE
    }

    private fun openWebFallback() {
        val current = channel ?: return
        startActivity(WebFallbackActivity.intent(this, current))
    }

    // -------------------------------------------------------------- ciclu

    override fun onStop() {
        player?.playWhenReady = false
        super.onStop()
    }

    override fun onDestroy() {
        resolveJob?.cancel()
        detailJob?.cancel()
        mediaSession?.release()
        player?.release()
        player = null
        mediaSession = null
        super.onDestroy()
    }

    /** Picture-in-picture când utilizatorul apasă Home în timpul redării. */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && player?.isPlaying == true) {
            val params = PictureInPictureParams.Builder()
                .setAspectRatio(Rational(16, 9))
                .build()
            enterPictureInPictureMode(params)
        }
    }

    // ----------------------------------------------------------- telecomandă

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val playerView = binding.playerView
        return when (keyCode) {
            KeyEvent.KEYCODE_BACK ->
                if (playerView.isControllerFullyVisible) {
                    playerView.hideController()
                    true
                } else {
                    super.onKeyDown(keyCode, event)
                }

            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_SPACE,
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            -> {
                if (playerView.isControllerFullyVisible) playerView.hideController()
                else playerView.showController()
                true
            }

            else -> super.onKeyDown(keyCode, event)
        }
    }

    companion object {
        private const val TAG = "PlayerActivity"
        private const val EXTRA_ID = "channel_id"
        private const val EXTRA_NAME = "channel_name"
        private const val EXTRA_LOGO = "channel_logo"
        private const val EXTRA_PAGE_URL = "channel_page_url"
        private const val EXTRA_CATEGORY = "channel_category"

        fun intent(context: Context, channel: Channel): Intent =
            Intent(context, PlayerActivity::class.java).apply {
                putExtra(EXTRA_ID, channel.id)
                putExtra(EXTRA_NAME, channel.name)
                putExtra(EXTRA_LOGO, channel.logoUrl)
                putExtra(EXTRA_PAGE_URL, channel.pageUrl)
                putExtra(EXTRA_CATEGORY, channel.categoryId)
            }

        fun readChannel(intent: Intent): Channel? {
            val pageUrl = intent.getStringExtra(EXTRA_PAGE_URL) ?: return null
            val name = intent.getStringExtra(EXTRA_NAME) ?: return null
            return Channel(
                id = intent.getStringExtra(EXTRA_ID)
                    ?: pageUrl.trimEnd('/').substringAfterLast('/'),
                name = name,
                logoUrl = intent.getStringExtra(EXTRA_LOGO),
                pageUrl = pageUrl,
                categoryId = intent.getStringExtra(EXTRA_CATEGORY).orEmpty(),
            )
        }
    }
}
