package com.invisible.app.ui.screens

import android.os.SystemClock
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

internal data class HamSpot(val khz: Double, val label: String)

private val PHONE = listOf(3600.0..3800.0, 7050.0..7200.0, 14100.0..14350.0)

/** Участки поиска каждого режима, кГц, по порядку; шаг SCAN — 5 кГц. */
private val RANGES = mapOf(
    "lsb" to listOf(3600..3800, 7050..7200),
    "usb" to listOf(14100..14350),
    "am" to listOf(5900..6200, 7200..7450, 9400..9900, 11600..12100, 15100..15800)
)

internal fun inRange(mode: String, khz: Double) = RANGES.getValue(mode).any { khz >= it.first && khz <= it.last }

internal fun rangeStart(mode: String) = RANGES.getValue(mode).first().first.toDouble()

/** Следующая частота вверх; после конца последнего участка — снова с начала. */
internal fun nextStep(mode: String, from: Double): Double =
    RANGES.getValue(mode).flatMap { it step 5 }.firstOrNull { it > from }?.toDouble() ?: rangeStart(mode)

/** Режим для частоты, введённой вручную. */
internal fun modeFor(khz: Double) = if (inRange("am", khz) && !inRange("lsb", khz)) "am" else sideband(khz)

/** Свежие голосовые споты HamQTH; сервис просит спрашивать не чаще раза в 15 с. */
internal class HamSpots {
    private val http = OkHttpClient.Builder().callTimeout(8, TimeUnit.SECONDS).build()
    private var cache = emptyList<HamSpot>()
    private var loaded = 0L

    /** Вызывать с Dispatchers.IO. Нет сети или спотов — пустой список. */
    fun load(): List<HamSpot> {
        val now = SystemClock.elapsedRealtime()
        if (cache.isNotEmpty() && now - loaded < 60_000) return cache
        val fresh = runCatching {
            val request = Request.Builder().url("https://www.hamqth.com/api/v2/spots?bands=80M,40M,20M&modes=SSB&limit=100")
                .header("User-Agent", "SEEALL/1.0").build()
            http.newCall(request).execute().use { response ->
                check(response.isSuccessful)
                val array = JSONObject(response.peekBody(256 * 1024).string()).getJSONArray("spots")
                (0 until array.length()).map { array.getJSONObject(it) }.mapNotNull { s ->
                    val khz = s.optDouble("freq")
                    if (PHONE.none { khz in it }) null
                    else HamSpot(khz, s.optString("dxcall").filter { it.isLetterOrDigit() || it == '/' }.take(14))
                }.distinctBy { (it.khz * 2).toInt() }.take(30)
            }
        }.getOrDefault(emptyList())
        loaded = now
        cache = fresh
        return fresh
    }
}
