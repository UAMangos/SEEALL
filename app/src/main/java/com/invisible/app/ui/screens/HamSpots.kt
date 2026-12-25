package com.invisible.app.ui.screens

import android.os.SystemClock
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

internal data class HamSpot(val khz: Double, val label: String)

private val PHONE = listOf(3600.0..3800.0, 7050.0..7200.0, 14100.0..14350.0)

internal val PRESET_SPOTS = listOf(3650, 3675, 3690, 3705, 3720, 7055, 7080, 7095, 7110, 7120, 14150, 14175, 14195, 14200, 14220)
    .map { HamSpot(it.toDouble(), "пресет") }

/** Свежие голосовые споты HamQTH; сервис просит спрашивать не чаще раза в 15 с. */
internal class HamSpots {
    private val http = OkHttpClient.Builder().callTimeout(8, TimeUnit.SECONDS).build()
    private var cache = emptyList<HamSpot>()
    private var loaded = 0L

    /** Вызывать с Dispatchers.IO. Нет сети или спотов — отдаёт пресеты. */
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
        return fresh.ifEmpty { PRESET_SPOTS }
    }
}
