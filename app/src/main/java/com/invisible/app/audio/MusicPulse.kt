package com.invisible.app.audio

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.Visualizer
import android.os.Build
import android.os.Looper
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.ContextCompat
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Пульс музыки и 8 частотных полос («инструментов») для заставок:
 * - [pulse]: общий ритм 0..1 с упругой атакой и плавным спадом на 120 FPS.
 * - [bands]: 8 независимых сглаженных уровней (0..1) от суб-баса/бочки до верхов/тарелок.
 *
 * Два источника звука:
 * 1) системный [Visualizer], подключённый к плееру фоновой музыки приложения (по умолчанию);
 * 2) микрофон телефона ([micEnabled] = true): слушает музыку с ТВ, компьютера и т.д. Звук с микрофона
 *    нигде не сохраняется и никуда не отправляется, только считаются уровни. Включается в Настройки > Пульс.
 * Android требует для обоих источников разрешение RECORD_AUDIO.
 * Если разрешения нет или звука нет, [pulse] остаётся плавным «дыханием», а [bands] затихают в 0.
 */
object MusicPulse {

    const val BAND_COUNT = 8

    // Микрофон: параметры (при необходимости подстраиваются здесь).
    private const val MIC_RATE = 44100
    private const val MIC_N = 1024
    private const val MIC_HOP = 512
    /** Минимальный «пик» спектра для автоусиления: ниже него микрофон не усиливается (тишина остаётся тишиной). */
    private const val MIC_PEAK_FLOOR = 0.010f
    /** Громкость (RMS, 0..1), выше которой считаем, что рядом играет звук. */
    private const val MIC_SIGNAL_RMS = 0.006f
    /** Сколько после последнего звука заставка ещё считается «живой», затем возвращается ровное дыхание. */
    private const val MIC_SILENCE_NS = 2_000_000_000L

    /** Если свежих FFT-кадров нет дольше этого времени (поток встал на буферизацию), пульс плавно гаснет. */
    private const val STALE_START_NS = 350_000_000L
    private const val STALE_FADE_NS = 450_000_000L

    /** Текущий общий пульс 0..1. Обновляется каждый кадр через [tick]. */
    val pulse = mutableFloatStateOf(0f)

    /** 3-полосная схема для новых заставок (атака ~30 мс, спад ~400 мс). */
    val bass = mutableFloatStateOf(0f)
    val mid = mutableFloatStateOf(0f)
    val treb = mutableFloatStateOf(0f)

    /** Сглаженные уровни 8 частотных полос 0..1 для 120 FPS (Zero-GC, читать на UI-потоке). */
    val bands = FloatArray(BAND_COUNT)

    @Volatile
    var isLive: Boolean = false
        private set

    /** Счётчик реальных ударов ритма (увеличивается только при живом анализе играющей музыки). */
    @Volatile
    var beatSeq: Int = 0
        private set

    /** Сила последнего реального удара (0..1). */
    @Volatile
    var beatStrength: Float = 0f
        private set

    /**
     * Короткая вспышка удара 0..1: на каждый новый [beatSeq] мгновенно прыгает до [beatStrength] и гаснет за ~150 мс.
     * Считается в [tick] по реальному времени кадра (dt), поэтому одинакова на 60 и 120 Гц.
     */
    val beatFlash = mutableFloatStateOf(0f)
    private var flashSeq = 0

    /** Слушать музыку через микрофон телефона вместо плеера приложения. Сохраняется между запусками. */
    val micEnabled = mutableStateOf(false)
    private var prefsLoaded = false

    @Volatile private var micActive = false
    @Volatile private var micRunning = false
    @Volatile private var lastSignalNs = 0L
    private var micThread: Thread? = null
    private var micPeak = MIC_PEAK_FLOOR

    // Предвыделенные таблицы для FFT микрофона (Zero-GC).
    private val micWindow = FloatArray(MIC_N) { (0.5 - 0.5 * cos(2.0 * PI * it / (MIC_N - 1))).toFloat() }
    private val micCos = FloatArray(MIC_N / 2) { cos(2.0 * PI * it / MIC_N).toFloat() }
    private val micSin = FloatArray(MIC_N / 2) { (-sin(2.0 * PI * it / MIC_N)).toFloat() }
    private val micRev = IntArray(MIC_N).also { rev ->
        val bits = Integer.numberOfTrailingZeros(MIC_N)
        for (i in 0 until MIC_N) rev[i] = Integer.reverse(i) ushr (32 - bits)
    }

    @Volatile private var onsetNs = 0L
    @Volatile private var onsetStrength = 0f
    @Volatile private var level = 0f

    private var visualizer: Visualizer? = null
    private var attachedSessionId = -1

    /** Аудиосессия внешнего плеера (IRadio), на которую анализатор подключён явно; -1 = нет. */
    @Volatile private var externalSession = -1

    /** Время последнего принятого FFT-кадра (System.nanoTime), 0 = кадров ещё не было. */
    @Volatile private var lastFrameNs = 0L

    /** Возраст последнего FFT-кадра в мс; [Long.MAX_VALUE], если кадров не было. */
    fun frameAgeMs(): Long {
        val t = lastFrameNs
        return if (t == 0L) Long.MAX_VALUE else (System.nanoTime() - t) / 1_000_000L
    }

    // Предвыделенные буферы для Spectral Flux и 8 полос (Zero-GC).
    private val prevMag = FloatArray(513)
    private val bandBoundsHz = floatArrayOf(40f, 95f, 200f, 420f, 880f, 1850f, 3800f, 7600f, 14500f)
    private val bandTarget = FloatArray(BAND_COUNT)
    private val bandPeak = FloatArray(BAND_COUNT) { 2.5f }

    private var fluxAvg = 0f
    private var fluxPeak = 2f
    private var energyPeak = 3f
    private var lastBeatNs = 0L

    // Огибающая на 120 FPS: быстрая упругая атака и плавный спад.
    private var envelope = 0f
    private var lastTickNs = 0L

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences("music_pulse", Context.MODE_PRIVATE)

    /** Читает сохранённый переключатель микрофона (один раз за запуск). */
    fun loadPrefs(context: Context) {
        if (prefsLoaded) return
        prefsLoaded = true
        micEnabled.value = prefs(context).getBoolean("mic", false)
    }

    /** Включает или выключает режим «слушать через микрофон» и запоминает выбор. */
    fun setMicEnabled(context: Context, value: Boolean) {
        loadPrefs(context)
        micEnabled.value = value
        prefs(context).edit().putBoolean("mic", value).apply()
    }

    /**
     * Подключает анализатор (микрофон или плеер приложения) и автоматически переподключается при смене
     * источника или аудиосессии. Если звука нет, освобождает анализатор. Безопасно вызывать периодически.
     */
    @Synchronized
    fun tryAttach(context: Context) {
        loadPrefs(context)
        if (!hasPermission(context)) {
            if (isLive || micActive) release()
            return
        }
        if (externalSession > 0) return
        if (micEnabled.value) {
            if (isLive && micActive && micThread?.isAlive == true) return
            if (isLive || micActive) release()
            startMic(context)
            return
        }
        if (micActive) release()
        val session = AudioEngine.homeSessionId()
        if (session == null) {
            if (isLive) release()
            return
        }
        if (isLive && attachedSessionId == session) return
        if (isLive) release()

        if (startVisualizer(session)) attachedSessionId = session
    }

    /** Создаёт [Visualizer] на конкретной сессии (никогда не на глобальном миксе 0). */
    private fun startVisualizer(session: Int): Boolean {
        if (session <= 0) return false
        try {
            val vz = Visualizer(session)
            vz.enabled = false
            val range = Visualizer.getCaptureSizeRange()
            vz.captureSize = 1024.coerceIn(range[0], range[1])
            vz.setDataCaptureListener(
                object : Visualizer.OnDataCaptureListener {
                    override fun onWaveFormDataCapture(v: Visualizer?, waveform: ByteArray?, samplingRate: Int) = Unit

                    override fun onFftDataCapture(v: Visualizer?, fft: ByteArray?, samplingRate: Int) {
                        if (fft != null) onFft(fft, samplingRate)
                    }
                },
                Visualizer.getMaxCaptureRate(),
                false,
                true
            )
            prevMag.fill(0f)
            lastFrameNs = 0L
            vz.enabled = true
            visualizer = vz
            isLive = true
            return true
        } catch (_: Throwable) {
            // нет доступа или звуковой эффект недоступен: остаётся ровное «дыхание»
            visualizer = null
            attachedSessionId = -1
            isLive = false
            return false
        }
    }

    /**
     * Явно подключает анализатор к аудиосессии внешнего плеера (интернет-радио). Без Visualizer(0).
     * Возвращает true, если FFT пошёл. Периодический [tryAttach] это подключение не сбрасывает.
     */
    @Synchronized
    fun attachExternal(context: Context, sessionId: Int): Boolean {
        if (sessionId <= 0 || !hasPermission(context)) {
            if (externalSession > 0) release()
            return false
        }
        if (externalSession == sessionId && isLive && visualizer != null) return true
        release()
        val ok = startVisualizer(sessionId)
        if (ok) {
            externalSession = sessionId
            attachedSessionId = sessionId
        }
        return ok
    }

    /** Отключает явное подключение (радио остановлено или экран закрыт). */
    @Synchronized
    fun detachExternal() {
        if (externalSession > 0) release()
    }

    /** Запускает чтение микрофона: фреймы по 1024 отсчёта с шагом 512 -> FFT -> тот же анализ, что у Visualizer. */
    @SuppressLint("MissingPermission")
    private fun startMic(context: Context) {
        val minBuf = AudioRecord.getMinBufferSize(
            MIC_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf <= 0) return
        val bufBytes = max(minBuf, MIC_N * 4)

        val sources = ArrayList<Int>(2)
        if (Build.VERSION.SDK_INT >= 24) {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            if (am?.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true") {
                sources.add(MediaRecorder.AudioSource.UNPROCESSED)
            }
        }
        sources.add(MediaRecorder.AudioSource.MIC)

        var rec: AudioRecord? = null
        for (src in sources) {
            val r = try {
                AudioRecord(
                    src, MIC_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufBytes
                )
            } catch (_: Throwable) {
                null
            }
            if (r != null && r.state == AudioRecord.STATE_INITIALIZED) {
                val started = try {
                    r.startRecording()
                    r.recordingState == AudioRecord.RECORDSTATE_RECORDING
                } catch (_: Throwable) {
                    false
                }
                if (started) {
                    rec = r
                    break
                }
            }
            runCatching { r?.release() }
        }
        val record = rec ?: return

        prevMag.fill(0f)
        micPeak = MIC_PEAK_FLOOR
        lastSignalNs = 0L
        micRunning = true
        micActive = true
        isLive = true
        val t = Thread({ micLoop(record) }, "MusicPulse-mic")
        t.isDaemon = true
        micThread = t
        t.start()
    }

    private fun micLoop(rec: AudioRecord) {
        val n = MIC_N
        val hop = MIC_HOP
        val frame = FloatArray(n)
        val pcm = ShortArray(hop)
        val re = FloatArray(n)
        val im = FloatArray(n)
        val out = ByteArray(n)
        try {
            while (micRunning) {
                var got = 0
                while (got < hop && micRunning) {
                    val r = rec.read(pcm, got, hop - got)
                    if (r <= 0) return
                    got += r
                }
                if (!micRunning) break

                System.arraycopy(frame, hop, frame, 0, n - hop)
                var sumSq = 0f
                for (i in 0 until hop) {
                    val s = pcm[i] / 32768f
                    frame[n - hop + i] = s
                    sumSq += s * s
                }
                if (sqrt(sumSq / hop) > MIC_SIGNAL_RMS) lastSignalNs = System.nanoTime()

                for (i in 0 until n) {
                    re[i] = frame[i] * micWindow[i]
                    im[i] = 0f
                }
                fftInPlace(re, im)

                var peak = 0f
                for (k in 1 until n / 2) {
                    val m = sqrt(re[k] * re[k] + im[k] * im[k]) * 4f / n
                    if (m > peak) peak = m
                }
                // Автоусиление: самый сильный пик спектра -> примерно 110 из 127, но не усиливаем тишину.
                micPeak = max(MIC_PEAK_FLOOR, max(peak, micPeak * 0.9985f))
                val g = 110f * 4f / n / micPeak
                out[0] = 0
                out[1] = 0
                for (k in 1 until n / 2) {
                    out[2 * k] = (re[k] * g).roundToInt().coerceIn(-127, 127).toByte()
                    out[2 * k + 1] = (im[k] * g).roundToInt().coerceIn(-127, 127).toByte()
                }
                onFft(out, MIC_RATE * 1000)
            }
        } catch (_: Throwable) {
            // микрофон занят другим приложением или отозван: поток завершится, tryAttach попробует снова
        } finally {
            runCatching { rec.stop() }
            runCatching { rec.release() }
        }
    }

    /** Классический FFT (radix-2) на месте, N = [MIC_N]. */
    private fun fftInPlace(re: FloatArray, im: FloatArray) {
        val n = MIC_N
        for (i in 0 until n) {
            val j = micRev[i]
            if (j > i) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
        var size = 2
        while (size <= n) {
            val half = size / 2
            val step = n / size
            var start = 0
            while (start < n) {
                for (k in 0 until half) {
                    val wr = micCos[k * step]
                    val wi = micSin[k * step]
                    val i = start + k
                    val j = i + half
                    val tr = wr * re[j] - wi * im[j]
                    val ti = wr * im[j] + wi * re[j]
                    re[j] = re[i] - tr
                    im[j] = im[i] - ti
                    re[i] += tr
                    im[i] += ti
                }
                start += size
            }
            size *= 2
        }
    }

    /**
     * Считает 8 логарифмических полос (суб-бас -> верха) с индивидуальной АРУ и двухполосный
     * Spectral Flux для детектора общего ритма. Все массивы предвыделены (Zero-GC).
     */
    private fun onFft(fft: ByteArray, samplingRateMilliHz: Int) {
        val n = fft.size
        val fs = samplingRateMilliHz / 1000f
        if (n < 16 || fs <= 0f) return
        lastFrameNs = System.nanoTime()
        val half = min(n / 2, prevMag.size - 1)
        val maxBin = half - 1

        var bassMagSum = 0f
        var bassFluxSum = 0f
        var bassBins = 0
        var midMagSum = 0f
        var midFluxSum = 0f
        var midBins = 0

        var prevEnd = 0
        for (b in 0 until BAND_COUNT) {
            val rawStart = (bandBoundsHz[b] * n / fs).toInt()
            val kStart = max(prevEnd + 1, max(1, rawStart)).coerceAtMost(maxBin)
            val kEnd = max(kStart, (bandBoundsHz[b + 1] * n / fs).toInt()).coerceAtMost(maxBin)
            prevEnd = kEnd

            var magSum = 0f
            var fluxSum = 0f
            val count = (kEnd - kStart + 1).coerceAtLeast(1)
            for (k in kStart..kEnd) {
                val re = fft[2 * k].toFloat()
                val im = fft[2 * k + 1].toFloat()
                val mag = sqrt(re * re + im * im)
                val diff = mag - prevMag[k]
                val posDiff = if (diff > 0f) diff else 0f
                prevMag[k] = mag
                magSum += mag
                fluxSum += posDiff

                if (b <= 1) {
                    bassMagSum += mag
                    bassFluxSum += posDiff
                    bassBins++
                } else if (b in 2..4) {
                    midMagSum += mag
                    midFluxSum += posDiff
                    midBins++
                }
            }

            val avgMag = magSum / count
            val avgFlux = fluxSum / count
            val rawBand = avgMag * 0.70f + avgFlux * 0.35f
            bandPeak[b] = max(2.0f, max(rawBand, bandPeak[b] * 0.997f))
            // Глубокое низкочастотное сглаживание для полного исключения рывков и дерганья
            val denom = max(bandPeak[b] - 0.35f, 2.0f + 0.10f * energyPeak)
            val lin = ((rawBand - 0.35f) / denom).coerceIn(0f, 1f)
            val smoothTarget = (lin * (1.15f - 0.15f * lin)).coerceIn(0f, 1f)
            bandTarget[b] = bandTarget[b] * 0.82f + smoothTarget * 0.18f
        }

        val bassAvg = bassMagSum / max(1, bassBins)
        val midAvg = midMagSum / max(1, midBins)
        val bassFlux = bassFluxSum / max(1, bassBins)
        val midFlux = midFluxSum / max(1, midBins)

        val energy = bassAvg * 0.85f + midAvg * 0.30f
        val flux = bassFlux * 1.25f + midFlux * 0.65f

        energyPeak = max(3f, max(energy, energyPeak * 0.996f))
        level = ((energy - 0.55f) / max(energyPeak - 0.55f, 2.0f)).coerceIn(0f, 1f)

        fluxPeak = max(2f, max(flux, fluxPeak * 0.995f))
        val now = System.nanoTime()
        val threshold = max(fluxAvg * 1.45f + 0.65f, fluxPeak * 0.22f)
        if (flux > threshold && now - lastBeatNs > 240_000_000L) {
            lastBeatNs = now
            val str = (0.48f + (flux / max(fluxAvg, 0.8f) - 1.35f) * 0.42f).coerceIn(0.45f, 1f)
            beatStrength = str
            onsetStrength = str
            onsetNs = now
            beatSeq++
        }
        fluxAvg = fluxAvg * 0.86f + flux * 0.14f
    }

    /** Вызывается каждый кадр: обновляет сглаженный общий пульс, 3-полосную схему и 8 полос под 120 FPS. */
    fun tick() {
        val now = System.nanoTime()
        val dt = if (lastTickNs == 0L) 0.008f else ((now - lastTickNs) / 1e9f).coerceIn(0f, 0.05f)
        lastTickNs = now

        // вспышка удара: экспоненциальный спад по dt, новый удар (рост beatSeq) поднимает её до силы удара
        var flash = beatFlash.floatValue * exp(-dt / 0.14f)
        val seq = beatSeq
        if (seq != flashSeq) {
            if (seq > flashSeq) flash = max(flash, beatStrength)
            flashSeq = seq
        }
        beatFlash.floatValue = if (flash < 0.002f) 0f else flash.coerceIn(0f, 1f)

        // С микрофона «живой» режим только пока рядом есть звук; в тишине возвращается ровное дыхание.
        val live = isLive && (!micActive || (lastSignalNs != 0L && now - lastSignalNs < MIC_SILENCE_NS))

        if (live) {
            // Нет свежих кадров дольше 350 мс (буферизация): уровень плавно уходит в ноль за ~450 мс.
            val ageNs = if (lastFrameNs == 0L) Long.MAX_VALUE else now - lastFrameNs
            val stale = when {
                ageNs <= STALE_START_NS -> 0f
                ageNs >= STALE_START_NS + STALE_FADE_NS -> 1f
                else -> (ageNs - STALE_START_NS).toFloat() / STALE_FADE_NS.toFloat()
            }
            val fresh = 1f - stale * stale * (3f - 2f * stale)
            val sinceOnset = ((now - onsetNs) / 1e9f).coerceAtLeast(0f)
            val target = (max(onsetStrength * exp(-sinceOnset * 4.8f), 0.38f * level) * fresh).coerceIn(0f, 1f)
            val tau = if (target > envelope) 0.040f else 0.180f
            envelope += (target - envelope) * (1f - exp(-dt / tau))
            pulse.floatValue = envelope.coerceIn(0f, 1f)

            // Упругая масса с критическим демпфированием для 8 полос
            val kAtt = 1f - exp(-dt / 0.085f)
            val kRel = 1f - exp(-dt / 0.520f)
            for (b in 0 until BAND_COUNT) {
                val tgt = bandTarget[b] * fresh
                val cur = bands[b]
                bands[b] = (cur + (tgt - cur) * (if (tgt > cur) kAtt else kRel)).coerceIn(0f, 1f)
            }

            // 3-полосная схема (bass / mid / treb): быстрая атака 30 мс, мягкое затухание 400 мс
            val kAtt3 = 1f - exp(-dt / 0.030f)
            val kRel3 = 1f - exp(-dt / 0.400f)

            val rawBass = (bands[0] * 0.50f + bands[1] * 0.35f + bands[2] * 0.15f).coerceIn(0f, 1f)
            val rawMid = (bands[3] * 0.40f + bands[4] * 0.40f + bands[5] * 0.20f).coerceIn(0f, 1f)
            val rawTreb = (bands[6] * 0.50f + bands[7] * 0.50f).coerceIn(0f, 1f)

            val bCur = bass.floatValue
            bass.floatValue = (bCur + (rawBass - bCur) * (if (rawBass > bCur) kAtt3 else kRel3)).coerceIn(0f, 1f)

            val mCur = mid.floatValue
            mid.floatValue = (mCur + (rawMid - mCur) * (if (rawMid > mCur) kAtt3 else kRel3)).coerceIn(0f, 1f)

            val tCur = treb.floatValue
            treb.floatValue = (tCur + (rawTreb - tCur) * (if (rawTreb > tCur) kAtt3 else kRel3)).coerceIn(0f, 1f)
        } else {
            val t = now / 1e9
            val breath = (0.25 * (0.5 + 0.5 * sin(2.0 * PI * t / 4.0))).toFloat()
            envelope = breath
            pulse.floatValue = breath

            val bBreath = (0.20 * (0.5 + 0.5 * sin(2.0 * PI * t / 3.5))).toFloat()
            val mBreath = (0.18 * (0.5 + 0.5 * sin(2.0 * PI * t / 4.5 + 1.2))).toFloat()
            val tBreath = (0.15 * (0.5 + 0.5 * sin(2.0 * PI * t / 2.8 + 2.4))).toFloat()

            bass.floatValue = bBreath
            mid.floatValue = mBreath
            treb.floatValue = tBreath

            val kRel = 1f - exp(-dt / 0.150f)
            for (b in 0 until BAND_COUNT) {
                bands[b] *= (1f - kRel)
                if (bands[b] < 0.001f) bands[b] = 0f
            }
        }
    }

    /** Отключает анализатор и обнуляет пульс и все полосы. */
    @Synchronized
    fun release() {
        micRunning = false
        val t = micThread
        micThread = null
        // С главного потока не ждём поток микрофона (до 300 мс): он демон и сам завершится после micRunning = false.
        if (t != null && t !== Thread.currentThread() && Looper.myLooper() != Looper.getMainLooper()) {
            runCatching { t.join(300) }
        }
        micActive = false
        lastSignalNs = 0L
        runCatching { visualizer?.enabled = false }
        runCatching { visualizer?.release() }
        visualizer = null
        attachedSessionId = -1
        externalSession = -1
        lastFrameNs = 0L
        isLive = false
        prevMag.fill(0f)
        bandTarget.fill(0f)
        bands.fill(0f)
        for (i in 0 until BAND_COUNT) bandPeak[i] = 2.5f
        onsetStrength = 0f
        beatStrength = 0f
        beatSeq = 0
        flashSeq = 0
        beatFlash.floatValue = 0f
        level = 0f
        fluxAvg = 0f
        fluxPeak = 2f
        energyPeak = 3f
        envelope = 0f
        bass.floatValue = 0f
        mid.floatValue = 0f
        treb.floatValue = 0f
        lastTickNs = 0L
        pulse.floatValue = 0f
    }
}
