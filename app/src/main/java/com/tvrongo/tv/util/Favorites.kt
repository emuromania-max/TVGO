package com.tvrongo.tv.util

import android.content.Context

/**
 * Canalele marcate ca favorite, păstrate în SharedPreferences
 * (o simplă listă de chei, fără bază de date).
 */
class Favorites(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("tvro_favorites", Context.MODE_PRIVATE)

    fun all(): Set<String> =
        prefs.getStringSet(KEY, emptySet())?.toSet() ?: emptySet()

    fun isFavorite(channelKey: String): Boolean = all().contains(channelKey)

    fun toggle(channelKey: String): Boolean {
        val current = all().toMutableSet()
        val added = !current.remove(channelKey)
        if (added) current.add(channelKey)
        prefs.edit().putStringSet(KEY, current).apply()
        return added
    }

    fun setFavorite(channelKey: String, favorite: Boolean) {
        val current = all().toMutableSet()
        if (favorite) current.add(channelKey) else current.remove(channelKey)
        prefs.edit().putStringSet(KEY, current).apply()
    }

    private companion object {
        const val KEY = "keys"
    }
}
