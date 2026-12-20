package com.invisible.app.compass

import java.util.Locale

/** Результат подсказок: список и страна, если запрос распознан как страна (тогда ниже идут её города). */
class SuggestResult(val places: List<Place>, val expanded: Place?) {
    companion object { val EMPTY = SuggestResult(emptyList(), null) }
}

/**
 * Встроенный список мест (assets/planet_places.tsv): страны и крупные города. Работает без интернета:
 * подсказки по началу названия на русском, украинском и английском (названия стран берутся из системы).
 */
class PlaceIndex private constructor(
    private val countries: List<IndexCountry>,
    private val cities: List<CityEntry>
) {
    private class IndexCountry(
        val place: Place,
        val code: String,
        val aliases: List<String>,
        val population: Long,
        val cityPlaces: List<Place>
    ) {
        val sortedCities: List<Place> by lazy(LazyThreadSafetyMode.NONE) { PlaceNames.alphabetical(cityPlaces) }
    }

    private class CityEntry(val place: Place, val fold: String, val population: Long)

    fun suggest(raw: String, limit: Int = 14): SuggestResult {
        val q = PlaceNames.fold(raw.trim()).replace(WS, " ")
        if (q.length < 2) return SuggestResult.EMPTY

        val exact = countries.firstOrNull { c -> c.aliases.any { it == q } }
        val prefixCountries = countries.filter { c -> c.aliases.any { it.startsWith(q) } }
        val expanded = exact ?: if (q.length >= 3 && prefixCountries.size == 1) prefixCountries[0] else null
        if (expanded != null) {
            return SuggestResult(listOf(expanded.place) + expanded.sortedCities, expanded.place)
        }

        class Cand(val place: Place, val population: Long, val exact: Boolean)
        val cand = ArrayList<Cand>()
        for (c in prefixCountries) cand.add(Cand(c.place, c.population, false))
        for (c in cities) if (c.fold.startsWith(q)) cand.add(Cand(c.place, c.population, c.fold == q))
        val sorted = cand.sortedWith(compareByDescending<Cand> { it.exact }.thenByDescending { it.population })
        return SuggestResult(sorted.take(limit).map { it.place }, null)
    }

    /** Города страны [country] из встроенного списка, строго по алфавиту. */
    fun citiesOf(country: Place): List<Place> = findCountry(country)?.sortedCities ?: emptyList()

    /** ISO-код страны для выбранного места (если его можно определить). */
    fun codeOf(country: Place): String? = findCountry(country)?.code?.takeIf { it.isNotEmpty() }

    private fun findCountry(p: Place): IndexCountry? {
        val code = (p.countryCode ?: "").uppercase(Locale.ROOT)
        if (code.isNotEmpty()) countries.firstOrNull { it.code == code }?.let { return it }
        val k = PlaceNames.key(p.ru)
        countries.firstOrNull { c -> PlaceNames.key(c.place.ru) == k || c.aliases.any { PlaceNames.key(it) == k } }?.let { return it }
        // запасной вариант: ближайший центр страны (не дальше 400 км)
        var best: IndexCountry? = null
        var bestD = 400.0
        for (c in countries) {
            val d = PlaceNames.distanceKm(c.place.lat, c.place.lon, p.lat, p.lon)
            if (d < bestD) { bestD = d; best = c }
        }
        return if (p.isCountry) best else null
    }

    companion object {
        private val WS = Regex("\\s+")

        /** Только эти названия в файле не совпадают с ISO-названиями; остальные берутся из кодов. */
        private val CITY_COUNTRY_FIX = mapOf("South Sudan" to "\u042E\u0436\u043D\u044B\u0439 \u0421\u0443\u0434\u0430\u043D")

        private val CODES: Map<String, String> = mapOf(
        "Китайская Народная Республика" to "CN",
        "Индия" to "IN",
        "США" to "US",
        "Индонезия" to "ID",
        "Пакистан" to "PK",
        "Бразилия" to "BR",
        "Нигерия" to "NG",
        "Бангладеш" to "BD",
        "Россия" to "RU",
        "Мексика" to "MX",
        "Япония" to "JP",
        "Эфиопия" to "ET",
        "Филиппины" to "PH",
        "Египет" to "EG",
        "Вьетнам" to "VN",
        "Демократическая Республика Конго" to "CD",
        "Турция" to "TR",
        "Германия" to "DE",
        "Иран" to "IR",
        "Таиланд" to "TH",
        "Франция" to "FR",
        "Великобритания" to "GB",
        "Италия" to "IT",
        "ЮАР" to "ZA",
        "Танзания" to "TZ",
        "Мьянма" to "MM",
        "Кения" to "KE",
        "Республика Корея" to "KR",
        "Колумбия" to "CO",
        "Испания" to "ES",
        "Аргентина" to "AR",
        "Украина" to "UA",
        "Уганда" to "UG",
        "Алжир" to "DZ",
        "Судан" to "SD",
        "Ирак" to "IQ",
        "Афганистан" to "AF",
        "Польша" to "PL",
        "Канада" to "CA",
        "Марокко" to "MA",
        "Саудовская Аравия" to "SA",
        "Узбекистан" to "UZ",
        "Перу" to "PE",
        "Малайзия" to "MY",
        "Ангола" to "AO",
        "Гана" to "GH",
        "Мозамбик" to "MZ",
        "Йемен" to "YE",
        "Непал" to "NP",
        "Венесуэла" to "VE",
        "Мадагаскар" to "MG",
        "Камерун" to "CM",
        "Кот-д’Ивуар" to "CI",
        "КНДР" to "KP",
        "Австралия" to "AU",
        "Тайвань" to "TW",
        "Нигер" to "NE",
        "Шри-Ланка" to "LK",
        "Буркина-Фасо" to "BF",
        "Мали" to "ML",
        "Румыния" to "RO",
        "Чили" to "CL",
        "Малави" to "MW",
        "Казахстан" to "KZ",
        "Замбия" to "ZM",
        "Эквадор" to "EC",
        "Нидерланды" to "NL",
        "Сирия" to "SY",
        "Гватемала" to "GT",
        "Камбоджа" to "KH",
        "Сенегал" to "SN",
        "Чад" to "TD",
        "Зимбабве" to "ZW",
        "Гвинея" to "GN",
        "Руанда" to "RW",
        "Бенин" to "BJ",
        "Тунис" to "TN",
        "Бурунди" to "BI",
        "Боливия" to "BO",
        "Бельгия" to "BE",
        "Куба" to "CU",
        "Республика Гаити" to "HT",
        "Южный Судан" to "SS",
        "Доминиканская Республика" to "DO",
        "Греция" to "GR",
        "Чехия" to "CZ",
        "Швеция" to "SE",
        "Португалия" to "PT",
        "Сомали" to "SO",
        "Иордания" to "JO",
        "Азербайджан" to "AZ",
        "Объединённые Арабские Эмираты" to "AE",
        "Венгрия" to "HU",
        "Гондурас" to "HN",
        "Белоруссия" to "BY",
        "Таджикистан" to "TJ",
        "Израиль" to "IL",
        "Австрия" to "AT",
        "Папуа — Новая Гвинея" to "PG",
        "Швейцария" to "CH",
        "Того" to "TG",
        "Сьерра-Леоне" to "SL",
        "Лаос" to "LA",
        "Парагвай" to "PY",
        "Болгария" to "BG",
        "Сербия" to "RS",
        "Ливан" to "LB",
        "Ливия" to "LY",
        "Никарагуа" to "NI",
        "Киргизия" to "KG",
        "Сальвадор" to "SV",
        "Эритрея" to "ER",
        "Туркмения" to "TM",
        "Дания" to "DK",
        "Финляндия" to "FI",
        "Словакия" to "SK",
        "Республика Конго" to "CG",
        "Норвегия" to "NO",
        "Сомалиленд" to "",
        "Коста-Рика" to "CR",
        "Оман" to "OM",
        "Ирландия" to "IE",
        "Либерия" to "LR",
        "Новая Зеландия" to "NZ",
        "Центральноафриканская Республика" to "CF",
        "Палестина" to "PS",
        "Мавритания" to "MR",
        "Панама" to "PA",
        "Кувейт" to "KW",
        "Хорватия" to "HR",
        "Грузия" to "GE",
        "Уругвай" to "UY",
        "Босния и Герцеговина" to "BA",
        "Монголия" to "MN",
        "Пуэрто-Рико" to "PR",
        "Армения" to "AM",
        "Ямайка" to "JM",
        "Албания" to "AL",
        "Катар" to "QA",
        "Литва" to "LT",
        "Молдавия" to "MD",
        "Намибия" to "NA",
        "Гамбия" to "GM",
        "Ботсвана" to "BW",
        "Габон" to "GA",
        "Лесото" to "LS",
        "Словения" to "SI",
        "Северная Македония" to "MK",
        "Гвинея-Бисау" to "GW",
        "Латвия" to "LV",
        "Республика Косово" to "XK",
        "Тринидад и Тобаго" to "TT",
        "Экваториальная Гвинея" to "GQ",
        "Эстония" to "EE",
        "Восточный Тимор" to "TL",
        "Кипр" to "CY",
        "Эсватини" to "SZ",
        "Джибути" to "DJ",
        "Фиджи" to "FJ",
        "Гайана" to "GY",
        "Бутан" to "BT",
        "Соломоновы Острова" to "SB",
        "Черногория" to "ME",
        "Люксембург" to "LU",
        "Западная Сахара" to "EH",
        "Суринам" to "SR",
        "Бруней" to "BN",
        "Белиз" to "BZ",
        "Багамские Острова" to "BS",
        "Исландия" to "IS",
        "Турецкая Республика Северного Кипра" to "",
        "Вануату" to "VU",
        "Новая Каледония" to "NC",
        "Гренландия" to "GL",
        "Фолклендские острова" to "FK",
        "Французские Южные и Антарктические территории" to "TF"
        )

        private val EXTRA_ALIASES: Map<String, List<String>> = mapOf(
            "GB" to listOf("англия", "england", "англія", "uk", "великобританія"),
            "NL" to listOf("голландия", "holland", "голландія"),
            "US" to listOf("америка", "usa", "штаты", "сполучені штати"),
            "DE" to listOf("deutschland"),
            "BY" to listOf("беларусь", "білорусь", "белоруссия"),
            "MD" to listOf("молдова"),
            "KG" to listOf("кыргызстан", "киргизстан"),
            "CI" to listOf("ivory coast", "кот-д'ивуар", "кот-д’ивуар"),
            "AE" to listOf("оаэ", "uae", "оае"),
            "KR" to listOf("южная корея", "south korea", "південна корея"),
            "KP" to listOf("северная корея", "north korea", "північна корея"),
            "MM" to listOf("бирма", "burma"),
            "RU" to listOf("рф"),
            "CZ" to listOf("чехия", "czechia", "чехія", "czech republic"),
            "MK" to listOf("македония", "македонія"),
            "TL" to listOf("тимор-лесте")
        )

        /** [lines] - строки файла: тип, название, страна, широта, долгота, ранг, население (через табуляцию). */
        fun parse(lines: Sequence<String>): PlaceIndex {
            class Row(val t: String, val name: String, val country: String, val lat: Double, val lon: Double, val pop: Long)
            val rows = ArrayList<Row>(1500)
            for (line in lines) {
                val p = line.trimEnd('\r', '\n').split('\t')
                if (p.size < 5) continue
                val lat = p[3].toDoubleOrNull() ?: continue
                val lon = p[4].toDoubleOrNull() ?: continue
                rows.add(Row(p[0], p[1], p[2], lat, lon, p.getOrNull(6)?.toLongOrNull() ?: 0L))
            }
            val countryRows = rows.filter { it.t == "C" }
            val byName = countryRows.associateBy { it.name }
            val citiesByCountry = HashMap<String, MutableList<Place>>()
            val cityEntries = ArrayList<CityEntry>(rows.size)
            for (r in rows) {
                if (r.t == "C") continue
                val cName = CITY_COUNTRY_FIX[r.country] ?: r.country
                val code = CODES[cName]?.takeIf { it.isNotEmpty() }
                val place = Place(r.name, r.name, r.lat, r.lon, "", false, cName, code)
                cityEntries.add(CityEntry(place, PlaceNames.fold(r.name), r.pop))
                if (byName.containsKey(cName)) citiesByCountry.getOrPut(cName) { ArrayList() }.add(place)
            }
            val countries = ArrayList<IndexCountry>(countryRows.size)
            for (r in countryRows) {
                val code = CODES[r.name] ?: ""
                val aliases = LinkedHashSet<String>()
                aliases.add(PlaceNames.fold(r.name))
                if (code.length == 2) {
                    for (lang in arrayOf("ru", "uk", "en")) {
                        val n = runCatching { Locale("", code).getDisplayCountry(Locale(lang)) }.getOrNull()
                        if (!n.isNullOrBlank() && !n.equals(code, ignoreCase = true)) aliases.add(PlaceNames.fold(n))
                    }
                    EXTRA_ALIASES[code]?.forEach { aliases.add(PlaceNames.fold(it)) }
                }
                val place = Place(r.name, r.name, r.lat, r.lon, "", true, null, code.ifEmpty { null })
                countries.add(IndexCountry(place, code, aliases.toList(), r.pop, citiesByCountry[r.name] ?: emptyList()))
            }
            return PlaceIndex(countries, cityEntries)
        }
    }
}
