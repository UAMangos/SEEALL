package com.invisible.app.data.system

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Looper
import androidx.core.content.ContextCompat
import androidx.core.location.LocationListenerCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.coroutines.resume

data class WeatherData(
    val tempC: Double,
    val feelsC: Double,
    val code: Int,
    val isDay: Boolean,
    val windKmh: Double
)

data class PlaceInfo(
    val country: String,
    val countryCode: String,
    val city: String,
    val district: String
)

data class WeatherReport(
    val weather: WeatherData,
    val place: PlaceInfo?,
    val approximate: Boolean,
    /** Координаты, по которым получена погода (по ним же определяется название места). */
    val lat: Double,
    val lon: Double,
    /** true — взяты координаты GPS-навигации (они в приоритете над сетевыми и IP). */
    val fromGps: Boolean,
    /** Точность позиции в метрах, если известна. */
    val accuracyM: Float? = null
)

/**
 * Последняя найденная позиция пользователя: общая для погоды и радио.
 * [source]: GPS, NET или IP; [approximate] - примерное место по IP; [countryCode] - из названия места, если известно.
 */
data class UserFix(
    val lat: Double,
    val lon: Double,
    val accuracyM: Float?,
    val approximate: Boolean,
    val timeMs: Long,
    val source: String,
    val countryCode: String = ""
)

enum class SceneKind { Clear, PartlyCloudy, Cloudy, Fog, Rain, Snow, Thunder }

/**
 * Погода без ключей и регистрации: Open-Meteo.
 * Название места: OpenStreetMap Nominatim, запасной вариант — Geocoder телефона.
 */
object WeatherTools {

    fun sceneOf(code: Int): SceneKind = when (code) {
        0, 1 -> SceneKind.Clear
        2 -> SceneKind.PartlyCloudy
        3 -> SceneKind.Cloudy
        45, 48 -> SceneKind.Fog
        51, 53, 55, 56, 57, 61, 63, 65, 66, 67, 80, 81, 82 -> SceneKind.Rain
        71, 73, 75, 77, 85, 86 -> SceneKind.Snow
        95, 96, 99 -> SceneKind.Thunder
        else -> SceneKind.Cloudy
    }

    fun isHeavy(code: Int): Boolean = code in listOf(63, 65, 66, 67, 81, 82, 75, 86, 95, 96, 99)

    fun describe(code: Int): String = when (code) {
        0 -> "Ясно"
        1 -> "В основном ясно"
        2 -> "Переменная облачность"
        3 -> "Пасмурно"
        45 -> "Туман"
        48 -> "Изморозный туман"
        51 -> "Лёгкая морось"
        53 -> "Морось"
        55 -> "Сильная морось"
        56, 57 -> "Ледяная морось"
        61 -> "Небольшой дождь"
        63 -> "Дождь"
        65 -> "Сильный дождь"
        66, 67 -> "Ледяной дождь"
        71 -> "Небольшой снег"
        73 -> "Снег"
        75 -> "Сильный снегопад"
        77 -> "Снежная крупа"
        80 -> "Небольшие ливни"
        81 -> "Ливни"
        82 -> "Сильные ливни"
        85 -> "Снежные заряды"
        86 -> "Сильные снежные заряды"
        95 -> "Гроза"
        96, 99 -> "Гроза с градом"
        else -> "Погода неизвестна"
    }

    /** Флаг страны из двухбуквенного кода (UA -> флаг Украины). */
    fun flagEmoji(countryCode: String): String {
        val cc = countryCode.trim().uppercase()
        if (cc.length != 2 || !cc.all { it in 'A'..'Z' }) return "🌍"
        val sb = StringBuilder()
        for (ch in cc) {
            sb.appendCodePoint(0x1F1E6 + (ch - 'A'))
        }
        return sb.toString()
    }

    /** Определяет позицию, погоду и название места. Бросает IllegalStateException с понятным текстом. */
    suspend fun load(context: Context): WeatherReport = withContext(Dispatchers.IO) {
        val loc = findLocation(context)
        val lat: Double
        val lon: Double
        var approx = false
        var fromGps = false
        var accuracy: Float? = null
        if (loc != null) {
            lat = loc.latitude
            lon = loc.longitude
            fromGps = loc.provider == LocationManager.GPS_PROVIDER ||
                (loc.provider == FUSED_PROVIDER && loc.hasAccuracy() && loc.accuracy <= 100f)
            accuracy = if (loc.hasAccuracy()) loc.accuracy else null
        } else {
            val ip = ipLocation()
                ?: throw IllegalStateException(
                    "Не удалось определить местоположение. Включите геолокацию и проверьте интернет."
                )
            lat = ip.first
            lon = ip.second
            approx = true
        }
        val weather = fetchWeather(lat, lon)
            ?: throw IllegalStateException(
                "Не удалось получить погоду. Проверьте интернет и нажмите «Обновить»."
            )
        val place = fetchPlace(context, lat, lon)
        saveFix(
            context,
            UserFix(lat, lon, accuracy, approx, System.currentTimeMillis(), if (approx) "IP" else if (fromGps) "GPS" else "NET", place?.countryCode.orEmpty())
        )
        WeatherReport(weather, place, approx, lat, lon, fromGps, accuracy)
    }

    // ---------- общая позиция пользователя (погода и радио) ----------

    private const val FIX_PREFS = "user_fix"

    private fun saveFix(context: Context, f: UserFix) {
        try {
            context.getSharedPreferences(FIX_PREFS, Context.MODE_PRIVATE).edit()
                .putString("lat", f.lat.toString())
                .putString("lon", f.lon.toString())
                .putFloat("acc", f.accuracyM ?: -1f)
                .putBoolean("approx", f.approximate)
                .putLong("time", f.timeMs)
                .putString("src", f.source)
                .putString("cc", f.countryCode)
                .apply()
        } catch (_: Exception) {
        }
    }

    /** Последняя сохранённая позиция не старше [maxAgeMs]; без сети и ожидания. null - нет или устарела. */
    fun cachedFix(context: Context, maxAgeMs: Long): UserFix? {
        return try {
            val p = context.getSharedPreferences(FIX_PREFS, Context.MODE_PRIVATE)
            val lat = p.getString("lat", null)?.toDoubleOrNull() ?: return null
            val lon = p.getString("lon", null)?.toDoubleOrNull() ?: return null
            val t = p.getLong("time", 0L)
            if (System.currentTimeMillis() - t > maxAgeMs) return null
            val acc = p.getFloat("acc", -1f)
            UserFix(lat, lon, if (acc >= 0f) acc else null, p.getBoolean("approx", false), t, p.getString("src", "") ?: "", p.getString("cc", "") ?: "")
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Находит позицию тем же способом, что погода (без запроса погоды): GPS-экран, Fused, GPS/сеть, недавняя последняя;
     * если ничего нет - примерное место по IP. Результат сохраняется для [cachedFix]. null - место не определено.
     */
    suspend fun locateFix(context: Context): UserFix? = withContext(Dispatchers.IO) {
        val loc = findLocation(context)
        val now = System.currentTimeMillis()
        val fix = if (loc != null) {
            val gps = loc.provider == LocationManager.GPS_PROVIDER ||
                (loc.provider == FUSED_PROVIDER && loc.hasAccuracy() && loc.accuracy <= 100f)
            UserFix(loc.latitude, loc.longitude, if (loc.hasAccuracy()) loc.accuracy else null, false, now, if (gps) "GPS" else "NET")
        } else {
            // позиции нет: лучше недавняя реальная точка из кэша, чем примерное место по IP
            val saved = cachedFix(context, 24L * 60L * 60L * 1000L)
            if (saved != null && !saved.approximate) return@withContext saved
            val ip = ipLocation() ?: return@withContext null
            UserFix(ip.first, ip.second, null, true, now, "IP")
        }
        // страну из прошлого кэша переносим, если точка почти та же (экономит запрос названия места)
        val old = cachedFix(context, 24L * 60L * 60L * 1000L)
        val withCc = if (old != null && old.countryCode.isNotBlank() &&
            kotlin.math.abs(old.lat - fix.lat) < 0.5 && kotlin.math.abs(old.lon - fix.lon) < 0.5
        ) fix.copy(countryCode = old.countryCode) else fix
        // примерное место по IP не затирает более точную сохранённую точку
        if (!withCc.approximate || old == null || old.approximate) saveFix(context, withCc)
        withCc
    }

    // ---------- местоположение ----------

    /** Допустимый возраст позиции GPS-экрана и последней известной сетевой позиции. */
    private const val GPS_MAX_AGE_MS = 10L * 60L * 1000L
    private const val NET_MAX_AGE_MS = 5L * 60L * 1000L

    private const val FUSED_PROVIDER = "fused"

    /**
     * Координаты для погоды. Порядок от самого точного к грубому:
     *  1) свежая точная позиция, которую получил экран «GPS»;
     *  2) новое измерение Google Fused (высокая точность при ACCESS_FINE_LOCATION);
     *  3) новое измерение датчика GPS, затем сети;
     *  4) последняя известная позиция не старше 5 минут, затем позиция GPS-экрана не старше 30 минут.
     * Устаревшие позиции (часы назад) больше не используются: раньше из-за них показывался чужой город.
     */
    @SuppressLint("MissingPermission")
    private suspend fun findLocation(context: Context): Location? {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
        val fine = ContextCompat.checkSelfPermission(
            context, android.Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val now = System.currentTimeMillis()

        // 1. свежая точная позиция GPS-экрана
        GpsFixStore.fresh(GPS_MAX_AGE_MS)?.let { if (it.hasAccuracy() && it.accuracy <= 150f) return it }

        // 2. новое измерение через Fused
        fusedCurrent(context, fine, 9000L)?.let { return it }

        // 3. датчики напрямую
        fun enabled(p: String) = try {
            lm.isProviderEnabled(p)
        } catch (_: Exception) {
            false
        }
        if (fine && enabled(LocationManager.GPS_PROVIDER)) {
            freshFix(lm, LocationManager.GPS_PROVIDER, 7000L)?.let { return it }
        }
        if (enabled(LocationManager.NETWORK_PROVIDER)) {
            freshFix(lm, LocationManager.NETWORK_PROVIDER, 5000L)?.let { return it }
        }

        // 4. последние известные: только недавние
        var best: Location? = null
        val providers = try {
            lm.getProviders(true)
        } catch (_: Exception) {
            emptyList<String>()
        }
        for (p in providers) {
            try {
                val l = lm.getLastKnownLocation(p) ?: continue
                if (now - l.time <= NET_MAX_AGE_MS && (best == null || l.accuracy < best.accuracy)) best = l
            } catch (_: Exception) {
            }
        }
        if (best != null) return best
        return GpsFixStore.fresh(30L * 60L * 1000L)
    }

    /** Новое измерение через Google Fused Location (с тайм-аутом); null, если не вышло. */
    @SuppressLint("MissingPermission")
    private suspend fun fusedCurrent(context: Context, fine: Boolean, timeoutMs: Long): Location? {
        return try {
            val client = LocationServices.getFusedLocationProviderClient(context)
            val cts = CancellationTokenSource()
            val prio = if (fine) Priority.PRIORITY_HIGH_ACCURACY else Priority.PRIORITY_BALANCED_POWER_ACCURACY
            withTimeoutOrNull(timeoutMs) {
                suspendCancellableCoroutine<Location?> { cont ->
                    cont.invokeOnCancellation { cts.cancel() }
                    client.getCurrentLocation(prio, cts.token)
                        .addOnSuccessListener { l -> if (cont.isActive) cont.resume(l) }
                        .addOnFailureListener { if (cont.isActive) cont.resume(null) }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun freshFix(lm: LocationManager, provider: String, timeoutMs: Long): Location? {
        var listener: LocationListenerCompat? = null
        try {
            return withTimeoutOrNull(timeoutMs) {
                suspendCancellableCoroutine<Location?> { cont ->
                    val l = object : LocationListenerCompat {
                        override fun onLocationChanged(loc: Location) {
                            if (cont.isActive) cont.resume(loc)
                        }
                    }
                    listener = l
                    lm.requestLocationUpdates(provider, 0L, 0f, l, Looper.getMainLooper())
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return null
        } finally {
            val l = listener
            if (l != null) {
                try {
                    lm.removeUpdates(l)
                } catch (_: Exception) {
                }
            }
        }
    }

    /** Запасной вариант: примерное место по IP. */
    private fun ipLocation(): Pair<Double, Double>? {
        val body = httpGet("https://ipwho.is/") ?: return null
        return try {
            val o = JSONObject(body)
            if (!o.optBoolean("success", false)) null
            else Pair(o.getDouble("latitude"), o.getDouble("longitude"))
        } catch (_: Exception) {
            null
        }
    }

    // ---------- погода ----------

    private fun fetchWeather(lat: Double, lon: Double): WeatherData? {
        val url = "https://api.open-meteo.com/v1/forecast?latitude=" +
            String.format(Locale.US, "%.4f", lat) +
            "&longitude=" + String.format(Locale.US, "%.4f", lon) +
            "&current=temperature_2m,apparent_temperature,weather_code,is_day,wind_speed_10m" +
            "&timezone=auto"
        val body = httpGet(url) ?: return null
        return try {
            val c = JSONObject(body).getJSONObject("current")
            WeatherData(
                tempC = c.getDouble("temperature_2m"),
                feelsC = c.optDouble("apparent_temperature", c.getDouble("temperature_2m")),
                code = c.getInt("weather_code"),
                isDay = c.optInt("is_day", 1) == 1,
                windKmh = c.optDouble("wind_speed_10m", 0.0)
            )
        } catch (_: Exception) {
            null
        }
    }

    // ---------- название места ----------

    private fun fetchPlace(context: Context, lat: Double, lon: Double): PlaceInfo? =
        nominatim(lat, lon) ?: geocoder(context, lat, lon)

    private fun firstNonBlank(o: JSONObject, vararg keys: String): String {
        for (k in keys) {
            val v = o.optString(k, "").trim()
            if (v.isNotEmpty()) return v
        }
        return ""
    }

    private fun nominatim(lat: Double, lon: Double): PlaceInfo? {
        val url = "https://nominatim.openstreetmap.org/reverse?format=jsonv2" +
            "&lat=" + String.format(Locale.US, "%.5f", lat) +
            "&lon=" + String.format(Locale.US, "%.5f", lon) +
            "&zoom=14&addressdetails=1&accept-language=ru"
        val body = httpGet(url) ?: return null
        return try {
            val a = JSONObject(body).optJSONObject("address") ?: return null
            val country = a.optString("country", "")
            val code = a.optString("country_code", "").uppercase()
            val city = firstNonBlank(a, "city", "town", "village", "municipality", "hamlet", "state")
            var district = firstNonBlank(a, "city_district", "suburb", "borough", "district", "county", "state_district")
            if (district == city) district = ""
            if (country.isBlank() && city.isBlank()) null
            else PlaceInfo(country, code, city, district)
        } catch (_: Exception) {
            null
        }
    }

    private fun geocoder(context: Context, lat: Double, lon: Double): PlaceInfo? {
        if (!Geocoder.isPresent()) return null
        return try {
            @Suppress("DEPRECATION")
            val list = Geocoder(context, Locale("ru")).getFromLocation(lat, lon, 1)
            val a = list?.firstOrNull() ?: return null
            val city = a.locality ?: a.subAdminArea ?: ""
            var district = a.subLocality ?: a.subAdminArea ?: ""
            if (district == city) district = ""
            PlaceInfo(a.countryName ?: "", a.countryCode ?: "", city, district)
        } catch (_: Exception) {
            null
        }
    }

    // ---------- сеть ----------

    private fun httpGet(url: String): String? = try {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10000
        c.readTimeout = 10000
        c.setRequestProperty("User-Agent", "InvisibleApp/1.0 (Android; personal use)")
        c.setRequestProperty("Accept-Language", "ru")
        try {
            if (c.responseCode in 200..299) c.inputStream.bufferedReader().use { it.readText() } else null
        } finally {
            c.disconnect()
        }
    } catch (_: Exception) {
        null
    }
}
