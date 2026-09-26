package com.tvrongo.tv.ui

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.SurfaceHolder
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.tvrongo.tv.R
import com.tvrongo.tv.data.Channel
import com.tvrongo.tv.data.StreamCandidate
import com.tvrongo.tv.data.StreamProxy
import com.tvrongo.tv.util.Bg

/**
 * Player fullscreen pentru fluxul live al unui canal.
 *
 * - `MediaPlayer` + `SurfaceView` (framework, fără ExoPlayer/Media3)
 * - `MediaSession` ca telecomanda să poată porni/opri redarea
 * - fallback automat: dacă un server nu răspunde, se încearcă următorul
 * - dacă niciun server nu merge, se poate deschide playerul web al site-ului
 */
/** Starea unui server din bara de sub video. */
private enum class ServerState { UNKNOWN, WORKING, FAILED, CURRENT }

class PlayerActivity : Activity(), SurfaceHolder.Callback, MediaPlayer.OnPreparedListener,
    MediaPlayer.OnErrorListener, MediaPlayer.OnInfoListener, MediaPlayer.OnCompletionListener,
    MediaPlayer.OnVideoSizeChangedListener {

    private lateinit var app: com.tvrongo.tv.TvroApplication
    private lateinit var surfaceView: AspectSurfaceView
    private lateinit var controlsView: LinearLayout
    private lateinit var titleView: TextView
    private lateinit var statusView: TextView
    private lateinit var serverView: TextView
    private lateinit var spinner: TextView
    private lateinit var logoView: ImageView

    private var channel: Channel? = null
    private var candidates: List<StreamCandidate> = emptyList()
    private var candidateIndex = 0
    private var player: MediaPlayer? = null
    private var mediaSession: MediaSession? = null
    private var surfaceReady = false
    private var pendingStart = false
    private var destroyed = false

    /** Bara cu serverele disponibile, sub video. */
    private lateinit var serverBar: LinearLayout
    private lateinit var serverButton: TextView
    private lateinit var webButton: TextView

    /** Starea fiecărui server: netestat, funcțional, picat, în redare. */
    private val serverStates = mutableListOf<ServerState>()

    private val hideHandler = Handler(Looper.getMainLooper())

    // ------------------------------------------------------------ ciclu

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = com.tvrongo.tv.TvroApplication.from(this)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val pageUrl = intent.getStringExtra(EXTRA_PAGE_URL).orEmpty()
        val name = intent.getStringExtra(EXTRA_NAME).orEmpty()
        val logo = intent.getStringExtra(EXTRA_LOGO).orEmpty()
        channel = Channel(
            id = pageUrl.trimEnd('/').substringAfterLast('/'),
            name = name,
            logoUrl = logo.takeIf { it.isNotBlank() },
            pageUrl = pageUrl,
            categoryId = "",
        )
        setContentView(buildUi(name, logo))
        setupMediaSession()
        resolveStreams()
    }

    override fun onDestroy() {
        destroyed = true
        hideHandler.removeCallbacksAndMessages(null)
        releasePlayer()
        mediaSession?.release()
        mediaSession = null
        super.onDestroy()
    }

    // --------------------------------------------------------------- UI

    private fun buildUi(name: String, logo: String): View {
        val context = this
        surfaceView = AspectSurfaceView(context).apply {
            holder.addCallback(this@PlayerActivity)
        }

        titleView = TvUi.label(context, name, 22f, Color.WHITE, bold = true)
        serverView = TvUi.label(context, "", 13f, Color.parseColor("#FF9AACBB"))
        statusView = TvUi.label(
            context,
            getString(R.string.resolving_stream),
            16f,
            Color.WHITE,
            bold = true,
        )
        spinner = TvUi.label(context, "…", 34f, Color.parseColor("#FF00E5C7"), bold = true)
        logoView = ImageView(context).apply {
            layoutParams = FrameLayout.LayoutParams(56.dp(), 56.dp())
            if (logo.isNotBlank()) app.images.load(logo, this)
        }

        val topRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(logoView)
            addView(View(context), LinearLayout.LayoutParams(14.dp(), 1))
            addView(
                LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(titleView)
                    addView(serverView)
                },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
            )
            addView(
                TvUi.badge(context, getString(R.string.live_badge), Color.parseColor("#FFE5484D"), Color.WHITE),
            )
        }

        serverButton = TvUi.chip(
            context,
            getString(R.string.change_server),
            Color.parseColor("#CC1C2734"),
            Color.parseColor("#FF00E5C7"),
            Color.parseColor("#FF00201C"),
            R.drawable.ic_refresh,
        ).apply {
            id = ViewIds.playerServerButton
            nextFocusRightId = ViewIds.playerWebButton
            setOnClickListener { switchToNextServer() }
        }
        webButton = TvUi.chip(
            context,
            getString(R.string.open_web_player),
            Color.parseColor("#CC1C2734"),
            Color.parseColor("#FF00E5C7"),
            Color.parseColor("#FF00201C"),
            R.drawable.ic_play,
        ).apply {
            id = ViewIds.playerWebButton
            nextFocusLeftId = ViewIds.playerServerButton
            setOnClickListener { openWebPlayer() }
        }
        val guideButton = TvUi.chip(
            context,
            getString(R.string.guide),
            Color.parseColor("#CC1C2734"),
            Color.parseColor("#FF00E5C7"),
            Color.parseColor("#FF00201C"),
            R.drawable.ic_guide,
        ).apply {
            nextFocusLeftId = ViewIds.playerWebButton
            setOnClickListener { openGuide() }
        }

        val bottomRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(serverButton)
            addView(View(context), LinearLayout.LayoutParams(12.dp(), 1))
            addView(webButton)
            addView(View(context), LinearLayout.LayoutParams(12.dp(), 1))
            addView(guideButton)
        }

        serverBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            id = ViewIds.playerServerBar
            visibility = View.GONE
        }

        controlsView = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#66000000"))
            setPadding(48.dp(), 32.dp(), 48.dp(), 32.dp())
            addView(topRow)
            addView(View(context), LinearLayout.LayoutParams(1, 0, 1f))
            addView(statusView)
            addView(View(context), LinearLayout.LayoutParams(1, 14.dp()))
            addView(serverBar)
            addView(View(context), LinearLayout.LayoutParams(1, 14.dp()))
            addView(bottomRow)
            id = ViewIds.playerControls
            isFocusable = false
        }

        val root = FrameLayout(context).apply {
            setBackgroundColor(Color.BLACK)
            addView(
                surfaceView,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    Gravity.CENTER,
                ),
            )
            addView(
                spinner,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER,
                ),
            )
            addView(
                controlsView,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                ),
            )
        }
        return root
    }

    private fun Int.dp(): Int = TvUi.px(this@PlayerActivity, this)

    private fun showOverlay() {
        controlsView.visibility = View.VISIBLE
        controlsView.animate().cancel()
        controlsView.alpha = 1f
        hideHandler.removeCallbacks(hideOverlay)
        hideHandler.postDelayed(hideOverlay, HIDE_DELAY_MS)
    }

    private val hideOverlay = Runnable {
        if (!destroyed) controlsView.visibility = View.GONE
    }

    private fun setStatus(text: String) {
        statusView.text = text
    }

    // ----------------------------------------------------------- sesiune

    private fun setupMediaSession() {
        mediaSession = MediaSession(this, "TVRONGO").apply {
            setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS or MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS)
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() {
                    player?.start()
                    updatePlaybackState(PlaybackState.STATE_PLAYING)
                }

                override fun onPause() {
                    player?.pause()
                    updatePlaybackState(PlaybackState.STATE_PAUSED)
                }

                override fun onStop() {
                    finish()
                }
            })
            isActive = true
        }
        updatePlaybackState(PlaybackState.STATE_BUFFERING)
    }

    private fun updatePlaybackState(state: Int) {
        val builder = PlaybackState.Builder()
            .setActions(
                PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
                    PlaybackState.ACTION_STOP or PlaybackState.ACTION_PLAY_PAUSE,
            )
            .setState(state, 0L, 1f)
        mediaSession?.setPlaybackState(builder.build())
    }

    // ------------------------------------------------------------ rezolvare

    private fun resolveStreams() {
        val current = channel ?: return
        spinner.visibility = View.VISIBLE
        setStatus(getString(R.string.resolving_stream))
        Bg.compute(
            task = { app.resolver.resolve(current) },
            onResult = { resolution ->
                if (destroyed) return@compute
                candidates = resolution.candidates.map { it.candidate }
                serverView.text = resolution.candidates.firstOrNull()?.label
                    ?: getString(R.string.stream_problem)
                if (candidates.isEmpty()) {
                    spinner.visibility = View.GONE
                    setStatus(getString(R.string.stream_failed_all))
                    showOverlay()
                    return@compute
                }
                candidateIndex = 0
                rebuildServerBar()
                applyProbeResults(resolution)
                startPlayback(candidates[0])
            },
        )
    }

    /**
     * Construiește bara de servere de sub video: câte un buton pentru fiecare
     * server găsit, numerotat 1, 2, 3… Serverele care au răspuns la testare
     * sunt marcate verde, cele care au picat roșu, iar cel care rulează acum
     * este evidențiat.
     */
    private fun rebuildServerBar() {
        serverStates.clear()
        repeat(candidates.size) { serverStates += ServerState.UNKNOWN }
        serverBar.removeAllViews()
        if (candidates.isEmpty()) {
            serverBar.visibility = View.GONE
            return
        }
        serverBar.visibility = View.VISIBLE

        candidates.indices.forEach { index ->
            val chip = serverChip(index)
            chip.nextFocusLeftId = if (index > 0) ViewIds.playerServerBar else View.NO_ID
            chip.nextFocusRightId =
                if (index < candidates.lastIndex) ViewIds.playerServerBar else View.NO_ID
            chip.nextFocusDownId = ViewIds.playerServerButton
            chip.nextFocusUpId = ViewIds.playerServerBar
            chip.setOnClickListener { playServer(index) }
            serverBar.addView(chip)
        }
        serverButton.nextFocusUpId = ViewIds.playerServerBar
        webButton.nextFocusUpId = ViewIds.playerServerBar
        refreshServerBar()
    }

    /** Un buton din bara de servere: numărul + culoarea stării. */
    private fun serverChip(index: Int): TextView {
        val density = resources.displayMetrics.density
        return TextView(this).apply {
            id = ViewIds.playerServerBar
            text = "Server ${index + 1}"
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding((16 * density).toInt(), (9 * density).toInt(), (16 * density).toInt(), (9 * density).toInt())
            isFocusable = true
            isClickable = true
            setOnFocusChangeListener { view, hasFocus -> view.alpha = if (hasFocus) 1f else 0.8f }
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = 8f * density
                setStroke((1.5f * density).toInt(), Color.parseColor("#33404F5A"))
                setColor(Color.parseColor("#CC0D131A"))
            }
        }
    }

    /** Reîmprospătează culorile butoanelor după starea fiecărui server. */
    private fun refreshServerBar() {
        val accent = Color.parseColor("#FF00E5C7")
        val density = resources.displayMetrics.density
        for (index in 0 until serverBar.childCount) {
            val chip = serverBar.getChildAt(index) as? TextView ?: continue
            val state = serverStates.getOrNull(index) ?: ServerState.UNKNOWN
            val isCurrent = index == candidateIndex
            chip.setTextColor(
                when (state) {
                    ServerState.WORKING -> Color.parseColor("#FF3DDC97")
                    ServerState.FAILED -> Color.parseColor("#FFE5484D")
                    ServerState.CURRENT -> accent
                    ServerState.UNKNOWN -> Color.parseColor("#FF7C8B99")
                },
            )
            chip.text = buildString {
                append("Server ")
                append(index + 1)
                when (state) {
                    ServerState.WORKING -> append("  ✓")
                    ServerState.FAILED -> append("  ✕")
                    else -> {}
                }
                if (isCurrent) append("  ▶")
            }
            val background = chip.background as? android.graphics.drawable.GradientDrawable
            background?.setStroke(
                (1.5f * density).toInt(),
                if (isCurrent) accent else Color.parseColor("#33404F5A"),
            )
            background?.setColor(
                if (isCurrent) Color.parseColor("#CC0E3B36") else Color.parseColor("#CC0D131A"),
            )
            chip.alpha = if (isCurrent) 1f else 0.8f
        }
        serverView.text = if (candidates.isNotEmpty()) {
            "Server ${candidateIndex + 1} din ${candidates.size}"
        } else {
            getString(R.string.stream_problem)
        }
    }

    /** Treci direct la serverul [index]. */
    private fun playServer(index: Int) {
        if (index !in candidates.indices) return
        candidateIndex = index
        markCurrentServer()
        startPlayback(candidates[index])
    }

    /** Marchează serverul curent ca fiind cel care rulează. */
    private fun markCurrentServer() {
        for (index in serverStates.indices) {
            if (serverStates[index] == ServerState.CURRENT) serverStates[index] = ServerState.WORKING
        }
        if (candidateIndex in serverStates.indices) {
            serverStates[candidateIndex] = ServerState.CURRENT
        }
        refreshServerBar()
    }

    /**
     * Marchează din start serverele care au răspuns la testarea rapidă, ca
     * utilizatorul să vadă imediat care merită încercate.
     */
    private fun applyProbeResults(resolution: com.tvrongo.tv.data.StreamResolver.Resolution) {
        val okLabels = resolution.log
            .filter { it.contains(": OK (") }
            .map { it.substringBefore(':') }
            .toSet()
        if (okLabels.isEmpty()) return
        candidates.indices.forEach { index ->
            val label = resolution.candidates.getOrNull(index)?.label
            if (label != null && label in okLabels && index in serverStates.indices) {
                serverStates[index] = ServerState.WORKING
            }
        }
        refreshServerBar()
    }

    /** Marchează serverul curest ca funcțional (a pornit redarea). */
    private fun markServerWorking() {
        if (candidateIndex in serverStates.indices) {
            serverStates[candidateIndex] = ServerState.CURRENT
        }
        refreshServerBar()
    }

    /** Marchează serverul curent ca picat și trece la următorul. */
    private fun markServerFailed() {
        if (candidateIndex in serverStates.indices) {
            serverStates[candidateIndex] = ServerState.FAILED
        }
        refreshServerBar()
    }

    /**
     * Adresa pe care o dă lui `MediaPlayer`.
     *
     * Pentru fluxurile HTTP(S) trecem prin proxy-ul local, ca headerele
     * (Referer, User-Agent) să fie trimise la FIECARE cerere — playlist,
     * segmente și reîncărcări live. `MediaPlayer` le trimite doar la prima
     * cerere, iar serverele resping restul. ExoPlayer, folosit de aplicația
     * originală, se comportă deja așa.
     */
    private fun playableUrl(candidate: StreamCandidate): String {
        val url = candidate.url
        if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) return url
        val proxy = app.streamProxy
        val port = proxy.start()
        if (port <= 0) return url
        return proxy.proxyUrl(url, candidate.headers)
    }

    private fun startPlayback(candidate: StreamCandidate) {
        pendingStart = true
        spinner.visibility = View.VISIBLE
        setStatus(getString(R.string.trying_server, candidateIndex + 1, candidates.size))
        showOverlay()
        releasePlayer()
        try {
            player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                        .build(),
                )
                if (surfaceReady) setDisplay(surfaceView.holder)
                setOnPreparedListener(this@PlayerActivity)
                setOnErrorListener(this@PlayerActivity)
                setOnInfoListener(this@PlayerActivity)
                setOnCompletionListener(this@PlayerActivity)
                setOnVideoSizeChangedListener(this@PlayerActivity)
                setDataSource(this@PlayerActivity, android.net.Uri.parse(playableUrl(candidate)), emptyMap())
                prepareAsync()
            }
        } catch (error: Exception) {
            onPlaybackFailure(error.message ?: getString(R.string.stream_problem))
        }
    }

    private fun onPlaybackFailure(reason: String) {
        if (destroyed) return
        markServerFailed()
        val next = candidateIndex + 1
        if (next < candidates.size) {
            candidateIndex = next
            startPlayback(candidates[candidateIndex])
        } else {
            spinner.visibility = View.GONE
            setStatus(getString(R.string.stream_failed_all))
            updatePlaybackState(PlaybackState.STATE_ERROR)
            showOverlay()
            Toast.makeText(this, reason, Toast.LENGTH_LONG).show()
        }
    }

    private fun switchToNextServer() {
        if (candidates.isEmpty()) {
            resolveStreams()
            return
        }
        candidateIndex = (candidateIndex + 1) % candidates.size
        startPlayback(candidates[candidateIndex])
    }

    private fun releasePlayer() {
        player?.let { media ->
            runCatching { media.stop() }
            media.release()
        }
        player = null
        pendingStart = false
    }

    // ------------------------------------------------- MediaPlayer callback

    override fun onPrepared(mp: MediaPlayer) {
        if (destroyed) return
        spinner.visibility = View.GONE
        markServerWorking()
        mp.start()
        pendingStart = false
        updatePlaybackState(PlaybackState.STATE_PLAYING)
        setStatus("")
        showOverlay()
        hideHandler.postDelayed(hideOverlay, HIDE_DELAY_MS)
    }

    override fun onError(mp: MediaPlayer, what: Int, extra: Int): Boolean {
        if (destroyed) return true
        onPlaybackFailure(getString(R.string.stream_problem) + " ($what/$extra)")
        return true
    }

    override fun onInfo(mp: MediaPlayer, what: Int, extra: Int): Boolean {
        when (what) {
            MediaPlayer.MEDIA_INFO_BUFFERING_START -> {
                spinner.visibility = View.VISIBLE
                setStatus(getString(R.string.buffering))
            }

            MediaPlayer.MEDIA_INFO_BUFFERING_END -> {
                spinner.visibility = View.GONE
                setStatus("")
            }

            MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START -> spinner.visibility = View.GONE
        }
        return true
    }

    override fun onCompletion(mp: MediaPlayer) {
        if (destroyed) return
        onPlaybackFailure(getString(R.string.channel_unavailable))
    }

    override fun onVideoSizeChanged(mp: MediaPlayer, width: Int, height: Int) {
        surfaceView.setVideoSize(width, height)
    }

    // ------------------------------------------------------- SurfaceHolder

    override fun surfaceCreated(holder: SurfaceHolder) {
        surfaceReady = true
        player?.setDisplay(holder)
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        surfaceReady = false
    }

    // -------------------------------------------------------------- navigare

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            // Navigare pe bara de servere de sub video.
            if (serverBar.visibility == View.VISIBLE && handleServerBarKey(event)) {
                return true
            }
            when (event.keyCode) {
                KeyEvent.KEYCODE_BACK -> {
                    if (controlsView.visibility == View.VISIBLE && player?.isPlaying == true) {
                        controlsView.visibility = View.GONE
                        return true
                    }
                }

                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                    if (controlsView.visibility != View.VISIBLE) {
                        showOverlay()
                        return true
                    }
                }

                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY,
                KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                    player?.let { media ->
                        if (media.isPlaying) media.pause() else media.start()
                    }
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    /**
     * Stânga/dreapta mută selecția pe bara de servere, OK pornește serverul
     * selectat. Întoarce true dacă evenimentul a fost consumat aici.
     */
    private fun handleServerBarKey(event: KeyEvent): Boolean {
        val focused = currentFocus ?: return false
        if (focused.id != ViewIds.playerServerBar) return false
        val index = serverBar.indexOfChild(focused)
        when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                val next = index + if (event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) 1 else -1
                if (next in 0 until serverBar.childCount) {
                    serverBar.getChildAt(next)?.requestFocus()
                    return true
                }
            }

            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                if (index in candidates.indices) {
                    playServer(index)
                    return true
                }
            }
        }
        return false
    }

    private fun openWebPlayer() {
        val current = channel ?: return
        val intent = Intent(this, WebFallbackActivity::class.java)
        intent.putExtra(WebFallbackActivity.EXTRA_URL, current.pageUrl)
        intent.putExtra(WebFallbackActivity.EXTRA_TITLE, current.name)
        startActivity(intent)
    }

    private fun openGuide() {
        val current = channel ?: return
        val intent = Intent(this, GuideActivity::class.java)
        intent.putExtra(GuideActivity.EXTRA_PAGE_URL, current.pageUrl)
        intent.putExtra(GuideActivity.EXTRA_NAME, current.name)
        intent.putExtra(GuideActivity.EXTRA_LOGO, current.logoUrl.orEmpty())
        startActivity(intent)
    }

    companion object {
        const val EXTRA_PAGE_URL = "page_url"
        const val EXTRA_NAME = "name"
        const val EXTRA_LOGO = "logo"
        private const val HIDE_DELAY_MS = 5_000L
    }
}
