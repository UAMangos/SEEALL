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
import androidx.compose.runtime.mutableFloatStateOf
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
import androidx.compose.ui.graphics.Brush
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
import androidx.compose.ui.text.font.FontFamily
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
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

private val Accent = NeonAmber
private val Cyan = NeonCyan
private val PanelBg = Color(0xDC0B101C)

private const val ZOOM_город = 2.6f
private const val ZOOM_страна = 1.7f

private val CAPITAL_HINTS = mapOf(
    "__украина__" to "__Киев__",
    "ukraine" to "Kyiv",
    "__великобритания__" to "__Лондон__",
    "__англия__" to "__Лондон__",
    "uk" to "London",
    "united kingdom" to "London",
    "england" to "London",
    "__германия__" to "__Берлин__",
    "germany" to "Berlin",
    "__франция__" to "__Париж__",
    "france" to "Paris",
    "__польша__" to "__Варшава__",
    "poland" to "Warsaw",
    "__италия__" to "__Рим__",
    "italy" to "Rome",
    "__испания__" to "__Мадрид__",
    "spain" to "Madrid",
    "__сша__" to "__Вашингтон__",
    "usa" to "Washington",
    "united states" to "Washington",
    "__япония__" to "__Токио__",
    "japan" to "Tokyo",
    "__канада__" to "__Оттава__",
    "canada" to "Ottawa",
    "__бразилия__" to "__Бразилиа__",
    "brazil" to "Brasilia",
    "__турция__" to "__Анкара__",
    "turkey" to "Ankara"
)

private val CITY_COUNTRY_HINTS = mapOf(
    "киев" to "Украина", "kyiv" to "Украина",
    "харьков" to "Украина", "kharkiv" to "Украина",
    "одесса" to "Украина", "odesa" to "Украина",
    "днепр" to "Украина", "dnipro" to "Украина",
    "львов" to "Украина", "lviv" to "Украина",
    "лондон" to "Великобритания", "london" to "Великобритания",
    "манчестер" to "Великобритания", "manchester" to "Великобритания",
    "берлин" to "Германия", "berlin" to "Германия",
    "мюнхен" to "Германия", "munich" to "Германия",
    "париж" to "Франция", "paris" to "Франция",
    "варшава" to "Польша", "warsaw" to "Польша",
    "краков" to "Польша", "krakow" to "Польша",
    "рим" to "Италия", "rome" to "Италия",
    "милан" to "Италия", "milan" to "Италия",
    "мадрид" to "Испания", "madrid" to "Испания",
    "барселона" to "Испания", "barcelona" to "Испания",
    "токио" to "Япония", "tokyo" to "Япония",
    "осака" to "Япония", "osaka" to "Япония",
    "нью-йорк" to "США", "new york" to "США"
)

private fun countryHintFor(place: Place): String? {
    if (place.isCountry) return null
    return CITY_COUNTRY_HINTS[place.ru.lowercase(Locale.ROOT)]
        ?: CITY_COUNTRY_HINTS[place.en.lowercase(Locale.ROOT)]
}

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

    val frame = remember { mutableLongStateOf(0L) }
    var spinLon by remember { mutableFloatStateOf(myLon.toFloat()) }
    LaunchedEffect(fullscreen, myLon) {
        spinLon = myLon.toFloat()
        earth.manualEnabled = fullscreen
        if (fullscreen) {
            earth.setTarget(myLat, myLon)
            earth.recenter()
        } else {
            earth.setTarget(null, null)
        }
    }
    LaunchedEffect(fullscreen, myLat, myLon) {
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
else WorldPlaces.search(query, 8)
}
val inlineGrayHint = remember(query, capitalHint, suggestions, partialCoord) {
if (partialCoord) {
"долгота, напр. -0.1278"
} else if (capitalHint != null) {
capitalHint
} else {
val first = suggestions.firstOrNull()
if (first != null) countryHintFor(first) else null
}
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
earth.flyTo(target.lat, target.lon, if (target.isCountry) ZOOM_страна else ZOOM_город)
}
fun chooseCoords(coords: Pair<Double, Double>) {
customCoords = coords
selected = null
query = WorldPlaces.formatCoords(coords.first, coords.second)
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
val myDateTime = remember(nowMs) {
DateTimeFormatter.ofPattern("HH:mm:ss  \u00B7  dd.MM.yyyy")
.withZone(ZoneId.systemDefault())
.format(Instant.ofEpochMilli(nowMs))
}
val targetLat = sel?.lat ?: customCoords?.first
val targetLon = sel?.lon ?: customCoords?.second
val myCoordsOneLine = remember(myLat, myLon) {
    String.format(
        Locale.US,
        "%.3f\u00B0 %s, %.3f\u00B0 %s",
        abs(myLat), if (myLat >= 0) "с. ш." else "ю. ш.",
        abs(myLon), if (myLon >= 0) "в. д." else "з. д."
    )
}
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
onDrag = { d -> earth.dragBy(d.x, d.y) },
onZoom = { z -> earth.zoomBy(z) },
onRotate = { r -> earth.rotateBy(r) },
onEnd = { earth.endDrag() },
onDoubleTap = { earth.toggleZoom() }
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
val cy = lerpF(h * 0.44f, h * 0.50f, f)
earth.drawGlobe(this, cx, cy, rad, 0f, 0f, 0f, 1f, u, 1f)
if (fullscreen) {
earth.drawMarker(this, cx, cy, rad, 1f, u)
earth.drawPin(this, cx, cy, rad, 1f, u)
if (orthodromeEnabled && targetLat != null && targetLon != null) {
earth.drawOrthodrome(this, cx, cy, rad, myLat, myLon, targetLat, targetLon, u)
}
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
val cardShape = RoundedCornerShape(18.dp)
Column(
modifier = Modifier
.fillMaxWidth()
.padding(horizontal = 6.dp, vertical = 6.dp)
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
.padding(horizontal = 16.dp, vertical = 12.dp),
horizontalAlignment = Alignment.CenterHorizontally,
verticalArrangement = Arrangement.spacedBy(6.dp)
) {
Text(
text = WorldPlaces.formatCoords(myLat, myLon),
style = TextStyle(
color = Cyan,
fontSize = 17.sp,
fontWeight = FontWeight.Bold,
fontFamily = FontFamily.Monospace,
letterSpacing = 0.8.sp
)
)
Text(
text = myDateTime,
style = TextStyle(
color = NeonAmber,
fontSize = 15.sp,
fontWeight = FontWeight.SemiBold,
fontFamily = FontFamily.Monospace,
letterSpacing = 0.6.sp
)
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
text = "Расширенный режим",
style = TextStyle(color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
)
}
}
} else {
Row(
modifier = Modifier.fillMaxWidth(),
verticalAlignment = Alignment.CenterVertically,
horizontalArrangement = Arrangement.SpaceBetween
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
verticalPadding = 7.dp
) {
Text(
text = "\u2190 Назад",
style = TextStyle(color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
)
}
Text(
text = myDateTime,
style = TextStyle(
color = NeonAmber,
fontSize = 13.sp,
fontWeight = FontWeight.SemiBold,
fontFamily = FontFamily.Monospace
)
)
Neon3DButton(
color = NeonGreen,
onClick = {
AudioEngine.click()
clearSelection()
earth.recenter()
},
depth = 5.dp,
cornerRadius = 12.dp,
horizontalPadding = 10.dp,
verticalPadding = 7.dp
) {
Text(
text = "К моей точке",
style = TextStyle(color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
)
}
}
Spacer(Modifier.height(8.dp))
val shape = RoundedCornerShape(14.dp)
Row(
modifier = Modifier
.fillMaxWidth()
.clip(shape)
.background(Color(0xD90A0F1A))
.border(1.dp, Cyan.copy(alpha = 0.6f), shape)
.padding(horizontal = 12.dp, vertical = 10.dp),
verticalAlignment = Alignment.CenterVertically
) {
Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
if (query.isEmpty()) {
Text(
text = "Город, страна или 51.50, -0.12",
style = TextStyle(color = Color.White.copy(alpha = 0.42f), fontSize = 13.sp),
maxLines = 1,
overflow = TextOverflow.Ellipsis
)
} else if (inlineGrayHint != null) {
Row(verticalAlignment = Alignment.CenterVertically) {
Text(query, style = TextStyle(color = Color.Transparent, fontSize = 14.sp), maxLines = 1)
Text(
text = "  \u00B7  $inlineGrayHint",
style = TextStyle(color = Color.White.copy(alpha = 0.45f), fontSize = 13.sp),
maxLines = 1,
overflow = TextOverflow.Ellipsis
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
if (parsedCoords != null && customCoords != parsedCoords) {
val cShape = RoundedCornerShape(12.dp)
Row(
modifier = Modifier
.padding(top = 6.dp)
.fillMaxWidth()
.clip(cShape)
.background(PanelBg)
.border(1.dp, NeonGreen.copy(alpha = 0.6f), cShape)
.clickable {
AudioEngine.click()
chooseCoords(parsedCoords)
}
.padding(horizontal = 12.dp, vertical = 10.dp),
verticalAlignment = Alignment.CenterVertically
) {
Text(
text = "Перейти к точке: ${WorldPlaces.formatCoords(parsedCoords.first, parsedCoords.second)}",
style = TextStyle(color = NeonGreen, fontSize = 13.sp, fontWeight = FontWeight.Bold)
)
}
}
if (showSuggestions) {
val sShape = RoundedCornerShape(12.dp)
Column(
modifier = Modifier
.padding(top = 6.dp)
.fillMaxWidth()
.clip(sShape)
.background(PanelBg)
.border(1.dp, Cyan.copy(alpha = 0.4f), sShape)
) {
for (p in suggestions) {
val subHint = if (p.isCountry) {
capitalHintFor(p.ru) ?: capitalHintFor(p.en)
} else {
countryHintFor(p)
}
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
style = TextStyle(color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium),
maxLines = 1,
overflow = TextOverflow.Ellipsis
)
if (subHint != null) {
Text(
text = "$subHint  \u00B7  ",
style = TextStyle(color = Color.White.copy(alpha = 0.50f), fontSize = 12.sp)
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
if (targetLat != null && targetLon != null) {
val km = WorldPlaces.distanceKm(myLat, myLon, targetLat, targetLon)
val distStr = if (km < 1.0) "0 км" else String.format(Locale.forLanguageTag("ru-RU"), "%,d км", km.roundToInt())
val timeStr = if (sel != null) {
val cl = WorldPlaces.clock(sel, nowMs)
"${cl.time}  \u00B7  ${cl.date}"
} else {
val offsetHours = (targetLon / 15.0).roundToInt().coerceIn(-12, 14)
DateTimeFormatter.ofPattern("HH:mm:ss  \u00B7  dd.MM")
.withZone(ZoneOffset.ofHours(offsetHours))
.format(Instant.ofEpochMilli(nowMs))
}
val titleStr = sel?.title ?: "Координаты"
val bShape = RoundedCornerShape(16.dp)
Column(
modifier = Modifier
.fillMaxWidth()
.clip(bShape)
.background(PanelBg)
.border(1.dp, Cyan.copy(alpha = 0.55f), bShape)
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
text = "Координаты: ${WorldPlaces.formatCoords(targetLat, targetLon)}",
style = TextStyle(
color = Cyan,
fontSize = 13.sp,
fontWeight = FontWeight.Medium,
fontFamily = FontFamily.Monospace
)
)
Row(
modifier = Modifier.fillMaxWidth(),
horizontalArrangement = Arrangement.SpaceBetween
) {
Text(
text = "Местное время: $timeStr  |  Расстояние: $distStr",
style = TextStyle(color = Color.White.copy(alpha = 0.90f), fontSize = 13.sp)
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