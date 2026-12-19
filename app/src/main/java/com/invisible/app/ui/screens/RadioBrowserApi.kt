package com.invisible.app.ui.screens

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Страна из /json/countries. */
data class CountryInfo(val code: String, val name: String)

/** Результат определения ближайшей страны офлайн-таблицей. */
data class NearestCountry(val code: String, val name: String, val lat: Double, val lon: Double)

/**
 * Клиент открытого API Radio Browser (только HttpURLConnection, без зависимостей).
 * Базовые адреса перебираются по очереди; ответы кэшируются в памяти.
 */
object RadioBrowserApi {

    private val BASES = listOf(
        "https://de1.api.radio-browser.info",
        "https://de2.api.radio-browser.info",
        "https://fi1.api.radio-browser.info",
    )

    private const val UA = "SEEALL/1.0"
    private const val TIMEOUT_MS = 8000
    private const val COMMON = "&hidebroken=true&order=votes&reverse=true"

    // кэш в памяти: url -> json (ограничен по размеру)
    private val cache = LinkedHashMap<String, String>(64)
    private const val CACHE_MAX = 96

    private data class CachedCountries(val list: List<CountryInfo>)

    private var countryCache: CachedCountries? = null

    private fun baseUrl(path: String): String = BASES.first() + path

    private fun httpGet(url: String): String? {
        synchronized(cache) { cache[url] }?.let { return it }
        val conn = try {
            (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("User-Agent", UA)
                setRequestProperty("Accept", "application/json")
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
            }
        } catch (_: Exception) {
            return null
        }
        return try {
            val code = conn.responseCode
            if (code != HttpURLConnection.HTTP_OK) {
                null
            } else {
                val body = conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
                synchronized(cache) {
                    if (cache.size >= CACHE_MAX) cache.clear()
                    cache[url] = body
                }
                body
            }
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }

    private suspend fun get(path: String): String? = withContext(Dispatchers.IO) {
        val primary = baseUrl(path)
        val order = ArrayList<String>()
        order.add(primary)
        for (b in BASES) {
            val u = b + path
            if (u != primary && u !in order) order.add(u)
        }
        for (u in order) {
            val body = httpGet(u)
            if (body != null) return@withContext body
        }
        null
    }

    // ─── Поиск станций ───

    /** Поиск по названию/городу/стране и/или коду страны. limit — максимум результатов. */
    suspend fun searchStations(
        query: String? = null,
        countryCode: String? = null,
        countryName: String? = null,
        limit: Int = 60,
    ): List<RadioStation> = withContext(Dispatchers.IO) {
        val params = StringBuilder()
        if (!countryCode.isNullOrBlank()) params.append("&countrycodeexact=").append(encode(countryCode))
        if (!countryName.isNullOrBlank()) params.append("&country=").append(encode(countryName))
        if (!query.isNullOrBlank()) params.append("&name=").append(encode(query))
        if (params.length == 0) params.append("&name=")
        val path = "/json/stations/search?hidebroken=true&order=votes&reverse=true&limit=$limit"
            .plus(params.toString())
        val raw = get(path) ?: return@withContext emptyList()
        RadioStation.fromJsonArray(raw)
    }

    /** Все страны из API (кэшируется). */
    suspend fun countries(): List<CountryInfo> = withContext(Dispatchers.IO) {
        countryCache?.list ?: run {
            val raw = get("/json/countries") ?: return@withContext emptyList<CountryInfo>()
            val list = try {
                val arr = JSONArray(raw)
                val out = ArrayList<CountryInfo>(arr.length())
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val code = o.optString("iso_3166_1").uppercase()
                    if (code.length != 2) continue
                    out.add(CountryInfo(code, o.optString("name").ifBlank { code }))
                }
                out
            } catch (_: Exception) {
                emptyList()
            }
            // пустой список (нет сети) не кэшируем, чтобы повторить запрос позже
            if (list.isNotEmpty()) countryCache = CachedCountries(list)
            list
        }
    }

    // ─── Офлайн-таблица центров ~60 стран для «Найти рядом с прицелом» ───

    private data class Land(val code: String, val name: String, val lat: Double, val lon: Double)

    private val LAND = listOf(
        Land("UA", "Украина", 49.0, 32.0),
        Land("PL", "Польша", 52.0, 19.0),
        Land("DE", "Германия", 51.0, 10.0),
        Land("FR", "Франция", 47.0, 2.0),
        Land("GB", "Британия", 54.0, -2.0),
        Land("IT", "Италия", 42.0, 12.0),
        Land("ES", "Испания", 40.0, -4.0),
        Land("PT", "Португалия", 39.5, -8.0),
        Land("NL", "Нидерланды", 52.0, 5.0),
        Land("BE", "Бельгия", 50.5, 4.0),
        Land("SE", "Швеция", 61.0, 15.0),
        Land("NO", "Норвегия", 62.0, 10.0),
        Land("DK", "Дания", 56.0, 10.0),
        Land("FI", "Финляндия", 63.0, 26.0),
        Land("IS", "Исландия", 65.0, -18.0),
        Land("IE", "Ирландия", 53.0, -8.0),
        Land("CH", "Швейцария", 47.0, 8.0),
        Land("AT", "Австрия", 47.5, 14.0),
        Land("CZ", "Чехия", 49.8, 15.5),
        Land("SK", "Словакия", 48.7, 19.5),
        Land("HU", "Венгрия", 47.0, 20.0),
        Land("RO", "Румыния", 46.0, 25.0),
        Land("BG", "Болгария", 42.5, 25.0),
        Land("HR", "Хорватия", 45.0, 15.0),
        Land("SI", "Словения", 46.0, 15.0),
        Land("GR", "Греция", 39.0, 22.0),
        Land("RU", "Россия", 60.0, 90.0),
        Land("TR", "Турция", 39.0, 35.0),
        Land("CY", "Кипр", 35.0, 33.0),
        Land("LT", "Литва", 55.0, 24.0),
        Land("LV", "Латвия", 57.0, 25.0),
        Land("EE", "Эстония", 58.5, 26.0),
        Land("LI", "Лихтенштейн", 47.2, 9.5),
        Land("US", "США", 39.0, -98.0),
        Land("CA", "Канада", 56.0, -106.0),
        Land("MX", "Мексика", 23.0, -102.0),
        Land("BR", "Бразилия", -12.0, -54.0),
        Land("AR", "Аргентина", -35.0, -64.0),
        Land("CL", "Чили", -35.0, -71.0),
        Land("CO", "Колумбия", 4.0, -72.0),
        Land("PE", "Перу", -9.0, -75.0),
        Land("VE", "Венесуэла", 7.0, -66.0),
        Land("EC", "Эквадор", -1.5, -78.5),
        Land("UY", "Уругвай", -33.0, -56.0),
        Land("JP", "Япония", 36.0, 138.0),
        Land("KR", "Южная Корея", 36.0, 127.0),
        Land("CN", "Китай", 35.0, 105.0),
        Land("IN", "Индия", 22.0, 79.0),
        Land("ID", "Индонезия", -2.0, 118.0),
        Land("PH", "Филиппины", 12.0, 122.0),
        Land("TH", "Таиланд", 15.0, 101.0),
        Land("VN", "Вьетнам", 16.0, 108.0),
        Land("MY", "Малайзия", 4.0, 102.0),
        Land("SG", "Сингапур", 1.3, 103.8),
        Land("AU", "Австралия", -25.0, 134.0),
        Land("NZ", "Новая Зеландия", -41.0, 174.0),
        Land("ZA", "ЮАР", -30.0, 25.0),
        Land("EG", "Египет", 26.0, 30.0),
        Land("SA", "Саудовская Аравия", 24.0, 45.0),
        Land("AE", "ОАЭ", 24.0, 54.0),
        Land("IL", "Израиль", 31.0, 35.0),
        Land("IQ", "Ирак", 33.0, 44.0),
        Land("IR", "Иран", 32.0, 53.0),
        Land("KZ", "Казахстан", 48.0, 67.0),
        Land("GE", "Грузия", 42.0, 43.5),
        Land("AM", "Армения", 40.0, 45.0),
        Land("AZ", "Азербайджан", 40.0, 47.5),
    )

    private const val EARTH_R_KM = 6371.0

    /** Ближайшая страна офлайн-таблицей по lat/lon. null, если координат нет. */
    fun nearestCountry(lat: Double?, lon: Double?): NearestCountry? {
        if (lat == null || lon == null) return null
        var best: Land? = null
        var bestD = Double.MAX_VALUE
        for (l in LAND) {
            val d = haversineKm(lat, lon, l.lat, l.lon)
            if (d < bestD) {
                bestD = d
                best = l
            }
        }
        if (best == null) return null
        return NearestCountry(best.code, best.name, best.lat, best.lon)
    }

    private fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val p1 = Math.toRadians(lat1)
        val p2 = Math.toRadians(lat2)
        val dp = p2 - p1
        val dl = Math.toRadians(lon2 - lon1)
        val a = sin(dp / 2).pow(2) + cos(p1) * cos(p2) * sin(dl / 2).pow(2)
        return 2 * EARTH_R_KM * asin(min(1.0, sqrt(a)))
    }

    private fun encode(s: String): String =
        java.net.URLEncoder.encode(s, "UTF-8")
}