package com.invisible.app.ui.screens

import android.content.Context
import android.telephony.TelephonyManager
import com.invisible.app.data.system.WeatherTools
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

/** Результат запроса станций: пустой список может означать как «ничего нет», так и сбой сети. */
data class RadioStationsResult(val stations: List<RadioStation>, val failed: Boolean = false)

/**
 * Страна пользователя. Порядок: 1) последняя реальная точка (её находит экран погоды и радио, страна по координатам);
 * 2) голосование слабых признаков: сеть, часовой пояс, SIM, регион системы (побеждает код, совпавший у большинства,
 * при равенстве - в этом порядке). Используется и стартовым каталогом, и точкой «Вы» на глобусе.
 */
fun deviceCountry(context: Context): String {
    try {
        val f = WeatherTools.cachedFix(context, 24L * 60L * 60L * 1000L)
        if (f != null && !f.approximate) {
            val c = f.countryCode.takeIf { it.length == 2 } ?: RadioBrowserApi.nearestCountry(f.lat, f.lon)?.code
            if (!c.isNullOrBlank()) return c.uppercase(Locale.ROOT)
        }
    } catch (_: Exception) {
    }
    val votes = ArrayList<String>(4)
    try {
        val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
        val net = tm?.networkCountryIso.orEmpty()
        if (net.length == 2) votes.add(net.uppercase(Locale.ROOT))
        val tz = try {
            android.icu.util.TimeZone.getRegion(java.util.TimeZone.getDefault().id).orEmpty()
        } catch (_: Exception) {
            ""
        }
        if (tz.length == 2) votes.add(tz.uppercase(Locale.ROOT))
        val sim = tm?.simCountryIso.orEmpty()
        if (sim.length == 2) votes.add(sim.uppercase(Locale.ROOT))
    } catch (_: Exception) {
    }
    val loc = Locale.getDefault().country
    if (loc.length == 2) votes.add(loc.uppercase(Locale.ROOT))
    var best = ""
    var bestN = 0
    for (v in votes) {
        val n = votes.count { it == v }
        if (n > bestN) {
            best = v
            bestN = n
        }
    }
    return best
}

/**
 * Клиент открытого API Radio Browser (только HttpURLConnection, без зависимостей).
 * Запросы начинаются с последнего удачного зеркала, остальные перебираются по очереди; ответы кэшируются в памяти (LRU).
 */
object RadioBrowserApi {

    private val BASES = listOf(
        "https://de1.api.radio-browser.info",
        "https://de2.api.radio-browser.info",
        "https://fi1.api.radio-browser.info",
    )

    private const val UA = "SEEALL/1.0"
    private const val CONNECT_TIMEOUT_MS = 4000
    private const val READ_TIMEOUT_MS = 8000

    /** Последнее ответившее зеркало: следующие запросы не ждут таймаут на проблемном узле. */
    @Volatile
    private var preferredBase: String = BASES.first()

    // кэш в памяти: url -> json (LRU, ограничен по размеру)
    private const val CACHE_MAX = 96
    private val cache = LinkedHashMap<String, String>(64, 0.75f, true)

    @Volatile
    private var countryCache: List<CountryInfo>? = null

    private fun httpGet(url: String): String? {
        synchronized(cache) { cache[url] }?.let { return it }
        val conn = try {
            (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("User-Agent", UA)
                setRequestProperty("Accept", "application/json")
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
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
                    cache[url] = body
                    while (cache.size > CACHE_MAX) {
                        val it = cache.entries.iterator()
                        if (!it.hasNext()) break
                        it.next()
                        it.remove()
                    }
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
        val order = ArrayList<String>(BASES.size)
        val pref = preferredBase
        if (pref in BASES) order.add(pref)
        for (b in BASES) if (b !in order) order.add(b)
        for (base in order) {
            val body = httpGet(base + path)
            if (body != null) {
                preferredBase = base
                return@withContext body
            }
        }
        null
    }

    // ─── Поиск станций ───

    /** Размер страницы выдачи и шаг «Загрузить ещё». */
    const val PAGE = 200

    /**
     * Поиск станций по названию и/или коду страны. Без параметров — «Топ мира» по голосам.
     * offset — для подгрузки следующих страниц. https-потоки идут первыми (порядок по голосам внутри групп).
     * При сетевой ошибке возвращает пустой список; чтобы отличить её от пустого результата, используйте [searchStationsResult].
     */
    suspend fun searchStations(
        query: String? = null,
        countryCode: String? = null,
        limit: Int = PAGE,
        offset: Int = 0,
    ): List<RadioStation> = searchStationsResult(query, countryCode, limit, offset).stations

    /** То же, что [searchStations], но с флагом [RadioStationsResult.failed] при недоступности всех зеркал. */
    suspend fun searchStationsResult(
        query: String? = null,
        countryCode: String? = null,
        limit: Int = PAGE,
        offset: Int = 0,
    ): RadioStationsResult = withContext(Dispatchers.IO) {
        val params = StringBuilder()
        if (!countryCode.isNullOrBlank()) {
            // В /json/stations/search фильтр по ISO-коду страны называется countrycode (не countrycodeexact —
            // этот параметр сервер молча игнорирует и отдаёт мировой топ).
            params.append("&countrycode=").append(encode(countryCode.trim().uppercase(Locale.ROOT)))
        }
        if (!query.isNullOrBlank()) params.append("&name=").append(encode(query.trim()))
        if (params.length == 0) params.append("&name=")
        val path = "/json/stations/search?hidebroken=true&order=votes&reverse=true" +
            "&limit=$limit&offset=$offset" + params.toString()
        val raw = get(path) ?: return@withContext RadioStationsResult(emptyList(), failed = true)
        var list = RadioStation.fromJsonArray(raw)
        val cc = countryCode?.trim()?.uppercase(Locale.ROOT).orEmpty()
        if (cc.isNotEmpty()) {
            // Страж: если сервер проигнорировал фильтр и отдал мировой топ, оставляем только станции нужной страны.
            list = list.filter { it.countryCode.equals(cc, ignoreCase = true) }
            if (list.isEmpty() && query.isNullOrBlank()) {
                val alt = get(
                    "/json/stations/bycountrycodeexact/" + encode(cc) +
                        "?hidebroken=true&order=votes&reverse=true&limit=$limit&offset=$offset"
                )
                if (alt != null) {
                    list = RadioStation.fromJsonArray(alt).filter { it.countryCode.equals(cc, ignoreCase = true) }
                }
            }
        }
        RadioStationsResult(
            stations = list.sortedBy { if (it.isHttps) 0 else 1 },
            failed = false
        )
    }

    /** Все страны из API (кэшируется). */
    suspend fun countries(): List<CountryInfo> = withContext(Dispatchers.IO) {
        countryCache?.let { return@withContext it }
        val raw = get("/json/countries") ?: return@withContext emptyList<CountryInfo>()
        val list = try {
            val arr = JSONArray(raw)
            val out = ArrayList<CountryInfo>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val code = o.optString("iso_3166_1").uppercase(Locale.ROOT)
                if (code.length != 2) continue
                out.add(CountryInfo(code, o.optString("name").ifBlank { code }))
            }
            out
        } catch (_: Exception) {
            emptyList()
        }
        // пустой список (нет сети) не кэшируем, чтобы повторить запрос позже
        if (list.isNotEmpty()) countryCache = list
        list
    }

    // ─── Офлайн-таблица центров ~190 стран для «Найти рядом с прицелом» ───
    // Формат: "КОД широта долгота [радиус_км]". Радиус — только у крупных стран
    // (по умолчанию 150), чтобы точка в глубине большой страны не «уходила» к соседу.

    private const val LAND_DATA = """
AL 41 20;AD 42.5 1.5;AT 47.5 14;BY 53.7 28;BE 50.5 4.5;BA 44 17.8;BG 42.7 25.5;HR 45.1 15.2;CY 35 33;
CZ 49.8 15.5;DK 56 10;EE 58.6 25;FI 64 26 400;FR 46.6 2.5 350;DE 51 10.4 250;GR 39 22;HU 47 19.5;
IS 65 -18 200;IE 53.2 -8;IT 42.8 12.5 300;XK 42.6 20.9;LV 57 25;LI 47.1 9.55;LT 55.3 23.9;LU 49.8 6.1;
MT 35.9 14.4;MD 47.2 28.5;MC 43.7 7.4;ME 42.7 19.3;NL 52.2 5.3;MK 41.6 21.7;NO 62 10 450;PL 52 19.4 250;
PT 39.6 -8;RO 45.9 25 250;RU 60 90 2800;SM 43.9 12.5;RS 44 21;SK 48.7 19.7;SI 46.1 14.8;ES 40 -3.7 400;
SE 62 15 450;CH 46.8 8.2;UA 49 32 450;GB 54 -2.5 300;VA 41.9 12.45;
AF 33.9 67.7 400;AM 40.2 45;AZ 40.4 47.7;BH 26 50.5;BD 23.7 90.3;BT 27.5 90.4;BN 4.5 114.7;KH 12.6 105;
CN 35 103 1700;GE 42.3 43.4;IN 22 79 1100;ID -2 118 1500;IR 32.4 53.7 700;IQ 33 44 300;IL 31.5 35;
JP 36.2 138.2 500;JO 31 36.5;KZ 48 67 1100;KW 29.3 47.5;KG 41.2 74.8;LA 18.2 103.9;LB 33.9 35.9;
MY 4.2 102 400;MV 3.2 73.2;MN 46.9 103.8 700;MM 21.9 96 400;NP 28.4 84.1;KP 40 127.2;OM 21.5 55.9;
PK 30.4 69.3 500;PS 31.9 35.2;PH 12.9 122.5 400;QA 25.3 51.2;SA 24 45 800;SG 1.35 103.8;KR 36.5 127.8;
LK 7.9 80.7;SY 35 38.5;TW 23.7 121;TJ 38.9 71;TH 15.9 101 400;TL -8.8 125.7;TR 39 35 500;TM 39 59.6 300;
AE 24 54;UZ 41.4 64.6 400;VN 16 107.8 500;YE 15.5 48 300;HK 22.3 114.2;MO 22.2 113.5;
DZ 28 2.6 900;AO -11.2 17.9 500;BJ 9.3 2.3;BW -22.3 24.7 300;BF 12.2 -1.6;BI -3.4 29.9;CM 5.7 12.7 300;
CV 16 -24;CF 6.6 20.9 300;TD 15.5 18.7 600;KM -11.9 43.9;CG -0.2 15.8 300;CD -2.9 23.7 800;CI 7.5 -5.5;
DJ 11.8 42.6;EG 26.8 30.8 500;GQ 1.6 10.5;ER 15.2 39.8;SZ -26.5 31.5;ET 9.1 40.5 500;GA -0.8 11.6;
GM 13.4 -15.3;GH 7.9 -1;GN 9.9 -9.7;GW 11.8 -15.2;KE 0 37.9 300;LS -29.6 28.2;LR 6.4 -9.4;LY 27 17 800;
MG -18.8 46.9 400;MW -13.3 34.3;ML 17.6 -4 600;MR 20.3 -10.9 500;MU -20.3 57.6;MA 31.8 -7.1 350;
MZ -18.7 35.5 500;NA -22 17 400;NE 17.6 8.1 600;NG 9.1 8.7 450;RW -1.9 29.9;ST 0.2 6.6;SN 14.5 -14.5;
SC -4.7 55.5;SL 8.5 -11.8;SO 5.2 46.2 500;ZA -29 24 600;SS 7.3 30 400;SD 15.6 30 700;TZ -6.4 34.9 500;
TG 8.6 0.8;TN 33.9 9.5;UG 1.4 32.3;ZM -13.1 27.8 400;ZW -19 29.2;
AG 17.1 -61.8;AR -34 -64 1000;BS 25 -77.4;BB 13.2 -59.5;BZ 17.2 -88.5;BO -16.3 -63.6 500;BR -10 -53 1800;
CA 58 -100 2300;CL -35 -71 1200;CO 4.6 -74 500;CR 9.7 -83.8;CU 21.5 -79.5 300;DM 15.4 -61.4;DO 18.7 -70.2;
EC -1.8 -78.2;SV 13.8 -88.9;GD 12.1 -61.7;GT 15.8 -90.2;GY 4.9 -58.9;HT 19 -72.3;HN 15.2 -86.2;JM 18.1 -77.3;
MX 23.6 -102.5 900;NI 12.9 -85.2;PA 8.5 -80.8;PY -23.4 -58.4;PE -9.2 -75 600;PR 18.2 -66.5;KN 17.4 -62.8;
LC 13.9 -61;VC 13.2 -61.2;SR 4 -56;TT 10.7 -61.2;US 39.8 -98.6 2000;UY -32.5 -55.8;VE 7 -66 500;
AU -25.7 134 1700;FJ -17.7 178;KI 1.9 -157;NZ -41 173 500;PG -6.3 147 400;WS -13.8 -172;SB -9.6 160;
TO -21.2 -175;VU -15.4 167;NC -21.3 165.5;PF -17.7 -149.4;GU 13.4 144.8;GL 72 -40 1000;FO 62 -6.8;
AW 12.5 -70;BM 32.3 -64.8;KY 19.3 -81.2;GI 36.1 -5.35;IM 54.2 -4.5;JE 49.2 -2.1;GP 16.2 -61.6;MQ 14.6 -61;
RE -21.1 55.5;AX 60.2 20
"""

    private class Land(val code: String, val lat: Double, val lon: Double, val radiusKm: Double)

    private val LAND: List<Land> = LAND_DATA.split(';').mapNotNull { rec ->
        val p = rec.trim().split(' ')
        if (p.size < 3) null
        else Land(p[0], p[1].toDouble(), p[2].toDouble(), if (p.size > 3) p[3].toDouble() else 150.0)
    }

    private val BY_CODE: Map<String, Land> = LAND.associateBy { it.code }

    private const val EARTH_R_KM = 6371.0

    /** Название страны по ISO-коду на языке системы (без таблицы названий). */
    fun countryName(code: String): String {
        val cc = code.trim().uppercase(Locale.ROOT)
        if (cc.length != 2) return cc
        val n = try {
            Locale.Builder().setRegion(cc).build().getDisplayCountry(Locale.getDefault())
        } catch (_: Exception) {
            ""
        }
        return if (n.isBlank() || n.equals(cc, true)) cc else n
    }

    /** Ближайшая страна по lat/lon: расстояние до центра минус 0.7 радиуса страны. */
    fun nearestCountry(lat: Double?, lon: Double?): NearestCountry? {
        if (lat == null || lon == null) return null
        var best: Land? = null
        var bestScore = Double.MAX_VALUE
        for (l in LAND) {
            val score = haversineKm(lat, lon, l.lat, l.lon) - 0.7 * l.radiusKm
            if (score < bestScore) {
                bestScore = score
                best = l
            }
        }
        val b = best ?: return null
        return NearestCountry(b.code, countryName(b.code), b.lat, b.lon)
    }

    /** Центр страны по коду (для маркера станции без координат). */
    fun centerOf(code: String?): NearestCountry? {
        if (code.isNullOrBlank()) return null
        val l = BY_CODE[code.uppercase(Locale.ROOT)] ?: return null
        return NearestCountry(l.code, countryName(l.code), l.lat, l.lon)
    }

    /** Условный радиус страны из таблицы, км (150, если страны нет в таблице). */
    fun radiusKmOf(code: String?): Double {
        if (code.isNullOrBlank()) return 150.0
        return BY_CODE[code.uppercase(Locale.ROOT)]?.radiusKm ?: 150.0
    }

    /** Расстояние между двумя точками, км (для сортировки «Рядом»). */
    fun distanceKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double =
        haversineKm(lat1, lon1, lat2, lon2)

    private fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val p1 = Math.toRadians(lat1)
        val p2 = Math.toRadians(lat2)
        val dp = p2 - p1
        val dl = Math.toRadians(lon2 - lon1)
        val a = sin(dp / 2).pow(2) + cos(p1) * cos(p2) * sin(dl / 2).pow(2)
        return 2 * EARTH_R_KM * asin(min(1.0, sqrt(a)))
    }


    // ─── Поиск стран офлайн: синонимы, е/ё, регистр ───

    /** Синонимы и города: нормализованное слово -> код страны. Дополняют названия по ISO (русские, английские, системные). */
    private val SYNONYMS: Map<String, String> = mapOf(
        "англия" to "GB", "британия" to "GB", "великобритания" to "GB", "соединенное королевство" to "GB",
        "лондон" to "GB", "шотландия" to "GB", "уэльс" to "GB", "england" to "GB", "britain" to "GB", "uk" to "GB",
        "london" to "GB", "scotland" to "GB", "wales" to "GB",
        "сша" to "US", "америка" to "US", "штаты" to "US", "нью-йорк" to "US", "вашингтон" to "US", "usa" to "US",
        "america" to "US", "new york" to "US",
        "россия" to "RU", "рф" to "RU", "москва" to "RU", "russia" to "RU",
        "украина" to "UA", "україна" to "UA", "киев" to "UA", "київ" to "UA", "kyiv" to "UA", "kiev" to "UA", "ukraine" to "UA",
        "германия" to "DE", "берлин" to "DE", "germany" to "DE", "deutschland" to "DE",
        "франция" to "FR", "париж" to "FR", "france" to "FR", "paris" to "FR",
        "италия" to "IT", "рим" to "IT", "italy" to "IT",
        "испания" to "ES", "мадрид" to "ES", "spain" to "ES",
        "польша" to "PL", "варшава" to "PL", "poland" to "PL",
        "китай" to "CN", "пекин" to "CN", "china" to "CN",
        "япония" to "JP", "токио" to "JP", "japan" to "JP",
        "индия" to "IN", "дели" to "IN", "india" to "IN",
        "турция" to "TR", "анкара" to "TR", "стамбул" to "TR", "turkey" to "TR",
        "египет" to "EG", "каир" to "EG", "egypt" to "EG",
        "бразилия" to "BR", "brazil" to "BR", "канада" to "CA", "canada" to "CA",
        "мексика" to "MX", "mexico" to "MX", "австралия" to "AU", "australia" to "AU",
        "нидерланды" to "NL", "голландия" to "NL", "амстердам" to "NL", "holland" to "NL",
        "чехия" to "CZ", "прага" to "CZ", "беларусь" to "BY", "белоруссия" to "BY", "минск" to "BY",
        "казахстан" to "KZ", "грузия" to "GE", "тбилиси" to "GE", "молдавия" to "MD", "молдова" to "MD",
        "австрия" to "AT", "вена" to "AT", "греция" to "GR", "афины" to "GR", "португалия" to "PT", "лиссабон" to "PT",
        "ирландия" to "IE", "дублин" to "IE", "израиль" to "IL", "оаэ" to "AE", "эмираты" to "AE", "дубай" to "AE",
        "южная корея" to "KR", "корея" to "KR", "сеул" to "KR", "юар" to "ZA", "южная африка" to "ZA",
        "сербия" to "RS", "белград" to "RS", "тайвань" to "TW", "таиланд" to "TH", "тайланд" to "TH",
        "иран" to "IR", "тегеран" to "IR", "саудовская аравия" to "SA", "швейцария" to "CH", "швеция" to "SE",
        "норвегия" to "NO", "финляндия" to "FI", "дания" to "DK", "бельгия" to "BE", "румыния" to "RO",
        "болгария" to "BG", "венгрия" to "HU", "словакия" to "SK", "хорватия" to "HR", "литва" to "LT",
        "латвия" to "LV", "эстония" to "EE", "кипр" to "CY"
    )

    private fun normQuery(s: String): String =
        s.trim().lowercase(Locale.ROOT).replace('ё', 'е').replace('\u0451', 'е')

    /**
     * Подсказки стран без сети: по таблице ~190 стран (название на языке системы и английское), синонимам и городам, а также по
     * названиям из ответа Radio Browser ([online]). Регистр и е/ё не различаются; подсказки работают уже после первой буквы.
     * Сначала страны, чьё название или синоним начинается с запроса, затем содержащие его.
     */
    fun matchCountries(query: String, online: List<CountryInfo> = emptyList(), limit: Int = 4): List<CountryInfo> {
        val q = normQuery(query)
        if (q.isEmpty()) return emptyList()
        val starts = LinkedHashSet<String>()
        val has = LinkedHashSet<String>()
        fun test(name: String, code: String) {
            val n = normQuery(name)
            if (n.isEmpty()) return
            if (n.startsWith(q)) starts.add(code) else if (q.length >= 2 && n.contains(q)) has.add(code)
        }
        for (e in SYNONYMS) test(e.key, e.value)
        for (l in LAND) {
            test(countryName(l.code), l.code)
            val en = try {
                Locale.Builder().setRegion(l.code).build().getDisplayCountry(Locale.ENGLISH)
            } catch (_: Exception) {
                ""
            }
            test(en, l.code)
        }
        for (c in online) test(c.name, c.code.uppercase(Locale.ROOT))
        val out = ArrayList<CountryInfo>(limit)
        for (c in starts) {
            if (out.size >= limit) break
            out.add(CountryInfo(c, countryName(c)))
        }
        for (c in has) {
            if (out.size >= limit) break
            if (c !in starts) out.add(CountryInfo(c, countryName(c)))
        }
        return out
    }

    private fun encode(s: String): String =
        java.net.URLEncoder.encode(s, "UTF-8")
}

/**
 * Точка станции на глобусе: свои координаты, иначе центр страны с детерминированным
 * разбросом ±1.5° (чтобы маркеры одной страны не слипались). null — привязать не к чему.
 */
fun RadioStation.mapLatLon(): Pair<Float, Float>? {
    val la = lat
    val lo = lon
    if (la != null && lo != null && (la != 0.0 || lo != 0.0)) return la.toFloat() to lo.toFloat()
    val c = RadioBrowserApi.centerOf(countryCode) ?: return null
    val h = id.hashCode()
    val jLat = (((h and 0xFF) / 255f) - 0.5f) * 3f
    val jLon = ((((h shr 8) and 0xFF) / 255f) - 0.5f) * 3f
    return (c.lat + jLat).toFloat() to (c.lon + jLon).toFloat()
}

/** Обрезает строку по числу UTF-16 символов, не разрывая суррогатную пару (эмодзи/редкие иероглифы). */
fun radioTruncate(s: String, maxChars: Int): String {
    if (s.length <= maxChars) return s
    var end = maxChars.coerceAtLeast(0)
    if (end > 0 && Character.isHighSurrogate(s[end - 1])) end--
    return s.substring(0, end)
}
