package com.mawlida.plus

import android.app.Application

/** Starts before any screen, so even a crash during start-up leaves a readable reason for the next launch. */
class GpApp : Application() {
    override fun onCreate() {
        super.onCreate()
        val prefs = getSharedPreferences("gp_crash", MODE_PRIVATE)
        val old = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try { prefs.edit().putString("trace", android.util.Log.getStackTraceString(e).take(6000)).commit() } catch (x: Throwable) { }
            old?.uncaughtException(t, e)
        }
    }
}
