package com.invisible.app.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.invisible.app.compass.Place
import com.invisible.app.compass.PlaceNames
import kotlin.math.abs

/** Столицы из assets/planet_places.tsv (ярус 1) и подписи «город · страна», «страна · столица». */
internal object PlanetCapitals {
    private class Capital(val name: String, val lat: Double, val lon: Double)

    /** Где в ярусе 1 несколько городов, столица названа явно. */
    private val MAIN = mapOf(
        "Марокко" to "Рабат", "США" to "Вашингтон", "Канада" to "Оттава", "Кот-д’Ивуар" to "Ямусукро",
        "Китайская Народная Республика" to "Пекин", "Япония" to "Токио", "Бенин" to "Порто-Ново",
        "Турция" to "Анкара", "Эсватини" to "Мбабане", "Малайзия" to "Куала-Лумпур", "ЮАР" to "Претория",
        "Нидерланды" to "Амстердам", "Шри-Ланка" to "Шри-Джаяварденепура-Котте", "Вьетнам" to "Ханой",
        "Индия" to "Нью-Дели", "Боливия" to "Сукре", "Мьянма" to "Нейпьидо", "Чили" to "Сантьяго",
        "Пакистан" to "Исламабад", "Нигерия" to "Абуджа", "Филиппины" to "Манила",
        "Израиль" to "Иерусалим", "Танзания" to "Додома", "Бразилия" to "Бразилиа"
    )

    @Volatile
    private var byCountry: Map<String, Capital> = emptyMap()

    fun load(context: Context) {
        if (byCountry.isNotEmpty()) return
        runCatching {
            val map = HashMap<String, Capital>(256)
            context.assets.open("planet_places.tsv").bufferedReader(Charsets.UTF_8).useLines { lines ->
                for (line in lines) {
                    val p = line.split('\t')
                    if (p.size < 6 || p[0] != "P" || p[5] != "1") continue
                    val main = MAIN[p[2]]
                    if (main != null && main != p[1]) continue
                    val lat = p[3].toDoubleOrNull() ?: continue
                    val lon = p[4].toDoubleOrNull() ?: continue
                    map[PlaceNames.key(p[2])] = Capital(p[1], lat, lon)
                }
            }
            byCountry = map
        }
    }

    fun nameOf(country: String): String? = byCountry[PlaceNames.key(country)]?.name

    fun isCapital(p: Place): Boolean = byCountry.values.any {
        abs(it.lat - p.lat) < 0.3 && abs(it.lon - p.lon) < 0.3 &&
            PlaceNames.key(it.name).let { k -> k == PlaceNames.key(p.ru) || k == PlaceNames.key(p.en) }
    }
}

private fun shortCountry(name: String) = if (name == "Китайская Народная Республика") "Китай" else name

/** Страна: «Австралия · столица Канберра». Город: «Сидней · Австралия», столица со звездой. */
internal fun planetTitle(p: Place): String {
    if (p.isCountry) {
        val cap = PlanetCapitals.nameOf(p.ru)
        return if (cap == null) shortCountry(p.ru) else "${shortCountry(p.ru)} · столица $cap"
    }
    val star = if (isCapitalPlace(p)) "★ " else ""
    val country = p.countryName?.takeIf { it.isNotBlank() } ?: return star + p.title
    return "$star${p.ru} · ${shortCountry(country)}"
}

/** Открывает точку в Google Maps; если приложения нет, в любой карте или браузере. API-ключ не нужен. */
internal fun openInMaps(context: Context, lat: Double, lon: Double, label: String) {
    val geo = Uri.parse("geo:$lat,$lon?q=$lat,$lon(${Uri.encode(label)})")
    val web = Uri.parse("https://www.google.com/maps/search/?api=1&query=$lat,$lon")
    val tries = listOf(
        Intent(Intent.ACTION_VIEW, geo).setPackage("com.google.android.apps.maps"),
        Intent(Intent.ACTION_VIEW, geo),
        Intent(Intent.ACTION_VIEW, web)
    )
    for (intent in tries) {
        if (runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return
    }
}
