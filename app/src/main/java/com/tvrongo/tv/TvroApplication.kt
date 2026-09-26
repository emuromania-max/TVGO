package com.tvrongo.tv

import android.app.Application
import com.tvrongo.tv.data.AssetsCatalog
import com.tvrongo.tv.data.ChannelRepository
import com.tvrongo.tv.data.StreamResolver
import com.tvrongo.tv.data.TvroApi
import com.tvrongo.tv.data.TvronParser
import com.tvrongo.tv.db.ReminderStore
import com.tvrongo.tv.notify.NotificationHelper
import com.tvrongo.tv.notify.ReminderManager
import com.tvrongo.tv.data.StreamProxy
import com.tvrongo.tv.util.CrashLog
import com.tvrongo.tv.util.Favorites
import com.tvrongo.tv.util.ImageLoader

/**
 * Punctul unic de construcție a dependentelor. Totul este creat leneș și
 * păstrat în memorie: aplicația nu are nevoie de injecție de dependențe.
 */
class TvroApplication : Application() {

    val api: TvroApi by lazy { TvroApi() }
    val parser: TvronParser by lazy { TvronParser() }
    val assets: AssetsCatalog by lazy { AssetsCatalog(this) }
    val repository: ChannelRepository by lazy { ChannelRepository(api, assets, parser) }
    val resolver: StreamResolver by lazy { StreamResolver(api, assets, parser) }
    val reminderStore: ReminderStore by lazy { ReminderStore(this) }
    val reminderManager: ReminderManager by lazy { ReminderManager(this, reminderStore) }
    val favorites: Favorites by lazy { Favorites(this) }
    val notifications: NotificationHelper by lazy { NotificationHelper(this) }
    val images: ImageLoader by lazy { ImageLoader() }

    /** Proxy local pentru fluxuri: păstrează headerele la fiecare cerere. */
    val streamProxy: StreamProxy by lazy { StreamProxy() }

    override fun onCreate() {
        super.onCreate()
        instance = this
        CrashLog.install(this)
        notifications.ensureChannel()
        reminderStore.clearPast(System.currentTimeMillis())
    }

    companion object {
        @Volatile
        private var instance: TvroApplication? = null

        /** Acces rapid la dependențe din activități. */
        fun from(context: android.content.Context): TvroApplication =
            instance ?: (context.applicationContext as? TvroApplication)
            ?: throw IllegalStateException("TvroApplication nu este inițializat")
    }
}
