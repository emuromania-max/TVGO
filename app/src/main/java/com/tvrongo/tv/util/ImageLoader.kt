package com.tvrongo.tv.util

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.widget.ImageView
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Încărcător de imagini minimal (în locul Coil/Picasso): cache în memorie,
 * descărcare pe thread de fundal, decodare la dimensiunea cerută.
 */
class ImageLoader(private val maxSizePx: Int = 192) {

    private val cache = object : LruCache<String, Bitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    private val main = Handler(Looper.getMainLooper())
    private val pending = HashMap<String, MutableList<ImageView>>()

    /** Pune imaginea în [view]; păstrează un placeholder până la descărcare. */
    fun load(url: String?, view: ImageView) {
        if (url.isNullOrBlank()) {
            view.setImageDrawable(null)
            return
        }
        val tag = url
        view.setTag(R_ID_LOADER, tag)
        val cached = cache.get(url)
        if (cached != null) {
            view.setImageBitmap(cached)
            return
        }
        view.setImageDrawable(null)
        synchronized(pending) {
            val list = pending.getOrPut(url) { mutableListOf() }
            if (list.isNotEmpty()) {
                list.add(view)
                return
            }
            list.add(view)
        }
        Bg.io {
            val bitmap = runCatching { download(url) }.getOrNull()
            main.post {
                synchronized(pending) {
                    pending.remove(url)?.forEach { target ->
                        if (target.getTag(R_ID_LOADER) == tag) {
                            if (bitmap != null) {
                                cache.put(url, bitmap)
                                target.setImageBitmap(bitmap)
                            } else {
                                target.setImageDrawable(null)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun download(url: String): Bitmap? {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8_000
                readTimeout = 8_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 12; Android TV)")
            }
            if (connection.responseCode !in 200..299) return null
            decodeScaled(connection.inputStream)
        } catch (_: Exception) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    /** Decodează redusând dimensiunea, ca să nu consumăm memorie inutil. */
    private fun decodeScaled(stream: InputStream): Bitmap? {
        val bytes = runCatching { stream.use { it.readBytes() } }.getOrNull() ?: return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxSizePx * 2) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }

    private companion object {
        /** Id unic, generat o singură dată, folosit ca tag pe ImageView. */
        val R_ID_LOADER: Int = android.view.View.generateViewId()
    }
}
