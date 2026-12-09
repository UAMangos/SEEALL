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
    const val CUBES = "cubes"
    const val CRACK = "crack"
    const val VORTEX = "vortex"
    const val WAVEGRID = "wavegrid"
    const val XMB_WAVES = "xmb_waves"
    const val RIBBONS = "ribbons"
    const val AURORA = "aurora"
    const val TUNNEL = "tunnel"
    const val METABALLS = "metaballs"

    val all: List<ScreensaverInfo> = listOf(
        ScreensaverInfo(PLASMA, "1. Плазменный шар", "пульсирующий шар с плазмой и музыкой", true),
        ScreensaverInfo(CUBES, "2. Неоновые кубики", "объёмные светящиеся кубики из неон-обсидиана", false),
        ScreensaverInfo(CRACK, "3. Разбитый экран", "трещины растут, и экран гаснет", false),
        ScreensaverInfo(VORTEX, "4. Неоновый 3D-вихрь", "светящаяся 3D-сфера с глубокими складками", false),
        ScreensaverInfo(WAVEGRID, "5. Волновая сетка", "светящиеся точки на наклонной плоскости", false),
        ScreensaverInfo(XMB_WAVES, "6. Шёлковые волны XMB", "многослойные неоновые ленты с парящими искрами (PS3/PSP)", false),
        ScreensaverInfo(RIBBONS, "7. Неоновые ленты", "объёмные светящиеся 3D-ленты (Windows Ribbons/Mystify)", false),
        ScreensaverInfo(AURORA, "8. Северное сияние", "вертикальные переливающиеся неоновые шторы (Shadertoy/macOS)", false),
        ScreensaverInfo(TUNNEL, "9. Гипертоннель", "бесконечный 3D-тоннель из неоновых складок (Winamp MilkDrop)", false),
        ScreensaverInfo(METABALLS, "10. Жидкий неон", "глянцевые неоновые капли, сливающиеся в такт музыке (AVS/Lava)", false)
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
