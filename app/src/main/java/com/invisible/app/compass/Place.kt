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
    val countryCode: String? = null
) {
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
