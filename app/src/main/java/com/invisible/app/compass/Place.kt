package com.invisible.app.compass

import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.roundToInt

class Place(
    val ru: String,
    val en: String,
    val lat: Double,
    val lon: Double,
    val tzId: String,
    val isCountry: Boolean,
    val countryName: String? = null,
    val countryCode: String? = null,
    /** Область / штат / регион: нужна, чтобы различать одноимённые города в подсказках. */
    val region: String? = null
) {
    /** Копия с другой областью (остальные поля те же). */
    fun withRegion(r: String?): Place = Place(ru, en, lat, lon, tzId, isCountry, countryName, countryCode, r)

    /** Подпись под названием города: «область, страна». У стран пусто. */
    val placeHint: String?
        get() = if (isCountry) null
        else listOfNotNull(region, countryName).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            .joinToString(", ").ifEmpty { null }

    val title: String get() = if (ru.equals(en, true)) ru else "$ru · $en"

    val zone: ZoneId by lazy(LazyThreadSafetyMode.NONE) {
        runCatching { ZoneId.of(tzId) }.getOrElse {
            if (tzId == "Europe/Kyiv") {
                runCatching { ZoneId.of("Europe/Kiev") }.getOrElse {
                    ZoneOffset.ofHours((lon / 15.0).roundToInt().coerceIn(-12, 14))
                }
            } else {
                ZoneOffset.ofHours((lon / 15.0).roundToInt().coerceIn(-12, 14))
            }
        }
    }
}
