package com.invisible.app

import android.app.Application

class MyApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashReport.install(this)
    }
}
