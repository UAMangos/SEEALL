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
    const val WAVE = "wave"
    const val TORNADO = "tornado"
    const val DUST = "dust"
    const val AURORA = "aurora"

    val all: List<ScreensaverInfo> = listOf(
        ScreensaverInfo(PLASMA, "1. Плазменный шар", "пульсирующий шар с плазмой и музыкой", true),
        ScreensaverInfo(CRACK, "2. Разбитый экран", "трещины растут, и экран гаснет", false),
        ScreensaverInfo(VORTEX, "3. Неоновый 3D-вихрь", "светящаяся 3D-сфера с глубокими складками", false),
        ScreensaverInfo(WAVE, "4. Шёлковая волна", "неоновые ленты в такт музыке", false),
        ScreensaverInfo(TORNADO, "5. Торнадо", "вращающаяся шёлковая вуаль", false),
        ScreensaverInfo(DUST, "6. Звёздная пыль", "волна из мерцающих искр", false),
        ScreensaverInfo(AURORA, "7. Северное сияние", "колышущиеся занавеси света", false)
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
