package com.invisible.app.ui.screens

import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/**
 * Публичный каталог KiwiSDR через HTTPS-зеркало AetherSDR: автор KiwiSDR просит
 * приложения не парсить kiwisdr.com напрямую. Запрос только по кнопке.
 */
internal object KiwiDirectory {
    private const val URL = "https://cdn.aethersdr.com/kiwi.json"
    private const val LIMIT = 4L * 1024 * 1024
    private const val PER_REGION = 6

    /** Порядок важен: это порядок каскадной проверки. */
    val REGIONS = listOf("Украина", "Польша", "Румыния", "Литва/Латвия", "Финляндия", "Германия")

    private val HOST = Regex("[A-Za-z0-9-]+(\\.[A-Za-z0-9-]+)+")
    private val PRIVATE = Regex("(10|127|0|169\\.254|192\\.168|172\\.(1[6-9]|2\\d|3[01]))\\..*|.*\\.(local|lan|localhost)")

    private fun region(lat: Double, lon: Double): String? = when {
        lat in 49.0..54.9 && lon in 14.1..23.5 -> "Польша"
        lat in 43.6..48.3 && lon in 22.0..29.7 -> "Румыния"
        lat in 53.9..58.1 && lon in 21.0..28.0 -> "Литва/Латвия"
        lat in 59.8..70.1 && lon in 20.5..31.6 -> "Финляндия"
        lat in 47.3..55.0 && lon in 5.9..15.0 -> "Германия"
        lat in 44.3..52.4 && lon in 22.1..40.2 -> "Украина"
        else -> null
    }

    /** Только http, доменное имя или публичный адрес; путь и логин отбрасываются вместе с записью. */
    private fun clean(url: String): String? {
        val uri = runCatching { java.net.URI(url.trim().trimEnd('/')) }.getOrNull() ?: return null
        val host = uri.host ?: return null
        if (uri.scheme != "http" || uri.userInfo != null || !uri.path.isNullOrEmpty() || uri.query != null) return null
        if (!HOST.matches(host) || PRIVATE.matches(host.lowercase())) return null
        val port = if (uri.port > 0) uri.port else if (host.endsWith(".proxy.kiwisdr.com")) 8073 else 80
        return if (port == 80 || port >= 1024) "http://$host:$port" else null
    }

    fun parse(json: String): List<Kiwi> {
        val array = JSONObject(json).getJSONArray("receivers")
        val found = ArrayList<Pair<Int, Kiwi>>()
        for (i in 0 until array.length()) {
            val r = array.optJSONObject(i) ?: continue
            // ext_api = 0 или не указан: владелец не разрешил сторонние приложения
            if (r.optInt("ext_api", 0) <= 0 || r.optBoolean("offline") || r.optString("status") == "offline") continue
            val gps = r.optJSONArray("gps") ?: continue
            val place = r.optString("loc")
            if (place.contains("Russia", true) || place.contains("Belarus", true)) continue
            val country = region(gps.optDouble(0), gps.optDouble(1)) ?: continue
            val url = clean(r.optString("url")) ?: continue
            val name = r.optString("name").filter { it.isLetterOrDigit() || it in " .,-_/()|" }.trim().take(36)
            val free = r.optInt("users") < r.optInt("users_max")
            val score = (if (free) 1000 else 0) + r.optInt("snr_hf") + (if (name.contains("UR5VIB", true)) 2000 else 0)
            found.add(score to Kiwi(country, name.ifEmpty { url.substringAfter("://") }, url))
        }
        return REGIONS.flatMap { region ->
            found.filter { it.second.country == region }.sortedByDescending { it.first }.take(PER_REGION).map { it.second }
        }.distinctBy { it.url }
    }

    /** Вызывать с Dispatchers.IO. null — не получилось, прежний список остаётся. */
    fun download(): List<Kiwi>? = runCatching {
        val http = OkHttpClient.Builder().callTimeout(15, TimeUnit.SECONDS).followSslRedirects(false).build()
        http.newCall(Request.Builder().url(URL).header("User-Agent", "SEEALL/1.0").build()).execute().use { response ->
            check(response.isSuccessful)
            val body = response.peekBody(LIMIT + 1)
            check(body.contentLength() <= LIMIT)
            parse(body.string()).ifEmpty { null }
        }
    }.getOrNull()
}
