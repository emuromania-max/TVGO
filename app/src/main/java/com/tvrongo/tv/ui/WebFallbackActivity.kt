package com.tvrongo.tv.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.appcompat.app.AppCompatActivity
import com.tvrongo.tv.data.TvroApi
import com.tvrongo.tv.databinding.ActivityWebBinding

/**
 * Varianta de rezervă: deschide playerul web al site-ului.
 *
 * Se folosește când niciun server de flux nu mai răspunde, ca să poată vedea
 * canalul oricum. Telecomanda funcționează: Înapoi iese din ecran.
 */
class WebFallbackActivity : AppCompatActivity() {

    private lateinit var binding: ActivityWebBinding

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityWebBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val channel = PlayerActivity.readChannel(intent)

        binding.webView.apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    binding.webProgress.visibility =
                        if (newProgress >= 100) View.GONE else View.VISIBLE
                }
            }
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    binding.webProgress.visibility = View.GONE
                }
            }
        }

        binding.webView.loadUrl(channel?.pageUrl ?: TvroApi.BASE_URL)
        binding.webView.requestFocus()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK && binding.webView.canGoBack()) {
            binding.webView.goBack()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onDestroy() {
        binding.webView.destroy()
        super.onDestroy()
    }

    companion object {
        fun intent(context: Context, channel: com.tvrongo.tv.data.Channel): Intent =
            PlayerActivity.intent(context, channel)
                .setClass(context, WebFallbackActivity::class.java)
    }
}
