package com.tvrongo.tv.ui

import android.app.Activity
import android.graphics.Bitmap
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.tvrongo.tv.util.Strings

/**
 * Varianta de rezervă: playerul web al site-ului, încărcat într-un WebView.
 *
 * Se folosește când niciunul dintre serverele descoperite nu răspunde.
 * Navigarea se face cu D-pad, iar butonul BACK închide pagina.
 */
class WebFallbackActivity : Activity() {

    private lateinit var webView: WebView
    private lateinit var statusView: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val url = intent.getStringExtra(EXTRA_URL).orEmpty()
        val title = intent.getStringExtra(EXTRA_TITLE).orEmpty()

        statusView = TextView(this).apply {
            text = Strings.LOADING
            textSize = 15f
            setTextColor(0xFF9AACBB.toInt())
            setPadding(24, 24, 24, 24)
        }

        webView = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.cacheMode = WebSettings.LOAD_DEFAULT
            settings.userAgentString = com.tvrongo.tv.data.TvroApi.USER_AGENT
            setBackgroundColor(0xFF070B10.toInt())
            webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    statusView.text = Strings.LOADING
                    statusView.visibility = View.VISIBLE
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    statusView.visibility = View.GONE
                }

                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?,
                ): Boolean {
                    val target = request?.url?.toString().orEmpty()
                    if (target.startsWith("http://", true) || target.startsWith("https://", true)) {
                        return false // Încărcăm în WebView, nu deschidem NICIODATĂ browser extern
                    }
                    return true // Blocăm scheme externe (intent://, market://, etc.)
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    if (newProgress >= 100) {
                        statusView.visibility = View.GONE
                    } else {
                        statusView.text = "${Strings.LOADING} $newProgress%"
                    }
                }
            }
            loadUrl(url)
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF070B10.toInt())
            addView(
                TextView(this@WebFallbackActivity).apply {
                    text = title.ifBlank { Strings.OPEN_WEB_PLAYER }
                    textSize = 20f
                    setTextColor(0xFFF3F7FA.toInt())
                    setPadding(24, 20, 24, 12)
                },
            )
            addView(
                statusView,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
            addView(
                webView,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    0,
                    1f,
                ),
            )
        }
        setContentView(
            FrameLayout(this).apply {
                addView(
                    root,
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    ),
                )
            },
        )
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (webView.canGoBack()) {
                webView.goBack()
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onDestroy() {
        webView.destroy()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_URL = "url"
        const val EXTRA_TITLE = "title"
    }
}
