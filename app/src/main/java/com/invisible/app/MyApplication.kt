package com.invisible.app

import android.app.Application

class MyApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashReport.install(this)
        // удаляем языковые модели убранного раздела «Песня»
        kotlin.concurrent.thread { java.io.File(filesDir, "vosk").deleteRecursively() }
    }
}
