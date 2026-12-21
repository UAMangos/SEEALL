package com.invisible.app.ui.screens

import android.Manifest
import android.content.Context
import android.os.SystemClock
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin

private val RadioBg = Color(0xFF02040C)

/**
 * Режим экрана: HOME - глобус и плашка станций; FOCUS - глобус почти на весь экран с двумя антеннами и волной сигнала;
 * COUNTRY - приближенная страна с неоновыми вышками её топ-станций.
 */
enum class RadioMode { HOME, FOCUS, COUNTRY }

/** Потолок ручного зума в FOCUS (спутниковые тайлы CompassEarth на таком зуме ещё не включаются). */
private const val RADIO_FOCUS_MAX_ZOOM = 3.2f

/** Станция ближе этого расстояния (км) к вам: одна вышка и одна подпись, без дуги и второй вышки. */
private const val RADIO_NEAR_KM = 150.0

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
 * FOCUS (тап по глобусу): шапка и плашка уходят, глобус разворачивается, видны вышка станции и ваша приёмная антенна с дугой и
 * бегущим сигналом; глобус свободно вращается и масштабируется пальцем. Выход - только кнопка "Назад" или системный жест.
 * COUNTRY (тап по стране в FOCUS): камера плавно уходит к стране, видны вышки до 5 станций с подписями, тап по вышке
 * включает станцию. Через 10 секунд без касаний экран сам возвращается в FOCUS. Назад: COUNTRY -> FOCUS -> HOME -> выход.
 */
@Composable
fun IRadioScreen(
    onBackPress: () -> Unit,
    lifecycleOwner: LifecycleOwner
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val u = density.density
    val focus = LocalFocusManager.current
    val view = LocalView.current

    val favorites by SettingsRepository.radioFavorites(context).collectAsState(initial = emptyList())
    val uiPrefs = remember { context.getSharedPreferences("radio_ui", Context.MODE_PRIVATE) }
    // Кнопка «в такт музыке»: своя для радио, не зависит от настройки заставок; по умолчанию выключена.
    var beatOn by remember { mutableStateOf(uiPrefs.getBoolean("beat_on", false)) }
    var pulsePermission by remember { mutableStateOf(MusicPulse.hasPermission(context)) }
    // Анализатор не поднялся на этом устройстве (включено и эфир идёт, а MusicPulse молчит): кнопка «в такт музыке» прячется.
    var analyzerDead by remember { mutableStateOf(false) }

    // ---- списки станций ----
    var loaded by remember { mutableStateOf<List<RadioStation>>(emptyList()) }
    val airList = remember(loaded) { mergeStations(loaded, RADIO_DEFAULTS) }
    var listMode by remember { mutableStateOf(RadioListMode.AIR) }
    var mode by remember { mutableStateOf(RadioMode.HOME) }
    val activeList: List<RadioStation> = if (listMode == RadioListMode.AIR) airList else favorites
    var current by remember { mutableStateOf(RADIO_DEFAULTS[0]) }
    var touched by remember { mutableStateOf(false) }

    // ---- плеер ----
    val player = remember { RadioPlayer(context, scope) }
    val pulseLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        pulsePermission = granted
        if (!granted) {
            beatOn = false
            uiPrefs.edit().putBoolean("beat_on", false).apply()
        }
        player.setPulseEnabled(beatOn && granted)
        player.refreshPulse()
    }
    LaunchedEffect(beatOn, pulsePermission) {
        player.setPulseEnabled(beatOn && pulsePermission)
    }

    var lastCueAt by remember { mutableLongStateOf(0L) }
    fun playStation(st: RadioStation) {
        touched = true
        current = st
        player.play(st.url)
        // Не наслаиваем бипы при быстром перелистывании станций.
        val now = SystemClock.elapsedRealtime()
        if (now - lastCueAt >= 150L) {
            lastCueAt = now
            scope.launch(Dispatchers.IO) { playTuneCue() }
        }
    }

    // Плейлист привязан к стране текущей станции: «назад» и «вперёд» ходят по её станциям по кругу.
    // Мировой топ и запасные станции листаются, только если в стране станций нет. Избранное листается как есть.
    var countryLists by remember { mutableStateOf<Map<String, List<RadioStation>>>(emptyMap()) }
    val navCode = current.countryCode.trim().uppercase(Locale.ROOT)
    val navList: List<RadioStation> = remember(listMode, navCode, airList, favorites, countryLists) {
        if (listMode == RadioListMode.FAV) {
            favorites
        } else if (navCode.length == 2) {
            val fetched = countryLists[navCode].orEmpty()
            val merged = if (fetched.isNotEmpty()) mergeStations(fetched, airList.filter { it.countryCode.equals(navCode, true) })
            else airList.filter { it.countryCode.equals(navCode, true) }
            if (merged.size >= 2) merged else airList
        } else {
            airList
        }
    }
    val n = navList.size
    val idx = navList.indexOfFirst { it.id == current.id }
    val prevStation: RadioStation? = when {
        n == 0 -> null
        idx < 0 -> navList[n - 1]
        n == 1 -> null
        else -> navList[(idx - 1 + n) % n]
    }
    val nextStation: RadioStation? = when {
        n == 0 -> null
        idx < 0 -> navList[0]
        n == 1 -> null
        else -> navList[(idx + 1) % n]
    }
    // станции страны текущей станции подгружаются заранее (список страны общий с режимом COUNTRY)
    LaunchedEffect(navCode) {
        if (navCode.length == 2 && countryLists[navCode] == null) {
            val res = RadioBrowserApi.searchStationsResult(countryCode = navCode, limit = 40)
            if (!res.failed && res.stations.isNotEmpty()) countryLists = countryLists + (navCode to res.stations)
        }
    }

    // ---- поиск ----
    var query by remember { mutableStateOf("") }
    var hits by remember { mutableStateOf<List<RadioSearchHit>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var searchFailed by remember { mutableStateOf(false) }
    var countriesCache by remember { mutableStateOf<List<CountryInfo>>(emptyList()) }

    LaunchedEffect(query) {
        val q = query.trim()
        if (q.isEmpty()) {
            hits = emptyList()
            searching = false
            searchFailed = false
            return@LaunchedEffect
        }
        // подсказки стран сразу и без сети: таблица ~190 стран, синонимы (Англия, Америка, Лондон), е/ё и регистр не важны
        hits = RadioBrowserApi.matchCountries(q, countriesCache).map { RadioSearchHit(it, null) }
        if (q.length < 2) {
            searching = false
            searchFailed = false
            return@LaunchedEffect
        }
        searching = true
        searchFailed = false
        delay(350)
        val (cs, ssRes) = coroutineScope {
            val countriesJob = async {
                if (countriesCache.isEmpty()) RadioBrowserApi.countries() else countriesCache
            }
            val stationsJob = async { RadioBrowserApi.searchStationsResult(query = q, limit = 12) }
            val newCountries = countriesJob.await()
            val stationsResult = stationsJob.await()
            if (countriesCache.isEmpty() && newCountries.isNotEmpty()) countriesCache = newCountries
            RadioBrowserApi.matchCountries(q, newCountries).map { RadioSearchHit(it, null) } to stationsResult
        }
        val stationHits = ssRes.stations.map { RadioSearchHit(null, it) }
        hits = cs + stationHits
        searchFailed = ssRes.failed && hits.isEmpty()
        searching = false
    }

    // стартовый каталог: станции страны телефона и общий топ (параллельно, с повтором при ошибке)
    var catalogLoading by remember { mutableStateOf(false) }
    var catalogError by remember { mutableStateOf(false) }
    var catalogAttempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(catalogAttempt) {
        catalogLoading = true
        catalogError = false
        val cc = deviceCountry(context)
        val (localRes, topRes) = coroutineScope {
            val localJob = async {
                if (cc.isNotBlank()) RadioBrowserApi.searchStationsResult(countryCode = cc, limit = 40)
                else RadioStationsResult(emptyList())
            }
            val topJob = async { RadioBrowserApi.searchStationsResult(limit = 30) }
            localJob.await() to topJob.await()
        }
        loaded = mergeStations(loaded, mergeStations(localRes.stations, topRes.stations))
        if (!touched && localRes.stations.isNotEmpty()) current = localRes.stations[0]
        catalogError = localRes.failed || topRes.failed
        catalogLoading = false
    }

    // ---- глобус ----
    val earth = remember { EarthGlobe().also { it.manualEnabled = false } }
    val overlay = remember { RadioGlobeOverlay() }
    val signal = remember { RadioSignalLayer() }
    val aurora = remember { RadioAurora() }
    val relay = remember { RadioRelaySatellite() }
    val relayFar = remember { RadioRelaySatellite().also { it.linkStation = false; it.linkTowers = false } }
    val countryLayer = remember { RadioCountryLayer() }
    val unp = remember { DoubleArray(2) }
    val countryCache = remember { HashMap<String, List<RadioStation>>() }
    var countryCode by remember { mutableStateOf<String?>(null) }
    var countryNames by remember { mutableStateOf<List<String>>(emptyList()) }
    var countryLoading by remember { mutableStateOf(false) }
    var countryError by remember { mutableStateOf(false) }
    // Каждый вход в страну (даже в ту же самую) увеличивает счётчик: эффект перезапускается и не оставляет
    // устаревший ответ перехватить эфир. autoplay — включить первую станцию выбранной из поиска страны.
    var countryRequest by remember { mutableIntStateOf(0) }
    var countryAutoplay by remember { mutableStateOf(false) }
    var userSpot by remember { mutableStateOf<RadioUserSpot?>(null) }
    // Камера FOCUS после автовозврата из COUNTRY встаёт на точку пользователя, а не на середину дуги.
    var focusOnUser by remember { mutableStateOf(false) }
    // Одноразовая подсказка «нажмите на глобус»: помогает найти FOCUS.
    val hintPrefs = uiPrefs
    var showGlobeHint by remember { mutableStateOf(!hintPrefs.getBoolean("globe_hint_seen", false)) }
    fun dismissGlobeHint() {
        if (!showGlobeHint) return
        showGlobeHint = false
        hintPrefs.edit().putBoolean("globe_hint_seen", true).apply()
    }
    LaunchedEffect(showGlobeHint) {
        if (showGlobeHint) {
            delay(8000)
            if (showGlobeHint) dismissGlobeHint()
        }
    }
    LaunchedEffect(earth) { earth.loadTextures(context) }
    // как только известно место пользователя (GPS или страна), подтягиваем станции его страны
    LaunchedEffect(userSpot?.code) {
        val c = userSpot?.code.orEmpty().uppercase(java.util.Locale.ROOT)
        if (c.length != 2) return@LaunchedEffect
        val local = RadioBrowserApi.searchStations(countryCode = c, limit = 40)
        if (local.isNotEmpty()) {
            loaded = mergeStations(local, loaded)
            if (!touched) current = local[0]
        }
    }
    LaunchedEffect(earth) {
        while (true) {
            val s = CompassAstro.subsolar(System.currentTimeMillis())
            earth.setSun(s.latDeg, s.lonDeg)
            delay(5_000)
        }
    }
    // Точки станций не передаются в overlay (setStations не вызывается): активную вышку рисует только слой сигнала.
    LaunchedEffect(current) {
        overlay.setActive(current)
        countryLayer.setActive(current.id)
        countryLayer.touch()
    }

    // FOCUS: ручное управление глобусом включено только внутри режима
    LaunchedEffect(mode) {
        earth.manualEnabled = mode != RadioMode.HOME
        overlay.setFocus(mode != RadioMode.HOME)
        overlay.setCountry(mode == RadioMode.COUNTRY)
    }

    // место пользователя: GPS (если разрешение уже выдано) или центр страны устройства; обновляется при каждом входе в FOCUS
    // Точное место, как в погоде: при первом входе в радио один раз просим доступ к геолокации, потом перестаём.
    var locTick by remember { mutableIntStateOf(0) }
    val locLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { locTick++ }
    LaunchedEffect(Unit) {
        val granted = androidx.core.content.ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_FINE_LOCATION
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!granted && !uiPrefs.getBoolean("loc_asked", false)) {
            uiPrefs.edit().putBoolean("loc_asked", true).apply()
            locLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }
    val inGlobe = mode != RadioMode.HOME
    LaunchedEffect(inGlobe, locTick) {
        // сразу (и на главном экране): кэш общего определителя или страна; точное место - при входе в FOCUS
        if (userSpot == null) {
            val quick = withContext(Dispatchers.IO) { quickRadioUserSpot(context) }
            if (quick != null && userSpot == null) userSpot = quick
        }
        if (inGlobe || locTick > 0) {
            val spot = withContext(Dispatchers.IO) { resolveRadioUserSpot(context) }
            if (spot != null) userSpot = spot
        }
    }

    // концы дуги и точка, на которую камера встаёт при входе в FOCUS:
    // после автовозврата из COUNTRY - на точку пользователя, иначе - на середину дуги (видны обе вышки)
    LaunchedEffect(current, userSpot, focusOnUser) {
        val p = current.mapLatLon()
        val spot = userSpot
        val sameCountry = current.countryCode.trim().length == 2 && current.countryCode.trim().equals(spot?.code, ignoreCase = true)
        signal.setEndpoints(p?.first, p?.second, spot?.lat, spot?.lon, current.countryCode, spot?.code.orEmpty(), sameCountry)
        overlay.setSpread(signal.spreadDeg)
        signal.setUserFocus(focusOnUser)
        if (focusOnUser && spot != null) {
            overlay.setFocusGoal(spot.lat.toFloat(), spot.lon.toFloat())
        } else if (signal.hasMid) {
            overlay.setFocusGoal(signal.midLat, signal.midLon)
        } else {
            overlay.clearFocusGoal()
        }
    }

    // FOCUS: при смене станции (или когда стало известно ваше место) камера по умолчанию встаёт так, чтобы были видны обе антенны
    LaunchedEffect(current.id, userSpot) {
        if (mode == RadioMode.FOCUS && !focusOnUser && signal.hasMid) {
            overlay.adoptCamera(earth)
            earth.setZoomGoal(1f)
        }
    }

    // Какую страну показывает слой вышек: в COUNTRY - выбранную, в FOCUS - страну вещающей станции
    // (её топ-вышки сами проявляются, когда глобус повёрнут к стране эфира), в HOME - никакую.
    // Вышки других станций показываются только в COUNTRY; на главном и полном глобусе - одна вышка станции и ваша.
    val layerCode: String? = if (mode == RadioMode.COUNTRY) countryCode else null

    // Слой вышек страны: топ-станции (1 активная + 4 других) с кэшем по коду страны.
    // Запускается на смену режима/страны/запроса, поэтому устаревшие ответы отменяются.
    LaunchedEffect(mode, layerCode, countryRequest) {
        val code = layerCode
        val inCountryMode = mode == RadioMode.COUNTRY
        val auto = countryAutoplay && inCountryMode
        countryAutoplay = false
        countryLayer.clearStations()
        countryNames = emptyList()
        countryError = false
        if (code == null) {
            countryLoading = false
            return@LaunchedEffect
        }
        val cached = countryCache[code]
        countryLoading = cached == null
        val list = if (cached != null) {
            cached
        } else {
            val res = RadioBrowserApi.searchStationsResult(countryCode = code, limit = 40)
            if (res.failed) {
                countryLoading = false
                countryError = true
                return@LaunchedEffect
            }
            if (res.stations.isNotEmpty()) {
                countryCache[code] = res.stations
                countryLists = countryLists + (code to res.stations)
            }
            res.stations
        }
        countryLoading = false
        // максимум 3 вышки: если текущая станция из этой страны, она занимает один слот (её вышку рисует слой сигнала),
        // а к ней добавляются 2 лучших станции страны; иначе показываем топ-3.
        val display = ArrayList<RadioStation>(RC_MAX)
        val cur = current
        if (cur.countryCode.equals(code, ignoreCase = true)) {
            display.add(cur)
            for (s in list) {
                if (display.size >= RC_MAX) break
                if (s.id != cur.id) display.add(s)
            }
        } else {
            for (s in list) {
                if (display.size >= RC_MAX) break
                display.add(s)
            }
        }
        countryNames = countryLayer.setStations(display, current.id, code)
        if (auto && list.isNotEmpty()) {
            loaded = mergeStations(loaded, listOf(list[0]))
            listMode = RadioListMode.AIR
            playStation(list[0])
        }
    }

    // крупный план: closeUp - запрошен, closeShown - показан после перелёта камеры
    var closeUp by remember { mutableStateOf(false) }
    var closeShown by remember { mutableStateOf(false) }
    LaunchedEffect(closeUp, countryRequest, countryLoading) {
        if (!closeUp) {
            closeShown = false
        } else if (!closeShown && !countryLoading) {
            earth.setZoomGoal(RADIO_FOCUS_MAX_ZOOM)
            delay(1600)
            closeShown = true
        }
    }

    // FOCUS -> COUNTRY (или смена страны внутри COUNTRY): камера и зум плавно идут к стране
    fun enterCountry(code: String, autoplay: Boolean = false) {
        val c = RadioBrowserApi.centerOf(code) ?: return
        focusOnUser = false
        signal.setUserFocus(false)
        overlay.adoptCamera(earth)
        overlay.setCountryGoal(c.lat.toFloat(), c.lon.toFloat())
        overlay.setCountry(true)
        relay.setCenter(c.lat.toFloat(), c.lon.toFloat())
        earth.setZoomGoal(rcZoomFor(RadioBrowserApi.radiusKmOf(code)).coerceAtMost(RADIO_FOCUS_MAX_ZOOM))
        countryLayer.touch()
        countryAutoplay = autoplay
        countryCode = code
        countryRequest++
        closeShown = false
        closeUp = true
        mode = RadioMode.COUNTRY
    }

    // COUNTRY -> FOCUS. idle = true - автовозврат по бездействию: камера встаёт на точку пользователя
    // (последняя станция продолжает играть, дуга и усиленная волна приёма остаются видимыми).
    fun leaveCountry(idle: Boolean = false) {
        overlay.adoptCamera(earth)
        overlay.setCountry(false)
        earth.setZoomGoal(1f)
        countryAutoplay = false
        closeUp = false
        mode = RadioMode.FOCUS
        if (idle) {
            focusOnUser = true
            signal.setUserFocus(true)
            val u = userSpot
            if (u != null) overlay.setFocusGoal(u.lat.toFloat(), u.lon.toFloat())
            else if (signal.hasMid) overlay.setFocusGoal(signal.midLat, signal.midLon)
        } else {
            focusOnUser = false
            signal.setUserFocus(false)
            if (signal.hasMid) overlay.setFocusGoal(signal.midLat, signal.midLon) else overlay.clearFocusGoal()
        }
    }

    // 10 секунд без касаний в COUNTRY: камера плавно возвращается на позицию, где видны вышки станций и спутник
    // (центр страны и стартовый зум страны), режим остаётся полноэкранным, музыка играет дальше.
    fun recenterCountry() {
        val code = countryCode ?: return
        val c = RadioBrowserApi.centerOf(code) ?: return
        overlay.adoptCamera(earth)
        overlay.setCountryGoal(c.lat.toFloat(), c.lon.toFloat())
        earth.setZoomGoal(rcZoomFor(RadioBrowserApi.radiusKmOf(code)).coerceAtMost(RADIO_FOCUS_MAX_ZOOM))
    }

    // тап по вышке: станция сразу играет, дуга сигнала идёт к антенне пользователя (концы дуги обновляет LaunchedEffect(current, userSpot))
    fun playTower(st: RadioStation) {
        countryLayer.touch()
        overlay.ping()
        closeUp = true
        if (st.id == current.id && (player.isPlaying || player.isBuffering)) return
        loaded = mergeStations(loaded, listOf(st))
        listMode = RadioListMode.AIR
        playStation(st)
    }

    // одиночный тап по глобусу в FOCUS и COUNTRY
    fun onGlobeTap(p: Offset): Boolean {
        // Вышки топ-станций страны (в COUNTRY и «мягкие» в FOCUS): тап переключает станцию.
        val i = countryLayer.hitTower(p.x, p.y, u)
        if (i >= 0) {
            countryLayer.stationAt(i)?.let { playTower(it) }
            return true
        }
        var code: String? = overlay.nearestDotCode(earth, p.x, p.y, 22f * u)
        if (code == null) {
            if (!earth.unproject(p.x, p.y, overlay.geomX(), overlay.geomY(), unp)) return false
            val nc = RadioBrowserApi.nearestCountry(unp[0], unp[1]) ?: return false
            val far = RadioBrowserApi.distanceKm(unp[0], unp[1], nc.lat, nc.lon) - RadioBrowserApi.radiusKmOf(nc.code)
            if (far > 1500.0) {
                // открытый океан: страны рядом нет
                overlay.ping()
                return false
            }
            code = nc.code
        }
        val picked: String = code ?: return false
        // тап по уже открытой стране не считается выбором: второй тап рядом даёт двойной тап (приближение)
        if (picked == countryCode && mode == RadioMode.COUNTRY) return false
        enterCountry(picked)
        return true
    }

    // выбор в поиске: станция сразу играет; страна открывается в режиме COUNTRY,
    // а её первая станция запускается из LaunchedEffect(countryRequest) без гонки с другими выборами
    var pickJob by remember { mutableStateOf<Job?>(null) }
    fun pickHit(hit: RadioSearchHit) {
        focus.clearFocus()
        query = ""
        hits = emptyList()
        pickJob?.cancel()
        pickJob = null
        val st = hit.station
        val c = hit.country
        if (st != null) {
            loaded = mergeStations(loaded, listOf(st))
            listMode = RadioListMode.AIR
            playStation(st)
        } else if (c != null) {
            listMode = RadioListMode.AIR
            if (RadioBrowserApi.centerOf(c.code) != null) {
                enterCountry(c.code, autoplay = true)
            } else {
                // Страны нет в офлайн-таблице центров: не открываем COUNTRY, а сразу включаем её топ-станцию.
                pickJob = scope.launch {
                    val res = RadioBrowserApi.searchStationsResult(countryCode = c.code, limit = 20)
                    if (!res.failed && res.stations.isNotEmpty()) {
                        loaded = mergeStations(loaded, res.stations)
                        playStation(res.stations[0])
                    }
                }
            }
        }
    }

    // единый кадровый цикл: MusicPulse, аудио-реакция, камера; callback создаётся один раз
    val frame = remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        var prevNs = 0L
        var deadT = 0f
        val onFrame: (Long) -> Unit = { ns ->
            val dt = if (prevNs == 0L) 0.016f else ((ns - prevNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
            prevNs = ns
            MusicPulse.tick()
            // 5 секунд эфира с включённой кнопкой, а анализатор так и не ожил: выключаем и прячем кнопку
            if (beatOn && pulsePermission && player.isPlaying && !MusicPulse.isLive) {
                deadT += dt
                if (deadT > 5f && !analyzerDead) {
                    analyzerDead = true
                    beatOn = false
                    uiPrefs.edit().putBoolean("beat_on", false).apply()
                    player.setPulseEnabled(false)
                }
            } else {
                deadT = 0f
            }
            // Реакция на музыку — только когда она включена в настройках, есть RECORD_AUDIO и анализатор реально живой.
            val livePulse = beatOn && pulsePermission && MusicPulse.isLive
            val bass = if (livePulse) MusicPulse.bass.floatValue else 0f
            val beatSeq = if (livePulse) MusicPulse.beatSeq else 0
            val beatStrength = if (livePulse) MusicPulse.beatStrength else 0f
            overlay.update(dt, player.isPlaying, bass, beatSeq, beatStrength)
            signal.setReactive(beatOn && pulsePermission)
            signal.setStationLabelHidden(mode == RadioMode.COUNTRY && countryNames.isNotEmpty())
            signal.update(dt, player.isPlaying, player.isBuffering, bass)
            aurora.setCountry(mode == RadioMode.COUNTRY)
            aurora.update(dt, player.isPlaying, bass)
            relay.update(dt, player.isPlaying, bass)
            relayFar.update(dt, player.isPlaying, bass)
            // 10 секунд без касаний и смены станции: камера COUNTRY плавно возвращается на вид с вышками и спутником
            // (загрузку и ошибку не прерываем); станция продолжает эфир.
            val countryIdle = mode == RadioMode.COUNTRY && !countryLoading && !countryError && !closeUp
            if (countryLayer.update(dt, countryIdle, countryIdle)) recenterCountry()
            overlay.applyCamera(earth)
            // потолок ручного зума радио (двойной тап и щипок не уходят выше него)
            if (mode != RadioMode.HOME) {
                val zNow = earth.userZoom
                if (zNow > RADIO_FOCUS_MAX_ZOOM * 1.002f) earth.zoomBy(RADIO_FOCUS_MAX_ZOOM / zNow)
            }
            earth.atmosphere = 0.85f
            frame.longValue = ns
        }
        while (true) withFrameNanos(onFrame)
    }

    // жизненный цикл: MusicPulse, фоновая пауза и освобождение плеера
    DisposableEffect(lifecycleOwner) {
        val observer = object : DefaultLifecycleObserver {
            override fun onResume(owner: LifecycleOwner) {
                pulsePermission = MusicPulse.hasPermission(context)
                player.refreshPulse()
            }

            override fun onPause(owner: LifecycleOwner) {
                if (!player.isPlaying) MusicPulse.release()
            }

            override fun onStop(owner: LifecycleOwner) {
                // Без foreground service/MediaSession не оставляем эфир и Visualizer работать в фоне:
                // при уходе приложения в фон осознанно ставим паузу (станция и громкость сохраняются).
                if (player.isActive || player.isPlaying || player.isBuffering) player.stop("ПАУЗА")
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

    fun handleHomeBack() {
        if (query.isNotEmpty()) {
            query = ""
            hits = emptyList()
            searchFailed = false
            focus.clearFocus()
        } else {
            onBackPress()
        }
    }

    BackHandler(enabled = mode == RadioMode.HOME) {
        handleHomeBack()
    }

    // выход из FOCUS: системная кнопка/жест "назад" (объявлен после обработчика HOME, поэтому имеет приоритет)
    BackHandler(enabled = mode == RadioMode.FOCUS) {
        mode = RadioMode.HOME
    }

    // COUNTRY -> FOCUS (дальше FOCUS -> HOME -> выход)
    BackHandler(enabled = mode == RadioMode.COUNTRY) {
        leaveCountry()
    }

    val isFav = favorites.any { it.id == current.id }
    // Станция «рядом» с вами (< RADIO_NEAR_KM): одна вышка и одна подпись «Название · страна».
    val nearUser = remember(current, userSpot) {
        val p = current.mapLatLon()
        val sp = userSpot
        val cc = current.countryCode.trim()
        // станция из вашей страны (или ближе RADIO_NEAR_KM): одна вышка, подписи «Вы» нет
        p != null && sp != null &&
            ((cc.length == 2 && cc.equals(sp.code, ignoreCase = true)) ||
                RadioBrowserApi.distanceKm(p.first.toDouble(), p.second.toDouble(), sp.lat, sp.lon) < RADIO_NEAR_KM)
    }
    val stationLabel = remember(current, nearUser) {
        val base = current.name
        val fq = current.frequencyText
        var full = if (fq != null && !base.contains(fq.substringBefore(' '))) "$base · $fq" else base
        val cc = current.countryCode.trim()
        if (nearUser && cc.length == 2) {
            val cn = RadioBrowserApi.countryName(cc)
            if (cn.isNotBlank()) full = "$full · $cn"
        }
        radioTruncate((radioFlag(current.countryCode) + " " + full).trim(), 36)
    }
    val userLabel = remember(userSpot) { (radioFlag(userSpot?.code ?: "") + " Вы").trim() }

    // Клавиатура открыта: плашка и кнопки уходят, а не поднимаются над ней.
    val imeVisible = WindowInsets.ime.getBottom(density) > 0
    // 10 секунд без действий при играющей музыке: плашка плеера почти исчезает; любое касание возвращает её.
    var lastActionMs by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    var idleDim by remember { mutableStateOf(false) }
    val wantDim = idleDim && mode == RadioMode.HOME && !imeVisible
    // 0 = плашка на месте, 1 = плашка уехала вниз и глобус вырос; поиск сверху остаётся
    val hideK by animateFloatAsState(
        targetValue = if (wantDim) 1f else 0f,
        animationSpec = tween(if (wantDim) 900 else 300),
        label = "radioHide"
    )
    val wantDimState = rememberUpdatedState(wantDim)
    // заставка: глобус поворачивается так, чтобы были видны обе вышки
    LaunchedEffect(wantDim, mode) { overlay.setFocus(wantDim || mode != RadioMode.HOME) }
    // спутник только для чужой страны (в режиме страны и на заставке); для очень дальних - два
    LaunchedEffect(wantDim, mode, current, userSpot, nearUser) {
        val st = current.mapLatLon()
        val us = userSpot
        val on = st != null && us != null && !nearUser && (wantDim || mode == RadioMode.COUNTRY)
        var two = false
        if (st != null && us != null) {
            val km = RadioBrowserApi.distanceKm(st.first.toDouble(), st.second.toDouble(), us.lat, us.lon)
            two = km > 10_000.0
            val d = Math.PI / 180.0
            val la1 = st.first * d
            val lo1 = st.second * d
            val la2 = us.lat * d
            val lo2 = us.lon * d
            // точка на доле f пути станция - вы (по большому кругу, приближённо через вектор)
            fun place(sat: RadioRelaySatellite, f: Double) {
                val x = (1 - f) * Math.cos(la1) * Math.cos(lo1) + f * Math.cos(la2) * Math.cos(lo2)
                val y = (1 - f) * Math.cos(la1) * Math.sin(lo1) + f * Math.cos(la2) * Math.sin(lo2)
                val z = (1 - f) * Math.sin(la1) + f * Math.sin(la2)
                sat.setCenter((Math.atan2(z, Math.hypot(x, y)) / d).toFloat(), (Math.atan2(y, x) / d).toFloat())
            }
            place(relay, if (two) 0.25 else 0.5)
            place(relayFar, 0.75)
        }
        relay.linkUser = !two
        relay.peer = if (two) relayFar else null
        relay.setCountry(on)
        relayFar.setCountry(on && two)
        signal.setRelay(on)
    }
    // первое касание при скрытой плашке только возвращает её и не открывает глобус
    val swallowTap = remember { BooleanArray(1) }
    LaunchedEffect(mode, imeVisible) { lastActionMs = SystemClock.elapsedRealtime() }
    LaunchedEffect(Unit) {
        while (true) {
            delay(300)
            val idle = SystemClock.elapsedRealtime() - lastActionMs >= 10_000L && player.isPlaying && query.isEmpty()
            if (idle != idleDim) idleDim = idle
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(RadioBg)
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val ev0 = awaitPointerEvent(PointerEventPass.Initial)
                        lastActionMs = SystemClock.elapsedRealtime()
                        if (ev0.changes.any { it.pressed && !it.previousPressed }) {
                            swallowTap[0] = wantDimState.value
                            if (wantDimState.value) idleDim = false
                        }
                    }
                }
            }
    ) {
        Canvas(
            Modifier
                .fillMaxSize()
                .pointerInput(mode) {
                    if (mode == RadioMode.HOME) {
                        // HOME: одиночный тап по глобусу открывает FOCUS
                        detectTapGestures { off ->
                            if (swallowTap[0]) {
                                swallowTap[0] = false
                            } else if (overlay.hitGlobe(off.x, off.y)) {
                                overlay.ping()
                                focus.clearFocus()
                                query = ""
                                dismissGlobeHint()
                                focusOnUser = false
                                signal.setUserFocus(false)
                                mode = RadioMode.FOCUS
                            }
                        }
                    } else {
                        // FOCUS и COUNTRY: та же функция жестов, что в «Планете» (порог сдвига, dragBy с инерцией,
                        // щипок, поворот двумя пальцами, двойной тап); от радио - только потолок приближения
                        detectGlobeGestures(
                            onStart = { countryLayer.touch(); earth.beginDrag() },
                            onDrag = { d -> countryLayer.touch(); earth.dragBy(d.x, d.y) },
                            onZoom = { z ->
                                val z0 = earth.userZoom
                                earth.zoomBy(min(z, RADIO_FOCUS_MAX_ZOOM / z0))
                            },
                            onRotate = { r -> earth.rotateBy(r) },
                            onEnd = { earth.endDrag() },
                            onDoubleTap = {
                                countryLayer.touch()
                                if (earth.userZoom >= RADIO_FOCUS_MAX_ZOOM * 0.97f) earth.setZoomGoal(1f) else earth.toggleZoom()
                            },
                            onTap = { pos ->
                                countryLayer.touch()
                                overlay.hitGlobe(pos.x, pos.y) && onGlobeTap(pos)
                            }
                        )
                    }
                }
        ) {
            @Suppress("UNUSED_VARIABLE")
            val tick = frame.longValue
            val w = size.width
            val h = size.height
            val f = overlay.focusEase()
            val band = h * 0.51f
            val hk = hideK
            val homeCy0 = h * 0.19f + band * 0.5f
            val homeRad0 = minOf(w * 0.345f, band * 0.52f)
            // плашка скрыта: глобус плавно растёт и опускается ближе к центру экрана
            val homeCy = homeCy0 + (h * 0.50f - homeCy0) * hk
            val homeRad = homeRad0 + (minOf(w * 0.46f, h * 0.31f) - homeRad0) * hk
            val focusRad = minOf(w * 0.47f, h * 0.36f)
            val cx = w * 0.5f
            val cy = homeCy + (h * 0.5f - homeCy) * f
            val rad = (homeRad + (focusRad - homeRad) * f) * overlay.globeScale()
            earth.drawGlobe(this, cx, cy, rad, 0f, 0f, 0f, 1f, u, 1f)
            val rimR = earth.projectedRadius
            if (rimR < w * 1.25f) {
                aurora.drawRim(this, cx, cy, rimR, u, f)
                aurora.drawFlames(this, cx, cy, rimR, u, f)
                aurora.drawTongues(this, cx, cy, rimR, u, f)
            }
            aurora.drawSwirls(this, cx, cy, rimR, u, 1f - f, (cy - rimR - h * 0.13f).coerceAtLeast(0f))
            // радиус для попадания пальцем берём с учётом ручного зума
            overlay.setGeom(cx, cy, earth.projectedRadius)
            overlay.draw(this, earth, cx, cy, u)
            countryLayer.draw(this, earth, cx, cy, u)
            signal.draw(this, earth, cx, cy, u, 1f)
            relayFar.draw(this, earth, cx, cy, u, countryLayer, signal)
            relay.draw(this, earth, cx, cy, u, countryLayer, signal)
        }

        // плавающие подписи вышек: позиция меняется в graphicsLayer, без рекомпозиции
        if (!wantDim) RadioSignalLabel(caption = "", text = stationLabel, layer = signal, index = 0, tick = frame, accent = RadioCyan)
        // подписи станций страны: пул из RC_MAX Text, позиции в graphicsLayer
        RadioCountryLabels(names = countryNames, layer = countryLayer, tick = frame)
        if (userSpot != null && mode == RadioMode.FOCUS && !nearUser) {
            RadioSignalLabel(caption = "", text = userLabel, layer = signal, index = 1, tick = frame, accent = RadioPink)
        }

        // интерфейс: системные отступы (панели + вырез) ставятся ровно один раз
        Column(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))
                .padding(horizontal = 14.dp)
        ) {
            AnimatedVisibility(
                visible = mode == RadioMode.HOME && !wantDim,
                enter = fadeIn(tween(260)) + slideInVertically(tween(260)) { -it / 3 },
                exit = fadeOut(tween(180)) + slideOutVertically(tween(180)) { -it / 3 }
            ) {
                RadioTopBar(
                    mode = listMode,
                    onModeChange = { listMode = it },
                    isFavorite = isFav,
                    onToggleFavorite = { scope.launch { SettingsRepository.toggleFavorite(context, current) } },
                    query = query,
                    onQueryChange = { query = it },
                    hits = hits,
                    searching = searching,
                    searchFailed = searchFailed,
                    onPickHit = { pickHit(it) },
                    onSearchDone = { focus.clearFocus() },
                    onBack = { handleHomeBack() },
                    modifier = Modifier.padding(top = 8.dp)
                )
            }

            Spacer(Modifier.weight(1f))

            Column(
                Modifier
                    .graphicsLayer {
                        translationY = hideK * (size.height + 80.dp.toPx())
                        alpha = 1f - hideK
                    }
                    .pointerInput(wantDim) {
                        // пока плашка почти невидима, первое касание только будит её и не нажимает кнопки
                        if (wantDim) {
                            awaitPointerEventScope {
                                while (true) {
                                    val ev = awaitPointerEvent(PointerEventPass.Initial)
                                    for (ch in ev.changes) ch.consume()
                                }
                            }
                        }
                    }
            ) {
            AnimatedVisibility(
                visible = mode == RadioMode.HOME && !imeVisible,
                enter = fadeIn(tween(260)) + slideInVertically(tween(260)) { it / 2 },
                exit = fadeOut(tween(180)) + slideOutVertically(tween(180)) { it / 2 }
            ) {
                Column {
                    if (showGlobeHint) {
                        Text(
                            text = "Нажмите на глобус — там эфир страны и ваша вышка",
                            color = RadioDim,
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .align(Alignment.CenterHorizontally)
                                .padding(bottom = 8.dp)
                        )
                    }

                    // Каталог Radio Browser не загрузился: показываем это явно и даём повторить без перезахода на экран.
                    if (catalogError) {
                        Box(
                            Modifier
                                .align(Alignment.CenterHorizontally)
                                .heightIn(min = 48.dp)
                                .padding(bottom = 6.dp)
                                .clip(RoundedCornerShape(24.dp))
                                .background(RadioGlass)
                                .border(1.dp, RadioPink.copy(alpha = 0.55f), RoundedCornerShape(24.dp))
                                .semantics { contentDescription = "Каталог станций не загружен. Повторить" }
                                .clickable(role = Role.Button) { catalogAttempt++ }
                                .padding(horizontal = 14.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (catalogLoading) "Каталог · загрузка…" else "Каталог не загружен · Повторить",
                                color = if (catalogLoading) RadioDim else RadioInk,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1
                            )
                        }
                    }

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

                    if (!analyzerDead) {
                        // Кнопка «в такт музыке»: своя для радио, по умолчанию выключена. Микрофон просим один раз, при включении.
                        Box(
                            Modifier
                                .align(Alignment.CenterHorizontally)
                                .heightIn(min = 40.dp)
                                .padding(bottom = 6.dp)
                                .shadow(6.dp, RoundedCornerShape(20.dp), ambientColor = RadioCyan, spotColor = RadioCyan)
                                .clip(RoundedCornerShape(20.dp))
                                .background(RadioVolumeBrush)
                                .border(1.dp, if (beatOn) SolidColor(RadioCyan.copy(alpha = 0.75f)) else RadioRimBrush, RoundedCornerShape(20.dp))
                                .semantics {
                                    contentDescription = if (beatOn) "В такт музыке: включено. Выключить" else "В такт музыке: выключено. Включить"
                                }
                                .clickable(role = Role.Switch) {
                                    val on = !beatOn
                                    beatOn = on
                                    uiPrefs.edit().putBoolean("beat_on", on).apply()
                                    if (on && !pulsePermission) {
                                        pulseLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    } else {
                                        player.setPulseEnabled(on && pulsePermission)
                                        player.refreshPulse()
                                    }
                                }
                                .padding(horizontal = 16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "🎵 в такт музыке · " + if (beatOn) "вкл" else "выкл",
                                color = if (beatOn) RadioInk else RadioDim,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1
                            )
                        }
                    }

                    val favEmpty = listMode == RadioListMode.FAV && favorites.isEmpty()
                    RadioStationPlate(
                        prev = prevStation,
                        current = current,
                        next = nextStation,
                        hint = if (favEmpty) "Нажмите ♥, чтобы добавить станцию в избранное" else null,
                        onPrev = { prevStation?.let { playStation(it) } },
                        onNext = { nextStation?.let { playStation(it) } }
                    )

                    Spacer(Modifier.height(14.dp))
                }
            }

            AnimatedVisibility(
                visible = !imeVisible,
                enter = fadeIn(tween(200)),
                exit = fadeOut(tween(150))
            ) {
            RadioTransportButtons(
                isActive = player.isPlaying || player.isBuffering,
                isBuffering = player.isBuffering,
                onPrev = { prevStation?.let { playStation(it) } },
                onToggle = {
                    if (player.isPlaying || player.isBuffering) player.stop() else playStation(current)
                },
                onNext = { nextStation?.let { playStation(it) } }
            )
            }

            Spacer(Modifier.height(14.dp))
            }
        }

        if (closeShown && mode == RadioMode.COUNTRY && !countryError) {
            // список фиксируется на страну, чтобы кнопки не менялись местами после выбора
            val trio = remember(countryNames) {
                val all = countryCache[countryCode].orEmpty()
                val own = if (current.countryCode.equals(countryCode, true)) listOf(current) else emptyList()
                (own + all).distinctBy { it.id }.take(3)
            }
            val dead = !player.isPlaying && !player.isBuffering &&
                player.status !in listOf("", "ПАУЗА", "В ЭФИРЕ", "ЗВУК ЗАНЯТ")
            val close = {
                closeUp = false
                countryLayer.touch()
                recenterCountry()
            }
            BackHandler { close() }
            if (trio.isNotEmpty()) {
                RadioCloseUp(trio, current.id, player.isPlaying, player.isBuffering, dead, { playTower(it) }, close)
            }
        }

        // FOCUS и COUNTRY: кнопка "Назад" вверху слева (или системный BackHandler выше): COUNTRY -> FOCUS -> HOME
        AnimatedVisibility(
            visible = mode != RadioMode.HOME,
            enter = fadeIn(tween(260)),
            exit = fadeOut(tween(160)),
            modifier = Modifier
                .align(Alignment.TopStart)
                .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))
                .padding(start = 14.dp, top = 8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(RadioGlass)
                        .border(1.dp, RadioGlassEdge, RoundedCornerShape(24.dp))
                        .semantics { contentDescription = "Назад" }
                        .clickable(role = Role.Button) {
                            if (mode == RadioMode.COUNTRY) {
                                leaveCountry()
                            } else {
                                focusOnUser = false
                                signal.setUserFocus(false)
                                mode = RadioMode.HOME
                            }
                        }
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("← Назад", color = RadioInk, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                }
                if (mode == RadioMode.COUNTRY && countryCode != null) {
                    Spacer(Modifier.width(10.dp))
                    val cc = countryCode.orEmpty()
                    val title = (radioFlag(cc) + " " + RadioBrowserApi.countryName(cc)).trim()
                    val tail = when {
                        countryLoading -> " · загрузка…"
                        countryError -> " · ошибка сети"
                        countryNames.isEmpty() -> " · нет станций"
                        else -> ""
                    }
                    Box(
                        Modifier
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(24.dp))
                            .background(RadioGlass)
                            .border(1.dp, if (countryError) RadioPink.copy(alpha = 0.6f) else RadioCyan.copy(alpha = 0.45f), RoundedCornerShape(24.dp))
                            .semantics { if (countryError) contentDescription = "Ошибка сети. Повторить загрузку станций страны" }
                            .clickable(enabled = countryError, role = Role.Button) { countryRequest++ }
                            .padding(horizontal = 14.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(title + tail, color = RadioInk, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                    }
                }
            }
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
    var audioTrack: AudioTrack? = null
    try {
        audioTrack = AudioTrack.Builder()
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
            Thread.currentThread().interrupt()
        }
    } catch (_: Throwable) {
        // Бип — необязательный акцент: любые проблемы со звуком/ресурсами не должны ронять экран.
    } finally {
        val t = audioTrack
        if (t != null) {
            runCatching { t.stop() }
            runCatching { t.release() }
        }
    }
}


/** Жесты глобуса, один в один как в «Планете»: порог сдвига, сдвиг, щипок, поворот двумя пальцами, тап и двойной тап. */
private suspend fun PointerInputScope.detectGlobeGestures(
    onStart: () -> Unit,
    onDrag: (Offset) -> Unit,
    onZoom: (Float) -> Unit,
    onRotate: (Float) -> Unit,
    onEnd: () -> Unit,
    onDoubleTap: () -> Unit,
    onTap: (Offset) -> Boolean
) {
    val slop = viewConfiguration.touchSlop
    val tapTimeout = viewConfiguration.longPressTimeoutMillis
    val dblTimeout = viewConfiguration.doubleTapTimeoutMillis
    val dblDist = 48f * density
    var lastTapUp = 0L
    var lastTapPos = Offset.Zero
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        onStart()
        var zoomAcc = 1f
        var rotAcc = 0f
        var panAcc = Offset.Zero
        var pastSlop = false
        var multi = false
        var lastUp = down.uptimeMillis
        var event: PointerEvent
        do {
            event = awaitPointerEvent()
            lastUp = event.changes.maxOf { it.uptimeMillis }
            if (event.changes.size > 1) multi = true
            val canceled = event.changes.any { it.isConsumed }
            if (!canceled) {
                val zoomChange = event.calculateZoom()
                val rotChange = event.calculateRotation()
                val panChange = event.calculatePan()
                if (!pastSlop) {
                    zoomAcc *= zoomChange
                    rotAcc += rotChange
                    panAcc += panChange
                    val centroidSize = event.calculateCentroidSize(useCurrent = false)
                    if (abs(1f - zoomAcc) * centroidSize > slop || panAcc.getDistance() > slop ||
                        abs(rotAcc * 0.017453292f) * centroidSize > slop
                    ) pastSlop = true
                }
                if (pastSlop) {
                    if (panChange != Offset.Zero) onDrag(panChange)
                    if (zoomChange != 1f) onZoom(zoomChange)
                    if (rotChange != 0f) onRotate(rotChange)
                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                }
            }
        } while (!canceled && event.changes.any { it.pressed })
        onEnd()
        if (!pastSlop && !multi && lastUp - down.uptimeMillis <= tapTimeout) {
            if (down.uptimeMillis - lastTapUp <= dblTimeout && (down.position - lastTapPos).getDistance() <= dblDist) {
                lastTapUp = 0L
                onDoubleTap()
            } else {
                val consumed = onTap(down.position)
                if (consumed) {
                    lastTapUp = 0L
                } else {
                    lastTapUp = lastUp
                    lastTapPos = down.position
                }
            }
        }
    }
}
