package com.invisible.app.compass

import java.text.Collator
import java.text.Normalizer
import java.util.Locale
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Нормализация названий и поиск дублей для подсказок «Планеты».
 * Чистый Kotlin без Android: проверяется обычными тестами.
 */
object PlaceNames {

    private val APOSTROPHES = charArrayOf('\u2019', '\u2018', '\u02BC', '`', '\u00B4')
    private val CITY_WORD_PREFIX = Regex("^(город|\u043C\u0456\u0441\u0442\u043E|city of)\\s+")
    private val CITY_ABBR_PREFIX = Regex("^[\u0433\u043C]\\.\\s*")

    /** Приведение к нижнему регистру, «ё» → «е», разные апострофы → '. Длина строки не меняется. */
    fun fold(s: String): String {
        val sb = StringBuilder(s.length)
        for (ch in s) {
            val c = when {
                ch == '\u0451' || ch == '\u0401' -> '\u0435'
                ch in APOSTROPHES -> '\''
                else -> ch.lowercaseChar()
            }
            sb.append(c)
        }
        return sb.toString()
    }

    /** Ключ для сравнения названий: без регистра, «ё/е», пробелов, дефисов, апострофов, слов «город», «г.». */
    fun key(s: String): String {
        val n = Normalizer.normalize(s, Normalizer.Form.NFKC)
        val f = fold(n.trim()).replace(CITY_WORD_PREFIX, "").replace(CITY_ABBR_PREFIX, "")
        val sb = StringBuilder(f.length)
        for (ch in f) if (ch.isLetterOrDigit()) sb.append(ch)
        return sb.toString()
    }

    /** Язык подсказок API по набранным буквам: украинские буквы → uk, кириллица → ru, остальное → en. */
    fun detectLang(q: String): String {
        var cyr = false
        for (ch in q) {
            if (ch in "\u0456\u0457\u0454\u0491\u0406\u0407\u0404\u0490") return "uk"
            if (ch in '\u0400'..'\u04FF') cyr = true
        }
        return if (cyr) "ru" else "en"
    }

    fun distanceKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val p1 = Math.toRadians(lat1)
        val p2 = Math.toRadians(lat2)
        val dp = p2 - p1
        val dl = Math.toRadians(lon2 - lon1)
        val a = sin(dp / 2) * sin(dp / 2) + cos(p1) * cos(p2) * sin(dl / 2) * sin(dl / 2)
        return 2 * 6371.0088 * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }

    /** Строго по алфавиту (А–Я), регистр и «ё/е» не мешают. */
    fun alphabetical(list: List<Place>): List<Place> {
        val collator = Collator.getInstance(Locale("ru", "RU")).apply { strength = Collator.PRIMARY }
        return list.sortedWith { a, b -> collator.compare(a.ru, b.ru) }
    }

    /**
     * Убирает дубли, сохраняя порядок (остаётся первая запись).
     * Страны: одинаковое название или код. Города: то же название (в любом из двух написаний) ближе 50 км,
     * либо ближе 5 км в одной стране (одно и то же место в разных языках или из разных источников).
     */
    fun dedupe(src: List<Place>): List<Place> {
        if (src.size < 2) return src
        val out = ArrayList<Place>(src.size)
        val keys = ArrayList<Pair<String, String>>(src.size)
        for (p in src) {
            val pk = key(p.ru)
            val pe = key(p.en)
            val pc = (p.countryCode ?: "").lowercase(Locale.ROOT)
            var dup = false
            for (i in out.indices) {
                val q = out[i]
                if (q.isCountry != p.isCountry) continue
                val (qk, qe) = keys[i]
                val qc = (q.countryCode ?: "").lowercase(Locale.ROOT)
                val nameEq = qk == pk || qe == pe || qk == pe || qe == pk
                dup = if (p.isCountry) {
                    nameEq || (pc.isNotEmpty() && pc == qc)
                } else {
                    val d = distanceKm(q.lat, q.lon, p.lat, p.lon)
                    (nameEq && d < 50.0) || (pc.isNotEmpty() && pc == qc && d < 5.0)
                }
                if (dup) {
                    // у встроенной записи области нет: берём её у дубля из интернета
                    if (!p.isCountry && q.region.isNullOrBlank() && !p.region.isNullOrBlank()) out[i] = q.withRegion(p.region)
                    break
                }
            }
            if (!dup) {
                out.add(p)
                keys.add(pk to pe)
            }
        }
        return out
    }
}

