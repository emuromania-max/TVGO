package com.tvrongo.app.notify

import android.content.Context
import androidx.work.Data
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.tvrongo.app.data.AppDatabase
import com.tvrongo.app.data.ReminderEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Gestionează reminderele: salvează în baza de date și programează notificarea. */
object ReminderManager {

    private const val LEAD_MS = 5 * 60 * 1000L // notificăm cu 5 minute înainte

    /** Salvează reminderul și programează notificarea. Returnează true dacă s-a salvat. */
    suspend fun schedule(
        context: Context,
        channelKey: String,
        channelName: String,
        programTitle: String,
        startEpoch: Long
    ): Long = withContext(Dispatchers.IO) {
        val dao = AppDatabase.get(context).reminderDao()
        dao.pruneOld(System.currentTimeMillis() - 24 * 3600 * 1000)
        val id = dao.insert(
            ReminderEntity(
                channelKey = channelKey,
                channelName = channelName,
                programTitle = programTitle,
                startEpoch = startEpoch
            )
        )
        val notifyAt = (startEpoch - LEAD_MS).coerceAtLeast(System.currentTimeMillis() + 10_000)
        val delay = notifyAt - System.currentTimeMillis()
        val request = OneTimeWorkRequestBuilder<ProgramReminderWorker>()
            .setInitialDelay(delay, java.util.concurrent.TimeUnit.MILLISECONDS)
            .setInputData(
                Data.Builder()
                    .putLong(ProgramReminderWorker.KEY_REMINDER_ID, id)
                    .build()
            )
            .addTag("reminder-$id")
            .build()
        WorkManager.getInstance(context).enqueue(request)
        id
    }

    suspend fun cancel(context: Context, reminderId: Long) = withContext(Dispatchers.IO) {
        AppDatabase.get(context).reminderDao().deleteById(reminderId)
        WorkManager.getInstance(context).cancelAllWorkByTag("reminder-$reminderId")
    }

    suspend fun isScheduled(context: Context, channelKey: String, programTitle: String, startEpoch: Long): Boolean =
        withContext(Dispatchers.IO) {
            AppDatabase.get(context).reminderDao()
                .between(startEpoch - 60_000, startEpoch + 60_000)
                .any { it.channelKey == channelKey && it.programTitle == programTitle }
        }
}
