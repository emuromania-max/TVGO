package com.tvrongo.tv.notify

import android.content.Context
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.tvrongo.tv.db.AppDatabase
import com.tvrongo.tv.db.ReminderEntity
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.Flow

/**
 * Gestionează amintirile: le păstrează în Room și programează notificările
 * cu WorkManager (supraviețuiesc repornirilor telefonului/TV).
 */
class ReminderManager(context: Context) {

    private val appContext: Context = context.applicationContext
    private val dao = AppDatabase.get(appContext).reminderDao()

    /** Toate amintirile active, sortate cronologic. */
    val reminders: Flow<List<ReminderEntity>> = dao.observeAll()

    /** Adaugă sau elimină o amintire. Întoarce `true` dacă a fost adăugată. */
    suspend fun toggle(reminder: ReminderEntity): Boolean {
        return if (dao.findById(reminder.id) == null) {
            dao.insert(reminder)
            enqueue(reminder)
            true
        } else {
            cancel(reminder.id)
            false
        }
    }

    /** Verifică dacă o amintire există deja. */
    suspend fun isScheduled(id: String): Boolean = dao.findById(id) != null

    suspend fun cancel(id: String) {
        dao.deleteById(id)
        WorkManager.getInstance(appContext).cancelUniqueWork(uniqueWorkName(id))
    }

    /** Șterge amintirile din trecut și reprogramează-le pe cele rămase. */
    suspend fun cleanup() {
        val cutoff = System.currentTimeMillis() - DAY_MILLIS
        dao.deleteOlderThan(cutoff)
        dao.all().forEach { enqueue(it) }
    }

    private fun enqueue(reminder: ReminderEntity) {
        val delay = (reminder.startTimeMillis - System.currentTimeMillis()).coerceAtLeast(0L)
        val request = OneTimeWorkRequestBuilder<ReminderWorker>()
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .addTag(TAG)
            .setInputData(
                workDataOf(
                    ReminderWorker.KEY_CHANNEL_NAME to reminder.channelName,
                    ReminderWorker.KEY_PROGRAM_TITLE to reminder.programTitle,
                    ReminderWorker.KEY_NOTIFICATION_ID to reminder.id.hashCode(),
                ),
            )
            .build()

        WorkManager.getInstance(appContext).enqueueUniqueWork(
            uniqueWorkName(reminder.id),
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    private fun uniqueWorkName(id: String): String =
        "reminder_" + id.replace(NON_WORK_NAME_CHARS, "_").takeLast(100)

    companion object {
        const val TAG = "tvro-reminder"
        private const val DAY_MILLIS = 24L * 60L * 60L * 1000L
        private val NON_WORK_NAME_CHARS = Regex("[^A-Za-z0-9_]")
    }
}
