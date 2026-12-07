package com.invisible.app.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaPlayer
import com.invisible.app.R
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.sin
import kotlin.random.Random

/**
 * Все звуки синтезируются программно (без аудиофайлов):
 * мягкие синусоиды с ADSR, затухающие обертоны и реверберация.
 *
 * Правила для всех новых звуков (микродинамик телефона):
 *  - ниже ~115 Гц ничего нет (highpass), самые низкие ноты начинаются от 160 Гц;
 *  - выше ~2.4 кГц ничего нет (lowpass), поэтому нет писка (единственное осознанное исключение: тихий обертон E7
 *    2637 Гц в коротком «Цинь…» SOTA, genSotaPing);
 *  - у каждого звука плавные атака и затухание, на конце буфера косинусный fade-out (без щелчков).
 */
object AudioEngine {

    private const val SR = 44100

    /** Общий множитель громкости звуков внутри виджетов (Wi-Fi, GPS, SOTA, шутки): тише, чем раньше. */
    private const val WIDGET_GAIN = 0.62
    private const val WEATHER_GAIN = 0.80
    private const val TWO_PI = 2.0 * PI

    /**
     * Переключатель «Звук» в настройках: ВЫКЛ гасит только фоновую музыку (главный экран, заставка, фон погоды).
     * Звуки в анимациях и кнопках (сканирование, GPS-шоу, плитки, шутки и т.д.) играют всегда.
     */
    @Volatile
    var enabled: Boolean = true
        set(value) {
            field = value
            if (!value) {
                // «Звук: ВЫКЛ» сразу гасит фоновую музыку
                stopHomeMusic()
                stopSplashMusic()
            }
        }

    /**
     * Музыка заставки разрешена только в самом начале (экран запуска приложения) и только если пользователь
     * сам включил её в «Настройки». По бездействию заставки играют музыку главного экрана.
     */
    @Volatile
    var startupPhase: Boolean = true

    private const val AUDIO_PREFS = "audio_settings"
    private const val KEY_SPLASH_MUSIC = "splash_music"

    fun isSplashMusicEnabled(): Boolean =
        appCtx?.getSharedPreferences(AUDIO_PREFS, android.content.Context.MODE_PRIVATE)
            ?.getBoolean(KEY_SPLASH_MUSIC, false) ?: false

    fun setSplashMusicEnabled(value: Boolean) {
        appCtx?.getSharedPreferences(AUDIO_PREFS, android.content.Context.MODE_PRIVATE)
            ?.edit()?.putBoolean(KEY_SPLASH_MUSIC, value)?.apply()
    }

    /** Пиковая громкость сердцебиения: ещё тише прежних 0.63, чтобы микродинамик не хрипел. */
    private const val HEART_LEVEL = 0.42

    /** Длина бесшовной петли погодных звуков и длина кроссфейда на стыке. */
    private const val LOOP_SEC = 12.0
    private const val LOOP_FADE = 1.5

    /** Активные дорожки заставки: только их глушит плавный fade-out при выходе на главный экран. */
    private val splashTracks = ArrayList<AudioTrack>()

    /** Активные дорожки GPS-шоу: их глушит [fadeOutGps] при выходе с экрана. [gpsGen] отсекает звуки, которые ещё синтезировались. */
    private val gpsTracks = ArrayList<AudioTrack>()
    @Volatile
    private var gpsGen = 0

    /** Активные дорожки экрана SOTA: их глушит [fadeOutSota] при выходе. [sotaGen] отсекает звуки, которые ещё синтезировались. */
    private val sotaTracks = ArrayList<AudioTrack>()
    @Volatile
    private var sotaGen = 0

    /** Троттлинг «Цинь…»: не чаще одного раза за цикл прихода волны (цикл SOTA = 6 с). */
    private const val SOTA_PING_MIN_GAP_MS = 4500L
    private val sotaPingLock = Any()
    private var lastSotaPingMs = 0L

    private val cache = java.util.concurrent.ConcurrentHashMap<String, ShortArray>()
    private val keyLocks = java.util.concurrent.ConcurrentHashMap<String, Any>()

    /**
     * Свой замок на каждый звук: пока в фоне синтезируется один звук, остальным не нужно ждать.
     * Раньше замок был общий на весь кэш, и главный поток замирал (фризы заставки),
     * пока фоновый поток считал длинную музыку.
     */
    @Volatile
    private var diskDir: java.io.File? = null

    /** Папка кэша приложения: длинная музыка сохраняется на диск и при следующих запусках стартует мгновенно. */
    fun init(context: android.content.Context) {
        appCtx = context.applicationContext
        diskDir = context.applicationContext.cacheDir
    }

    @Volatile
    private var appCtx: android.content.Context? = null

    private val persistent = setOf("splashsax6", "homeambient")

    private fun readDisk(name: String): ShortArray? {
        val d = diskDir ?: return null
        if (name !in persistent) return null
        return try {
            val f = java.io.File(d, "snd_$name.pcm")
            if (!f.exists()) null else {
                val sb = java.nio.ByteBuffer.wrap(f.readBytes()).order(java.nio.ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                ShortArray(sb.remaining()).also { sb.get(it) }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun writeDisk(name: String, data: ShortArray) {
        val d = diskDir ?: return
        if (name !in persistent) return
        try {
            val bb = java.nio.ByteBuffer.allocate(data.size * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            bb.asShortBuffer().put(data)
            val tmp = java.io.File(d, "snd_$name.tmp")
            tmp.writeBytes(bb.array())
            tmp.renameTo(java.io.File(d, "snd_$name.pcm"))
        } catch (_: Exception) {
        }
    }

    private fun memo(name: String, build: () -> ShortArray): ShortArray {
        val hit = cache[name]
        if (hit != null) return hit
        val lock = keyLocks.getOrPut(name) { Any() }
        return synchronized(lock) {
            val again = cache[name]
            if (again != null) {
                again
            } else {
                val made = readDisk(name) ?: build().also { writeDisk(name, it) }
                cache[name] = made
                made
            }
        }
    }

    private fun cached(name: String, level: Double = 0.88, gen: () -> DoubleArray): ShortArray =
        memo(name) { toPcm(gen(), level) }

    private fun cachedStereo(
        name: String,
        level: Double = 0.85,
        gen: () -> Pair<DoubleArray, DoubleArray>
    ): ShortArray =
        memo(name) {
            val (l, r) = gen()
            toPcmStereo(l, r, level)
        }

    // Единые точки доступа к кэшу (warmUp и воспроизведение используют один и тот же уровень).
    private fun pcmSleep() = cached("sleep", 0.38 * WIDGET_GAIN) { genSleepAmbient() }
    private fun pcmWifi1() = cached("wifiwake1", 0.34 * WIDGET_GAIN) { genWifiWake() }
    private fun pcmWifi2() = cached("wifipower1", 0.38 * WIDGET_GAIN) { genWifiPower() }
    private fun pcmLan1() = cachedStereo("lanwake1", 0.34 * WIDGET_GAIN) { genLanWake() }
    private fun pcmLan2() = cachedStereo("lanpower1", 0.38 * WIDGET_GAIN) { genLanPower() }
    private fun pcmGps1() = cachedStereo("gpsx1", 0.55 * WIDGET_GAIN) { genGpsExchange1() }
    private fun pcmGps2() = cachedStereo("gpsx7", 0.58 * WIDGET_GAIN) { genGpsExchange2() }
    private fun pcmGps10() = cachedStereo("gpsx10", 0.58 * WIDGET_GAIN) { genGpsScan10() }
    private fun pcmGps26() = cachedStereo("gpsx26", 0.58 * WIDGET_GAIN) { genGpsScan26() }
    private fun pcmGpsCall() = cachedStereo("gpscall1", 0.62 * WIDGET_GAIN) { genGpsStationCall() }
    private fun pcmSotaRx() = cached("sotarx", 0.42 * WIDGET_GAIN) { genSotaReceive() }
    private fun pcmSotaPing() = cached("sotaping", 0.30 * WIDGET_GAIN) { genSotaPing() }
    private fun pcmWeather(kind: String) = cached("weather_$kind", 0.24 * WEATHER_GAIN) { genWeather(kind) }
    private fun pcmJoke() = cached("joke", 0.45 * WIDGET_GAIN) { genJokeButton() }
    private fun pcmHomeMusic() = cachedStereo("homeambient", HOME_MUSIC_LEVEL) { genHomeAmbient() }
    private fun pcmSplashMusic() = cachedStereo("splashsax6", SPLASH_MUSIC_LEVEL) { genSplashGroove() }

    /** Заранее создаёт звуки в фоне, чтобы первое нажатие не тормозило. */
    fun warmUp() {
        Thread {
            try {
                // 1) музыка заставки нужна первой: считаем с обычным приоритетом, чтобы она стартовала без опоздания
                try {
                    pcmSplashMusic()
                } catch (e: Throwable) {
                    android.util.Log.e("AudioEngine", "splash music synth failed", e)
                }
                // остальное — в фоне с минимальным приоритетом, чтобы не мешать анимации заставки
                Thread.currentThread().priority = Thread.MIN_PRIORITY
                // 2) короткие звуки кнопок
                cached("click") { genClick() }
                cachedStereo("exit2", 0.50) { genExitGentle() }
                cachedStereo("exitcrack1", 0.55) { genExitCrack() }
                cachedStereo("crackhit1", 0.50) { genCrackHit() }
                cached("back") { genBack() }
                cachedStereo("sonar", 0.80 * WIDGET_GAIN) { genSonarStereo() }
                cached("hoho") { genHoHo() }
                cachedStereo("icq") { genIcqStereo() }
                cached("wifisearch", 0.60 * WIDGET_GAIN) { genWifiSearch() }
                cached("gpslink", 0.55 * WIDGET_GAIN) { genGpsLink() }
                cached("share", 0.60 * WIDGET_GAIN) { genShareChime() }
                cached("sota", 0.45 * WIDGET_GAIN) { genSotaPulse() }
                for (k in TILE_CHORDS.indices) cached("tile$k", 0.50) { genTile(k) }
                pcmWifi1()
                pcmWifi2()
                pcmLan1()
                pcmLan2()
                pcmGps1()
                pcmGps2()
                pcmGps10()
                pcmGps26()
                pcmGpsCall()
                pcmSotaRx()
                pcmSotaPing()
                pcmJoke()
            } catch (_: Exception) {
            }
        }.start()
    }

    fun click() {
        playLazy { cached("click") { genClick() } }
    }

    /** Выход из приложения (неоновые кубики): нежный каскад мягких колокольчиков и затухающий аккорд (~5 с). */
    fun playExit() {
        playLazy(stereo = true) { cachedStereo("exit2", 0.50) { genExitGentle() } }
    }

    /** Только удар и хруст трещин (заставка «Разбитый экран», тумблер и ▶ в настройках): без аккорда, ~2.5 с. */
    fun playCrackHit() {
        playLazy(stereo = true) { cachedStereo("crackhit1", 0.50) { genCrackHit() } }
    }

    /** Выход из приложения (разбитый экран): тихий хруст стекла, трещины и нежный затухающий аккорд (~5 с). */
    fun playExitCrack() {
        playLazy(stereo = true) { cachedStereo("exitcrack1", 0.55) { genExitCrack() } }
    }

    fun back() {
        playLazy { cached("back") { genBack() } }
    }

    /** Глубокий мягкий стерео-импульс сонара: низкий тон, плавная атака, длинное затухание. */
    fun sonar() {
        playLazy(stereo = true) { cachedStereo("sonar", 0.80 * WIDGET_GAIN) { genSonarStereo() } }
    }

    /**
     * Звук кнопок Wi-Fi («Сканирование сети Wi-Fi», «Кто в моей сети»): воздушный радиопоиск.
     * Мягкий «эфир» (полосовой шум с плывущей частотой), тихие поисковые тоны и спокойный аккорд
     * «сеть найдена». Всё ниже ~2 кГц, без писка.
     */
    fun softScan() {
        playLazy { cached("wifisearch", 0.60 * WIDGET_GAIN) { genWifiSearch() } }
    }

    /** Обмен сигналами GPS: космический перелив (плавные глиссандо и каскад пентатоники). */
    fun gpsLink() {
        playLazy { cached("gpslink", 0.55 * WIDGET_GAIN) { genGpsLink() } }
    }

    /** Мелодичный мягкий звук кнопки «Поделиться координатами». */
    fun shareChime() {
        playLazy { cached("share", 0.60 * WIDGET_GAIN) { genShareChime() } }
    }

    /** Мягкий уникальный аккорд для плитки главного экрана (kind = 0..5). */
    fun tile(kind: Int) {
        val k = kind.coerceIn(0, TILE_CHORDS.size - 1)
        playLazy { cached("tile$k", 0.50) { genTile(k) } }
    }

    /** Передача сигнала SOTA: плавный радиоимпульс от вышки и мягкий «приём» на телефоне. */
    fun dataTransfer() {
        playLazy(sota = true) { cached("sota", 0.45 * WIDGET_GAIN) { genSotaPulse() } }
    }

    /**
     * Нежное сердцебиение для динамика телефона: два удара, тон только в диапазоне 130-240 Гц,
     * всё ниже 110 Гц вырезано, плавная атака, тихий пик (HEART_LEVEL).
     * Помечено как звук заставки для fade-out.
     */
    fun heartbeat() {
        if (enabled) playLazy(splash = true) { cached("heart", HEART_LEVEL) { genHeartbeat() } }
    }

    /**
     * Плавно (косинусная кривая) гасит громкость всех звуков заставки за [durationMs] мс
     * и затем останавливает их. Звуки главного экрана не затрагиваются.
     */
    fun fadeOutSplash(durationMs: Long = 1800L) {
        stopSplashMusic(durationMs)
        Thread {
            try {
                val steps = (durationMs / 30L).toInt().coerceAtLeast(1)
                for (s in 1..steps) {
                    val p = s.toDouble() / steps
                    val g = (0.5 * (1.0 + cos(PI * p))).toFloat()
                    val snap = synchronized(splashTracks) { ArrayList(splashTracks) }
                    for (tr in snap) runCatching { tr.setVolume(g) }
                    Thread.sleep(30L)
                }
                val snap = synchronized(splashTracks) { ArrayList(splashTracks) }
                for (tr in snap) runCatching { tr.setVolume(0f); tr.stop() }
            } catch (_: Exception) {
            }
        }.start()
    }

    /**
     * Плавно (косинусная кривая) гасит все звуки GPS-шоу за [durationMs] мс (по умолчанию 400) и останавливает их без щелчка:
     * громкость доходит до нуля раньше, чем дорожка останавливается. Звуки, которые ещё синтезируются, не стартуют.
     * Музыку главного экрана не трогает: она продолжается по своему сценарию. Безопасно вызывать сколько угодно раз.
     */
    fun fadeOutGps(durationMs: Long = 400L) {
        gpsGen++
        val first = synchronized(gpsTracks) { ArrayList(gpsTracks) }
        if (first.isEmpty()) return
        Thread {
            try {
                val stepMs = 10L
                val steps = (durationMs / stepMs).toInt().coerceAtLeast(1)
                for (s in 1..steps) {
                    val g = (0.5 * (1.0 + cos(PI * s.toDouble() / steps))).toFloat()
                    val snap = synchronized(gpsTracks) { ArrayList(gpsTracks) }
                    for (tr in snap) runCatching { tr.setVolume(g) }
                    Thread.sleep(stepMs)
                }
                val snap = synchronized(gpsTracks) { ArrayList(gpsTracks) }
                for (tr in snap) runCatching { tr.setVolume(0f); tr.pause(); tr.stop() }
            } catch (_: Exception) {
            }
        }.start()
    }

    /** Дед Мороз: низкое «Хо-Хо-Хо!» (синтез голоса, без речи и без «Happy New Year»). */
    fun hoHo() {
        playLazy { cached("hoho") { genHoHo() } }
    }

    /** Звук отправки письма: мягкое стерео «а-ой». */
    fun icq() {
        playLazy(stereo = true) { cachedStereo("icq") { genIcqStereo() } }
    }

    // ------------------------------------------------------- новые публичные звуки

    /**
     * Спящее устройство (роутер спит): два медленных «вдоха-выдоха» тёплого эмбиента, ~8 с.
     * Начало и конец в нуле, поэтому повторные вызовы подряд стыкуются без щелчка.
     */
    fun playSleepAmbient() {
        playLazy { pcmSleep() }
    }

    /** Пробуждение и первичное сканирование Wi-Fi: три мягких воздушных импульса в среднем регистре. */
    fun playWifiScan1() {
        playLazy { pcmWifi1() }
    }

    /** Повторное усиленное сканирование Wi-Fi: глубокий тёплый гармонический перелив. */
    fun playWifiScan2() {
        playLazy { pcmWifi2() }
    }

    /** «Кто в моей сети», первый поиск: мягкие цифровые переливы-«капельки» в стерео. */
    fun playLanScan1() {
        playLazy(stereo = true) { pcmLan1() }
    }

    /** «Кто в моей сети», дополнительный поиск: быстрый зигзаг в другой тональности + тёплая подложка. */
    fun playLanScan2() {
        playLazy(stereo = true) { pcmLan2() }
    }

    /** GPS: «получить Ваши координаты», ровно 7 секунд (космический стерео-перелив с эхом). */
    fun playGpsExchange1() {
        playLazy(stereo = true, gps = true) { pcmGps1() }
    }

    /** GPS: «повторить сигнал на землю», ровно 25 секунд (музыка к шоу «триангуляция»: главный даёт сигнал станции, два помощника вылетают вверх через люк, круги, энергия главному, лазер, флаг, возвращение в станцию). */
    fun playGpsExchange2() {
        playLazy(stereo = true, gps = true) { pcmGps2() }
    }

    /** GPS, сценарий 1 («получить Ваши координаты»): один спутник, ровно 10 секунд (другая тональность, чем у сценария 2). */
    fun playGpsScan1() {
        playLazy(stereo = true, gps = true) { pcmGps10() }
    }

    /** GPS, сценарий 2 («повторить сигнал на землю», 3 спутника и станция): ровно 25.7 секунды, попадание лазера и вибрация (пик) на 20.17 с. */
    fun playGpsScan2() {
        playLazy(stereo = true, gps = true) { pcmGps26() }
    }

    /** GPS, сценарий 2: вызов станции — глубокий гиперпространственный импульс и маяк с реверберацией (~6 с), в момент луча вызова. */
    fun playGpsStationCall() {
        playLazy(stereo = true, gps = true) { pcmGpsCall() }
    }

    /** Получение сигнала SOTA: мягкий округлый радиоимпульс. */
    fun playSotaReceive() {
        playLazy(sota = true) { pcmSotaRx() }
    }

    /**
     * SOTA: мягкий кристальный колокольчик «Цинь…» (E6 + тихий обертон E7, ~0.4 с) в момент, когда
     * радиоволна доходит до смартфона. Буфер создаётся один раз и кэшируется: повторные вызовы не синтезируют звук.
     * Троттлинг: не чаще одного раза за цикл волны, чтобы звуки не наслаивались.
     */
    fun playSotaPing() {
        val now = android.os.SystemClock.elapsedRealtime()
        synchronized(sotaPingLock) {
            if (lastSotaPingMs != 0L && now - lastSotaPingMs < SOTA_PING_MIN_GAP_MS) return
            lastSotaPingMs = now
        }
        playLazy(sota = true) { pcmSotaPing() }
    }

    /**
     * Сразу (за [durationMs] мс, косинусная кривая без щелчка) гасит все звуки экрана SOTA и останавливает их.
     * Звуки, которые ещё синтезировались или стартуют позже, не запускаются. Безопасно вызывать сколько угодно раз.
     */
    fun fadeOutSota(durationMs: Long = 90L) {
        sotaGen++
        synchronized(sotaPingLock) { lastSotaPingMs = 0L }
        val first = synchronized(sotaTracks) { ArrayList(sotaTracks) }
        if (first.isEmpty()) return
        Thread {
            try {
                val stepMs = 5L
                val steps = (durationMs / stepMs).toInt().coerceAtLeast(1)
                for (st in 1..steps) {
                    val g = (0.5 * (1.0 + cos(PI * st.toDouble() / steps))).toFloat()
                    val snap = synchronized(sotaTracks) { ArrayList(sotaTracks) }
                    for (tr in snap) runCatching { tr.setVolume(g) }
                    Thread.sleep(stepMs)
                }
                val snap = synchronized(sotaTracks) { ArrayList(sotaTracks) }
                for (tr in snap) runCatching { tr.setVolume(0f); tr.pause(); tr.stop() }
            } catch (_: Exception) {
            }
        }.start()
    }

    /** Кнопка «нажми» (шутки на экране «Погода»): мягкий мелодичный перелив вверх, без резких звуков. */
    fun playJokeButton() {
        playLazy { pcmJoke() }
    }

    // ------------------------------------------------------- музыка главного экрана

    private const val HOME_MUSIC_LEVEL = 0.20
    private const val HOME_BEAT_SEC = 60.0 / 72.0         // 72 удара в минуту: неспешный джаз-баллад
    private const val HOME_BARS = 8
    private const val HOME_LOOP_SEC = HOME_BEAT_SEC * 4.0 * HOME_BARS   // ≈ 26.7 с
    private const val HOME_TAIL_SEC = 3.0                 // хвост последних нот сворачивается в начало петли

    private const val SPLASH_MUSIC_LEVEL = 0.55
    /** Темп заставки: 100 уд/мин. Шар на заставке пульсирует ровно в этот такт (SplashScreen.BEAT_S). */
    private const val SPLASH_BEAT_SEC = 0.6
    private const val SPLASH_LOOP_SEC = SPLASH_BEAT_SEC * 32.0          // 8 тактов по 4 доли = 19.2 с
    private const val SPLASH_TAIL_SEC = 2.4

    private val homeLock = Any()
    private var homeTrack: AudioTrack? = null          // запасной вариант: синтезированный джаз
    private var homePlayer: MediaPlayer? = null        // основной: mp3 из res/raw/home_jazz.mp3
    private var homeActive = false
    private var homeGen = 0

    /** Громкость mp3 на главном экране (0..1). Трек мастерингован очень громко, поэтому фон тише. */
    private const val HOME_MP3_VOLUME = 0.30f

    /**
     * Фоновая музыка главного экрана: mp3 из ресурсов (res/raw/home_jazz.mp3), по кругу, громкость
     * нарастает плавно (~3 с). Если mp3 по какой-то причине не открылся, играет прежний синтезированный
     * джаз. Повторный вызов, пока музыка уже играет, ничего не делает.
     */
    fun playHomeMusic() {
        if (!enabled || musicBlocked) return
        val gen = synchronized(homeLock) {
            if (homeActive) -1 else {
                homeGen++
                homeActive = true
                homeGen
            }
        }
        if (gen < 0) return
        Thread {
            if (!startHomeMp3(gen)) startHomeSynth(gen)
        }.start()
    }

    /** true, если mp3 запущен (или запуск отменён: тогда запасной вариант не нужен). */
    private fun startHomeMp3(gen: Int): Boolean {
        var mp: MediaPlayer? = null
        try {
            val ctx = appCtx ?: return false
            val player = MediaPlayer()
            mp = player
            player.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            ctx.resources.openRawResourceFd(R.raw.home_jazz).use { afd ->
                player.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
            }
            player.isLooping = true
            player.setVolume(0f, 0f)
            player.prepare()
            val ok = synchronized(homeLock) {
                if (gen == homeGen) {
                    homePlayer = player
                    true
                } else false
            }
            if (!ok) {
                runCatching { player.release() }
                return true
            }
            player.start()
            val steps = 80
            for (s in 1..steps) {
                val alive = synchronized(homeLock) { gen == homeGen }
                if (!alive) break
                val g = (0.5 * (1.0 - cos(PI * s.toDouble() / steps))).toFloat() * HOME_MP3_VOLUME
                runCatching { player.setVolume(g, g) }
                Thread.sleep(40L)
            }
            return true
        } catch (e: Throwable) {
            android.util.Log.e("AudioEngine", "home mp3 failed, using synth", e)
            runCatching { mp?.release() }
            synchronized(homeLock) {
                if (homePlayer === mp) homePlayer = null
            }
            return false
        }
    }

    /** Запасной вариант: прежний синтезированный джаз. */
    private fun startHomeSynth(gen: Int) {
        var track: AudioTrack? = null
        try {
            val samples = pcmHomeMusic()
            val tr = buildTrack(samples, true)
            track = tr
            tr.write(samples, 0, samples.size)
            tr.setLoopPoints(0, samples.size / 2, -1)
            tr.setVolume(0f)
            val ok = synchronized(homeLock) {
                if (gen == homeGen) {
                    homeTrack = tr
                    true
                } else false
            }
            if (!ok) {
                runCatching { tr.release() }
                return
            }
            tr.play()
            val steps = 80
            for (s in 1..steps) {
                val alive = synchronized(homeLock) { gen == homeGen }
                if (!alive) break
                val g = (0.5 * (1.0 - cos(PI * s.toDouble() / steps))).toFloat()
                runCatching { tr.setVolume(g) }
                Thread.sleep(40L)
            }
        } catch (e: Throwable) {
            android.util.Log.e("AudioEngine", "home synth failed", e)
            runCatching { track?.release() }
            synchronized(homeLock) {
                if (gen == homeGen) {
                    homeActive = false
                    if (homeTrack === track) homeTrack = null
                }
            }
        }
    }

    /** Номер аудиосессии играющей музыки главного экрана (нужен анализатору ритма) или null, если музыка не играет. */
    fun homeSessionId(): Int? = synchronized(homeLock) {
        runCatching { homePlayer?.audioSessionId ?: homeTrack?.audioSessionId }.getOrNull()
    }

    /** Плавно (≈1.8 с) гасит и освобождает музыку главного экрана. Безопасно вызывать сколько угодно раз. */
    fun stopHomeMusic() {
        var tr: AudioTrack? = null
        var mp: MediaPlayer? = null
        synchronized(homeLock) {
            homeGen++
            homeActive = false
            tr = homeTrack
            homeTrack = null
            mp = homePlayer
            homePlayer = null
        }
        tr?.let { fadeAndRelease(it, 1800L) }
        mp?.let { fadeAndReleasePlayer(it, 1800L) }
    }

    private fun fadeAndReleasePlayer(mp: MediaPlayer, durationMs: Long) {
        Thread {
            try {
                val steps = (durationMs / 30L).toInt().coerceAtLeast(1)
                for (s in 1..steps) {
                    val g = (0.5 * (1.0 + cos(PI * s.toDouble() / steps))).toFloat() * HOME_MP3_VOLUME
                    runCatching { mp.setVolume(g, g) }
                    Thread.sleep(30L)
                }
            } catch (_: Exception) {
            } finally {
                runCatching { mp.stop() }
                runCatching { mp.release() }
            }
        }.start()
    }

    // ------------------------------------------------------- музыка заставки

    private val splashLock = Any()
    private var splashTrack: AudioTrack? = null
    private var splashActive = false
    private var splashGen = 0

    /**
     * Музыка заставки: ритмичный groove, тёплое электропиано, объёмный пэд и саксофон с мелодией, 100 уд/мин.
     * Петля 19.2 с (8 тактов). Повторный вызов, пока
     * музыка играет, ничего не делает. Громкость нарастает за ~1 с.
     */
    fun playSplashMusic() {
        if (!enabled || !startupPhase || !isSplashMusicEnabled()) return
        val gen = synchronized(splashLock) {
            if (splashActive) -1 else {
                splashGen++
                splashActive = true
                splashGen
            }
        }
        if (gen < 0) return
        Thread {
            var track: AudioTrack? = null
            try {
                Thread.currentThread().priority = Thread.MAX_PRIORITY
                val samples = pcmSplashMusic()
                val tr = buildTrack(samples, true)
                track = tr
                tr.write(samples, 0, samples.size)
                tr.setLoopPoints(0, samples.size / 2, -1)
                tr.setVolume(0f)
                val ok = synchronized(splashLock) {
                    if (gen == splashGen) {
                        splashTrack = tr
                        true
                    } else false
                }
                if (!ok) {
                    runCatching { tr.release() }
                    return@Thread
                }
                tr.play()
                val steps = 8
                for (s in 1..steps) {
                    val alive = synchronized(splashLock) { gen == splashGen }
                    if (!alive) break
                    val g = (0.5 * (1.0 - cos(PI * s.toDouble() / steps))).toFloat()
                    runCatching { tr.setVolume(g) }
                    Thread.sleep(40L)
                }
            } catch (e: Throwable) {
                android.util.Log.e("AudioEngine", "splash music play failed", e)
                runCatching { track?.release() }
                synchronized(splashLock) {
                    if (gen == splashGen) {
                        splashActive = false
                        if (splashTrack === track) splashTrack = null
                    }
                }
            }
        }.start()
    }

    /** Плавно гасит и освобождает музыку заставки. Безопасно вызывать сколько угодно раз. */
    fun stopSplashMusic(durationMs: Long = 1800L) {
        val tr = synchronized(splashLock) {
            splashGen++
            splashActive = false
            val t = splashTrack
            splashTrack = null
            t
        }
        if (tr != null) fadeAndRelease(tr, durationMs)
    }

    /** true, пока открыт экран погоды: музыка главного экрана не включается. */
    @Volatile
    private var musicBlocked = false

    /** Вход в режим погоды: музыка главного экрана плавно стихает и не запускается. */
    fun enterWeatherMode() {
        musicBlocked = true
        stopHomeMusic()
    }

    /** Выход из режима погоды: музыка главного экрана возвращается. */
    fun leaveWeatherMode() {
        musicBlocked = false
        playHomeMusic()
    }

    /** true, пока играет музыка заставки или главного экрана. */
    fun isMusicPlaying(): Boolean = splashActive || synchronized(homeLock) { homeActive }

    /** Приложение ушло с экрана (или экран погас): гасим фоновую музыку, чтобы она не играла «в пустоту». */
    fun silenceMusic() {
        stopHomeMusic()
        stopSplashMusic(500L)
    }

    // ------------------------------------------------------------------ погода

    private val weatherLock = Any()
    private var weatherTrack: AudioTrack? = null
    private var weatherKind: String? = null
    private var weatherGen = 0

    /**
     * Бесшовный погодный фон (петля) с плавным нарастанием. [type] можно передавать как угодно:
     * "rain" / "drizzle" / "thunderstorm" / "дождь" -> тихий дождь и капли;
     * "wind" / "clouds" / "fog" / "ветер" / "облачно" -> лёгкий ветер;
     * "snow" / "снег" -> тихая позёмка, хруст и стеклянный звон;
     * всё остальное ("clear", "sun", "ясно"...) -> спокойный солнечный эмбиент.
     * Повторный вызов с тем же типом ничего не перезапускает; с другим типом — плавная смена.
     */
    fun playWeatherSound(type: String) {
        if (!enabled) return
        val kind = weatherKindOf(type)
        val gen = synchronized(weatherLock) {
            if (weatherKind == kind) -1 else {
                weatherGen++
                weatherKind = kind
                weatherGen
            }
        }
        if (gen < 0) return
        Thread {
            var track: AudioTrack? = null
            try {
                val samples = pcmWeather(kind)
                val tr = buildTrack(samples, false)
                track = tr
                tr.write(samples, 0, samples.size)
                tr.setLoopPoints(0, samples.size, -1)
                tr.setVolume(0f)
                var old: AudioTrack? = null
                val ok = synchronized(weatherLock) {
                    if (gen == weatherGen) {
                        old = weatherTrack
                        weatherTrack = tr
                        true
                    } else false
                }
                if (!ok) {
                    runCatching { tr.release() }
                    return@Thread
                }
                old?.let { fadeAndRelease(it, 700L) }
                tr.play()
                val steps = 50
                for (s in 1..steps) {
                    val alive = synchronized(weatherLock) { gen == weatherGen }
                    if (!alive) break
                    val g = (0.5 * (1.0 - cos(PI * s.toDouble() / steps))).toFloat()
                    runCatching { tr.setVolume(g) }
                    Thread.sleep(30L)
                }
            } catch (_: Exception) {
                runCatching { track?.release() }
                synchronized(weatherLock) {
                    if (gen == weatherGen) {
                        weatherKind = null
                        if (weatherTrack === track) weatherTrack = null
                    }
                }
            }
        }.start()
    }

    /** Плавно (≈0.8 с) гасит и освобождает погодный фон. Безопасно вызывать сколько угодно раз. */
    fun stopWeatherSound() {
        val tr = synchronized(weatherLock) {
            weatherGen++
            weatherKind = null
            val t = weatherTrack
            weatherTrack = null
            t
        }
        if (tr != null) fadeAndRelease(tr, 1600L)
    }

    private fun fadeAndRelease(tr: AudioTrack, durationMs: Long) {
        Thread {
            try {
                val steps = (durationMs / 30L).toInt().coerceAtLeast(1)
                for (s in 1..steps) {
                    val g = (0.5 * (1.0 + cos(PI * s.toDouble() / steps))).toFloat()
                    runCatching { tr.setVolume(g) }
                    Thread.sleep(30L)
                }
            } catch (_: Exception) {
            } finally {
                runCatching { tr.stop() }
                runCatching { tr.release() }
            }
        }.start()
    }

    private fun has(s: String, vararg keys: String): Boolean = keys.any { s.contains(it) }

    private fun weatherKindOf(type: String): String {
        val s = type.trim().lowercase()
        return when {
            has(s, "snow", "sleet", "blizzard", "снег", "снеж", "метел") -> "snow"
            has(s, "sea", "ocean", "wave", "море", "морск", "океан", "волн") -> "sea"
            has(s, "frost", "freez", "мороз", "стуж") -> "frost"
            has(s, "rain", "drizzle", "shower", "storm", "thunder", "drop",
                "дожд", "ливен", "ливн", "морос", "гроз", "капл") -> "rain"
            has(s, "wind", "cloud", "overcast", "fog", "mist", "haze",
                "ветер", "ветр", "облач", "пасмур", "туман") -> "wind"
            else -> "sun"
        }
    }

    // ---------------------------------------------------------------- синтез

    /** Мягкий низкий «толчок» с падающей частотой. */
    private fun addThump(
        out: DoubleArray, startSec: Double, f0: Double, f1: Double,
        durSec: Double, vol: Double, decay: Double
    ) {
        val start = (startSec * SR).toInt()
        val n = (durSec * SR).toInt()
        var phase = 0.0
        for (i in 0 until n) {
            val idx = start + i
            if (idx < 0) continue
            if (idx >= out.size) break
            val p = i.toDouble() / n
            val f = f0 + (f1 - f0) * p
            phase += TWO_PI * f / SR
            val t = i.toDouble() / SR
            val env = (1.0 - exp(-t * 350.0)) * exp(-decay * t)
            out[idx] += vol * env * sin(phase)
        }
    }

    /**
     * Бархатный «толчок» сердца: частота плавно падает от f0 к f1 (обе в тёплом диапазоне),
     * атака sin² (~28 мс, никакого щелчка), мягкое затухание и косинусный хвост.
     */
    private fun addVelvetThump(
        out: DoubleArray, startSec: Double, f0: Double, f1: Double,
        durSec: Double, vol: Double, decay: Double, attack: Double = 0.028
    ) {
        val start = (startSec * SR).toInt()
        val n = (durSec * SR).toInt()
        val tail = min(0.08, durSec * 0.3)
        var phase = 0.0
        for (i in 0 until n) {
            val idx = start + i
            if (idx < 0) continue
            if (idx >= out.size) break
            val t = i.toDouble() / SR
            val p = i.toDouble() / n
            phase += TWO_PI * (f0 + (f1 - f0) * smooth(p)) / SR
            var env = sin(0.5 * PI * min(1.0, t / attack)).let { it * it } * exp(-decay * t)
            if (t > durSec - tail) env *= 0.5 * (1.0 + cos(PI * (t - (durSec - tail)) / tail))
            out[idx] += vol * env * sin(phase)
        }
    }

    /** Реверберация по схеме Шрёдера: 4 гребёнки и 2 all-pass фильтра. */
    private fun reverb(x: DoubleArray, wet: Double, room: Double, feedback: Double): DoubleArray {
        val combs = intArrayOf(1557, 1617, 1491, 1422).map { (it * room).toInt().coerceAtLeast(8) }
        val acc = DoubleArray(x.size)
        for (d in combs) {
            val buf = DoubleArray(d)
            var p = 0
            for (i in x.indices) {
                val y = buf[p]
                buf[p] = x[i] + y * feedback
                acc[i] += y
                p++
                if (p == d) p = 0
            }
        }
        for (d in intArrayOf(225, 556)) {
            val buf = DoubleArray(d)
            var p = 0
            for (i in acc.indices) {
                val inp = acc[i]
                val bo = buf[p]
                acc[i] = -inp + bo
                buf[p] = inp + bo * 0.5
                p++
                if (p == d) p = 0
            }
        }
        val res = DoubleArray(x.size)
        for (i in x.indices) res[i] = x[i] * (1.0 - wet * 0.5) + acc[i] * 0.22 * wet
        return res
    }

    /** Мягкая «капля»: чистые синусы, плавная атака, тёплое затухание. */
    private fun addSoft(
        out: DoubleArray, startSec: Double, freq: Double, durSec: Double,
        vol: Double, decay: Double
    ) {
        val start = (startSec * SR).toInt()
        val n = (durSec * SR).toInt()
        for (i in 0 until n) {
            val idx = start + i
            if (idx < 0) continue
            if (idx >= out.size) break
            val t = i.toDouble() / SR
            val env = (1.0 - exp(-t * 180.0)) * exp(-decay * t)
            val s = sin(TWO_PI * freq * t) +
                0.28 * sin(TWO_PI * freq * 2.0 * t) * exp(-decay * 1.5 * t) +
                0.10 * sin(TWO_PI * freq * 0.5 * t)
            out[idx] += vol * env * s
        }
    }

    /** Однополюсный фильтр нижних частот: убирает резкость. */
    private fun lowpass(x: DoubleArray, cutoffHz: Double) {
        val a = 1.0 - exp(-TWO_PI * cutoffHz / SR)
        var y = 0.0
        for (i in x.indices) {
            y += a * (x[i] - y)
            x[i] = y
        }
    }

    /**
     * Фильтр верхних частот: два каскада биквада Баттерворта (2-й порядок, Q = 0.707),
     * итого 24 дБ/окт. Срезает саб-бас, который маленький динамик телефона превращает в хрип.
     */
    private fun highpass(x: DoubleArray, cutoffHz: Double, passes: Int = 2) {
        val w0 = TWO_PI * cutoffHz / SR
        val cw = cos(w0)
        val alpha = sin(w0) * 0.70710678
        val a0 = 1.0 + alpha
        val b0 = (1.0 + cw) / 2.0 / a0
        val b1 = -(1.0 + cw) / a0
        val b2 = b0
        val a1 = -2.0 * cw / a0
        val a2 = (1.0 - alpha) / a0
        repeat(passes) {
            var x1 = 0.0
            var x2 = 0.0
            var y1 = 0.0
            var y2 = 0.0
            for (i in x.indices) {
                val xi = x[i]
                val y = b0 * xi + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
                x2 = x1
                x1 = xi
                y2 = y1
                y1 = y
                x[i] = y
            }
        }
    }

    private fun genClick(): DoubleArray {
        val buf = DoubleArray((1.4 * SR).toInt())
        addSoft(buf, 0.00, 523.25, 0.9, 0.40, 5.5)   // C5
        addSoft(buf, 0.07, 783.99, 0.9, 0.32, 5.5)   // G5
        addSoft(buf, 0.14, 1046.50, 0.9, 0.22, 6.0)  // C6
        val r = reverb(buf, 0.45, 0.9, 0.78)
        lowpass(r, 5200.0)
        return r
    }


    /**
     * Нежный звук выхода для «Неоновых кубиков» (~5 с): тёплый пэд, восходящее пентатоническое арпеджио
     * мягких колокольчиков (кубики растут слева направо), затем тихое нисходящее арпеджио (кубики гаснут)
     * и низкий мягкий аккорд. Всё от 160 Гц и ниже 2.2 кГц, без резких атак.
     */
    private fun genExitGentle(): Pair<DoubleArray, DoubleArray> {
        val n = (5.0 * SR).toInt()
        val l = DoubleArray(n)
        val r = DoubleArray(n)
        // тёплый пэд: C - E - G, медленно нарастает
        val pad = doubleArrayOf(261.63, 329.63, 392.00)
        for (k in pad.indices) {
            placedVelvet(l, r, 0.15 + 0.10 * k, 0.5, pad[k], 3.2, 0.060, 0.55, 1.6)
        }
        // рост кубиков: восходящая пентатоника C, панорама слева направо
        val up = doubleArrayOf(392.00, 440.00, 523.25, 587.33, 659.25, 783.99, 880.00)
        for (k in up.indices) {
            placedVelvet(l, r, 0.10 + 0.27 * k, 0.15 + 0.12 * k, up[k], 1.4, 0.085 - 0.004 * k, 0.05, 0.9)
        }
        // уход кубиков: тихие ноты вниз
        val down = doubleArrayOf(783.99, 659.25, 523.25, 392.00)
        for (k in down.indices) {
            placedVelvet(l, r, 2.85 + 0.38 * k, 0.80 - 0.15 * k, down[k], 1.3, 0.070, 0.06, 0.8)
        }
        // финальный мягкий низкий аккорд
        placedVelvet(l, r, 3.95, 0.45, 196.00, 1.0, 0.060, 0.10, 0.60)
        placedVelvet(l, r, 3.98, 0.55, 261.63, 1.0, 0.050, 0.10, 0.60)
        val lr = reverb(l, 0.50, 1.1, 0.80)
        val rr = reverb(r, 0.50, 1.3, 0.80)
        finishSoft(lr, 160.0, 2200.0, 3, 0.60)
        finishSoft(rr, 160.0, 2200.0, 3, 0.60)
        return Pair(lr, rr)
    }

    /**
     * Звук «Разбитого экрана» (~5 с): один тихий «стеклянный» удар у кнопки (слева), частые мягкие хрусты
     * пока растут трещины, редкие поздние потрескивания и нежный нисходящий аккорд, пока экран гаснет.
     * Шум ограничен полосой 320-1500 Гц и общим срезом 2.6 кГц: хруст есть, но нет колючего шипения.
     */
    private fun genCrackHit(): Pair<DoubleArray, DoubleArray> {
        val n = (2.6 * SR).toInt()
        val l = DoubleArray(n)
        val r = DoubleArray(n)
        val rnd = Random(14)
        placed(l, r, 0.0, 0.5, 0.18) { buf ->
            for (i in buf.indices) {
                val t = i.toDouble() / SR
                val env = (1.0 - exp(-t * 400.0)) * exp(-14.0 * t)
                buf[i] += 0.50 * env * sin(TWO_PI * 190.0 * t)
            }
        }
        placed(l, r, 0.0, 0.8, 0.25) { buf ->
            for (i in buf.indices) {
                val t = i.toDouble() / SR
                val env = (1.0 - exp(-t * 600.0)) * exp(-7.0 * t)
                buf[i] += 0.10 * env * (sin(TWO_PI * 1318.5 * t) + 0.5 * sin(TWO_PI * 1760.0 * t * 1.003))
            }
        }
        placed(l, r, 0.0, 0.12, 0.22) { buf -> addCrunch(buf, 0.0, 0.55, rnd) }
        for (i in 0 until 12) {
            val t = 0.03 + i * 0.05 + 0.02 * rnd.nextDouble()
            val v = 0.40 - 0.017 * i
            placed(l, r, t, 0.12, 0.15 + 0.45 * rnd.nextDouble()) { buf -> addCrunch(buf, 0.0, v, rnd) }
        }
        val late = doubleArrayOf(0.85, 1.20, 1.65, 2.10)
        for (k in late.indices) {
            placed(l, r, late[k], 0.12, 0.2 + 0.5 * rnd.nextDouble()) { buf -> addCrunch(buf, 0.0, 0.16 - 0.025 * k, rnd) }
        }
        val lr = reverb(l, 0.30, 1.0, 0.76)
        val rr = reverb(r, 0.30, 1.2, 0.76)
        finishSoft(lr, 160.0, 2600.0, 2, 0.50)
        finishSoft(rr, 160.0, 2600.0, 2, 0.50)
        return Pair(lr, rr)
    }

    private fun genExitCrack(): Pair<DoubleArray, DoubleArray> {
        val n = (5.0 * SR).toInt()
        val l = DoubleArray(n)
        val r = DoubleArray(n)
        val rnd = Random(9)
        // удар: мягкий тон-«тук» и короткий стеклянный звон
        placed(l, r, 0.0, 0.5, 0.18) { buf ->
            for (i in buf.indices) {
                val t = i.toDouble() / SR
                val env = (1.0 - exp(-t * 400.0)) * exp(-14.0 * t)
                buf[i] += 0.50 * env * sin(TWO_PI * 190.0 * t)
            }
        }
        placed(l, r, 0.0, 0.8, 0.25) { buf ->
            for (i in buf.indices) {
                val t = i.toDouble() / SR
                val env = (1.0 - exp(-t * 600.0)) * exp(-7.0 * t)
                buf[i] += 0.10 * env * (sin(TWO_PI * 1318.5 * t) + 0.5 * sin(TWO_PI * 1760.0 * t * 1.003))
            }
        }
        placed(l, r, 0.0, 0.12, 0.22) { buf -> addCrunch(buf, 0.0, 0.55, rnd) }
        // хруст растущих трещин: плотный в начале, затем реже и тише
        for (i in 0 until 14) {
            val t = 0.03 + i * 0.045 + 0.02 * rnd.nextDouble()
            val v = 0.42 - 0.018 * i
            placed(l, r, t, 0.12, 0.15 + 0.45 * rnd.nextDouble()) { buf -> addCrunch(buf, 0.0, v, rnd) }
        }
        val late = doubleArrayOf(0.85, 1.10, 1.40, 1.80, 2.30)
        for (k in late.indices) {
            placed(l, r, late[k], 0.12, 0.2 + 0.5 * rnd.nextDouble()) { buf -> addCrunch(buf, 0.0, 0.18 - 0.02 * k, rnd) }
        }
        // нежный нисходящий аккорд, пока экран гаснет
        val fall = doubleArrayOf(523.25, 392.00, 329.63, 261.63)
        for (k in fall.indices) {
            placedVelvet(l, r, 0.60 + 0.70 * k, 0.5, fall[k], 1.7, 0.065, 0.08, 1.0)
        }
        placedVelvet(l, r, 3.60, 0.5, 196.00, 1.2, 0.055, 0.10, 0.70)
        val lr = reverb(l, 0.35, 1.0, 0.78)
        val rr = reverb(r, 0.35, 1.2, 0.78)
        finishSoft(lr, 160.0, 2600.0, 2, 0.60)
        finishSoft(rr, 160.0, 2600.0, 2, 0.60)
        return Pair(lr, rr)
    }

    private fun genExit(): Pair<DoubleArray, DoubleArray> {
        val n = (2.4 * SR).toInt()
        val l = DoubleArray(n)
        val r = DoubleArray(n)
        // нисходящий «power down»: экспоненциальное глиссандо 1500 → 70 Гц за 1.5 с
        var ph = 0.0
        var ph2 = 0.0
        val sweepN = (1.5 * SR).toInt()
        for (i in 0 until minOf(sweepN, n)) {
            val x = i / sweepN.toDouble()
            val f = 1500.0 * Math.pow(70.0 / 1500.0, x)
            ph += TWO_PI * f / SR
            ph2 += TWO_PI * f * 1.004 / SR
            val env = Math.sin(Math.PI * minOf(1.0, x * 6.0) / 2.0) * (1.0 - x) * (1.0 - x)
            l[i] += Math.sin(ph) * 0.30 * env
            r[i] += Math.sin(ph2) * 0.30 * env
        }
        // низкий удар в момент схлопывания
        placed(l, r, 1.25, 1.0, 0.5) { addKick(it, 0.0, 0.8) }
        // тихий убывающий аккорд
        val ch = doubleArrayOf(293.66, 220.00, 174.61, 146.83)
        for (k in ch.indices) {
            placedVelvet(l, r, 0.05 + 0.18 * k, 0.3 + 0.13 * k, ch[k], 1.6, 0.12, 0.03, 0.55)
        }
        val lr = reverb(l, 0.45, 1.1, 0.80)
        val rr = reverb(r, 0.45, 1.3, 0.80)
        finishSoft(lr, 60.0, 2400.0, 2, 0.60)
        finishSoft(rr, 60.0, 2400.0, 2, 0.60)
        return Pair(lr, rr)
    }

    /** Кнопка «Назад»: мягкий нисходящий аккорд (C5 A4 F4 C4, арпеджио сверху вниз). */
    private fun genBack(): DoubleArray {
        val buf = DoubleArray((1.5 * SR).toInt())
        val notes = doubleArrayOf(523.25, 440.00, 349.23, 261.63)
        for (k in notes.indices) {
            addVelvet(buf, 0.075 * k, notes[k], 1.0, 0.26 + 0.02 * k, 0.018, 0.12, 0.45, 0.55)
        }
        val r = reverb(buf, 0.40, 0.9, 0.76)
        softLowpass(r, 1900.0, 2)
        return r
    }

    /**
     * Нежное сердцебиение, переделано с нуля: чистые синусы только в диапазоне 146-280 Гц.
     *  «туп»: 168 → 148 Гц + тихий тон 252 → 240 Гц;  «тук»: 196 → 170 Гц + тихий тон 276 → 262 Гц.
     * Атака 60 мс (sin², без щелчка), мягкое затухание, каждый тон продублирован с лёгкой расстройкой
     * (+0.6%) для бархатной «тёплой» плотности. Всё, что ниже 130 Гц, срезано до и после реверберации
     * (24 дБ/окт), всё выше ~300 Гц мягко приглушено: никаких хрипов, низкого гула и острых гармоник.
     */
    private fun genHeartbeat(): DoubleArray {
        val buf = DoubleArray((1.2 * SR).toInt())
        // «туп»
        addVelvetThump(buf, 0.00, 168.0, 148.0, 0.50, 1.00, 6.5, 0.060)
        addVelvetThump(buf, 0.00, 168.0 * 1.006, 148.0 * 1.006, 0.50, 0.45, 6.5, 0.060)
        addVelvetThump(buf, 0.00, 252.0, 240.0, 0.40, 0.20, 8.5, 0.060)
        // «тук»
        addVelvetThump(buf, 0.30, 196.0, 170.0, 0.50, 0.80, 7.0, 0.060)
        addVelvetThump(buf, 0.30, 196.0 * 1.006, 170.0 * 1.006, 0.50, 0.36, 7.0, 0.060)
        addVelvetThump(buf, 0.30, 276.0, 262.0, 0.40, 0.16, 9.0, 0.060)
        highpass(buf, 130.0, 2)
        val r = reverb(buf, 0.16, 0.55, 0.66)
        highpass(r, 130.0, 2)
        softLowpass(r, 300.0, 2)
        fadeEnd(r, 0.15)
        return r
    }

    // ------------------------------------------------------------------ голос

    /** Приводит максимум громкости к заданному уровню. */
    private fun normalize(x: DoubleArray, target: Double) {
        var peak = 0.0
        for (v in x) peak = max(peak, abs(v))
        if (peak > 0.0) {
            val g = target / peak
            for (i in x.indices) x[i] *= g
        }
    }

    /**
     * Гласный звук: пилообразный источник голоса + три формантных резонатора.
     * f0a -> f0b: как меняется высота тона; f1..f3: форманты («о», «а» и т.д.);
     * breath: шумовое придыхание в начале («х»).
     */
    private fun addVoice(
        out: DoubleArray, startSec: Double, durSec: Double,
        f0a: Double, f0b: Double,
        f1: Double, f2: Double, f3: Double,
        vol: Double, vibrato: Double, breath: Double, soft: Boolean = false
    ) {
        val start = (startSec * SR).toInt()
        val n = (durSec * SR).toInt()
        val fr = doubleArrayOf(f1, f2, f3)
        val bw = doubleArrayOf(90.0, 110.0, 170.0)
        val gain = doubleArrayOf(1.0, 0.8, 0.5)
        val b1 = DoubleArray(3)
        val b2 = DoubleArray(3)
        val a = DoubleArray(3)
        for (k in 0 until 3) {
            val r = exp(-PI * bw[k] / SR)
            b1[k] = 2.0 * r * cos(TWO_PI * fr[k] / SR)
            b2[k] = -r * r
            a[k] = 1.0 - r
        }
        val y1 = DoubleArray(3)
        val y2 = DoubleArray(3)
        var phase = 0.0
        var seed = 12345L
        var lp = 0.0
        for (i in 0 until n) {
            val idx = start + i
            if (idx < 0) continue
            if (idx >= out.size) break
            val t = i.toDouble() / SR
            val p = i.toDouble() / n
            val f0 = (f0a + (f0b - f0a) * p) * (1.0 + vibrato * sin(TWO_PI * 5.5 * t))
            phase += TWO_PI * f0 / SR
            if (phase > TWO_PI) phase -= TWO_PI
            val saw = phase / PI - 1.0
            seed = (seed * 1103515245L + 12345L) and 0x7fffffffL
            val noise = (seed.toDouble() / 2147483647.0) * 2.0 - 1.0
            val hn = if (t < 0.07) breath * noise * (1.0 - t / 0.07) else 0.0
            lp += 0.12 * (saw - lp)
            val x = (if (soft) lp * 3.0 else saw) + hn
            var s = 0.0
            for (k in 0 until 3) {
                val y = a[k] * x + b1[k] * y1[k] + b2[k] * y2[k]
                y2[k] = y1[k]
                y1[k] = y
                s += gain[k] * y
            }
            val env = min(1.0, t / (if (soft) 0.05 else 0.03)) * min(1.0, (durSec - t) / 0.08) * (0.6 + 0.4 * exp(-6.0 * t))
            out[idx] += vol * env * s
        }
    }

    /** «Хо-Хо-Хо!»: три низких басовых слога. */
    private fun genHoHo(): DoubleArray {
        val buf = DoubleArray((2.0 * SR).toInt())
        addVoice(buf, 0.00, 0.42, 150.0, 120.0, 470.0, 820.0, 2500.0, 1.0, 0.025, 0.9, true)
        addVoice(buf, 0.50, 0.42, 140.0, 108.0, 470.0, 820.0, 2500.0, 1.0, 0.025, 0.9, true)
        addVoice(buf, 1.00, 0.80, 130.0, 80.0, 450.0, 780.0, 2450.0, 1.0, 0.03, 0.9, true)
        normalize(buf, 0.80)
        lowpass(buf, 4500.0)
        return reverb(buf, 0.30, 0.8, 0.72)
    }

    /**
     * Мягкое «а-ой» в стерео: первый слог слева, второй справа,
     * у каналов разная реверберация, поэтому звук объёмный.
     */
    private fun genIcqStereo(): Pair<DoubleArray, DoubleArray> {
        val n = (1.3 * SR).toInt()
        val a = DoubleArray(n)
        val b = DoubleArray(n)
        addVoice(a, 0.00, 0.22, 300.0, 350.0, 600.0, 1100.0, 2400.0, 1.0, 0.0, 0.0, true)
        addVoice(b, 0.24, 0.50, 380.0, 235.0, 450.0, 800.0, 2500.0, 1.0, 0.012, 0.0, true)
        normalize(a, 0.80)
        normalize(b, 0.80)
        val l = DoubleArray(n) { a[it] * 0.90 + b[it] * 0.35 }
        val r = DoubleArray(n) { a[it] * 0.35 + b[it] * 0.90 }
        val lr = reverb(l, 0.40, 0.95, 0.80)
        val rr = reverb(r, 0.40, 1.10, 0.80)
        lowpass(lr, 4200.0)
        lowpass(rr, 4200.0)
        return Pair(lr, rr)
    }


    // ------------------------------------------------- мягкие тона с ADSR

    /** Аккорды плиток: у каждой плитки свой. */
    private val TILE_CHORDS = arrayOf(
        doubleArrayOf(261.63, 329.63, 392.00),           // Мой телефон: C
        doubleArrayOf(293.66, 369.99, 440.00),           // Wi-Fi: D
        doubleArrayOf(329.63, 392.00, 493.88),           // Bluetooth: Em
        doubleArrayOf(392.00, 493.88, 587.33),           // GPS: G
        doubleArrayOf(440.00, 554.37, 659.25),           // SOTA: A
        doubleArrayOf(349.23, 440.00, 523.25, 659.25)    // Погода: Fmaj7
    )

    /** Плавная ступенька 0..1 (без углов на стыках). */
    private fun smooth(x: Double): Double {
        val c = x.coerceIn(0.0, 1.0)
        return c * c * (3.0 - 2.0 * c)
    }

    /**
     * Чистая синусоида с огибающей ADSR: плавная атака, мягкий спад до уровня
     * удержания, медленное затухание и косинусное release до нуля: щелчков нет.
     */
    private fun addAdsr(
        out: DoubleArray, startSec: Double, freq: Double, durSec: Double, vol: Double,
        attack: Double = 0.035, decay: Double = 0.14, sustain: Double = 0.55, release: Double = 0.40
    ) {
        val start = (startSec * SR).toInt()
        val n = (durSec * SR).toInt()
        for (i in 0 until n) {
            val idx = start + i
            if (idx < 0) continue
            if (idx >= out.size) break
            val t = i.toDouble() / SR
            var env = when {
                t < attack -> sin(0.5 * PI * (t / attack)).let { it * it }
                t < attack + decay -> 1.0 - (1.0 - sustain) * smooth((t - attack) / decay)
                else -> sustain * exp(-1.7 * (t - attack - decay))
            }
            if (t > durSec - release) {
                env *= 0.5 * (1.0 + cos(PI * (t - (durSec - release)) / release))
            }
            val w = sin(TWO_PI * freq * t) +
                0.50 * sin(TWO_PI * freq * 1.003 * t) +
                0.16 * sin(TWO_PI * freq * 2.0 * t) * exp(-4.0 * t)
            out[idx] += vol * env * w
        }
    }

    /** Аккорд плитки: лёгкое арпеджио (по 45 мс) и мягкая реверберация. */
    private fun genTile(kind: Int): DoubleArray {
        val chord = TILE_CHORDS[kind.coerceIn(0, TILE_CHORDS.size - 1)]
        val buf = DoubleArray((1.5 * SR).toInt())
        for (k in chord.indices) {
            addAdsr(buf, 0.045 * k, chord[k], 1.0, 0.34 / (1.0 + 0.15 * k))
        }
        val r = reverb(buf, 0.35, 0.9, 0.74)
        lowpass(r, 3600.0)
        return r
    }

    /** Одна «нота» низкого тона с плавающей частотой, плавной атакой и длинным хвостом. */
    private fun addDeep(
        out: DoubleArray, startSec: Double, f0: Double, f1: Double, durSec: Double,
        vol: Double, attack: Double, decay: Double
    ) {
        val start = (startSec * SR).toInt()
        val n = (durSec * SR).toInt()
        var phase = 0.0
        for (i in 0 until n) {
            val idx = start + i
            if (idx < 0) continue
            if (idx >= out.size) break
            val t = i.toDouble() / SR
            val f = f1 + (f0 - f1) * exp(-3.0 * t)
            phase += TWO_PI * f / SR
            var env = sin(0.5 * PI * min(1.0, t / attack)).let { it * it } * exp(-decay * t)
            val tail = 0.25
            if (t > durSec - tail) env *= 0.5 * (1.0 + cos(PI * (t - (durSec - tail)) / tail))
            val s = sin(phase) +
                0.32 * sin(2.0 * phase) * exp(-1.5 * t) +
                0.10 * sin(3.0 * phase) * exp(-2.5 * t)
            out[idx] += vol * env * s
        }
    }

    /** Сонар: глубокий мягкий импульс и два эха; в каналах разная реверберация, звук объёмный. */
    private fun genSonarStereo(): Pair<DoubleArray, DoubleArray> {
        val n = (4.2 * SR).toInt()
        val l = DoubleArray(n)
        val r = DoubleArray(n)
        addDeep(l, 0.00, 150.0, 104.0, 2.4, 0.90, 0.10, 1.5)
        addDeep(r, 0.02, 150.0, 104.0, 2.4, 0.90, 0.10, 1.5)
        addDeep(l, 1.35, 138.0, 98.0, 2.0, 0.34, 0.12, 1.9)
        addDeep(r, 1.47, 138.0, 98.0, 2.0, 0.34, 0.12, 1.9)
        addDeep(l, 2.55, 128.0, 92.0, 1.6, 0.14, 0.14, 2.3)
        addDeep(r, 2.43, 128.0, 92.0, 1.6, 0.14, 0.14, 2.3)
        val lr = reverb(l, 0.60, 1.5, 0.84)
        val rr = reverb(r, 0.60, 1.8, 0.84)
        lowpass(lr, 1100.0)
        lowpass(rr, 1100.0)
        return Pair(lr, rr)
    }

    /**
     * Плавный радиоимпульс SOTA (цикл ~3 с, как анимация вышки): две мягкие глиссандо-волны
     * уходят вверх от вышки, в момент «долёта» звучит тихий двойной тон приёма. Без писка.
     */
    private fun genSotaPulse(): DoubleArray {
        val buf = DoubleArray((3.0 * SR).toInt())
        // медленные низкие волны с долгой атакой и долгим спадом: без резких фронтов
        addGlide(buf, 0.00, 196.0, 349.23, 2.20, 0.26, 1.00, 0.95)
        addGlide(buf, 0.20, 246.94, 440.0, 2.10, 0.10, 1.05, 0.95)
        addVelvet(buf, 1.58, 392.00, 1.3, 0.14, 0.18, 0.25, 0.55, 0.90, 0.0)   // G4
        addVelvet(buf, 1.64, 493.88, 1.2, 0.08, 0.18, 0.25, 0.55, 0.90, 0.0)   // B4
        val r = reverb(buf, 0.45, 0.9, 0.78)
        highpass(r, 120.0, 2)
        softLowpass(r, 1300.0, 3)
        fadeEnd(r, 0.35)
        return r
    }

    /**
     * «Цинь…» SOTA: чистый колокольчик. Основной тон E6 (1318.51 Гц) и тихий обертон E7 (2637.02 Гц, быстрее затухает),
     * атака 8 мс (sin², без щелчка), экспоненциальное «бархатное» затухание (хвост ~260 мс), косинусный fade-out в конце буфера.
     * Без реверберации и фильтров: один дешёвый проход, результат кэшируется.
     */
    private fun genSotaPing(): DoubleArray {
        val n = (0.40 * SR).toInt()
        val buf = DoubleArray(n)
        val f0 = 1318.51
        val f1 = 2637.02
        val attack = 0.008
        for (i in 0 until n) {
            val t = i.toDouble() / SR
            val a = if (t < attack) sin(0.5 * PI * t / attack).let { it * it } else 1.0
            val e0 = a * exp(-t / 0.075)
            val e1 = a * exp(-t / 0.042)
            buf[i] = e0 * sin(TWO_PI * f0 * t) + 0.22 * e1 * sin(TWO_PI * f1 * t)
        }
        fadeEnd(buf, 0.06)
        return buf
    }

    // ------------------------------------------------- бархатные тона (Wi-Fi, GPS)

    private fun triangleWave(phase: Double): Double = (2.0 / PI) * asin(sin(phase))

    /** Нижние частоты без писка: несколько проходов однополюсного фильтра дают крутой спад. */
    private fun softLowpass(x: DoubleArray, cutoffHz: Double, passes: Int = 3) {
        repeat(passes) { lowpass(x, cutoffHz) }
    }

    /**
     * Бархатная нота: чистый синус плюс немного треугольника, лёгкое расстроенное дублирование,
     * ADSR без щелчков (атака sin², спад до sustain, медленное затухание, косинусный release).
     * [subMix] — примесь треугольника на октаву ниже; для нот ниже 220 Гц ставьте 0.0,
     * чтобы под-октава не уходила в хрип микродинамика.
     */
    private fun addVelvet(
        out: DoubleArray, startSec: Double, freq: Double, durSec: Double, vol: Double,
        attack: Double, decay: Double, sustain: Double, release: Double,
        subMix: Double = 0.22
    ) {
        val start = (startSec * SR).toInt()
        val n = (durSec * SR).toInt()
        for (i in 0 until n) {
            val idx = start + i
            if (idx < 0) continue
            if (idx >= out.size) break
            val t = i.toDouble() / SR
            var env = when {
                t < attack -> sin(0.5 * PI * (t / attack)).let { it * it }
                t < attack + decay -> 1.0 - (1.0 - sustain) * smooth((t - attack) / decay)
                else -> sustain * exp(-0.9 * (t - attack - decay))
            }
            if (t > durSec - release) {
                env *= 0.5 * (1.0 + cos(PI * (t - (durSec - release)) / release))
            }
            val w = sin(TWO_PI * freq * t) +
                0.55 * sin(TWO_PI * freq * 1.002 * t) +
                subMix * triangleWave(TWO_PI * freq * 0.5 * t)
            out[idx] += vol * env * w
        }
    }

    /** Плавное глиссандо чистого синуса: sin²-атака, косинусный release, лёгкое «дыхание» громкости. */
    private fun addGlide(
        out: DoubleArray, startSec: Double, fa: Double, fb: Double, durSec: Double,
        vol: Double, attack: Double, release: Double
    ) {
        val start = (startSec * SR).toInt()
        val n = (durSec * SR).toInt()
        var phase = 0.0
        for (i in 0 until n) {
            val idx = start + i
            if (idx < 0) continue
            if (idx >= out.size) break
            val t = i.toDouble() / SR
            val p = i.toDouble() / n
            phase += TWO_PI * (fa + (fb - fa) * smooth(p)) / SR
            var env = sin(0.5 * PI * min(1.0, t / attack)).let { it * it }
            if (t > durSec - release) {
                env *= 0.5 * (1.0 + cos(PI * (t - (durSec - release)) / release))
            }
            val breath = 1.0 + 0.10 * sin(TWO_PI * 5.0 * t)
            val w = sin(phase) + 0.50 * sin(1.004 * phase) + 0.18 * sin(2.0 * phase) * exp(-2.0 * t)
            out[idx] += vol * env * breath * w
        }
    }

    /** «Эфир»: полосовой шум (фильтр Чемберлина), центральная частота плавно плывёт от fa к fb. */
    private fun addAirSweep(
        out: DoubleArray, startSec: Double, durSec: Double, fa: Double, fb: Double, vol: Double,
        seed0: Long = 987654321L
    ) {
        val start = (startSec * SR).toInt()
        val n = (durSec * SR).toInt()
        var low = 0.0
        var band = 0.0
        var seed = seed0
        val q = 0.35
        for (i in 0 until n) {
            val idx = start + i
            if (idx < 0) continue
            if (idx >= out.size) break
            val p = i.toDouble() / n
            val fc = fa + (fb - fa) * smooth(p)
            val f = 2.0 * sin(PI * fc / SR)
            seed = (seed * 1103515245L + 12345L) and 0x7fffffffL
            val noise = (seed.toDouble() / 2147483647.0) * 2.0 - 1.0
            low += f * band
            val high = noise - low - q * band
            band += f * high
            val env = sin(PI * p).let { it * it }
            out[idx] += vol * env * band
        }
    }

    /**
     * Wi-Fi: воздушный радиопоиск. Эфир плывёт вверх, три тихих поисковых тона,
     * затем спокойный аккорд «сеть найдена» и мягкий спад эфира. Всё ниже ~2 кГц.
     */
    private fun genWifiSearch(): DoubleArray {
        val buf = DoubleArray((2.8 * SR).toInt())
        addAirSweep(buf, 0.00, 1.7, 500.0, 1500.0, 0.35)
        addAirSweep(buf, 1.45, 1.1, 1200.0, 700.0, 0.20)
        addVelvet(buf, 0.30, 440.00, 0.7, 0.16, 0.03, 0.12, 0.40, 0.45)   // A4
        addVelvet(buf, 0.62, 587.33, 0.7, 0.16, 0.03, 0.12, 0.40, 0.45)   // D5
        addVelvet(buf, 0.94, 659.25, 0.7, 0.16, 0.03, 0.12, 0.40, 0.45)   // E5
        addVelvet(buf, 1.45, 220.00, 1.2, 0.12, 0.06, 0.20, 0.45, 0.80)   // A3
        addVelvet(buf, 1.45, 440.00, 1.2, 0.20, 0.06, 0.20, 0.45, 0.80)   // A4
        addVelvet(buf, 1.48, 659.25, 1.1, 0.15, 0.06, 0.20, 0.45, 0.80)   // E5
        val r = reverb(buf, 0.50, 1.0, 0.78)
        softLowpass(r, 2300.0, 2)
        return r
    }

    /**
     * GPS: космический перелив (цикл 3.4 с, как анимация): глиссандо «отправка» вверх,
     * каскад пентатоники D вверх, приход в центр радара и ответный каскад вниз. Без высоких частот.
     */
    private fun genGpsLink(): DoubleArray {
        val buf = DoubleArray((3.4 * SR).toInt())
        addGlide(buf, 0.00, 196.0, 392.0, 1.5, 0.30, 0.45, 0.60)
        addGlide(buf, 1.30, 392.0, 246.94, 1.8, 0.24, 0.30, 0.90)
        val up = doubleArrayOf(293.66, 369.99, 440.00, 587.33, 739.99, 880.00)
        for (k in up.indices) {
            addVelvet(buf, 0.18 + 0.10 * k, up[k], 0.9, 0.11, 0.03, 0.12, 0.40, 0.55)
        }
        addVelvet(buf, 1.22, 293.66, 1.6, 0.20, 0.06, 0.25, 0.45, 0.90)   // приход в центр
        val down = doubleArrayOf(880.00, 739.99, 587.33, 440.00, 369.99, 293.66)
        for (k in down.indices) {
            addVelvet(buf, 1.55 + 0.13 * k, down[k], 1.0, 0.09, 0.03, 0.12, 0.40, 0.60)
        }
        val r = reverb(buf, 0.55, 1.2, 0.82)
        softLowpass(r, 2200.0, 2)
        return r
    }

    /** Мелодичное мягкое арпеджио (пентатоника G): синус и треугольник, фильтр срезает верх. */
    private fun genShareChime(): DoubleArray {
        val buf = DoubleArray((2.0 * SR).toInt())
        val notes = doubleArrayOf(392.00, 493.88, 587.33, 783.99)           // G4 B4 D5 G5
        for (k in notes.indices) {
            addVelvet(buf, 0.11 * k, notes[k], 1.2, 0.34 / (1.0 + 0.2 * k), 0.025, 0.12, 0.50, 0.70)
        }
        val r = reverb(buf, 0.40, 1.0, 0.78)
        softLowpass(r, 2400.0)
        return r
    }

    // ------------------------------------------------- вспомогательное для новых звуков

    /** Косинусное затухание последних [sec] секунд: конец буфера всегда приходит в ноль. */
    private fun fadeEnd(x: DoubleArray, sec: Double) {
        val m = (sec * SR).toInt().coerceIn(1, x.size)
        for (i in 0 until m) {
            x[x.size - m + i] *= 0.5 * (1.0 + cos(PI * i / m))
        }
    }

    /**
     * Финальная обработка под микродинамик: срез ниже [lowCut] Гц (24 дБ/окт), мягкий срез
     * выше [highCut] Гц и затухание на конце буфера.
     */
    private fun finishSoft(
        x: DoubleArray, lowCut: Double = 115.0, highCut: Double = 2200.0,
        passes: Int = 2, fade: Double = 0.30
    ) {
        highpass(x, lowCut, 2)
        softLowpass(x, highCut, passes)
        fadeEnd(x, fade)
    }

    /**
     * Кладёт звук в стерео-пару: [gen] рисует ноту в отдельный буфер длиной [durSec]
     * (начало 0.0), затем он ставится в [startSec] с панорамой [pan] (0 = лево, 1 = право).
     */
    private fun placed(
        l: DoubleArray, r: DoubleArray, startSec: Double, durSec: Double, pan: Double,
        gen: (DoubleArray) -> Unit
    ) {
        val n = (durSec * SR).toInt()
        val tmp = DoubleArray(n)
        gen(tmp)
        val a = pan.coerceIn(0.0, 1.0) * PI / 2.0
        val gl = cos(a)
        val gr = sin(a)
        val s = (startSec * SR).toInt()
        for (i in 0 until n) {
            val idx = s + i
            if (idx < 0) continue
            if (idx >= l.size || idx >= r.size) break
            l[idx] += tmp[i] * gl
            r[idx] += tmp[i] * gr
        }
    }

    private fun placedVelvet(
        l: DoubleArray, r: DoubleArray, startSec: Double, pan: Double, freq: Double,
        durSec: Double, vol: Double, attack: Double = 0.04, release: Double = durSec * 0.55
    ) = placed(l, r, startSec, durSec, pan) {
        addVelvet(it, 0.0, freq, durSec, vol, attack, 0.14, 0.45, release, if (freq < 220.0) 0.0 else 0.22)
    }

    private fun placedGlide(
        l: DoubleArray, r: DoubleArray, startSec: Double, pan: Double, fa: Double, fb: Double,
        durSec: Double, vol: Double, attack: Double, release: Double
    ) = placed(l, r, startSec, durSec, pan) {
        addGlide(it, 0.0, fa, fb, durSec, vol, attack, release)
    }

    private fun placedPluck(
        l: DoubleArray, r: DoubleArray, startSec: Double, pan: Double, freq: Double,
        durSec: Double, vol: Double, decay: Double, bell: Double = 0.0
    ) = placed(l, r, startSec, durSec, pan) {
        addPluck(it, 0.0, freq, durSec, vol, decay, bell)
    }

    /**
     * Мягкая «цифровая капелька»: sin² атака 12 мс, быстрое экспоненциальное затухание,
     * тихий октавный обертон и (по желанию) стеклянный неоктавный обертон [bell].
     */
    private fun addPluck(
        out: DoubleArray, startSec: Double, freq: Double, durSec: Double, vol: Double,
        decay: Double, bell: Double = 0.0
    ) {
        val start = (startSec * SR).toInt()
        val n = (durSec * SR).toInt()
        val rel = min(0.25, durSec * 0.4)
        for (i in 0 until n) {
            val idx = start + i
            if (idx < 0) continue
            if (idx >= out.size) break
            val t = i.toDouble() / SR
            var env = sin(0.5 * PI * min(1.0, t / 0.012)).let { it * it } * exp(-decay * t)
            if (t > durSec - rel) env *= 0.5 * (1.0 + cos(PI * (t - (durSec - rel)) / rel))
            val w = sin(TWO_PI * freq * t) +
                0.28 * sin(TWO_PI * freq * 2.0 * t) * exp(-decay * 1.5 * t) +
                bell * sin(TWO_PI * freq * 2.76 * t) * exp(-decay * 2.0 * t)
            out[idx] += vol * env * w
        }
    }

    /** Тёплый «вдох»: чистые синусы с плавным нарастанием и спадом по sin² (без под-баса). */
    private fun addSwell(out: DoubleArray, startSec: Double, durSec: Double, freq: Double, vol: Double) {
        val start = (startSec * SR).toInt()
        val n = (durSec * SR).toInt()
        for (i in 0 until n) {
            val idx = start + i
            if (idx < 0) continue
            if (idx >= out.size) break
            val t = i.toDouble() / SR
            val env = sin(PI * i.toDouble() / n).let { it * it }
            val w = sin(TWO_PI * freq * t) + 0.5 * sin(TWO_PI * freq * 1.003 * t)
            out[idx] += vol * env * w
        }
    }

    // ------------------------------------------------- новые звуки событий

    /**
     * Спящее устройство, ~8 с: два медленных «вдоха-выдоха» (мягкий воздушный шум 330-520 Гц)
     * на тёплом мягком аккорде A→G, вдали два тихих колокольчика. Нет резких атак и писка.
     */
    private fun genSleepAmbient(): DoubleArray {
        val buf = DoubleArray((8.0 * SR).toInt())
        addAirSweep(buf, 0.10, 3.60, 340.0, 520.0, 0.22, 301L)
        addAirSweep(buf, 4.00, 3.80, 330.0, 480.0, 0.18, 302L)
        addSwell(buf, 0.00, 4.0, 220.00, 0.16)    // A3
        addSwell(buf, 0.00, 4.0, 329.63, 0.10)    // E4
        addSwell(buf, 0.10, 4.0, 261.63, 0.07)    // C4
        addSwell(buf, 3.80, 4.2, 196.00, 0.14)    // G3
        addSwell(buf, 3.80, 4.2, 293.66, 0.09)    // D4
        addSwell(buf, 3.90, 4.1, 246.94, 0.06)    // B3
        addVelvet(buf, 2.40, 493.88, 1.8, 0.035, 0.12, 0.25, 0.40, 1.00)   // далёкий звон B4
        addVelvet(buf, 5.90, 392.00, 1.8, 0.030, 0.12, 0.25, 0.40, 1.00)   // G4
        val r = reverb(buf, 0.50, 1.3, 0.80)
        finishSoft(r, 115.0, 1500.0, 2, 0.40)
        return r
    }

    /**
     * Пробуждение Wi-Fi (~2.8 с): три мягких воздушных импульса в среднем регистре
     * (всё выше и ярче, но не выше ~1 кГц) и тихие тоны «просыпания» D4 → G4 → A4.
     */

    /**
     * Wi-Fi, «Радар-маяк» (5 с): очень спокойный тёплый «вдох» эфира, мягкие колокольчики пентатоники D
     * по мере роста волн и тихий аккорд «готово». Без ударов и писка, громкость низкая.
     */
    private fun genWifiWake(): DoubleArray {
        val buf = DoubleArray((5.0 * SR).toInt())
        addSwell(buf, 0.00, 5.0, 196.00, 0.10)    // G3
        addSwell(buf, 0.10, 4.8, 293.66, 0.08)    // D4
        addAirSweep(buf, 0.20, 2.2, 420.0, 700.0, 0.12, 51L)
        addAirSweep(buf, 2.50, 2.2, 700.0, 480.0, 0.09, 53L)
        val notes = doubleArrayOf(293.66, 392.00, 440.00, 587.33, 659.25, 587.33)
        for (k in notes.indices) {
            addVelvet(buf, 0.90 + 0.45 * k, notes[k], 1.4, 0.07, 0.06, 0.18, 0.40, 0.90)
        }
        addVelvet(buf, 4.00, 293.66, 1.0, 0.06, 0.08, 0.20, 0.40, 0.70)
        addVelvet(buf, 4.02, 440.00, 1.0, 0.05, 0.08, 0.20, 0.40, 0.70)
        addVelvet(buf, 4.04, 587.33, 1.0, 0.04, 0.08, 0.20, 0.40, 0.70)
        val r = reverb(buf, 0.50, 1.0, 0.78)
        finishSoft(r, 130.0, 1800.0, 2, 0.60)
        return r
    }

    /**
     * Wi-Fi, «Боевая радар-станция» (5 с): глубже и насыщеннее, но всё равно мягко: тёплая подложка,
     * плавное восходящее глиссандо, тихие ровные «пульсы» зарядки (без ударов) и мягкий цветок аккорда.
     */
    private fun genWifiPower(): DoubleArray {
        val buf = DoubleArray((5.0 * SR).toInt())
        addSwell(buf, 0.00, 5.0, 196.00, 0.12)    // G3
        addSwell(buf, 0.00, 5.0, 293.66, 0.09)    // D4
        addSwell(buf, 0.10, 4.8, 369.99, 0.06)    // F#4
        addGlide(buf, 0.20, 196.00, 392.00, 2.4, 0.10, 0.60, 0.80)
        addAirSweep(buf, 0.20, 2.6, 400.0, 1000.0, 0.10, 61L)
        addAirSweep(buf, 2.80, 1.8, 1000.0, 520.0, 0.08, 63L)
        val pulses = doubleArrayOf(0.60, 1.60, 2.50, 3.25, 3.85)
        for (k in pulses.indices) {
            addPluck(buf, pulses[k], 196.00, 0.9, 0.12, 3.2, 0.0)
        }
        val up = doubleArrayOf(293.66, 369.99, 440.00, 587.33, 739.99)
        for (k in up.indices) {
            addVelvet(buf, 1.00 + 0.38 * k, up[k], 1.1, 0.06, 0.06, 0.16, 0.40, 0.70)
        }
        addVelvet(buf, 3.60, 293.66, 1.3, 0.07, 0.10, 0.22, 0.40, 0.90)
        addVelvet(buf, 3.62, 440.00, 1.3, 0.06, 0.10, 0.22, 0.40, 0.90)
        addVelvet(buf, 3.64, 587.33, 1.3, 0.05, 0.10, 0.22, 0.40, 0.90)
        val r = reverb(buf, 0.55, 1.2, 0.80)
        finishSoft(r, 130.0, 1900.0, 2, 0.60)
        return r
    }

    /**
     * «Кто в моей сети», «Дрон-сфера» (5 с): тихие «капельки» кружат по панораме, пока сфера находит
     * устройства, мягкий пэд A moll и спокойный аккорд в конце.
     */
    private fun genLanWake(): Pair<DoubleArray, DoubleArray> {
        val n = (5.0 * SR).toInt()
        val l = DoubleArray(n)
        val r = DoubleArray(n)
        val scale = doubleArrayOf(220.00, 261.63, 293.66, 329.63, 392.00, 440.00, 523.25, 587.33)
        placedVelvet(l, r, 0.00, 0.50, 220.00, 4.6, 0.07, 0.8, 1.6)
        placedVelvet(l, r, 0.10, 0.50, 329.63, 4.4, 0.05, 0.8, 1.6)
        for (k in 0 until 14) {
            val pan = 0.5 + 0.38 * sin(k * 0.9)
            val note = scale[(k * 3) % scale.size]
            placedPluck(l, r, 0.80 + 0.22 * k, pan, note, 1.0, 0.11, 4.0, 0.08)
        }
        placedVelvet(l, r, 4.00, 0.40, 329.63, 1.0, 0.07)
        placedVelvet(l, r, 4.02, 0.50, 440.00, 1.0, 0.06)
        placedVelvet(l, r, 4.04, 0.60, 659.25, 1.0, 0.05)
        val lr = reverb(l, 0.45, 1.0, 0.78)
        val rr = reverb(r, 0.45, 1.2, 0.78)
        finishSoft(lr, 130.0, 2100.0, 2, 0.60)
        finishSoft(rr, 130.0, 2100.0, 2, 0.60)
        return Pair(lr, rr)
    }

    /**
     * «Кто в моей сети», «Сканер-паук» (5 с): другая тональность (E moll), мягкий «пинг-понг» между каналами
     * в ритме шагов лап, тёплая подложка и нисходящий хвост. Заметнее первого, но тихий и без резкости.
     */
    private fun genLanPower(): Pair<DoubleArray, DoubleArray> {
        val n = (5.0 * SR).toInt()
        val l = DoubleArray(n)
        val r = DoubleArray(n)
        val e = doubleArrayOf(329.63, 392.00, 440.00, 493.88, 587.33, 659.25)
        placedVelvet(l, r, 0.00, 0.50, 164.81, 4.8, 0.09, 0.8, 1.6)
        placedVelvet(l, r, 0.10, 0.50, 246.94, 4.6, 0.06, 0.8, 1.6)
        val zig = intArrayOf(0, 2, 1, 3, 2, 4, 3, 5, 4, 3, 2, 1, 2, 0, 1, 3, 2, 4)
        for (k in zig.indices) {
            val pan = if (k % 2 == 0) 0.18 else 0.82
            placedPluck(l, r, 0.50 + 0.17 * k, pan, e[zig[k]], 0.9, 0.12, 4.5, 0.10)
        }
        placedVelvet(l, r, 3.80, 0.35, 329.63, 1.2, 0.08)
        placedVelvet(l, r, 3.82, 0.50, 493.88, 1.2, 0.07)
        placedVelvet(l, r, 3.84, 0.65, 659.25, 1.2, 0.05)
        val tail = doubleArrayOf(659.25, 493.88, 392.00, 329.63)
        for (k in tail.indices) {
            placedPluck(l, r, 4.00 + 0.18 * k, if (k % 2 == 0) 0.25 else 0.75, tail[k], 0.7, 0.07, 4.0, 0.08)
        }
        val lr = reverb(l, 0.50, 1.1, 0.80)
        val rr = reverb(r, 0.50, 1.3, 0.80)
        finishSoft(lr, 130.0, 2200.0, 2, 0.60)
        finishSoft(rr, 130.0, 2200.0, 2, 0.60)
        return Pair(lr, rr)
    }

    private fun genWifiScan1(): DoubleArray {
        val buf = DoubleArray((2.8 * SR).toInt())
        addAirSweep(buf, 0.00, 0.65, 520.0, 780.0, 0.30, 11L)
        addAirSweep(buf, 0.50, 0.65, 600.0, 900.0, 0.26, 23L)
        addAirSweep(buf, 1.00, 0.75, 700.0, 1050.0, 0.22, 37L)
        addVelvet(buf, 0.08, 293.66, 0.9, 0.13, 0.05, 0.15, 0.40, 0.55)   // D4
        addVelvet(buf, 0.58, 392.00, 0.9, 0.13, 0.05, 0.15, 0.40, 0.55)   // G4
        addVelvet(buf, 1.08, 440.00, 1.0, 0.14, 0.05, 0.15, 0.40, 0.60)   // A4
        addVelvet(buf, 1.55, 587.33, 1.2, 0.07, 0.08, 0.20, 0.40, 0.80)   // D5, лёгкий отклик
        val r = reverb(buf, 0.50, 1.0, 0.78)
        finishSoft(r, 115.0, 1900.0)
        return r
    }

    /**
     * Усиленное сканирование Wi-Fi (~3.6 с): глубокая тёплая подложка, два плавных глиссандо,
     * широкий эфир ниже ~900 Гц, восходящий и нисходящий перелив пентатоники D.
     */
    private fun genWifiScan2(): DoubleArray {
        val buf = DoubleArray((3.6 * SR).toInt())
        addSwell(buf, 0.00, 3.6, 196.00, 0.14)    // G3
        addSwell(buf, 0.00, 3.6, 293.66, 0.12)    // D4
        addSwell(buf, 0.05, 3.5, 369.99, 0.08)    // F#4
        addGlide(buf, 0.00, 196.00, 293.66, 1.6, 0.22, 0.50, 0.60)
        addGlide(buf, 0.60, 293.66, 440.00, 1.6, 0.12, 0.45, 0.60)
        addAirSweep(buf, 0.00, 1.4, 400.0, 900.0, 0.24, 41L)
        addAirSweep(buf, 1.40, 1.5, 900.0, 500.0, 0.16, 43L)
        val up = doubleArrayOf(293.66, 369.99, 440.00, 587.33, 739.99)
        for (k in up.indices) {
            addVelvet(buf, 0.50 + 0.17 * k, up[k], 1.0, 0.11, 0.04, 0.14, 0.40, 0.60)
        }
        val down = doubleArrayOf(587.33, 440.00, 369.99, 293.66)
        for (k in down.indices) {
            addVelvet(buf, 1.90 + 0.20 * k, down[k], 1.1, 0.10, 0.04, 0.14, 0.40, 0.65)
        }
        val r = reverb(buf, 0.55, 1.2, 0.82)
        finishSoft(r, 115.0, 1900.0, 2, 0.35)
        return r
    }

    /**
     * «Кто в моей сети», первый поиск (~3.2 с): мягкие цифровые «капельки» (пентатоника A moll)
     * прыгают из канала в канал, затем спокойный аккорд «найдено» и два тихих отклика.
     */
    private fun genLanScan1(): Pair<DoubleArray, DoubleArray> {
        val n = (3.2 * SR).toInt()
        val l = DoubleArray(n)
        val r = DoubleArray(n)
        val scale = doubleArrayOf(220.00, 261.63, 293.66, 329.63, 392.00, 440.00, 523.25, 587.33, 659.25)
        val order = intArrayOf(0, 2, 4, 3, 5, 7, 6, 8)
        for (k in order.indices) {
            val pan = if (k % 2 == 0) 0.22 else 0.78
            placedPluck(l, r, 0.14 * k, pan, scale[order[k]], 1.1, 0.26 - 0.01 * k, 4.0, 0.10)
        }
        placedVelvet(l, r, 1.35, 0.40, 329.63, 1.5, 0.12)
        placedVelvet(l, r, 1.35, 0.50, 440.00, 1.5, 0.12)
        placedVelvet(l, r, 1.38, 0.60, 659.25, 1.4, 0.09)
        placedPluck(l, r, 1.70, 0.30, 523.25, 1.0, 0.10, 3.5, 0.10)
        placedPluck(l, r, 1.95, 0.70, 392.00, 1.0, 0.09, 3.5, 0.10)
        val lr = reverb(l, 0.45, 1.0, 0.78)
        val rr = reverb(r, 0.45, 1.2, 0.78)
        finishSoft(lr, 115.0, 2300.0)
        finishSoft(rr, 115.0, 2300.0)
        return Pair(lr, rr)
    }

    /**
     * «Кто в моей сети», дополнительный поиск (~3.4 с): другая тональность (E moll), быстрый
     * зигзаг «пинг-понг» между каналами, тёплая низкая подложка и нисходящий хвост.
     * Заметно отличается от Wi-Fi и от первого поиска.
     */
    private fun genLanScan2(): Pair<DoubleArray, DoubleArray> {
        val n = (3.4 * SR).toInt()
        val l = DoubleArray(n)
        val r = DoubleArray(n)
        val e = doubleArrayOf(164.81, 329.63, 392.00, 440.00, 493.88, 587.33, 659.25)
        val zig = intArrayOf(1, 3, 2, 4, 3, 5, 4, 6, 5, 4, 3, 2, 3, 1)
        placedVelvet(l, r, 0.00, 0.50, 164.81, 2.8, 0.16, 0.30, 1.20)   // E3
        placedVelvet(l, r, 0.10, 0.50, 246.94, 2.6, 0.10, 0.30, 1.20)   // B3
        for (k in zig.indices) {
            val pan = if (k % 2 == 0) 0.15 else 0.85
            val vol = 0.18 + 0.05 * sin(PI * k / zig.size)
            placedPluck(l, r, 0.105 * k, pan, e[zig[k]], 0.9, vol, 5.5, 0.16)
        }
        placedVelvet(l, r, 1.70, 0.35, 329.63, 1.6, 0.14)
        placedVelvet(l, r, 1.70, 0.50, 493.88, 1.6, 0.13)
        placedVelvet(l, r, 1.72, 0.65, 659.25, 1.6, 0.09)
        val tail = doubleArrayOf(659.25, 493.88, 392.00, 329.63)
        for (k in tail.indices) {
            val pan = if (k % 2 == 0) 0.25 else 0.75
            placedPluck(l, r, 2.20 + 0.20 * k, pan, tail[k], 0.6, 0.09, 4.0, 0.10)
        }
        val lr = reverb(l, 0.50, 1.1, 0.80)
        val rr = reverb(r, 0.50, 1.3, 0.80)
        finishSoft(lr, 115.0, 2400.0)
        finishSoft(rr, 115.0, 2400.0)
        return Pair(lr, rr)
    }

    /**
     * GPS, «получить Ваши координаты», ровно 7.0 с: тёплая подложка, «отправка» (глиссандо вверх +
     * каскад пентатоники D слева направо), пинг-понг эхо между каналами, приход в центре,
     * «ответ» (глиссандо вниз + каскад справа налево) и светлый аккорд-подтверждение.
     */
    private fun genGpsExchange1(): Pair<DoubleArray, DoubleArray> {
        val n = (7.0 * SR).toInt()
        val l = DoubleArray(n)
        val r = DoubleArray(n)
        placed(l, r, 0.00, 6.6, 0.50) { addSwell(it, 0.0, 6.6, 196.00, 0.14) }   // G3
        placed(l, r, 0.40, 6.2, 0.50) { addSwell(it, 0.0, 6.2, 293.66, 0.10) }   // D4
        placedGlide(l, r, 0.00, 0.15, 196.0, 392.0, 2.2, 0.26, 0.60, 0.80)
        placedGlide(l, r, 0.50, 0.40, 261.63, 523.25, 2.0, 0.10, 0.55, 0.80)
        val up = doubleArrayOf(293.66, 369.99, 440.00, 587.33, 739.99)
        for (k in up.indices) {
            placedVelvet(l, r, 0.30 + 0.34 * k, 0.10 + 0.20 * k, up[k], 1.1, 0.10, 0.03, 0.55)
        }
        for (e in 0 until 8) {
            val pan = if (e % 2 == 0) 0.18 else 0.82
            placedVelvet(l, r, 2.20 + 0.30 * e, pan, 587.33, 0.9, 0.13 * exp(-0.35 * e), 0.03, 0.50)
        }
        val chord = doubleArrayOf(293.66, 369.99, 440.00, 587.33)
        for (k in chord.indices) {
            placedVelvet(l, r, 3.30 + 0.03 * k, 0.5, chord[k], 2.4, 0.14 / (1.0 + 0.15 * k), 0.08, 1.30)
        }
        placedGlide(l, r, 3.70, 0.70, 392.0, 246.94, 2.4, 0.18, 0.50, 1.00)
        val down = doubleArrayOf(739.99, 587.33, 440.00, 369.99, 293.66)
        for (k in down.indices) {
            placedVelvet(l, r, 4.10 + 0.30 * k, 0.90 - 0.20 * k, down[k], 1.0, 0.09, 0.03, 0.55)
        }
        val fin = doubleArrayOf(293.66, 440.00, 587.33, 739.99)
        for (k in fin.indices) {
            placedVelvet(l, r, 5.50 + 0.04 * k, 0.5, fin[k], 1.5, 0.13 / (1.0 + 0.12 * k), 0.10, 0.90)
        }
        val lr = reverb(l, 0.55, 1.3, 0.82)
        val rr = reverb(r, 0.55, 1.6, 0.82)
        finishSoft(lr, 115.0, 2100.0, 2, 0.45)
        finishSoft(rr, 115.0, 2100.0, 2, 0.45)
        return Pair(lr, rr)
    }

    /**
     * GPS, «повторить сигнал на землю», ровно 25.0 с — музыка к шоу «триангуляция»:
     * 0–3.2 с главный спутник зовёт волнами в космос (мягкие «пинги»), 3–6.5 с вылетают два помощника
     * (у каждого восходящий свист), 6.4–7.2 с общий аккорд, 7.2–10 с разлёт по панораме,
     * 9.6–17 с растут круги (ускоряющийся пульс, две расстроенные ноты сходятся в унисон — «поправка часов»),
     * 17 с круги сошлись в точку, 18.3 с лазер, 19.1 с попадание, 19.45 с флаг (колокольчики),
     * 21.6–25 с помощники улетают: нисходящий каскад, финальный аккорд и «выдох».
     * Всё мягкое, ниже ~2.1 кГц, без шума и резких атак.
     */
    private fun genGpsExchange2(): Pair<DoubleArray, DoubleArray> {
        val n = (25.0 * SR).toInt()
        val l = DoubleArray(n)
        val r = DoubleArray(n)
        val pent = doubleArrayOf(293.66, 369.99, 440.00, 587.33, 739.99, 880.00)
        // три спутника: главный слева (0.20, напротив станции), два помощника из люка станции (справа от него: 0.42 и 0.68); станция справа (0.80)
        val satPan = doubleArrayOf(0.20, 0.42, 0.68)
        // подложка
        placed(l, r, 0.00, 24.6, 0.50) { addSwell(it, 0.0, 24.6, 196.00, 0.13) }   // G3
        placed(l, r, 0.00, 24.2, 0.50) { addSwell(it, 0.0, 24.2, 293.66, 0.09) }   // D4
        placed(l, r, 9.00, 11.00, 0.50) { addSwell(it, 0.0, 11.0, 246.94, 0.07) }  // B3, пока растут круги
        // 0–1.4 с: главный спутник посылает сигнал на станцию — взлетающий тон и три мягких «пинга»
        placedGlide(l, r, 0.00, 0.20, 196.00, 392.00, 1.4, 0.16, 0.50, 0.80)
        val ping = doubleArrayOf(440.00, 587.33, 739.99)
        for (k in ping.indices) {
            placedPluck(l, r, 0.15 + 0.30 * k, 0.30 + 0.25 * k, ping[k], 1.6, 0.10, 2.6, 0.06)
        }
        // 0.5–3.0 с: станция прилетает справа — нарастающий «пролёт» и плавное торможение (тон падает и затихает)
        placedGlide(l, r, 0.50, 0.95, 880.00, 196.00, 2.5, 0.10, 0.60, 1.40)
        placedGlide(l, r, 0.90, 0.88, 440.00, 130.81, 2.3, 0.07, 0.60, 1.40)
        placedVelvet(l, r, 2.90, 0.80, 146.83, 1.4, 0.10, 0.10, 0.80)
        // 3.0–3.6 с: люк на верху станции открывается — низкий воздушный подъём и мягкий «щелчок» замка
        placedGlide(l, r, 3.00, 0.80, 110.00, 330.00, 0.9, 0.09, 0.35, 0.50)
        placedPluck(l, r, 3.55, 0.80, 392.00, 0.7, 0.08, 4.0, 0.03)
        // 3.7–5.4 с: два помощника вылетают вверх через люк по очереди (3.7 и 4.1 с)
        val outAt = doubleArrayOf(3.70, 4.10)
        val outF = doubleArrayOf(246.94, 293.66)
        for (k in outAt.indices) {
            placedGlide(l, r, outAt[k], satPan[k + 1], outF[k], outF[k] * 2.0, 1.3, 0.14, 0.30, 0.80)
            placedVelvet(l, r, outAt[k] + 1.1, satPan[k + 1], outF[k] * 2.0, 1.3, 0.07, 0.10, 0.80)
        }
        // 4.9–5.5 с: люк закрывается — мягкий нисходящий тон
        placedGlide(l, r, 4.90, 0.80, 330.00, 110.00, 0.7, 0.07, 0.20, 0.50)
        // главный занимает позицию слева (1.9 с), помощники расходятся после вылета (4.0 и 4.45 с)
        val settleF = doubleArrayOf(392.00, 293.66, 349.23)
        val settleAt = doubleArrayOf(1.90, 4.00, 4.45)
        for (k in settleF.indices) {
            placedGlide(l, r, settleAt[k], satPan[k], settleF[k] * 0.75, settleF[k], 1.6, 0.09, 0.50, 0.90)
        }
        // 5.6–8.4 с: позиции заняты — общий мягкий аккорд
        val gath = doubleArrayOf(196.00, 293.66, 392.00, 587.33)
        for (k in satPan.indices) {
            placedVelvet(l, r, 5.60 + 0.05 * k, satPan[k], gath[k], 2.4, 0.08, 0.20, 1.40)
        }
        for (k in gath.indices) {
            placedVelvet(l, r, 7.00 + 0.04 * k, 0.5, gath[k], 1.9, 0.10, 0.18, 1.20)
        }
        // 7.6–10 с: тройка на связи — тона расходятся по панораме
        val spread = doubleArrayOf(440.00, 587.33, 739.99)
        for (k in spread.indices) {
            placedGlide(l, r, 7.60 + 0.15 * k, satPan[k], spread[k] * 0.5, spread[k], 2.2, 0.08, 0.60, 1.20)
        }
        // 9.6–11.25 с: рождение кругов — по восходящему глиссандо на каждый из четырёх
        val capF = doubleArrayOf(293.66, 369.99, 440.00, 554.37)
        val capPan = doubleArrayOf(0.12, 0.88, 0.30, 0.70)
        for (k in capF.indices) {
            placedGlide(l, r, 9.60 + 0.55 * k, capPan[k], capF[k], capF[k] * 1.5, 1.1, 0.07, 0.30, 0.70)
        }
        // 9.8–17 с: пульс растущих кругов — арпеджио, которое всё ускоряется
        var tp = 9.80
        var k2 = 0
        while (tp < 16.90) {
            val prog = (tp - 9.80) / 7.10
            val pan = 0.5 + 0.38 * sin(k2 * 0.9)
            placedPluck(l, r, tp, pan, pent[(k2 * 2 + k2 / 4) % pent.size], 0.55, 0.045 + 0.05 * prog, 5.0, 0.10)
            tp += 0.50 - 0.36 * prog
            k2++
        }
        // 14.5–17 с: «поправка часов» — две расстроенные ноты сходятся в унисон
        placedGlide(l, r, 14.50, 0.35, 440.00 * 1.06, 440.00, 2.5, 0.07, 0.60, 0.80)
        placedGlide(l, r, 14.50, 0.65, 440.00 * 0.94, 440.00, 2.5, 0.07, 0.60, 0.80)
        // 15.8–18.3 с: два помощника одновременно передают энергию главному — два глиссандо сходятся к его стороне
        placedGlide(l, r, 15.80, 0.42, 330.00, 880.00, 2.5, 0.07, 0.80, 0.90)
        placedGlide(l, r, 15.80, 0.68, 392.00, 990.00, 2.5, 0.06, 0.80, 0.90)
        // 17 с: круги сошлись в одной точке — светлый аккорд и «звоночек» прицела
        val lock = doubleArrayOf(293.66, 440.00, 587.33, 880.00)
        for (k in lock.indices) {
            placedVelvet(l, r, 17.00 + 0.03 * k, 0.5, lock[k], 2.0, 0.12, 0.08, 1.00)
        }
        placedPluck(l, r, 17.00, 0.5, 1318.51, 1.4, 0.07, 3.0, 0.05)
        // 17.2–18.3 с: зарядка, 18.3 с выстрел лазера (быстрое падение тона)
        placedGlide(l, r, 17.20, 0.50, 220.00, 1320.00, 1.1, 0.09, 0.50, 0.60)
        placedGlide(l, r, 18.30, 0.50, 1760.00, 330.00, 0.8, 0.10, 0.10, 0.50)
        // 19.1 с: попадание, 19.45 с — флаг (колокольчики)
        placedVelvet(l, r, 19.10, 0.5, 98.00, 1.6, 0.18, 0.03, 1.00)
        placedVelvet(l, r, 19.10, 0.5, 196.00, 1.6, 0.10, 0.03, 1.00)
        val bells = doubleArrayOf(659.25, 880.00, 1046.50, 1318.50)
        for (k in bells.indices) {
            placedPluck(l, r, 19.45 + 0.12 * k, 0.35 + 0.10 * k, bells[k], 1.6, 0.08, 3.0, 0.05)
        }
        // 20.3–21.5 с: тёплый собирающий аккорд
        val warm = doubleArrayOf(196.00, 293.66, 369.99, 440.00)
        for (k in warm.indices) {
            placedVelvet(l, r, 20.30 + 0.05 * k, 0.5, warm[k], 1.8, 0.11, 0.12, 1.00)
        }
        // 20.4–21.0 с: помощники отходят от точек зависания — спокойный каскад к станции (вправо по панораме)
        val down = doubleArrayOf(880.00, 739.99)
        for (k in down.indices) {
            placedVelvet(l, r, 20.40 + 0.25 * k, 0.45 + 0.20 * k, down[k], 1.1, 0.08, 0.03, 0.60)
        }
        // 20.6–21.2 с: люк открывается для возвращения
        placedGlide(l, r, 20.60, 0.80, 110.00, 330.00, 0.9, 0.08, 0.35, 0.50)
        // 20.9–22.5 с: помощники возвращаются в станцию через люк по очереди (20.9 и 21.2 с), на каждом заходе — нисходящий свист
        val backAt = doubleArrayOf(20.90, 21.20)
        val backPan = doubleArrayOf(0.62, 0.78)
        val backF = doubleArrayOf(740.00, 660.00)
        for (k in backAt.indices) {
            placedGlide(l, r, backAt[k], backPan[k], backF[k], backF[k] * 0.45, 1.2, 0.07, 0.20, 0.80)
        }
        // 23.6–25 с: финальный аккорд: станция улетела, главный остаётся на орбите
        val fin = doubleArrayOf(293.66, 440.00, 587.33, 739.99)
        for (k in fin.indices) {
            placedVelvet(l, r, 23.60 + 0.04 * k, 0.5, fin[k], 1.35, 0.14 / (1.0 + 0.12 * k), 0.10, 0.85)
        }
        // 22.6–23.1 с: люк закрывается; 23.2–24.9 с станция улетает вправо — нарастающий «пролёт» с затуханием
        placedGlide(l, r, 22.60, 0.80, 330.00, 110.00, 0.7, 0.07, 0.20, 0.50)
        placedGlide(l, r, 23.20, 0.80, 196.00, 880.00, 1.7, 0.11, 0.50, 1.10)
        // 22.2 и 22.5 с: мягкие «щелчки» — помощники вошли в станцию
        val dockAt = doubleArrayOf(22.20, 22.50)
        val dockF = doubleArrayOf(293.66, 220.00)
        for (k in dockAt.indices) {
            placedPluck(l, r, dockAt[k], backPan[k], dockF[k], 0.50, 0.08, 4.0, 0.03)
        }
        val lr = reverb(l, 0.58, 1.4, 0.84)
        val rr = reverb(r, 0.58, 1.7, 0.84)
        finishSoft(lr, 115.0, 2100.0, 2, 0.40)
        finishSoft(rr, 115.0, 2100.0, 2, 0.40)
        return Pair(lr, rr)
    }

    /**
     * GPS, сценарий 1, ровно 10.0 с: музыка к сжатому шоу одного спутника (тональность до-мажор, светлее и проще,
     * чем у сценария 2). 0–1.2 с зов, 0.7–1.7 с взлёт, 1.7–3.8 с луч ощупывает Землю, 3.9–6.8 с растущие круги
     * (ускоряющийся пульс), 6.8 с круги сошлись, 7.3 с лазер, 7.64 с попадание, 7.78 с флаг (колокольчики),
     * 8.7–9.5 с спутник возвращается на орбиту, 9.2–10 с финальный аккорд. Всё мягкое, ниже ~2.1 кГц.
     */
    private fun genGpsScan10(): Pair<DoubleArray, DoubleArray> {
        val n = (10.0 * SR).toInt()
        val l = DoubleArray(n)
        val r = DoubleArray(n)
        val pent = doubleArrayOf(261.63, 329.63, 392.00, 523.25, 659.25, 784.00)
        // подложка
        placed(l, r, 0.00, 9.7, 0.50) { addSwell(it, 0.0, 9.7, 130.81, 0.13) }   // C3
        placed(l, r, 0.00, 9.4, 0.50) { addSwell(it, 0.0, 9.4, 196.00, 0.09) }   // G3
        placed(l, r, 3.80, 4.40, 0.50) { addSwell(it, 0.0, 4.4, 164.81, 0.07) }  // E3, пока растут круги
        // 0–1.2 с: зов — взлетающий тон и три мягких «пинга»
        placedGlide(l, r, 0.00, 0.50, 261.63, 523.25, 0.9, 0.17, 0.45, 0.80)
        val ping = doubleArrayOf(659.25, 783.99, 987.77)
        for (k in ping.indices) {
            placedPluck(l, r, 0.15 + 0.25 * k, 0.30 + 0.20 * k, ping[k], 0.9, 0.09, 3.0, 0.06)
        }
        // 0.7–1.7 с: взлёт к точке обзора
        placedVelvet(l, r, 0.72, 0.5, 196.00, 1.2, 0.10, 0.12, 0.70)
        placedVelvet(l, r, 0.76, 0.5, 261.63, 1.1, 0.08, 0.12, 0.70)
        // 1.7–3.8 с: луч ощупывает поверхность
        placedGlide(l, r, 1.70, 0.20, 392.00, 784.00, 2.0, 0.08, 0.60, 1.00)
        placedGlide(l, r, 2.00, 0.80, 784.00, 392.00, 1.8, 0.06, 0.60, 1.00)
        // 3.9–6.8 с: пульс растущих кругов — арпеджио, которое всё ускоряется
        var tp = 3.90
        var k2 = 0
        while (tp < 6.75) {
            val prog = (tp - 3.90) / 2.85
            val pan = 0.5 + 0.38 * sin(k2 * 0.9)
            placedPluck(l, r, tp, pan, pent[(k2 * 2 + k2 / 4) % pent.size], 0.40, 0.045 + 0.05 * prog, 5.0, 0.10)
            tp += 0.20 - 0.144 * prog
            k2++
        }
        // 5.8–6.8 с: «поправка часов» — две расстроенные ноты сходятся в унисон
        placedGlide(l, r, 5.80, 0.35, 392.00 * 1.06, 392.00, 1.0, 0.06, 0.60, 0.80)
        placedGlide(l, r, 5.80, 0.65, 392.00 * 0.94, 392.00, 1.0, 0.06, 0.60, 0.80)
        // 6.8 с: круги сошлись — светлый аккорд и «звоночек» прицела
        val lock = doubleArrayOf(261.63, 392.00, 523.25, 784.00)
        for (k in lock.indices) {
            placedVelvet(l, r, 6.80 + 0.02 * k, 0.5, lock[k], 1.2, 0.12, 0.06, 0.70)
        }
        placedPluck(l, r, 6.80, 0.5, 1174.66, 0.9, 0.07, 3.0, 0.05)
        // 6.9–7.3 с: зарядка, 7.3 с выстрел лазера
        placedGlide(l, r, 6.90, 0.50, 196.00, 1176.00, 0.45, 0.09, 0.50, 0.60)
        placedGlide(l, r, 7.30, 0.50, 1568.00, 294.00, 0.35, 0.10, 0.10, 0.50)
        // 7.64 с: попадание, 7.78 с — флаг (колокольчики)
        placedVelvet(l, r, 7.64, 0.5, 98.00, 1.2, 0.18, 0.03, 0.90)
        placedVelvet(l, r, 7.64, 0.5, 196.00, 1.2, 0.10, 0.03, 0.90)
        val bells = doubleArrayOf(523.25, 659.25, 783.99, 1046.50)
        for (k in bells.indices) {
            placedPluck(l, r, 7.78 + 0.08 * k, 0.35 + 0.10 * k, bells[k], 1.2, 0.08, 3.0, 0.05)
        }
        // 8.1–9 с: тёплый собирающий аккорд
        val warm = doubleArrayOf(130.81, 196.00, 261.63, 329.63)
        for (k in warm.indices) {
            placedVelvet(l, r, 8.12 + 0.03 * k, 0.5, warm[k], 1.1, 0.11, 0.10, 0.70)
        }
        // 8.7–9.6 с: спутник возвращается на орбиту — каскад вниз по панораме
        val down = doubleArrayOf(784.00, 659.25, 523.25, 392.00, 329.63, 261.63)
        for (k in down.indices) {
            placedVelvet(l, r, 8.70 + 0.14 * k, 0.90 - 0.15 * k, down[k], 0.8, 0.07, 0.03, 0.50)
        }
        // 9.2–10 с: финальный аккорд
        val fin = doubleArrayOf(261.63, 392.00, 523.25, 659.25)
        for (k in fin.indices) {
            placedVelvet(l, r, 9.20 + 0.03 * k, 0.5, fin[k], 0.8, 0.12 / (1.0 + 0.10 * k), 0.08, 0.50)
        }
        val lr = reverb(l, 0.55, 1.2, 0.82)
        val rr = reverb(r, 0.55, 1.5, 0.82)
        finishSoft(lr, 115.0, 2100.0, 2, 0.60)
        finishSoft(rr, 115.0, 2100.0, 2, 0.60)
        return Pair(lr, rr)
    }


    /**
     * Привязка времени музыки (10-секундный трек) к времени шоу из 3 спутников (25.7 с от старта музыки; музыка стартует
     * на 7.7 с шоу). Опорные точки: 1.7→5.3 (станция подлетела, проворачивается и замирает у экрана), 3.9→12.2 (станция
     * ушла в угол, зонды нырнули, начало триангуляции), 6.8→18.6 (круги сошлись, зарядка), 7.64→20.17 (выстрел лазера
     * попал в Землю, вибрация: ПИК), 9.2→23.9 (зонды вернулись, станция растворяется), 10.0→25.67 (конец шоу).
     */
    private fun gpsWarp26(t: Double): Double {
        val from = doubleArrayOf(0.0, 1.7, 3.9, 6.8, 7.64, 9.2, 10.0)
        val to = doubleArrayOf(0.0, 5.3, 12.2, 18.6, 20.17, 23.9, 25.67)
        if (t <= from[0]) return to[0]
        for (i in 1 until from.size) {
            if (t <= from[i]) return to[i - 1] + (t - from[i - 1]) / (from[i] - from[i - 1]) * (to[i] - to[i - 1])
        }
        return to.last() + (t - from.last())
    }

    /**
     * GPS, сценарий 2 (станция и три спутника), ровно 25.7 с: та же музыка, что в genGpsScan10, но события растянуты
     * по времени шоу (см. gpsWarp26): облёт и крупный пролёт 0–5.3 с, станция подлетает, замирает и уходит в угол 5.3–12.2
     * (с мягким аккордом на заморозке и «стыковочным» звоном), триангуляция 12.2–18.6, выстрел лазера 19.5 с и попадание
     * ровно на 20.17 с (вибрация и флаг, самый громкий момент трека), возвращение зондов 21–23.9, конец 25.7 с.
     */
    private fun genGpsScan26(): Pair<DoubleArray, DoubleArray> {
        val n = (25.7 * SR).toInt()
        val l = DoubleArray(n)
        val r = DoubleArray(n)
        val pent = doubleArrayOf(261.63, 329.63, 392.00, 523.25, 659.25, 784.00)
        // подложка
        placed(l, r, 0.00, 25.3, 0.50) { addSwell(it, 0.0, 25.3, 130.81, 0.13) }   // C3
        placed(l, r, 0.00, 25.0, 0.50) { addSwell(it, 0.0, 25.0, 196.00, 0.09) }   // G3
        placed(l, r, 12.00, 11.9, 0.50) { addSwell(it, 0.0, 11.9, 164.81, 0.07) }  // E3, пока растут круги
        // 0–5.3 с: зов — взлетающий тон и три мягких «пинга»
        placedGlide(l, r, gpsWarp26(0.00), 0.50, 261.63, 523.25, 0.9, 0.17, 0.45, 0.80)
        val ping = doubleArrayOf(659.25, 783.99, 987.77)
        for (k in ping.indices) {
            placedPluck(l, r, gpsWarp26(0.15 + 0.25 * k), 0.30 + 0.20 * k, ping[k], 0.9, 0.09, 3.0, 0.06)
        }
        // взлёт к точке обзора
        placedVelvet(l, r, gpsWarp26(0.72), 0.5, 196.00, 1.2, 0.10, 0.12, 0.70)
        placedVelvet(l, r, gpsWarp26(0.76), 0.5, 261.63, 1.1, 0.08, 0.12, 0.70)
        // станция замерла у экрана (4.5–6.0 с трека): мягкий светлый аккорд C-G-E
        val holdC = doubleArrayOf(261.63, 392.00, 659.25)
        for (k in holdC.indices) {
            placedVelvet(l, r, 4.50 + 0.04 * k, 0.35 + 0.15 * k, holdC[k], 1.9, 0.07, 0.40, 1.10)
        }
        // станция в углу (7.5 с): «стыковочный» звон, затем люк открывается — мягкий подъём
        placedPluck(l, r, 7.50, 0.60, 523.25, 1.4, 0.07, 2.6, 0.06)
        placedPluck(l, r, 7.64, 0.45, 783.99, 1.4, 0.06, 2.6, 0.06)
        placedGlide(l, r, 7.70, 0.50, 196.00, 784.00, 0.9, 0.07, 0.40, 0.45)
        // 5.3–12.2 с: луч ощупывает поверхность
        placedGlide(l, r, gpsWarp26(1.70), 0.20, 392.00, 784.00, 2.0, 0.08, 0.60, 1.00)
        placedGlide(l, r, gpsWarp26(2.00), 0.80, 784.00, 392.00, 1.8, 0.06, 0.60, 1.00)
        // пульс растущих кругов — арпеджио, которое всё ускоряется
        var tp = 3.90
        var k2 = 0
        while (tp < 6.75) {
            val prog = (tp - 3.90) / 2.85
            val pan = 0.5 + 0.38 * sin(k2 * 0.9)
            placedPluck(l, r, gpsWarp26(tp), pan, pent[(k2 * 2 + k2 / 4) % pent.size], 0.40, 0.045 + 0.05 * prog, 5.0, 0.10)
            tp += 0.20 - 0.144 * prog
            k2++
        }
        // «поправка часов» — две расстроенные ноты сходятся в унисон
        placedGlide(l, r, gpsWarp26(5.80), 0.35, 392.00 * 1.06, 392.00, 1.0, 0.06, 0.60, 0.80)
        placedGlide(l, r, gpsWarp26(5.80), 0.65, 392.00 * 0.94, 392.00, 1.0, 0.06, 0.60, 0.80)
        // круги сошлись — светлый аккорд и «звоночек» прицела
        val lock = doubleArrayOf(261.63, 392.00, 523.25, 784.00)
        for (k in lock.indices) {
            placedVelvet(l, r, gpsWarp26(6.80 + 0.02 * k), 0.5, lock[k], 1.2, 0.12, 0.06, 0.70)
        }
        placedPluck(l, r, gpsWarp26(6.80), 0.5, 1174.66, 0.9, 0.07, 3.0, 0.05)
        // зарядка, затем выстрел лазера (19.5 с трека)
        placedGlide(l, r, gpsWarp26(6.90), 0.50, 196.00, 1176.00, 0.45, 0.09, 0.50, 0.60)
        placedGlide(l, r, gpsWarp26(7.30), 0.50, 1568.00, 294.00, 0.35, 0.10, 0.10, 0.50)
        // 20.17 с — ПИК: попадание лазера и вибрация. Глубокий удар, густой аккорд и яркий «веер» звона, затем флаг (колокольчики)
        val hit = gpsWarp26(7.64)
        placed(l, r, hit, 1.8, 0.50) { addVelvetThump(it, 0.0, 240.0, 130.0, 1.5, 0.34, 2.4) }
        placedVelvet(l, r, hit, 0.5, 98.00, 1.4, 0.20, 0.03, 0.90)
        placedVelvet(l, r, hit, 0.5, 196.00, 1.4, 0.13, 0.03, 0.90)
        val burst = doubleArrayOf(523.25, 659.25, 783.99, 1046.50)
        for (k in burst.indices) {
            placedVelvet(l, r, hit + 0.01 * k, 0.30 + 0.13 * k, burst[k], 1.5, 0.075, 0.02, 1.00)
        }
        val bells = doubleArrayOf(523.25, 659.25, 783.99, 1046.50)
        for (k in bells.indices) {
            placedPluck(l, r, gpsWarp26(7.78 + 0.08 * k) + 0.05, 0.35 + 0.10 * k, bells[k], 1.2, 0.08, 3.0, 0.05)
        }
        // тёплый собирающий аккорд
        val warm = doubleArrayOf(130.81, 196.00, 261.63, 329.63)
        for (k in warm.indices) {
            placedVelvet(l, r, gpsWarp26(8.12 + 0.03 * k), 0.5, warm[k], 1.1, 0.11, 0.10, 0.70)
        }
        // зонды возвращаются в станцию, спутник уходит на орбиту — каскад вниз по панораме
        val down = doubleArrayOf(784.00, 659.25, 523.25, 392.00, 329.63, 261.63)
        for (k in down.indices) {
            placedVelvet(l, r, gpsWarp26(8.70 + 0.14 * k), 0.90 - 0.15 * k, down[k], 0.8, 0.07, 0.03, 0.50)
        }
        // финальный аккорд
        val fin = doubleArrayOf(261.63, 392.00, 523.25, 659.25)
        for (k in fin.indices) {
            placedVelvet(l, r, gpsWarp26(9.20 + 0.03 * k), 0.5, fin[k], 0.8, 0.12 / (1.0 + 0.10 * k), 0.08, 0.50)
        }
        val lr = reverb(l, 0.55, 1.2, 0.82)
        val rr = reverb(r, 0.55, 1.5, 0.82)
        finishSoft(lr, 115.0, 2100.0, 2, 0.60)
        finishSoft(rr, 115.0, 2100.0, 2, 0.60)
        return Pair(lr, rr)
    }

    /**
     * GPS, сценарий 2: вызов станции (6 с). Пока главный спутник посылает луч, нарастает «гиперпространственный» свист
     * (шум 260→2100 Гц и два взлетающих тона). На 1.15 с — глубокий космический импульс: мягкий удар вниз, быстрое падение
     * тона (прыжок) и тёмный дрон. Затем маяк: четыре звонких «пинга» (G4→D5→G5→D6) по очереди слева и справа. Всё в длинной
     * реверберации, чтобы звук уходил в пустоту космоса (срез 95 Гц оставляет глубину и не хрипит на динамике телефона).
     */
    private fun genGpsStationCall(): Pair<DoubleArray, DoubleArray> {
        val n = (6.0 * SR).toInt()
        val l = DoubleArray(n)
        val r = DoubleArray(n)
        // 0–1.15 с: заряд — нарастающий свист и два взлетающих тона
        placed(l, r, 0.00, 1.30, 0.50) { addAirSweep(it, 0.0, 1.30, 260.0, 2100.0, 0.17, 411L) }
        placedGlide(l, r, 0.00, 0.30, 130.81, 523.25, 1.15, 0.12, 0.60, 0.25)
        placedGlide(l, r, 0.00, 0.70, 196.00, 783.99, 1.15, 0.08, 0.60, 0.25)
        // 1.15 с: глубокий импульс — удар вниз, «прыжок» тона сверху вниз и тёмный дрон (D3 и A3)
        placed(l, r, 1.15, 1.80, 0.50) { addVelvetThump(it, 0.0, 240.0, 120.0, 1.6, 0.60, 2.1) }
        placed(l, r, 1.15, 0.95, 0.50) { addGlide(it, 0.0, 1500.0, 170.0, 0.90, 0.17, 0.01, 0.40) }
        placed(l, r, 1.00, 4.60, 0.50) { addSwell(it, 0.0, 4.6, 146.83, 0.16) }
        placed(l, r, 1.05, 4.40, 0.50) { addSwell(it, 0.0, 4.4, 220.00, 0.10) }
        // маяк: пинги разной высоты по очереди слева и справа, длинное затухание
        val beacon = doubleArrayOf(392.00, 587.33, 783.99, 1174.66)
        for (k in beacon.indices) {
            val pan = if (k % 2 == 0) 0.28 else 0.72
            placedPluck(l, r, 1.25 + 0.70 * k, pan, beacon[k], 2.0, 0.13, 1.6, 0.12)
            // тихое эхо маяка на другой стороне
            placedPluck(l, r, 1.25 + 0.70 * k + 0.33, 1.0 - pan, beacon[k], 1.6, 0.05, 2.0, 0.08)
        }
        val lr = reverb(l, 0.72, 1.7, 0.86)
        val rr = reverb(r, 0.72, 2.0, 0.86)
        finishSoft(lr, 95.0, 2600.0, 2, 0.90)
        finishSoft(rr, 95.0, 2600.0, 2, 0.90)
        return Pair(lr, rr)
    }

    /**
     * Получение сигнала SOTA (~2 с): короткий мягкий «эфир», округлая волна-глиссандо
     * и тёплый двойной тон приёма с долгим мягким хвостом. Без острых атак.
     */
    private fun genSotaReceive(): DoubleArray {
        val buf = DoubleArray((2.0 * SR).toInt())
        addAirSweep(buf, 0.00, 0.70, 600.0, 850.0, 0.05, 71L)
        addGlide(buf, 0.00, 261.63, 349.23, 1.10, 0.20, 0.35, 0.50)
        addVelvet(buf, 0.38, 349.23, 1.5, 0.16, 0.14, 0.25, 0.55, 0.95)   // F4
        addVelvet(buf, 0.42, 523.25, 1.4, 0.07, 0.14, 0.25, 0.55, 0.95)   // C5
        addVelvet(buf, 0.38, 174.61, 1.5, 0.09, 0.16, 0.25, 0.55, 0.95, 0.0)   // F3
        val r = reverb(buf, 0.48, 0.9, 0.78)
        finishSoft(r, 115.0, 1300.0, 3, 0.40)
        return r
    }

    /**
     * Кнопка «нажми»: четыре мягкие «капли» арпеджио Cmaj7 вверх (C5 E5 G5 B5) на тёплой подложке C4,
     * лёгкий стеклянный обертон, реверберация. Всё ниже ~2.4 кГц, без резких атак.
     */
    private fun genJokeButton(): DoubleArray {
        val buf = DoubleArray((2.2 * SR).toInt())
        // нежный перелив: три мягких тона вверх с плавным нарастанием (без щелчка и «капель»)
        val notes = doubleArrayOf(392.00, 493.88, 587.33)   // G4 B4 D5
        for (k in notes.indices) {
            addVelvet(buf, 0.16 * k, notes[k], 1.5, 0.17 - 0.03 * k, 0.14, 0.25, 0.55, 0.95, 0.0)
        }
        addSwell(buf, 0.00, 1.8, 196.0, 0.05)
        val r = reverb(buf, 0.42, 0.9, 0.78)
        highpass(r, 140.0, 2)
        softLowpass(r, 1700.0, 3)
        fadeEnd(r, 0.45)
        return r
    }

    // ------------------------------------------- джаз главного экрана и музыка заставки

    /** Электропиано: тёплый синус, мягкий «колокольчик» на 2-й гармонике, лёгкое тремоло, без щелчков. */
    private fun addEp(out: DoubleArray, startSec: Double, freq: Double, durSec: Double, vol: Double) {
        val start = (startSec * SR).toInt()
        val n = (durSec * SR).toInt()
        val rel = min(0.20, durSec * 0.4)
        for (i in 0 until n) {
            val idx = start + i
            if (idx < 0) continue
            if (idx >= out.size) break
            val t = i.toDouble() / SR
            var env = sin(0.5 * PI * min(1.0, t / 0.010)).let { it * it } * exp(-1.5 * t)
            if (t > durSec - rel) env *= 0.5 * (1.0 + cos(PI * (t - (durSec - rel)) / rel))
            val trem = 1.0 + 0.07 * sin(TWO_PI * 4.6 * t)
            val w = sin(TWO_PI * freq * t) +
                0.35 * sin(TWO_PI * freq * 1.002 * t) +
                0.30 * sin(TWO_PI * freq * 2.0 * t) * exp(-5.0 * t) +
                0.10 * sin(TWO_PI * freq * 4.0 * t) * exp(-9.0 * t)
            out[idx] += vol * env * trem * w
        }
    }

    /**
     * Контрабас / бас: основной тон плюс 2-я и 3-я гармоники (их хорошо слышит маленький динамик),
     * атака sin² 12 мс (без щелчка), мягкое затухание и косинусный release.
     */
    private fun addBass(
        out: DoubleArray, startSec: Double, freq: Double, durSec: Double, vol: Double, decay: Double
    ) {
        val start = (startSec * SR).toInt()
        val n = (durSec * SR).toInt()
        val rel = min(0.12, durSec * 0.3)
        for (i in 0 until n) {
            val idx = start + i
            if (idx < 0) continue
            if (idx >= out.size) break
            val t = i.toDouble() / SR
            var env = sin(0.5 * PI * min(1.0, t / 0.012)).let { it * it } * exp(-decay * t)
            if (t > durSec - rel) env *= 0.5 * (1.0 + cos(PI * (t - (durSec - rel)) / rel))
            val w = sin(TWO_PI * freq * t) +
                0.55 * sin(TWO_PI * freq * 2.0 * t) +
                0.30 * sin(TWO_PI * freq * 3.0 * t) * exp(-2.0 * t) +
                0.12 * sin(TWO_PI * freq * 4.0 * t) * exp(-4.0 * t)
            out[idx] += vol * env * w
        }
    }

    /** Едва слышный шелест джазовой «щётки»: короткий мягкий всплеск шума. */
    private fun addBrush(out: DoubleArray, startSec: Double, vol: Double, rnd: Random) {
        val start = (startSec * SR).toInt()
        val n = (0.07 * SR).toInt()
        for (i in 0 until n) {
            val idx = start + i
            if (idx < 0) continue
            if (idx >= out.size) break
            val env = sin(0.5 * PI * min(1.0, i / (0.006 * SR))).let { it * it } * exp(-i / (0.020 * SR))
            out[idx] += vol * env * (rnd.nextDouble() * 2.0 - 1.0)
        }
    }

    /**
     * Чистая бочка: синус с падающей высотой 170 → 95 Гц, атака sin² 5 мс, плавное затухание.
     * Добавлены 2-я и 3-я гармоники (они «несут» бас на динамике телефона), ниже 90 Гц ничего нет.
     */
    private fun addKick(out: DoubleArray, startSec: Double, vol: Double) {
        val start = (startSec * SR).toInt()
        val dur = 0.34
        val n = (dur * SR).toInt()
        val rel = 0.06
        var phase = 0.0
        for (i in 0 until n) {
            val idx = start + i
            if (idx < 0) continue
            if (idx >= out.size) break
            val t = i.toDouble() / SR
            phase += TWO_PI * (95.0 + 75.0 * exp(-t * 22.0)) / SR
            var env = sin(0.5 * PI * min(1.0, t / 0.005)).let { it * it } * exp(-t * 8.5)
            if (t > dur - rel) env *= 0.5 * (1.0 + cos(PI * (t - (dur - rel)) / rel))
            val w = sin(phase) +
                0.42 * sin(2.0 * phase) * exp(-t * 16.0) +
                0.16 * sin(3.0 * phase) * exp(-t * 24.0)
            out[idx] += vol * env * w
        }
    }

    /**
     * Джаз главного экрана: 72 уд/мин, 8 тактов (Dm9 · G13 · Cmaj9 · Am9 · Dm9 · G13 · Cmaj9 · G13).
     * Электропиано (аккорды «на свинг»), мягкий контрабас шагами по четвертям, едва слышная щётка
     * и редкая мелодия на виброфоне. Реверберация, срез ниже 110 Гц и мягкий срез выше 1.9 кГц.
     * Петля бесшовная: хвосты нот (вместе с реверберацией) свёрнуты в начало.
     */
    private fun genHomeJazz(): DoubleArray {
        val beat = HOME_BEAT_SEC
        val bar = beat * 4.0
        val swing = beat * 2.0 / 3.0
        val loopN = (HOME_LOOP_SEC * SR).toInt()
        val tailN = (HOME_TAIL_SEC * SR).toInt()
        val buf = DoubleArray(loopN + tailN)
        val rnd = Random(11)

        val chords = arrayOf(
            doubleArrayOf(174.61, 220.00, 261.63, 329.63),   // Dm9
            doubleArrayOf(246.94, 329.63, 349.23, 440.00),   // G13
            doubleArrayOf(164.81, 196.00, 246.94, 293.66),   // Cmaj9
            doubleArrayOf(261.63, 329.63, 392.00, 493.88),   // Am9
            doubleArrayOf(174.61, 220.00, 261.63, 329.63),   // Dm9
            doubleArrayOf(246.94, 329.63, 349.23, 440.00),   // G13
            doubleArrayOf(164.81, 196.00, 246.94, 293.66),   // Cmaj9
            doubleArrayOf(246.94, 329.63, 349.23, 440.00)    // G13
        )
        val walk = arrayOf(
            doubleArrayOf(146.83, 164.81, 174.61, 196.00),
            doubleArrayOf(196.00, 174.61, 146.83, 123.47),
            doubleArrayOf(130.81, 164.81, 196.00, 220.00),
            doubleArrayOf(110.00, 130.81, 146.83, 164.81),
            doubleArrayOf(146.83, 174.61, 220.00, 196.00),
            doubleArrayOf(196.00, 246.94, 220.00, 174.61),
            doubleArrayOf(130.81, 164.81, 196.00, 164.81),
            doubleArrayOf(196.00, 174.61, 164.81, 155.56)
        )
        val ride = doubleArrayOf(0.0, 1.0, 1.0 + 2.0 / 3.0, 2.0, 3.0, 3.0 + 2.0 / 3.0)

        for (b in 0 until HOME_BARS) {
            val t0 = b * bar
            // электропиано: аккорд на «раз» и «на свинг» после третьей доли, ноты чуть «разложены»
            for (k in chords[b].indices) {
                val f = chords[b][k]
                addEp(buf, t0 + 0.012 * k, f, beat * 2.2, 0.050)
                addEp(buf, t0 + beat * 2.0 + swing + 0.012 * k, f, beat * 1.1, 0.038)
            }
            // контрабас: четыре четверти шагом
            for (k in 0 until 4) {
                addBass(buf, t0 + k * beat, walk[b][k], beat * 0.92, if (k == 0) 0.34 else 0.28, 2.6)
            }
            // щётка: классический рисунок джазового райда
            for (k in ride.indices) {
                addBrush(buf, t0 + ride[k] * beat, if (k == 2 || k == 5) 0.012 else 0.018, rnd)
            }
        }

        // редкая мелодия: ноты аккордов и расширений, мягкий «виброфон»
        val melody = arrayOf(
            doubleArrayOf(1.0, 440.00, 1.5), doubleArrayOf(2.667, 523.25, 1.3),
            doubleArrayOf(4.0, 493.88, 1.6), doubleArrayOf(6.0, 440.00, 1.8),
            doubleArrayOf(8.0, 392.00, 1.5), doubleArrayOf(10.0, 523.25, 3.0),
            doubleArrayOf(13.0, 493.88, 1.2), doubleArrayOf(14.667, 440.00, 1.3),
            doubleArrayOf(16.0, 349.23, 1.0), doubleArrayOf(17.0, 440.00, 1.0), doubleArrayOf(18.0, 523.25, 1.7),
            doubleArrayOf(20.667, 587.33, 1.0), doubleArrayOf(22.0, 493.88, 1.8),
            doubleArrayOf(24.0, 523.25, 1.5), doubleArrayOf(26.0, 392.00, 2.0),
            doubleArrayOf(29.0, 349.23, 1.0), doubleArrayOf(30.667, 293.66, 1.2)
        )
        for (m in melody) addPluck(buf, m[0] * beat, m[1], m[2] * beat, 0.10, 1.7, 0.10)

        val r = reverb(buf, 0.35, 1.0, 0.78)
        highpass(r, 110.0, 2)
        softLowpass(r, 1900.0, 3)

        // сворачиваем хвост в начало: петля бесшовная
        val out = DoubleArray(loopN)
        for (i in 0 until loopN) out[i] = r[i]
        for (i in 0 until tailN) if (i < loopN) out[i] += r[loopN + i]
        return out
    }

    /** Мягкая малая: тёплый тон 185 Гц и приглушённый шумовой «шлепок», без резкой атаки. */
    private fun addSnare(out: DoubleArray, startSec: Double, vol: Double, rnd: Random) {
        val start = (startSec * SR).toInt()
        val n = (0.22 * SR).toInt()
        var lp = 0.0
        val a = 1.0 - exp(-TWO_PI * 2600.0 / SR)
        for (i in 0 until n) {
            val idx = start + i
            if (idx < 0) continue
            if (idx >= out.size) break
            val t = i.toDouble() / SR
            val atk = sin(0.5 * PI * min(1.0, t / 0.003)).let { it * it }
            lp += a * ((rnd.nextDouble() * 2.0 - 1.0) - lp)
            val body = sin(TWO_PI * (185.0 + 40.0 * exp(-t * 30.0)) * t) * exp(-t * 20.0)
            out[idx] += vol * atk * (0.55 * body + 0.75 * lp * exp(-t * 17.0))
        }
    }

    /** Тихий закрытый хэт: узкая полоса шума 1.5-4.5 кГц, очень короткое затухание. */
    private fun addHat(out: DoubleArray, startSec: Double, vol: Double, rnd: Random) {
        val start = (startSec * SR).toInt()
        val n = (0.07 * SR).toInt()
        var lpHi = 0.0
        var lpLo = 0.0
        val aHi = 1.0 - exp(-TWO_PI * 4500.0 / SR)
        val aLo = 1.0 - exp(-TWO_PI * 1500.0 / SR)
        for (i in 0 until n) {
            val idx = start + i
            if (idx < 0) continue
            if (idx >= out.size) break
            val t = i.toDouble() / SR
            val x = rnd.nextDouble() * 2.0 - 1.0
            lpHi += aHi * (x - lpHi)
            lpLo += aLo * (x - lpLo)
            val env = sin(0.5 * PI * min(1.0, t / 0.004)).let { it * it } * exp(-t * 55.0)
            out[idx] += vol * env * (lpHi - lpLo)
        }
    }

    /** Том: синус с падающей высотой, мягкая атака, округлое затухание. */
    private fun addTom(out: DoubleArray, startSec: Double, freq: Double, vol: Double) {
        val start = (startSec * SR).toInt()
        val n = (0.42 * SR).toInt()
        var phase = 0.0
        for (i in 0 until n) {
            val idx = start + i
            if (idx < 0) continue
            if (idx >= out.size) break
            val t = i.toDouble() / SR
            phase += TWO_PI * (freq * (1.0 + 0.55 * exp(-t * 14.0))) / SR
            var env = sin(0.5 * PI * min(1.0, t / 0.004)).let { it * it } * exp(-t * 8.0)
            if (t > 0.34) env *= 0.5 * (1.0 + cos(PI * (t - 0.34) / 0.08))
            out[idx] += vol * env * (sin(phase) + 0.25 * sin(2.0 * phase) * exp(-t * 14.0))
        }
    }

    /** Нота MIDI -> частота, Гц. */
    private fun midiHz(m: Int): Double = 440.0 * Math.pow(2.0, (m - 69) / 12.0)

    /**
     * Саксофон (моно): гармонический «язычковый» тембр (8 обертонов, яркость растёт с нажимом),
     * лёгкий подъём высоты в начале ноты («подъезд»), вибрато, которое включается не сразу (как у живого
     * музыканта), дыхательный шум с коротким «чифом» на атаке, плавная атака и мягкий release.
     * [scoop] — глубина подъезда в полутонах, [vib] — глубина вибрато в полутонах.
     */
    private fun addSax(
        out: DoubleArray, startSec: Double, freq: Double, durSec: Double, vol: Double,
        scoop: Double, vib: Double, rnd: Random
    ) {
        val start = (startSec * SR).toInt()
        val rel = 0.14
        val n = ((durSec + rel) * SR).toInt()
        val amps = doubleArrayOf(1.00, 0.66, 0.52, 0.30, 0.22, 0.13, 0.09, 0.05)
        val aHi = 1.0 - exp(-TWO_PI * 3600.0 / SR)
        val aLo = 1.0 - exp(-TWO_PI * 1100.0 / SR)
        var lpHi = 0.0
        var lpLo = 0.0
        var phase = 0.0
        for (i in 0 until n) {
            val idx = start + i
            if (idx < 0) continue
            if (idx >= out.size) break
            val t = i.toDouble() / SR
            // огибающая: мягкая атака 40 мс, лёгкий «нажим» в начале, медленный спад, release
            var env = sin(0.5 * PI * min(1.0, t / 0.040)).let { it * it }
            env *= 0.86 + 0.14 * exp(-t * 2.5)
            env *= 1.0 - 0.10 * min(1.0, t / max(durSec, 0.2))
            if (t > durSec) env *= 0.5 * (1.0 + cos(PI * min(1.0, (t - durSec) / rel)))
            // высота: подъезд снизу + вибрато с задержкой
            val onset = max(0.0, min(1.0, (t - 0.28) / 0.45))
            val vibr = vib * onset * sin(TWO_PI * 5.3 * t)
            val semis = -scoop * exp(-t / 0.055) + vibr + 0.05 * sin(TWO_PI * 0.7 * t)
            val f = freq * Math.pow(2.0, semis / 12.0)
            phase += TWO_PI * f / SR
            // яркость тембра: громче/ближе к началу — ярче
            val bright = 0.80 + 0.20 * exp(-t * 1.8)
            var g = 1.0
            var w = 0.0
            for (h in amps.indices) {
                w += amps[h] * g * sin((h + 1) * phase)
                g *= bright
            }
            // дыхание: полосовой шум + «чиф» на атаке
            val x = rnd.nextDouble() * 2.0 - 1.0
            lpHi += aHi * (x - lpHi)
            lpLo += aLo * (x - lpLo)
            val breath = (lpHi - lpLo) * (0.10 + 0.55 * exp(-t / 0.045))
            val air = 1.0 + 0.04 * sin(TWO_PI * 6.1 * t)
            out[idx] += vol * env * air * (w + breath)
        }
    }

    /**
     * Музыка заставки (стерео, объёмная): 100 уд/мин, 8 тактов (Am9 · Fmaj7 · Cmaj7 · G6 · Am9 · Fmaj7 ·
     * Dm9 · E7). Бочка на каждую долю, мягкая малая на 2 и 4, щёточный хэт, тёплое электропиано
     * (аккорды «на свинг»), контрабас по слабым долям, мягкая маримба, широкий пэд и ГЛАВНЫЙ ГОЛОС —
     * саксофон: фраза в первых четырёх тактах и более высокая, певучая фраза во вторых. Саксофон
     * получает эхо (пунктирная восьмая, пинг-понг) и общую реверберацию. Тайминги и громкость живых
     * инструментов слегка «очеловечены». Низы срезаны, верх приглушён, в конце мягкая «ламповая» склейка.
     */
    private fun genSplashGroove(): Pair<DoubleArray, DoubleArray> {
        val beat = SPLASH_BEAT_SEC
        val bar = beat * 4.0
        val bars = 8
        val loopN = (SPLASH_LOOP_SEC * SR).toInt()
        val tailN = (SPLASH_TAIL_SEC * SR).toInt()
        val total = loopN + tailN
        val dL = DoubleArray(total)
        val dR = DoubleArray(total)
        val wL = DoubleArray(total)
        val wR = DoubleArray(total)
        val sax = DoubleArray(total)
        val rnd = Random(21)
        val human = Random(77)
        fun jit(ms: Double): Double = (human.nextDouble() * 2.0 - 1.0) * ms / 1000.0
        fun vel(spread: Double): Double = 1.0 + (human.nextDouble() * 2.0 - 1.0) * spread

        // корни аккордов (бас), А-минор: Am F C G Am F Dm E
        val roots = doubleArrayOf(110.00, 87.31, 130.81, 98.00, 110.00, 87.31, 146.83, 164.81)
        // голоса электропиано (без корня, «джазовые» расстановки)
        val epChords = arrayOf(
            intArrayOf(57, 64, 67, 71),   // Am9
            intArrayOf(53, 57, 64, 67),   // Fmaj9
            intArrayOf(52, 55, 59, 62),   // Cmaj9 (Em7)
            intArrayOf(50, 55, 59, 64),   // G6/9
            intArrayOf(57, 64, 67, 71),   // Am9
            intArrayOf(53, 57, 64, 67),   // Fmaj9
            intArrayOf(53, 57, 60, 64),   // Dm9
            intArrayOf(50, 56, 59, 64)    // E7
        )
        // арпеджио-маримба по нотам аккорда
        val arps = arrayOf(
            doubleArrayOf(440.00, 523.25, 659.25),
            doubleArrayOf(349.23, 440.00, 523.25),
            doubleArrayOf(523.25, 659.25, 783.99),
            doubleArrayOf(392.00, 493.88, 587.33),
            doubleArrayOf(440.00, 523.25, 659.25),
            doubleArrayOf(349.23, 440.00, 523.25),
            doubleArrayOf(349.23, 440.00, 587.33),
            doubleArrayOf(415.30, 493.88, 587.33)
        )
        val arpIdx = intArrayOf(0, 1, 2, 1, 0, 1, 2, 1)
        val kickVol = doubleArrayOf(1.00, 0.80, 0.90, 0.80)

        for (b in 0 until bars) {
            val t0 = b * bar
            for (k in 0 until 4) {
                val tk = t0 + k * beat
                // бочка — строго по сетке (шар на экране бьётся в ту же долю), бас — по центру
                placed(dL, dR, tk, 0.40, 0.5) { addKick(it, 0.0, kickVol[k]) }
                val f = if (k == 2) roots[b] * 1.5 else roots[b]
                placed(dL, dR, t0 + (k + 0.5) * beat + jit(5.0), beat * 0.5, 0.5) {
                    addBass(it, 0.0, f, beat * 0.46, 0.50 * vel(0.06), 6.0)
                }
                // бас «на раз» и синкопа: ритм заметнее, чем раньше
                if (k == 0 || k == 2) {
                    placed(dL, dR, tk + jit(4.0), beat * 0.45, 0.5) {
                        addBass(it, 0.0, roots[b] * (if (k == 2) 2.0 else 1.0), beat * 0.40, 0.34 * vel(0.06), 6.0)
                    }
                }
                if (k == 3) {
                    placed(dL, dR, tk + 0.75 * beat + jit(4.0), beat * 0.25, 0.5) {
                        addBass(it, 0.0, roots[b] * 1.5, beat * 0.22, 0.26 * vel(0.06), 6.0)
                    }
                }
                // малая на 2 и 4: мягче прежней + отправка в реверберацию
                if (k == 1 || k == 3) {
                    placed(dL, dR, tk + jit(4.0), 0.25, 0.46) { addSnare(it, 0.0, 0.34 * vel(0.08), rnd) }
                    if (k == 3) placed(dL, dR, tk + 0.75 * beat + jit(4.0), 0.2, 0.52) { addSnare(it, 0.0, 0.10 * vel(0.1), rnd) }
                    placed(wL, wR, tk, 0.25, 0.54) { addSnare(it, 0.0, 0.22, rnd) }
                }
                // щёточный хэт: тише и мягче, с живыми отклонениями
                val hv = (if (k % 2 == 0) 0.17 else 0.12) * vel(0.18)
                placed(dL, dR, tk + 0.5 * beat + jit(6.0), 0.08, if (k % 2 == 0) 0.35 else 0.65) { addHat(it, 0.0, hv, rnd) }
                placed(dL, dR, tk + 0.25 * beat + jit(6.0), 0.08, 0.45) { addHat(it, 0.0, 0.065 * vel(0.25), rnd) }
                placed(dL, dR, tk + 0.75 * beat + jit(6.0), 0.08, 0.55) { addHat(it, 0.0, 0.080 * vel(0.25), rnd) }
                if (b == bars - 1 && k == 3) {
                    placed(dL, dR, tk + 0.75 * beat, 0.08, 0.60) { addHat(it, 0.0, 0.09, rnd) }
                }
            }
            // том-проход: только в последнем такте петли
            if (b == bars - 1) {
                val tomFreq = doubleArrayOf(165.0, 140.0, 118.0, 98.0)
                val tomPan = doubleArrayOf(0.30, 0.42, 0.58, 0.70)
                val tomT = doubleArrayOf(2.5, 2.75, 3.25, 3.5)
                for (j in 0..3) {
                    placed(dL, dR, t0 + tomT[j] * beat, 0.44, tomPan[j]) { addTom(it, 0.0, tomFreq[j], 0.46) }
                    placed(wL, wR, t0 + tomT[j] * beat, 0.44, tomPan[j]) { addTom(it, 0.0, tomFreq[j], 0.22) }
                }
            }
            // синкопа бочки
            val ghost = if (b % 2 == 0) 1.75 else 2.75
            if (b != bars - 1) placed(dL, dR, t0 + ghost * beat, 0.40, 0.5) { addKick(it, 0.0, 0.50) }
            if (b != bars - 1 && b % 2 == 1) placed(dL, dR, t0 + 3.5 * beat, 0.40, 0.5) { addKick(it, 0.0, 0.34) }

            // электропиано: мягкие аккорды «на свинг» на «и» второй доли и на четвёртой доле
            val ch = epChords[b]
            val compT = doubleArrayOf(1.5, 3.5)
            val compV = doubleArrayOf(0.050, 0.038)
            for (c in compT.indices) {
                for ((vi, m) in ch.withIndex()) {
                    val ts = t0 + compT[c] * beat + 0.012 * vi + jit(7.0)
                    val pan = 0.30 + 0.13 * vi
                    placed(dL, dR, ts, beat * 1.6, pan) { addEp(it, 0.0, midiHz(m), beat * 1.5, compV[c] * vel(0.12)) }
                    placed(wL, wR, ts, beat * 1.6, pan) { addEp(it, 0.0, midiHz(m), beat * 1.5, compV[c] * 0.7) }
                }
            }
            // маримба: короткий рифф только в «нечётных» тактах и очень тихо — основную мелодию ведёт саксофон
            run {
                val mPos = doubleArrayOf(0.0, 0.75, 1.5, 2.0, 2.75, 3.25, 3.5)
                val mIdx = intArrayOf(0, 2, 1, 2, 0, 1, 2)
                for (j in mPos.indices) {
                    val fm = arps[b][mIdx[j]]
                    val pan = if (j % 2 == 0) 0.32 else 0.68
                    val ts = t0 + mPos[j] * beat + jit(5.0)
                    placedPluck(dL, dR, ts, pan, fm, 0.36, (if (b % 2 == 0) 0.062 else 0.044) * vel(0.15), 7.5, 0.20)
                    placedPluck(wL, wR, ts, pan, fm, 0.36, 0.045, 7.5, 0.20)
                }
            }
            // пэд: широкий, расстроен влево/вправо, плюс «воздушная» октава; перекрывается с соседними тактами
            for (m in ch) {
                val f = midiHz(m + 12)
                addSwell(wL, t0 - 0.2, bar + 0.8, f * 0.997, 0.032)
                addSwell(wR, t0 - 0.2, bar + 0.8, f * 1.003, 0.032)
                addSwell(wL, t0 - 0.2, bar + 0.8, f * 2.0 * 1.001, 0.009)
                addSwell(wR, t0 - 0.2, bar + 0.8, f * 2.0 * 0.999, 0.009)
            }
            // арпеджио бегает по панораме (в реверберации, мягче)
            for (k in 0 until 8) {
                val pan = 0.15 + 0.70 * ((k * 3) % 8) / 7.0
                placedPluck(wL, wR, t0 + k * beat * 0.5, pan, arps[b][arpIdx[k]], 0.55, 0.042, 5.0, 0.0)
            }
        }

        // ---- саксофон: (позиция в долях от начала петли, MIDI, длительность в долях, подъезд, вибрато)
        val phrase = arrayOf(
            // фраза 1 (такты 1-4): спокойный вопрос
            doubleArrayOf(0.5, 72.0, 1.0, 0.9, 0.0),      // C5
            doubleArrayOf(1.5, 76.0, 1.5, 0.5, 0.30),     // E5 (долгая)
            doubleArrayOf(3.0, 74.0, 0.5, 0.2, 0.0),      // D5
            doubleArrayOf(3.5, 72.0, 0.5, 0.2, 0.0),      // C5
            doubleArrayOf(4.0, 69.0, 1.5, 0.3, 0.25),     // A4
            doubleArrayOf(5.5, 72.0, 0.5, 0.2, 0.0),      // C5
            doubleArrayOf(6.0, 69.0, 1.5, 0.2, 0.25),     // A4
            doubleArrayOf(7.5, 67.0, 0.5, 0.2, 0.0),      // G4
            doubleArrayOf(8.0, 76.0, 1.0, 0.6, 0.20),     // E5
            doubleArrayOf(9.0, 74.0, 0.5, 0.2, 0.0),      // D5
            doubleArrayOf(9.5, 72.0, 0.5, 0.2, 0.0),      // C5
            doubleArrayOf(10.0, 67.0, 2.0, 0.3, 0.30),    // G4 (долгая)
            doubleArrayOf(12.0, 71.0, 1.0, 0.4, 0.15),    // B4
            doubleArrayOf(13.0, 74.0, 1.0, 0.3, 0.15),    // D5
            doubleArrayOf(14.0, 71.0, 1.0, 0.3, 0.15),    // B4
            doubleArrayOf(15.0, 69.0, 0.5, 0.2, 0.0),     // A4
            doubleArrayOf(15.5, 71.0, 0.5, 0.2, 0.0),     // B4
            // фраза 2 (такты 5-8): выше и певучее
            doubleArrayOf(16.0, 76.0, 2.0, 0.8, 0.35),    // E5 (долгая)
            doubleArrayOf(18.0, 79.0, 1.0, 0.4, 0.25),    // G5
            doubleArrayOf(19.0, 76.0, 0.5, 0.2, 0.0),     // E5
            doubleArrayOf(19.5, 74.0, 0.5, 0.2, 0.0),     // D5
            doubleArrayOf(20.0, 72.0, 1.5, 0.3, 0.25),    // C5
            doubleArrayOf(21.5, 69.0, 0.5, 0.2, 0.0),     // A4
            doubleArrayOf(22.0, 72.0, 1.0, 0.2, 0.15),    // C5
            doubleArrayOf(23.0, 77.0, 1.0, 0.3, 0.20),    // F5
            doubleArrayOf(24.0, 76.0, 1.5, 0.4, 0.25),    // E5
            doubleArrayOf(25.5, 74.0, 0.5, 0.2, 0.0),     // D5
            doubleArrayOf(26.0, 77.0, 1.0, 0.3, 0.20),    // F5
            doubleArrayOf(27.0, 76.0, 0.5, 0.2, 0.0),     // E5
            doubleArrayOf(27.5, 74.0, 0.5, 0.2, 0.0),     // D5
            doubleArrayOf(28.0, 71.0, 1.0, 0.4, 0.15),    // B4
            doubleArrayOf(29.0, 68.0, 1.0, 0.3, 0.15),    // G#4 (ведущий тон)
            doubleArrayOf(30.0, 71.0, 1.5, 0.3, 0.30)     // B4 (подводит к началу петли)
        )
        for (nt in phrase) {
            val ts = nt[0] * beat + jit(9.0)
            val dur = nt[2] * beat * 0.94
            addSax(sax, ts, midiHz(nt[1].toInt()), dur, 0.125 * vel(0.07), nt[3], nt[4], rnd)
        }
        // саксофон: сухой сигнал чуть правее центра, эхо пунктирной восьмой «пинг-понг», отправка в реверберацию
        val d1 = (beat * 0.75 * SR).toInt()
        // «Haas»: короткая задержка правого канала расширяет звук; мало сухого сигнала, много воздуха
        val haas = (0.017 * SR).toInt()
        for (i in 0 until total) {
            val x = sax[i]
            if (x == 0.0) continue
            dL[i] += x * 0.46
            if (i + haas < total) dR[i + haas] += x * 0.40
            wL[i] += x * 0.62
            wR[i] += x * 0.62
            if (i + d1 < total) wR[i + d1] += x * 0.34
            if (i + 2 * d1 < total) wL[i + 2 * d1] += x * 0.22
            if (i + 3 * d1 < total) wR[i + 3 * d1] += x * 0.12
        }

        // объём: воздушная часть через две разные реверберации (чуть просторнее прежнего)
        val rL = reverb(wL, 0.95, 1.30, 0.85)
        val rR = reverb(wR, 0.95, 1.46, 0.85)
        val outL = DoubleArray(loopN)
        val outR = DoubleArray(loopN)
        for (i in 0 until total) {
            val l = dL[i] + rL[i]
            val r = dR[i] + rR[i]
            val idx = if (i < loopN) i else i - loopN
            if (idx < loopN) {
                outL[idx] += l
                outR[idx] += r
            }
        }
        highpass(outL, 70.0, 2)
        highpass(outR, 70.0, 2)
        softLowpass(outL, 2600.0, 2)
        softLowpass(outR, 2600.0, 2)
        // «ламповая» мягкая склейка: общая нормировка по обоим каналам и плавное насыщение пиков
        var peak = 0.0
        for (i in 0 until loopN) peak = max(peak, max(abs(outL[i]), abs(outR[i])))
        if (peak > 0.0) {
            val k = 1.0 / peak
            val drive = 1.5
            val norm = 1.0 / kotlin.math.tanh(drive)
            for (i in 0 until loopN) {
                outL[i] = kotlin.math.tanh(outL[i] * k * drive) * norm
                outR[i] = kotlin.math.tanh(outR[i] * k * drive) * norm
            }
        }
        return Pair(outL, outR)
    }

    /**
     * Музыка главного экрана (стерео): нежный ambient без ритма. Аккорды Am9 · Fmaj7 · Cmaj7 · G6
     * по 8 с (петля 32 с), пэд медленно «дышит» и перетекает из аккорда в аккорд, тихий протяжный бас,
     * редкий мягкий перебор арфы в начале аккорда и несколько колокольчиков. Ни барабанов, ни пульса.
     */
    private fun genHomeAmbient(): Pair<DoubleArray, DoubleArray> {
        val chordSec = 8.0
        val loopN = (chordSec * 4.0 * SR).toInt()
        val tailN = (4.5 * SR).toInt()
        val total = loopN + tailN
        val wL = DoubleArray(total)
        val wR = DoubleArray(total)
        val rnd = Random(5)

        val chords = arrayOf(
            doubleArrayOf(220.00, 261.63, 329.63, 493.88),   // Am9
            doubleArrayOf(174.61, 220.00, 261.63, 329.63),   // Fmaj7
            doubleArrayOf(261.63, 329.63, 392.00, 493.88),   // Cmaj7
            doubleArrayOf(196.00, 246.94, 293.66, 329.63)    // G6/9
        )
        val bass = doubleArrayOf(110.00, 87.31, 130.81, 98.00)
        val bells = arrayOf(
            doubleArrayOf(659.25, 587.33, 523.25),
            doubleArrayOf(523.25, 440.00, 659.25),
            doubleArrayOf(783.99, 659.25, 587.33),
            doubleArrayOf(587.33, 493.88, 392.00)
        )

        for (c in 0 until 4) {
            val t0 = c * chordSec
            for (f in chords[c]) {
                addSwell(wL, t0, 11.0, f * 0.998, 0.045)
                addSwell(wR, t0, 11.0, f * 1.002, 0.045)
            }
            placed(wL, wR, t0, 10.0, 0.5) { addVelvet(it, 0.0, bass[c], 9.5, 0.075, 1.4, 1.0, 0.8, 3.0, 0.0) }
            // мягкий перебор арфы вверх
            for (k in chords[c].indices) {
                val pan = 0.25 + 0.5 * k / (chords[c].size - 1.0)
                placedPluck(wL, wR, t0 + 0.4 + k * 0.38, pan, chords[c][k] * 2.0, 3.0, 0.050, 1.1, 0.04)
            }
            // колокольчики, ноты и время слегка «плавают»
            for (j in bells[c].indices) {
                val at = t0 + 2.6 + j * 1.7 + rnd.nextDouble() * 0.5
                placedPluck(wL, wR, at, 0.2 + 0.6 * rnd.nextDouble(), bells[c][j], 3.5, 0.060, 0.9, 0.06)
            }
        }

        val rL = reverb(wL, 0.88, 1.15, 0.82)
        val rR = reverb(wR, 0.88, 1.28, 0.82)
        val outL = DoubleArray(loopN)
        val outR = DoubleArray(loopN)
        for (i in 0 until total) {
            val idx = if (i < loopN) i else i - loopN
            if (idx < loopN) {
                outL[idx] += rL[i]
                outR[idx] += rR[i]
            }
        }
        highpass(outL, 75.0, 2)
        highpass(outR, 75.0, 2)
        softLowpass(outL, 2000.0, 3)
        softLowpass(outR, 2000.0, 3)
        return Pair(outL, outR)
    }

    // ------------------------------------------------- погодные фоны (петли 12 с)

    private fun genWeather(kind: String): DoubleArray = makeLoop(
        when (kind) {
            "rain" -> genRain()
            "wind" -> genWind()
            "snow" -> genSnow()
            "sea" -> genSea()
            "frost" -> genFrost()
            else -> genSun()
        }
    )

    /** Бесшовная петля: хвост (после LOOP_SEC) подмешивается в начало равномерной по мощности кривой. */
    private fun makeLoop(x: DoubleArray): DoubleArray {
        val len = (LOOP_SEC * SR).toInt()
        val fade = (LOOP_FADE * SR).toInt()
        val out = DoubleArray(len)
        for (i in 0 until len) out[i] = x[i]
        for (i in 0 until fade) {
            val a = 0.5 * PI * i / fade
            out[i] = x[i] * sin(a) + x[len + i] * cos(a)
        }
        return out
    }

    /** Частота, подогнанная под целое число периодов за LOOP_SEC: фаза на стыке петли совпадает. */
    private fun periodic(freq: Double): Double = round(freq * LOOP_SEC) / LOOP_SEC

    private fun weatherLen(): Int = ((LOOP_SEC + LOOP_FADE) * SR).toInt()

    /** Полосовой шум (фильтр Чемберлина) с частотой, меняющейся во времени. */
    private inline fun bandNoise(n: Int, seed: Int, q: Double, fcAt: (Double) -> Double): DoubleArray {
        val rnd = Random(seed)
        val out = DoubleArray(n)
        var low = 0.0
        var band = 0.0
        for (i in 0 until n) {
            val fc = fcAt(i.toDouble() / SR)
            val f = 2.0 * sin(PI * fc / SR)
            val noise = rnd.nextDouble() * 2.0 - 1.0
            low += f * band
            val high = noise - low - q * band
            band += f * high
            out[i] = band
        }
        return out
    }

    /** Капля: короткий синус с лёгким подъёмом тона, sin² атака 4 мс. */
    private fun addDrop(out: DoubleArray, startSec: Double, freq: Double, vol: Double, decay: Double) {
        val start = (startSec * SR).toInt()
        val n = (0.16 * SR).toInt()
        for (i in 0 until n) {
            val idx = start + i
            if (idx < 0) continue
            if (idx >= out.size) break
            val t = i.toDouble() / SR
            val ph = TWO_PI * (freq * t + 0.18 * freq * (t - (1.0 - exp(-50.0 * t)) / 50.0))
            val env = sin(0.5 * PI * min(1.0, t / 0.004)).let { it * it } * exp(-decay * t)
            out[idx] += vol * env * sin(ph)
        }
    }

    /** Тихий «хруст снега»: коротенький полосовой шум 320-1500 Гц с гладкой огибающей. */
    private fun addCrunch(out: DoubleArray, startSec: Double, vol: Double, rnd: Random) {
        val start = (startSec * SR).toInt()
        val n = ((0.035 + 0.04 * rnd.nextDouble()) * SR).toInt()
        val a1 = 1.0 - exp(-TWO_PI * 1500.0 / SR)
        val a2 = 1.0 - exp(-TWO_PI * 320.0 / SR)
        var l1 = 0.0
        var l2 = 0.0
        for (i in 0 until n) {
            val idx = start + i
            if (idx < 0) continue
            if (idx >= out.size) break
            val x = rnd.nextDouble() * 2.0 - 1.0
            l1 += a1 * (x - l1)
            l2 += a2 * (x - l2)
            val p = i.toDouble() / n
            val env = sin(PI * p).let { it * it }
            out[idx] += vol * env * (l1 - l2) * 3.0
        }
    }

    /** Тихий дождь: мягкий шум 200-2200 Гц, медленно «дышащий», и редкие округлые капли. */
    private fun genRain(): DoubleArray {
        val n = weatherLen()
        val total = LOOP_SEC + LOOP_FADE
        val rnd = Random(77)
        val x = DoubleArray(n) { rnd.nextDouble() * 2.0 - 1.0 }
        softLowpass(x, 2200.0, 2)
        highpass(x, 200.0, 1)
        normalize(x, 1.0)
        for (i in 0 until n) {
            val t = i.toDouble() / SR
            x[i] *= 0.30 * (0.75 + 0.25 * sin(TWO_PI * t / LOOP_SEC * 2.0 + 0.7))
        }
        repeat((total * 6.0).toInt()) {
            val start = rnd.nextDouble() * (total - 0.2)
            val f = 520.0 * exp(rnd.nextDouble() * ln(2.6))
            addDrop(x, start, f, 0.05 + 0.10 * rnd.nextDouble(), 28.0 + 20.0 * rnd.nextDouble())
        }
        return reverb(x, 0.25, 0.8, 0.72)
    }

    /** Лёгкий ветер: два «плывущих» полосовых шума и медленные порывы (периоды кратны петле). */
    private fun genWind(): DoubleArray {
        val n = weatherLen()
        val a = bandNoise(n, 101, 0.55) { t ->
            300.0 + 170.0 * (0.5 + 0.5 * sin(TWO_PI * t / LOOP_SEC * 2.0)) +
                60.0 * sin(TWO_PI * t / LOOP_SEC * 3.0)
        }
        val b = bandNoise(n, 202, 0.70) { t -> 620.0 + 180.0 * sin(TWO_PI * t / LOOP_SEC * 2.0 + 1.0) }
        normalize(a, 1.0)
        normalize(b, 1.0)
        val x = DoubleArray(n)
        for (i in 0 until n) {
            val t = i.toDouble() / SR
            val g1 = 0.5 + 0.5 * sin(TWO_PI * t / LOOP_SEC * 2.0 - 1.2)
            val g2 = 0.5 + 0.5 * sin(TWO_PI * t / LOOP_SEC * 3.0 + 0.4)
            val gust = 0.30 + 0.70 * smooth(g1 * 0.7 + g2 * 0.3)
            x[i] = gust * (a[i] + 0.35 * b[i] * g2)
        }
        softLowpass(x, 1300.0, 2)
        highpass(x, 160.0, 1)
        return reverb(x, 0.20, 1.0, 0.75)
    }

    /**
     * Спокойный солнечный эмбиент: тёплый мажорный аккорд G add9 с медленным дыханием
     * (частоты подогнаны под петлю) и редкие мягкие колокольчики пентатоники G.
     */
    private fun genSun(): DoubleArray {
        val n = weatherLen()
        val total = LOOP_SEC + LOOP_FADE
        val x = DoubleArray(n)
        val chord = doubleArrayOf(196.00, 293.66, 392.00, 493.88, 587.33)   // G3 D4 G4 B4 D5
        for (k in chord.indices) {
            val f1 = periodic(chord[k])
            val f2 = periodic(chord[k] * 1.003)
            val vol = 0.20 / (1.0 + 0.25 * k)
            val cyc = (1 + k % 2).toDouble()
            val ph = k * 1.3
            for (i in 0 until n) {
                val t = i.toDouble() / SR
                val lfo = 0.55 + 0.45 * sin(TWO_PI * t / LOOP_SEC * cyc + ph)
                x[i] += vol * lfo * (sin(TWO_PI * f1 * t) + 0.5 * sin(TWO_PI * f2 * t))
            }
        }
        val rnd = Random(33)
        val bells = doubleArrayOf(392.00, 493.88, 587.33, 783.99)
        repeat((total / 2.6).toInt()) {
            addPluck(
                x, rnd.nextDouble() * (total - 0.5), bells[rnd.nextInt(bells.size)],
                3.0, 0.05 + 0.05 * rnd.nextDouble(), 1.4, 0.12
            )
        }
        val r = reverb(x, 0.50, 1.4, 0.82)
        softLowpass(r, 1900.0, 2)
        highpass(r, 120.0, 1)
        return r
    }

    /** Спокойное море: медленные накаты волн, мягкая пена на гребнях и далёкая глубина. */
    private fun genSea(): DoubleArray {
        val n = weatherLen()
        val rnd = Random(88)
        val body = DoubleArray(n) { rnd.nextDouble() * 2.0 - 1.0 }
        softLowpass(body, 1100.0, 3)
        highpass(body, 110.0, 1)
        normalize(body, 1.0)
        val foam = DoubleArray(n) { rnd.nextDouble() * 2.0 - 1.0 }
        softLowpass(foam, 3200.0, 2)
        highpass(foam, 1400.0, 1)
        normalize(foam, 1.0)
        val x = DoubleArray(n)
        for (i in 0 until n) {
            val t = i.toDouble() / SR
            val w1 = 0.5 + 0.5 * sin(TWO_PI * t / LOOP_SEC * 2.0 - 1.0)
            val w2 = 0.5 + 0.5 * sin(TWO_PI * t / LOOP_SEC * 3.0 + 0.6)
            val swell = smooth(w1 * 0.65 + w2 * 0.35)
            x[i] = body[i] * (0.10 + 0.30 * swell) + foam[i] * 0.07 * swell * swell
        }
        return reverb(x, 0.22, 1.0, 0.75)
    }

    /** Мороз: хрустальная тишина: холодный «воздух», тихий чистый пад и редкие высокие стеклянные нотки. */
    private fun genFrost(): DoubleArray {
        val n = weatherLen()
        val total = LOOP_SEC + LOOP_FADE
        val rnd = Random(66)
        val x = DoubleArray(n) { rnd.nextDouble() * 2.0 - 1.0 }
        softLowpass(x, 1500.0, 2)
        highpass(x, 400.0, 1)
        normalize(x, 1.0)
        for (i in 0 until n) {
            val t = i.toDouble() / SR
            x[i] *= 0.07 * (0.6 + 0.4 * sin(TWO_PI * t / LOOP_SEC * 2.0 + 1.1))
        }
        val pad = doubleArrayOf(220.00, 329.63, 440.00)   // A3 E4 A4
        for (k in pad.indices) {
            val f = periodic(pad[k])
            for (i in 0 until n) {
                val t = i.toDouble() / SR
                val lfo = 0.5 + 0.5 * sin(TWO_PI * t / LOOP_SEC * (1 + k % 2) + k * 1.7)
                x[i] += 0.05 * lfo * sin(TWO_PI * f * t)
            }
        }
        val bells = doubleArrayOf(880.00, 1046.50, 1318.51, 1568.00)
        repeat((total / 2.2).toInt()) {
            addPluck(
                x, rnd.nextDouble() * (total - 0.5), bells[rnd.nextInt(bells.size)],
                3.5, 0.045 + 0.035 * rnd.nextDouble(), 1.1, 0.30
            )
        }
        val r = reverb(x, 0.55, 1.5, 0.84)
        softLowpass(r, 2600.0, 2)
        return r
    }

    /** Снег: тихая позёмка, редкий мягкий хруст (кластеры по 1-3 зерна) и стеклянный звон. */
    private fun genSnow(): DoubleArray {
        val n = weatherLen()
        val total = LOOP_SEC + LOOP_FADE
        val rnd = Random(55)
        val x = DoubleArray(n) { rnd.nextDouble() * 2.0 - 1.0 }
        softLowpass(x, 900.0, 2)
        highpass(x, 180.0, 1)
        normalize(x, 1.0)
        for (i in 0 until n) {
            val t = i.toDouble() / SR
            x[i] *= 0.14 * (0.70 + 0.30 * sin(TWO_PI * t / LOOP_SEC * 2.0 + 0.3))
        }
        repeat((total * 1.1).toInt()) {
            var s = rnd.nextDouble() * (total - 0.3)
            repeat(1 + rnd.nextInt(3)) {
                addCrunch(x, s, 0.10 + 0.12 * rnd.nextDouble(), rnd)
                s += 0.02 + 0.03 * rnd.nextDouble()
            }
        }
        val bells = doubleArrayOf(587.33, 659.25, 739.99, 880.00)   // D5 E5 F#5 A5
        repeat((total / 3.0).toInt()) {
            addPluck(
                x, rnd.nextDouble() * (total - 0.5), bells[rnd.nextInt(bells.size)],
                3.0, 0.05 + 0.04 * rnd.nextDouble(), 1.2, 0.25
            )
        }
        val r = reverb(x, 0.35, 1.2, 0.80)
        softLowpass(r, 2200.0, 2)
        return r
    }

    // ------------------------------------------------------------- вывод звука

    private fun toPcm(x: DoubleArray, level: Double = 0.88): ShortArray {
        var peak = 0.0
        for (v in x) peak = max(peak, abs(v))
        val g = if (peak > 0.0) level / peak else 1.0
        return ShortArray(x.size) { (x[it] * g * 32767.0).toInt().coerceIn(-32767, 32767).toShort() }
    }

    /** Стерео: два канала чередуются, громкость выравнивается по обоим сразу. */
    private fun toPcmStereo(l: DoubleArray, r: DoubleArray, level: Double = 0.85): ShortArray {
        var peak = 0.0
        for (v in l) peak = max(peak, abs(v))
        for (v in r) peak = max(peak, abs(v))
        val g = if (peak > 0.0) level / peak else 1.0
        val n = min(l.size, r.size)
        val out = ShortArray(n * 2)
        for (i in 0 until n) {
            out[2 * i] = (l[i] * g * 32767.0).toInt().coerceIn(-32767, 32767).toShort()
            out[2 * i + 1] = (r[i] * g * 32767.0).toInt().coerceIn(-32767, 32767).toShort()
        }
        return out
    }

    private fun buildTrack(samples: ShortArray, stereo: Boolean): AudioTrack =
        AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SR)
                    .setChannelMask(if (stereo) AudioFormat.CHANNEL_OUT_STEREO else AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(samples.size * 2)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()

    /** Звук достаётся (и при необходимости синтезируется) уже в фоновом потоке: главный поток не ждёт. */
    private fun playLazy(
        stereo: Boolean = false,
        splash: Boolean = false,
        gps: Boolean = false,
        sota: Boolean = false,
        source: () -> ShortArray
    ) {
        val gen = gpsGen
        val sGen = sotaGen
        Thread {
            var track: AudioTrack? = null
            var inGps = false
            var inSota = false
            try {
                val samples = source()
                // пользователь уже вышел с экрана GPS, пока звук синтезировался: не запускаем
                if (gps && gen != gpsGen) return@Thread
                // то же для экрана SOTA
                if (sota && sGen != sotaGen) return@Thread
                track = buildTrack(samples, stereo)
                track.write(samples, 0, samples.size)
                if (sota) {
                    synchronized(sotaTracks) { sotaTracks.add(track) }
                    inSota = true
                    // выход мог произойти прямо сейчас: не запускаем (дорожка освободится в finally)
                    if (sGen != sotaGen) return@Thread
                }
                if (splash) synchronized(splashTracks) { splashTracks.add(track) }
                if (gps) {
                    synchronized(gpsTracks) { gpsTracks.add(track) }
                    inGps = true
                    // выход мог произойти прямо сейчас: тогда сразу в ноль
                    if (gen != gpsGen) track.setVolume(0f)
                }
                track.play()
                val frames = if (stereo) samples.size / 2 else samples.size
                Thread.sleep(frames * 1000L / SR + 200L)
            } catch (_: Exception) {
                // звук не критичен, приложение не должно падать
            } finally {
                val tr = track
                if (tr != null) {
                    if (splash) synchronized(splashTracks) { splashTracks.remove(tr) }
                    if (inGps) synchronized(gpsTracks) { gpsTracks.remove(tr) }
                    if (inSota) synchronized(sotaTracks) { sotaTracks.remove(tr) }
                    runCatching { tr.release() }
                }
            }
        }.start()
    }
}
