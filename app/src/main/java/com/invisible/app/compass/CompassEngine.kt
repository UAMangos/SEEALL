package com.invisible.app.compass

import android.hardware.GeomagneticField
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sin

/** Координата старше этого возраста не используется для склонения: честно показываем МАГН. */
private const val LOCATION_MAX_AGE_MS = 30L * 60L * 1000L

/** Минимальная пауза между любыми хаптик-событиями. */
private const val HAPTIC_GAP_MS = 250L

/** Кулдаун коллбэка onMagneticAnomaly. */
private const val ANOMALY_COOLDOWN_MS = 8000L

private const val TWO_PI = 6.2831855f

/** Минимальная скорость GNSS, при которой курс движения считается уверенным. */
private const val GNSS_MIN_SPEED_MPS = 1.5f
private const val GNSS_MAX_AGE_MS = 5000L

/**
 * Вся математика Compass: один раз за кадр читает [CompassReading] и считает состояния для всех режимов.
 * Фильтры углов работают только через (sin, cos) и atan2, шаг по dt: k = 1 - exp(-dt / tau),
 * поэтому поведение не зависит от частоты кадров (90 / 120 Гц).
 * Для отрисовки наружу торчат обычные поля; единственное snapshot-состояние — [frame].
 */
class CompassEngine(private val reading: CompassReading) {

    /** Тик кадра: Canvas читает его в фазе отрисовки, поэтому recomposition от угла не происходит. */
    var frame by mutableIntStateOf(0)
        private set

    // ---------- события наружу ----------
    var onCardinalTick: (() -> Unit)? = null
    var onBearingLock: (() -> Unit)? = null

    /** Чистый коллбэк для будущего Black BOX: аргумент — |B| в мкТл. Кулдаун 8 с. */
    var onMagneticAnomaly: ((Float) -> Unit)? = null

    var gnssCourse: CompassGnssCourse? = null

    // ---------- выход для отрисовки ----------
    var ready = false
    var isTrue = false

    /** Курс для «вязкого» лимба (tau 0.12 с). */
    var limbDeg = 0f

    /** Курс с лёгким сглаживанием (tau 0.06 с): табло и вход пружины. */
    var fastDeg = 0f

    /** Курс стрелки: пружина с лёгким затухающим перелётом. */
    var arrowDeg = 0f

    var rumbIdx = 0

    var levelX = 0f
    var levelY = 0f
    var levelZ = 1f

    var rateDps = 0f
    var steady = false

    var fieldUt = 0f
    var bxF = 0f
    var byF = 0f
    var inclination = 0f
    var anomaly01 = 0f
    var ring01 = 0f
    var peakPos = 0f
    var wavePhase = 0f

    var hasTarget = false
    var targetDeg = 0f
    var errDeg = 0f
    var flash = 0f

    /** Курс GNSS в текущей системе отсчёта или NaN, если метку показывать нельзя. */
    var gnssDeg = Float.NaN

    // ---------- внутреннее ----------
    private var limbS = 0f
    private var limbC = 1f
    private var fastS = 0f
    private var fastC = 1f
    private var arrowVel = 0f

    private var declination = Float.NaN
    private var locTimeMs = 0L

    private var nowMs = 0L
    private var lastHapticMs = -1_000_000L
    private var lastAnomalyMs = -1_000_000L

    private val cardArmed = BooleanArray(4)
    private var inLock = false
    private var targetIsTrue = false

    private var steadyT = 0f

    private var fieldInit = false
    private var fieldFast = 0f
    private var fieldSlow = 0f
    private var spikeArmed = true
    private var outOfNorm = false

    private var levelInit = false

    /** Принимает последнюю известную координату; null — координаты нет, показываем МАГН. */
    fun setLocation(loc: CompassLocation?) {
        if (loc == null) {
            declination = Float.NaN
            return
        }
        val alt = if (loc.altitudeM.isFinite()) loc.altitudeM.toFloat() else 0f
        declination = GeomagneticField(
            loc.latitude.coerceIn(-90.0, 90.0).toFloat(),
            loc.longitude.coerceIn(-180.0, 180.0).toFloat(),
            alt,
            System.currentTimeMillis()
        ).declination
        locTimeMs = loc.timeMs
    }

    /** Фиксирует текущий курс как цель пеленга. */
    fun lockTarget() {
        if (!ready) return
        targetDeg = limbDeg
        targetIsTrue = isTrue
        hasTarget = true
        inLock = false
    }

    fun clearTarget() {
        hasTarget = false
        inLock = false
        flash = 0f
    }

    private fun k(dt: Float, tau: Float): Float = 1f - exp(-dt / tau)

    private fun currentDeclination(): Float =
        if (!declination.isNaN() && System.currentTimeMillis() - locTimeMs <= LOCATION_MAX_AGE_MS) declination
        else Float.NaN

    private fun haptic(kind: Int) {
        if (nowMs - lastHapticMs < HAPTIC_GAP_MS) return
        lastHapticMs = nowMs
        if (kind == 0) onCardinalTick?.invoke() else onBearingLock?.invoke()
    }

    private fun fireAnomaly(valueUt: Float) {
        if (nowMs - lastAnomalyMs < ANOMALY_COOLDOWN_MS) return
        lastAnomalyMs = nowMs
        onMagneticAnomaly?.invoke(valueUt)
    }

    /** Один шаг на кадр. [dt] в секундах. */
    fun step(dt: Float) {
        nowMs = SystemClock.elapsedRealtime()
        val r = reading

        if (r.hasHeading) stepHeading(dt, r)
        if (ready) {
            stepBearing(dt)
            stepCardinals()
        }
        stepLevel(dt, r)
        stepRate(dt, r)
        stepField(dt, r)
        stepGnss()

        frame = frame + 1
    }

    private fun stepHeading(dt: Float, r: CompassReading) {
        val decl = currentDeclination()
        val az: Float
        if (r.northRef == NorthRef.TRUE) {
            az = r.azimuthDeg
            isTrue = true
        } else if (!decl.isNaN()) {
            az = wrap360(r.azimuthDeg + decl)
            isTrue = true
        } else {
            az = r.azimuthDeg
            isTrue = false
        }

        val s = sin(az * DEG2RAD)
        val c = cos(az * DEG2RAD)

        if (!ready) {
            limbS = s; limbC = c
            fastS = s; fastC = c
            limbDeg = az; fastDeg = az; arrowDeg = az
            arrowVel = 0f
            rumbIdx = sectorOf(az)
            ready = true
            return
        }

        // вязкий лимб
        val kl = k(dt, 0.12f)
        limbS += (s - limbS) * kl
        limbC += (c - limbC) * kl
        val ml = hypot(limbS, limbC)
        if (ml > 1e-4f) {
            limbS /= ml; limbC /= ml
        }
        limbDeg = wrap360(atan2(limbS, limbC) * RAD2DEG)

        // быстрый фильтр: табло, румб, вход пружины
        val kf = k(dt, 0.06f)
        fastS += (s - fastS) * kf
        fastC += (c - fastC) * kf
        val mf = hypot(fastS, fastC)
        if (mf > 1e-4f) {
            fastS /= mf; fastC /= mf
        }
        fastDeg = wrap360(atan2(fastS, fastC) * RAD2DEG)

        // пружина стрелки: недодемпфированная, перелёт около 6 %; подшаги, чтобы не зависеть от частоты кадров
        val steps = (dt / 0.005f).toInt() + 1
        val h = dt / steps
        val w0 = 11f
        val zeta = 0.68f
        var ang = arrowDeg
        var vel = arrowVel
        for (i in 0 until steps) {
            val err = angleDiff(fastDeg, ang)
            vel += (w0 * w0 * err - 2f * zeta * w0 * vel) * h
            ang += vel * h
        }
        arrowDeg = wrap360(ang)
        arrowVel = vel

        // румб с гистерезисом ±1.5° от границ сектора (сектор 22.5°)
        val off = abs(angleDiff(fastDeg, rumbIdx * 22.5f))
        if (off > 11.25f + 1.5f) rumbIdx = sectorOf(fastDeg)
    }

    private fun sectorOf(deg: Float): Int = ((deg + 11.25f) / 22.5f).toInt() % 16

    private fun stepBearing(dt: Float) {
        if (hasTarget && targetIsTrue != isTrue) clearTarget()
        if (hasTarget) {
            errDeg = angleDiff(targetDeg, limbDeg)
            val ae = abs(errDeg)
            if (!inLock && ae < 2f) {
                inLock = true
                flash = 1f
                haptic(1)
            } else if (inLock && ae > 4f) {
                inLock = false
            }
        } else {
            errDeg = 0f
        }
        flash *= exp(-dt / 0.25f)
    }

    private fun stepCardinals() {
        val idx = ((limbDeg + 45f) / 90f).toInt() % 4
        val dist = abs(angleDiff(limbDeg, idx * 90f))
        if (dist < 2f) {
            if (cardArmed[idx]) {
                cardArmed[idx] = false
                haptic(0)
            }
        } else if (dist > 5f) {
            cardArmed[idx] = true
        }
        // остальные стороны перевооружаем, когда курс далеко от них
        for (j in 0 until 4) {
            if (j != idx && abs(angleDiff(limbDeg, j * 90f)) > 5f) cardArmed[j] = true
        }
    }

    private fun stepLevel(dt: Float, r: CompassReading) {
        if (!levelInit) {
            levelX = r.levelX; levelY = r.levelY; levelZ = r.levelZ
            levelInit = true
            return
        }
        val kk = k(dt, 0.08f)
        levelX += (r.levelX - levelX) * kk
        levelY += (r.levelY - levelY) * kk
        levelZ += (r.levelZ - levelZ) * kk
    }

    private fun stepRate(dt: Float, r: CompassReading) {
        rateDps += (r.gyroDps - rateDps) * k(dt, 0.12f)
        if (rateDps < 3f) steadyT += dt else steadyT = 0f
        steady = steadyT >= 0.4f
    }

    private fun stepField(dt: Float, r: CompassReading) {
        if (!r.hasField) return
        val b = r.fieldUt
        if (!fieldInit) {
            fieldInit = true
            fieldUt = b; fieldFast = b; fieldSlow = b
            bxF = r.bxUt; byF = r.byUt
            return
        }

        val kHold = k(dt, 0.25f)
        fieldUt += (b - fieldUt) * kHold
        bxF += (r.bxUt - bxF) * kHold
        byF += (r.byUt - byF) * kHold
        val incTarget = if (b > 1f) -r.bzUt / b else 0f
        inclination += (incTarget - inclination) * k(dt, 0.4f)

        // резкий скачок: быстрая средняя против медленной
        fieldFast += (b - fieldFast) * k(dt, 0.05f)
        fieldSlow += (b - fieldSlow) * k(dt, 0.8f)
        val jump = abs(fieldFast - fieldSlow)
        if (spikeArmed && jump > 10f) {
            spikeArmed = false
            ring01 = 1f
            fireAnomaly(fieldFast)
        } else if (!spikeArmed && jump < 4f) {
            spikeArmed = true
        }

        // выход |B| за пределы земной нормы (с гистерезисом)
        if (!outOfNorm && (fieldUt < 20f || fieldUt > 75f)) {
            outOfNorm = true
            fireAnomaly(fieldUt)
        } else if (outOfNorm && fieldUt in 24f..66f) {
            outOfNorm = false
        }

        // отклонение от нормы 25–65 мкТл (центр 45, полуширина 20)
        val d = abs(fieldUt - 45f) / 20f
        val target = ((d - 0.9f) / 2.1f).coerceIn(0f, 1f)
        anomaly01 += (target - anomaly01) * k(dt, 0.3f)

        ring01 *= exp(-dt / 0.55f)

        peakPos += dt * (0.12f + 0.55f * anomaly01)
        if (peakPos >= 1f) peakPos -= 1f
        wavePhase += dt * (0.8f + 3f * anomaly01)
        if (wavePhase > TWO_PI) wavePhase -= TWO_PI
    }

    private fun stepGnss() {
        val g = gnssCourse
        gnssDeg = if (
            g != null && isTrue && ready &&
            g.speedMps >= GNSS_MIN_SPEED_MPS &&
            System.currentTimeMillis() - g.timeMs < GNSS_MAX_AGE_MS
        ) wrap360(g.bearingDeg) else Float.NaN
    }
}
