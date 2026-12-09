package com.invisible.app.data.system

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/** Текущая погода: температура, код WMO, осадки за последний интервал и облачность. */
data class WeatherNow(
    val tempC: Double,
    val code: Int,
    val precipMm: Double,
    val cloudPct: Int
)

/**
 * Погода для сцены с вышкой из открытого сервиса Open-Meteo (ключ не нужен, библиотеки не нужны).
 * Наружу уходят только координаты, округлённые до 0,1° (порядка 10 км), и больше ничего.
 */
object TowerWeatherTools {

    suspend fun fetch(lat: Double, lon: Double): WeatherNow? =
        withContext(Dispatchers.IO) { fetchBlocking(lat, lon) }

    private fun round01(v: Double): Double = Math.round(v * 10.0) / 10.0

    private fun fetchBlocking(lat: Double, lon: Double): WeatherNow? {
        var conn: HttpURLConnection? = null
        return try {
            val url = URL(
                String.format(
                    Locale.US,
                    "https://api.open-meteo.com/v1/forecast?latitude=%.1f&longitude=%.1f" +
                        "&current=temperature_2m,precipitation,weather_code,cloud_cover&timezone=auto",
                    round01(lat), round01(lon)
                )
            )
            conn = url.openConnection() as HttpURLConnection
            conn.connectTimeout = 7000
            conn.readTimeout = 7000
            if (conn.responseCode != 200) return null
            parse(conn.inputStream.bufferedReader().readText())
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    /** Разбор ответа сервиса; null, если нужных полей нет. */
    fun parse(json: String): WeatherNow? = try {
        val cur = JSONObject(json).getJSONObject("current")
        WeatherNow(
            tempC = cur.getDouble("temperature_2m"),
            code = cur.getInt("weather_code"),
            precipMm = cur.optDouble("precipitation", 0.0).let { if (it.isNaN()) 0.0 else it },
            cloudPct = cur.optInt("cloud_cover", 0)
        )
    } catch (_: Exception) {
        null
    }
}
