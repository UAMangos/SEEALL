package com.invisible.app.ui.screens

import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
import com.invisible.app.compass.Place
import com.invisible.app.compass.WorldPlaces
import com.invisible.app.ui.components.Neon3DTextButton
import com.invisible.app.ui.theme.BgVoid
import com.invisible.app.ui.theme.NeonAmber
import com.invisible.app.ui.theme.NeonCyan
import com.invisible.app.ui.theme.TextSecondary
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private val Accent = NeonAmber
private val Cyan = NeonCyan
private val PanelBg = Color(0xD00B0F1A)

/** Масштаб при перелёте: город виден крупно, страна целиком. */
private const val ZOOM_CITY = 2.6f
private const val ZOOM_COUNTRY = 1.7f

/**
 * «Планета / Атлас мира»: 3D-Земля с днём и ночью в реальном времени, вращение пальцем с инерцией, щипок и двойной тап,
 * поиск городов и стран на русском и английском (в том числе в полноэкранном режиме). Выбор места плавно доворачивает
 * глобус, ставит светящийся маячок и показывает расстояние от GPS телефона, азимут, координаты и местное время.
 */
@Composable
fun PlanetAtlasScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val u = LocalDensity.current.density
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current

    // ---- глобус ----
    val earth = remember { EarthGlobe().also { it.manualEnabled = true } }
    LaunchedEffect(earth) { earth.loadTextures(context) }
    // граница дня и ночи считается только по времени UTC
    LaunchedEffect(earth) {
        while (true) {
            val s = CompassAstro.subsolar(System.currentTimeMillis())
            earth.setSun(s.latDeg, s.lonDeg)
            delay(5_000)
        }
    }
    val frame = remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        while (true) withFrameNanos { frame.longValue = it }
    }

    // ---- GPS телефона: для расстояния и азимута; координаты не подделываются, берётся проверенная точка ----
    val gps = remember { CompassGps(context) }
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
    LaunchedEffect(me?.latitude, me?.longitude) { earth.setTarget(me?.latitude, me?.longitude) }

    // ---- состояние экрана ----
    var fullscreen by remember { mutableStateOf(false) }
    val fs = remember { Animatable(0f) }
    LaunchedEffect(fullscreen) { fs.animateTo(if (fullscreen) 1f else 0f, tween(380, easing = FastOutSlowInEasing)) }
    BackHandler(enabled = fullscreen) { fullscreen = false }

    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<Place?>(null) }
    var searchFocused by remember { mutableStateOf(false) }
    val suggestions = remember(query) { WorldPlaces.search(query, 7) }
    val sel = selected
    val showSuggestions = searchFocused && query.isNotBlank() && suggestions.isNotEmpty() &&
        !(sel != null && query == sel.ru)

    fun choose(p: Place) {
        selected = p
        query = p.ru
        focus.clearFocus()
        keyboard?.hide()
        earth.flyTo(p.lat, p.lon, if (p.isCountry) ZOOM_COUNTRY else ZOOM_CITY)
    }

    fun clearSelection() {
        selected = null
        query = ""
        earth.clearMarker()
    }

    // местное время тикает раз в секунду, только пока выбрано место
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(selected) {
        if (selected == null) return@LaunchedEffect
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(1_000)
        }
    }
    val info = if (sel != null) buildInfo(sel, me, nowMs) else null

    Box(
        Modifier
            .fillMaxSize()
            .background(BgVoid)
    ) {
        Canvas(
            Modifier
                .fillMaxSize()
                .pointerInput(earth) {
                    detectGlobeGestures(
                        onStart = { earth.beginDrag() },
                        onDrag = { d -> earth.dragBy(d.x, d.y) },
                        onZoom = { z -> earth.zoomBy(z) },
                        onRotate = { r -> earth.rotateBy(r) },
                        onEnd = { earth.endDrag() },
                        onDoubleTap = { earth.toggleZoom() }
                    )
                }
        ) {
            @Suppress("UNUSED_VARIABLE")
            val tick = frame.longValue // подписка на кадр только в фазе отрисовки
            val w = size.width
            val h = size.height
            val f = fs.value
            val rad = lerpF(minOf(w * 0.40f, h * 0.27f), minOf(w * 0.47f, h * 0.40f), f)
            val cx = w / 2f
            val cy = lerpF(h * 0.40f, h * 0.50f, f)
            earth.drawGlobe(this, cx, cy, rad, 0f, 0f, 0f, 1f, u, 1f)
            earth.drawMarker(this, cx, cy, rad, 1f, u)
            earth.drawPin(this, cx, cy, rad, 1f, u)
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(16.dp)
        ) {
            AnimatedVisibility(visible = !fullscreen, enter = fadeIn(), exit = fadeOut()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Neon3DTextButton(
                        text = "Назад",
                        color = Cyan,
                        onClick = {
                            AudioEngine.click()
                            onBack()
                        }
                    )
                    Text(
                        text = "Планета",
                        style = TextStyle(color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    )
                }
            }

            // строка поиска: полупрозрачная, остаётся и в полноэкранном режиме
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val shape = RoundedCornerShape(14.dp)
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(shape)
                        .background(Color(0xAA000000))
                        .border(1.dp, Cyan.copy(alpha = 0.55f), shape)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("🔍", fontSize = 14.sp)
                    Box(Modifier.weight(1f)) {
                        if (query.isEmpty()) {
                            Text(
                                "Город или страна: Киев, Tokyo, Japan…",
                                style = TextStyle(color = Color.White.copy(alpha = 0.45f), fontSize = 14.sp),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        BasicTextField(
                            value = query,
                            onValueChange = { query = it },
                            singleLine = true,
                            textStyle = TextStyle(color = Color.White, fontSize = 15.sp),
                            cursorBrush = SolidColor(Cyan),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { suggestions.firstOrNull()?.let { choose(it) } }),
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged { searchFocused = it.isFocused }
                        )
                    }
                    if (query.isNotEmpty()) {
                        Text(
                            "✕",
                            style = TextStyle(color = Color.White.copy(alpha = 0.7f), fontSize = 16.sp),
                            modifier = Modifier
                                .clickable { clearSelection() }
                                .padding(horizontal = 4.dp)
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(shape)
                        .background(Color(0xAA000000))
                        .border(1.dp, Accent.copy(alpha = 0.7f), shape)
                        .clickable { fullscreen = !fullscreen },
                    contentAlignment = Alignment.Center
                ) {
                    Text(if (fullscreen) "⤡" else "⤢", style = TextStyle(color = Accent, fontSize = 20.sp))
                }
            }

            // подсказки по мере ввода
            if (showSuggestions) {
                val shape = RoundedCornerShape(12.dp)
                Column(
                    modifier = Modifier
                        .padding(top = 6.dp)
                        .fillMaxWidth()
                        .clip(shape)
                        .background(PanelBg)
                        .border(1.dp, Cyan.copy(alpha = 0.35f), shape)
                ) {
                    for (p in suggestions) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { choose(p) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                p.title,
                                modifier = Modifier.weight(1f),
                                style = TextStyle(color = Color.White, fontSize = 14.sp),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                if (p.isCountry) "страна" else "город",
                                style = TextStyle(color = if (p.isCountry) Accent else Cyan, fontSize = 11.sp)
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.weight(1f))

            // «К моей точке» и подсказка по управлению
            if (me != null) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    val shape = RoundedCornerShape(10.dp)
                    Text(
                        text = "К моей точке",
                        maxLines = 1,
                        style = TextStyle(color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium),
                        modifier = Modifier
                            .padding(bottom = 8.dp)
                            .clip(shape)
                            .background(Cyan.copy(alpha = 0.14f))
                            .border(1.2.dp, Cyan.copy(alpha = 0.7f), shape)
                            .clickable {
                                clearSelection()
                                earth.recenter()
                            }
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }
            if (sel != null && info != null) {
                AtlasInfoCard(sel, info, compact = fullscreen, onClose = { clearSelection() })
            } else if (!fullscreen) {
                Text(
                    text = "Крутите глобус пальцем · щипок — масштаб · двойной тап — приблизить",
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center,
                    style = TextStyle(color = TextSecondary, fontSize = 12.sp)
                )
            }
        }
    }
}

/** Что показываем про выбранное место. */
private class AtlasInfo(val distance: String, val bearing: String, val coords: String, val time: String)

private fun buildInfo(p: Place, me: CompassLocation?, nowMs: Long): AtlasInfo {
    val clock = WorldPlaces.clock(p, nowMs)
    val dist: String
    val brg: String
    if (me != null) {
        val km = WorldPlaces.distanceKm(me.latitude, me.longitude, p.lat, p.lon)
        val b = WorldPlaces.bearingDeg(me.latitude, me.longitude, p.lat, p.lon)
        dist = (if (p.isCountry) "≈ " else "") +
            if (km < 1.0) "вы здесь" else String.format(Locale.forLanguageTag("ru-RU"), "%,d км", km.roundToInt())
        brg = WorldPlaces.directionName(b) + " " + (b.roundToInt() % 360) + "°"
    } else {
        dist = "нет GPS"
        brg = "нет GPS"
    }
    return AtlasInfo(
        distance = dist,
        bearing = brg,
        coords = WorldPlaces.formatCoords(p.lat, p.lon),
        time = clock.time + " · " + clock.date + " · " + clock.utc
    )
}

@Composable
private fun AtlasInfoCard(place: Place, info: AtlasInfo, compact: Boolean, onClose: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(PanelBg)
            .border(1.dp, Cyan.copy(alpha = 0.5f), shape)
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                place.title,
                modifier = Modifier.weight(1f),
                style = TextStyle(color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                if (place.isCountry) "страна" else "город",
                style = TextStyle(color = if (place.isCountry) Accent else Cyan, fontSize = 11.sp),
                modifier = Modifier.padding(horizontal = 8.dp)
            )
            Text(
                "✕",
                style = TextStyle(color = Color.White.copy(alpha = 0.7f), fontSize = 16.sp),
                modifier = Modifier
                    .clickable(onClick = onClose)
                    .padding(4.dp)
            )
        }
        if (compact) {
            Text(
                text = info.distance + " · " + info.bearing + " · " + info.time.substringBefore(" · "),
                modifier = Modifier.padding(top = 4.dp),
                style = TextStyle(color = Cyan, fontSize = 13.sp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        } else {
            Spacer(Modifier.height(8.dp))
            InfoRow(if (place.isCountry) "Расстояние до центра" else "Расстояние", info.distance)
            InfoRow("Азимут", info.bearing)
            InfoRow("Координаты", info.coords)
            InfoRow("Местное время", info.time)
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = TextStyle(color = TextSecondary, fontSize = 12.sp))
        Text(
            value,
            modifier = Modifier.padding(start = 12.dp),
            style = TextStyle(color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun lerpF(a: Float, b: Float, t: Float): Float = a + (b - a) * t

/**
 * Жесты глобуса: перетаскивание одним пальцем, щипок и поворот двумя, двойной тап.
 * (Тот же разбор жестов, что был у развёрнутого глобуса в Compass.)
 */
private suspend fun PointerInputScope.detectGlobeGestures(
    onStart: () -> Unit,
    onDrag: (Offset) -> Unit,
    onZoom: (Float) -> Unit,
    onRotate: (Float) -> Unit,
    onEnd: () -> Unit,
    onDoubleTap: () -> Unit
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
        do {
            val event = awaitPointerEvent()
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
                        abs(rotAcc * 0.017453292f) * centroidSize > slop) pastSlop = true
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
                lastTapUp = lastUp
                lastTapPos = down.position
            }
        }
    }
}
