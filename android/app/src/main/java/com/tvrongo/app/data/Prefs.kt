package com.tvrongo.app.data

import android.content.Context
import android.content.SharedPreferences

/** Preferințe simple: sursa aleasă ultima oară per canal, URL bază tvron.me. */
class Prefs(context: Context) {

    private val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences("tvgo", Context.MODE_PRIVATE)

    fun getLastSourceUrl(channelKey: String): String? =
        sp.getString("last_src:$channelKey", null)

    fun setLastSourceUrl(channelKey: String, url: String) {
        sp.edit().putString("last_src:$channelKey", url).apply()
    }

    var baseUrl: String
        get() = sp.getString("base_url", "https://tvron.me") ?: "https://tvron.me"
        set(value) = sp.edit().putString("base_url", value.trim().trimEnd('/')).apply()

    companion object {
        @Volatile
        private var instance: Prefs? = null

        fun get(context: Context): Prefs =
            instance ?: synchronized(this) {
                instance ?: Prefs(context).also { instance = it }
            }
    }
}
