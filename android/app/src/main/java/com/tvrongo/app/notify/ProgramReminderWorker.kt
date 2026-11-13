package com.tvrongo.app.notify

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.tvrongo.app.data.AppDatabase

/** Rulează la momentul unui reminder și afișează notificarea. */
class ProgramReminderWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val id = inputData.getLong(KEY_REMINDER_ID, -1L)
        if (id < 0) return Result.failure()
        val dao = AppDatabase.get(applicationContext).reminderDao()
        val reminder = dao.byId(id) ?: return Result.success()
        NotificationHelper.showReminder(
            context = applicationContext,
            notificationId = NotificationHelper.NOTIFY_ID_BASE + (id % 1000).toInt(),
            channelName = reminder.channelName,
            programTitle = reminder.programTitle,
            channelKey = reminder.channelKey
        )
        return Result.success()
    }

    companion object {
        const val KEY_REMINDER_ID = "reminder_id"
    }
}
