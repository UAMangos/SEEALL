package com.invisible.app.data.datastore

import android.content.Context
import androidx.compose.runtime.mutableIntStateOf

/** Как выйти из заставки-эффекта (Вихрь, Радужная волна). Кнопка «Назад» работает при любом режиме. */
object ExitMode {
    const val TAP = 0          // тап по экрану
    const val LONG_PRESS = 1   // удержание пальца ~0,7 с
    const val BUTTON = 2       // только кнопка «Выход» (по умолчанию)
    val labels = listOf("Тап", "Удержание", "Кнопка")
}

/**
 * Настройки заставок: «когда запускать», «сколько показывать» и способ выхода.
 * Хранятся в SharedPreferences (читаются синхронно из MainActivity, где нужны таймеру экрана) и отражаются
 * в Compose-состоянии, поэтому экран настроек и заставки видят изменения сразу.
 */
object ScreensaverSettings {
    private const val PREFS = "screensaver_cfg"
    private const val KEY_START = "start_s"
    private const val KEY_DURATION = "duration_min"
    private const val KEY_EXIT = "exit_mode"

    /** Допустимые значения «Когда запускать»: секунды бездействия на главном экране. */
    val startOptionsS = intArrayOf(30, 60, 120, 300)

    /** Допустимые значения «Сколько показывать»: минуты. */
    val durationOptionsMin = intArrayOf(1, 2, 5, 10, 30)

    const val DEFAULT_START_S = 60
    const val DEFAULT_DURATION_MIN = 5

    val startS = mutableIntStateOf(DEFAULT_START_S)
    val durationMin = mutableIntStateOf(DEFAULT_DURATION_MIN)
    val exitMode = mutableIntStateOf(ExitMode.BUTTON)

    private var loaded = false

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Читает сохранённые значения один раз за запуск; неизвестные значения заменяются на умолчания. */
    fun load(context: Context) {
        if (loaded) return
        loaded = true
        val p = prefs(context)
        val s = p.getInt(KEY_START, DEFAULT_START_S)
        val d = p.getInt(KEY_DURATION, DEFAULT_DURATION_MIN)
        val e = p.getInt(KEY_EXIT, ExitMode.BUTTON)
        startS.intValue = if (s in startOptionsS) s else DEFAULT_START_S
        durationMin.intValue = if (d in durationOptionsMin) d else DEFAULT_DURATION_MIN
        exitMode.intValue = if (e in ExitMode.TAP..ExitMode.BUTTON) e else ExitMode.BUTTON
    }

    fun setStartS(context: Context, value: Int) {
        load(context)
        val v = if (value in startOptionsS) value else DEFAULT_START_S
        startS.intValue = v
        prefs(context).edit().putInt(KEY_START, v).apply()
    }

    fun setDurationMin(context: Context, value: Int) {
        load(context)
        val v = if (value in durationOptionsMin) value else DEFAULT_DURATION_MIN
        durationMin.intValue = v
        prefs(context).edit().putInt(KEY_DURATION, v).apply()
    }

    fun setExitMode(context: Context, value: Int) {
        load(context)
        val v = if (value in ExitMode.TAP..ExitMode.BUTTON) value else ExitMode.BUTTON
        exitMode.intValue = v
        prefs(context).edit().putInt(KEY_EXIT, v).apply()
    }

    fun startMs(): Long = startS.intValue * 1000L

    fun durationMs(): Long = durationMin.intValue * 60_000L
}
