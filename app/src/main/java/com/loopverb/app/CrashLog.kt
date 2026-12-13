package com.loopverb.app

import android.app.Application
import android.content.Context
import android.os.Build
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Saves crashes to a local file (nothing is sent anywhere); Settings → Export crash log copies it to Downloads. */
object CrashLog {
    fun file(c: Context) = File(c.filesDir, "crash.log")

    fun install(app: Application) {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            runCatching {
                val f = file(app)
                // Keep the newest ~64 KB.
                val old = if (f.exists()) f.readText().takeLast(64_000) else ""
                val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).format(Date())
                f.writeText(old + "\n=== $stamp · Android ${Build.VERSION.RELEASE} · ${Build.MODEL} · thread ${thread.name}\n" + e.stackTraceToString())
            }
            previous?.uncaughtException(thread, e)
        }
    }
}

class LoopverbApp : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
        CoverProvider.authority = "$packageName.covers"
    }
}
