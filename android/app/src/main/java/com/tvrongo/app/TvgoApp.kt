package com.tvrongo.app

import android.app.Application
import com.tvrongo.app.notify.NotificationHelper

class TvgoApp : Application() {
    override fun onCreate() {
        super.onCreate()
        NotificationHelper.createChannel(this)
    }
}
