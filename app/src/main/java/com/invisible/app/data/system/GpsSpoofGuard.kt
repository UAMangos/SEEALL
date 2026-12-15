package com.invisible.app.data.system

import android.content.Context
import android.location.Location
import android.location.LocationManager
import android.telephony.TelephonyManager
import kotlin.math.abs
import kotlin.math.max

/**
 * Детектор подмены GNSS (РЭБ «Lima») для экрана GPS. Каждая позиция проходит через [check] до того, как
 * её увидит остальной код: подменная точка (координаты, высота, скорость, курс) отбрасывается целиком,
 * а в основную точку попадают только сетевые координаты и последняя достоверная позиция.
 *
 * Признаки подмены:
 *  1. украинская сеть (MCC 255 либо страна оператора UA), а точка вне Украины; рядом с Лимой (Перу) — почерк «Lima»;
 *  2. спутниковая точка далеко (> 200 км) от свежей сетевой;
 *  3. резкий скачок от последней достоверной точки: больше 100 км и скорость выше 300 м/с.
 *
 * Сырой спутниковый провайдер (GPS_PROVIDER) проверяет отдельный [checkRaw]: он ничего не запоминает и ловит
 * подмену, даже когда Fused/Network продолжают отдавать настоящие координаты.
 */
class GpsSpoofGuard(context: Context) {

    private val phone = runCatching {
        context.applicationContext.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
    }.getOrNull()

    private var lastTrusted: Location? = null
    private var lastNet: Location? = null
    private val scratch = FloatArray(1)

    /** Украинская мобильная сеть: страна сети UA или MCC 255. */
    fun isUkrainianNetwork(): Boolean {
        val t = phone ?: return false
        return runCatching {
            t.networkCountryIso.equals("ua", ignoreCase = true) || t.networkOperator.orEmpty().startsWith("255")
        }.getOrDefault(false)
    }

    /**
     * Проверяет позицию. [OK] — точка достоверна и запомнена как последняя достоверная (сетевая — ещё и как сетевая);
     * [SPOOFED] — подмена; [LIMA] — подмена с почерком РЭБ «Lima». Недостоверная точка ничего не меняет в состоянии.
     */
    fun check(l: Location): Int {
        val fromNet = l.provider == LocationManager.NETWORK_PROVIDER

        // 1. страна сети и точка за пределами Украины
        if (isUkrainianNetwork() && outsideUkraine(l.latitude, l.longitude)) return classify(l)

        // 2. спутниковая точка против свежей сетевой
        if (!fromNet) {
            val n = lastNet
            if (n != null && abs(l.elapsedRealtimeNanos - n.elapsedRealtimeNanos) < NET_FRESH_NS &&
                distanceM(l.latitude, l.longitude, n.latitude, n.longitude) - n.accuracy > NET_MISMATCH_M
            ) return classify(l)
        }

        // 3. скачок от последней достоверной точки
        val prev = lastTrusted
        if (prev != null) {
            val dtS = max(1f, abs(l.elapsedRealtimeNanos - prev.elapsedRealtimeNanos) / 1_000_000_000f)
            val dM = distanceM(l.latitude, l.longitude, prev.latitude, prev.longitude) - l.accuracy - prev.accuracy
            if (dM > JUMP_MIN_M && dM / dtS > JUMP_MIN_MPS) return classify(l)
        }

        lastTrusted = l
        if (fromNet) lastNet = l
        return OK
    }

    /**
     * Проверка сырой точки LocationManager.GPS_PROVIDER, состояние детектора не меняет.
     *  1. украинская сеть (MCC 255 / страна оператора UA), а спутниковая точка вне Украины (Лима, Перу — почерк «Lima»);
     *  2. резкий скачок > 500 км от настоящего положения ([lastTrusted], сетевая точка или [netRef]) не старше 15 минут.
     * Возвращает [OK], [SPOOFED] или [LIMA].
     */
    fun checkRaw(l: Location, netRef: Location? = null): Int {
        if (l.provider != LocationManager.GPS_PROVIDER) return OK
        if (isUkrainianNetwork() && outsideUkraine(l.latitude, l.longitude)) return classify(l)
        val ref = lastTrusted ?: lastNet ?: netRef ?: return OK
        val dtS = abs(l.elapsedRealtimeNanos - ref.elapsedRealtimeNanos) / 1_000_000_000f
        if (dtS > RAW_REF_MAX_S) return OK
        val dM = distanceM(l.latitude, l.longitude, ref.latitude, ref.longitude) - l.accuracy - ref.accuracy
        return if (dM > RAW_JUMP_M) classify(l) else OK
    }

    private fun classify(l: Location): Int =
        if (distanceM(l.latitude, l.longitude, LIMA_LAT, LIMA_LON) < LIMA_RADIUS_M || inPeru(l.latitude, l.longitude)) LIMA
        else SPOOFED

    private fun inPeru(lat: Double, lon: Double) = lat in -18.4..-0.03 && lon in -81.4..-68.6

    private fun outsideUkraine(lat: Double, lon: Double) = lat !in 43.5..53.0 || lon !in 21.0..41.0

    private fun distanceM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Float {
        Location.distanceBetween(lat1, lon1, lat2, lon2, scratch)
        return scratch[0]
    }

    companion object {
        const val OK = 0
        const val SPOOFED = 1
        const val LIMA = 2

        private const val LIMA_LAT = -12.05
        private const val LIMA_LON = -77.04
        private const val LIMA_RADIUS_M = 150_000f
        private const val NET_FRESH_NS = 120_000_000_000L
        private const val NET_MISMATCH_M = 200_000f
        private const val JUMP_MIN_M = 100_000f
        private const val JUMP_MIN_MPS = 300f
        private const val RAW_JUMP_M = 500_000f
        private const val RAW_REF_MAX_S = 900f
    }
}


