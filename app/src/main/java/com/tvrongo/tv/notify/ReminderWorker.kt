package com.tvrongo.tv.notify

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

/** Pornește notificarea când începe emisiunea amintită. */
class ReminderWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val channelName = inputData.getString(KEY_CHANNEL_NAME) ?: return Result.success()
        val programTitle = inputData.getString(KEY_PROGRAM_TITLE) ?: return Result.success()
        val notificationId = inputData.getInt(KEY_NOTIFICATION_ID, programTitle.hashCode())

        NotificationHelper.showProgramStarting(
            context = applicationContext,
            channelName = channelName,
            programTitle = programTitle,
            notificationId = notificationId,
        )
        return Result.success()
    }

    companion object {
        const val KEY_CHANNEL_NAME = "channel_name"
        const val KEY_PROGRAM_TITLE = "program_title"
        const val KEY_NOTIFICATION_ID = "notification_id"
    }
}
