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

/** Минимальная пауза между хаптик-событиями. */
private const val HAPTIC_GAP_MS = 250L

/** Кулдаун коллбэка onMagneticAnomaly. */
private const val ANOMALY_COOLDOWN_MS = 8000L

private const val TWO_PI = 6.2831855f

/** Частицы хвоста кометы (режим «Стрелка»). */
const val TAIL_N = 160

/** Радиус острия стрелки-кометы в долях радиуса кольца: хвост рождается именно здесь. */
const val COMET_TIP_R = 0.91f

/** Входная анимация (раскрут стрелки, зажигание шкалы), вспышка на N/E/S/W, вспышка после калибровки. */
private const val INTRO_S = 1.6f
private const val CARD_FLASH_S = 0.7f
private const val CALIB_FLASH_S = 0.9f
private const val NORTH_BURST_S = 0.9f

/** «Север защёлкнулся»: вход в зону ±3°, выход за 6° (гистерезис). */
private const val NORTH_ON_DEG = 3f
private const val NORTH_OFF_DEG = 6f

/** Минимальная скорость GNSS, при которой курс движения считается уверенным. */
private const val GNSS_MIN_SPEED_MPS = 1.5f
private const val GNSS_MAX_AGE_MS = 5000L

/**
 * Вся математика Compass: один раз за кадр читает [CompassReading] и считает состояние режима «Стрелка»
 * (режим «Аврора» работает от своих датчиков), а также следит за |B| для onMagneticAnomaly. Фильтры углов работают только через (sin, cos) и atan2, шаг по dt:
 * k = 1 - exp(-dt / tau), поэтому поведение не зависит от частоты кадров (LTPO 24–120 Гц).
 * Для отрисовки наружу торчат обычные поля; единственное snapshot-состояние — [frame].
 */
class CompassEngine(private val reading: CompassReading) {

    /** Тик кадра: Canvas читает его в фазе отрисовки, поэтому recomposition от угла не происходит. */
    var frame by mutableIntStateOf(0)
        private set

    // ---------- события наружу ----------
    /** Хаптик на N/E/S/W. */
    var onCardinalTick: (() -> Unit)? = null

    /** Чистый коллбэк для будущего Black BOX: аргумент — |B| в мкТл. Кулдаун 8 с. */
    var onMagneticAnomaly: ((Float) -> Unit)? = null

    var gnssCourse: CompassGnssCourse? = null

    // ---------- выход для отрисовки: курс ----------
    var ready = false
    var isTrue = false

    /** Курс с вязкостью tau 0.12 с: хаптик N/E/S/W, «север защёлкнулся», метка GNSS. */
    var headingDeg = 0f

    /** Курс с лёгким сглаживанием (tau 0.06 с): вход пружины стрелки. */
    var fastDeg = 0f

    /** Курс стрелки: пружина с лёгким затухающим перелётом. */
    var arrowDeg = 0f

    var levelX = 0f
    var levelY = 0f
    var levelZ = 1f

    /** Курс GNSS в текущей системе отсчёта или NaN, если метку показывать нельзя. */
    var gnssDeg = Float.NaN

    // ---------- выход для отрисовки: анимации ----------
    /** Угловая скорость стрелки, °/с (знак как у arrowDeg): длина светящегося шлейфа. */
    var arrowVel = 0f
        private set

    /** 1 в момент прохода N/E/S/W, линейно падает до 0 за [CARD_FLASH_S]. */
    var cardFlash01 = 0f

    /** Входная анимация экрана, 0..1; после [INTRO_S] секунд держится на 1. */
    var intro01 = 0f

    /** Выставляется снаружи: true, пока точность магнитометра низкая. Включает анимацию калибровки. */
    var needsCalibration = false

    /** Плавная видимость анимации калибровки, 0..1. */
    var calib01 = 0f

    /** Фаза «восьмёрки», радианы. */
    var calibPhase = 0f

    /** 1 в момент, когда точность восстановилась, падает до 0 за [CALIB_FLASH_S]. */
    var calibFlash01 = 0f

    /** Наклон телефона для параллакса (экранные оси, Y вниз), медленно сглажен, примерно ±0.35. */
    var parX = 0f
    var parY = 0f

    /** Плавно 0..1, пока телефон смотрит на север в пределах ±3° (с гистерезисом). */
    var northLock01 = 0f

    /** Какая сторона света защёлкнута (0 N, 1 E, 2 S, 3 W): держит последнее значение, пока northLock01 гаснет. */
    var lockShown = 0
    private var lockIdx = -1

    /** 1 в момент «защёлки» севера, падает до 0 за [NORTH_BURST_S]. */
    var northBurst01 = 0f

    // ---------- выход для отрисовки: Солнечная система («Стрелка») ----------
    /** Общая фаза покачивания и «дыхания» (орбиты, Солнце), радианы. */
    var orbitPhase = 0f

    /** Курс каждой планеты (N, E, S, W), °: пружины с разной частотой, поэтому планеты раскачиваются как маятники. */
    val planetAng = FloatArray(4)

    /** Частицы хвоста кометы в долях радиуса циферблата (экранные оси, Y вниз). Жива, пока age < life. */
    val tailX = FloatArray(TAIL_N)
    val tailY = FloatArray(TAIL_N)
    val tailAge = FloatArray(TAIL_N)
    val tailLife = FloatArray(TAIL_N)

    // ---------- внутреннее ----------
    private val planetVel = FloatArray(4)
    private var planetInit = false
    private val tailVx = FloatArray(TAIL_N)
    private val tailVy = FloatArray(TAIL_N)
    private var tailHead = 0

    /** Радиус острия стрелки в долях радиуса кольца (меняется при зуме Земли): отсюда рождается хвост. */
    var tipR = COMET_TIP_R
    private var tailAcc = 0f
    private var rng = 0x2545F491

    private var headS = 0f
    private var headC = 1f
    private var fastS = 0f
    private var fastC = 1f
    private var introT = 0f
    private var calibWas = false
    private var northOn = false

    private var declination = Float.NaN
    private var locTimeMs = 0L

    private var nowMs = 0L
    private var lastHapticMs = -1_000_000L
    private var lastAnomalyMs = -1_000_000L

    private val cardArmed = BooleanArray(4)

    // |B| нужен только для onMagneticAnomaly
    private var fieldInit = false
    private var fieldUt = 0f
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

    private fun k(dt: Float, tau: Float): Float = 1f - exp(-dt / tau)

    private fun currentDeclination(): Float =
        if (!declination.isNaN() && System.currentTimeMillis() - locTimeMs <= LOCATION_MAX_AGE_MS) declination
        else Float.NaN

    private fun cardinalHaptic() {
        if (nowMs - lastHapticMs < HAPTIC_GAP_MS) return
        lastHapticMs = nowMs
        onCardinalTick?.invoke()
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
        if (ready) stepCardinals()
        stepLevel(dt, r)
        stepField(dt, r)
        stepGnss()
        stepFx(dt)
        stepPlanets(dt)
        stepTail(dt)
        stepOrbit(dt)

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
            headS = s; headC = c
            fastS = s; fastC = c
            headingDeg = az; fastDeg = az; arrowDeg = az
            arrowVel = 0f
            ready = true
            return
        }

        // вязкий курс: циферблат «Магнита» и хаптик
        val kl = k(dt, 0.12f)
        headS += (s - headS) * kl
        headC += (c - headC) * kl
        val ml = hypot(headS, headC)
        if (ml > 1e-4f) {
            headS /= ml; headC /= ml
        }
        headingDeg = wrap360(atan2(headS, headC) * RAD2DEG)

        // быстрый фильтр: вход пружины стрелки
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
    }

    /** Хаптик только на N/E/S/W: срабатывает в пределах 2°, перевооружается за 5°, пауза между тиками >= 250 мс. */
    private fun stepCardinals() {
        val idx = ((headingDeg + 45f) / 90f).toInt() % 4
        val dist = abs(angleDiff(headingDeg, idx * 90f))
        if (dist < 2f) {
            if (cardArmed[idx]) {
                cardArmed[idx] = false
                cardFlash01 = 1f
                cardinalHaptic()
            }
        } else if (dist > 5f) {
            cardArmed[idx] = true
        }
        // остальные стороны перевооружаем, когда курс далеко от них
        for (j in 0 until 4) {
            if (j != idx && abs(angleDiff(headingDeg, j * 90f)) > 5f) cardArmed[j] = true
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

    /** Следит за |B|: скачок и выход за земную норму вызывают onMagneticAnomaly (кулдаун 8 с). */
    private fun stepField(dt: Float, r: CompassReading) {
        if (!r.hasField) return
        val b = r.fieldUt
        if (!fieldInit) {
            fieldInit = true
            fieldUt = b; fieldFast = b; fieldSlow = b
            return
        }

        fieldUt += (b - fieldUt) * k(dt, 0.25f)

        // резкий скачок |B|: быстрая средняя против медленной (разность пропорциональна d|B|/dt)
        fieldFast += (b - fieldFast) * k(dt, 0.05f)
        fieldSlow += (b - fieldSlow) * k(dt, 0.8f)
        val jump = abs(fieldFast - fieldSlow)
        if (spikeArmed && jump > 10f) {
            spikeArmed = false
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
    }

    /** Таймеры анимаций: вход, вспышка на сторонах света, калибровка. Только числа, аллокаций нет. */
    private fun stepFx(dt: Float) {
        if (ready && introT < INTRO_S) {
            introT += dt
            intro01 = (introT / INTRO_S).coerceAtMost(1f)
        }
        if (cardFlash01 > 0f) cardFlash01 = (cardFlash01 - dt / CARD_FLASH_S).coerceAtLeast(0f)

        // калибровка: плавное появление и исчезновение; вспышка, когда точность восстановилась
        if (needsCalibration) {
            calibWas = true
        } else if (calibWas) {
            calibWas = false
            if (calib01 > 0.3f) calibFlash01 = 1f
        }
        val target = if (needsCalibration) 1f else 0f
        calib01 += (target - calib01) * k(dt, 0.3f)
        if (target == 0f && calib01 < 0.005f) calib01 = 0f
        if (calib01 > 0.005f) {
            calibPhase += dt * 2.4f
            if (calibPhase > TWO_PI) calibPhase -= TWO_PI
        }
        if (calibFlash01 > 0f) calibFlash01 = (calibFlash01 - dt / CALIB_FLASH_S).coerceAtLeast(0f)

        // параллакс: медленное сглаживание наклона (Y перевёрнут в экранную ось)
        val kp = k(dt, 0.18f)
        parX += (levelX.coerceIn(-0.35f, 0.35f) - parX) * kp
        parY += (-levelY.coerceIn(-0.35f, 0.35f) - parY) * kp

        // север защёлкнулся: ждём конца входной анимации, чтобы вспышка не совпала со стартом
        if (ready && intro01 >= 1f) {
            if (lockIdx < 0) {
                for (j in 0 until 4) {
                    if (abs(angleDiff(headingDeg, j * 90f)) <= NORTH_ON_DEG) {
                        lockIdx = j
                        lockShown = j
                        northBurst01 = 1f
                        break
                    }
                }
            } else if (abs(angleDiff(headingDeg, lockIdx * 90f)) > NORTH_OFF_DEG) {
                lockIdx = -1
            }
        }
        northLock01 += ((if (lockIdx >= 0) 1f else 0f) - northLock01) * k(dt, 0.12f)
        if (northBurst01 > 0f) northBurst01 = (northBurst01 - dt / NORTH_BURST_S).coerceAtLeast(0f)
    }

    private fun rnd(): Float {
        rng = rng xor (rng shl 13)
        rng = rng xor (rng ushr 17)
        rng = rng xor (rng shl 5)
        return (rng ushr 8) / 16777216f
    }

    /** Планеты: пружины к курсу стрелки с разными частотами и слабым затуханием, шаг по dt. */
    private fun stepPlanets(dt: Float) {
        if (!ready) return
        if (!planetInit) {
            for (p in 0 until 4) {
                planetAng[p] = arrowDeg
                planetVel[p] = 0f
            }
            planetInit = true
            return
        }
        val steps = (dt / 0.005f).toInt() + 1
        val h = dt / steps
        for (p in 0 until 4) {
            val w0 = 4.2f + 1.1f * p
            val zeta = 0.22f + 0.04f * p
            var ang = planetAng[p]
            var vel = planetVel[p]
            for (s in 0 until steps) {
                val err = angleDiff(arrowDeg, ang)
                vel += (w0 * w0 * err - 2f * zeta * w0 * vel) * h
                ang += vel * h
            }
            planetAng[p] = wrap360(ang)
            planetVel[p] = vel
        }
    }

    /**
     * Хвост кометы: кольцевой буфер из [TAIL_N] частиц. Частицы рождаются на острие стрелки и остаются
     * на месте, поэтому при повороте за острием тянется длинный след; в покое хвост короткий и уходит от Солнца.
     */
    private fun stepTail(dt: Float) {
        val drag = (1f - 1.3f * dt).coerceAtLeast(0f)
        for (i in 0 until TAIL_N) {
            if (tailAge[i] < tailLife[i]) {
                tailAge[i] += dt
                tailX[i] += tailVx[i] * dt
                tailY[i] += tailVy[i] * dt
                tailVx[i] *= drag
                tailVy[i] *= drag
            }
        }
        if (!ready || intro01 < 1f) return

        val th = -arrowDeg * DEG2RAD
        val dx = sin(th)
        val dy = -cos(th)
        tailAcc += (55f + (abs(arrowVel) * 0.5f).coerceAtMost(95f)) * dt
        var n = 0
        while (tailAcc >= 1f && n < 8) {
            tailAcc -= 1f
            n++
            val i = tailHead
            tailHead = if (i + 1 >= TAIL_N) 0 else i + 1
            tailX[i] = dx * tipR + (rnd() - 0.5f) * 0.02f
            tailY[i] = dy * tipR + (rnd() - 0.5f) * 0.02f
            // острие у самого кольца: разлёт частиц короче, чтобы хвост не вылезал за обод
            tailVx[i] = dx * 0.06f * (0.6f + rnd()) + (rnd() - 0.5f) * 0.08f
            tailVy[i] = dy * 0.06f * (0.6f + rnd()) + (rnd() - 0.5f) * 0.08f
            tailAge[i] = 0f
            tailLife[i] = 0.7f + 0.8f * rnd()
        }
        if (tailAcc >= 1f) tailAcc = 0f
    }

    /** Общая фаза покачивания планет и «дыхания» Солнца. */
    private fun stepOrbit(dt: Float) {
        orbitPhase += dt * 0.9f
        if (orbitPhase > TWO_PI) orbitPhase -= TWO_PI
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


