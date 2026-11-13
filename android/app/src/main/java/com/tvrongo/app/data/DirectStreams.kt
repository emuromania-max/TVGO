package com.tvrongo.app.data

import android.content.Context
import org.json.JSONObject

/**
 * Încarcă listele de streamuri incluse în APK (assets).
 *
 * Format acceptat pentru o cheie de canal:
 *  - listă de URL-uri:        "cheie": ["https://..."]
 *  - sau obiecte etichetate:  "cheie": [{"label": "Server 1", "url": "https://..."}]
 */
object DirectStreams {

    /** cheie canal -> surse de bază (din streams.json) */
    fun bundled(context: Context): Map<String, List<StreamSource>> =
        load(context, "streams.json", SourceOrigin.BUNDLED)

    /** cheie canal -> surse candidat (din streams_candidates.json) */
    fun candidates(context: Context): Map<String, List<StreamSource>> =
        load(context, "streams_candidates.json", SourceOrigin.CANDIDATE)

    /** cheie canal -> lista completă de canale din channels_fallback.json */
    fun channels(context: Context): List<Channel> {
        val text = readAsset(context, "channels_fallback.json") ?: return emptyList()
        val arr = org.json.JSONArray(text)
        val out = ArrayList<Channel>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            out.add(
                Channel(
                    n = o.optString("n"),
                    l = o.optString("l"),
                    u = o.optString("u"),
                    c = o.optString("c")
                )
            )
        }
        return out
    }

    private fun load(
        context: Context,
        asset: String,
        origin: SourceOrigin
    ): Map<String, List<StreamSource>> {
        val text = readAsset(context, asset) ?: return emptyMap()
        val obj = JSONObject(text)
        val out = HashMap<String, List<StreamSource>>()
        for (key in obj.keys()) {
            val arr = obj.optJSONArray(key) ?: continue
            val list = ArrayList<StreamSource>(arr.length())
            for (i in 0 until arr.length()) {
                when (val item = arr.get(i)) {
                    is String -> list.add(autoLabel(item, i, origin))
                    is JSONObject -> {
                        val url = item.optString("url").ifEmpty { item.optString("u") }
                        if (url.isNotEmpty()) {
                            val label = item.optString("label").ifEmpty { item.optString("l") }
                            list.add(
                                StreamSource(
                                    label = label.ifEmpty { autoName(url, i, origin) },
                                    url = url,
                                    origin = origin
                                )
                            )
                        }
                    }
                }
            }
            out[key] = list
        }
        return out
    }

    private fun autoLabel(url: String, index: Int, origin: SourceOrigin): StreamSource =
        StreamSource(autoName(url, index, origin), url, origin)

    fun autoName(url: String, index: Int, origin: SourceOrigin): String {
        val host = try {
            java.net.URI(url).host ?: url
        } catch (e: Exception) {
            url
        }
        val kind = when (origin) {
            SourceOrigin.CANDIDATE -> "Candidat"
            SourceOrigin.EXTRACTED -> "Extras"
            SourceOrigin.USER -> "Sursa"
            SourceOrigin.BUNDLED -> "Sursa"
        }
        return "$kind ${index + 1} · $host"
    }

    private fun readAsset(context: Context, name: String): String? = try {
        context.assets.open(name).bufferedReader().use { it.readText() }
    } catch (e: Exception) {
        null
    }
}
