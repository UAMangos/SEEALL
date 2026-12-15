package com.invisible.app.ui.screens

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.location.LocationListenerCompat
import androidx.core.location.LocationManagerCompat
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.invisible.app.audio.AudioEngine
import com.invisible.app.compass.CompassAstro
import com.invisible.app.compass.EarthGlobe
import com.invisible.app.data.system.GpsFixStore
import com.invisible.app.data.system.GpsSpoofGuard
import com.invisible.app.data.system.WeatherTools
import com.invisible.app.ui.components.HintText
import com.invisible.app.ui.components.InfoRow
import com.invisible.app.ui.components.NeonCard
import com.invisible.app.ui.components.PermissionGate
import com.invisible.app.ui.components.ScreenScaffold
import com.invisible.app.ui.components.SectionTitle
import com.invisible.app.ui.theme.NeonAmber
import com.invisible.app.ui.theme.NeonGreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

// ============================================================================
//  Экран GPS: космос, 3D-Земля из компаса, поиск координат по кнопке, карточка «Координаты»,
//  защита от подмены спутников (РЭБ «Lima»).
//  Никакого ручного зума и вращения: всё идёт по сценарию кнопки.
// ============================================================================

/** Длительность плавного затухания звука поиска при выходе с экрана GPS. */
private const val GPS_EXIT_FADE_MS = 400L

/** Живая точка: не старше 90 с, показывается как «ваши координаты». */
private const val LIVE_MAX_AGE_MS = 90_000L

/** Для проверки на подмену берутся и «последние известные» точки: до 30 минут. */
private const val STALE_MAX_AGE_MS = 30L * 60_000L

/** Сколько плашка подмены висит после последней подменной точки (живой / устаревшей), мс. */
private const val SPOOF_HOLD_LIVE_MS = 20_000L
private const val SPOOF_HOLD_STALE_MS = 60_000L

private val GPS_ALERT = Color(0xFFFF4D4D)
private val GPS_LAMP_GOOD = Color(0xFF00FF9D)
private val GPS_LAMP_MID = Color(0xFF3CE6FF)
private val GPS_LAMP_BAD = Color(0xFFFF2BD6)
private val GPS_MARKER = Color(0xFFFF4FD8)

/** Нижний отступ блока кнопок и карточки над краем экрана. */
private val GPS_BOTTOM_LIFT = 48.dp

private enum class GpsPhase { START, SEARCH, REVEAL, PANEL, FAILED }

private fun fmt6(v: Double): String = String.format(Locale.US, "%.6f", v)

/** Широта/долгота для показа: 50.450100° N, 30.523400° E. */
private fun fmtLat(v: Double): String = String.format(Locale.US, "%.6f° %s", kotlin.math.abs(v), if (v >= 0) "N" else "S")

private fun fmtLon(v: Double): String = String.format(Locale.US, "%.6f° %s", kotlin.math.abs(v), if (v >= 0) "E" else "W")

/** Адрес и двухбуквенный ISO-код страны. */
private fun geocode(context: Context, lat: Double, lon: Double): Pair<String?, String?>? {
    if (!Geocoder.isPresent()) return null
    return try {
        @Suppress("DEPRECATION")
        val list = Geocoder(context, Locale.getDefault()).getFromLocation(lat, lon, 1)
        val a = list?.firstOrNull() ?: return null
        val street = listOfNotNull(a.thoroughfare, a.subThoroughfare).joinToString(" ")
        val text = listOfNotNull(
            a.countryName,
            a.locality ?: a.subAdminArea,
            street.ifBlank { null }
        ).joinToString(", ").ifBlank { null }
        Pair(text, a.countryCode)
    } catch (_: Exception) {
        null
    }
}

/** Последняя известная сетевая точка: опора для проверки скачка сырого GPS. */
@SuppressLint("MissingPermission")
private fun lastNetworkFix(lm: LocationManager): Location? = try {
    lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
} catch (_: Exception) {
    null
}

private fun gpsLampColor(acc: Float): Color = when {
    acc <= 15f -> GPS_LAMP_GOOD
    acc <= 50f -> GPS_LAMP_MID
    else -> GPS_LAMP_BAD
}

private fun gpsSignalText(acc: Float): String = when {
    acc <= 15f -> "хороший"
    acc <= 50f -> "средний"
    else -> "слабый"
}

// ---------------------------------------------------------------- вибрация

private val GPS_VIB_START_T = longArrayOf(0, 40, 60, 40)
private val GPS_VIB_START_A = intArrayOf(0, 120, 0, 120)
private val GPS_VIB_FOUND_T = longArrayOf(0, 70, 70, 140)
private val GPS_VIB_FOUND_A = intArrayOf(0, 140, 0, 220)
private val GPS_VIB_FAIL_T = longArrayOf(0, 200)
private val GPS_VIB_FAIL_A = intArrayOf(0, 90)

private fun gpsVibrator(ctx: Context): Vibrator? = try {
    if (Build.VERSION.SDK_INT >= 31) {
        (ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        ctx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }
} catch (_: Throwable) {
    null
}

/** Запускает узор вибрации; любая ошибка (нет вибромотора, нет разрешения) тихо игнорируется. */
private fun gpsVibrate(v: Vibrator?, timings: LongArray, amps: IntArray) {
    if (v == null) return
    try {
        if (!v.hasVibrator()) return
        v.vibrate(VibrationEffect.createWaveform(timings, amps, -1))
    } catch (_: Throwable) {
    }
}

// ---------------------------------------------------------------- звёзды

/** Звёзды глубокого космоса: позиции, размеры, яркость и фаза мерцания, создаются один раз. */
private class GpsStars(count: Int = 170) {
    val x = FloatArray(count)
    val y = FloatArray(count)
    val r = FloatArray(count)
    val a = FloatArray(count)
    val phase = FloatArray(count)
    val speed = FloatArray(count)
    val tint = IntArray(count)

    init {
        val rnd = Random(20_241_215)
        for (i in 0 until count) {
            x[i] = rnd.nextFloat()
            y[i] = rnd.nextFloat()
            val big = rnd.nextFloat() > 0.93f
            r[i] = if (big) 1.1f + rnd.nextFloat() * 0.7f else 0.35f + rnd.nextFloat() * 0.5f
            a[i] = 0.35f + rnd.nextFloat() * 0.65f
            phase[i] = rnd.nextFloat() * 6.2831855f
            speed[i] = 0.4f + rnd.nextFloat() * 1.6f
            tint[i] = rnd.nextInt(3)
        }
    }
}

private val STAR_COLORS = arrayOf(Color.White, Color(0xFFBFD6FF), Color(0xFFFFE9C4))

// ---------------------------------------------------------------- экран

@Composable
fun GpsSonarScreen(onBack: () -> Unit) {
    // выход из экрана в любой момент (кнопка «Назад», системный жест, уход с экрана): звук поиска плавно гаснет
    val backNow by rememberUpdatedState(onBack)
    val leave = remember { { AudioEngine.fadeOutGps(GPS_EXIT_FADE_MS); backNow() } }
    BackHandler(onBack = leave)
    DisposableEffect(Unit) { onDispose { AudioEngine.fadeOutGps(GPS_EXIT_FADE_MS) } }
    ScreenScaffold(
        title = "",
        onBack = leave,
        accent = NeonGreen
    ) {
        PermissionGate(
            permissions = listOf(
                android.Manifest.permission.ACCESS_FINE_LOCATION,
                android.Manifest.permission.ACCESS_COARSE_LOCATION
            ),
            rationale = "Для определения координат нужен доступ к геолокации. Координаты остаются на телефоне.",
            accent = NeonGreen
        ) {
            GpsContent()
        }
    }
}

@SuppressLint("MissingPermission")
@Composable
private fun GpsContent() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lm = remember { context.getSystemService(Context.LOCATION_SERVICE) as LocationManager }
    val guard = remember { GpsSpoofGuard(context) }
    val earth = remember { EarthGlobe() }
    val stars = remember { GpsStars() }
    val vibrator = remember { gpsVibrator(context) }

    var phase by remember { mutableStateOf(GpsPhase.START) }
    // номер запуска поиска: 0 — кнопка ещё не нажималась
    var attempt by remember { mutableIntStateOf(0) }
    // лучшая живая точка текущего поиска (Fused / Network / настоящий GPS)
    var location by remember { mutableStateOf<Location?>(null) }
    // последняя достоверная точка не старше 30 минут: запасной вариант, если живой точки нет
    var staleFix by remember { mutableStateOf<Location?>(null) }
    // точка, на которую повёрнута Земля и которая стоит в карточке; после показа не меняется
    var shownLoc by remember { mutableStateOf<Location?>(null) }
    var address by remember { mutableStateOf<String?>(null) }
    var addressDone by remember { mutableStateOf(false) }
    var countryCode by remember { mutableStateOf<String?>(null) }
    var providerOn by remember { mutableStateOf(true) }
    var panelVisible by remember { mutableStateOf(false) }

    // подмена спутников: 0 — нет, 1 — подмена, 2 — почерк РЭБ «Lima»
    var spoofLevel by remember { mutableIntStateOf(0) }
    val spoofUntil = remember { longArrayOf(0L) }

    val zoom = remember { Animatable(0f) }
    val tick = remember { mutableLongStateOf(0L) }

    /**
     * Единая обработка любой позиции (Fused, Network, сырой GPS, «последняя известная»): проверка на подмену
     * для точек до 30 минут; подменная точка отбрасывается целиком, остаётся реальная сетевая; живая достоверная
     * точка может стать основной.
     */
    fun consider(loc: Location) {
        val ageMs = (SystemClock.elapsedRealtimeNanos() - loc.elapsedRealtimeNanos) / 1_000_000L
        if (ageMs > STALE_MAX_AGE_MS) return
        val raw = loc.provider == LocationManager.GPS_PROVIDER
        val rawVerdict = if (raw) guard.checkRaw(loc, lastNetworkFix(lm)) else GpsSpoofGuard.OK
        val verdict = if (rawVerdict != GpsSpoofGuard.OK) rawVerdict else guard.check(loc)
        if (verdict != GpsSpoofGuard.OK) {
            spoofLevel = verdict
            val hold = if (ageMs <= LIVE_MAX_AGE_MS) SPOOF_HOLD_LIVE_MS else SPOOF_HOLD_STALE_MS
            spoofUntil[0] = SystemClock.elapsedRealtime() + hold
            return
        }
        // настоящая свежая спутниковая точка — подмена закончилась
        if (raw && ageMs <= 10_000L) spoofLevel = 0
        if (ageMs > LIVE_MAX_AGE_MS) {
            val s = staleFix
            if (s == null || loc.elapsedRealtimeNanos > s.elapsedRealtimeNanos) staleFix = loc
            return
        }
        // общая точка для экрана «Погода»: только достаточно точные позиции
        if (loc.accuracy <= 150f) GpsFixStore.publish(loc)
        val cur = location
        val curAge = if (cur == null) Long.MAX_VALUE
        else (SystemClock.elapsedRealtimeNanos() - cur.elapsedRealtimeNanos) / 1_000_000L
        if (cur == null || loc.accuracy <= cur.accuracy + 5f ||
            (curAge > 20_000L && loc.accuracy <= maxOf(cur.accuracy * 3f, 60f))
        ) {
            location = loc
        }
    }

    fun checkLastKnown() {
        for (p in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
            try {
                if (lm.allProviders.contains(p)) lm.getLastKnownLocation(p)?.let { consider(it) }
            } catch (_: Exception) {
            }
        }
    }

    fun startSearch() {
        location = null
        staleFix = null
        shownLoc = null
        address = null
        countryCode = null
        addressDone = false
        panelVisible = false
        earth.setTarget(null, null)
        phase = GpsPhase.SEARCH
        attempt += 1
        gpsVibrate(vibrator, GPS_VIB_START_T, GPS_VIB_START_A)
        AudioEngine.playGpsExchange1()
    }

    fun searchAgain() {
        scope.launch {
            panelVisible = false
            earth.setTarget(null, null)
            zoom.animateTo(0f, tween(900, easing = FastOutSlowInEasing))
            shownLoc = null
            phase = GpsPhase.START
        }
    }

    // текстуры Земли (NASA) и положение Солнца для границы дня и ночи
    LaunchedEffect(Unit) { earth.loadTextures(context) }
    LaunchedEffect(Unit) {
        while (true) {
            val s = CompassAstro.subsolar(System.currentTimeMillis())
            earth.setSun(s.latDeg, s.lonDeg)
            delay(30_000)
        }
    }

    // кадровый таймер: звёзды мерцают, Земля вращается, маркер пульсирует
    LaunchedEffect(Unit) {
        while (true) withFrameNanos { tick.longValue = it }
    }

    // включена ли геолокация в системе
    LaunchedEffect(Unit) {
        while (true) {
            providerOn = try {
                LocationManagerCompat.isLocationEnabled(lm)
            } catch (_: Exception) {
                true
            }
            delay(2000)
        }
    }

    // Сырой спутниковый провайдер GPS_PROVIDER слушается с открытия экрана и параллельно с Fused/Network:
    // он первым показывает подмену РЭБ «Lima». «Последние известные» точки проверяются сразу (до 30 минут).
    DisposableEffect(providerOn) {
        val rawListener = object : LocationListenerCompat {
            override fun onLocationChanged(loc: Location) = consider(loc)
        }
        try {
            if (lm.allProviders.contains(LocationManager.GPS_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, rawListener, Looper.getMainLooper())
            }
        } catch (_: Exception) {
        }
        checkLastKnown()
        onDispose {
            try {
                lm.removeUpdates(rawListener)
            } catch (_: Exception) {
            }
        }
    }

    // плашка подмены гаснет сама, если подменных точек давно не было
    LaunchedEffect(Unit) {
        while (true) {
            delay(2000)
            if (spoofLevel != 0 && SystemClock.elapsedRealtime() > spoofUntil[0]) spoofLevel = 0
        }
    }

    // Fused + Network: только после нажатия кнопки
    DisposableEffect(attempt) {
        if (attempt == 0) return@DisposableEffect onDispose { }
        checkLastKnown()
        val listener = object : LocationListenerCompat {
            override fun onLocationChanged(loc: Location) = consider(loc)
        }
        val fused = try {
            LocationServices.getFusedLocationProviderClient(context)
        } catch (_: Throwable) {
            null
        }
        val fusedCallback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                result.lastLocation?.let { consider(it) }
            }
        }
        try {
            val req = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000L)
                .setMinUpdateIntervalMillis(500L)
                .build()
            fused?.requestLocationUpdates(req, fusedCallback, Looper.getMainLooper())
            fused?.lastLocation?.addOnSuccessListener { l -> if (l != null) consider(l) }
        } catch (_: Throwable) {
        }
        try {
            if (lm.allProviders.contains(LocationManager.NETWORK_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 1000L, 0f, listener, Looper.getMainLooper())
            }
        } catch (_: Exception) {
        }
        onDispose {
            try {
                lm.removeUpdates(listener)
            } catch (_: Exception) {
            }
            try {
                fused?.removeLocationUpdates(fusedCallback)
            } catch (_: Throwable) {
            }
        }
    }

    // Сценарий после нажатия: ждём точку → Земля поворачивается на неё → приближение → маркер → карточка
    LaunchedEffect(attempt) {
        if (attempt == 0) return@LaunchedEffect
        val t0 = System.currentTimeMillis()
        var fix: Location? = null
        while (true) {
            val el = System.currentTimeMillis() - t0
            val l = location
            // достаточно точная (до 50 м) или любая после 12 с
            if (l != null && (l.accuracy <= 50f || el > 12_000L)) {
                fix = l
                break
            }
            // живой точки нет: берём последнюю достоверную не старше 30 минут
            if (el > 20_000L && l == null) {
                val s = staleFix
                if (s != null) {
                    fix = s
                    break
                }
            }
            if (el > 35_000L) break
            delay(200)
        }
        AudioEngine.fadeOutGps(600)
        val found = fix
        if (found == null) {
            gpsVibrate(vibrator, GPS_VIB_FAIL_T, GPS_VIB_FAIL_A)
            phase = GpsPhase.FAILED
            return@LaunchedEffect
        }
        phase = GpsPhase.REVEAL
        gpsVibrate(vibrator, GPS_VIB_FOUND_T, GPS_VIB_FOUND_A)
        shownLoc = found
        // на Земле и в карточке всегда реальная точка (сеть / последняя достоверная), подменная в location не попадает
        earth.setTarget(found.latitude, found.longitude)
        delay(1800)
        zoom.animateTo(1f, tween(2400, easing = FastOutSlowInEasing))
        panelVisible = true
        phase = GpsPhase.PANEL
    }

    // адрес через Geocoder (нужен интернет)
    LaunchedEffect(shownLoc) {
        val l = shownLoc ?: return@LaunchedEffect
        addressDone = false
        val g = withContext(Dispatchers.IO) { geocode(context, l.latitude, l.longitude) }
        address = g?.first
        countryCode = g?.second
        addressDone = true
    }

    val cfgH = LocalConfiguration.current.screenHeightDp.dp

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val boxH = if (constraints.hasBoundedHeight) maxHeight else (cfgH - 96.dp).coerceAtLeast(360.dp)

        Box(
            Modifier
                .fillMaxWidth()
                .height(boxH)
        ) {
            // глубокий космос: градиент и далёкие туманности, рисуется один раз
            Canvas(Modifier.fillMaxSize()) {
                drawRect(
                    Brush.verticalGradient(
                        listOf(Color(0xFF01020A), Color(0xFF040A1E), Color(0xFF02030C))
                    )
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(Color(0x3329409F), Color.Transparent),
                        center = Offset(size.width * 0.18f, size.height * 0.22f),
                        radius = size.width * 0.85f
                    ),
                    radius = size.width * 0.85f,
                    center = Offset(size.width * 0.18f, size.height * 0.22f)
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(Color(0x2C6A2A9F), Color.Transparent),
                        center = Offset(size.width * 0.9f, size.height * 0.78f),
                        radius = size.width * 0.8f
                    ),
                    radius = size.width * 0.8f,
                    center = Offset(size.width * 0.9f, size.height * 0.78f)
                )
            }

            // звёзды и Земля: единственный кадровый Canvas
            Canvas(Modifier.fillMaxSize()) {
                val t = tick.longValue / 1_000_000_000f
                val w = size.width
                val h = size.height
                val u = density
                val z = zoom.value

                for (i in stars.x.indices) {
                    val tw = 0.65f + 0.35f * sin(t * stars.speed[i] + stars.phase[i])
                    drawCircle(
                        STAR_COLORS[stars.tint[i]].copy(alpha = (stars.a[i] * tw).coerceIn(0f, 1f)),
                        stars.r[i] * u,
                        Offset(stars.x[i] * w, stars.y[i] * h)
                    )
                }

                // радиус Земли: на старте целая планета, после ответа приближение к точке пользователя
                val baseR = min(w * 0.40f, h * 0.28f)
                val r = baseR * (1f + 1.35f * z)
                val cx = w * 0.5f
                val cy = h * (0.44f - 0.10f * z)

                // сигналы поиска: расходящиеся кольца вокруг планеты
                if (phase == GpsPhase.SEARCH) {
                    for (i in 0 until 3) {
                        val p = (t * 0.45f + i / 3f) % 1f
                        val k = 1f - p
                        drawCircle(
                            NeonGreen.copy(alpha = 0.55f * k * k),
                            r * (1.03f + 0.5f * p),
                            Offset(cx, cy),
                            style = Stroke(1.6f * u)
                        )
                    }
                }

                earth.drawGlobe(this, cx, cy, r, 0f, 0f, 0f, 1f, u)

                // яркий пульсирующий маркер на точке пользователя (она в центре после поворота глобуса)
                val mk = ((z - 0.55f) / 0.45f).coerceIn(0f, 1f)
                if (mk > 0f) {
                    val pulse = 0.5f + 0.5f * sin(t * 3.2f)
                    drawCircle(GPS_MARKER.copy(alpha = 0.16f * mk * (0.5f + 0.5f * pulse)), (30f + 14f * pulse) * u, Offset(cx, cy))
                    drawCircle(GPS_MARKER.copy(alpha = 0.30f * mk), 15f * u, Offset(cx, cy))
                }
                earth.drawPin(this, cx, cy, r, 1f, u)
            }

            // предупреждения сверху: подмена спутниковых координат и выключенная геолокация
            if ((!providerOn && attempt > 0) || spoofLevel != 0) {
                Column(
                    Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (spoofLevel != 0) SpoofAlertPlate(lima = spoofLevel == GpsSpoofGuard.LIMA)
                    if (!providerOn) {
                        NeonCard(NeonAmber) {
                            SectionTitle("Геолокация выключена", NeonAmber)
                            HintText("Включите геолокацию в настройках телефона, иначе координаты определить нельзя.")
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                VolumeButton("Открыть настройки", NeonAmber) {
                                    try {
                                        context.startActivity(
                                            Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
                                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        )
                                    } catch (_: Exception) {
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // карточка «Координаты» плавно выезжает снизу
            AnimatedVisibility(
                visible = panelVisible && shownLoc != null,
                modifier = Modifier.align(Alignment.BottomCenter),
                enter = fadeIn(tween(600)) + slideInVertically(tween(700)) { it },
                exit = fadeOut(tween(450)) + slideOutVertically(tween(450)) { it / 3 }
            ) {
                val l = shownLoc
                if (l != null) {
                    val shape = RoundedCornerShape(22.dp)
                    val flag = countryCode?.uppercase(Locale.US)?.takeIf { it.length == 2 && it != "--" }
                        ?.let { WeatherTools.flagEmoji(it) }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 10.dp, end = 10.dp, top = 10.dp, bottom = 10.dp + GPS_BOTTOM_LIFT)
                            .background(Color(0xE6070D1C), shape)
                            .border(1.dp, NeonGreen.copy(alpha = 0.45f), shape)
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) { SectionTitle("Координаты", NeonGreen) }
                            if (flag != null) Text(text = flag, fontSize = 28.sp)
                        }
                        InfoRow("Широта", fmtLat(l.latitude))
                        InfoRow("Долгота", fmtLon(l.longitude))
                        InfoRow("Точность", "±${l.accuracy.toInt()} м")
                        InfoRow("Сигнал", gpsSignalText(l.accuracy), gpsLampColor(l.accuracy))
                        InfoRow("Высота", if (l.hasAltitude()) "${l.altitude.toInt()} м" else "недоступно")
                        if (spoofLevel != 0) InfoRow("Источник", "сеть / последняя достоверная точка", GPS_ALERT)
                        InfoRow(
                            "Адрес",
                            address ?: if (addressDone) "не определён (нужен интернет)" else "определяю…"
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)
                        ) {
                            VolumeButton("поделиться координатами", NeonGreen) {
                                AudioEngine.shareChime()
                                try {
                                    val text = "${fmt6(l.latitude)}, ${fmt6(l.longitude)}" +
                                        "\nhttps://maps.google.com/?q=" + fmt6(l.latitude) + "," + fmt6(l.longitude)
                                    val send = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, text)
                                    }
                                    context.startActivity(
                                        Intent.createChooser(send, "Поделиться координатами")
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                } catch (_: Exception) {
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center
                        ) {
                            VolumeButton("найти заново", NeonAmber) { searchAgain() }
                        }
                    }
                }
            }

            // нижний блок: кнопка на старте и подсказки во время поиска
            val showBottom = phase == GpsPhase.START || phase == GpsPhase.SEARCH || phase == GpsPhase.FAILED
            AnimatedVisibility(
                visible = showBottom,
                modifier = Modifier.align(Alignment.BottomCenter),
                enter = fadeIn(tween(500)),
                exit = fadeOut(tween(250))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 28.dp + GPS_BOTTOM_LIFT),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (phase == GpsPhase.FAILED) {
                        HintText("Позицию определить не удалось. Выйдите на открытое место и попробуйте ещё раз.")
                    }
                    if (phase == GpsPhase.SEARCH) {
                        val acc = location?.accuracy
                        Text(
                            text = if (acc == null) "Ищу координаты…" else "Уточняю позицию: ±${acc.toInt()} м",
                            color = NeonGreen,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Medium,
                            textAlign = TextAlign.Center
                        )
                    } else {
                        VolumeButton("Получить координаты", NeonGreen) { startSearch() }
                    }
                }
            }
        }
    }
}

/** Крупная красная плашка о подмене GNSS (РЭБ «Lima»): шрифт 17–18 sp Bold, плотная заливка, толстая рамка. */
@Composable
private fun SpoofAlertPlate(lima: Boolean) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xF2420A0E), shape)
            .border(2.5.dp, GPS_ALERT, shape)
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = if (lima) "⚠ Координаты умышленно подменены" else "⚠ Координаты GPS подменены",
            color = Color.White,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center
        )
        if (lima) {
            Text(
                text = "Похоже на РЭБ «Lima»",
                color = Color(0xFFFF8A80),
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
        }
        Text(
            text = "Ложные спутниковые данные отброшены: показаны реальные сетевые координаты.",
            color = Color.White.copy(alpha = 0.8f),
            fontSize = 12.sp,
            textAlign = TextAlign.Center
        )
    }
}
