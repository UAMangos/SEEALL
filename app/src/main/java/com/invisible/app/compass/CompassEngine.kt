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

/** Кулдаун одиночной волны «Магнита» (не меньше 0.8 с, чтобы не было стробоскопа) и её длительность. */
private const val WAVE_COOLDOWN_MS = 1000L
private const val WAVE_LIFE_S = 1.0f

/** Сколько пик |B| держится на месте, прежде чем начать оползать. */
private const val PEAK_HOLD_S = 1.5f

private const val TWO_PI = 6.2831855f

/** Частицы хвоста кометы (режим «Стрелка») и длительность метеора (режим «Сфера»). */
const val TAIL_N = 160
private const val METEOR_S = 0.6f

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
 * Вся математика Compass: один раз за кадр читает [CompassReading] и считает состояния двух режимов
 * («Стрелка» и «Магнит»). Фильтры углов работают только через (sin, cos) и atan2, шаг по dt:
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

    /** Курс с вязкостью tau 0.12 с: циферблат «Магнита», хаптик N/E/S/W, метка GNSS. */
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

    /** Фаза бусин на силовых линиях «Магнита», 0..1, скорость зависит от |B| и помехи. */
    var beadPhase = 0f

    // ---------- выход для отрисовки: магнитное поле ----------
    /** true, когда пришло первое измерение магнитометра. */
    var fieldReady = false

    /** |B| и компоненты, мкТл, сглаженные (tau 0.25 с). */
    var fieldUt = 0f
    var bxF = 0f
    var byF = 0f
    var bzF = 0f

    /**
     * Направление горизонтального вектора (Bx, By) в экранных осях (Y вниз), единичный вектор.
     * Если горизонтальная составляющая почти нулевая, держится последнее уверенное значение.
     */
    var fieldDx = 1f
    var fieldDy = 0f

    /** Доля вертикальной составляющей |Bz| / |B| в [0, 1]: глубина (толщина и контраст линий). */
    var depth01 = 0f

    /** Отклонение |B| от земной нормы 25–65 мкТл, [0, 1]. */
    var anomaly01 = 0f

    /** Одиночная волна от центра: 1 в момент скачка, линейно падает до 0 за [WAVE_LIFE_S]. */
    var wave01 = 0f

    /** Пик |B|: держится [PEAK_HOLD_S], затем плавно оползает к текущему значению. */
    var peakUt = 0f

    /** Фаза течения линий, радианы. */
    var wavePhase = 0f

    // ---------- выход для отрисовки: Солнечная система («Стрелка») ----------
    /** Курс каждой планеты (N, E, S, W), °: пружины с разной частотой, поэтому планеты раскачиваются как маятники. */
    val planetAng = FloatArray(4)

    /** Частицы хвоста кометы в долях радиуса циферблата (экранные оси, Y вниз). Жива, пока age < life. */
    val tailX = FloatArray(TAIL_N)
    val tailY = FloatArray(TAIL_N)
    val tailAge = FloatArray(TAIL_N)
    val tailLife = FloatArray(TAIL_N)

    // ---------- выход для отрисовки: «Небесная сфера» ----------
    /** Выставляется снаружи: 1 — выбран режим «Сфера», 0 — любой другой. */
    var skyTarget = 0f

    /** Плавно 0..1: 0 — плоский циферблат, 1 — объёмная звёздная сфера. */
    var skyMix = 0f

    /** Суточное вращение неба вокруг Полярной звезды, радианы. */
    var skyRot = 0f

    /** Широта для высоты Полярной звезды; без координат остаётся 50°. */
    var latDeg = 50f

    /** Общие фазы: покачивание и «дыхание» (орбиты, Солнце, Полярная звезда) и мерцание звёзд, радианы. */
    var orbitPhase = 0f
    var twPhase = 0f

    /** Метеор: прогресс 0..1 (−1 — нет), старт и смещение в долях радиуса циферблата. */
    var mt01 = -1f
    var mtX = 0f
    var mtY = 0f
    var mtDx = 0f
    var mtDy = 0f

    // ---------- внутреннее ----------
    private val planetVel = FloatArray(4)
    private var planetInit = false
    private val tailVx = FloatArray(TAIL_N)
    private val tailVy = FloatArray(TAIL_N)
    private var tailHead = 0
    private var tailAcc = 0f
    private var mtAge = 0f
    private var mtWait = 2.5f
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
    private var lastWaveMs = -1_000_000L

    private val cardArmed = BooleanArray(4)

    private var fieldInit = false
    private var fieldFast = 0f
    private var fieldSlow = 0f
    private var spikeArmed = true
    private var outOfNorm = false
    private var peakHoldT = 0f

    private var levelInit = false

    /** Принимает последнюю известную координату; null — координаты нет, показываем МАГН. */
    fun setLocation(loc: CompassLocation?) {
        if (loc == null) {
            declination = Float.NaN
            return
        }
        val alt = if (loc.altitudeM.isFinite()) loc.altitudeM.toFloat() else 0f
        latDeg = loc.latitude.coerceIn(-85.0, 85.0).toFloat()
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
        stepSky(dt)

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

    /** Направление (Bx, By) на экране и глубина по |Bz|: считается из уже сглаженных компонент. */
    private fun updateFieldDerived() {
        val bxy = hypot(bxF, byF)
        if (bxy > 1.5f) {
            fieldDx = bxF / bxy
            fieldDy = -byF / bxy
        }
        depth01 = (abs(bzF) / maxOf(fieldUt, 1f)).coerceIn(0f, 1f)
    }

    private fun stepField(dt: Float, r: CompassReading) {
        if (!r.hasField) return
        val b = r.fieldUt
        if (!fieldInit) {
            fieldInit = true
            fieldReady = true
            fieldUt = b; fieldFast = b; fieldSlow = b
            bxF = r.bxUt; byF = r.byUt; bzF = r.bzUt
            peakUt = b
            peakHoldT = PEAK_HOLD_S
            updateFieldDerived()
            return
        }

        val kHold = k(dt, 0.25f)
        fieldUt += (b - fieldUt) * kHold
        bxF += (r.bxUt - bxF) * kHold
        byF += (r.byUt - byF) * kHold
        bzF += (r.bzUt - bzF) * kHold
        updateFieldDerived()

        // резкий скачок |B|: быстрая средняя против медленной (разность пропорциональна d|B|/dt)
        fieldFast += (b - fieldFast) * k(dt, 0.05f)
        fieldSlow += (b - fieldSlow) * k(dt, 0.8f)
        val jump = abs(fieldFast - fieldSlow)
        if (spikeArmed && jump > 10f) {
            spikeArmed = false
            // одиночная волна: не чаще раза в WAVE_COOLDOWN_MS
            if (nowMs - lastWaveMs >= WAVE_COOLDOWN_MS) {
                lastWaveMs = nowMs
                wave01 = 1f
            }
            fireAnomaly(fieldFast)
        } else if (!spikeArmed && jump < 4f) {
            spikeArmed = true
        }
        if (wave01 > 0f) wave01 = (wave01 - dt / WAVE_LIFE_S).coerceAtLeast(0f)

        // пик |B|: новый максимум держится PEAK_HOLD_S, потом плавно оползает к текущему значению
        if (fieldFast >= peakUt) {
            peakUt = fieldFast
            peakHoldT = PEAK_HOLD_S
        } else if (peakHoldT > 0f) {
            peakHoldT -= dt
        } else {
            peakUt += (fieldFast - peakUt) * k(dt, 0.5f)
        }

        // выход |B| за пределы земной нормы (с гистерезисом): только для onMagneticAnomaly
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

        wavePhase += dt * (0.8f + 3f * anomaly01)
        if (wavePhase > TWO_PI) wavePhase -= TWO_PI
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

        // бусины: быстрее при сильном поле и при помехе
        beadPhase += dt * (0.10f + 0.45f * (fieldUt / 70f).coerceIn(0f, 1.4f) + 0.5f * anomaly01)
        if (beadPhase >= 1f) beadPhase -= 1f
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
            tailX[i] = dx * 0.66f + (rnd() - 0.5f) * 0.02f
            tailY[i] = dy * 0.66f + (rnd() - 0.5f) * 0.02f
            tailVx[i] = dx * 0.16f * (0.6f + rnd()) + (rnd() - 0.5f) * 0.12f
            tailVy[i] = dy * 0.16f * (0.6f + rnd()) + (rnd() - 0.5f) * 0.12f
            tailAge[i] = 0f
            tailLife[i] = 0.7f + 0.8f * rnd()
        }
        if (tailAcc >= 1f) tailAcc = 0f
    }

    /** «Небесная сфера»: плавный переход циферблат ↔ сфера, вращение неба, мерцание, редкий метеор. */
    private fun stepSky(dt: Float) {
        skyMix += (skyTarget - skyMix) * k(dt, 0.35f)
        if (abs(skyTarget - skyMix) < 0.003f) skyMix = skyTarget

        orbitPhase += dt * 0.9f
        if (orbitPhase > TWO_PI) orbitPhase -= TWO_PI
        twPhase += dt * (1.3f + 3.5f * anomaly01)
        if (twPhase > TWO_PI) twPhase -= TWO_PI
        skyRot += dt * 0.10f
        if (skyRot > TWO_PI) skyRot -= TWO_PI

        if (skyMix > 0.5f) {
            if (mt01 < 0f) {
                mtWait -= dt
                if (mtWait <= 0f) {
                    val a1 = rnd() * TWO_PI
                    val rr = rnd() * 0.35f
                    mtX = cos(a1) * rr
                    mtY = sin(a1) * rr
                    val a2 = rnd() * TWO_PI
                    mtDx = cos(a2) * 0.55f
                    mtDy = sin(a2) * 0.55f
                    mtAge = 0f
                    mt01 = 0f
                }
            } else {
                mtAge += dt
                mt01 = mtAge / METEOR_S
                if (mt01 >= 1f) {
                    mt01 = -1f
                    mtWait = 3f + 5f * rnd()
                }
            }
        } else {
            mt01 = -1f
        }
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
