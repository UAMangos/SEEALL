package com.invisible.app.data.datastore

import android.content.Context

/** Описание одной заставки для раздела «Настройки → Заставка». */
data class ScreensaverInfo(
    val id: String,
    val title: String,
    val description: String,
    val enabledByDefault: Boolean
)

/** Перечень заставок приложения. Новая заставка добавляется одной строкой в [all]. */
object Screensavers {
    const val PLASMA = "plasma"
    const val CRACK = "crack"
    const val VORTEX = "vortex"
    const val RAINBOW = "rainbow"
    const val MORPH = "morph"
    const val TORNADO = "tornado"

    val all: List<ScreensaverInfo> = listOf(
        ScreensaverInfo(PLASMA, "1. Плазменный шар", "пульсирующий шар с плазмой и музыкой", true),
        ScreensaverInfo(CRACK, "2. Разбитый экран", "трещины растут, и экран гаснет", false),
        ScreensaverInfo(VORTEX, "3. Неоновый 3D-вихрь", "светящаяся 3D-сфера с глубокими складками", false),
        ScreensaverInfo(RAINBOW, "4. Радужная волна", "переливающаяся неоновая синусоида с шлейфом", false),
        ScreensaverInfo(MORPH, "5. Превращение", "волна сворачивается в кольцо и рождает плазменный шар", false),
        ScreensaverInfo(TORNADO, "6. Шёлковый торнадо", "неоновые ленты скручиваются в спираль и раскрываются", false)
    )

    private const val PREFS = "screensaver"
    private const val KEY_LAST = "last"

    /**
     * Выбирает, какую заставку показать сейчас: следующую после прошлой среди включённых (по кругу в порядке
     * списка). Номер запоминается между запусками приложения. Если ни одна не включена, возвращает null.
     */
    fun pickNext(context: Context, enabled: List<String>): String? {
        val order = all.map { it.id }.filter { it in enabled }
        if (order.isEmpty()) return null
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val last = prefs.getString(KEY_LAST, null)
        val next = order.getOrNull(order.indexOf(last) + 1) ?: order.first()
        prefs.edit().putString(KEY_LAST, next).apply()
        return next
    }
}
