package com.tvrongo.tv.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.tvrongo.tv.db.ReminderStore

/**
 * Reprogramează amintirile după repornirea televizorului.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }
        runCatching {
            val store = ReminderStore(context)
            store.clearPast(System.currentTimeMillis())
            if (store.all().isNotEmpty()) {
                ReminderManager(context, store).rescheduleAll()
            }
        }
    }
}
