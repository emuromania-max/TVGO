package com.tvrongo.tv.util

import android.os.Handler
import android.os.Looper
import android.util.Log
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
        if (Looper.myLooper() == Looper.getMainLooper()) {
            guard("principal") { task() }
        } else {
            mainHandler.post { guard("principal") { task() } }
        }
    }

    /**
     * Rulează [task] pe un thread de fundal.
     *
     * Excepțiile sunt prinse și scrise în jurnal: o excepție neprinsă pe un
     * thread din pool ar închide tot procesul aplicației.
     */
    fun io(task: () -> Unit) {
        executor.execute { guard("fundal") { task() } }
    }

    private const val TAG = "tvro-bg"

    private inline fun guard(where: String, task: () -> Unit) {
        runCatching { task() }.onFailure { error ->
            Log.e(TAG, "eroare pe thread $where", error)
        }
    }

    /**
     * Rulează [task] pe un thread de fundal și livrează rezultatul
     * pe thread-ul principal prin [onResult]. Dacă [task] aruncă o excepție,
     * este raportată prin [onError], ca interfața să nu rămână blocată.
     */
    fun <T> compute(
        task: () -> T,
        onResult: (T) -> Unit,
        onError: (Throwable) -> Unit = { error -> Log.e(TAG, "eroare la calcul în fundal", error) },
    ) {
        executor.execute {
            val result = runCatching { task() }
            mainHandler.post {
                result.fold(
                    { value -> guard("principal") { onResult(value) } },
                    { error -> guard("principal") { onError(error) } },
                )
            }
        }
    }
}
