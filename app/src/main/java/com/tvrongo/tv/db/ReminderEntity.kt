package com.tvrongo.tv.db

import androidx.room.Entity
import androidx.room.PrimaryKey

/** O amintire programată pentru începutul unei emisiuni. */
@Entity(tableName = "reminders")
data class ReminderEntity(
    @PrimaryKey val id: String,
    val channelKey: String,
    val channelName: String,
    val channelPageUrl: String,
    val logoUrl: String?,
    val programTitle: String,
    val startTimeMillis: Long,
) {
    companion object {
        fun idFor(channelKey: String, startTimeMillis: Long): String = "$channelKey#$startTimeMillis"
    }
}
