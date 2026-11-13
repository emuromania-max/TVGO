package com.tvrongo.tv.db

import android.content.Context
import org.json.JSONObject

/**
 * O amintire programată pentru o emisiune din grilă.
 */
data class Reminder(
    val channelKey: String,
    val channelName: String,
    val programTitle: String,
    val startMillis: Long,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("channelKey", channelKey)
        put("channelName", channelName)
        put("programTitle", programTitle)
        put("startMillis", startMillis)
    }

    companion object {
        fun fromJson(json: JSONObject): Reminder? {
            val key = json.optString("channelKey").takeIf { it.isNotBlank() } ?: return null
            val title = json.optString("programTitle").takeIf { it.isNotBlank() } ?: return null
            val start = json.optLong("startMillis", 0L)
            if (start <= 0L) return null
            return Reminder(
                channelKey = key,
                channelName = json.optString("channelName").ifBlank { key },
                programTitle = title,
                startMillis = start,
            )
        }
    }
}

/**
 * Depozitul amintirilor: SharedPreferences + JSON, fără bază de date externă.
 *
 * Cheia unei amintiri este `channelKey|programTitle`, deci aceeași emisiune
 * poate fi programată o singură dată.
 */
class ReminderStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("tvro_reminders", Context.MODE_PRIVATE)

    fun all(): List<Reminder> {
        val raw = prefs.getString(KEY_REMINDERS, null) ?: return emptyList()
        return runCatching {
            val array = org.json.JSONArray(raw)
            (0 until array.length()).mapNotNull { Reminder.fromJson(array.optJSONObject(it)) }
        }.getOrDefault(emptyList())
    }

    fun forChannel(channelKey: String): List<Reminder> = all().filter { it.channelKey == channelKey }

    fun find(channelKey: String, programTitle: String): Reminder? =
        all().firstOrNull { it.channelKey == channelKey && it.programTitle == programTitle }

    fun save(reminder: Reminder) {
        val list = all().toMutableList()
        list.removeAll { it.channelKey == reminder.channelKey && it.programTitle == reminder.programTitle }
        list.add(reminder)
        persist(list)
    }

    fun remove(channelKey: String, programTitle: String) {
        val list = all().toMutableList()
        list.removeAll { it.channelKey == channelKey && it.programTitle == programTitle }
        persist(list)
    }

    fun clearPast(nowMillis: Long) {
        val list = all().toMutableList()
        val removed = list.removeAll { it.startMillis <= nowMillis }
        if (removed) persist(list)
    }

    private fun persist(list: List<Reminder>) {
        val array = org.json.JSONArray()
        list.forEach { array.put(it.toJson()) }
        prefs.edit().putString(KEY_REMINDERS, array.toString()).apply()
    }

    private companion object {
        const val KEY_REMINDERS = "reminders"
    }
}
