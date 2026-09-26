package com.tvrongo.tv.util

import android.content.Context
import android.util.Log
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Jurnal de erori neașteptate.
 *
 * Dacă aplicația se închide pe neașteptate, motivul e scris într-un fișier și
 * afișat la următoarea deschidere, ca să nu fie nevoie de ADB pe televizor.
 */
object CrashLog {

    private const val FILE_NAME = "crash.log"
    private const val MAX_CHARS = 24_000
    private val format = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT)

    fun install(context: Context) {
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { write(app, thread, error) }
                .onFailure { failure -> Log.e(TAG, "nu pot scrie jurnalul", failure) }
            previous?.uncaughtException(thread, error)
        }
    }

    fun write(context: Context, thread: Thread, error: Throwable) {
        val trace = StringWriter().also { writer ->
            error.printStackTrace(PrintWriter(writer))
        }.toString()
        val entry = buildString {
            append("==== ")
            append(format.format(Date()))
            append(" | thread: ")
            append(thread.name)
            append(" ====\n")
            append(trace.take(MAX_CHARS))
            append("\n")
        }
        val file = File(context.filesDir, FILE_NAME)
        file.appendText(entry)
        Log.e(TAG, entry)
    }

    fun read(context: Context): String {
        val file = File(context.filesDir, FILE_NAME)
        if (!file.exists()) return ""
        val text = runCatching { file.readText() }.getOrNull().orEmpty()
        return if (text.length > MAX_CHARS) text.takeLast(MAX_CHARS) else text
    }

    fun clear(context: Context) {
        runCatching { File(context.filesDir, FILE_NAME).delete() }
    }

    private const val TAG = "tvro-crash"
}
