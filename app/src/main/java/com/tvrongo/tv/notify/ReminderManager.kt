package com.tvrongo.tv.notify

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.tvrongo.tv.db.Reminder
import com.tvrongo.tv.db.ReminderStore

/**
 * Programează amintirile folosind `AlarmManager` (în locul WorkManager).
 *
 * Dacă aplicația are voie să programeze alarme exacte (API 31+), folosim
 * `setExactAndAllowWhileIdle`; altfel ne mulțumim cu o fereastră de un minut,
 * suficient pentru o amintire de program TV.
 */
class ReminderManager(
    private val context: Context,
    private val store: ReminderStore,
) {

    private val alarmManager: AlarmManager? =
        context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager

    /** Cât de devreme înainte de emisiune dăm notificarea. */
    fun schedule(reminder: Reminder): Long {
        val triggerAt = reminder.startMillis - LEAD_MS
        store.save(reminder)
        alarmManager?.let { manager ->
            val intent = intentFor(reminder)
            val pending = PendingIntent.getBroadcast(
                context,
                requestCode(reminder),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val canBeExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                manager.canScheduleExactAlarms()
            if (canBeExact && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
            } else {
                manager.setWindow(
                    AlarmManager.RTC_WAKEUP,
                    triggerAt,
                    WINDOW_MS,
                    pending,
                )
            }
        }
        return triggerAt
    }

    fun cancel(reminder: Reminder) {
        store.remove(reminder.channelKey, reminder.programTitle)
        val pending = PendingIntent.getBroadcast(
            context,
            requestCode(reminder),
            intentFor(reminder),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        alarmManager?.cancel(pending)
        pending.cancel()
    }

    /** Reprogramează toate amintirile active (după repornirea dispozitivului). */
    fun rescheduleAll(nowMillis: Long = System.currentTimeMillis()) {
        store.clearPast(nowMillis)
        store.all().forEach { reminder ->
            val triggerAt = reminder.startMillis - LEAD_MS
            val pending = PendingIntent.getBroadcast(
                context,
                requestCode(reminder),
                intentFor(reminder),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val manager = alarmManager ?: return@forEach
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
            } else {
                manager.setWindow(AlarmManager.RTC_WAKEUP, triggerAt, WINDOW_MS, pending)
            }
        }
    }

    private fun intentFor(reminder: Reminder): Intent =
        Intent(context, ReminderReceiver::class.java).apply {
            action = ACTION_REMINDER
            putExtra(EXTRA_CHANNEL_NAME, reminder.channelName)
            putExtra(EXTRA_PROGRAM, reminder.programTitle)
            putExtra(EXTRA_CHANNEL_KEY, reminder.channelKey)
        }

    private fun requestCode(reminder: Reminder): Int =
        (reminder.channelKey + "|" + reminder.programTitle).hashCode()

    companion object {
        const val ACTION_REMINDER = "com.tvrongo.tv.action.REMINDER"
        const val EXTRA_CHANNEL_NAME = "channel_name"
        const val EXTRA_PROGRAM = "program"
        const val EXTRA_CHANNEL_KEY = "channel_key"
        const val TAG = "tvro-reminder"

        /** 5 minute înainte de începerea emisiunii. */
        const val LEAD_MS = 5 * 60 * 1000L
        private const val WINDOW_MS = 60 * 1000L
    }
}
