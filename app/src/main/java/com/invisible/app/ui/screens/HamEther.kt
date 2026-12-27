package com.invisible.app.ui.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlin.math.*

/** Луч прохождения: откуда, куда (координаты глобуса) и оценка МПЧ в этом направлении, МГц. */
internal data class EtherRay(val from: Offset, val to: Offset, val muf: Float)

private data class Sonde(val lat: Double, val lon: Double, val muf: Double)

/** «ЭФИР»: прогноз прохождения по ионозондам. Данные KC2G (prop.kc2g.com) и GIRO, только некоммерческое использование. */
internal object Ether {
    var on by mutableStateOf(false)
    var rays by mutableStateOf<List<EtherRay>>(emptyList())
    var status by mutableStateOf("")

    /** Верхняя граница для SCAN в кГц; null — ограничения нет. */
    val limitKhz: Double?
        get() = if (on) rays.maxOfOrNull { it.muf }?.let { max(it * 1000.0, 7300.0) } else null

    private val http by lazy { OkHttpClient() }
    private var sondes: List<Sonde> = emptyList()
    private var loadedAt = 0L

    /** [flag] — флаг страны приёмника: прохождение считается от него (приблизительно), а не от телефона. */
    suspend fun update(flag: String?) {
        rays = emptyList()
        status = "ЭФИР: загрузка данных…"
        val now = System.currentTimeMillis()
        if (sondes.isEmpty() || now - loadedAt > 15 * 60_000L) {
            sondes = withContext(Dispatchers.IO) { runCatching { load() }.getOrDefault(emptyList()) }
            loadedAt = now
        }
        val home = flagLatLon(flag) ?: (50.45 to 30.52)
        rays = (0 until 8).mapNotNull { i ->
            val az = i * PI / 4
            // середина скачка 3000 км определяет, какая частота отразится
            val mid = move(home, az, 1500.0)
            val near = sondes.map { it to distance(mid, it.lat to it.lon) }.filter { it.second < 2500.0 }
            if (near.isEmpty()) return@mapNotNull null
            val muf = near.sumOf { it.first.muf / (it.second + 200.0) } / near.sumOf { 1.0 / (it.second + 200.0) }
            val a = fromKyiv(home.first, home.second)
            val end = move(home, az, 3000.0)
            val b = fromKyiv(end.first, end.second)
            EtherRay(Offset(a.first, a.second), Offset(b.first, b.second), muf.toFloat())
        }
        status = if (rays.isEmpty()) "ЭФИР: нет данных"
        else "Открыто примерно до ${rays.maxOf { it.muf }.roundToInt()} МГц · KC2G/GIRO"
    }

    private fun load(): List<Sonde> {
        val request = Request.Builder().url("https://prop.kc2g.com/api/stations.json")
            .header("User-Agent", "SEETOSEE/1.0").build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return emptyList()
            val list = JSONArray(response.body?.string() ?: return emptyList())
            val fresh = LocalDateTime.now(ZoneOffset.UTC).minusHours(2)
            return (0 until list.length()).mapNotNull { i ->
                runCatching {
                    val row = list.getJSONObject(i)
                    val station = row.getJSONObject("station")
                    val muf = row.optDouble("mufd")
                    val score = row.optDouble("cs", -1.0)
                    val time = LocalDateTime.parse(row.getString("time").take(19))
                    if (muf.isNaN() || muf <= 0 || (score >= 0 && score < 25) || time.isBefore(fresh)) null
                    else Sonde(station.getString("latitude").toDouble(), station.getString("longitude").toDouble(), muf)
                }.getOrNull()
            }
        }
    }

    private fun distance(a: Pair<Double, Double>, b: Pair<Double, Double>): Double {
        val p = Math.toRadians(a.first)
        val q = Math.toRadians(b.first)
        val d = Math.toRadians(b.second - a.second)
        return 6371.0 * acos((sin(p) * sin(q) + cos(p) * cos(q) * cos(d)).coerceIn(-1.0, 1.0))
    }

    private fun move(a: Pair<Double, Double>, az: Double, km: Double): Pair<Double, Double> {
        val p = Math.toRadians(a.first)
        val d = km / 6371.0
        val lat = asin(sin(p) * cos(d) + cos(p) * sin(d) * cos(az))
        val lon = Math.toRadians(a.second) + atan2(sin(az) * sin(d) * cos(p), cos(d) - sin(p) * sin(lat))
        return Math.toDegrees(lat) to Math.toDegrees(lon)
    }
}
