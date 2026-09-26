package com.tvrongo.tv

import android.app.Application
import android.content.Context
import com.tvrongo.tv.data.AssetsCatalog
import com.tvrongo.tv.data.ChannelRepository
import com.tvrongo.tv.data.StreamResolver
import com.tvrongo.tv.data.TvroApi
import com.tvrongo.tv.data.TvronParser
import com.tvrongo.tv.notify.NotificationHelper
import com.tvrongo.tv.notify.ReminderManager

/**
 * Punct de intrață al aplicației. Creează canalul de notificări pentru amintiri
 * și inițializează dependențele (un simplu service locator, fără DI extern).
 */
class TvroApplication : Application() {

    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
        NotificationHelper.ensureChannel(this)
    }
}

/** Dependente partajate, create leneș (lazy). */
class AppGraph(context: Context) {
    private val appContext: Context = context.applicationContext

    val assets: AssetsCatalog by lazy { AssetsCatalog(appContext) }
    val api: TvroApi by lazy { TvroApi() }
    val parser: TvronParser by lazy { TvronParser() }
    val resolver: StreamResolver by lazy { StreamResolver(api, assets) }
    val repository: ChannelRepository by lazy { ChannelRepository(api, assets, parser) }
    val reminderManager: ReminderManager by lazy { ReminderManager(appContext) }
}

/** Acces rapid la graf, din Activități. */
val Context.appGraph: AppGraph
    get() = (applicationContext as TvroApplication).graph
