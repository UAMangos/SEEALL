package com.invisible.app.ui.screens

import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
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
import com.invisible.app.ui.components.Neon3DButton
import com.invisible.app.ui.components.Neon3DTextButton
import com.invisible.app.ui.theme.BgVoid
import com.invisible.app.ui.theme.NeonAmber
import com.invisible.app.ui.theme.NeonCyan
import com.invisible.app.ui.theme.NeonGreen
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.delay

private val Accent = NeonAmber
private val Cyan = NeonCyan
private val PanelBg = Color(0xD80B0F1A)

private const val ZOOM_CITY = 2.6f
private const val ZOOM_COUNTRY = 1.7f

private val CAPITAL_HINTS = mapOf(
    "украина" to "Киев",
    "ukraine" to "Kyiv",
    "великобритания" to "Лондон",
    "англия" to "Лондон",
    "uk" to "London",
    "united kingdom" to "London",
    "england" to "London",
    "германия" to "Берлин",
    "germany" to "Berlin",
    "франция" to "Париж",
    "france" to "Paris",
    "польша" to "Варшава",
    "poland" to "Warsaw",
    "италия" to "Рим",
    "italy" to "Rome",
    "испания" to "Мадрид",
    "spain" to "Madrid",
    "сша" to "Вашингтон",
    "usa" to "Washington",
    "united states" to "Washington",
    "япония" to "Токио",
    "japan" to "Tokyo",
    "канада" to "Оттава",
    "canada" to "Ottawa",
    "бразилия" to "Бразилиа",
    "brazil" to "Brasilia",
    "турция" to "Анкара",
    "turkey" to "Ankara"
)

private fun capitalHintFor(query: String): String? {
    val q = query.trim().lowercase(Locale.ROOT)
    if (q.length < 3) return null
    CAPITAL_HINTS[q]?.let { return it }
    return CAPITAL_HINTS.entries.firstOrNull { (k, _) -> k.startsWith(q) && q.length >= 4 }?.value
}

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
val u = LocalDensity.current.density
val focus = LocalFocusManager.current
val keyboard = LocalSoftwareKeyboardController.current
val earth = remember { EarthGlobe().also { it.manualEnabled = false } }
LaunchedEffect(earth) { earth.loadTextures(context) }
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
val myLat = me?.latitude ?: 50.4501
val myLon = me?.longitude ?: 30.5234
var fullscreen by remember { mutableStateOf(false) }
var query by remember { mutableStateOf("") }
var selected by remember { mutableStateOf<Place?>(null) }
var customCoords by remember { mutableStateOf<Pair<Double, Double>?>(null) }
var orthodromeEnabled by remember { mutableStateOf(false) }
var searchFocused by remember { mutableStateOf(false) }
// Отслеживаем текущую ориентацию камеры, чтобы дуга ортодромии идеально повторяла вращение и зум глобуса
var camLat by remember { mutableStateOf(myLat) }
var camLon by remember { mutableStateOf(myLon) }
var camZoom by remember { mutableStateOf(1f) }
LaunchedEffect(me?.latitude, me?.longitude, fullscreen) {
earth.setTarget(myLat, myLon)
earth.manualEnabled = fullscreen
if (!fullscreen) {
earth.recenter()
camLat = myLat
camLon = myLon
camZoom = 1f
}
}
val fs = remember { Animatable(0f) }
LaunchedEffect(fullscreen) { fs.animateTo(if (fullscreen) 1f else 0f, tween(360, easing = FastOutSlowInEasing)) }
BackHandler(enabled = fullscreen) {
fullscreen = false
query = ""
focus.clearFocus()
}
val capitalHint = remember(query) { capitalHintFor(query) }
val parsedCoords = remember(query) { parseCoordinates(query) }
val partialCoord = remember(query) { isPartialCoordinateInput(query) }
val suggestions = remember(query) {
if (query.isBlank() || parsedCoords != null || partialCoord) emptyList()
else WorldPlaces.search(query, 7)
}
val sel = selected
val showSuggestions = fullscreen && searchFocused && query.isNotBlank() && suggestions.isNotEmpty() &&
!(sel != null && query == sel.ru)
fun choosePlace(p: Place) {
val target = if (p.isCountry && capitalHint != null) {
WorldPlaces.search(capitalHint, 1).firstOrNull() ?: p
} else {
p
}
selected = target
customCoords = null
query = target.ru
focus.clearFocus()
keyboard?.hide()
val z = if (target.isCountry) ZOOM_COUNTRY else ZOOM_CITY
earth.flyTo(target.lat, target.lon, z)
camLat = target.lat
camLon = target.lon
camZoom = z
}
fun chooseCoords(coords: Pair<Double, Double>) {
customCoords = coords
selected = null
query = WorldPlaces.formatCoords(coords.first, coords.second)
focus.clearFocus()
keyboard?.hide()
earth.flyTo(coords.first, coords.second, ZOOM_CITY)
camLat = coords.first
camLon = coords.second
camZoom = ZOOM_CITY
}
fun submitSearch() {
val c = parseCoordinates(query)
if (c != null) {
chooseCoords(c)
return
}
val cap = capitalHint
if (cap != null) {
val capPlace = WorldPlaces.search(cap, 1).firstOrNull()
if (capPlace != null) {
choosePlace(capPlace)
return
}
}
suggestions.firstOrNull()?.let { choosePlace(it) }
}
fun clearSelection() {
selected = null
customCoords = null
query = ""
earth.clearMarker()
}
var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
LaunchedEffect(Unit) {
while (true) {
nowMs = System.currentTimeMillis()
delay(1_000)
}
}
val targetLat = sel?.lat ?: customCoords?.first
val targetLon = sel?.lon ?: customCoords?.second
val orthoPath = remember { Path() }
Box(
Modifier
.fillMaxSize()
.background(BgVoid)
) {
val canvasMod = if (fullscreen) {
Modifier
.fillMaxSize()
.pointerInput(earth) {
detectGlobeGestures(
onStart = { earth.beginDrag() },
onDrag = { d ->
earth.dragBy(d.x, d.y)
val degPerPx = 0.28f / camZoom.coerceAtLeast(0.8f)
camLon = ((camLon - d.x * degPerPx + 540.0) % 360.0) - 180.0
camLat = (camLat + d.y * degPerPx).coerceIn(-85.0, 85.0)
},
onZoom = { z ->
earth.zoomBy(z)
camZoom = (camZoom * z).coerceIn(0.85f, 4.5f)
},
onRotate = { r -> earth.rotateBy(r) },
onEnd = { earth.endDrag() },
onDoubleTap = {
earth.toggleZoom()
camZoom = if (camZoom > 1.5f) 1f else 2.4f
}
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
val rad = lerpF(minOf(w * 0.44f, h * 0.34f), minOf(w * 0.47f, h * 0.41f), f)
val cx = w / 2f
val cy = lerpF(h * 0.45f, h * 0.50f, f)
earth.drawGlobe(this, cx, cy, rad, 0f, 0f, 0f, 1f, u, 1f)
if (fullscreen) {
earth.drawMarker(this, cx, cy, rad, 1f, u)
}
earth.drawPin(this, cx, cy, rad, 1f, u)
if (fullscreen && orthodromeEnabled && targetLat != null && targetLon != null) {
drawOrthodromeArc(
path = orthoPath,
cx = cx,
cy = cy,
radius = rad * camZoom,
lat1Deg = myLat,
lon1Deg = myLon,
lat2Deg = targetLat,
lon2Deg = targetLon,
viewLatDeg = camLat,
viewLonDeg = camLon
)
}
}
Column(
modifier = Modifier
.fillMaxSize()
.statusBarsPadding()
.navigationBarsPadding()
.padding(16.dp)
) {
if (!fullscreen) {
// Главный экран раздела: только кнопка возврата "Назад" (без слова "Планета", без поиска и без лишних кнопок)
Row(
modifier = Modifier.fillMaxWidth(),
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
}
Spacer(Modifier.weight(1f))
// Сразу под глобусом: координаты вашей точки, текущее время и кнопка перехода в полноэкранный режим
val myTime = remember(nowMs) {
DateTimeFormatter.ofPattern("HH:mm:ss  \u00B7  dd.MM.yyyy")
.withZone(ZoneId.systemDefault())
.format(Instant.ofEpochMilli(nowMs))
}
Column(
modifier = Modifier
.fillMaxWidth()
.padding(bottom = 8.dp),
horizontalAlignment = Alignment.CenterHorizontally,
verticalArrangement = Arrangement.spacedBy(6.dp)
) {
Text(
text = WorldPlaces.formatCoords(myLat, myLon),
style = TextStyle(color = Cyan, fontSize = 15.sp, fontWeight = FontWeight.Bold)
)
Text(
text = myTime,
style = TextStyle(color = Color.White.copy(alpha = 0.88f), fontSize = 14.sp)
)
Spacer(Modifier.height(4.dp))
Neon3DButton(
color = Cyan,
onClick = {
AudioEngine.click()
fullscreen = true
},
depth = 6.dp,
cornerRadius = 14.dp,
horizontalPadding = 22.dp,
verticalPadding = 10.dp
) {
Text(
text = "Полный экран",
style = TextStyle(color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
)
}
}
} else {
// Полноэкранный режим: выход, умный поиск с серой подсказкой столицы/координат и кнопка "К моей точке"
Row(
modifier = Modifier.fillMaxWidth(),
verticalAlignment = Alignment.CenterVertically,
horizontalArrangement = Arrangement.spacedBy(8.dp)
) {
Neon3DButton(
color = Cyan,
onClick = {
AudioEngine.click()
fullscreen = false
query = ""
focus.clearFocus()
},
depth = 5.dp,
cornerRadius = 12.dp,
horizontalPadding = 11.dp,
verticalPadding = 8.dp
) {
Text(
text = "\u2190",
style = TextStyle(color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
)
}
val shape = RoundedCornerShape(14.dp)
Row(
modifier = Modifier
.weight(1f)
.clip(shape)
.background(Color(0xCC0A0F1A))
.border(1.dp, Cyan.copy(alpha = 0.55f), shape)
.padding(horizontal = 12.dp, vertical = 10.dp),
verticalAlignment = Alignment.CenterVertically
) {
Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
if (query.isEmpty()) {
Text(
text = "Страна, город или ",
style = TextStyle(color = Color.White.copy(alpha = 0.42f), fontSize = 13.sp),
maxLines = 1,
overflow = TextOverflow.Ellipsis
)
} else if (capitalHint != null) {
Row(verticalAlignment = Alignment.CenterVertically) {
Text(query, style = TextStyle(color = Color.Transparent, fontSize = 14.sp), maxLines = 1)
Text(
text = "  \u00B7  ",
style = TextStyle(color = Color.White.copy(alpha = 0.42f), fontSize = 13.sp),
maxLines = 1
)
}
} else if (partialCoord) {
Row(verticalAlignment = Alignment.CenterVertically) {
Text(query, style = TextStyle(color = Color.Transparent, fontSize = 14.sp), maxLines = 1)
Text(
text = "  \u00B7  долгота, напр. ",
style = TextStyle(color = Color.White.copy(alpha = 0.42f), fontSize = 12.sp),
maxLines = 1
)
}
}
BasicTextField(
value = query,
onValueChange = { query = it },
singleLine = true,
textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
cursorBrush = SolidColor(Cyan),
keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
keyboardActions = KeyboardActions(onSearch = { submitSearch() }),
modifier = Modifier
.fillMaxWidth()
.onFocusChanged { searchFocused = it.isFocused }
)
}
if (query.isNotEmpty()) {
Text(
text = "\u2715",
style = TextStyle(color = Color.White.copy(alpha = 0.7f), fontSize = 15.sp),
modifier = Modifier
.clickable { clearSelection() }
.padding(start = 6.dp)
)
}
}
Neon3DButton(
color = NeonGreen,
onClick = {
AudioEngine.click()
clearSelection()
earth.recenter()
camLat = myLat
camLon = myLon
camZoom = 1f
},
depth = 5.dp,
cornerRadius = 12.dp,
horizontalPadding = 10.dp,
verticalPadding = 8.dp
) {
Text(
text = "К моей точке",
style = TextStyle(color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
)
}
}
// Интерактивная кнопка перехода, когда введены валидные координаты
if (parsedCoords != null && customCoords != parsedCoords) {
val shape = RoundedCornerShape(12.dp)
Row(
modifier = Modifier
.padding(top = 6.dp)
.fillMaxWidth()
.clip(shape)
.background(PanelBg)
.border(1.dp, NeonGreen.copy(alpha = 0.55f), shape)
.clickable {
AudioEngine.click()
chooseCoords(parsedCoords)
}
.padding(horizontal = 12.dp, vertical = 10.dp),
verticalAlignment = Alignment.CenterVertically
) {
Text(
text = "Перейти к точке: ",
style = TextStyle(color = NeonGreen, fontSize = 13.sp, fontWeight = FontWeight.Bold)
)
}
}
// Выпадающие подсказки стран и городов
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
val cap = if (p.isCountry) capitalHintFor(p.ru) ?: capitalHintFor(p.en) else null
Row(
modifier = Modifier
.fillMaxWidth()
.clickable {
AudioEngine.click()
choosePlace(p)
}
.padding(horizontal = 12.dp, vertical = 10.dp),
verticalAlignment = Alignment.CenterVertically
) {
Text(
text = p.title,
modifier = Modifier.weight(1f),
style = TextStyle(color = Color.White, fontSize = 14.sp),
maxLines = 1,
overflow = TextOverflow.Ellipsis
)
if (cap != null) {
Text(
text = "  \u00B7  ",
style = TextStyle(color = Color.White.copy(alpha = 0.45f), fontSize = 12.sp)
)
}
Text(
text = if (p.isCountry) "страна" else "город",
style = TextStyle(color = if (p.isCountry) Accent else Cyan, fontSize = 11.sp)
)
}
}
}
}
Spacer(Modifier.weight(1f))
// Нижняя карточка в полноэкранном режиме: координаты, время в стране, расстояние и кнопка "Провести ортодромию"
if (targetLat != null && targetLon != null) {
val km = WorldPlaces.distanceKm(myLat, myLon, targetLat, targetLon)
val distStr = if (km < 1.0) "0 км" else String.format(Locale.forLanguageTag("ru-RU"), "%,d км", km.roundToInt())
val timeStr = if (sel != null) {
val cl = WorldPlaces.clock(sel, nowMs)
"  \u00B7  "
} else {
val offsetHours = (targetLon / 15.0).roundToInt().coerceIn(-12, 14)
DateTimeFormatter.ofPattern("HH:mm:ss  \u00B7  dd.MM")
.withZone(ZoneOffset.ofHours(offsetHours))
.format(Instant.ofEpochMilli(nowMs))
}
val titleStr = sel?.title ?: "Координаты"
val shape = RoundedCornerShape(16.dp)
Column(
modifier = Modifier
.fillMaxWidth()
.clip(shape)
.background(PanelBg)
.border(1.dp, Cyan.copy(alpha = 0.5f), shape)
.padding(horizontal = 14.dp, vertical = 12.dp),
verticalArrangement = Arrangement.spacedBy(5.dp)
) {
Row(verticalAlignment = Alignment.CenterVertically) {
Text(
text = titleStr,
modifier = Modifier.weight(1f),
style = TextStyle(color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold),
maxLines = 1,
overflow = TextOverflow.Ellipsis
)
Text(
text = "\u2715",
style = TextStyle(color = Color.White.copy(alpha = 0.7f), fontSize = 15.sp),
modifier = Modifier
.clickable { clearSelection() }
.padding(4.dp)
)
}
Text(
text = "Координаты: ",
style = TextStyle(color = Cyan, fontSize = 13.sp, fontWeight = FontWeight.Medium)
)
Row(
modifier = Modifier.fillMaxWidth(),
horizontalArrangement = Arrangement.SpaceBetween
) {
Text(
text = "Местное время: ",
style = TextStyle(color = Color.White.copy(alpha = 0.88f), fontSize = 13.sp)
)
Text(
text = "Расстояние: ",
style = TextStyle(color = NeonGreen, fontSize = 13.sp, fontWeight = FontWeight.Bold)
)
}
Spacer(Modifier.height(2.dp))
Neon3DButton(
color = if (orthodromeEnabled) NeonGreen else Cyan,
onClick = {
AudioEngine.click()
orthodromeEnabled = !orthodromeEnabled
},
modifier = Modifier.fillMaxWidth(),
depth = 5.dp,
cornerRadius = 12.dp,
verticalPadding = 9.dp,
fillWidth = true
) {
Text(
text = if (orthodromeEnabled) "Ортодромия: вкл" else "Провести ортодромию",
style = TextStyle(color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
)
}
}
}
}
}
}
}
private fun DrawScope.drawOrthodromeArc(
path: Path,
cx: Float,
cy: Float,
radius: Float,
lat1Deg: Double,
lon1Deg: Double,
lat2Deg: Double,
lon2Deg: Double,
viewLatDeg: Double,
viewLonDeg: Double
) {
val la1 = Math.toRadians(lat1Deg)
val lo1 = Math.toRadians(lon1Deg)
val la2 = Math.toRadians(lat2Deg)
val lo2 = Math.toRadians(lon2Deg)
val x1 = cos(la1) * cos(lo1)
val y1 = cos(la1) * sin(lo1)
val z1 = sin(la1)
val x2 = cos(la2) * cos(lo2)
val y2 = cos(la2) * sin(lo2)
val z2 = sin(la2)
val dot = (x1 * x2 + y1 * y2 + z1 * z2).coerceIn(-1.0, 1.0)
val omega = acos(dot)
if (omega < 1e-4) return
val sinOmega = sin(omega)
val vLat = Math.toRadians(viewLatDeg)
val vLon = Math.toRadians(viewLonDeg)
val bzx = cos(vLat) * cos(vLon)
val bzy = cos(vLat) * sin(vLon)
val bzz = sin(vLat)
val bxx = -sin(vLon)
val bxy = cos(vLon)
val bxz = 0.0
val byx = -sin(vLat) * cos(vLon)
val byy = -sin(vLat) * sin(vLon)
val byz = cos(vLat)
path.reset()
var penDown = false
val steps = 72
var p1Screen: Offset? = null
var p2Screen: Offset? = null
for (i in 0..steps) {
val t = i.toDouble() / steps
val k1 = sin((1.0 - t) * omega) / sinOmega
val k2 = sin(t * omega) / sinOmega
val px = k1 * x1 + k2 * x2
val py = k1 * y1 + k2 * y2
val pz = k1 * z1 + k2 * z2
val zCam = px * bzx + py * bzy + pz * bzz
val xCam = px * bxx + py * bxy + pz * bxz
val yCam = px * byx + py * byy + pz * byz
val sx = (cx + xCam * radius).toFloat()
val sy = (cy - yCam * radius).toFloat()
if (i == 0 && zCam > -0.05) p1Screen = Offset(sx, sy)
if (i == steps && zCam > -0.05) p2Screen = Offset(sx, sy)
if (zCam >= -0.02) {
if (!penDown) {
path.moveTo(sx, sy)
penDown = true
} else {
path.lineTo(sx, sy)
}
} else {
penDown = false
}
}
drawPath(
path = path,
color = Color(0xFF00F5D4).copy(alpha = 0.28f),
style = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round)
)
drawPath(
path = path,
color = Color(0xFF38F9D7),
style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round)
)
p1Screen?.let { drawCircle(color = Color(0xFF38F9D7), radius = 4.5.dp.toPx(), center = it) }
p2Screen?.let { drawCircle(color = Color(0xFFFF6B4A), radius = 5.dp.toPx(), center = it) }
}
private fun lerpF(a: Float, b: Float, t: Float): Float = a + (b - a) * t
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