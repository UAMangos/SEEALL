package com.invisible.app.audio

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.audiofx.Visualizer
import androidx.compose.runtime.mutableFloatStateOf
import androidx.core.content.ContextCompat
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Пульс музыки и 8 частотных полос («инструментов») для заставок:
 * - [pulse]: общий ритм 0..1 с упругой атакой и плавным спадом на 120 FPS.
 * - [bands]: 8 независимых сглаженных уровней (0..1) от суб-баса/бочки до верхов/тарелок.
 *
 * Источник: системный [Visualizer], подключённый к плееру фоновой музыки. Он читает только уровни звука
 * самого приложения, микрофон не записывается, но Android требует для него разрешение RECORD_AUDIO.
 * Если разрешения нет или музыка не играет, [pulse] остаётся плавным «дыханием», а [bands] затихают в 0.
 */
object MusicPulse {

    const val BAND_COUNT = 8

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

    @Volatile private var onsetNs = 0L
    @Volatile private var onsetStrength = 0f
    @Volatile private var level = 0f

    private var visualizer: Visualizer? = null
    private var attachedSessionId = -1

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

    /**
     * Подключает анализатор к играющей музыке и автоматически переподключается при смене аудиосессии.
     * Если музыка остановлена, освобождает анализатор. Безопасно вызывать периодически.
     */
    @Synchronized
    fun tryAttach(context: Context) {
        if (!hasPermission(context)) {
            if (isLive) release()
            return
        }
        val session = AudioEngine.homeSessionId()
        if (session == null) {
            if (isLive) release()
            return
        }
        if (isLive && attachedSessionId == session) return
        if (isLive) release()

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
            vz.enabled = true
            visualizer = vz
            attachedSessionId = session
            isLive = true
        } catch (_: Throwable) {
            // нет доступа или звуковой эффект недоступен: остаётся ровное «дыхание»
            visualizer = null
            attachedSessionId = -1
            isLive = false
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

        if (isLive) {
            val sinceOnset = ((now - onsetNs) / 1e9f).coerceAtLeast(0f)
            val target = max(onsetStrength * exp(-sinceOnset * 4.8f), 0.38f * level).coerceIn(0f, 1f)
            val tau = if (target > envelope) 0.040f else 0.180f
            envelope += (target - envelope) * (1f - exp(-dt / tau))
            pulse.floatValue = envelope.coerceIn(0f, 1f)

            // Упругая масса с критическим демпфированием для 8 полос
            val kAtt = 1f - exp(-dt / 0.085f)
            val kRel = 1f - exp(-dt / 0.520f)
            for (b in 0 until BAND_COUNT) {
                val tgt = bandTarget[b]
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
        runCatching { visualizer?.enabled = false }
        runCatching { visualizer?.release() }
        visualizer = null
        attachedSessionId = -1
        isLive = false
        prevMag.fill(0f)
        bandTarget.fill(0f)
        bands.fill(0f)
        for (i in 0 until BAND_COUNT) bandPeak[i] = 2.5f
        onsetStrength = 0f
        beatStrength = 0f
        beatSeq = 0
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
