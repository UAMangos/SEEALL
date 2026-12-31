package com.invisible.app.ui.screens

import android.content.Context
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

internal data class Station(val name: String, val url: String, val freq: Float)

internal data class Land(val code: String, val flag: String, val title: String)

/** Страны онлайн-эфира: код для Radio Browser. GB — вся Великобритания. */
internal val LANDS = listOf(
    Land("UA", "🇺🇦", "Украина"), Land("US", "🇺🇸", "США"), Land("GB", "🇬🇧", "Англия"), Land("IE", "🇮🇪", "Ирландия"),
    Land("DE", "🇩🇪", "Германия"), Land("CN", "🇨🇳", "Китай"), Land("JP", "🇯🇵", "Япония"), Land("KR", "🇰🇷", "Корея"),
    Land("RU", "🇷🇺", "Россия")
)

/** Одна станция с разными битрейтами и кодеками считается одной. */
internal fun stationKey(name: String): String = name.lowercase()
    .replace(Regex("""[\(\[][^\)\]]*(kbps|kb/s|\d+k|mp3|aac|ogg|hq)[^\)\]]*[\)\]]"""), " ")
    .replace(Regex("""\b(\d+ ?(kbps|kb/s|k)|mp3|aac\+?|ogg|hq)(?![\p{L}\d])"""), " ")
    .replace(Regex("""[^\p{L}\p{N}]+"""), " ").trim()
    .ifEmpty { name }

internal data class Kiwi(val country: String, val name: String, val url: String)

internal const val MY_RECEIVERS = "Мои"
internal val COUNTRIES = KiwiDirectory.REGIONS + listOf("США", MY_RECEIVERS)
internal val COUNTRY_FLAGS = mapOf(
    "Украина" to "🇺🇦", "Польша" to "🇵🇱", "Румыния" to "🇷🇴", "Литва/Латвия" to "🇱🇹🇱🇻",
    "Финляндия" to "🇫🇮", "Германия" to "🇩🇪", "США" to "🇺🇸", MY_RECEIVERS to "📡"
)

/** Адреса из открытых каталогов и от пользователя; доступность проверяется при открытии списка. */
internal val KIWIS = listOf(
    Kiwi("Украина", "UR5VIB · центр Украины", "http://kiwi.24x7.hk:8073"),
    Kiwi("Польша", "Варшава", "http://warszawa.proxy.kiwisdr.com:8073"),
    Kiwi("Польша", "okno", "http://okno.ddns.net:8073"),
    Kiwi("Польша", "SP7WK", "http://sp7wk.proxy.kiwisdr.com:8073"),
    Kiwi("США", "alex", "http://alex.proxy.kiwisdr.com:8073"),
    Kiwi("США", "Jim Lill", "http://jimlill.com:8073"),
    Kiwi("США", "sdr.ddns", "http://sdr.ddns.net:8073"),
    Kiwi("США", "AB9MQ", "http://ab9mq.hopto.org:8073"),
    Kiwi("Германия", "DJ9FBA", "http://dj9fba.proxy.kiwisdr.com:8073"),
    Kiwi("Румыния", "Дорохой", "http://kiwisdr-dorohoi.ddns.net:8073")
)

internal class RadioStore(context: Context) {
    private val prefs = context.getSharedPreferences("retro_radio", Context.MODE_PRIVATE)
    private val http = OkHttpClient.Builder().callTimeout(8, TimeUnit.SECONDS).build()

    private fun get(url: String): String =
        http.newCall(Request.Builder().url(url).header("User-Agent", "SEEALL/1.0").build()).execute().use {
            check(it.isSuccessful)
            it.body!!.string()
        }

    private fun isWeb(url: String) = url.startsWith("http://") || url.startsWith("https://")

    private fun parse(json: String): List<Station> {
        val a = JSONArray(json)
        val found = (0 until a.length()).map { a.getJSONObject(it) }
            .map { it.optString("name").trim() to it.optString("url_resolved") }
            .filter { isWeb(it.second) }.distinctBy { it.second }.distinctBy { stationKey(it.first) }
        // у онлайн-потоков нет своей частоты: берём из названия или расставляем по шкале
        return found.mapIndexed { i, (name, url) ->
            val named = Regex("""\b(8[789]|9\d|10[0-7])[.,]\d\b""").find(name)?.value?.replace(',', '.')?.toFloat()
            Station(name, url, named ?: (87.5f + 20.5f * i / maxOf(1, found.size)))
        }.sortedBy { it.freq }
    }

    private fun cacheKey(code: String) = if (code == "UA") "cache" else "cache_$code"

    var land: Land
        get() = LANDS.firstOrNull { it.code == prefs.getString("land", "UA") } ?: LANDS.first()
        set(value) = prefs.edit().putString("land", value.code).apply()

    fun cached(code: String): List<Station> = runCatching { parse(prefs.getString(cacheKey(code), "[]")!!) }.getOrDefault(emptyList())

    fun load(code: String): List<Station>? {
        for (host in listOf("de1", "de2", "all")) {
            val list = runCatching {
                val json = get("https://$host.api.radio-browser.info/json/stations/search?countrycode=$code&hidebroken=true&order=clickcount&reverse=true&limit=150")
                parse(json).also { if (it.isNotEmpty()) prefs.edit().putString(cacheKey(code), json).apply() }
            }.getOrNull()
            if (!list.isNullOrEmpty()) return list
        }
        return null
    }

    fun mine(): List<Station> = runCatching {
        val a = JSONArray(prefs.getString("mine", "[]"))
        (0 until a.length()).map { a.getJSONObject(it) }
            .map { Station(it.getString("name"), it.getString("url"), it.optDouble("freq", 100.0).toFloat()) }
    }.getOrDefault(emptyList())

    fun addMine(url: String): Station? {
        if (!isWeb(url)) return null
        val station = Station("Моя волна ${mine().size + 1}", url, 100f)
        val a = JSONArray(prefs.getString("mine", "[]"))
        a.put(JSONObject().put("name", station.name).put("url", url).put("freq", station.freq.toDouble()))
        prefs.edit().putString("mine", a.toString()).apply()
        return station
    }

    /** Не открывшиеся станции: «время|адрес». Через 3 дня даём им новый шанс. */
    var dead: Map<String, Long>
        get() = prefs.getStringSet("dead", emptySet())!!
            .mapNotNull { e -> e.substringBefore('|').toLongOrNull()?.let { e.substringAfter('|') to it } }
            .filter { System.currentTimeMillis() - it.second < 3 * 86_400_000L }.toMap()
        set(value) = prefs.edit().putStringSet("dead", value.map { "${it.value}|${it.key}" }.toSet()).apply()

    var favorites: Set<String>
        get() = prefs.getStringSet("fav", emptySet())!!.toSet()
        set(value) = prefs.edit().putStringSet("fav", value).apply()

    fun myReceivers(): List<Kiwi> = runCatching {
        val a = JSONArray(prefs.getString("receivers", "[]"))
        (0 until a.length()).map { Kiwi(MY_RECEIVERS, hostOf(a.getString(it)), a.getString(it)) }
    }.getOrDefault(emptyList())

    private fun hostOf(url: String) = url.substringAfter("://").trimEnd('/')

    fun saveReceivers(list: List<Kiwi>) =
        prefs.edit().putString("receivers", JSONArray(list.map { it.url }).toString()).apply()

    /** «адрес:порт» или полная ссылка; принимаются только http и https. */
    fun receiver(text: String): Kiwi? {
        val raw = text.trim()
        val url = if ("://" in raw) raw else "http://$raw"
        val host = runCatching { java.net.URI(url) }.getOrNull()?.takeIf { it.scheme == "http" || it.scheme == "https" }?.host
        return if (host == null || "." !in host) null else Kiwi(MY_RECEIVERS, hostOf(url), url)
    }

    /** Узлы из каталога, сохранённые после «Обновить список узлов». */
    fun nodes(): List<Kiwi> = runCatching {
        val a = JSONArray(prefs.getString("nodes", "[]"))
        (0 until a.length()).map { a.getJSONObject(it) }
            .map { Kiwi(it.getString("country"), it.getString("name"), it.getString("url")) }
    }.getOrDefault(emptyList())

    fun saveNodes(list: List<Kiwi>) = prefs.edit().putString("nodes", JSONArray(list.map {
        JSONObject().put("country", it.country).put("name", it.name).put("url", it.url)
    }).toString()).apply()

    private val quick = http.newBuilder().callTimeout(2, TimeUnit.SECONDS).build()

    fun status(kiwi: Kiwi): String = runCatching {
        val request = Request.Builder().url("${kiwi.url.substringBefore('?').trimEnd('/')}/status").header("User-Agent", "SEEALL/1.0").build()
        quick.newCall(request).execute().use { response ->
            // читаем не больше 8 КБ: адрес мог ввести пользователь
            val map = response.peekBody(8192).string().lines().associate { it.substringBefore('=') to it.substringAfter('=', "") }
            when {
                map["offline"] == "yes" || map["status"] == "offline" -> "не в сети"
                "users_max" !in map -> "сервер отвечает, мест не видно"
                (map["users"]?.toIntOrNull() ?: 0) >= (map["users_max"]?.toIntOrNull() ?: 1) -> "занят"
                else -> "свободен"
            }
        }
    }.getOrDefault("не в сети")
}
