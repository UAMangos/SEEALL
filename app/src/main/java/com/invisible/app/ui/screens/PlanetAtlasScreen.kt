package com.invisible.app.ui.screens

import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import android.Manifest
import android.content.Context
import android.location.Address
import android.location.Geocoder
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.invisible.app.audio.AudioEngine
import com.invisible.app.compass.CompassAstro
import com.invisible.app.compass.CompassGps
import com.invisible.app.compass.CompassLocation
import com.invisible.app.compass.EarthGlobe
import com.invisible.app.compass.GeocodingRepository
import com.invisible.app.compass.Place
import com.invisible.app.compass.PlaceNames
import com.invisible.app.ui.components.Neon3DButton
import com.invisible.app.ui.theme.BgVoid
import com.invisible.app.ui.theme.NeonAmber
import com.invisible.app.ui.theme.NeonCyan
import com.invisible.app.ui.theme.NeonGreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

private val Accent = NeonAmber
private val Cyan = NeonCyan
private val PanelGradient = Brush.verticalGradient(listOf(Color(0xEE101A2C), Color(0xF2080C15)))
private val PanelBorder = Brush.linearGradient(
    listOf(Cyan.copy(alpha = 0.60f), Color.White.copy(alpha = 0.12f), Accent.copy(alpha = 0.45f))
)
private val TileBg = Color(0x99060A12)
private val NeonRed = Color(0xFFFF3B5C)

/** Неоновое свечение текста цветом [c]. */
private fun neonGlow(c: Color) = Shadow(color = c.copy(alpha = 0.75f), offset = Offset.Zero, blurRadius = 14f)

private val MONTHS_SHORT = arrayOf("янв", "фев", "мар", "апр", "мая", "июн", "июл", "авг", "сен", "окт", "ноя", "дек")
private const val EARTH_KM = 6371.0088
private const val ORTHO_OFF_LABEL = "построить ортодромию"
private const val ORTHO_ON_LABEL = "отключить"

/** Основной шрифт надписей — Manrope, без раздутого межбуквенного интервала. */
private val UiText = TextStyle(fontFamily = PlanetTextFont, letterSpacing = 0.sp)
/** Шрифт цифр — Exo 2 с табличными цифрами: часы и координаты не «прыгают» при обновлении. */
private val UiDigits = TextStyle(fontFamily = PlanetDigitsFont, letterSpacing = 0.sp, fontFeatureSettings = "tnum")
/** Мягкая тень: текст без подложки читается на любом участке глобуса. */
private val SoftShadow = Shadow(color = Color(0xD9000000), offset = Offset(0f, 2f), blurRadius = 10f)

/** Автовращение глобуса на главном экране, °/с (оборот за 2 минуты). */
private const val SPIN_DEG_PER_SEC = 3f
/** Период «дыхания» мигающей точки «моя позиция», с. */
private const val MY_DOT_PERIOD_SEC = 3.0
private val BtnTextStyle = UiText.copy(color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)

private data class TargetCardInfo(
    val title: String,
    val lat: Double,
    val lon: Double,
    val timeStr: String,
    val distStr: String
)

private data class SuggestionsUi(
    val countryPick: Place?,
    val countryLoading: Boolean,
    val searchLoading: Boolean,
    val visiblePlaces: List<Place>,
    val countryError: Boolean
)

/** Несостояние-держатель последнего значения: нужно, чтобы карточка/панель успели анимированно уйти. */
private class LastValue<T> {
    var value: T? = null
}

/** «50.4501, 30.5234» — числа, которые можно вставить в поиск или карты. */
private fun formatCoordsPlain(lat: Double, lon: Double): String =
    String.format(Locale.US, "%.4f, %.4f", lat, lon)

/** «50.4501° северной широты» — всё словами, без сокращений. */
private fun formatLatWords(lat: Double): String =
    String.format(Locale.US, "%.4f\u00B0 %s", abs(lat), if (lat >= 0) "северной широты" else "южной широты")

/** «30.5234° восточной долготы» — всё словами, без сокращений. */
private fun formatLonWords(lon: Double): String =
    String.format(Locale.US, "%.4f\u00B0 %s", abs(lon), if (lon >= 0) "восточной долготы" else "западной долготы")

/** Убирает дубли в списке подсказок (одно и то же место из разных источников и на разных языках). */
private fun dedupePlaces(src: List<Place>): List<Place> = PlaceNames.dedupe(src)

/** Хвост названия, которым серым дописывается введённое слово («Бров» → «ары»); пусто, если [name] не начинается с [typed]. */
private fun ghostRest(typed: String, name: String): String {
    if (typed.isEmpty() || typed.length >= name.length) return ""
    val ft = PlaceNames.fold(typed)
    val fn = PlaceNames.fold(name)
    if (ft.length != typed.length || fn.length != name.length || !fn.startsWith(ft)) return ""
    return name.substring(typed.length)
}

/** «Киев, Украина» по системному геокодеру (нужен интернет); без ответа — null, подпись не показывается. */
private suspend fun reverseGeocodeLabel(context: Context, lat: Double, lon: Double): String? {
    if (!Geocoder.isPresent()) return null
    val address: Address? = withTimeoutOrNull(8_000L) {
        suspendCancellableCoroutine<Address?> { cont ->
            try {
                Geocoder(context, Locale.forLanguageTag("ru")).getFromLocation(
                    lat, lon, 1,
                    object : Geocoder.GeocodeListener {
                        override fun onGeocode(addresses: MutableList<Address>) {
                            if (cont.isActive) cont.resume(addresses.firstOrNull())
                        }

                        override fun onError(errorMessage: String?) {
                            if (cont.isActive) cont.resume(null)
                        }
                    }
                )
            } catch (e: Exception) {
                if (cont.isActive) cont.resume(null)
            }
        }
    }
    val a = address ?: return null
    val city = a.locality ?: a.subAdminArea ?: a.adminArea
    return listOfNotNull(city, a.countryName)
        .filter { it.isNotBlank() }
        .distinct()
        .joinToString(", ")
        .takeIf { it.isNotBlank() }
}

/** Расстояние по большому кругу, км (гаверсинус). */
private fun distanceKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val p1 = Math.toRadians(lat1)
    val p2 = Math.toRadians(lat2)
    val dp = p2 - p1
    val dl = Math.toRadians(lon2 - lon1)
    val a = sin(dp / 2) * sin(dp / 2) + cos(p1) * cos(p2) * sin(dl / 2) * sin(dl / 2)
    return 2 * EARTH_KM * asin(sqrt(a.coerceIn(0.0, 1.0)))
}

private const val ZOOM_CITY = 3.6f
private const val ZOOM_COUNTRY = 2.1f

private fun parseCoordinates(raw: String): Pair<Double, Double>? {
    val cleaned = raw.trim()
        .replace(",", " ")
        .replace(";", " ")
        .replace("\u00B0", " ")
        .replace("'", " ")
        .replace("\"", " ")
    val tokens = cleaned.split(Regex("\\s+")).filter { it.isNotBlank() }
    if (tokens.size < 2) return null

    fun parsePart(tok: String, posChar: Char, negChar: Char): Double? {
        var s = tok.uppercase(Locale.ROOT)
        var sign = 1.0
        if (s.endsWith(negChar) || s.startsWith(negChar)) {
            sign = -1.0
            s = s.trim(negChar)
        } else if (s.endsWith(posChar) || s.startsWith(posChar)) {
            s = s.trim(posChar)
        }
        val num = s.toDoubleOrNull() ?: return null
        return if (num < 0) num else num * sign
    }

    val lat = parsePart(tokens[0], 'N', 'S') ?: return null
    val lon = parsePart(tokens[1], 'E', 'W') ?: return null
    if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
    return lat to lon
}

private fun isPartialCoordinateInput(raw: String): Boolean {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return false
    if (parseCoordinates(trimmed) != null) return false
    val firstToken = trimmed.split(Regex("[,;\\s]+")).firstOrNull()?.trim('N', 'S', 'n', 's', '\u00B0')
    val num = firstToken?.toDoubleOrNull() ?: return false
    return num in -90.0..90.0
}

@Composable
fun PlanetAtlasScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val u = density.density
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val haptic = LocalHapticFeedback.current

    val earth = remember { EarthGlobe().also { it.manualEnabled = false; it.cloudBoost = 1f } }
    LaunchedEffect(earth) { earth.loadTextures(context) }
    LaunchedEffect(earth) {
        while (true) {
            val s = CompassAstro.subsolar(System.currentTimeMillis())
            earth.setSun(s.latDeg, s.lonDeg)
            delay(5_000)
        }
    }

    val gps = remember { CompassGps(context) }
    val repo = remember { GeocodingRepository(context) }
    val askLocation = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        gps.start()
    }
    LaunchedEffect(Unit) {
        if (!gps.hasPermission()) {
            askLocation.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        }
    }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner, gps) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> gps.start()
                Lifecycle.Event.ON_PAUSE -> gps.stop()
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            gps.stop()
        }
    }

    // Запасная точка: если настоящих координат нет или они подменены, показываем центр столицы своей страны.
    val capital = remember { fallbackCapital(context) }
    var waitedOut by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(12_000L)
        waitedOut = true
    }
    val gpsStatus = gps.status
    val gpsSpoof = gps.spoof
    val real: CompassLocation? = if (gpsSpoof == 0) gps.location else null
    val fixFailed = gpsSpoof != 0 || (real == null && (waitedOut || gpsStatus.startsWith("Нет разрешения") || gpsStatus.startsWith("Включите")))
    val failJoke = remember(fixFailed, gpsSpoof != 0) { if (fixFailed) pickPlanetJoke(gpsSpoof != 0) else null }
    val failReason = if (fixFailed) planetFailReason(gpsStatus, gpsSpoof) else null
    val myLat = real?.latitude ?: capital.lat
    val myLon = real?.longitude ?: capital.lon

    // Подпись «город, страна» под координатами: только по реальному GPS-фиксу, обновляется при смещении на ~5 км.
    val appContext = context.applicationContext
    var placeLabel by remember { mutableStateOf<String?>(null) }
    val hasFix = real != null
    LaunchedEffect(hasFix, (myLat * 20.0).roundToInt(), (myLon * 20.0).roundToInt()) {
        if (hasFix) reverseGeocodeLabel(appContext, myLat, myLon)?.let { placeLabel = it }
    }

    var fullscreen by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<Place?>(null) }
    var customCoords by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    var orthodromeEnabled by remember { mutableStateOf(false) }
    var orthodromeHighlighted by remember { mutableStateOf(false) }
    var searchFocused by remember { mutableStateOf(false) }
    var countryPick by remember { mutableStateOf<Place?>(null) }
    var countryCities by remember { mutableStateOf<List<Place>>(emptyList()) }
    var countryLoading by remember { mutableStateOf(false) }
    var countryError by remember { mutableStateOf(false) }
    var searchLoading by remember { mutableStateOf(false) }
    // Плашка цели через 10 секунд уезжает вниз (остаётся «язычок»); поиск после выбора места сворачивается в кнопку.
    var cardHidden by remember { mutableStateOf(false) }
    var lastActMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var searchExpanded by remember { mutableStateOf(true) }
    var wantSearchFocus by remember { mutableStateOf(false) }
    val searchFocusReq = remember { FocusRequester() }

    // подписи стран и городов: вкл/выкл, выбор запоминается
    val planetCtx = androidx.compose.ui.platform.LocalContext.current
    val labelPrefs = remember { planetCtx.getSharedPreferences("planet_ui", android.content.Context.MODE_PRIVATE) }
    var settingsOpen by remember { mutableStateOf(false) }
    var tapSelect by remember { mutableStateOf(labelPrefs.getBoolean("tap_on2", false)) }
    var layerId by remember { mutableIntStateOf(labelPrefs.getInt("layer", 0)) }
    var picked by remember { mutableStateOf<GeoItem?>(null) }
    var peopleLimit by remember { mutableLongStateOf(labelPrefs.getLong("people_limit", 100_000_000L)) }
    var peopleMore by remember { mutableStateOf(labelPrefs.getBoolean("people_more", true)) }
    var countries by remember { mutableStateOf<List<Country>>(emptyList()) }
    LaunchedEffect(Unit) { countries = withContext(Dispatchers.IO) { loadCountries(planetCtx.applicationContext) } }
    val activeLayer = remember(layerId, peopleLimit, peopleMore, countries) {
        when (layerId) {
            LAYER_PEOPLE -> peopleLayer(countries, peopleLimit, peopleMore)
            else -> GEO_LAYERS.getOrNull(layerId - 1)
        }
    }
    val geoPainter = remember { GeoPainter() }
    val globeCenter = remember { FloatArray(2) }
    val tapOut = remember { DoubleArray(2) }
    var cityPoints by remember { mutableStateOf<List<CityPoint>>(emptyList()) }
    var orthoPref by remember { mutableStateOf(labelPrefs.getBoolean("ortho_on2", false)) }
    var distPref by remember { mutableStateOf(labelPrefs.getBoolean("dist_on2", false)) }
    var cardEnabled by remember { mutableStateOf(labelPrefs.getBoolean("card_on2", false)) }
    var countriesOn by remember { mutableStateOf(labelPrefs.getBoolean("countries_on", false)) }
    var viewSec by remember { mutableIntStateOf(labelPrefs.getInt("view_sec", 10)) }
    var zoomHandsMs by remember { mutableLongStateOf(0L) }
    var colHidden by remember { mutableStateOf(false) }
    var globeMoving by remember { mutableStateOf(false) }
    var earthMoved by remember { mutableStateOf(false) }
    var zoomedIn by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var borders by remember { mutableStateOf<PlanetBorders?>(null) }
    LaunchedEffect(Unit) { borders = withContext(Dispatchers.IO) { PlanetBorders.load(context.applicationContext) } }
    // Пока приближают пальцами (и ещё 1,5 с после) правый столбик скрыт. При входе поиск свёрнут.
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { PlanetCapitals.load(context.applicationContext) } }
    LaunchedEffect(fullscreen) {
        searchExpanded = false
        globeMoving = false
        zoomHandsMs = 0L
        zoomedIn = false
        colHidden = false
        earthMoved = false
        while (fullscreen) {
            delay(100)
            colHidden = globeMoving || System.currentTimeMillis() - zoomHandsMs < 1_000L
        }
    }

    val targetLat = selected?.lat ?: customCoords?.first
    val targetLon = selected?.lon ?: customCoords?.second

    val frame = remember { mutableLongStateOf(0L) }
    // Подписи городов и стран: список читается из assets один раз, в фоне.
    var labelLayer by remember { mutableStateOf<PlanetLabelLayer?>(null) }
    LaunchedEffect(Unit) { labelLayer = withContext(Dispatchers.Default) { PlanetLabelLayer.load(appContext) } }
    val avoidBuf = remember { FloatArray(4) }
    // Единичный вектор «моей точки» в системе Земли и буфер проекции (без аллокаций в кадре).
    val myVec = remember(myLat, myLon) {
        val la = Math.toRadians(myLat)
        val lo = Math.toRadians(myLon)
        floatArrayOf((cos(la) * cos(lo)).toFloat(), (cos(la) * sin(lo)).toFloat(), sin(la).toFloat())
    }
    val projBuf = remember { FloatArray(5) }
    var spinLon by remember { mutableFloatStateOf(myLon.toFloat()) }

    // Развёрнутый режим: отпускаем внешний вид (автоспин), чтобы вид корректно следовал за целью и «Моей точкой».
    LaunchedEffect(fullscreen) {
        earth.manualEnabled = fullscreen
        if (fullscreen) {
            earth.setExternalView(null, null)
            earth.setTarget(myLat, myLon)
            earth.recenter()
        } else {
            earth.setTarget(null, null)
        }
    }
    LaunchedEffect(fullscreen, myLat, myLon) {
        if (fullscreen) earth.setTarget(myLat, myLon)
        var prevNs = 0L
        while (true) {
            withFrameNanos { ns ->
                val dt = if (prevNs == 0L) 0.016f else ((ns - prevNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                prevNs = ns
                if (!fullscreen) {
                    spinLon = ((spinLon + SPIN_DEG_PER_SEC * dt + 540f) % 360f) - 180f
                    earth.setExternalView(myLat.toFloat(), spinLon)
                }
                frame.longValue = ns
            }
        }
    }

    val fs = remember { Animatable(0f) }
    LaunchedEffect(fullscreen) { fs.animateTo(if (fullscreen) 1f else 0f, tween(360, easing = FastOutSlowInEasing)) }

    // Анимация прокладывания ортодромии: дуга прочерчивается от «Моей точки» к цели.
    val orthoDraw = remember { Animatable(0f) }
    LaunchedEffect(fullscreen, orthodromeEnabled, targetLat, targetLon) {
        if (!fullscreen || !orthodromeEnabled || targetLat == null || targetLon == null) {
            orthoDraw.snapTo(0f)
        } else {
            orthoDraw.snapTo(0f)
            // дуга начинает прочерчиваться, когда камера уже почти довернулась и оба города в кадре
            delay(450)
            orthoDraw.animateTo(1f, tween(800, easing = FastOutSlowInEasing))
        }
    }
    // Плавный переход тусклая ↔ яркая и плавное свечение рамки поиска (значения читаются в draw-фазе).
    val highlightState = animateFloatAsState(
        targetValue = if (orthodromeHighlighted) 1f else 0f,
        animationSpec = tween(220),
        label = "orthoHighlight"
    )
    val searchFocusState = animateFloatAsState(
        targetValue = if (searchFocused) 1f else 0f,
        animationSpec = tween(150),
        label = "searchFocus"
    )

    val parsedCoords = remember(query) { parseCoordinates(query) }
    val partialCoord = remember(query) { isPartialCoordinateInput(query) }
    val searchResults = remember { mutableStateOf<List<Place>>(emptyList()) }
    var resultsQuery by remember { mutableStateOf("") }
    // Показываем только результаты, полученные именно для текущего текста (защита от устаревших подсказок при быстром вводе).
    val suggestions = if (resultsQuery == query) searchResults.value else emptyList()

    LaunchedEffect(query, countryPick, searchFocused) {
        if (countryPick == null && searchFocused && query.trim().length >= 2 && parsedCoords == null && !partialCoord) {
            // 1) мгновенные подсказки из встроенного списка (без интернета)
            val local = repo.suggestLocal(query)
            searchResults.value = local.places
            resultsQuery = query
            // 2) если продолжили печатать, этот запуск отменится; иначе дополняем подсказки из интернета
            delay(300)
            searchLoading = true
            try {
                val full = repo.suggestRemote(query, local)
                searchResults.value = full
                resultsQuery = query
            } finally {
                searchLoading = false
            }
        } else if (countryPick == null) {
            searchResults.value = emptyList()
            resultsQuery = ""
            searchLoading = false
        }
    }
    LaunchedEffect(countryPick) {
        val cp = countryPick
        countryError = false
        if (cp == null) {
            countryCities = emptyList()
            countryLoading = false
        } else {
            // сначала города из встроенного списка (мгновенно), затем добавляем найденные в интернете
            val local = repo.localCitiesOf(cp)
            countryCities = capitalFirst(local)
            countryLoading = local.isEmpty()
            val full = repo.citiesOf(cp)
            countryCities = capitalFirst(full.places)
            countryError = full.remoteFailed && full.places.isEmpty()
            countryLoading = false
            // одноимённым городам списка дописываем область (по одному запросу в секунду, в фоне)
            repo.fillRegions(full.places) { upd -> countryCities = capitalFirst(upd) }
        }
    }

    fun clearSelection() {
        searchExpanded = true
        cardHidden = false
        selected = null
        customCoords = null
        countryPick = null
        countryCities = emptyList()
        orthodromeEnabled = false
        orthodromeHighlighted = false
        query = ""
        earth.clearMarker()
    }

    fun goBack() {
        AudioEngine.back()
        if (countryPick != null) {
            countryPick = null
            query = ""
        } else {
            // выход из расширенного режима: найденный город, метка, дуга и поиск сбрасываются,
            // при следующем входе экран чистый, глобус снова на вашей точке
            fullscreen = false
            clearSelection()
            earth.recenter()
            focus.clearFocus()
            keyboard?.hide()
        }
    }

    fun choosePlace(p: Place) {
        if (p.isCountry) {
            AudioEngine.click()
            countryPick = p
            selected = null
            customCoords = null
            orthodromeHighlighted = false
            query = p.ru
            focus.clearFocus()
            keyboard?.hide()
            return
        }
        AudioEngine.planetWarmChime()
        if (!AudioEngine.isMusicPlaying()) AudioEngine.planetWhoosh()
        countryPick = null
        selected = p
        customCoords = null
        orthodromeHighlighted = false
        query = p.ru
        searchExpanded = false
        focus.clearFocus()
        keyboard?.hide()
        earth.flyTo(p.lat, p.lon, ZOOM_CITY)
    }

    fun chooseCountry(p: Place) {
        AudioEngine.planetWarmChime()
        if (!AudioEngine.isMusicPlaying()) AudioEngine.planetWhoosh()
        countryPick = null
        selected = p
        customCoords = null
        orthodromeHighlighted = false
        query = p.ru
        searchExpanded = false
        focus.clearFocus()
        keyboard?.hide()
        earth.flyTo(p.lat, p.lon, ZOOM_COUNTRY)
    }

    fun chooseCoords(coords: Pair<Double, Double>) {
        AudioEngine.planetWarmChime()
        if (!AudioEngine.isMusicPlaying()) AudioEngine.planetWhoosh()
        countryPick = null
        customCoords = coords
        selected = null
        orthodromeHighlighted = false
        query = formatCoordsPlain(coords.first, coords.second)
        searchExpanded = false
        focus.clearFocus()
        keyboard?.hide()
        earth.flyTo(coords.first, coords.second, ZOOM_CITY)
    }

    fun submitSearch() {
        val c = parseCoordinates(query)
        if (c != null) {
            chooseCoords(c)
            return
        }
        suggestions.firstOrNull()?.let { choosePlace(it) }
    }

    /**
     * Камера вписывает «Мою точку» и цель в кадр: центр на середине большого круга, зум по угловому расстоянию
     * (оба города с запасом по краям). Метка остаётся на цели, а не уезжает на середину.
     */
    fun frameOrthodrome() {
        val tLat = targetLat ?: return
        val tLon = targetLon ?: return
        val la1 = Math.toRadians(myLat)
        val lo1 = Math.toRadians(myLon)
        val la2 = Math.toRadians(tLat)
        val lo2 = Math.toRadians(tLon)
        val ax = cos(la1) * cos(lo1)
        val ay = cos(la1) * sin(lo1)
        val az = sin(la1)
        val bx = cos(la2) * cos(lo2)
        val by = cos(la2) * sin(lo2)
        val bz = sin(la2)
        val mx = ax + bx
        val my = ay + by
        val mz = az + bz
        val ml = sqrt(mx * mx + my * my + mz * mz)
        val midLat: Double
        val midLon: Double
        if (ml < 1e-6) {
            // города на противоположных сторонах Земли: середины нет, смотрим на цель
            midLat = tLat
            midLon = tLon
        } else {
            midLat = Math.toDegrees(asin((mz / ml).coerceIn(-1.0, 1.0)))
            midLon = Math.toDegrees(atan2(my / ml, mx / ml))
        }
        val dot = (ax * bx + ay * by + az * bz).coerceIn(-1.0, 1.0)
        val halfChord = sqrt(((1.0 - dot) / 2.0).coerceAtLeast(0.0)).toFloat() // sin(d/2)
        val screenW = appContext.resources.displayMetrics.widthPixels.toFloat()
        val zNow = earth.userZoom.coerceAtLeast(1f)
        var r1 = earth.projectedRadius / zNow
        if (r1 < 8f) r1 = screenW * 0.45f
        val zoom = if (halfChord < 1e-3f) ZOOM_CITY else (0.36f * screenW / (r1 * halfChord)).coerceIn(1f, 6f)
        earth.flyTo(midLat, midLon, zoom)
        earth.setMarker(tLat, tLon)
    }

    fun toggleOrthodrome() {
        if (orthodromeEnabled) {
            // Полное отключение: линия, подсветка и всё связанное состояние сбрасываются.
            orthodromeEnabled = false
            orthodromeHighlighted = false
            AudioEngine.planetOrthoOff()
        } else {
            orthodromeEnabled = true
            orthodromeHighlighted = false
            AudioEngine.planetArcWhisper()
            frameOrthodrome()
        }
    }

    BackHandler(enabled = fullscreen) { goBack() }

    // Тумблер «ортодромия»: применяется к текущей и каждой новой выбранной точке.
    LaunchedEffect(fullscreen, targetLat, targetLon, orthoPref) {
        if (fullscreen && targetLat != null && targetLon != null && orthoPref != orthodromeEnabled) toggleOrthodrome()
    }
    if (settingsOpen) {
        PlanetSettingsDialog(
            orthodrome = orthoPref,
            distance = distPref,
            card = cardEnabled,
            viewSec = viewSec,
            tapSelect = tapSelect,
            layer = layerId,
            peopleLimit = peopleLimit,
            peopleMore = peopleMore,
            onPeople = { limit, more ->
                peopleLimit = limit
                peopleMore = more
                picked = null
                labelPrefs.edit().putLong("people_limit", limit).putBoolean("people_more", more).apply()
            },
            countries = countriesOn,
            onCountries = { countriesOn = it; labelPrefs.edit().putBoolean("countries_on", it).apply() },
            onTapSelect = { tapSelect = it; labelPrefs.edit().putBoolean("tap_on2", it).apply() },
            onLayer = {
                layerId = it
                picked = null
                if (it != 0 && it != LAYER_PEOPLE) settingsOpen = false
                searchExpanded = false
                labelPrefs.edit().putInt("layer", it).apply()
            },
            onOrthodrome = { orthoPref = it; labelPrefs.edit().putBoolean("ortho_on2", it).apply() },
            onDistance = { distPref = it; labelPrefs.edit().putBoolean("dist_on2", it).apply() },
            onCard = { cardEnabled = it; cardHidden = false; labelPrefs.edit().putBoolean("card_on2", it).apply() },
            onViewSec = { viewSec = it; labelPrefs.edit().putInt("view_sec", it).apply() },
            onClose = { settingsOpen = false; lastActMs = System.currentTimeMillis() }
        )
    }

    // Серая подсказка в строке: дописывает слово («Бров» → «ары · Украина») и показывает тип или страну.
    val inlineGhost: Pair<String, String?>? = remember(query, suggestions, partialCoord, countryPick) {
        if (partialCoord) {
            "" to "долгота, напр. -0.1278"
        } else if (countryPick != null) {
            null
        } else {
            val first = suggestions.firstOrNull()
            if (first == null) {
                null
            } else {
                val rest = ghostRest(query, first.ru)
                val hint = if (first.isCountry) "страна" else first.placeHint
                if (rest.isEmpty() && hint.isNullOrBlank()) null else rest to hint
            }
        }
    }
    val sel = selected
    val visiblePlaces = remember(countryPick, countryCities, suggestions) {
        dedupePlaces(if (countryPick != null) countryCities else suggestions)
    }
    val searchSettled = resultsQuery == query
    val showSuggestions = fullscreen && (
        countryPick != null ||
            (searchFocused && query.trim().length >= 2 && parsedCoords == null && !partialCoord &&
                !(sel != null && query == sel.ru))
        )

    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(1_000)
        }
    }
    val myTime = remember(nowMs) {
        DateTimeFormatter.ofPattern("HH:mm:ss")
            .withZone(ZoneId.systemDefault())
            .format(Instant.ofEpochMilli(nowMs))
    }
    val myDate = remember(nowMs) {
        DateTimeFormatter.ofPattern("dd.MM.yyyy")
            .withZone(ZoneId.systemDefault())
            .format(Instant.ofEpochMilli(nowMs))
    }
    val hasTarget = targetLat != null && targetLon != null
    LaunchedEffect(targetLat, targetLon) {
        cardHidden = false
        lastActMs = System.currentTimeMillis()
    }
    LaunchedEffect(fullscreen, hasTarget, cardHidden, viewSec) {
        while (fullscreen && hasTarget && !cardHidden) {
            delay(500)
            if (System.currentTimeMillis() - lastActMs >= viewSec * 1000L && viewSec > 0 && !searchFocused) cardHidden = true
        }
    }
    // время из настроек без касаний: Земля возвращается в исходное положение (кроме ортодромии и открытого поиска)
    LaunchedEffect(fullscreen, viewSec) {
        while (fullscreen && viewSec > 0) {
            delay(400)
            if (earthMoved && !orthodromeEnabled && !searchExpanded && !searchFocused &&
                System.currentTimeMillis() - lastActMs >= viewSec * 1000L
            ) {
                earthMoved = false
                earth.recenter()
            }
        }
    }
    // 5 с бездействия: пустая строка поиска сворачивается
    LaunchedEffect(fullscreen, searchExpanded) {
        lastActMs = System.currentTimeMillis()
        while (fullscreen && searchExpanded) {
            delay(400)
            if (query.isEmpty() && countryPick == null && System.currentTimeMillis() - lastActMs >= 5_000L) {
                searchExpanded = false
                focus.clearFocus()
                keyboard?.hide()
            }
        }
    }
    LaunchedEffect(wantSearchFocus, searchExpanded) {
        if (wantSearchFocus && searchExpanded) {
            delay(60)
            runCatching { searchFocusReq.requestFocus() }
            keyboard?.show()
            wantSearchFocus = false
        }
    }

    // Линия ортодромии пульсирует сама; касаться её не нужно.
    LaunchedEffect(Unit) { cityPoints = withContext(Dispatchers.IO) { loadCityPoints(appContext) } }

    fun showItem(item: GeoItem) {
        AudioEngine.planetWarmChime()
        picked = item
        countryPick = null
        customCoords = null
        orthodromeEnabled = false
        selected = Place(item.name, item.name, item.lat, item.lon, "", item.isCountry)
        query = ""
        searchExpanded = false
        cardHidden = false
        earthMoved = true
        lastActMs = System.currentTimeMillis()
        earth.flyTo(item.lat, item.lon, item.zoom)
    }

    // Объект из списка: после паузы Земля возвращается, список остаётся.
    LaunchedEffect(picked, viewSec) {
        while (picked != null && viewSec > 0) {
            delay(400)
            if (System.currentTimeMillis() - lastActMs >= viewSec * 1000L) {
                if (selected?.ru == picked?.name) {
                    clearSelection()
                    searchExpanded = false
                    earth.recenter()
                }
                picked = null
            }
        }
    }

    val tapHandler = rememberUpdatedState(newValue = { pos: Offset ->
        val layer = activeLayer
        val item = layer?.let { geoPainter.itemAt(earth, globeCenter[0], globeCenter[1], u, pos, it) }
        if (item != null) {
            showItem(item)
            true
        } else if (tapSelect && earth.unproject(pos.x, pos.y, globeCenter[0], globeCenter[1], tapOut)) {
            val lat = tapOut[0]
            val lon = tapOut[1]
            val city = nearestCity(cityPoints, lat, lon)
            picked = null
            if (city != null) {
                choosePlace(Place(city.name, city.name, city.lat, city.lon, "", false, city.country))
            } else {
                chooseCoords(lat to lon)
            }
            cardHidden = false
            lastActMs = System.currentTimeMillis()
            true
        } else {
            false
        }
    })

    val liveTargetInfo: TargetCardInfo? = if (targetLat != null && targetLon != null) {
        val km = distanceKm(myLat, myLon, targetLat, targetLon)
        val distStr = if (km < 1.0) "0 км" else String.format(Locale.forLanguageTag("ru-RU"), "%,d км", km.roundToInt())
        val timeStr = if (sel != null) {
            val z = Instant.ofEpochMilli(nowMs).atZone(sel.zone)
            String.format(Locale.US, "%02d:%02d:%02d · %d %s", z.hour, z.minute, z.second, z.dayOfMonth, MONTHS_SHORT[z.monthValue - 1])
        } else {
            val offsetHours = (targetLon / 15.0).roundToInt().coerceIn(-12, 14)
            DateTimeFormatter.ofPattern("HH:mm:ss · dd.MM")
                .withZone(ZoneOffset.ofHours(offsetHours))
                .format(Instant.ofEpochMilli(nowMs))
        }
        // с ортодромией добавляем начальный азимут (курс от моей точки по большому кругу)
        val distFull = if (!orthodromeEnabled || km < 1.0) distStr else {
            val f1 = Math.toRadians(myLat)
            val f2 = Math.toRadians(targetLat)
            val dl = Math.toRadians(targetLon - myLon)
            val az = Math.toDegrees(kotlin.math.atan2(
                kotlin.math.sin(dl) * kotlin.math.cos(f2),
                kotlin.math.cos(f1) * kotlin.math.sin(f2) - kotlin.math.sin(f1) * kotlin.math.cos(f2) * kotlin.math.cos(dl)
            ))
            "$distStr · ${((az + 360.0) % 360.0).roundToInt() % 360}°"
        }
        TargetCardInfo(sel?.let { s -> picked?.takeIf { it.name == s.ru }?.let { "${it.name} · ${it.fact}" } ?: planetTitle(s) } ?: "координаты", targetLat, targetLon, timeStr, distFull)
    } else null
    val liveSuggestionsUi = SuggestionsUi(countryPick, countryLoading, searchLoading || !searchSettled, visiblePlaces, countryError)
    // Последние непустые данные: нужны, чтобы карточка и панель успели анимированно уйти при закрытии.
    val lastTargetInfo = remember { LastValue<TargetCardInfo>() }
    val lastSuggestions = remember { LastValue<SuggestionsUi>() }
    SideEffect {
        if (liveTargetInfo != null) lastTargetInfo.value = liveTargetInfo
        if (showSuggestions) lastSuggestions.value = liveSuggestionsUi
    }

    var rootTop by remember { mutableFloatStateOf(0f) }
    var topRowBottomPx by remember { mutableFloatStateOf(0f) }
    var bottomCardTopPx by remember { mutableFloatStateOf(0f) }
    var fsSearchBottomPx by remember { mutableFloatStateOf(0f) }
    var fsCardTopPx by remember { mutableFloatStateOf(0f) }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(BgVoid)
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent(PointerEventPass.Initial)
                        lastActMs = System.currentTimeMillis()
                    }
                }
            }
            .onGloballyPositioned {
                rootTop = it.positionInRoot().y
            }
    ) {
        val rootH = constraints.maxHeight.toFloat()
        val fsHasCard = cardEnabled && hasTarget && fsCardTopPx > 0f
        // Плавная геометрия развёрнутого глобуса: при появлении/исчезновении карточки и подсказок
        // верхняя и нижняя границы едут анимированно; значения читаются прямо в draw-фазе Canvas.
        val fsTopAnim = animateFloatAsState(
            targetValue = if (fsSearchBottomPx > 0f) fsSearchBottomPx + 10f * u else rootH * 0.16f,
            animationSpec = tween(300, easing = FastOutSlowInEasing),
            label = "fsTop"
        )
        val fsBottomAnim = animateFloatAsState(
            targetValue = if (fsHasCard) fsCardTopPx - 12f * u else rootH - 24f * u,
            animationSpec = tween(300, easing = FastOutSlowInEasing),
            label = "fsBottom"
        )
        // Палец двигает глобус: всё прячется и потом возвращается свёрнутым.
        val onGlobeMove = {
            if (!globeMoving) {
                globeMoving = true
                colHidden = true
                searchExpanded = false
                countryPick = null
                cardHidden = true
                focus.clearFocus()
                keyboard?.hide()
            }
            zoomHandsMs = System.currentTimeMillis()
            lastActMs = zoomHandsMs
        }
        val canvasMod = if (fullscreen) {
            Modifier
                .fillMaxSize()
                .pointerInput(earth) {
                    detectGlobeGestures(
                        onStart = { earthMoved = true; earth.beginDrag() },
                        onDrag = { d -> onGlobeMove(); earth.dragBy(d.x, d.y) },
                        onZoom = { z ->
                            onGlobeMove()
                            earthMoved = true
                            earth.zoomBy(z) },
                        onRotate = { r -> onGlobeMove(); earth.rotateBy(r) },
                        onEnd = {
                            if (globeMoving) {
                                globeMoving = false
                                zoomHandsMs = System.currentTimeMillis()
                                lastActMs = zoomHandsMs
                            }
                            earth.endDrag()
                        },
                        onDoubleTap = { earth.toggleZoom() },
                        onTap = { pos -> tapHandler.value(pos) }
                    )
                }
        } else {
            Modifier.fillMaxSize()
        }
        Canvas(canvasMod) {
            @Suppress("UNUSED_VARIABLE")
            val tick = frame.longValue
            val w = size.width
            val h = size.height
            val f = fs.value
            val cx = w * 0.5f

            // Главный экран: глобус центрируется между шапкой и нижней карточкой с гарантированным зазором.
            val topLimit = if (topRowBottomPx > 0f) topRowBottomPx + 12f * u else h * 0.12f
            val bottomLimit = if (bottomCardTopPx > 0f) bottomCardTopPx - 18f * u else h * 0.80f
            val availH = (bottomLimit - topLimit).coerceAtLeast(h * 0.18f)
            val mainRad = minOf(w * 0.42f, availH * 0.47f)
            val mainCy = (topLimit + bottomLimit) * 0.5f

            // Развёрнутый режим: глобус вписывается между строкой поиска и нижней карточкой (если она есть).
            // Границы уже сглажены animateFloatAsState и читаются здесь, в draw-фазе, без рекомпозиции.
            val fsTop = fsTopAnim.value
            val fsBottom = fsBottomAnim.value
            val fsAvailH = (fsBottom - fsTop).coerceAtLeast(h * 0.18f)
            val fullRad = minOf(w * 0.49f, fsAvailH * 0.47f)
            val fullCy = (fsTop + fsBottom) * 0.5f

            val rad = lerpF(mainRad, fullRad, f)
            val cy = lerpF(mainCy, fullCy, f)
            globeCenter[0] = cx
            globeCenter[1] = cy

            // Дешёвый ореол вокруг планеты: три полупрозрачных круга, без Brush и без аллокаций.
            drawCircle(Color(0x0E38E8FF), radius = rad * 1.18f, center = Offset(cx, cy))
            drawCircle(Color(0x1238E8FF), radius = rad * 1.09f, center = Offset(cx, cy))
            drawCircle(Color(0x1A38E8FF), radius = rad * 1.035f, center = Offset(cx, cy))

            earth.drawGlobe(this, cx, cy, rad, 0f, 0f, 0f, 1f, u, 1f)

            // Главный экран: мигающая (плавно «дышащая») точка «моя позиция». Положение даёт сам глобус
            // (earth.project учитывает его реальный вид), на обратной стороне шара точка скрыта.
            if (f < 0.999f) {
                earth.project(myVec[0], myVec[1], myVec[2], cx, cy, projBuf)
                val depth = projBuf[2]
                if (depth > 0.03f) {
                    val al = (1f - f) * ((depth - 0.03f) / 0.22f).coerceIn(0f, 1f)
                    val secs = (tick % 60_000_000_000L) / 1_000_000_000.0
                    val ph = (0.5 + 0.5 * sin(2.0 * PI * secs / MY_DOT_PERIOD_SEC)).toFloat()
                    val c = Offset(projBuf[0], projBuf[1])
                    drawCircle(NeonGreen.copy(alpha = 0.10f * al), radius = (9f + 13f * ph) * u, center = c)
                    drawCircle(NeonGreen.copy(alpha = 0.22f * al), radius = (5.5f + 5f * ph) * u, center = c)
                    drawCircle(NeonGreen.copy(alpha = (0.70f + 0.30f * ph) * al), radius = 3.2f * u, center = c)
                    drawCircle(Color.White.copy(alpha = 0.85f * al), radius = 1.3f * u, center = c)
                }
            }
            if (f > 0.001f) {
                labelLayer?.let { layer ->
                    var an = 0
                    earth.project(myVec[0], myVec[1], myVec[2], cx, cy, projBuf)
                    if (projBuf[2] > 0f) {
                        avoidBuf[0] = projBuf[0]
                        avoidBuf[1] = projBuf[1]
                        an = 1
                    }
                    val sl = selected?.let { p ->
                        PlanetSelLabel(if (p.isCountry || p.countryName.isNullOrBlank()) p.ru else "${p.ru} (${p.countryName})", p.lat, p.lon)
                    }
                    layer.draw(this, earth, cx, cy, u, f, sl, avoidBuf, an, countriesOn, countriesOnly = true)
                }
                if (countriesOn) borders?.drawAll(this, earth, cx, cy, u)
                activeLayer?.let { geoPainter.draw(this, earth, cx, cy, u, it) }
                val country = countryPick ?: selected?.takeIf { it.isCountry }
                if (country != null) borders?.draw(this, earth, cx, cy, u, country.lat, country.lon)
                if (orthodromeEnabled && targetLat != null && targetLon != null) {
                    earth.drawOrthodrome(
                        this, cx, cy, rad, myLat, myLon, targetLat, targetLon, u,
                        progress = orthoDraw.value,
                        highlight = 0.55f + 0.45f * sin(2.0 * PI * ((tick % 60_000_000_000L) / 1_000_000_000.0) / 2.4).toFloat()
                    )
                }
                earth.drawMarker(this, cx, cy, rad, 1f, u)
                earth.drawPin(this, cx, cy, rad, 1f, u)
            }
        }

        AnimatedVisibility(
            visible = !fullscreen,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(120))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(16.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .onGloballyPositioned { topRowBottomPx = it.boundsInRoot().bottom - rootTop },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Neon3DButton(
                        color = Cyan,
                        onClick = {
                            AudioEngine.back()
                            onBack()
                        },
                        cornerRadius = 12.dp
                    ) {
                        Text(
                            text = "назад",
                            style = BtnTextStyle,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    ClockBlock(
                        timeStr = myTime,
                        dateStr = myDate,
                        horizontalAlignment = Alignment.End,
                        timeSize = 22.sp,
                        dateSize = 12.sp
                    )
                }
                Spacer(Modifier.weight(1f))
                MainInfoBlock(
                    myLat = myLat,
                    myLon = myLon,
                    placeLabel = if (fixFailed) "${capital.name}, ${capital.country} · примерно" else placeLabel,
                    approxJoke = failJoke,
                    approxReason = failReason,
                    onExpand = {
                        AudioEngine.planetBreath()
                        fullscreen = true
                    },
                    modifier = Modifier.onGloballyPositioned {
                        bottomCardTopPx = it.boundsInRoot().top - rootTop
                    }
                )
            }
        }
        AnimatedVisibility(
            visible = fullscreen,
            enter = fadeIn(tween(220, delayMillis = 100)),
            exit = fadeOut(tween(120))
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp)
                    .padding(top = 10.dp, bottom = 12.dp)
            ) {
                val listMaxHeight = (maxHeight - 310.dp).coerceIn(140.dp, 340.dp)
                Column(Modifier.fillMaxSize()) {
                    FullTopBar(
                        hideMy = colHidden,
                        myTime = myTime,
                        myDate = myDate,
                        onBack = { goBack() },
                        onMyPoint = {
                            AudioEngine.click()
                            clearSelection()
                            earth.recenter()
                        }
                    )
                    Spacer(Modifier.height(10.dp))

                    if (!colHidden) {
                    val showSearchField = searchExpanded
                    if (showSearchField) {
                    val searchShape = RoundedCornerShape(12.dp)
                    val focusGlow = searchFocusState.value
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(searchShape)
                            .background(Color(0xD90A0F1A))
                            .border(1.dp, Cyan.copy(alpha = 0.6f + 0.4f * focusGlow), searchShape)
                            .padding(start = 14.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                            if (query.isEmpty()) {
                                Text(
                                    text = "город, страна или 51.50, -0.12",
                                    style = UiText.copy(color = Color.White.copy(alpha = 0.42f), fontSize = 14.sp),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            } else if (inlineGhost != null) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = query,
                                        style = UiText.copy(color = Color.Transparent, fontSize = 14.sp),
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                    if (inlineGhost.first.isNotEmpty()) {
                                        Text(
                                            text = inlineGhost.first,
                                            style = UiText.copy(color = Color.White.copy(alpha = 0.38f), fontSize = 14.sp),
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                    val ghostHint = inlineGhost.second
                                    if (!ghostHint.isNullOrBlank()) {
                                        Text(
                                            text = " · $ghostHint",
                                            style = UiText.copy(color = Color.White.copy(alpha = 0.45f), fontSize = 13.sp),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                            BasicTextField(
                                value = query,
                                onValueChange = {
                                    query = it
                                    countryPick = null
                                    lastActMs = System.currentTimeMillis()
                                },
                                singleLine = true,
                                textStyle = UiText.copy(color = Color.White, fontSize = 14.sp),
                                cursorBrush = SolidColor(Cyan),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = { submitSearch() }),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(searchFocusReq)
                                    .onFocusChanged { searchFocused = it.isFocused }
                            )
                        }
                        if (query.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .clickable(role = Role.Button) { clearSelection() }
                                    .semantics { contentDescription = "Очистить поиск" },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "\u2715",
                                    style = UiText.copy(color = Color.White.copy(alpha = 0.7f), fontSize = 15.sp)
                                )
                            }
                        }
                    }

                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            Neon3DButton(
                                color = Cyan,
                                onClick = {
                                    AudioEngine.click()
                                    searchExpanded = true
                                    wantSearchFocus = true
                                },
                                depth = 4.dp,
                                cornerRadius = 12.dp,
                                horizontalPadding = 12.dp,
                                verticalPadding = 7.dp
                            ) {
                                Text(
                                    text = "поиск",
                                    style = UiText.copy(color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold),
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                            .onGloballyPositioned { fsSearchBottomPx = it.boundsInRoot().bottom - rootTop },
                        horizontalArrangement = Arrangement.End
                    ) {
                        Neon3DButton(
                            color = Cyan,
                            onClick = {
                                AudioEngine.click()
                                settingsOpen = true
                            },
                            depth = 4.dp,
                            cornerRadius = 12.dp,
                            horizontalPadding = 12.dp,
                            verticalPadding = 7.dp
                        ) {
                            Text(
                                text = "настройки",
                                style = UiText.copy(color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }

                    }

                    val pc = parsedCoords
                    val alreadyThere = pc != null && customCoords?.let {
                        abs(it.first - pc.first) < 1e-4 && abs(it.second - pc.second) < 1e-4
                    } == true
                    if (pc != null && !alreadyThere) {
                        val cShape = RoundedCornerShape(12.dp)
                        Row(
                            modifier = Modifier
                                .padding(top = 8.dp)
                                .fillMaxWidth()
                                .clip(cShape)
                                .background(PanelGradient)
                                .border(1.dp, NeonGreen.copy(alpha = 0.6f), cShape)
                                .clickable {
                                    chooseCoords(pc)
                                }
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "перейти к точке: ${formatCoordsPlain(pc.first, pc.second)}",
                                style = UiDigits.copy(color = NeonGreen, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            )
                        }
                    }

                    AnimatedVisibility(
                        visible = showSuggestions && !colHidden,
                        enter = fadeIn(tween(160)) + expandVertically(tween(200), expandFrom = Alignment.Top),
                        exit = fadeOut(tween(120)) + shrinkVertically(tween(180), shrinkTowards = Alignment.Top)
                    ) {
                        val ui = if (showSuggestions) liveSuggestionsUi else (lastSuggestions.value ?: liveSuggestionsUi)
                        SuggestionsPanel(
                            countryPick = ui.countryPick,
                            countryLoading = ui.countryLoading,
                            searchLoading = ui.searchLoading,
                            visiblePlaces = ui.visiblePlaces,
                            countryCitiesEmpty = ui.countryPick != null && !ui.countryLoading && ui.visiblePlaces.isEmpty(),
                            countryError = ui.countryError,
                            maxListHeight = listMaxHeight,
                            onCloseCountry = {
                                AudioEngine.back()
                                countryPick = null
                                query = ""
                            },
                            onPickCountry = { p -> chooseCountry(p) },
                            onPick = { p -> choosePlace(p) }
                        )
                    }

                    Spacer(Modifier.weight(1f))
                    AnimatedVisibility(
                        visible = cardEnabled && hasTarget && !cardHidden && !colHidden,
                        enter = fadeIn(tween(200)) + slideInVertically(tween(260, easing = FastOutSlowInEasing)) { it / 3 },
                        exit = fadeOut(tween(140)) + slideOutVertically(tween(180)) { it / 4 },
                        modifier = Modifier.onGloballyPositioned {
                            fsCardTopPx = it.boundsInRoot().top - rootTop
                        }
                    ) {
                        val info = liveTargetInfo ?: lastTargetInfo.value
                        if (info != null) {
                            TargetCard(
                                info = info,
                                orthodromeEnabled = orthodromeEnabled,
                                showDistance = distPref,
                                onClose = { clearSelection() },
                                onHide = { AudioEngine.click(); cardHidden = true },
                                onToggleOrthodrome = { toggleOrthodrome() }
                            )
                        }
                    }
                    // «Язычок» со скрытой плашки: тап возвращает её на место.
                    AnimatedVisibility(
                        visible = cardEnabled && hasTarget && cardHidden && !colHidden,
                        enter = fadeIn(tween(200)) + slideInVertically(tween(260, easing = FastOutSlowInEasing)) { it },
                        exit = fadeOut(tween(140)) + slideOutVertically(tween(180)) { it },
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .onGloballyPositioned { fsCardTopPx = it.boundsInRoot().top - rootTop }
                    ) {
                        val tabInfo = liveTargetInfo ?: lastTargetInfo.value
                        val tabShape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp, bottomStart = 10.dp, bottomEnd = 10.dp)
                        Row(
                            modifier = Modifier
                                .clip(tabShape)
                                .background(PanelGradient)
                                .border(1.dp, PanelBorder, tabShape)
                                .clickable(role = Role.Button) {
                                    AudioEngine.click()
                                    cardHidden = false
                                    lastActMs = System.currentTimeMillis()
                                }
                                .semantics { contentDescription = "Показать карточку цели" }
                                .padding(horizontal = 18.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "\u25B2",
                                style = UiText.copy(color = Cyan, fontSize = 11.sp)
                            )
                            Text(
                                text = tabInfo?.title ?: "",
                                style = UiText.copy(color = NeonAmber, fontSize = 14.sp, fontWeight = FontWeight.Bold, shadow = neonGlow(NeonAmber)),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                val openLayer = activeLayer
                if (fullscreen && openLayer != null && !colHidden && !searchExpanded && !searchFocused) {
                    GeoListPanel(
                        layer = openLayer,
                        picked = picked?.name,
                        modifier = Modifier.align(Alignment.TopStart).statusBarsPadding().padding(start = 8.dp, top = 72.dp),
                        onPick = { showItem(it) },
                        onClose = {
                            AudioEngine.back()
                            layerId = 0
                            picked = null
                            labelPrefs.edit().putInt("layer", 0).apply()
                        }
                    )
                }

                // Подсказка пустого состояния: плавно исчезает, как только появилась цель/поиск/подсказки.
                AnimatedVisibility(
                    visible = !hasTarget && query.isBlank() && !searchFocused && !showSuggestions && !colHidden,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 18.dp),
                    enter = fadeIn(tween(300)),
                    exit = fadeOut(tween(160))
                ) {
                    Text(
                        text = "найдите город или страну — покажем расстояние и ортодромию",
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp),
                        style = UiText.copy(color = Color.White.copy(alpha = 0.55f), fontSize = 13.sp),
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

/** Время (крупно) и дата (мельче) в две строки; тень вместо подложки. */
@Composable
private fun ClockBlock(
    timeStr: String,
    dateStr: String,
    horizontalAlignment: Alignment.Horizontal,
    timeSize: TextUnit,
    dateSize: TextUnit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier, horizontalAlignment = horizontalAlignment) {
        Text(
            text = timeStr,
            style = UiDigits.copy(
                color = NeonAmber,
                fontSize = timeSize,
                fontWeight = FontWeight.SemiBold,
                shadow = SoftShadow
            ),
            maxLines = 1,
            softWrap = false
        )
        Text(
            text = dateStr,
            style = UiDigits.copy(
                color = NeonAmber.copy(alpha = 0.72f),
                fontSize = dateSize,
                fontWeight = FontWeight.Medium,
                shadow = SoftShadow
            ),
            maxLines = 1,
            softWrap = false
        )
    }
}

/**
 * Нижний блок главного экрана: без рамки и подложки, чистый текст с мягкой тенью.
 * «ваши координаты» → цифры → те же координаты словами → «город, страна» (если определился).
 */
@Composable
private fun MainInfoBlock(
    myLat: Double,
    myLon: Double,
    placeLabel: String?,
    approxJoke: String?,
    approxReason: String?,
    onExpand: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        if (approxJoke != null) {
            Text(
                text = approxJoke,
                style = UiText.copy(color = Color.White.copy(alpha = 0.88f), fontSize = 13.sp, fontWeight = FontWeight.Medium, shadow = SoftShadow),
                textAlign = TextAlign.Center,
                maxLines = 3,
                modifier = Modifier.padding(horizontal = 10.dp)
            )
            Text(
                text = "причина: ${approxReason.orEmpty()}",
                style = UiText.copy(color = Color.White.copy(alpha = 0.50f), fontSize = 11.sp, shadow = SoftShadow),
                textAlign = TextAlign.Center,
                maxLines = 2,
                modifier = Modifier.padding(horizontal = 10.dp)
            )
        }
        Text(
            text = if (approxJoke != null) "примерные координаты" else "ваши координаты",
            style = UiText.copy(
                color = Color.White.copy(alpha = 0.55f),
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                shadow = SoftShadow
            ),
            maxLines = 1
        )
        Text(
            text = formatLatWords(myLat),
            style = UiText.copy(color = Cyan, fontSize = 17.sp, fontWeight = FontWeight.Bold, shadow = neonGlow(Cyan)),
            textAlign = TextAlign.Center,
            maxLines = 1
        )
        Text(
            text = formatLonWords(myLon),
            style = UiText.copy(color = NeonGreen, fontSize = 17.sp, fontWeight = FontWeight.Bold, shadow = neonGlow(NeonGreen)),
            textAlign = TextAlign.Center,
            maxLines = 1
        )
        // Строка резервируется всегда (неразрывный пробел), чтобы глобус не «подпрыгивал», когда город определится.
        Text(
            text = placeLabel ?: "\u00A0",
            style = UiText.copy(color = NeonAmber, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, shadow = neonGlow(NeonAmber)),
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(6.dp))
        Neon3DButton(
            color = Cyan,
            onClick = onExpand,
            depth = 6.dp,
            cornerRadius = 12.dp,
            horizontalPadding = 22.dp,
            verticalPadding = 10.dp
        ) {
            Text(
                text = "расширенный режим",
                style = UiText.copy(color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold),
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun FullTopBar(
    hideMy: Boolean,
    myTime: String,
    myDate: String,
    onBack: () -> Unit,
    onMyPoint: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Neon3DButton(
            color = Cyan,
            onClick = onBack,
            depth = 4.dp,
            cornerRadius = 12.dp,
            horizontalPadding = 10.dp,
            verticalPadding = 7.dp
        ) {
            Text(
                text = "\u2190 назад",
                style = UiText.copy(color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold),
                maxLines = 1,
                softWrap = false
            )
        }
        ClockBlock(
            timeStr = myTime,
            dateStr = myDate,
            horizontalAlignment = Alignment.CenterHorizontally,
            timeSize = 16.sp,
            dateSize = 11.sp,
            modifier = Modifier.weight(1f)
        )
        Neon3DButton(
            color = NeonGreen,
            onClick = { if (!hideMy) onMyPoint() },
            modifier = Modifier.graphicsLayer { alpha = if (hideMy) 0f else 1f },
            depth = 4.dp,
            cornerRadius = 12.dp,
            horizontalPadding = 10.dp,
            verticalPadding = 7.dp
        ) {
            Text(
                text = "моя точка",
                style = UiText.copy(color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold),
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun SuggestionsPanel(
    countryPick: Place?,
    countryLoading: Boolean,
    searchLoading: Boolean,
    visiblePlaces: List<Place>,
    countryCitiesEmpty: Boolean,
    countryError: Boolean,
    maxListHeight: Dp,
    onCloseCountry: () -> Unit,
    onPickCountry: (Place) -> Unit,
    onPick: (Place) -> Unit
) {
    val sShape = RoundedCornerShape(18.dp)
    val scroll = rememberScrollState()
    LaunchedEffect(countryPick) { scroll.scrollTo(0) }
    Column(
        modifier = Modifier
            .padding(top = 8.dp)
            .fillMaxWidth()
            .heightIn(max = maxListHeight)
            .clip(sShape)
            .background(PanelGradient)
            .border(1.dp, PanelBorder, sShape)
            .verticalScroll(scroll)
    ) {
        if (countryPick != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button) { onCloseCountry() }
                        .semantics { contentDescription = "Назад к поиску" },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "\u2190",
                        style = UiText.copy(color = Cyan, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    )
                }
                Text(
                    text = planetTitle(countryPick),
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 4.dp, end = 12.dp),
                    style = UiText.copy(color = Accent, fontSize = 13.sp, fontWeight = FontWeight.Bold),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(Color.White.copy(alpha = 0.08f))
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onPickCountry(countryPick) }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "вся страна",
                        style = UiText.copy(color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "расстояние до центра страны",
                        style = UiText.copy(color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = "страна",
                    style = UiText.copy(color = Accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                    modifier = Modifier.padding(start = 10.dp)
                )
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(Color.White.copy(alpha = 0.06f))
            )
        }
        when {
            countryPick != null && countryLoading -> {
                Text(
                    text = "загрузка городов…",
                    style = UiText.copy(color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp),
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                )
            }
            countryPick != null && countryCitiesEmpty -> {
                Text(
                    text = if (countryError) "нет связи с сервером. проверь интернет и открой страну ещё раз" else "города не найдены",
                    style = UiText.copy(color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp),
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                )
            }
            countryPick == null && searchLoading && visiblePlaces.isEmpty() -> {
                Text(
                    text = "поиск…",
                    style = UiText.copy(color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp),
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                )
            }
            countryPick == null && visiblePlaces.isEmpty() -> {
                Text(
                    text = "ничего не найдено",
                    style = UiText.copy(color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp),
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                )
            }
            else -> {
                for (p in capitalFirst(visiblePlaces)) {
                    val subHint = p.placeHint
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onPick(p) }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = p.title,
                                style = UiText.copy(color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (!subHint.isNullOrBlank()) {
                                Text(
                                    text = subHint,
                                    style = UiText.copy(color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Text(
                            text = if (p.isCountry) "страна" else if (isCapitalPlace(p)) "★ столица" else "город",
                            style = UiText.copy(
                                color = if (p.isCountry) Accent else Cyan,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold
                            ),
                            modifier = Modifier.padding(start = 10.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TargetCard(
    info: TargetCardInfo,
    orthodromeEnabled: Boolean,
    showDistance: Boolean,
    onClose: () -> Unit,
    onHide: () -> Unit,
    onToggleOrthodrome: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bShape = RoundedCornerShape(16.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(bShape)
            .background(PanelGradient)
            .border(1.2.dp, PanelBorder, bShape)
            .padding(start = 14.dp, end = 2.dp, top = 0.dp, bottom = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = info.title,
                modifier = Modifier.weight(1f),
                style = UiText.copy(color = NeonAmber, fontSize = 15.sp, fontWeight = FontWeight.Bold, shadow = neonGlow(NeonAmber)),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button) { onHide() }
                    .semantics { contentDescription = "Скрыть карточку цели вниз" },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "\u25BC",
                    style = UiText.copy(color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp)
                )
            }
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button) { onClose() }
                    .semantics { contentDescription = "Закрыть карточку цели" },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "\u2715",
                    style = UiText.copy(color = Color.White.copy(alpha = 0.7f), fontSize = 15.sp)
                )
            }
        }
        // Координаты: две неоновые строки словами, общая строка с цифрами убрана.
        Column(
            modifier = Modifier.padding(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            Text(
                text = formatLatWords(info.lat),
                style = UiText.copy(color = Cyan, fontSize = 13.sp, fontWeight = FontWeight.Bold, shadow = neonGlow(Cyan)),
                maxLines = 1
            )
            Text(
                text = formatLonWords(info.lon),
                style = UiText.copy(color = NeonGreen, fontSize = 13.sp, fontWeight = FontWeight.Bold, shadow = neonGlow(NeonGreen)),
                maxLines = 1
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(end = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // расстояние появляется только после «Провести ортодромию»
            if (showDistance) {
                MetricTile(
                    label = "расстояние",
                    value = info.distStr,
                    valueColor = NeonGreen,
                    valueSize = 16,
                    valueWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
            }
            MetricTile(
                label = "местное время",
                value = info.timeStr,
                valueColor = Color.White.copy(alpha = 0.95f),
                valueSize = 13,
                valueWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(end = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Spacer(Modifier.weight(1f))
            if (orthodromeEnabled) {
                // красная, компактнее и правее
                Neon3DButton(
                    color = NeonRed,
                    onClick = onToggleOrthodrome,
                    depth = 3.dp,
                    cornerRadius = 10.dp,
                    horizontalPadding = 10.dp,
                    verticalPadding = 5.dp
                ) {
                    Text(
                        text = ORTHO_ON_LABEL,
                        style = BtnTextStyle.copy(fontSize = 12.sp),
                        maxLines = 1,
                        softWrap = false
                    )
                }
            } else {
                Neon3DButton(
                    color = Cyan,
                    onClick = onToggleOrthodrome,
                    depth = 4.dp,
                    cornerRadius = 12.dp,
                    horizontalPadding = 14.dp,
                    verticalPadding = 7.dp
                ) {
                    Text(
                        text = ORTHO_OFF_LABEL,
                        style = BtnTextStyle,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}

/** Крупная плитка с показателем (расстояние/время): подпись мелкая, значение — акцентное и табличное. */
@Composable
private fun MetricTile(
    label: String,
    value: String,
    valueColor: Color,
    valueSize: Int,
    valueWeight: FontWeight,
    modifier: Modifier = Modifier
) {
    val tileShape = RoundedCornerShape(12.dp)
    Column(
        modifier = modifier
            .clip(tileShape)
            .background(TileBg)
            .border(1.dp, Color.White.copy(alpha = 0.08f), tileShape)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(1.dp)
    ) {
        Text(
            text = label,
            style = UiText.copy(color = Color.White.copy(alpha = 0.55f), fontSize = 11.sp),
            maxLines = 1
        )
        Text(
            text = value,
            style = UiDigits.copy(color = valueColor, fontSize = valueSize.sp, fontWeight = valueWeight),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun lerpF(a: Float, b: Float, t: Float): Float = a + (b - a) * t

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
        var event: androidx.compose.ui.input.pointer.PointerEvent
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
