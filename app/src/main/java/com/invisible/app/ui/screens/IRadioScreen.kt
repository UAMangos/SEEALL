package com.invisible.app.ui.screens

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.invisible.app.audio.MusicPulse
import com.invisible.app.compass.CompassAstro
import com.invisible.app.compass.EarthGlobe
import com.invisible.app.data.datastore.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.PI
import kotlin.math.sin

private val RadioBg = Color(0xFF02040C)

/** Запасной список, если каталог Radio Browser недоступен. */
private val RADIO_DEFAULTS = listOf(
    RadioStation("Skyrock", "https://icecast.skyrock.net/s/natio_mp3_128k", countryCode = "FR", country = "France"),
    RadioStation("Nightride FM", "https://stream.nightride.fm/nightride.mp3"),
    RadioStation("FIP", "https://icecast.radiofrance.fr/fip-midfi.mp3", countryCode = "FR", country = "France"),
    RadioStation("SomaFM Drone Zone", "https://ice1.somafm.com/dronezone-128-mp3", countryCode = "US", country = "USA"),
    RadioStation("SomaFM Chill", "https://ice2.somafm.com/chill-128-mp3", countryCode = "US", country = "USA"),
)

private fun mergeStations(base: List<RadioStation>, add: List<RadioStation>): List<RadioStation> {
    val seen = HashSet<String>()
    val out = ArrayList<RadioStation>(base.size + add.size)
    for (s in base) if (seen.add(s.id)) out.add(s)
    for (s in add) if (seen.add(s.id)) out.add(s)
    return out
}

/**
 * Интернет-радио, состояние HOME: 3D-глобус в центре (дрейфует и дышит в такт 60-300 Гц), под ним плашка станций
 * "была | сейчас | будет" со свайпом и кнопки ⏮ ▶❚❚ ⏭; сверху поиск, переключатель "Эфир / Избранное" и ♥.
 * Состояния FOCUS и COUNTRY добавятся на следующих этапах.
 */
@Composable
fun IRadioScreen(
    onBackPress: () -> Unit,
    lifecycleOwner: LifecycleOwner
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val u = LocalDensity.current.density
    val focus = LocalFocusManager.current
    val view = LocalView.current

    val customStations by SettingsRepository.radioCustomStations(context).collectAsState(initial = emptyList())
    val favorites by SettingsRepository.radioFavorites(context).collectAsState(initial = emptyList())

    // ---- списки станций ----
    var loaded by remember { mutableStateOf<List<RadioStation>>(emptyList()) }
    val airList = remember(customStations, loaded) {
        val custom = customStations.map { RadioStation(it.name, it.url) }
        mergeStations(mergeStations(custom, loaded), RADIO_DEFAULTS)
    }
    var mode by remember { mutableStateOf(RadioListMode.AIR) }
    val activeList: List<RadioStation> = if (mode == RadioListMode.AIR) airList else favorites
    var current by remember { mutableStateOf(RADIO_DEFAULTS[0]) }
    var touched by remember { mutableStateOf(false) }

    // ---- плеер ----
    val player = remember { RadioPlayer(context, scope) }

    fun playStation(st: RadioStation) {
        touched = true
        current = st
        player.play(st.url)
        scope.launch(Dispatchers.IO) { playTuneCue() }
    }

    val n = activeList.size
    val idx = activeList.indexOfFirst { it.id == current.id }
    val prevStation: RadioStation? = when {
        n == 0 -> null
        idx < 0 -> activeList[n - 1]
        n == 1 -> null
        else -> activeList[(idx - 1 + n) % n]
    }
    val nextStation: RadioStation? = when {
        n == 0 -> null
        idx < 0 -> activeList[0]
        n == 1 -> null
        else -> activeList[(idx + 1) % n]
    }

    // ---- поиск ----
    var query by remember { mutableStateOf("") }
    var hits by remember { mutableStateOf<List<RadioSearchHit>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var countriesCache by remember { mutableStateOf<List<CountryInfo>>(emptyList()) }

    LaunchedEffect(query) {
        val q = query.trim()
        if (q.length < 2) {
            hits = emptyList()
            searching = false
            return@LaunchedEffect
        }
        searching = true
        delay(350)
        if (countriesCache.isEmpty()) countriesCache = RadioBrowserApi.countries()
        val cs = countriesCache
            .filter { it.name.contains(q, ignoreCase = true) || RadioBrowserApi.countryName(it.code).contains(q, ignoreCase = true) }
            .take(4)
            .map { RadioSearchHit(it, null) }
        val ss = RadioBrowserApi.searchStations(query = q, limit = 12).map { RadioSearchHit(null, it) }
        hits = cs + ss
        searching = false
    }

    fun pickHit(hit: RadioSearchHit) {
        focus.clearFocus()
        query = ""
        hits = emptyList()
        val st = hit.station
        val c = hit.country
        if (st != null) {
            loaded = mergeStations(loaded, listOf(st))
            mode = RadioListMode.AIR
            playStation(st)
        } else if (c != null) {
            scope.launch {
                val list = RadioBrowserApi.searchStations(countryCode = c.code, limit = 40)
                if (list.isNotEmpty()) {
                    loaded = mergeStations(list, loaded)
                    mode = RadioListMode.AIR
                    playStation(list[0])
                }
            }
        }
    }

    // стартовый каталог: станции страны телефона и общий топ
    LaunchedEffect(Unit) {
        val cc = Locale.getDefault().country.uppercase()
        val local = if (cc.isNotBlank()) RadioBrowserApi.searchStations(countryCode = cc, limit = 40) else emptyList()
        val top = RadioBrowserApi.searchStations(limit = 30)
        loaded = mergeStations(local, top)
        if (!touched && local.isNotEmpty()) current = local[0]
    }

    // ---- глобус ----
    val earth = remember { EarthGlobe().also { it.manualEnabled = false } }
    val overlay = remember { RadioGlobeOverlay() }
    LaunchedEffect(earth) { earth.loadTextures(context) }
    LaunchedEffect(earth) {
        while (true) {
            val s = CompassAstro.subsolar(System.currentTimeMillis())
            earth.setSun(s.latDeg, s.lonDeg)
            delay(5_000)
        }
    }
    LaunchedEffect(activeList) { overlay.setStations(activeList) }
    LaunchedEffect(current) { overlay.setActive(current) }

    // единый кадровый цикл: MusicPulse, аудио-реакция, камера; callback создаётся один раз
    val frame = remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        var prevNs = 0L
        val onFrame: (Long) -> Unit = { ns ->
            val dt = if (prevNs == 0L) 0.016f else ((ns - prevNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
            prevNs = ns
            MusicPulse.tick()
            overlay.update(dt, player.isPlaying, MusicPulse.bass.floatValue, MusicPulse.beatSeq, MusicPulse.beatStrength)
            overlay.applyCamera(earth)
            frame.longValue = ns
        }
        while (true) withFrameNanos(onFrame)
    }

    // жизненный цикл: MusicPulse и освобождение плеера
    DisposableEffect(lifecycleOwner) {
        val observer = object : DefaultLifecycleObserver {
            override fun onResume(owner: LifecycleOwner) {
                MusicPulse.tryAttach(context)
            }

            override fun onPause(owner: LifecycleOwner) {
                if (!player.isPlaying) MusicPulse.release()
            }

            override fun onDestroy(owner: LifecycleOwner) {
                player.release()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            player.release()
        }
    }

    // пока идёт эфир, экран не гаснет
    val screenOn = player.isActive || player.isPlaying || player.isBuffering
    DisposableEffect(screenOn) {
        view.keepScreenOn = screenOn
        onDispose { view.keepScreenOn = false }
    }

    BackHandler {
        if (query.isNotEmpty()) {
            query = ""
            focus.clearFocus()
        } else {
            onBackPress()
        }
    }

    val isFav = favorites.any { it.id == current.id }

    Box(Modifier.fillMaxSize().background(RadioBg)) {
        Canvas(
            Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures { off -> if (overlay.hitGlobe(off.x, off.y)) overlay.ping() }
                }
        ) {
            @Suppress("UNUSED_VARIABLE")
            val tick = frame.longValue
            val w = size.width
            val h = size.height
            val cx = w * 0.5f
            val band = h * 0.51f
            val cy = h * 0.19f + band * 0.5f
            val rad = minOf(w * 0.31f, band * 0.49f) * overlay.globeScale()
            overlay.setGeom(cx, cy, rad)
            earth.drawGlobe(this, cx, cy, rad, 0f, 0f, 0f, 1f, u, 1f)
            overlay.draw(this, earth, cx, cy, u)
        }

        // интерфейс: системные отступы (панели + вырез) ставятся ровно один раз
        Column(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))
                .padding(horizontal = 14.dp)
        ) {
            RadioTopBar(
                mode = mode,
                onModeChange = { mode = it },
                isFavorite = isFav,
                onToggleFavorite = { scope.launch { SettingsRepository.toggleFavorite(context, current) } },
                query = query,
                onQueryChange = { query = it },
                hits = hits,
                searching = searching,
                onPickHit = { pickHit(it) },
                onSearchDone = { focus.clearFocus() },
                onBack = onBackPress,
                modifier = Modifier.padding(top = 8.dp)
            )

            Spacer(Modifier.weight(1f))

            if (player.status.isNotBlank()) {
                Text(
                    text = player.status,
                    color = RadioCyan.copy(alpha = 0.85f),
                    fontSize = 11.sp,
                    letterSpacing = 2.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .padding(bottom = 8.dp)
                )
            }

            val favEmpty = mode == RadioListMode.FAV && favorites.isEmpty()
            RadioStationPlate(
                prev = prevStation,
                current = current,
                next = nextStation,
                hint = if (favEmpty) "Нажмите ♥, чтобы добавить станцию в избранное" else null,
                onPrev = { prevStation?.let { playStation(it) } },
                onNext = { nextStation?.let { playStation(it) } }
            )

            Spacer(Modifier.height(14.dp))

            RadioTransportButtons(
                isActive = player.isPlaying || player.isBuffering,
                isBuffering = player.isBuffering,
                onPrev = { prevStation?.let { playStation(it) } },
                onToggle = {
                    if (player.isPlaying || player.isBuffering) player.stop() else playStation(current)
                },
                onNext = { nextStation?.let { playStation(it) } }
            )

            Spacer(Modifier.height(14.dp))
        }
    }
}

/** Короткий радио-бип смены частоты. Вызывать вне главного потока (внутри короткая пауза, чтобы бип не оборвался). */
fun playTuneCue() {
    val sampleRate = 44100
    val duration = 0.10f
    val numSamples = (duration * sampleRate).toInt()
    val samples = ShortArray(numSamples)
    for (i in 0 until numSamples) {
        val t = i.toDouble() / sampleRate
        val freq = 900.0 - (i.toDouble() / numSamples) * 350.0
        samples[i] = (sin(2.0 * PI * freq * t) * 0.25 * Short.MAX_VALUE).toInt().toShort()
    }
    val audioTrack = AudioTrack.Builder()
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).build())
        .setAudioFormat(
            AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(sampleRate)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build()
        )
        .setBufferSizeInBytes(samples.size * 2)
        .build()
    audioTrack.write(samples, 0, samples.size)
    audioTrack.play()
    try {
        Thread.sleep(130)
    } catch (_: InterruptedException) {
    }
    audioTrack.release()
}
