package com.tvrongo.tv.util

import android.os.Handler
import android.os.Looper
import java.util.concurrent.Executors

/**
 * Mic înlocuitor pentru corutine: un pool de thread-uri pentru rețea și
 * revenirea pe thread-ul principal pentru interfață.
 */
object Bg {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newFixedThreadPool(4)

    /** Rulează [task] pe thread-ul principal (interfață). */
    fun main(task: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) task() else mainHandler.post { task() }
    }

    /** Rulează [task] pe un thread de fundal. */
    fun io(task: () -> Unit) {
        executor.execute(task)
    }

    /**
     * Rulează [task] pe un thread de fundal și livrează rezultatul
     * pe thread-ul principal prin [onResult]. Dacă [task] aruncă o excepție,
     * este raportată prin [onError], ca interfața să nu rămână blocată.
     */
    fun <T> compute(
        task: () -> T,
        onResult: (T) -> Unit,
        onError: (Throwable) -> Unit = {},
    ) {
        executor.execute {
            val result = runCatching { task() }
            mainHandler.post { result.fold(onResult, onError) }
        }
    }
}
