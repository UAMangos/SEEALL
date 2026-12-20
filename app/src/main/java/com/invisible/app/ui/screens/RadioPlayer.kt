package com.invisible.app.ui.screens

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.invisible.app.audio.MusicPulse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Плеер интернет-потоков на MediaPlayer. Все операции с MediaPlayer идут на главном потоке
 * (там же, где создаётся плеер и приходят его callbacks), поэтому освобождение не гоняется с onPrepared.
 *  - AudioFocus: пауза при потере фокуса, приглушение при "ducking", возврат при временной потере;
 *  - ACTION_AUDIO_BECOMING_NOISY (выдернули наушники): пауза; приёмник зарегистрирован как RECEIVER_NOT_EXPORTED;
 *  - автопереподключение до [MAX_RETRIES] раз при обрыве потока (счётчик сбрасывается после 20 с стабильного эфира);
 *  - watchdog на подключение и на зависшую буферизацию;
 *  - Visualizer (MusicPulse) подключается только когда разрешена реакция на музыку и есть RECORD_AUDIO.
 * [scope] - основной скоуп экрана (таймеры, переподключение).
 */
class RadioPlayer(
    context: Context,
    private val scope: CoroutineScope,
    pulseEnabled: Boolean = false
) {

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private val attrs: AudioAttributes = AudioAttributes.Builder()
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .build()

    private var mediaPlayer: MediaPlayer? = null
    private var watchdog: Job? = null
    private var bufferWatchdog: Job? = null
    private var reconnectJob: Job? = null
    private var stableJob: Job? = null

    private var currentUrl: String? = null
    private var currentSessionId: Int = -1
    private var wantPlaying = false
    private var retries = 0
    private var pausedByFocus = false
    private var ducked = false
    private var pulseAllowed = pulseEnabled
    private var focusRequest: AudioFocusRequest? = null
    private var noisyRegistered = false

    /** Звук идёт. */
    var isPlaying by mutableStateOf(false)
        private set

    /** Подключение, буферизация или ожидание переподключения. */
    var isBuffering by mutableStateOf(false)
        private set

    /** Короткий статус для экрана. */
    var status by mutableStateOf("")
        private set

    private val volumeState = mutableFloatStateOf(0.85f)

    /** 0..1; применяется к текущему потоку сразу. */
    var volume: Float
        get() = volumeState.floatValue
        set(v) {
            volumeState.floatValue = v.coerceIn(0f, 1f)
            applyVolume()
        }

    /** Эфир реально идёт или подключается (пауза по временной потере фокуса сюда не входит). */
    val isActive: Boolean get() = wantPlaying && !pausedByFocus

    private fun effectiveVolume(): Float = volumeState.floatValue * (if (ducked) 0.3f else 1f)

    private fun applyVolume() {
        val mp = mediaPlayer ?: return
        val v = effectiveVolume()
        runCatching { mp.setVolume(v, v) }
    }

    // ---------------------------------------------------------------- пульс музыки

    /** Включает/выключает подключение анализатора к текущему потоку (настройка «в такт музыки»). */
    fun setPulseEnabled(enabled: Boolean) {
        pulseAllowed = enabled
        syncPulse()
    }

    /** Перепроверяет разрешение RECORD_AUDIO и переподключает/отключает анализатор. */
    fun refreshPulse() {
        syncPulse()
    }

    private fun syncPulse() {
        val session = currentSessionId
        if (pulseAllowed && session > 0 && (isPlaying || isBuffering) && MusicPulse.hasPermission(appContext)) {
            MusicPulse.attachExternal(appContext, session)
        } else {
            MusicPulse.detachExternal()
        }
    }

    // ---------------------------------------------------------------- фокус и наушники

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                if (wantPlaying) stop("ПАУЗА")
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                if (wantPlaying && !pausedByFocus) {
                    pausedByFocus = true
                    cancelJobs()
                    releaseMediaPlayer()
                    isPlaying = false
                    isBuffering = false
                    status = "ПАУЗА"
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                ducked = true
                applyVolume()
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                ducked = false
                applyVolume()
                if (pausedByFocus) {
                    pausedByFocus = false
                    val url = currentUrl
                    if (wantPlaying && url != null) startStream(url)
                }
            }
        }
    }

    private fun requestFocus(): Boolean {
        val req = focusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attrs)
            .setOnAudioFocusChangeListener(focusListener, mainHandler)
            .build()
            .also { focusRequest = it }
        return audioManager.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun abandonFocus() {
        focusRequest?.let { runCatching { audioManager.abandonAudioFocusRequest(it) } }
    }

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY && wantPlaying) stop("ПАУЗА")
        }
    }

    private fun registerNoisy() {
        if (noisyRegistered) return
        runCatching {
            ContextCompat.registerReceiver(
                appContext,
                noisyReceiver,
                IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            noisyRegistered = true
        }
    }

    private fun unregisterNoisy() {
        if (!noisyRegistered) return
        runCatching { appContext.unregisterReceiver(noisyReceiver) }
        noisyRegistered = false
    }

    // ---------------------------------------------------------------- управление

    /** Включить поток [url] с нуля: свежий счётчик переподключений, запрос аудиофокуса. */
    fun play(url: String) {
        cancelJobs()
        releaseMediaPlayer()
        currentUrl = url
        wantPlaying = true
        retries = 0
        pausedByFocus = false
        ducked = false
        if (!requestFocus()) {
            wantPlaying = false
            isPlaying = false
            isBuffering = false
            status = "ЗВУК ЗАНЯТ"
            MusicPulse.detachExternal()
            return
        }
        registerNoisy()
        status = "ПОДКЛЮЧЕНИЕ…"
        startStream(url)
    }

    /** Остановить эфир и отдать фокус. [text] показывается как статус. */
    fun stop(text: String = "") {
        wantPlaying = false
        pausedByFocus = false
        ducked = false
        cancelJobs()
        releaseMediaPlayer()
        abandonFocus()
        unregisterNoisy()
        isPlaying = false
        isBuffering = false
        status = text
        MusicPulse.detachExternal()
    }

    fun release() {
        stop()
    }

    // ---------------------------------------------------------------- поток

    private fun startStream(url: String) {
        isBuffering = true
        isPlaying = false
        val mp = MediaPlayer()
        mediaPlayer = mp
        currentSessionId = mp.audioSessionId
        try {
            mp.setAudioAttributes(attrs)
            val v = effectiveVolume()
            mp.setVolume(v, v)
            mp.setDataSource(url)
            mp.setOnPreparedListener { p ->
                if (mediaPlayer !== p) return@setOnPreparedListener
                try {
                    p.start()
                } catch (_: Throwable) {
                    onStreamLost(p, "ОШИБКА ЗАПУСКА")
                    return@setOnPreparedListener
                }
                isPlaying = true
                isBuffering = false
                status = "В ЭФИРЕ"
                watchdog?.cancel()
                watchdog = null
                bufferWatchdog?.cancel()
                bufferWatchdog = null
                stableJob?.cancel()
                stableJob = scope.launch {
                    delay(STABLE_MS)
                    retries = 0
                }
                currentSessionId = p.audioSessionId
                syncPulse()
            }
            mp.setOnInfoListener { p, what, _ ->
                if (mediaPlayer === p) {
                    when (what) {
                        MediaPlayer.MEDIA_INFO_BUFFERING_START -> {
                            isBuffering = true
                            status = "БУФЕР…"
                            armBufferWatchdog(p)
                        }
                        MediaPlayer.MEDIA_INFO_BUFFERING_END -> {
                            bufferWatchdog?.cancel()
                            bufferWatchdog = null
                            isBuffering = false
                            status = if (isPlaying) "В ЭФИРЕ" else "ПОДКЛЮЧЕНИЕ…"
                        }
                    }
                }
                false
            }
            mp.setOnErrorListener { p, what, extra ->
                onStreamLost(p, errorText(what, extra))
                true
            }
            mp.setOnCompletionListener { p ->
                onStreamLost(p, "ЭФИР ПРЕРВАН")
            }
            mp.prepareAsync()
        } catch (_: Throwable) {
            if (mediaPlayer === mp) {
                mediaPlayer = null
                currentSessionId = -1
            }
            releaseNow(mp)
            isBuffering = false
            isPlaying = false
            wantPlaying = false
            status = "ОШИБКА ССЫЛКИ"
            abandonFocus()
            unregisterNoisy()
            MusicPulse.detachExternal()
            return
        }
        watchdog?.cancel()
        watchdog = scope.launch {
            delay(CONNECT_TIMEOUT_MS)
            if (mediaPlayer === mp && !isPlaying) onStreamLost(mp, "НЕТ ОТВЕТА")
        }
    }

    /** Если после начала буферизации поток так и не пошёл — считаем его оборванным и переподключаемся. */
    private fun armBufferWatchdog(p: MediaPlayer) {
        bufferWatchdog?.cancel()
        bufferWatchdog = scope.launch {
            delay(BUFFER_TIMEOUT_MS)
            if (mediaPlayer === p && isBuffering) onStreamLost(p, "БУФЕР ЗАВИС")
        }
    }

    /** Поток оборвался: пробуем переподключиться до [MAX_RETRIES] раз, потом сдаёмся с текстом ошибки. */
    private fun onStreamLost(p: MediaPlayer, msg: String) {
        if (mediaPlayer !== p) return
        cancelJobs()
        releaseMediaPlayer()
        isPlaying = false
        MusicPulse.detachExternal()
        val url = currentUrl
        if (wantPlaying && url != null && retries < MAX_RETRIES) {
            retries++
            isBuffering = true
            status = "ПЕРЕПОДКЛЮЧЕНИЕ $retries/$MAX_RETRIES…"
            val attempt = retries
            reconnectJob = scope.launch {
                delay(800L * attempt)
                if (wantPlaying && !pausedByFocus) startStream(url)
            }
        } else {
            wantPlaying = false
            ducked = false
            isBuffering = false
            status = msg
            abandonFocus()
            unregisterNoisy()
        }
    }

    private fun cancelJobs() {
        watchdog?.cancel()
        watchdog = null
        bufferWatchdog?.cancel()
        bufferWatchdog = null
        reconnectJob?.cancel()
        reconnectJob = null
        stableJob?.cancel()
        stableJob = null
    }

    private fun releaseMediaPlayer() {
        val mp = mediaPlayer ?: return
        mediaPlayer = null
        currentSessionId = -1
        MusicPulse.detachExternal()
        releaseNow(mp)
    }

    /** Все вызовы MediaPlayer — на главном потоке, том же, где приходят callbacks. */
    private fun releaseNow(mp: MediaPlayer) {
        runCatching { mp.stop() }
        runCatching { mp.reset() }
        runCatching { mp.release() }
    }

    private fun errorText(what: Int, extra: Int): String = when (extra) {
        -1004 -> "ОШИБКА СЕТИ"
        -1007, -1010 -> {
            val path = currentUrl?.substringBefore('?')?.lowercase(Locale.ROOT).orEmpty()
            if (path.endsWith(".m3u") || path.endsWith(".pls")) "ПЛЕЙЛИСТ НЕ ПОДДЕРЖАН" else "ФОРМАТ НЕ ПОДДЕРЖАН"
        }
        -110 -> "ТАЙМАУТ"
        else -> if (what == MediaPlayer.MEDIA_ERROR_SERVER_DIED) "ПЛЕЕР ПЕРЕЗАПУЩЕН" else "ОШИБКА ПОТОКА ($what/$extra)"
    }

    private companion object {
        const val MAX_RETRIES = 3
        const val CONNECT_TIMEOUT_MS = 15_000L
        const val BUFFER_TIMEOUT_MS = 15_000L
        const val STABLE_MS = 20_000L
    }
}
