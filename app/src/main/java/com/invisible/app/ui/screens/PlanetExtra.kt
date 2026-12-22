package com.invisible.app.ui.screens

import android.content.Context
import java.util.Locale

internal const val LAYER_PEOPLE = 7

/** Меньше жителей, чем в самой маленькой стране (Ватикан), не бывает: тут начинаются шутки. */
internal const val SMALLEST_COUNTRY = 800L

private val PEOPLE_JOKES = listOf(
    "Страна из одного человека? Это уже квартира с закрытой дверью.",
    "Нашёл только вас на диване. Флаг и гимн придумаете сами.",
    "Один житель: он же президент, он же очередь в поликлинику.",
    "Столько людей не страна, а чат, из которого никто не выходит.",
    "Такой стране не нужна армия. Ей нужен собеседник.",
    "Даже на кухне в праздник народу больше.",
    "Выборы там честные: кто проголосовал, тот и победил.",
    "Это не государство, это лифт между этажами.",
    "Вы ищете страну или место, где вас наконец никто не тронет?",
    "Перепись населения там занимает один зевок.",
    "Ватикан смотрит на вашу цифру и чувствует себя мегаполисом.",
    "С таким населением внешний долг придётся отдавать лично."
)

/** Каждый раз следующая шутка; повтор только после всех. */
internal fun nextPeopleJoke(context: Context): String {
    val prefs = context.getSharedPreferences("planet_ui", Context.MODE_PRIVATE)
    val i = prefs.getInt("joke", 0)
    prefs.edit().putInt("joke", i + 1).apply()
    return PEOPLE_JOKES[i % PEOPLE_JOKES.size]
}

internal fun prettyPeople(n: Long): String {
    val ru = Locale.forLanguageTag("ru-RU")
    return when {
        n >= 1_000_000_000L -> String.format(ru, "%.2f млрд", n / 1e9)
        n >= 1_000_000L -> String.format(ru, "%.1f млн", n / 1e6)
        else -> String.format(ru, "%,d", n)
    }
}

internal class Country(val name: String, val lat: Double, val lon: Double, val people: Long)

internal fun loadCountries(context: Context): List<Country> = runCatching {
    context.assets.open("planet_places.tsv").bufferedReader().useLines { lines ->
        lines.mapNotNull { line ->
            val f = line.split('\t')
            if (f.size < 7 || f[0] != "C") return@mapNotNull null
            Country(f[1], f[3].toDoubleOrNull() ?: return@mapNotNull null, f[4].toDoubleOrNull() ?: return@mapNotNull null, f[6].trim().toLongOrNull() ?: return@mapNotNull null)
        }.toList()
    }
}.getOrDefault(emptyList())

internal fun peopleLayer(countries: List<Country>, limit: Long, more: Boolean): GeoLayer {
    val items = countries
        .filter { if (more) it.people >= limit else it.people <= limit }
        .sortedByDescending { it.people }
        .map { GeoItem(it.name, it.lat, it.lon, "около ${prettyPeople(it.people)} жителей", 2.1f, true) }
    val sign = if (more) "от" else "до"
    return GeoLayer("$sign ${prettyPeople(limit)}: ${items.size}", 0xFFFFB86B, items)
}
