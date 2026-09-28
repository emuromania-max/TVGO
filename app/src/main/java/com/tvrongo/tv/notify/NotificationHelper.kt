package com.tvrongo.tv.notify

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.tvrongo.tv.ui.MainActivity
import com.tvrongo.tv.util.Strings

/**
 * Notificările pentru amintirile din grilă.
 *
 * Scris doar cu API-ul framework (fără AndroidX): canalul de notificări
 * este creat pe API 26+, iar pe versiuni mai vechi se folosește builder-ul clasic.
 */
class NotificationHelper(context: Context) {

    private val appContext = context.applicationContext

    fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        // getSystemService(Class) cere Android 6; varianta cu nume de serviciu
        // merge de la Android 1 și e echivalentă.
        val manager = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (manager.getNotificationChannel(CHANNEL_REMINDERS) != null) return
        val channel = NotificationChannel(
            CHANNEL_REMINDERS,
            Strings.NOTIFICATION_CHANNEL_REMINDERS,
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = Strings.NOTIFICATION_CHANNEL_DESCRIPTION
            enableVibration(true)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        manager.createNotificationChannel(channel)
    }

    fun postReminder(notificationId: Int, channelName: String, programTitle: String) {
        ensureChannel()
        val intent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentIntent = PendingIntent.getActivity(
            appContext,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(appContext, CHANNEL_REMINDERS)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(appContext)
        }
        val notification = builder
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(Strings.notificationProgramStarting(programTitle))
            .setContentText(channelName)
            .setCategory(Notification.CATEGORY_REMINDER)
            .setPriority(Notification.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .build()
        val manager = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        manager.notify(notificationId, notification)
    }

    companion object {
        const val CHANNEL_REMINDERS = "program_reminders"
    }
}
