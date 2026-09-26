package com.tvrongo.tv.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.tvrongo.tv.db.ReminderStore

/**
 * Primește alarma programată și afișează notificarea „Începe acum: …”.
 */
class ReminderReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ReminderManager.ACTION_REMINDER) return
        val channelName = intent.getStringExtra(ReminderManager.EXTRA_CHANNEL_NAME).orEmpty()
        val program = intent.getStringExtra(ReminderManager.EXTRA_PROGRAM).orEmpty()
        val channelKey = intent.getStringExtra(ReminderManager.EXTRA_CHANNEL_KEY).orEmpty()
        if (program.isBlank()) return

        // Amintirea s-a declanșat: o scoatem din depozit.
        if (channelKey.isNotBlank()) {
            ReminderStore(context).remove(channelKey, program)
        }

        runCatching {
            NotificationHelper(context).postReminder(
                notificationId = program.hashCode(),
                channelName = channelName.ifBlank { "TVRON GO TV" },
                programTitle = program,
            )
        }.onFailure { error ->
            Log.w(ReminderManager.TAG, "Notificare eșuată: ${error.message}")
        }
    }
}
