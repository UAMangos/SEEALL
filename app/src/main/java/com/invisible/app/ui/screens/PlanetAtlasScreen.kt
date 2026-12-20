package com.invisible.app.ui.screens

import android.Manifest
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
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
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
import com.invisible.app.ui.components.Neon3DButton
import com.invisible.app.ui.theme.BgVoid
import com.invisible.app.ui.theme.NeonAmber
import com.invisible.app.ui.theme.NeonCyan
import com.invisible.app.ui.theme.NeonGreen
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.asin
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

private val MONTHS_SHORT = arrayOf("янв", "фев", "мар", "апр", "мая", "июн", "июл", "авг", "сен", "окт", "ноя", "дек")
private const val EARTH_KM = 6371.0088
private const val ORTHO_OFF_LABEL = "Провести ортодромию"
private const val ORTHO_ON_LABEL = "Отключить"

/** Единый шрифт экрана: без Monospace и без раздутого межбуквенного интервала. */
private val UiText = TextStyle(fontFamily = FontFamily.SansSerif, letterSpacing = 0.sp)
/** То же, но с табличными цифрами — часы и координаты не «прыгают» при обновлении. */
private val UiDigits = UiText.copy(fontFeatureSettings = "tnum")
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
    val visiblePlaces: List<Place>
)

/** Несостояние-держатель последнего значения: нужно, чтобы карточка/панель успели анимированно уйти. */
private class LastValue<T> {
    var value: T? = null
}

/** «50.450° с. ш., 30.523° в. д.» */
private fun formatCoords(lat: Double, lon: Double): String =
    String.format(
        Locale.US,
        "%.3f\u00B0 %s, %.3f\u00B0 %s",
        abs(lat), if (lat >= 0) "с. ш." else "ю. ш.",
        abs(lon), if (lon >= 0) "в. д." else "з. д."
    )

/** Расстояние по большому кругу, км (гаверсинус). */
private fun distanceKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val p1 = Math.toRadians(lat1)
    val p2 = Math.toRadians(lat2)
    val dp = p2 - p1
    val dl = Math.toRadians(lon2 - lon1)
    val a = sin(dp / 2) * sin(dp / 2) + cos(p1) * cos(p2) * sin(dl / 2) * sin(dl / 2)
    return 2 * EARTH_KM * asin(sqrt(a.coerceIn(0.0, 1.0)))
}

private const val ZOOM_город = 2.6f
private const val ZOOM_страна = 1.7f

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

    val earth = remember { EarthGlobe().also { it.manualEnabled = false } }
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

    val me: CompassLocation? = gps.location
    val myLat = me?.latitude ?: 50.4501
    val myLon = me?.longitude ?: 30.5234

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
    var searchLoading by remember { mutableStateOf(false) }

    val targetLat = selected?.lat ?: customCoords?.first
    val targetLon = selected?.lon ?: customCoords?.second

    val frame = remember { mutableLongStateOf(0L) }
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
                    spinLon = ((spinLon + 12f * dt + 540f) % 360f) - 180f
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
            orthoDraw.animateTo(1f, tween(600, easing = FastOutSlowInEasing))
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
        if (countryPick == null && searchFocused && query.trim().length > 2 && parsedCoords == null && !partialCoord) {
            delay(450)
            searchLoading = true
            try {
                val found = repo.search(query)
                searchResults.value = found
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
        if (cp == null) {
            countryCities = emptyList()
            countryLoading = false
        } else {
            countryCities = emptyList()
            countryLoading = true
            val code = cp.countryCode
            countryCities = if (code.isNullOrBlank()) emptyList() else repo.citiesInCountry(code)
            countryLoading = false
        }
    }

    fun goBack() {
        AudioEngine.back()
        if (countryPick != null) {
            countryPick = null
            query = ""
        } else {
            fullscreen = false
            countryPick = null
            query = ""
            focus.clearFocus()
            keyboard?.hide()
        }
    }

    fun clearSelection() {
        selected = null
        customCoords = null
        countryPick = null
        countryCities = emptyList()
        orthodromeEnabled = false
        orthodromeHighlighted = false
        query = ""
        earth.clearMarker()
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
        AudioEngine.planetSelect()
        if (!AudioEngine.isMusicPlaying()) AudioEngine.planetWhoosh()
        countryPick = null
        selected = p
        customCoords = null
        orthodromeHighlighted = false
        query = p.ru
        focus.clearFocus()
        keyboard?.hide()
        earth.flyTo(p.lat, p.lon, ZOOM_город)
    }

    fun chooseCountry(p: Place) {
        AudioEngine.planetSelect()
        if (!AudioEngine.isMusicPlaying()) AudioEngine.planetWhoosh()
        countryPick = null
        selected = p
        customCoords = null
        orthodromeHighlighted = false
        query = p.ru
        focus.clearFocus()
        keyboard?.hide()
        earth.flyTo(p.lat, p.lon, ZOOM_страна)
    }

    fun chooseCoords(coords: Pair<Double, Double>) {
        AudioEngine.planetSelect()
        if (!AudioEngine.isMusicPlaying()) AudioEngine.planetWhoosh()
        countryPick = null
        customCoords = coords
        selected = null
        orthodromeHighlighted = false
        query = formatCoords(coords.first, coords.second)
        focus.clearFocus()
        keyboard?.hide()
        earth.flyTo(coords.first, coords.second, ZOOM_город)
    }

    fun submitSearch() {
        val c = parseCoordinates(query)
        if (c != null) {
            chooseCoords(c)
            return
        }
        suggestions.firstOrNull()?.let { choosePlace(it) }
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
            AudioEngine.planetOrthoOn()
        }
    }

    BackHandler(enabled = fullscreen) { goBack() }

    val inlineGrayHint = remember(query, suggestions, partialCoord, countryPick) {
        if (partialCoord) {
            "долгота, напр. -0.1278"
        } else if (countryPick != null) {
            null
        } else {
            val first = suggestions.firstOrNull()
            when {
                first == null -> null
                first.isCountry -> "страна"
                else -> first.countryName
            }
        }
    }
    val sel = selected
    val visiblePlaces = if (countryPick != null) countryCities else suggestions
    val searchSettled = resultsQuery == query
    val showSuggestions = fullscreen && (
        countryPick != null ||
            (searchFocused && query.trim().length > 2 && parsedCoords == null && !partialCoord &&
                !(sel != null && query == sel.ru))
        )

    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(1_000)
        }
    }
    val myDateTime = remember(nowMs) {
        DateTimeFormatter.ofPattern("HH:mm:ss · dd.MM.yyyy")
            .withZone(ZoneId.systemDefault())
            .format(Instant.ofEpochMilli(nowMs))
    }
    val hasTarget = targetLat != null && targetLon != null

    // Тап по линии ортодромии переключает подсветку (тусклая <-> яркая), с хаптикой и тихим «тингом».
    val tapHandler = rememberUpdatedState(newValue = { pos: Offset ->
        if (orthodromeEnabled && targetLat != null && targetLon != null &&
            earth.hitOrthodrome(pos.x, pos.y, 22f * u, myLat, myLon, targetLat, targetLon)
        ) {
            orthodromeHighlighted = !orthodromeHighlighted
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            AudioEngine.planetLineTap()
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
        TargetCardInfo(sel?.title ?: "Координаты", targetLat, targetLon, timeStr, distStr)
    } else null
    val liveSuggestionsUi = SuggestionsUi(countryPick, countryLoading, searchLoading || !searchSettled, visiblePlaces)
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
            .onGloballyPositioned {
                rootTop = it.positionInRoot().y
            }
    ) {
        val rootH = constraints.maxHeight.toFloat()
        val fsHasCard = hasTarget && fsCardTopPx > 0f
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
        val canvasMod = if (fullscreen) {
            Modifier
                .fillMaxSize()
                .pointerInput(earth) {
                    detectGlobeGestures(
                        onStart = { earth.beginDrag() },
                        onDrag = { d -> earth.dragBy(d.x, d.y) },
                        onZoom = { z -> earth.zoomBy(z) },
                        onRotate = { r -> earth.rotateBy(r) },
                        onEnd = { earth.endDrag() },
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
            val fullRad = minOf(w * 0.45f, fsAvailH * 0.47f)
            val fullCy = (fsTop + fsBottom) * 0.5f

            val rad = lerpF(mainRad, fullRad, f)
            val cy = lerpF(mainCy, fullCy, f)

            // Дешёвый ореол вокруг планеты: три полупрозрачных круга, без Brush и без аллокаций.
            drawCircle(Color(0x0E38E8FF), radius = rad * 1.18f, center = Offset(cx, cy))
            drawCircle(Color(0x1238E8FF), radius = rad * 1.09f, center = Offset(cx, cy))
            drawCircle(Color(0x1A38E8FF), radius = rad * 1.035f, center = Offset(cx, cy))

            earth.drawGlobe(this, cx, cy, rad, 0f, 0f, 0f, 1f, u, 1f)
            if (f > 0.001f) {
                if (orthodromeEnabled && targetLat != null && targetLon != null) {
                    earth.drawOrthodrome(
                        this, cx, cy, rad, myLat, myLon, targetLat, targetLon, u,
                        progress = orthoDraw.value,
                        highlight = highlightState.value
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
                            text = "Назад",
                            style = BtnTextStyle,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                MainScreenCard(
                    myLat = myLat,
                    myLon = myLon,
                    myDateTime = myDateTime,
                    onExpand = {
                        AudioEngine.click()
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
                        myDateTime = myDateTime,
                        onBack = { goBack() },
                        onMyPoint = {
                            AudioEngine.click()
                            clearSelection()
                            earth.recenter()
                        }
                    )
                    Spacer(Modifier.height(10.dp))

                    val searchShape = RoundedCornerShape(12.dp)
                    val focusGlow = searchFocusState.value
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(searchShape)
                            .background(Color(0xD90A0F1A))
                            .border(1.dp, Cyan.copy(alpha = 0.6f + 0.4f * focusGlow), searchShape)
                            .onGloballyPositioned { fsSearchBottomPx = it.boundsInRoot().bottom - rootTop }
                            .padding(start = 14.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                            if (query.isEmpty()) {
                                Text(
                                    text = "Город, страна или 51.50, -0.12",
                                    style = UiText.copy(color = Color.White.copy(alpha = 0.42f), fontSize = 14.sp),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            } else if (inlineGrayHint != null) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = query,
                                        style = UiText.copy(color = Color.Transparent, fontSize = 14.sp),
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                    Text(
                                        text = " · $inlineGrayHint",
                                        style = UiText.copy(color = Color.White.copy(alpha = 0.45f), fontSize = 13.sp),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            BasicTextField(
                                value = query,
                                onValueChange = {
                                    query = it
                                    countryPick = null
                                },
                                singleLine = true,
                                textStyle = UiText.copy(color = Color.White, fontSize = 14.sp),
                                cursorBrush = SolidColor(Cyan),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = { submitSearch() }),
                                modifier = Modifier
                                    .fillMaxWidth()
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

                    if (parsedCoords != null && customCoords != parsedCoords) {
                        val cShape = RoundedCornerShape(12.dp)
                        Row(
                            modifier = Modifier
                                .padding(top = 8.dp)
                                .fillMaxWidth()
                                .clip(cShape)
                                .background(PanelGradient)
                                .border(1.dp, NeonGreen.copy(alpha = 0.6f), cShape)
                                .clickable {
                                    chooseCoords(parsedCoords)
                                }
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Перейти к точке: ${formatCoords(parsedCoords.first, parsedCoords.second)}",
                                style = UiDigits.copy(color = NeonGreen, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            )
                        }
                    }

                    AnimatedVisibility(
                        visible = showSuggestions,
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
                        visible = hasTarget,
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
                                orthodromeHighlighted = orthodromeHighlighted,
                                onClose = { clearSelection() },
                                onToggleOrthodrome = { toggleOrthodrome() }
                            )
                        }
                    }
                }

                // Подсказка пустого состояния: плавно исчезает, как только появилась цель/поиск/подсказки.
                AnimatedVisibility(
                    visible = !hasTarget && query.isBlank() && !searchFocused && !showSuggestions,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 18.dp),
                    enter = fadeIn(tween(300)),
                    exit = fadeOut(tween(160))
                ) {
                    Text(
                        text = "Найдите город или страну — покажем расстояние и ортодромию",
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

@Composable
private fun MainScreenCard(
    myLat: Double,
    myLon: Double,
    myDateTime: String,
    onExpand: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cardShape = RoundedCornerShape(18.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xD9101829), Color(0xE6090D16))
                )
            )
            .border(
                width = 1.2.dp,
                brush = Brush.horizontalGradient(
                    listOf(Cyan.copy(alpha = 0.65f), NeonAmber.copy(alpha = 0.55f), NeonGreen.copy(alpha = 0.65f))
                ),
                shape = cardShape
            )
            .padding(horizontal = 18.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = formatCoords(myLat, myLon),
            style = UiDigits.copy(
                color = Cyan,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            ),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = myDateTime,
            style = UiDigits.copy(
                color = NeonAmber,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold
            ),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(4.dp))
        Neon3DButton(
            color = Cyan,
            onClick = onExpand,
            depth = 6.dp,
            cornerRadius = 12.dp,
            horizontalPadding = 22.dp,
            verticalPadding = 10.dp
        ) {
            Text(
                text = "Расширенный режим",
                style = UiText.copy(color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold),
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun FullTopBar(
    myDateTime: String,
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
                text = "\u2190 Назад",
                style = UiText.copy(color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold),
                maxLines = 1,
                softWrap = false
            )
        }
        Text(
            text = myDateTime,
            modifier = Modifier.weight(1f),
            style = UiDigits.copy(
                color = NeonAmber,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            ),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
        Neon3DButton(
            color = NeonGreen,
            onClick = onMyPoint,
            depth = 4.dp,
            cornerRadius = 12.dp,
            horizontalPadding = 10.dp,
            verticalPadding = 7.dp
        ) {
            Text(
                text = "Моя точка",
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
                    text = "Города: ${countryPick.ru}",
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 4.dp, end = 12.dp),
                    style = UiText.copy(color = Accent, fontSize = 13.sp, fontWeight = FontWeight.Bold),
                    maxLines = 1,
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
                        text = "Вся страна",
                        style = UiText.copy(color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Расстояние до центра страны",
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
                    text = "Загрузка городов…",
                    style = UiText.copy(color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp),
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                )
            }
            countryPick != null && countryCitiesEmpty -> {
                Text(
                    text = "Города не найдены",
                    style = UiText.copy(color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp),
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                )
            }
            countryPick == null && searchLoading -> {
                Text(
                    text = "Поиск…",
                    style = UiText.copy(color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp),
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                )
            }
            countryPick == null && visiblePlaces.isEmpty() -> {
                Text(
                    text = "Ничего не найдено",
                    style = UiText.copy(color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp),
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                )
            }
            else -> {
                for (p in visiblePlaces) {
                    val subHint = if (p.isCountry) null else p.countryName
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
                            text = if (p.isCountry) "страна" else "город",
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
    orthodromeHighlighted: Boolean,
    onClose: () -> Unit,
    onToggleOrthodrome: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bShape = RoundedCornerShape(18.dp)
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val layoutDir = LocalLayoutDirection.current
    val u = density.density
    // Стабильная ширина кнопки: считаем по самой длинной подписи, чтобы при переключении ничего не дёргалось.
    val buttonW = remember(measurer, density, layoutDir) {
        val w1 = measurer.measure(ORTHO_OFF_LABEL, BtnTextStyle, density = density, layoutDirection = layoutDir).size.width
        val w2 = measurer.measure(ORTHO_ON_LABEL, BtnTextStyle, density = density, layoutDirection = layoutDir).size.width
        (maxOf(w1, w2) / u + 28f + 2f).dp
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(bShape)
            .background(PanelGradient)
            .border(1.2.dp, PanelBorder, bShape)
            .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = info.title,
                modifier = Modifier.weight(1f),
                style = UiText.copy(color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Box(
                modifier = Modifier
                    .size(48.dp)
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
        Text(
            text = "Координаты: ${formatCoords(info.lat, info.lon)}",
            modifier = Modifier.padding(end = 12.dp),
            style = UiDigits.copy(color = Cyan, fontSize = 13.sp, fontWeight = FontWeight.Medium),
            maxLines = 2
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(end = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            MetricTile(
                label = "Расстояние",
                value = info.distStr,
                valueColor = NeonGreen,
                valueSize = 18,
                valueWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            MetricTile(
                label = "Местное время",
                value = info.timeStr,
                valueColor = Color.White.copy(alpha = 0.95f),
                valueSize = 14,
                valueWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(Modifier.height(1.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(end = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (orthodromeEnabled) {
                Text(
                    text = if (orthodromeHighlighted) "Линия подсвечена" else "Коснитесь линии, чтобы подсветить",
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 10.dp),
                    style = UiText.copy(color = Color.White.copy(alpha = 0.55f), fontSize = 11.sp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            } else {
                Spacer(Modifier.weight(1f))
            }
            Neon3DButton(
                color = if (orthodromeEnabled) NeonGreen else Cyan,
                onClick = onToggleOrthodrome,
                modifier = Modifier.width(buttonW),
                depth = 4.dp,
                cornerRadius = 12.dp,
                horizontalPadding = 14.dp,
                verticalPadding = 8.dp
            ) {
                Text(
                    text = if (orthodromeEnabled) ORTHO_ON_LABEL else ORTHO_OFF_LABEL,
                    style = BtnTextStyle,
                    maxLines = 1,
                    softWrap = false
                )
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
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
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
