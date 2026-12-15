package com.invisible.app.compass

import java.util.Calendar
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.tan

/** Положение Солнца и Луны: азимуты от истинного севера, высоты в градусах, фаза 0 — новолуние, 0.5 — полнолуние. */
data class SkyState(
    val sunAz: Float,
    val sunAlt: Float,
    val moonAz: Float,
    val moonAlt: Float,
    val moonPhase: Float,
    val sunriseMs: Long?,
    val sunsetMs: Long?,
    val south: Boolean
) {
    val golden: Boolean get() = sunAlt > -4f && sunAlt < 6f
    val blue: Boolean get() = sunAlt > -6f && sunAlt <= -4f
}

/** Подсолнечная точка на Земле: широта = склонение Солнца, долгота — где Солнце сейчас в зените (восток +). */
data class SubSolar(val latDeg: Float, val lonDeg: Float)

/** Упрощённые астрономические формулы (точность около градуса), работают без сети. */
object CompassAstro {
    private const val RAD = PI / 180.0
    private const val OBLIQUITY = 23.4397 * RAD
    private const val STEP_MS = 5 * 60_000L

    /** Гринвичское звёздное время, градусы: GMST = GMST0 + GMST_RATE * d, где d — сутки от J2000.0 (12:00 UTC 01.01.2000). */
    private const val GMST0 = 280.46061837
    private const val GMST_RATE = 360.98564736629

    private class Eq(val ra: Double, val dec: Double, val dist: Double)

    private fun days(ms: Long) = ms / 86_400_000.0 - 10957.5

    private fun equatorial(l: Double, b: Double, dist: Double) = Eq(
        atan2(sin(l) * cos(OBLIQUITY) - tan(b) * sin(OBLIQUITY), cos(l)),
        asin(sin(b) * cos(OBLIQUITY) + cos(b) * sin(OBLIQUITY) * sin(l)),
        dist
    )

    private fun sun(d: Double): Eq {
        val m = (357.5291 + 0.98560028 * d) * RAD
        val c = (1.9148 * sin(m) + 0.02 * sin(2 * m) + 0.0003 * sin(3 * m)) * RAD
        // долгота перигелия растёт на 1,72° за век (0,0000471° в сутки): без этой поправки к 2026 году Солнце «отстаёт» на ~0,45°
        val perihelion = 102.9372 + 0.0000471 * d
        return equatorial(m + c + (perihelion + 180.0) * RAD, 0.0, 149_598_000.0)
    }

    private fun moon(d: Double): Eq {
        val l = (218.316 + 13.176396 * d) * RAD
        val m = (134.963 + 13.064993 * d) * RAD
        val f = (93.272 + 13.229350 * d) * RAD
        return equatorial(l + 6.289 * RAD * sin(m), 5.128 * RAD * sin(f), 385_001.0 - 20_905.0 * cos(m))
    }

    /** Азимут и высота, градусы. */
    private fun horizontal(eq: Eq, d: Double, lat: Double, lon: Double): Pair<Float, Float> {
        val h = (GMST0 + GMST_RATE * d + lon) * RAD - eq.ra
        val phi = lat * RAD
        val alt = asin(sin(phi) * sin(eq.dec) + cos(phi) * cos(eq.dec) * cos(h))
        val az = atan2(sin(h), cos(h) * sin(phi) - tan(eq.dec) * cos(phi)) + PI
        return (az / RAD).toFloat() to (alt / RAD).toFloat()
    }

    /**
     * Подсолнечная точка на момент [nowMs] (миллисекунды Unix, то есть UTC): по ней строится граница дня и ночи на глобусе.
     * Зависит только от времени, координаты пользователя и подмена GPS в расчёте не участвуют. Широта — склонение Солнца,
     * долгота — восточная положительная (на запад отрицательная): подсолнечная долгота = прямое восхождение Солнца минус
     * звёздное время в Гринвиче. Проверка: 12:00 UTC 15.12.2026 даёт 23,3° ю. ш. и 1,2° з. д. (уравнение времени
     * +5 минут), 18:00 UTC того же дня — 23,3° ю. ш. и 91,2° з. д. (Киев и вся Европа на ночной стороне).
     * Знак: восток +, поэтому с ростом времени подсолнечная долгота уменьшается (Солнце идёт на запад), а на экране
     * шейдер Земли берёт ту же систему (lon = atan(y, x), восток вправо при севере вверху).
     */
    fun subsolar(nowMs: Long): SubSolar {
        val d = days(nowMs)
        val s = sun(d)
        var lon = s.ra / RAD - (GMST0 + GMST_RATE * d)
        lon = ((lon + 180.0) % 360.0 + 360.0) % 360.0 - 180.0
        return SubSolar((s.dec / RAD).toFloat(), lon.toFloat())
    }

    /** Подсолнечная точка прямо сейчас по системным часам (UTC), без координат пользователя. */
    fun subsolarNow(): SubSolar = subsolar(System.currentTimeMillis())

    fun compute(lat: Double, lon: Double, nowMs: Long): SkyState {
        val d = days(nowMs)
        val s = sun(d)
        val m = moon(d)
        val (sunAz, sunAlt) = horizontal(s, d, lat, lon)
        val (moonAz, moonAlt) = horizontal(m, d, lat, lon)

        val elong = acos((sin(s.dec) * sin(m.dec) + cos(s.dec) * cos(m.dec) * cos(s.ra - m.ra)).coerceIn(-1.0, 1.0))
        val inc = atan2(s.dist * sin(elong), m.dist - s.dist * cos(elong))
        val limb = atan2(
            cos(s.dec) * sin(s.ra - m.ra),
            sin(s.dec) * cos(m.dec) - cos(s.dec) * sin(m.dec) * cos(s.ra - m.ra)
        )
        val phase = 0.5 + 0.5 * inc * sign(limb) / PI

        // восход и закат за местные сутки: шаг 5 минут с линейной интерполяцией
        var t = Calendar.getInstance().apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        fun height(ms: Long): Float {
            val x = days(ms)
            return horizontal(sun(x), x, lat, lon).second + 0.833f
        }
        var rise: Long? = null
        var set: Long? = null
        var prev = height(t)
        repeat(288) {
            val next = height(t + STEP_MS)
            if ((prev < 0f) != (next < 0f)) {
                val cross = t + (STEP_MS * (prev / (prev - next))).toLong()
                if (next >= 0f) rise = cross else set = cross
            }
            prev = next
            t += STEP_MS
        }
        return SkyState(sunAz, sunAlt, moonAz, moonAlt, phase.toFloat(), rise, set, lat < 0)
    }
}


