package com.tvrongo.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request

/**
 * Testează o sursă de stream: face o cerere HTTP și verifică dacă răspunsul
 * arată a playlist HLS/MPD valid (nu o pagină de eroare).
 */
object StreamTester {

    suspend fun test(url: String): TestResult = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", TvroApiClient.USER_AGENT)
                .header("Accept", "*/*")
                .get()
                .build()
            TvroApiClient.client.newCall(req).execute().use { resp ->
                val latency = System.currentTimeMillis() - start
                if (!resp.isSuccessful && resp.code !in 200..299) {
                    return@use TestResult(false, latency, "Serverul a răspuns HTTP ${resp.code}")
                }
                val body = try {
                    resp.peekBody(8192).string()
                } catch (e: Exception) {
                    ""
                }
                val ct = resp.header("Content-Type") ?: ""
                val isPlaylist = body.trimStart().startsWith("#EXTM3U") ||
                        ct.contains("mpegurl") || ct.contains("dash+xml")
                val isErrorPage = body.contains("<html", ignoreCase = true) ||
                        body.contains("<body", ignoreCase = true)
                when {
                    isPlaylist -> {
                        val variant = if (body.contains("#EXT-X-STREAM-INF")) "playlist master" else "playlist HLS"
                        TestResult(true, latency, "OK — $variant (HTTP ${resp.code})")
                    }
                    isErrorPage -> TestResult(false, latency, "Răspunsul este o pagină web, nu un stream")
                    body.isEmpty() && ct.isEmpty() -> TestResult(false, latency, "Răspuns gol de la server")
                    else -> TestResult(
                        true, latency,
                        "Probabil OK — conținut neașteptat (${ct.ifEmpty { "fără tip" }}, HTTP ${resp.code}); încearcă redarea"
                    )
                }
            }
        } catch (e: Exception) {
            val latency = System.currentTimeMillis() - start
            TestResult(false, latency, e.javaClass.simpleName + ": " + (e.message ?: "eroare de rețea"))
        }
    }
}
