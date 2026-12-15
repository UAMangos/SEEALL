package com.invisible.app.ui.screens

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.activity.compose.BackHandler
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp as colorLerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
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
import com.invisible.app.audio.MusicPulse
import com.invisible.app.ui.theme.neonColor
import com.invisible.app.data.system.WeatherTools
import com.invisible.app.ui.components.HintText
import com.invisible.app.ui.components.InfoRow
import com.invisible.app.ui.components.NeonCard
import com.invisible.app.ui.components.PermissionGate
import com.invisible.app.ui.components.ScreenScaffold
import com.invisible.app.ui.components.SectionTitle
import com.invisible.app.ui.components.StationLayout
import com.invisible.app.ui.components.StationView3D
import com.invisible.app.ui.theme.NeonAmber
import com.invisible.app.ui.theme.NeonGreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh
import kotlin.random.Random
import androidx.compose.ui.graphics.drawscope.translate
import com.invisible.app.data.system.GeoCountry
import com.invisible.app.data.system.GeoPoly
import com.invisible.app.data.system.GeoSet
import com.invisible.app.data.system.GpsGeo
import com.invisible.app.data.system.GpsGeoData
import com.invisible.app.data.system.GpsSpoofGuard
import kotlinx.coroutines.launch
import kotlin.math.acos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.asin

private fun fmt6(v: Double): String = String.format(Locale.US, "%.6f", v)

/** Широта/долгота для показа: 50.450100° N, 30.523400° E. */
private fun fmtLat(v: Double): String = String.format(Locale.US, "%.6f° %s", kotlin.math.abs(v), if (v >= 0) "N" else "S")

private fun fmtLon(v: Double): String = String.format(Locale.US, "%.6f° %s", kotlin.math.abs(v), if (v >= 0) "E" else "W")

/** «Получить Ваши координаты»: анимация сигналов ровно 7 секунд (длительность AudioEngine.playGpsExchange1()). */
private const val LINK1_MS = 7000

/** «Повторить сигнал на землю»: большая анимация ровно 25 секунд (длительность AudioEngine.playGpsExchange2()). */
private const val CHAOS_MS = 25000L

/** Окно с координатами висит ровно 8 секунд и затем плавно исчезает само. */
private const val PANEL_MS = 8000L

/** Сценарий экрана: стартовая кнопка → сигнал 7 с → поворот и зум к флагу → окно 8 с → кнопка повтора → шоу 25 с → ... */
private enum class GpsPhase { START, LINKING, REVEAL, PANEL, REPEAT, FAILED }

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

/** Длительность плавного затухания звука космического шоу при выходе с экрана GPS. */
private const val GPS_EXIT_FADE_MS = 400L

@Composable
fun GpsSonarScreen(onBack: () -> Unit) {
    // выход из экрана в любой момент (кнопка «Назад», системный жест, уход с экрана): звук шоу плавно гаснет за 400 мс,
    // дальше главный экран сам продолжает свой сценарий и фоновую музыку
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
            text = "Ложные спутниковые данные отброшены: показаны сетевые координаты или последняя достоверная точка.",
            color = Color.White.copy(alpha = 0.8f),
            fontSize = 12.sp,
            textAlign = TextAlign.Center
        )
    }
}

/** Последняя известная сетевая точка: опора для проверки скачка сырого GPS. */
@SuppressLint("MissingPermission")
private fun lastNetworkFix(lm: LocationManager): Location? = try {
    lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
} catch (_: Exception) {
    null
}

@SuppressLint("MissingPermission")
@Composable
private fun GpsContent() {
    val context = LocalContext.current
    val lm = remember { context.getSystemService(Context.LOCATION_SERVICE) as LocationManager }

    var location by remember { mutableStateOf<Location?>(null) }
    var address by remember { mutableStateOf<String?>(null) }
    var addressDone by remember { mutableStateOf(false) }
    var countryCode by remember { mutableStateOf<String?>(null) }
    var providerOn by remember { mutableStateOf(true) }

    // детектор подмены GNSS: 0 — нет, 1 — подмена, 2 — почерк РЭБ «Lima»; ложные точки в location не попадают
    val spoofGuard = remember { GpsSpoofGuard(context) }
    var spoofLevel by remember { mutableIntStateOf(0) }
    // когда сырой GPS_PROVIDER (или Fused/Network) последний раз отдал подменную точку, elapsedRealtime, мс
    val spoofSeenMs = remember { longArrayOf(0L) }

    // границы стран и столицы (assets), читаются в фоне
    var geo by remember { mutableStateOf<GpsGeoData?>(null) }
    // страна, в которой стоит пользователь (определяется по своим же контурам, без интернета)
    var ownIso by remember { mutableStateOf<String?>(null) }

    // 0 — стартовый экран; > 0 — номер запуска анимации
    var attempt by remember { mutableIntStateOf(0) }
    // 1 — первый обмен сигналами (7 с), 2 — большое шоу «триангуляция» (25 с)
    var linkMode by remember { mutableIntStateOf(1) }
    var phase by remember { mutableStateOf(GpsPhase.START) }
    // 1 — один спутник без станции, шоу 10 с; 2 — по кнопке «повторить сигнал на землю»: станция и вылет спутников; по окончании возврат к 1
    var scenario by remember { mutableIntStateOf(1) }
    var revealCount by remember { mutableIntStateOf(0) }
    var markerOn by remember { mutableStateOf(false) }
    var panelVisible by remember { mutableStateOf(false) }
    // координаты найдены (точность достаточная) — шоу может идти к лазеру; giveUp — найти не удалось; showEnded — шоу доиграло
    var fixOk by remember { mutableStateOf(false) }
    var giveUp by remember { mutableStateOf(false) }
    var showEnded by remember { mutableStateOf(false) }
    // касание экрана при открытой карточке «Координаты» — досрочное закрытие (тайминги шоу не меняются)
    var panelTapClose by remember { mutableStateOf(false) }
    val linking = phase == GpsPhase.LINKING

    // 0 — Земля свободно вращается; 1 — столица страны смотрит на нас
    val lockT = remember { Animatable(0f) }
    // 0 — вся планета; 1 — приближение до границ государства
    val zoomT = remember { Animatable(0f) }

    fun startLink(mode: Int, keepLocation: Boolean, sc: Int) {
        scenario = sc
        if (!keepLocation) {
            location = null
            address = null
            countryCode = null
            ownIso = null
            addressDone = false
        }
        panelVisible = false
        markerOn = false
        fixOk = keepLocation && location != null
        giveUp = false
        showEnded = false
        linkMode = mode
        phase = GpsPhase.LINKING
        attempt += 1
    }

    LaunchedEffect(Unit) {
        geo = withContext(Dispatchers.Default) { GpsGeo.load(context) }
    }

    // Проверяем, включена ли геолокация в системе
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

    // Параллельная подписка на сырой спутниковый провайдер LocationManager.GPS_PROVIDER: он первым показывает подмену
    // РЭБ «Lima», даже когда Fused/Network отдают настоящие координаты. Координаты карточки он не меняет — только плашка.
    // Ключ providerOn: если геолокацию выключили и включили, подписка на сырой GPS_PROVIDER создаётся заново.
    DisposableEffect(providerOn) {
        val rawListener = object : LocationListenerCompat {
            override fun onLocationChanged(loc: Location) {
                val ageMs = (android.os.SystemClock.elapsedRealtimeNanos() - loc.elapsedRealtimeNanos) / 1_000_000L
                if (ageMs > 90_000L) return
                val verdict = spoofGuard.checkRaw(loc, lastNetworkFix(lm))
                if (verdict != GpsSpoofGuard.OK) {
                    spoofLevel = verdict
                    spoofSeenMs[0] = android.os.SystemClock.elapsedRealtime()
                } else if (ageMs <= 10_000L) {
                    // настоящая свежая спутниковая точка — подмена закончилась
                    spoofLevel = 0
                }
            }
        }
        try {
            if (lm.allProviders.contains(LocationManager.GPS_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, rawListener, Looper.getMainLooper())
                // свежая последняя спутниковая точка проверяется сразу, не дожидаясь следующего обновления
                lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)?.let { rawListener.onLocationChanged(it) }
            }
        } catch (_: Exception) {
        }
        onDispose {
            try {
                lm.removeUpdates(rawListener)
            } catch (_: Exception) {
            }
        }
    }

    // плашка подмены гаснет сама, если подменных спутниковых точек не было 20 секунд (например, спутников нет)
    LaunchedEffect(Unit) {
        while (true) {
            delay(2000)
            if (spoofLevel != 0 && android.os.SystemClock.elapsedRealtime() - spoofSeenMs[0] > 20_000L) spoofLevel = 0
        }
    }

    // Подписка на обновления координат — только после нажатия кнопки
    DisposableEffect(attempt) {
        if (attempt == 0) return@DisposableEffect onDispose { }
        val accept: (Location) -> Unit = { loc ->
            val ageMs = (android.os.SystemClock.elapsedRealtimeNanos() - loc.elapsedRealtimeNanos) / 1_000_000L
            // устаревшая «последняя известная» позиция (минуты и часы назад) не показывается как ваши координаты
            if (ageMs <= 90_000L) {
                val rawGps = loc.provider == LocationManager.GPS_PROVIDER
                val rawVerdict = if (rawGps) spoofGuard.checkRaw(loc, lastNetworkFix(lm)) else GpsSpoofGuard.OK
                val verdict = if (rawVerdict != GpsSpoofGuard.OK) rawVerdict else spoofGuard.check(loc)
                if (verdict != GpsSpoofGuard.OK) {
                    // подмена: ложные координаты, высоту, скорость и курс не используем ни для основной точки, ни для экрана «Погода»;
                    // остаются сетевые координаты (NETWORK_PROVIDER) или последняя достоверная точка
                    spoofLevel = verdict
                    spoofSeenMs[0] = android.os.SystemClock.elapsedRealtime()
                } else {
                    val fromNet = loc.provider == LocationManager.NETWORK_PROVIDER
                    // подмену снимает только свежая достоверная точка сырого GPS_PROVIDER: Fused/Network настоящие и при подмене спутников
                    if (rawGps && ageMs <= 10_000L) spoofLevel = 0
                    // общая точка для экрана «Погода»: только достаточно точные позиции (не грубая сеть)
                    if (loc.accuracy <= 150f) com.invisible.app.data.system.GpsFixStore.publish(loc)
                    val cur = location
                    val curAge = if (cur == null) Long.MAX_VALUE
                    else (android.os.SystemClock.elapsedRealtimeNanos() - cur.elapsedRealtimeNanos) / 1_000_000L
                    // при подмене устаревшую точку заменяет реальная сетевая, какой бы грубой она ни была
                    val netReplacesStale = spoofLevel != 0 && fromNet && curAge > 20_000L
                    // точнее — заменяем; хуже — только если прежняя позиция уже устарела (человек мог переместиться)
                    if (cur == null || loc.accuracy <= cur.accuracy + 5f ||
                        (curAge > 20_000L && loc.accuracy <= maxOf(cur.accuracy * 3f, 60f)) || netReplacesStale
                    ) {
                        location = loc
                    }
                }
            }
        }
        val listener = object : LocationListenerCompat {
            override fun onLocationChanged(loc: Location) = accept(loc)
        }
        val fused = try {
            LocationServices.getFusedLocationProviderClient(context)
        } catch (_: Throwable) {
            null
        }
        val fusedCallback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                result.lastLocation?.let(accept)
            }
        }
        try {
            val req = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000L)
                .setMinUpdateIntervalMillis(500L)
                .build()
            fused?.requestLocationUpdates(req, fusedCallback, Looper.getMainLooper())
            fused?.lastLocation?.addOnSuccessListener { l -> if (l != null && location == null) accept(l) }
        } catch (_: Throwable) {
        }
        try {
            val providers = lm.allProviders
            for (p in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
                if (providers.contains(p)) {
                    lm.requestLocationUpdates(p, 1000L, 0f, listener, Looper.getMainLooper())
                }
            }
            if (location == null) {
                (lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                    ?: lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER))?.let(accept)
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

    // Ждём координаты: достаточно точные (до 50 м) или любые после 14 с; не нашли за 35 с — сдаёмся
    LaunchedEffect(attempt) {
        if (attempt == 0 || fixOk) return@LaunchedEffect
        val w0 = System.currentTimeMillis()
        while (true) {
            val el = System.currentTimeMillis() - w0
            val l = location
            if (l != null && (l.accuracy <= 50f || el > 14000L)) {
                fixOk = true
                break
            }
            if (el > 35000L) {
                giveUp = true
                break
            }
            delay(200)
        }
    }

    // Анимация + звук.
    // Режим 1: ровно 7 с (playGpsExchange1); если координат ещё нет, сигнал продолжает идти.
    // Режим 2: ровно 25 с (playGpsExchange2): зов главного спутника, прилёт двух, круги сигналов, точка, лазер, флаг.
    LaunchedEffect(attempt) {
        if (attempt == 0) return@LaunchedEffect
        val mode = linkMode
        val t0 = System.currentTimeMillis()
        if (mode == 2) {
            // сценарий 1 идёт 10 секунд, сценарий 2 — 18 с сцена + 2 с приближение (20 с); музыка по длине совпадает со шоу
            if (scenario == 2) {
                // шоу 33.4 с + карточка; пик музыки (20.17 с от её начала) совпадает с лазером и вибрацией на 27.9 с шоу
                launch { delay(GPS_S2_MUSIC_DELAY_MS); AudioEngine.playGpsScan2() }
            } else AudioEngine.playGpsScan1()
            // шоу само ждёт координаты (крутит поиск), поэтому ждём его конца, а не фиксированное время
            val w1 = System.currentTimeMillis()
            while (!showEnded && System.currentTimeMillis() - w1 < 75_000L) delay(50)
            // Земля уже смотрит на точку пользователя: закрепляем, чтобы после шоу не было рывка
            lockT.snapTo(1f)
        } else {
            AudioEngine.playGpsExchange1()
            delay(LINK1_MS.toLong())
            var nextPulse = LINK1_MS.toLong()
            while (true) {
                val el = System.currentTimeMillis() - t0
                val l = location
                if (l != null && (l.accuracy <= 50f || el > 14000L)) break
                if (el > 27000L) break
                if (el >= nextPulse) {
                    AudioEngine.playGpsExchange1()
                    nextPulse += LINK1_MS
                }
                delay(200)
            }
        }
        revealCount += 1
    }

    // Страна пользователя по собственным контурам (работает без интернета)
    val key = location?.let { String.format(Locale.US, "%.4f,%.4f", it.latitude, it.longitude) }
    LaunchedEffect(key, geo) {
        val loc = location
        val g = geo
        if (loc != null && g != null) {
            ownIso = withContext(Dispatchers.Default) {
                g.fine.countryNear(loc.longitude.toFloat(), loc.latitude.toFloat(), 1.0f)?.iso
            }
        }
    }

    // Адрес через Geocoder (нужен интернет)
    LaunchedEffect(key) {
        val loc = location
        if (loc != null) {
            addressDone = false
            val g = withContext(Dispatchers.IO) { geocode(context, loc.latitude, loc.longitude) }
            address = g?.first
            countryCode = g?.second
            addressDone = true
        }
    }

    // Страна флага: сначала собственные контуры, затем код от Geocoder
    val iso: String? = (ownIso ?: countryCode)?.uppercase(Locale.US)?.takeIf { location != null && it.length == 2 && it != "--" }
    val country: GeoCountry? = iso?.let { geo?.fine?.byIso?.get(it) }
    val flag = iso?.let { WeatherTools.flagEmoji(it) }

    // Координаты получены: Земля поворачивается к столице, приближается до границ страны, ставится флаг, окно на 8 секунд
    LaunchedEffect(revealCount) {
        if (revealCount == 0) return@LaunchedEffect
        if (location == null) {
            phase = GpsPhase.FAILED
            return@LaunchedEffect
        }
        phase = GpsPhase.REVEAL
        // даём шансу определиться стране (контуры и Geocoder), но не дольше 1.2 с
        var waited = 0
        while (waited < 1200 && geo != null && ownIso == null && countryCode == null && addressDone.not()) {
            delay(100)
            waited += 100
        }
        // ждём указанное время или касания экрана (досрочное закрытие карточки)
        suspend fun holdPanel(ms: Long) {
            val t0 = System.currentTimeMillis()
            while (!panelTapClose && System.currentTimeMillis() - t0 < ms) delay(40)
        }
        // «повторить сигнал на землю»: Земля приближается 2.5 с (27.5–30 с шоу), карточка выезжает во время приближения и висит 5 с (30–35 с)
        val quick = scenario == 2
        val j1 = launch { lockT.animateTo(1f, tween(if (quick) 600 else 1800, easing = FastOutSlowInEasing)) }
        val j2 = launch {
            delay(if (quick) 0L else 1500L)
            zoomT.animateTo(1f, tween(if (quick) 2500 else 2600, easing = FastOutSlowInEasing))
        }
        if (quick) {
            delay(700)
            markerOn = true
            panelTapClose = false
            panelVisible = true
            phase = GpsPhase.PANEL
            // приближение Земли идёт, пока касание не закроет карточку раньше времени
            while (!panelTapClose && (j1.isActive || j2.isActive)) delay(30)
            j1.cancel()
            j2.cancel()
            holdPanel(GPS_S2_PANEL_MS)
        } else {
            j1.join()
            j2.join()
            markerOn = true
            delay(900)
            panelTapClose = false
            panelVisible = true
            phase = GpsPhase.PANEL
            holdPanel(PANEL_MS)
        }
        panelVisible = false
        delay(500)
        phase = GpsPhase.REPEAT
        scenario = 1
        val j3 = launch { zoomT.animateTo(0f, tween(1600, easing = FastOutSlowInEasing)) }
        val j4 = launch { lockT.animateTo(0f, tween(1900, easing = FastOutSlowInEasing)) }
        j3.join()
        j4.join()
    }

    // Новый запуск анимации — Земля снова целиком и свободно вращается
    LaunchedEffect(linking) {
        if (linking) {
            val a = launch { zoomT.animateTo(0f, tween(700)) }
            lockT.animateTo(0f, tween(700))
            a.join()
        }
    }

    val flagScaleState = animateFloatAsState(
        targetValue = if (flag != null) 1f else 0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow),
        label = "flagScale"
    )
    val markerState = animateFloatAsState(
        targetValue = if (markerOn) 1f else 0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow),
        label = "marker"
    )
    val shiftState = animateFloatAsState(
        targetValue = if (panelVisible) 1f else 0f,
        animationSpec = tween(900),
        label = "shift"
    )

    val loc = location
    val failed = phase == GpsPhase.FAILED
    val userPos = loc?.let { Pair(it.longitude.toFloat(), it.latitude.toFloat()) }
    // флаг стоит строго на ваших координатах (раньше он ставился на столицу страны)
    val flagPos: Pair<Float, Float>? = userPos
    val zoomAlpha = country?.halfExtent ?: 0.09f
    val cfgH = LocalConfiguration.current.screenHeightDp.dp

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val boxH = if (constraints.hasBoundedHeight) maxHeight else (cfgH - 96.dp).coerceAtLeast(360.dp)

        Box(
            Modifier
                .fillMaxWidth()
                .height(boxH)
                // касание в любом месте (карта, карточка мимо кнопки): кнопка «поделиться» забирает свой тап сама
                .pointerInput(panelVisible) {
                    if (panelVisible) detectTapGestures { panelTapClose = true }
                }
        ) {
            SatelliteEarthView(
                linking = linking,
                linkMode = linkMode,
                scenario = scenario,
                stationWarm = phase == GpsPhase.REVEAL || phase == GpsPhase.PANEL || phase == GpsPhase.REPEAT,
                runId = attempt,
                shift = { shiftState.value },
                lockT = { lockT.value },
                zoomT = { zoomT.value },
                zoomAlpha = zoomAlpha,
                user = userPos,
                flagPos = flagPos,
                countryIso = iso,
                markerT = { markerState.value },
                flag = flag,
                flagScale = { flagScaleState.value },
                geo = geo,
                accuracy = loc?.accuracy,
                failed = failed,
                fixOk = fixOk,
                giveUp = giveUp,
                onShowEnd = { showEnded = true },
                modifier = Modifier.fillMaxSize()
            )

            // предупреждения сверху: выключенная геолокация и подмена спутниковых координат
            if ((!providerOn && attempt > 0) || spoofLevel != 0) {
                Column(
                    Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (spoofLevel != 0) {
                        SpoofAlertPlate(lima = spoofLevel == GpsSpoofGuard.LIMA)
                    }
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

            // Всплывающее окно с координатами (ровно 8 секунд, затем плавно исчезает)
            AnimatedVisibility(
                visible = panelVisible && loc != null,
                modifier = Modifier.align(Alignment.BottomCenter),
                enter = fadeIn(tween(600)) + slideInVertically(tween(700)) { it },
                exit = fadeOut(tween(450)) + slideOutVertically(tween(450)) { it / 3 }
            ) {
                val l = location
                if (l != null) {
                    val shape = RoundedCornerShape(22.dp)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 10.dp, end = 10.dp, top = 10.dp, bottom = 10.dp + GPS_BUTTONS_LIFT)
                            .background(Color(0xE6070D1C), shape)
                            .border(1.dp, NeonGreen.copy(alpha = 0.45f), shape)
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) { SectionTitle("Координаты", NeonGreen) }
                            if (flag != null) {
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = flag,
                                    fontSize = 28.sp,
                                    modifier = Modifier.graphicsLayer {
                                        val s = flagScaleState.value
                                        scaleX = s
                                        scaleY = s
                                        alpha = s.coerceIn(0f, 1f)
                                    }
                                )
                            }
                        }
                        InfoRow("Широта", fmtLat(l.latitude))
                        InfoRow("Долгота", fmtLon(l.longitude))
                        InfoRow("Точность", "±${l.accuracy.toInt()} м")
                        InfoRow("Сигнал", gpsSignalText(l.accuracy), gpsLampColor(l.accuracy, false, false))
                        InfoRow("Высота", if (l.hasAltitude()) "${l.altitude.toInt()} м" else "недоступно")
                        if (spoofLevel != 0) InfoRow("Источник", "сеть / последняя достоверная точка", GPS_ALERT)
                        InfoRow(
                            "Адрес",
                            address ?: if (addressDone) "не определён (нужен интернет)" else "определяю…"
                        )
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally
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
                    }
                }
            }

            // Нижняя кнопка: на старте «получить Ваши координаты», после окна — «повторить сигнал на землю»
            val showBottom = phase == GpsPhase.START || phase == GpsPhase.FAILED || phase == GpsPhase.REPEAT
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
                        .padding(bottom = 28.dp + GPS_BUTTONS_LIFT),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (failed) {
                        HintText("Позицию определить не удалось. Выйдите на открытое место и попробуйте ещё раз.")
                    }
                    if (phase == GpsPhase.REPEAT) {
                        VolumeButton(
                            text = "повторить сигнал на землю",
                            color = GPS_ORANGE
                        ) {
                            startLink(mode = 2, keepLocation = true, sc = 2)
                        }
                    } else {
                        VolumeButton(
                            text = "получить Ваши координаты",
                            color = NeonGreen
                        ) {
                            startLink(mode = 2, keepLocation = false, sc = 1)
                        }
                    }
                }
            }
        }
    }
}

// ============================================================================
//  Сцена: объёмная Земля, большие спутники, живые сигналы
// ============================================================================

/** На сколько блок кнопок поднят над нижним краем (только отступы, Земля и сценарии не затронуты). */
private val GPS_BUTTONS_LIFT = 64.dp

private val GPS_CYAN = Color(0xFF5CE0E8)
/** Красное предупреждение о подмене GNSS. */
private val GPS_ALERT = Color(0xFFFF4D4D)
/** Кнопка «повторить сигнал на землю»: слегка оранжевая. */
private val GPS_ORANGE = Color(0xFFFF8A33)
private val GPS_VIOLET = Color(0xFFC77DFF)
private val GPS_GOLD = Color(0xFFFFC857)
private val GPS_GREEN = Color(0xFF00FF9D)
private val GPS_PINK = Color(0xFFFF6BD6)
private val GPS_SAT_COLORS = listOf(GPS_CYAN, GPS_VIOLET, GPS_GOLD, GPS_GREEN, GPS_PINK)

/** Размер спутника: единица модели в долях радиуса Земли (весь спутник с панелями шире примерно в 2.9 раза). */
private const val GPS_SAT_SZ = 0.20f

/**
 * Земля и объёмные спутники на Canvas (см. [drawGpsSatellite3D]): в сценарии 1 один, в сценарии 2 три
 * (главный всегда на орбите напротив станции, два помощника вылетают вверх из люка на верху станции).
 *  - стартовый экран: Земля вращается, спутник летит по орбите над планетой и перед ней, за Землю не заходит;
 *    его можно крутить пальцем; лампа на верхушке мигает цветом точности GPS;
 *  - linkMode 1 (7 с): тарелка шлёт лучи к поверхности: конус света, спиральные лучи, волны;
 *  - linkMode 2 (25 с): спутник делает оборот, раскладывает панели и раскручивает кольца, зависает справа сверху,
 *    луч с тарелки ощупывает поверхность по спирали, круги сужаются к вашей точке, прицел, заряд, лазер, флаг;
 *  - после ответа Земля поворачивается к вашей точке и приближается до границ страны.
 */
@Composable
private fun SatelliteEarthView(
    linking: Boolean,
    linkMode: Int,
    scenario: Int,
    stationWarm: Boolean,
    runId: Int,
    shift: () -> Float,
    lockT: () -> Float,
    zoomT: () -> Float,
    zoomAlpha: Float,
    user: Pair<Float, Float>?,
    flagPos: Pair<Float, Float>?,
    countryIso: String?,
    markerT: () -> Float,
    flag: String?,
    flagScale: () -> Float,
    geo: GpsGeoData?,
    accuracy: Float?,
    failed: Boolean,
    fixOk: Boolean,
    giveUp: Boolean,
    onShowEnd: () -> Unit,
    modifier: Modifier = Modifier
) {
    val clock = remember { mutableFloatStateOf(0f) }
    val orbit = remember { mutableFloatStateOf(0f) }
    // фактическая скорость орбиты (в начале сценария 2 спутник делает быстрый оборот) и признак запуска сценария 2
    val orbitEff = remember { mutableFloatStateOf(1f / 15f) }
    val s2Flag = remember { mutableStateOf(false) }
    val spin = remember { mutableFloatStateOf(0f) }
    val tw = remember { mutableFloatStateOf(0f) }
    val runStart = remember { mutableFloatStateOf(0f) }
    // главный спутник всегда на орбите; со станции вылетают только помощники (их положение считается по часам шоу)
    // 1 — орбита над диском Земли (сценарий 1), 0 — прежняя орбита (сценарий 2); меняется плавно
    val above = remember { mutableFloatStateOf(1f) }
    // видимость станции: 0 — нет (сценарий 1), 1 — есть (сценарий 2)
    val stationK = remember { mutableFloatStateOf(0f) }
    val scenarioNow by rememberUpdatedState(scenario)
    val ctxV = LocalContext.current
    val vibrator = remember(ctxV) { gpsVibrator(ctxV) }
    DisposableEffect(vibrator) { onDispose { runCatching { vibrator?.cancel() } } }
    // часы шоу (секунды) и поворот Земли к вашей точке (0..1): шоу не идёт к лазеру, пока координат нет
    val showT = remember { mutableFloatStateOf(0f) }
    val lockV = remember { mutableFloatStateOf(0f) }
    val runNow by rememberUpdatedState(runId)
    val fixNow by rememberUpdatedState(fixOk)
    val giveUpNow by rememberUpdatedState(giveUp)
    val endNow by rememberUpdatedState(onShowEnd)

    val orbitSpeed by animateFloatAsState(
        if (linking && linkMode == 1) 0.20f else 1f / 15f, tween(700), label = "orbitSpeed"
    )
    val speedNow by rememberUpdatedState(orbitSpeed)
    val modeNow by rememberUpdatedState(linkMode)
    val linkingNow by rememberUpdatedState(linking)
    val glowOn by animateFloatAsState(if (linking) 1f else 0f, tween(500), label = "glowOn")
    val sigOn by animateFloatAsState(if (linking) 1f else 0f, tween(600), label = "sigOn")

    // фаза вращения колец и панелей: накапливается, поэтому скорость меняется плавно, без скачков
    val ringPh = remember { mutableFloatStateOf(0f) }
    // 0 — поворот пальцем по горизонтали, 1 — по вертикали, 2 и 3 — их скорость (инерция), 4 — палец на экране
    val drag = remember { FloatArray(5) }

    // лампа на спутнике: цвет и частота мигания показывают точность GPS
    val lampColor by animateColorAsState(gpsLampColor(accuracy, linking, failed), tween(450), label = "lamp")
    val lampRate = gpsLampRate(accuracy, linking, failed)

    LaunchedEffect(Unit) {
        var last = 0L
        var seenRun = -1
        var endSent = true
        var preroll = false
        var heroO0 = 0f
        var heroT = 0f
        while (true) {
            withFrameNanos { t ->
                if (last != 0L) {
                    val dt = ((t - last) / 1_000_000_000f).coerceAtMost(0.1f)
                    clock.floatValue += dt
                    // сценарий 2: в первые ~2 с главный спутник делает полный оборот по орбите, скорость плавно падает
                    val s2Show = s2Flag.value && modeNow == 2 && linkingNow
                    if (s2Show && heroT < GPS_HERO_END_S) {
                        // облёт Земли с замедленным пролётом перед экраном: фаза орбиты считается от точки старта шоу
                        val prevU = gpsHeroOrbit(heroO0, heroT)
                        heroT += dt
                        val u = gpsHeroOrbit(heroO0, heroT)
                        orbitEff.floatValue = if (dt > 0f) (u - prevU) / dt else speedNow
                        orbit.floatValue = u - kotlin.math.floor(u)
                    } else {
                        // после пролёта главный спутник уходит в боевую позицию, орбита тихо идёт дальше (она ему уже не нужна)
                        val orbSpd = if (s2Show && showT.floatValue < GPS_S2_HOVER_OFF) 0.10f else speedNow
                        orbitEff.floatValue = orbSpd
                        orbit.floatValue = (orbit.floatValue + dt * orbSpd) % 1f
                    }
                    spin.floatValue = (spin.floatValue + dt / 42f) % 1f
                    tw.floatValue = (tw.floatValue + dt / 2.4f) % 1f
                    // в шоу кольца раскручиваются, потом плавно успокаиваются
                    // часы шоу: при каждом запуске с нуля; пока координат нет или Земля ещё не повернулась к вам,
                    // шоу «крутит» поиск на месте, затем идёт дальше к лазеру
                    if (seenRun != runNow) {
                        seenRun = runNow
                        heroO0 = orbit.floatValue
                        heroT = 0f
                        showT.floatValue = 0f
                        lockV.floatValue = 0f
                        endSent = false
                        s2Flag.value = scenarioNow == 2
                        // сценарий 2 начинается сразу: оборот спутника, затем прилёт станции (всё по шкале шоу)
                        preroll = false
                    }
                    if (preroll && above.floatValue <= 0.01f && stationK.floatValue >= 0.99f) preroll = false
                    // сценарий 1: те же 25 секунд сценария проходят за 10
                    val showRate = if (!s2Flag.value) GPS_S1_RATE else gpsS2Rate(showT.floatValue)
                    var st = showT.floatValue + (if (preroll) 0f else dt * showRate)
                    val prevSt = showT.floatValue
                    if (linkingNow && modeNow == 2) {
                        if (fixNow && st >= 1.5f) lockV.floatValue = min(1f, lockV.floatValue + dt * showRate / 3.0f)
                        val ready = fixNow && lockV.floatValue >= 0.999f
                        if (giveUpNow && !ready) {
                            st = max(st, 24f)
                        } else if (!ready && st > GPS_HOLD_END) {
                            st -= GPS_HOLD_LEN
                        }
                        if (st >= GPS_SHOW_S && !endSent) {
                            endSent = true
                            endNow()
                        }
                    }
                    // вибрация только в момент, когда луч попал в Землю (на наведении и зарядке вибрации нет)
                    if (linkingNow && modeNow == 2 && !preroll && !giveUpNow && st - prevSt < 0.5f) {
                        if (prevSt < GPS_HIT_T && st >= GPS_HIT_T) gpsVibrate(vibrator, GPS_VIB_HIT_T, GPS_VIB_HIT_A)
                        // звук вызова станции: глубокий гиперпространственный импульс в момент луча вызова
                        if (s2Flag.value && prevSt < GPS_CALL_T && st >= GPS_CALL_T) AudioEngine.playGpsStationCall()
                    }
                    showT.floatValue = st
                    // после шоу главный спутник возвращается к орбите с левой стороны экрана
                    if (s2Flag.value && prevSt < GPS_S2_HOVER_OFF && st >= GPS_S2_HOVER_OFF) orbit.floatValue = 0.5f
                    val ts = st
                    above.floatValue = if (scenarioNow == 1) min(1f, above.floatValue + dt / 1.7f)
                    else max(0f, above.floatValue - dt / 1.7f)
                    stationK.floatValue = if (scenarioNow == 1) max(0f, stationK.floatValue - dt / 0.6f)
                    else min(1f, stationK.floatValue + dt / 1.4f)
                    val spinRate = if (modeNow == 2 && ts >= 0f) {
                        0.55f + 2.6f * gpsSmooth((ts - 0.2f) / 1.5f) * (1f - gpsSmooth((ts - 21.5f) / 2.5f))
                    } else if (linkingNow) 1.3f else 0.55f
                    ringPh.floatValue = (ringPh.floatValue + dt * spinRate) % 314.159f
                    // поворот пальцем: после отпускания спутник доворачивается по инерции и плавно возвращается
                    if (drag[4] < 0.5f) {
                        drag[0] += drag[2] * dt
                        drag[1] += drag[3] * dt
                        val damp = exp(-1.6f * dt)
                        drag[2] *= damp
                        drag[3] *= damp
                        drag[0] *= exp(-0.22f * dt)
                        drag[1] *= exp(-0.90f * dt)
                    }
                }
                last = t
            }
        }
    }

    // начало каждого запуска: «секундомер» шоу обнуляется
    LaunchedEffect(runId) {
        runStart.floatValue = clock.floatValue
    }

    val stars = remember {
        val rnd = Random(11)
        List(170) {
            floatArrayOf(rnd.nextFloat(), rnd.nextFloat(), 0.4f + rnd.nextFloat() * 1.3f, rnd.nextFloat(), rnd.nextFloat())
        }
    }
    val flagPaint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = android.graphics.Paint.Align.CENTER
        }
    }

    // динамический план: пока станция на орбите (угол справа сверху), она ЗА Землёй; при подлёте к экрану выходит ПЕРЕД Землёй
    val linkModeNow by rememberUpdatedState(linkMode)
    val stationFront by remember {
        derivedStateOf { linkModeNow == 2 && gpsStationClose(showT.floatValue) > GPS_STATION_FRONT_T }
    }
    Box(modifier = modifier) {
    if (GPS_STATION_3D && (scenario == 2 || stationWarm)) {
        StationView3D(
            clock = { clock.floatValue },
            beacon = { gpsHelpersOut(showT.floatValue) },
            alpha = { stationK.floatValue * gpsStationFade(if (linkMode == 2) showT.floatValue else -1f) * (1f - gpsSmooth(zoomT() * 2.5f)) },
            slide = { gpsStationSlide(if (linkMode == 2) showT.floatValue else -1f) * GPS_SLIDE_W },
            scale = { gpsStationScale(if (linkMode == 2) showT.floatValue else -1f) },
            lift = { gpsStationLift(if (linkMode == 2) showT.floatValue else -1f) },
            yaw = { gpsStationYaw(if (linkMode == 2) showT.floatValue else -1f) },
            modifier = Modifier.fillMaxSize().zIndex(if (stationFront) 2f else 0f)
        )
    }
    Canvas(
        modifier = Modifier.fillMaxSize().zIndex(1f).pointerInput(Unit) {
            detectDragGestures(
                onDragStart = {
                    drag[4] = 1f
                    drag[2] = 0f
                    drag[3] = 0f
                },
                onDragEnd = { drag[4] = 0f },
                onDragCancel = { drag[4] = 0f }
            ) { change, amount ->
                change.consume()
                drag[0] += amount.x * 0.012f
                drag[1] = (drag[1] + amount.y * 0.012f).coerceIn(-1.1f, 1.1f)
                drag[2] = amount.x * 0.012f * 55f
                drag[3] = amount.y * 0.012f * 55f
            }
        }
    ) {
        // лёгкая тряска экрана в момент попадания лазера
        val tShow = showT.floatValue
        var shX = 0f
        var shY = 0f
        if (linkMode == 2 && tShow >= GPS_HIT_T && tShow < GPS_HIT_T + 0.35f) {
            val kq = 1f - (tShow - GPS_HIT_T) / 0.35f
            val amp = 4.dp.toPx() * kq * kq
            shX = amp * sin(clock.floatValue * 52f)
            shY = amp * cos(clock.floatValue * 44f)
        }
        val ck = clock.floatValue
        val style = GpsSatStyle(
            yaw = 0.55f * sin(ck * 0.42f) + drag[0],
            pitch = 0.20f * sin(ck * 0.31f + 1f) + drag[1],
            roll = 0.10f * sin(ck * 0.37f),
            ringPh = ringPh.floatValue,
            lamp = lampColor,
            lampRate = lampRate
        )
        translate(shX, shY) {
            drawSpace(
                orbit = orbit.floatValue,
                spinDeg = spin.floatValue * 360f,
                tw = tw.floatValue,
                clock = ck,
                t = showT.floatValue,
                mode = linkMode,
                sigOn = sigOn,
                glowOn = glowOn,
                shift = shift(),
                lockT = lockT(),
                zoomT = zoomT(),
                zoomAlpha = zoomAlpha,
                user = user,
                flagPos = flagPos,
                countryIso = countryIso,
                markerT = markerT(),
                flag = flag,
                flagScale = flagScale(),
                flagPaint = flagPaint,
                stars = stars,
                geo = geo,
                sat = style,
                orbitRate = orbitEff.floatValue,
                s2Run = s2Flag.value,
                showLockV = lockV.floatValue,
                above = above.floatValue,
                stationK = stationK.floatValue
            )
        }
    }
    }
}

// ---------------------------------------------------------------- траектория спутника

private val GPS_DEG = (PI / 180.0).toFloat()

private fun gpsLerp(a: Offset, b: Offset, t: Float): Offset =
    Offset(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t)

/**
 * Один спутник. Его орбита — наклонный эллипс, смещённый вверх от центра Земли: дальняя дуга идёт НАД диском,
 * ближняя проходит перед планетой. Спутник никогда не заходит за Землю и всегда виден целиком
 * (координаты в радиусах Земли: x вправо, y вниз, z к зрителю).
 */
private fun gpsOrbitPos(orbit: Float, above: Float = 0f): GpsV3 {
    val a = orbit * 2f * PI.toFloat()
    // сценарий 2: широкая орбита проходит выше атмосферы Земли по бокам и сзади (спутник масштаба 1.4 не заходит на край планеты),
    // а передняя дуга идёт прямо перед Землёй: там главный спутник делает «геройский пролёт»
    val x = 1.25f * cos(a)
    val y = -0.95f + 0.95f * sin(a)
    val p = -0.15f
    val old = GpsV3(x * cos(p) - y * sin(p), x * sin(p) + y * cos(p), sin(a))
    if (above <= 0f) return old
    // сценарий 1: невысокая дуга целиком над диском Земли: границы стран и сам спутник видны чётко и не пересекаются
    val nx = 1.00f * cos(a)
    val ny = -1.52f + 0.14f * sin(a) - 0.06f * cos(a)
    val k = gpsSmooth(above)
    return GpsV3(old.x + (nx - old.x) * k, old.y + (ny - old.y) * k, old.z + (sin(a) - old.z) * k)
}

/** Длина шоу, секунд (совпадает с CHAOS_MS и с длиной музыки playGpsExchange2). */
private const val GPS_SHOW_S = 25f

/** Сценарий 1: часы шоу идут в 2.5 раза быстрее (25 с → 10 с), музыка AudioEngine.playGpsScan1() ровно 10 с. */
private const val GPS_S1_RATE = 2.5f

/**
 * Сценарий 2 («повторить сигнал на землю», станция и три спутника): 25 секунд шкалы шоу проходят за 33.4 с реального
 * времени неравномерно (секунды шкалы → секунды на экране):
 *  1) 0–2.4 → 0.0–6.9 с: облёт Земли, крупный пролёт главного спутника (масштаб 3.8, замедление на 2.0 с в пике) и импульс вызова;
 *  2) 2.4–3.4 → 6.9–9.0: главный уходит в левую боевую позицию, луч вызова станции (3.1 шкалы = 8.4 с);
 *  3) 3.4–5.4 → 9.0–15.2: станция подлетает из глубины к самому экрану (1.5×, 2.0 с), проворачивается вокруг оси (1.2 с),
 *     замирает на 1.5 с и уходит в правый верхний угол (1.5 с);
 *  4) 5.4–9.4 → 15.2–19.9: люк, зонды ныряют на низкую орбиту и сканируют;
 *  5) 9.4–15.8 → 19.9–25.4: триангуляция тремя спутниками;
 *  6) 15.8–19.45 → 25.4–28.9: энергия, вспышка, лазер (19.1 шкалы = 27.9 с), вибрация, флаг;
 *  7) 19.45–25 → 28.9–33.4: зонды возвращаются в люк, люк закрывается, станция растворяется.
 * Дальше шкала идёт со скоростью 1: Земля приближается 2.5 с, карточка «Координаты» висит 5 с (до 32.5 шкалы, GPS_S2_HOVER_OFF).
 * Музыка AudioEngine.playGpsScan2() длится 25.7 с, пик (выстрел лазера и вибрация) на 20.2 с: запуск сдвинут на GPS_S2_MUSIC_DELAY_MS.
 * Звук вызова станции AudioEngine.playGpsStationCall() включается в кадре, когда часы шоу проходят GPS_CALL_T (луч вызова станции).
 */
private fun gpsS2Rate(t: Float): Float = when {
    t < 2.4f -> 2.4f / 6.9f
    t < 3.4f -> 1.0f / 2.1f
    t < GPS_ST_IN1 -> (GPS_ST_IN1 - 3.4f) / 2.0f
    t < GPS_ST_SPIN1 -> (GPS_ST_SPIN1 - GPS_ST_IN1) / 1.2f
    t < GPS_ST_HOLD1 -> (GPS_ST_HOLD1 - GPS_ST_SPIN1) / 1.5f
    t < GPS_ST_MOVE1 -> (GPS_ST_MOVE1 - GPS_ST_HOLD1) / 1.5f
    t < 9.4f -> 6.0f / 7.0f
    t < 15.8f -> 6.4f / 5.5f
    t < GPS_HIT_T -> (GPS_HIT_T - 15.8f) / 2.5f
    t < 19.45f -> (19.45f - GPS_HIT_T) / 1.0f
    t < GPS_SHOW_S -> 5.55f / 4.5f
    else -> 1f
}

/** Станция (шкала шоу): подлёт из глубины к экрану до GPS_ST_IN1 (1.5×), проворот до GPS_ST_SPIN1, заморозка до GPS_ST_HOLD1 (1.5 с), в углу к GPS_ST_MOVE1. */
private const val GPS_ST_IN0 = 3.4f
private const val GPS_ST_IN1 = 4.3f
private const val GPS_ST_SPIN1 = 4.7f
private const val GPS_ST_HOLD1 = 4.8f
private const val GPS_ST_MOVE1 = 5.4f

/** Музыка сценария 2 (25.7 с, пик на 20.2 с) стартует позже, чтобы пик пришёлся на лазер (27.9 с реального времени). */
private const val GPS_S2_MUSIC_DELAY_MS = 7700L

/** Секунда шкалы, когда главный спутник выпускает луч вызова станции (звук AudioEngine.playGpsStationCall). */
private const val GPS_CALL_T = 3.1f

/** Скорость орбиты (оборотов в секунду) в начале сценария 2: один полный оборот примерно за 3.3 с. */
private const val GPS_LAP_SPEED = 0.34f

/** Секунда шкалы, когда главный спутник после шоу отпускает точку зависания и возвращается к орбите (карточка уходит). */
private const val GPS_S2_HOVER_OFF = 32.5f

/** Сколько карточка «Координаты» висит после сценария 2. */
private const val GPS_S2_PANEL_MS = 5000L

/**
 * Окно «ожидания координат»: пока их нет, шоу крутит поиск между этими секундами. Длина окна подобрана так,
 * чтобы луч (угол t * 1.7) делал целое число оборотов и в месте склейки не дёргался.
 */
private const val GPS_HOLD_END = 8.696f
private const val GPS_HOLD_LEN = 3.696f

/** Секунда, когда лазер спутника попадает в вашу точку. */
private const val GPS_HIT_T = 19.1f

/** Точка, где спутник «зависает» на время шоу: справа сверху от Земли, откуда он целится лазером. */
private val GPS_HOVER = GpsV3(0.96f, -1.12f, 0.55f)

/** То же для сценария 1: выше, чтобы спутник не заходил на диск Земли. */
private val GPS_HOVER_ABOVE = GpsV3(0.85f, -1.55f, 0.50f)

/** Спутник состояние: положение и масштаб (дальше — чуть меньше, ближе — чуть крупнее). */
private class GpsSat(val v: GpsV3, val sc: Float)

/** Насколько спутник ушёл с орбиты к точке «огня» на секунде t шоу. */
private fun gpsHoverK(t: Float, s2: Boolean = false): Float =
    if (t < 0f) 0f
    else if (s2) gpsSmooth((t - 2.4f) / 0.9f) * (1f - gpsSmooth((t - GPS_S2_HOVER_OFF) / 2.4f))
    else gpsSmooth((t - 1.8f) / 2.4f) * (1f - gpsSmooth((t - 21.8f) / 2.4f))

private fun gpsSatAtH(orbit: Float, t: Float, above: Float, hover: GpsV3, hoverAbove: GpsV3, s2: Boolean = false): GpsSat {
    val o = gpsOrbitPos(orbit, above)
    val k = gpsHoverK(t, s2)
    val ka = gpsSmooth(above)
    val hx = hover.x + (hoverAbove.x - hover.x) * ka
    val hy = hover.y + (hoverAbove.y - hover.y) * ka
    val hz = hover.z + (hoverAbove.z - hover.z) * ka
    val v = GpsV3(
        o.x + (hx - o.x) * k,
        o.y + (hy - o.y) * k,
        o.z + (hz - o.z) * k
    )
    val sc = 0.86f + 0.24f * (v.z.coerceIn(-1f, 1f) * 0.5f + 0.5f)
    return GpsSat(v, sc)
}

/** Сдвиг фаз трёх спутников на общей орбите (доли оборота): главный и два помощника. */
private val GPS_SAT_PHASE = floatArrayOf(0f, 0.33f, 0.66f)

/**
 * Точки зависания в шоу сценария 2. Станция стоит справа, поэтому главный спутник висит на противоположной
 * стороне (слева сверху), а два помощника вылетают из люка и встают над серединой Земли и правее неё.
 * Индекс 0 здесь — главный для сценария 2; в сценарии 1 он зависает справа (GPS_HOVER, см. [gpsHoverOf]).
 */
private val GPS_HOVERS = arrayOf(
    GpsV3(-0.93f, -1.95f, 0.55f), GpsV3(0.02f, -1.38f, 0.40f), GpsV3(1.28f, -0.98f, 0.50f)
)

/** То же, но выше (чтобы не заходить на диск Земли). */
private val GPS_HOVERS_ABOVE = arrayOf(
    GpsV3(-0.93f, -2.10f, 0.50f), GpsV3(0.02f, -1.55f, 0.40f), GpsV3(1.28f, -1.12f, 0.45f)
)

/** Точка зависания спутника [i]: главный в сценарии 1 справа сверху, по мере появления станции уходит влево. */
private fun gpsHoverOf(i: Int, stationK: Float, above: Boolean): GpsV3 {
    val k = gpsSmooth(stationK)
    val a = if (above) GPS_HOVER_ABOVE else GPS_HOVER
    val b = if (above) GPS_HOVERS_ABOVE[i] else GPS_HOVERS[i]
    if (i != 0) return b
    return GpsV3(a.x + (b.x - a.x) * k, a.y + (b.y - a.y) * k, a.z + (b.z - a.z) * k)
}

/** Цвета лучей помощников (два цвета на каждого из трёх). */
private val GPS_HELPER_C1 = arrayOf(GPS_GOLD, GPS_GREEN)
private val GPS_HELPER_C2 = arrayOf(GPS_PINK, GPS_VIOLET)

/** Люк: насколько выше маячка (в единицах модели станции) находится точка входа/выхода. */
private const val GPS_GATE_ABOVE = -0.22f

/** Масштаб помощника внутри станции и коэффициент его размера относительно главного. */
private const val GPS_SLOT_SCALE = 0.42f
private const val GPS_HELPER_SCALE = 1.0f

private val GPS_RING_CYAN = Color(0xFF00F3FF)
private val GPS_RING_SOFT = Color(0xFFBFEFFF)

/** Угол разворота главного спутника боком при крупном пролёте: 40° (в диапазоне 35–45°). */
private const val GPS_HERO_TURN_RAD = 0.698f

/** 0..1: насколько главный спутник «в крупном пролёте» (масштаб 2.2 → 3.6; боевая позиция 2.1 разворота не даёт). Кривая гладкая, поэтому поворот без рывка. */
private fun gpsHeroTurn(sc: Float): Float = gpsSmooth((sc - 2.2f) / 1.4f)

/** Масштаб главного спутника в сценарии со станцией: 1.4 на дальней и боковых частях орбиты, 3.8 в пике передней дуги (крупный пролёт), 2.1 в боевой позиции. */
private const val GPS_MAIN_FAR = 1.4f
private const val GPS_MAIN_HERO = 3.8f
private const val GPS_MAIN_COMBAT = 2.1f

/** [z] — глубина спутника на орбите (1 — ближе всего к экрану), [hoverK] — насколько он ушёл с орбиты в боевую позицию. */
private fun gpsMainScale(z: Float, hoverK: Float): Float {
    // quintic smootherstep на всю переднюю дугу: спутник вырастает до 3.8 без рывка и так же мягко уменьшается
    val x = ((z + 0.05f) / 1.05f).coerceIn(0f, 1f)
    val f = x * x * x * (x * (x * 6f - 15f) + 10f)
    val orb = GPS_MAIN_FAR + (GPS_MAIN_HERO - GPS_MAIN_FAR) * f
    return orb + (GPS_MAIN_COMBAT - orb) * hoverK
}

// ---------------------------------------------------------------- геройский пролёт главного спутника

/** Длительности участков (реальные секунды от старта шоу): подлёт к передней дуге, вход в неё до пика, выход из дуги. */
private const val GPS_HERO_TA = 1.8f
private const val GPS_HERO_TB = 1.7f
/** Замедленный проход в пике (масштаб 3.8): спутник почти замирает перед экраном на 2.0 с, пока оживают детали. */
private const val GPS_HERO_TS = 2.0f
private const val GPS_HERO_TC = 1.4f
private const val GPS_HERO_END_S = GPS_HERO_TA + GPS_HERO_TB + GPS_HERO_TS + GPS_HERO_TC

/** Скорость орбиты (об/с) в замедленном проходе и его длина по фазе орбиты (0.03 об/с * 2.0 с). */
private const val GPS_HERO_SLOW_V = 0.03f
private const val GPS_HERO_SLOW_D = GPS_HERO_SLOW_V * GPS_HERO_TS

/**
 * Ось корпуса главного спутника (от центра к линзе). Вдали и в боевой позиции — на Землю ([e]); в крупном пролёте
 * плавно поднимается в плоскость экрана («вниз» и чуть к зрителю): видны борт корпуса, раскрытые панели и нижняя линза.
 */
private fun gpsHeroAxis(e: GpsV3, turn: Float, clock: Float): GpsV3 {
    val k = gpsSmooth(turn)
    if (k < 0.001f) return e
    val tx = e.x * 0.45f + 0.10f * sin(clock * 0.6f)
    val ty = 0.82f + e.y * 0.30f
    val tz = 0.55f + 0.06f * sin(clock * 0.5f)
    val tl = max(sqrt(tx * tx + ty * ty + tz * tz), 0.0001f)
    val mx = e.x + (tx / tl - e.x) * k
    val my = e.y + (ty / tl - e.y) * k
    val mz = e.z + (tz / tl - e.z) * k
    val ml = max(sqrt(mx * mx + my * my + mz * mz), 0.0001f)
    return GpsV3(mx / ml, my / ml, mz / ml)
}

private fun gpsHermite(p0: Float, m0: Float, p1: Float, m1: Float, u: Float, len: Float): Float {
    val u2 = u * u
    val u3 = u2 * u
    return (2f * u3 - 3f * u2 + 1f) * p0 + (u3 - 2f * u2 + u) * m0 * len + (-2f * u3 + 3f * u2) * p1 + (u3 - u2) * m1 * len
}

/**
 * Фаза орбиты (обороты, без среза до 0..1) главного спутника на секунде [tau] реального времени шоу, начиная с [o0].
 * Передняя дуга: фаза 0..0.5, её середина (самый близкий к экрану момент) — 0.25. Сначала спутник быстро подлетает
 * к началу дуги, потом заметно замедляется (0.15 → 0.09 об/с), чтобы можно было рассмотреть детали.
 */
private fun gpsHeroOrbit(o0: Float, tau: Float): Float {
    val enter = 0.03f - o0
    val dA = max(enter - kotlin.math.floor(enter), 0.12f)
    val uIn = o0 + dA
    // замедленный проход в пике: середина (фаза uIn + 0.22 — ближайшая точка передней дуги) лежит внутри окна
    val uS0 = uIn + 0.22f - GPS_HERO_SLOW_D * 0.5f
    val uS1 = uS0 + GPS_HERO_SLOW_D
    val uEnd = uS1 + 0.15f - GPS_HERO_SLOW_D * 0.5f
    val t = tau.coerceIn(0f, GPS_HERO_END_S)
    val tB = GPS_HERO_TA + GPS_HERO_TB
    val tS = tB + GPS_HERO_TS
    // скорость по дуге: 0.067 -> 0.14 (подлёт) -> 0.03 (вход в замедление) -> 0.03 ровно 2.0 с -> 0.10 об/с (на выходе равна
    // скорости орбиты после пролёта, поэтому на стыке нет скачка)
    return when {
        t < GPS_HERO_TA -> gpsHermite(o0, 0.067f, uIn, 0.14f, t / GPS_HERO_TA, GPS_HERO_TA)
        t < tB -> gpsHermite(uIn, 0.14f, uS0, GPS_HERO_SLOW_V, (t - GPS_HERO_TA) / GPS_HERO_TB, GPS_HERO_TB)
        t < tS -> gpsHermite(uS0, GPS_HERO_SLOW_V, uS1, GPS_HERO_SLOW_V, (t - tB) / GPS_HERO_TS, GPS_HERO_TS)
        else -> gpsHermite(uS1, GPS_HERO_SLOW_V, uEnd, 0.10f, (t - tS) / GPS_HERO_TC, GPS_HERO_TC)
    }
}

/** Вылет помощников (станция прилетает к 3.0 с): первый стартует в OUT_T0 с, следующие через OUT_GAP с; один перелёт длится FLY_S с. */
private const val GPS_OUT_T0 = 6.27f
private const val GPS_OUT_GAP = 0.31f
private const val GPS_FLY_S = 3.1f

/** Возвращение в станцию быстрее вылета (шкала в этом месте идёт примерно в 5 раз быстрее экранного времени). */
private const val GPS_BACK_FLY_S = 2.64f

/** Возвращение: первым стартует последний вылетевший, начало BACK_T0 с, затем через BACK_GAP с; к 25 с все дома. */
private const val GPS_BACK_T0 = 19.6f
private const val GPS_BACK_GAP = 0.63f

/** Доля пути на вертикальный подъём из люка строго вверх; остальное — полёт дугой к орбите. */
private const val GPS_CLIMB_SHARE = 0.40f

/** Высота вертикального подъёма над люком, в радиусах Земли (помощник выходит ровно вверх через верх станции). */
private const val GPS_LIFT = 0.30f

/** Доля пути, за которую помощник «вырастает» из люка (до этого его не видно: он внутри станции). */
private const val GPS_EMERGE_SHARE = 0.22f

/** Прогресс помощника [h] (0..1) в шоу на секунде [t]: 0 — внутри станции под люком, 1 — на орбите. */
private fun gpsHelperF(h: Int, t: Float): Float {
    if (t < 0f) return 0f
    val up = ((t - (GPS_OUT_T0 + GPS_OUT_GAP * h)) / GPS_FLY_S).coerceIn(0f, 1f)
    val down = ((t - (GPS_BACK_T0 + GPS_BACK_GAP * (1 - h))) / GPS_BACK_FLY_S).coerceIn(0f, 1f)
    return min(up, 1f - down)
}

/** 0 — все помощники на станции, до 1 — хотя бы один вылетел (маячок станции: зелёный → красный). */
private fun gpsHelpersOut(t: Float): Float {
    var m = 0f
    for (h in 0..1) m = max(m, gpsSmooth(gpsHelperF(h, t)))
    return m
}

/** Порог [gpsStationClose], выше которого станция рисуется поверх Земли (ниже — за Землёй). */
private const val GPS_STATION_FRONT_T = 0.08f

/** На сколько ширин экрана станция смещается вправо в «глубине» (только небольшой дрейф при появлении и уходе). */
private const val GPS_SLIDE_W = 1.0f

/** Прозрачность станции в шоу: проявляется из звёзд на 3.4–4.1 (глубина космоса), растворяется на 22.9–25.0 (после ухода помощников). */
private fun gpsStationFade(t: Float): Float {
    if (t < 0f) return 1f
    return gpsSmooth((t - GPS_ST_IN0) / 0.7f) * (1f - gpsSmooth((t - 22.9f) / 2.1f))
}

/** Насколько станция близко к экрану: 0 — в углу или в глубине, 1 — подлетела и замерла (с конца подлёта до начала ухода в угол). */
private fun gpsStationClose(t: Float): Float {
    if (t < 0f) return 0f
    return gpsSmooth((t - GPS_ST_IN0) / (GPS_ST_IN1 - GPS_ST_IN0)) * (1f - gpsSmooth((t - GPS_ST_HOLD1) / (GPS_ST_MOVE1 - GPS_ST_HOLD1)))
}

/**
 * Сдвиг станции по горизонтали (в ширинах экрана, положительный — вправо): издалека она появляется чуть правее своего места,
 * при подлёте к экрану уходит к центру (−0.14), потом уходит в правый верхний угол (0), а в конце шоу снова дрейфует вдаль.
 */
private fun gpsStationSlide(t: Float): Float {
    if (t < 0f) return 1f
    val inK = gpsSmooth((t - GPS_ST_IN0) / (GPS_ST_IN1 - GPS_ST_IN0))
    val outK = gpsSmooth((t - 22.6f) / 2.4f)
    return 0.16f * (1f - inK) - 0.14f * gpsStationClose(t) + 0.16f * outK
}

/** Сдвиг станции вниз при подлёте к экрану, в долях высоты экрана (вне подлёта 0: станция висит в правом верхнем углу). */
private fun gpsStationLift(t: Float): Float = 0.125f * gpsStationClose(t)

/**
 * Масштаб станции: из глубины космоса (0.30) к самому экрану до 1.5×, замирает, затем 1.5× → 1.0 при уходе в угол;
 * после ухода помощников (22.9–25.0) станция уходит вдаль. Вне шоу — 1, прозрачность скрывает станцию.
 */
private fun gpsStationScale(t: Float): Float {
    if (t < 0f) return 1f
    val inK = gpsSmooth((t - GPS_ST_IN0) / (GPS_ST_IN1 - GPS_ST_IN0))
    val mvK = gpsSmooth((t - GPS_ST_HOLD1) / (GPS_ST_MOVE1 - GPS_ST_HOLD1))
    val outK = gpsSmooth((t - 22.9f) / 2.1f)
    val near = 0.30f + 1.20f * inK
    return (near + (1f - near) * mvK) * (1f - 0.70f * outK)
}

/** Проворот станции вокруг своей оси при подлёте, градусов: один полный оборот от 3.5 до 4.7 шкалы, к заморозке она стоит в исходном положении. */
private fun gpsStationYaw(t: Float): Float {
    if (t < 0f) return 0f
    return 360f * gpsSmooth((t - 3.5f) / (GPS_ST_SPIN1 - 3.5f))
}

/** Насколько открыт люк на верху станции: открывается к вылету помощников и к их возвращению. */
private fun gpsHatchOpen(t: Float): Float {
    if (t < 0f) return 0f
    val a = gpsSmooth((t - 5.4f) / 0.7f) * (1f - gpsSmooth((t - 7.3f) / 0.6f))
    val b = gpsSmooth((t - 20.8f) / 0.5f) * (1f - gpsSmooth((t - 22.95f) / 0.45f))
    return max(a, b)
}

/** Точки низкой орбиты помощников [0] и [1]: ныряют с правого верха на поверхность, пролетают над Землёй (в долях радиуса). */
private val GPS_DIVE_START = arrayOf(GpsV3(0.78f, -0.55f, 0.75f), GpsV3(0.88f, -0.10f, 0.60f))
private val GPS_DIVE_END = arrayOf(GpsV3(-0.40f, -0.62f, 0.90f), GpsV3(0.20f, 0.08f, 0.95f))

/** Доли пути [f]: люк, подъём из люка, начало низкого пролёта, конец пролёта, рабочая позиция. */
private val GPS_FLIGHT_KNOTS = floatArrayOf(0f, 0.14f, 0.38f, 0.70f, 1f)

private fun gpsCr1(a: Float, b: Float, c: Float, d: Float, t: Float): Float {
    val t2 = t * t
    val t3 = t2 * t
    return 0.5f * (2f * b + (-a + c) * t + (2f * a - 5f * b + 4f * c - d) * t2 + (-a + 3f * b - 3f * c + d) * t3)
}

private fun gpsCr(p0: GpsV3, p1: GpsV3, p2: GpsV3, p3: GpsV3, t: Float): GpsV3 =
    GpsV3(gpsCr1(p0.x, p1.x, p2.x, p3.x, t), gpsCr1(p0.y, p1.y, p2.y, p3.y, t), gpsCr1(p0.z, p1.z, p2.z, p3.z, t))

/**
 * Путь помощника [h] между станцией и орбитой, [f] от 0 (внутри станции, под люком [top]) до 1 (рабочая позиция [v]):
 * строго вверх из люка, затем дугой вниз на низкую орбиту, пролёт над Землёй (лучи сканируют поверхность)
 * и подъём к рабочей позиции рядом с главным спутником. Назад — тем же путём.
 */
private fun gpsFlight(top: GpsV3, v: GpsV3, f: Float, h: Int): GpsV3 {
    val lift = GpsV3(top.x, top.y - GPS_LIFT, top.z)
    val d0 = GPS_DIVE_START[h.coerceIn(0, 1)]
    val d1 = GPS_DIVE_END[h.coerceIn(0, 1)]
    val ff = f.coerceIn(0f, 1f)
    val seg = when {
        ff <= GPS_FLIGHT_KNOTS[1] -> 0
        ff <= GPS_FLIGHT_KNOTS[2] -> 1
        ff <= GPS_FLIGHT_KNOTS[3] -> 2
        else -> 3
    }
    val k0 = GPS_FLIGHT_KNOTS[seg]
    val k1 = GPS_FLIGHT_KNOTS[seg + 1]
    val lt = if (k1 > k0) (ff - k0) / (k1 - k0) else 1f
    return when (seg) {
        0 -> gpsCr(top, top, lift, d0, lt)
        1 -> gpsCr(top, lift, d0, d1, lt)
        2 -> gpsCr(lift, d0, d1, v, lt)
        else -> gpsCr(d0, d1, v, v, lt)
    }
}

// ---------------------------------------------------------------- вибрация при попадании луча

/** Попадание луча в Землю (GPS_HIT_T, 14.8 с): одна лёгкая вибрация. Больше нигде в шоу вибрации нет. */
private val GPS_VIB_HIT_T = longArrayOf(0, 90)
private val GPS_VIB_HIT_A = intArrayOf(0, 110)

private fun gpsVibrator(ctx: Context): Vibrator? = try {
    if (Build.VERSION.SDK_INT >= 31) {
        (ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
    } else {
        gpsLegacyVibrator(ctx)
    }
} catch (_: Throwable) {
    null
}

@Suppress("DEPRECATION")
private fun gpsLegacyVibrator(ctx: Context): Vibrator? = ctx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator

@Suppress("DEPRECATION")
private fun gpsLegacyVibrate(v: Vibrator, timings: LongArray) {
    v.vibrate(timings, -1)
}

/** Запускает узор вибрации; любая ошибка (нет вибромотора, нет разрешения) тихо игнорируется. */
private fun gpsVibrate(v: Vibrator?, timings: LongArray, amps: IntArray) {
    if (v == null) return
    try {
        if (!v.hasVibrator()) return
        if (Build.VERSION.SDK_INT >= 26) {
            v.vibrate(VibrationEffect.createWaveform(timings, amps, -1))
        } else {
            gpsLegacyVibrate(v, timings)
        }
    } catch (_: Throwable) {
    }
}

/** Спутник на кадре: положение, масштаб, экранная точка, размер, коэффициент появления, готовность к лучам, «каркас» и излучатель. */
private class GpsFleetSat(
    val v: GpsV3,
    val sc: Float,
    val p: Offset,
    val sz: Float,
    val k: Float,
    val vis: Float,
    val rig: GpsRig,
    val emit: Offset,
    val unfold: Float,
    val f: Float,
    val scan: Float
)

/** Стиль спутника на кадре: поворот (авто + палец), фаза колец, цвет и частота лампы. */
private class GpsSatStyle(
    val yaw: Float,
    val pitch: Float,
    val roll: Float,
    val ringPh: Float,
    val lamp: Color,
    val lampRate: Float
)

private val GPS_LAMP_GOOD = Color(0xFF00FF9D)
private val GPS_LAMP_MID = Color(0xFF3CE6FF)
private val GPS_LAMP_BAD = Color(0xFFFF2BD6)

/** Цвет лампы: зелёный — точность хорошая (до 15 м), голубой — средняя (до 50 м), малиновый — слабая. */
private fun gpsLampColor(acc: Float?, linking: Boolean, failed: Boolean): Color = when {
    failed -> GPS_LAMP_BAD
    acc == null -> if (linking) GPS_LAMP_BAD else GPS_GOLD
    acc <= 15f -> GPS_LAMP_GOOD
    acc <= 50f -> GPS_LAMP_MID
    else -> GPS_LAMP_BAD
}

/** Частота мигания лампы, раз в секунду: чем хуже сигнал, тем чаще. */
private fun gpsLampRate(acc: Float?, linking: Boolean, failed: Boolean): Float = when {
    failed -> 1.2f
    acc == null -> if (linking) 2.6f else 0.55f
    acc <= 15f -> 0.8f
    acc <= 50f -> 1.4f
    else -> 2.2f
}

private fun gpsSignalText(acc: Float): String = when {
    acc <= 15f -> "хороший"
    acc <= 50f -> "средний"
    else -> "слабый"
}

// ---------------------------------------------------------------- спутник

private fun Color.ga(a: Float): Color = copy(alpha = a.coerceIn(0f, 1f))

private fun gpsCross(a: GpsV3, b: GpsV3): GpsV3 =
    GpsV3(a.y * b.z - a.z * b.y, a.z * b.x - a.x * b.z, a.x * b.y - a.y * b.x)

private fun gpsMix(a: GpsV3, b: GpsV3, t: Float): GpsV3 =
    GpsV3(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t, a.z + (b.z - a.z) * t)

/** Освещённость грани: свет падает слева-сверху-спереди. Результат от -1 до 1. */
private fun gpsShade(nx: Float, ny: Float, nz: Float): Float {
    val l = max(sqrt(nx * nx + ny * ny + nz * nz), 0.0001f)
    return ((nx * -0.451f + ny * -0.551f + nz * 0.702f) / l).coerceIn(-1f, 1f)
}

/** Один кусок картинки спутника с глубиной: куски рисуются от дальнего к ближнему. */
private class GpsItem(val z: Float, val draw: DrawScope.() -> Unit)

/**
 * Поворот спутника в пространстве и проекция на экран. Модель живёт в своих единицах (1 = [sz] пикселей),
 * [e] — единичное направление от спутника на центр Земли в системе экрана (по нему смотрит тарелка).
 */
private class GpsRig(
    val c: Offset,
    val sz: Float,
    yaw: Float,
    pitch: Float,
    roll: Float,
    val e: GpsV3
) {
    private val cy = cos(yaw)
    private val sy = sin(yaw)
    private val cp = cos(pitch)
    private val sp = sin(pitch)
    private val cr = cos(roll)
    private val sr = sin(roll)

    fun rot(x: Float, y: Float, z: Float): GpsV3 {
        val x1 = x * cy + z * sy
        val z1 = -x * sy + z * cy
        val y2 = y * cp - z1 * sp
        val z2 = y * sp + z1 * cp
        return GpsV3(x1 * cr - y2 * sr, x1 * sr + y2 * cr, z2)
    }

    fun pr(v: GpsV3): Offset {
        val k = 1f / (1f - v.z * 0.055f)
        return Offset(c.x + v.x * sz * k, c.y + v.y * sz * k)
    }

    /** Острие облучателя тарелки: отсюда идут лучи к Земле. */
    fun feed(): Offset = pr(GpsV3(e.x * 2.1f, e.y * 2.1f, e.z * 2.1f))

    /** Точка на расстоянии [d] от центра спутника в сторону Земли (нижняя линза командного спутника, низ шара зонда). */
    fun feedAt(d: Float): Offset = pr(GpsV3(e.x * d, e.y * d, e.z * d))
}

/**
 * Объёмный спутник, который сразу читается как спутник: металлический шар-корпус с поясом и датчиками,
 * две синие солнечные панели из трёх складных секций с сеткой ячеек, тарелка на штанге (всегда смотрит
 * на Землю, на трёх растяжках держит облучатель), антенна-штырь и лампа-маячок (цвет и частота мигания
 * показывают точность GPS). Это настоящее 3D: все точки поворачиваются, проецируются и рисуются от дальних
 * к ближним. Облучатель на кончике тарелки разгорается, когда спутник заряжает лазер.
 */
private fun DrawScope.drawGpsSatellite3D(
    g: GpsRig, clock: Float, tw: Float, accent: Color, unfold: Float, ringPh: Float,
    lamp: Color, lampRate: Float, glow: Float, beat: Float, charge: Float
) {
    if (g.sz < 1.5f) return
    val u = 1.dp.toPx()
    val twoPi = 2f * PI.toFloat()
    val c = g.c
    val sz = g.sz
    val pulse = 0.5f + 0.5f * sin(tw * twoPi)
    val energy = (0.55f + 0.30f * pulse + 0.5f * beat + 0.6f * charge + 0.3f * glow).coerceIn(0f, 1.6f)
    val steelMid = Color(0xFF8E9DB5)
    val frame = Color(0xFFC9D6EA)
    val items = ArrayList<GpsItem>(40)

    // мягкое свечение вокруг
    val gr = sz * (3.2f + 0.8f * charge)
    drawCircle(
        Brush.radialGradient(
            listOf(accent.ga(0.10f + 0.12f * energy), Color.Transparent), center = c, radius = gr
        ),
        radius = gr, center = c
    )

    // ---- корпус: металлический шар
    val body = 0.80f
    val bodyPx = body * sz * 1.03f
    items.add(GpsItem(0f) {
        drawCircle(
            Brush.radialGradient(
                listOf(Color(0xFFF4F8FF), Color(0xFFA3B3CB), Color(0xFF3A4963), Color(0xFF0E1626)),
                center = Offset(c.x - bodyPx * 0.32f, c.y - bodyPx * 0.38f),
                radius = bodyPx * 1.55f
            ),
            radius = bodyPx, center = c
        )
        drawCircle(accent.ga(0.25f + 0.25f * energy), bodyPx, c, style = Stroke(2.2f * u))
    })

    // пояс-экватор и меридиан: рисуем только переднюю половину (задняя закрыта шаром)
    fun addBand(plane: Int, width: Float, col: Color, alpha: Float) {
        val n = 48
        fun pt(th: Float): GpsV3 =
            if (plane == 0) g.rot(body * cos(th), 0f, body * sin(th)) else g.rot(body * cos(th), body * sin(th), 0f)
        val front = Path()
        var prev = pt(0f)
        for (j in 1..n) {
            val cur = pt(twoPi * j / n)
            if (prev.z >= 0f && cur.z >= 0f) {
                val pa = g.pr(prev)
                val pb = g.pr(cur)
                front.moveTo(pa.x, pa.y)
                front.lineTo(pb.x, pb.y)
            }
            prev = cur
        }
        items.add(GpsItem(0.02f) {
            drawPath(front, Color(0xFF0A1220).ga(0.55f * alpha), style = Stroke(width * 3.2f * u, cap = StrokeCap.Round))
            drawPath(front, col.ga(alpha), style = Stroke(width * u, cap = StrokeCap.Round))
        })
    }
    addBand(0, 1.5f, accent, 0.55f + 0.35f * energy.coerceAtMost(1f))
    addBand(1, 1.0f, steelMid, 0.55f)

    // два датчика на корпусе (поворачиваются вместе с ним)
    for (k in 0..1) {
        val lx = if (k == 0) 0.55f else -0.60f
        val ly = if (k == 0) -0.35f else 0.30f
        val lz = if (k == 0) 0.76f else 0.74f
        val ln = sqrt(lx * lx + ly * ly + lz * lz)
        val sv = g.rot(body * lx / ln, body * ly / ln, body * lz / ln)
        if (sv.z > 0.10f) {
            val sp = g.pr(sv)
            val rr = sz * 0.11f * sqrt(sv.z / body)
            items.add(GpsItem(0.03f) {
                drawCircle(Color(0xFF070C16), rr, sp)
                drawCircle(accent.ga(0.85f), rr, sp, style = Stroke(1.3f * u))
                drawCircle(Color.White.ga(0.7f), rr * 0.30f, Offset(sp.x - rr * 0.30f, sp.y - rr * 0.30f))
            })
        }
    }

    // ---- солнечные панели: штанга, три секции на шарнирах, сетка ячеек, бегущий блик
    val fold = (1f - unfold.coerceIn(0f, 1f)) * 1.50f
    val blueDark = Color(0xFF071A44)
    val blueLight = Color(0xFF2F86E8)
    for (sd in intArrayOf(-1, 1)) {
        val s = sd.toFloat()
        val a0 = g.rot(body * 0.92f * s, 0f, 0f)
        val a1 = g.rot(1.05f * s, 0f, 0f)
        val pa0 = g.pr(a0)
        val pa1 = g.pr(a1)
        items.add(GpsItem((a0.z + a1.z) / 2f) { drawLine(steelMid, pa0, pa1, 3.4f * u) })
        var hx = 1.05f * s
        var hy = 0f
        for (j in 0..2) {
            val ang = if (j % 2 == 0) fold else -fold
            val nx = hx + cos(ang) * 0.74f * s
            val ny = hy + sin(ang) * 0.74f
            val hw = 0.60f - 0.03f * j
            val p1 = g.rot(hx, hy, -hw)
            val p2 = g.rot(hx, hy, hw)
            val p3 = g.rot(nx, ny, hw)
            val p4 = g.rot(nx, ny, -hw)
            val nrm = gpsCross(
                GpsV3(p2.x - p1.x, p2.y - p1.y, p2.z - p1.z),
                GpsV3(p4.x - p1.x, p4.y - p1.y, p4.z - p1.z)
            )
            val lit = abs(gpsShade(nrm.x, nrm.y, nrm.z))
            val cz = (p1.z + p2.z + p3.z + p4.z) / 4f
            val q1 = g.pr(p1)
            val q2 = g.pr(p2)
            val q3 = g.pr(p3)
            val q4 = g.pr(p4)
            val path = Path().apply {
                moveTo(q1.x, q1.y)
                lineTo(q2.x, q2.y)
                lineTo(q3.x, q3.y)
                lineTo(q4.x, q4.y)
                close()
            }
            val base = colorLerp(blueDark, blueLight, 0.25f + 0.65f * lit)
            val fill = colorLerp(base, accent, 0.05f + 0.06f * energy)
            val glintF = (ringPh * 0.35f + j * 0.27f + (if (sd < 0) 0f else 0.5f)) % 1f
            val g1 = g.pr(gpsMix(p1, p4, glintF))
            val g2 = g.pr(gpsMix(p2, p3, glintF))
            val spar1 = g.pr(gpsMix(p1, p2, 0.5f))
            val spar2 = g.pr(gpsMix(p4, p3, 0.5f))
            items.add(GpsItem(cz) {
                drawPath(path, fill)
                // сетка: 4 ячейки по ширине и 3 по длине
                for (f in floatArrayOf(0.25f, 0.5f, 0.75f)) {
                    drawLine(frame.ga(0.45f), g.pr(gpsMix(p1, p2, f)), g.pr(gpsMix(p4, p3, f)), 0.8f * u)
                }
                for (f in floatArrayOf(0.333f, 0.667f)) {
                    drawLine(frame.ga(0.45f), g.pr(gpsMix(p1, p4, f)), g.pr(gpsMix(p2, p3, f)), 0.8f * u)
                }
                drawLine(Color.White.ga(0.30f + 0.25f * energy), g1, g2, 1.4f * u)
                drawLine(frame.ga(0.9f), spar1, spar2, 1.5f * u)
                drawPath(path, accent.ga(0.18f), style = Stroke(3.5f * u))
                drawPath(path, frame.ga(0.95f), style = Stroke(1.2f * u))
            })
            hx = nx
            hy = ny
        }
    }

    // ---- тарелка на штанге: всегда направлена на Землю
    val e = g.e
    val hAx = if (abs(e.y) < 0.9f) GpsV3(0f, 1f, 0f) else GpsV3(1f, 0f, 0f)
    val cr0 = gpsCross(e, hAx)
    val cl = max(gpsLen(cr0), 0.0001f)
    val e1 = GpsV3(cr0.x / cl, cr0.y / cl, cr0.z / cl)
    val e2 = gpsCross(e, e1)
    val dM = 1.62f
    val dR = 0.74f
    val rimN = 20
    val rimPts = List(rimN) { j ->
        val th = twoPi * j / rimN
        g.pr(
            GpsV3(
                e.x * dM + dR * (cos(th) * e1.x + sin(th) * e2.x),
                e.y * dM + dR * (cos(th) * e1.y + sin(th) * e2.y),
                e.z * dM + dR * (cos(th) * e1.z + sin(th) * e2.z)
            )
        )
    }
    val rimPath = Path().apply {
        moveTo(rimPts[0].x, rimPts[0].y)
        for (j in 1 until rimN) lineTo(rimPts[j].x, rimPts[j].y)
        close()
    }
    val vP = g.pr(GpsV3(e.x * (dM - 0.26f), e.y * (dM - 0.26f), e.z * (dM - 0.26f)))
    val baseP = g.pr(GpsV3(e.x * body * 0.92f, e.y * body * 0.92f, e.z * body * 0.92f))
    val tipP = g.pr(GpsV3(e.x * 2.1f, e.y * 2.1f, e.z * 2.1f))
    items.add(GpsItem(e.z * dM) {
        drawLine(steelMid, baseP, vP, 3.0f * u)
        // вогнутая чаша: тёмный центр, светлый край
        drawPath(
            rimPath,
            Brush.radialGradient(
                listOf(Color(0xFF2A364D), Color(0xFFA9B8D0), Color(0xFFEAF2FA)), center = vP, radius = sz * 1.0f
            )
        )
        for (j in 0 until rimN step 4) drawLine(frame.ga(0.35f), vP, rimPts[j], 0.8f * u)
        drawPath(rimPath, accent.ga(0.22f), style = Stroke(3.8f * u))
        drawPath(rimPath, frame, style = Stroke(1.7f * u))
        // три растяжки держат облучатель
        for (j in intArrayOf(0, 7, 14)) drawLine(frame.ga(0.85f), rimPts[j], tipP, 1.0f * u)
        drawCircle(accent.ga(0.35f + 0.40f * charge), sz * (0.10f + 0.50f * charge + 0.20f * beat), tipP)
        drawCircle(accent.ga(0.9f), 4f * u, tipP)
        drawCircle(Color.White.ga(0.95f), 2.2f * u, tipP)
    })
    // дуги сигнала, летящие от тарелки к Земле
    for (q in 0..2) {
        val ph = (clock * 0.9f + q / 3f) % 1f
        val dd = 2.1f + 1.7f * ph
        val rr = 0.18f + 0.62f * ph
        val ring = Path()
        val m = 24
        for (j in 0..m) {
            val th = twoPi * j / m
            val p = g.pr(
                GpsV3(
                    e.x * dd + rr * (cos(th) * e1.x + sin(th) * e2.x),
                    e.y * dd + rr * (cos(th) * e1.y + sin(th) * e2.y),
                    e.z * dd + rr * (cos(th) * e1.z + sin(th) * e2.z)
                )
            )
            if (j == 0) ring.moveTo(p.x, p.y) else ring.lineTo(p.x, p.y)
        }
        val a = (1f - ph) * (0.35f + 0.45f * glow)
        items.add(GpsItem(e.z * dd) {
            drawPath(ring, accent.ga(a), style = Stroke(1.4f * u))
        })
    }

    // ---- антенна-штырь снизу корпуса
    val whipBase = g.rot(0f, body * 0.98f, 0f)
    val whipTip = g.rot(0f, 1.40f, 0f)
    val wb = g.pr(whipBase)
    val wt = g.pr(whipTip)
    items.add(GpsItem(whipTip.z + 0.4f) {
        drawLine(steelMid, wb, wt, 1.8f * u)
        drawCircle(frame, 2.6f * u, wt)
    })

    // ---- лампа-маячок на верхушке: цвет и частота показывают точность GPS
    val lampTop = g.rot(0f, -1.45f, 0f)
    val lampBase = g.rot(0f, -body * 0.98f, 0f)
    val lp = g.pr(lampTop)
    val lb = g.pr(lampBase)
    val lph = (clock * lampRate) % 1f
    val bl = 0.10f + 0.90f * gpsSmooth(sin(lph * twoPi) * 1.7f + 0.35f)
    items.add(GpsItem(lampTop.z + 0.6f) {
        drawLine(steelMid, lb, lp, 2f * u)
        val gR = sz * (0.30f + 0.85f * bl)
        drawCircle(
            Brush.radialGradient(
                listOf(lamp.ga(0.85f * bl), lamp.ga(0.25f * bl), Color.Transparent), center = lp, radius = gR
            ),
            radius = gR, center = lp
        )
        drawCircle(lamp.ga(0.35f + 0.60f * bl), sz * 0.10f, lp)
        drawCircle(Color.White.ga(0.90f * bl), sz * 0.045f, lp)
        drawCircle(lamp.ga((1f - lph) * 0.6f * bl), sz * (0.15f + 1.7f * lph), lp, style = Stroke(1.4f * u))
        val fl = sz * (0.35f + 0.50f * bl)
        drawLine(lamp.ga(0.7f * bl), Offset(lp.x - fl, lp.y), Offset(lp.x + fl, lp.y), 1.1f * u)
        drawLine(lamp.ga(0.7f * bl), Offset(lp.x, lp.y - fl), Offset(lp.x, lp.y + fl), 1.1f * u)
    })

    items.sortBy { it.z }
    for (item in items) item.draw(this)
}

// ---------------------------------------------------------------- спутники по эталону: командный и разведчики

/** Какой рисунок у спутника флота: главный — командный (золото, две тарелки), остальные — сферические зонды. */
private fun DrawScope.drawGpsFleetSat(
    isMain: Boolean, g: GpsRig, clock: Float, tw: Float, accent: Color, unfold: Float,
    lampRate: Float, glow: Float, beat: Float, charge: Float, turn: Float = 0f
) {
    if (isMain) drawGpsCommandSat(g, clock, tw, accent, unfold, lampRate, glow, beat, charge, turn)
    else drawGpsProbe(g, clock, tw, accent, unfold, glow, beat)
}

/**
 * Система координат командного спутника: ось +y смотрит на Землю (там нижняя линза), оси x и z поперёк;
 * панели лежат в плоскости x–y и смотрят в камеру. [ang] — лёгкое покачивание вокруг оси на Землю, чтобы были видны грани.
 */
private class GpsBasis(e: GpsV3, ang: Float) {
    private val ex: GpsV3
    private val ey: GpsV3 = e
    private val ez: GpsV3

    init {
        val cx = e.y
        val cy = -e.x
        val l = sqrt(cx * cx + cy * cy)
        val x0 = if (l < 0.05f) GpsV3(1f, 0f, 0f) else GpsV3(cx / l, cy / l, 0f)
        val z0 = gpsCross(x0, e)
        val ca = cos(ang)
        val sa = sin(ang)
        ex = GpsV3(x0.x * ca + z0.x * sa, x0.y * ca + z0.y * sa, x0.z * ca + z0.z * sa)
        ez = GpsV3(-x0.x * sa + z0.x * ca, -x0.y * sa + z0.y * ca, -x0.z * sa + z0.z * ca)
    }

    fun w(x: Float, y: Float, z: Float): GpsV3 = GpsV3(
        ex.x * x + ey.x * y + ez.x * z,
        ex.y * x + ey.y * y + ez.y * z,
        ex.z * x + ey.z * y + ez.z * z
    )
}

/**
 * Командный спутник (3D-стиль): граненый корпус из тёмного графитового титана с рельефными панелями золотой
 * термоизоляции (Каптон) и заклёпками, объёмные металлические параболические антенны с толстым ободом и опорами,
 * глубокая сапфировая линза с бирюзовым бликом, ионные двигатели на юбке, крылья фотоэлементов с золотой
 * токопроводящей сеткой и толщиной. При крупном пролёте ось корпуса поднимается в плоскость экрана
 * (спутник идёт боком в 3/4 и покачивается), а два тонких (1.3 dp) наклонённых кольца обнимают его в объёме.
 */
private fun DrawScope.drawGpsCommandSat(
    g: GpsRig, clock: Float, tw: Float, accent: Color, unfold: Float,
    lampRate: Float, glow: Float, beat: Float, charge: Float, turn: Float = 0f
) {
    if (g.sz < 1.5f) return
    val u = 1.dp.toPx()
    val twoPi = 2f * PI.toFloat()
    val c = g.c
    val sz = g.sz
    val pulse = 0.5f + 0.5f * sin(tw * twoPi)
    val energy = (0.55f + 0.30f * pulse + 0.5f * beat + 0.6f * charge + 0.3f * glow).coerceIn(0f, 1.6f)
    // при крупном пролёте ось корпуса уже повёрнута в плоскость экрана (см. gpsHeroAxis), а сам спутник довёрнут боком в 3/4
    val tk = gpsSmooth(turn)
    val bs = GpsBasis(g.e, 0.55f * sin(clock * 0.45f) * (1f - tk) + tk * (GPS_HERO_TURN_RAD + 0.12f * sin(clock * 0.8f)))
    val items = ArrayList<GpsItem>(96)
    val near = ((sz / u - 30f) / 50f).coerceIn(0f, 1f)
    val goldDark = Color(0xFF4A2C04)
    val goldMid = Color(0xFFB9801F)
    val goldLight = Color(0xFFFFE08A)
    val steel = Color(0xFF8E9DB5)
    val frame = Color(0xFFC9D6EA)
    val greenBeacon = Color(0xFF22FF7A)
    val cyan = Color(0xFF3CE6FF)

    fun loc(x: Float, y: Float, z: Float): GpsV3 = bs.w(x, y, z)
    fun scr(v: GpsV3): Offset = g.pr(v)
    fun quad(a: Offset, b: Offset, c2: Offset, d: Offset): Path = Path().apply {
        moveTo(a.x, a.y); lineTo(b.x, b.y); lineTo(c2.x, c2.y); lineTo(d.x, d.y); close()
    }

    // мягкое свечение вокруг
    val gr = sz * (3.0f + 0.8f * charge)
    drawCircle(
        Brush.radialGradient(listOf(accent.ga(0.08f + 0.10f * energy), Color.Transparent), center = c, radius = gr),
        radius = gr, center = c
    )

    // ---- корпус: восьмигранная призма. Грань = графитовый титан + вставка золотой термоизоляции с рельефом
    val nS = 8
    val r0 = 0.58f
    val yT = -0.50f
    val yB = 0.42f
    val rx = FloatArray(nS) { k -> r0 * cos(twoPi * (k + 0.5f) / nS) }
    val rz = FloatArray(nS) { k -> r0 * sin(twoPi * (k + 0.5f) / nS) }
    for (k in 0 until nS) {
        val k2 = (k + 1) % nS
        val am = twoPi * (k + 1f) / nS
        val nrm = loc(cos(am), 0f, sin(am))
        if (nrm.z < -0.08f) continue
        val p1 = loc(rx[k], yT, rz[k])
        val p2 = loc(rx[k2], yT, rz[k2])
        val p3 = loc(rx[k2], yB, rz[k2])
        val p4 = loc(rx[k], yB, rz[k])
        val lit = (gpsShade(nrm.x, nrm.y, nrm.z) * 0.5f + 0.5f).coerceIn(0f, 1f)
        val q1 = scr(p1)
        val q2 = scr(p2)
        val q3 = scr(p3)
        val q4 = scr(p4)
        val path = quad(q1, q2, q3, q4)
        fun fq(a: Float, b: Float): Offset = gpsLerp(gpsLerp(q1, q2, a), gpsLerp(q4, q3, a), b)
        items.add(GpsItem((p1.z + p2.z + p3.z + p4.z) / 4f) {
            val gDark = colorLerp(Color(0xFF080C14), Color(0xFF263044), lit)
            val gMid = colorLerp(Color(0xFF151C2A), Color(0xFF6E7C94), lit)
            val gHi = colorLerp(Color(0xFF222B3C), Color(0xFFB9C6DB), lit)
            // графитовая основа грани: тёмные края, светлая середина (скругление)
            drawPath(path, Brush.linearGradient(listOf(gDark, gMid, gHi, gMid, gDark), start = q1, end = q2))
            // титановые пояса сверху и снизу
            val tb = quad(fq(0f, 0f), fq(1f, 0f), fq(1f, 0.09f), fq(0f, 0.09f))
            val bb = quad(fq(0f, 0.91f), fq(1f, 0.91f), fq(1f, 1f), fq(0f, 1f))
            val band = Brush.linearGradient(listOf(gMid, gHi, gMid), start = q1, end = q2)
            drawPath(tb, band)
            drawPath(bb, band)
            // золотая панель-вставка с тенью под ней (рельеф)
            val m1 = fq(0.10f, 0.15f)
            val m2 = fq(0.90f, 0.15f)
            val m3 = fq(0.90f, 0.85f)
            val m4 = fq(0.10f, 0.85f)
            val mp = quad(m1, m2, m3, m4)
            translate(1.6f * u, 1.8f * u) { drawPath(mp, Color.Black.ga(0.50f)) }
            val gl = 0.25f + 0.75f * lit
            val gc0 = colorLerp(goldDark, goldMid, gl)
            val gc1 = colorLerp(goldMid, goldLight, gl)
            drawPath(
                mp,
                Brush.linearGradient(
                    0f to gc0, 0.20f to gc1, 0.38f to gc0, 0.58f to gc1, 0.76f to gc0, 1f to gc1,
                    start = m1, end = m2
                )
            )
            clipPath(mp) {
                // складки фольги: пары светлая + тёмная линия по диагонали
                for (i in 0..5) {
                    val ua = 0.08f + 0.17f * i
                    val a0 = fq(0.10f + 0.80f * ua, 0.15f)
                    val a1 = fq(0.10f + 0.80f * (ua + 0.14f), 0.85f)
                    drawLine(Color(0xFF2B1A04).ga(0.45f), a0, a1, 1.1f * u)
                    drawLine(goldLight.ga(0.20f + 0.45f * lit), a0 + Offset(1.2f * u, 0f), a1 + Offset(1.2f * u, 0f), 0.9f * u)
                }
                // глубокий блик: широкая полоса + узкая яркая
                val s0 = fq(0.38f, 0.15f)
                val s1 = fq(0.56f, 0.85f)
                drawLine(goldLight.ga(0.08f + 0.30f * lit * lit), s0, s1, sz * 0.10f)
                drawLine(Color.White.ga(0.10f + 0.45f * lit * lit), s0, s1, max(1.2f * u, sz * 0.020f), cap = StrokeCap.Round)
                // тёмный мазок тени у нижнего края
                drawLine(Color.Black.ga(0.30f), fq(0.10f, 0.80f), fq(0.90f, 0.80f), sz * 0.07f)
                // бегущий мягкий блик
                val glF = ((clock * 0.42f - k * 0.115f) % 1.25f + 1.25f) % 1.25f - 0.12f
                if (glF > -0.1f && glF < 1.1f) {
                    val ga0 = q1 + (q2 - q1) * glF
                    val gb0 = q4 + (q3 - q4) * glF
                    drawLine(Color(0xFFFFF4CC).ga(0.22f + 0.20f * near), ga0, gb0, sz * 0.05f)
                    drawLine(Color.White.ga(0.55f), ga0, gb0, max(1.0f * u, sz * 0.010f), cap = StrokeCap.Round)
                }
            }
            drawPath(mp, Color(0xFF241502).ga(0.95f), style = Stroke(1.4f * u))
            drawLine(goldLight.ga(0.55f), m1, m2, 1.0f * u)
            drawLine(Color.Black.ga(0.45f), m4, m3, 1.0f * u)
            // фаски граней: светлая слева, тёмная справа
            drawLine(Color.White.ga(0.18f + 0.40f * lit), q1, q4, max(1.1f * u, sz * 0.010f), cap = StrokeCap.Round)
            drawLine(Color.Black.ga(0.55f), q2, q3, max(1.1f * u, sz * 0.012f), cap = StrokeCap.Round)
            drawPath(path, Color.Black.ga(0.60f), style = Stroke(1.0f * u))
            // заклёпки на верхнем поясе
            val rv = max(0.8f * u, sz * 0.011f)
            for (r in 0..3) {
                val rp = fq(0.15f + 0.233f * r, 0.045f)
                drawCircle(Color.Black.ga(0.5f), rv, rp + Offset(0.6f * u, 0.8f * u))
                drawCircle(frame.ga(0.85f), rv, rp)
            }
            // микро-индикаторы статуса на нижнем поясе (видны вблизи)
            if (sz > 14f * u) {
                val lk = ((sz / u - 14f) / 30f).coerceIn(0f, 1f)
                for (c3 in 0..3) {
                    val id2 = k * 4 + c3
                    val ph2 = (clock * (0.7f + 0.37f * (id2 % 5)) + id2 * 0.29f) % 1f
                    val on = if (ph2 < 0.22f) 1f else if (ph2 < 0.30f) 0.35f else 0.07f
                    val ic = when (id2 % 4) {
                        0 -> Color(0xFFFF4D5E)
                        1 -> Color(0xFF22FF7A)
                        2 -> cyan
                        else -> Color(0xFFFFB347)
                    }
                    val pi = fq(0.20f + 0.20f * c3, 0.955f)
                    drawCircle(ic.ga(0.30f * on * lk), sz * 0.040f, pi)
                    drawCircle(ic.ga(on * lk), max(1.0f * u, sz * 0.013f), pi)
                }
            }
        })
    }
    // верхняя крышка: титановая, с утопленным кольцом
    val capN = loc(0f, -1f, 0f)
    if (capN.z > -0.08f) {
        val cap = Path()
        val capIn = Path()
        val cc = scr(loc(0f, yT, 0f))
        for (k in 0 until nS) {
            val q = scr(loc(rx[k], yT, rz[k]))
            val qi = scr(loc(rx[k] * 0.66f, yT, rz[k] * 0.66f))
            if (k == 0) { cap.moveTo(q.x, q.y); capIn.moveTo(qi.x, qi.y) } else { cap.lineTo(q.x, q.y); capIn.lineTo(qi.x, qi.y) }
        }
        cap.close()
        capIn.close()
        val cz = loc(0f, yT, 0f).z
        items.add(GpsItem(cz + 0.05f) {
            drawPath(cap, Brush.radialGradient(listOf(Color(0xFFB9C6DB), Color(0xFF5C6A82), Color(0xFF1A2232)), center = cc + Offset(-sz * 0.12f, -sz * 0.10f), radius = sz * 0.85f))
            drawPath(capIn, Color(0xFF0E1522).ga(0.75f))
            drawPath(capIn, frame.ga(0.55f), style = Stroke(1.0f * u))
            drawPath(cap, Color.Black.ga(0.65f), style = Stroke(1.3f * u))
        })
    }
    // нижняя юбка к линзе: тёмный титан
    for (k in 0 until nS) {
        val k2 = (k + 1) % nS
        val am = twoPi * (k + 1f) / nS
        val nrm = loc(cos(am) * 0.9f, 0.45f, sin(am) * 0.9f)
        if (nrm.z < -0.08f) continue
        val p1 = loc(rx[k], yB, rz[k])
        val p2 = loc(rx[k2], yB, rz[k2])
        val p3 = loc(rx[k2] * 0.62f, 0.64f, rz[k2] * 0.62f)
        val p4 = loc(rx[k] * 0.62f, 0.64f, rz[k] * 0.62f)
        val lit = (gpsShade(nrm.x, nrm.y, nrm.z) * 0.5f + 0.5f).coerceIn(0f, 1f)
        val q1 = scr(p1)
        val q2 = scr(p2)
        val q3 = scr(p3)
        val q4 = scr(p4)
        val path = quad(q1, q2, q3, q4)
        items.add(GpsItem((p1.z + p2.z + p3.z + p4.z) / 4f + 0.02f) {
            val d0 = colorLerp(Color(0xFF0A0F1A), Color(0xFF2C384C), lit)
            val d1 = colorLerp(Color(0xFF1A2232), Color(0xFF8493AB), lit)
            drawPath(path, Brush.linearGradient(listOf(d0, d1, d0), start = q1, end = q2))
            drawLine(goldMid.ga(0.65f), q1, q2, 1.2f * u)
            drawPath(path, Color.Black.ga(0.65f), style = Stroke(1.0f * u))
        })
    }
    // ионные двигатели на углах юбки: тёмное сопло и бирюзовое свечение, дышит с энергией
    for (k in 0 until nS step 2) {
        val pe = loc(rx[k] * 1.04f, yB + 0.05f, rz[k] * 1.04f)
        if (pe.z < -0.15f) continue
        val pp = scr(pe)
        items.add(GpsItem(pe.z + 0.12f) {
            val tr = max(1.8f * u, sz * 0.050f)
            val gl2 = sz * (0.14f + 0.07f * energy)
            drawCircle(
                Brush.radialGradient(listOf(cyan.ga(0.55f * energy.coerceAtMost(1f)), cyan.ga(0.12f), Color.Transparent), center = pp, radius = gl2),
                radius = gl2, center = pp
            )
            drawCircle(Color(0xFF0B101C), tr, pp)
            drawCircle(frame.ga(0.8f), tr, pp, style = Stroke(1.0f * u))
            drawCircle(Color(0xFFCFFBFF).ga(0.65f + 0.30f * energy.coerceAtMost(1f)), tr * 0.55f, pp)
        })
    }

    // ---- сапфировая оптическая линза (смотрит на Землю, отсюда идут лучи). Диск наклоняется вместе с осью корпуса
    val lensC = loc(0f, 0.66f, 0f)
    val lensP = scr(lensC)
    val lensAx = loc(0f, 1f, 0f)
    val squash = max(0.34f, abs(lensAx.z.coerceIn(-1f, 1f)))
    val axDeg = atan2(lensAx.y, lensAx.x) / GPS_DEG
    val lensR = sz * (0.36f + 0.05f * charge)
    items.add(GpsItem(lensC.z + 0.25f) {
        val gR = sz * (0.65f + 0.75f * charge + 0.25f * beat)
        drawCircle(
            Brush.radialGradient(
                listOf(Color.White.ga(0.30f + 0.45f * charge), accent.ga(0.35f + 0.25f * energy.coerceAtMost(1f)), Color.Transparent),
                center = lensP, radius = gR
            ),
            radius = gR, center = lensP
        )
        withTransform({ rotate(axDeg, lensP); scale(squash, 1f, lensP) }) {
            // корпус линзы: полированный титановый тубус
            drawCircle(
                Brush.radialGradient(
                    listOf(Color(0xFFDCE6F5), Color(0xFF5A6A85), Color(0xFF111A2A)),
                    center = lensP + Offset(-lensR * 0.30f, -lensR * 0.30f), radius = lensR * 1.8f
                ),
                radius = lensR * 1.22f, center = lensP
            )
            drawCircle(Color.Black.ga(0.70f), lensR * 1.22f, lensP, style = Stroke(1.2f * u))
            // бегущие диоды по ободку
            val bezR = lensR * 1.07f
            for (j in 0 until 12) {
                val d = (((clock * 2.1f - j / 12f) % 1f) + 1f) % 1f
                val br = 1f - d
                val br3 = br * br * br
                val aj = j * 30f * GPS_DEG
                val pj = Offset(lensP.x + bezR * cos(aj), lensP.y + bezR * sin(aj))
                drawCircle(cyan.ga(0.12f + 0.50f * br3), max(1.5f * u, lensR * 0.10f), pj)
                drawCircle(Color.White.ga(0.25f + 0.70f * br3), max(0.8f * u, lensR * 0.040f), pj)
            }
            // глубокое сапфировое стекло: тёмные края, насыщенный синий центр
            val glass = lensR * 0.92f
            drawCircle(
                Brush.radialGradient(
                    listOf(Color(0xFF1E6FE0), Color(0xFF0C3C9E), Color(0xFF061D5A), Color(0xFF020816)),
                    center = lensP + Offset(lensR * 0.08f, lensR * 0.10f), radius = glass
                ),
                radius = glass, center = lensP
            )
            // концентрические кольца фокусировки внутри стекла и медленно бегущие бирюзовые дуги
            drawCircle(cyan.ga(0.30f), glass * 0.74f, lensP, style = Stroke(max(0.9f * u, lensR * 0.035f)))
            drawCircle(cyan.ga(0.20f), glass * 0.48f, lensP, style = Stroke(max(0.8f * u, lensR * 0.030f)))
            val fa = clock * 60f
            val fr = glass * 0.74f
            for (k in 0 until 3) {
                drawArc(
                    cyan.ga(0.55f + 0.30f * energy.coerceAtMost(1f)), fa + k * 120f, 40f, false,
                    Offset(lensP.x - fr, lensP.y - fr), Size(fr * 2f, fr * 2f), style = Stroke(max(1.2f * u, lensR * 0.06f), cap = StrokeCap.Round)
                )
            }
            // заряд лазера: разгорается белое ядро
            if (charge > 0.01f) {
                val cr = glass * 0.8f
                drawCircle(
                    Brush.radialGradient(listOf(Color.White.ga(0.95f * charge), accent.ga(0.55f * charge), Color.Transparent), center = lensP, radius = cr),
                    radius = cr, center = lensP
                )
            }
            // бирюзовый блик и отражение на стекле
            drawOval(
                Color(0xFF9FFFF0).ga(0.80f),
                topLeft = Offset(lensP.x - glass * 0.60f, lensP.y - glass * 0.66f),
                size = Size(glass * 0.62f, glass * 0.30f)
            )
            drawCircle(Color.White.ga(0.95f), max(1.2f * u, glass * 0.07f), Offset(lensP.x - glass * 0.34f, lensP.y - glass * 0.46f))
            drawArc(
                Color.White.ga(0.40f), 20f, 70f, false,
                Offset(lensP.x - glass * 0.86f, lensP.y - glass * 0.86f), Size(glass * 1.72f, glass * 1.72f),
                style = Stroke(max(1.0f * u, glass * 0.05f), cap = StrokeCap.Round)
            )
            drawCircle(frame, glass, lensP, style = Stroke(1.8f * u))
        }
    })

    // ---- крылья фотоэлементов: объёмные панели с толщиной, ячейками и золотой токопроводящей сеткой
    val wingN = loc(0f, 0f, 1f)
    val wingLit = abs(gpsShade(wingN.x, wingN.y, wingN.z))
    val fx = 0.30f + 0.70f * unfold.coerceIn(0f, 1f)
    val busGold = Color(0xFFE2B04A)
    for (sd in intArrayOf(-1, 1)) {
        val s = sd.toFloat()
        // штанга крыла: металлический цилиндр с бликом
        val b0 = loc(s * r0 * 0.98f, -0.04f, 0f)
        val b1 = loc(s * 0.86f, -0.04f, 0f)
        val pb0 = scr(b0)
        val pb1 = scr(b1)
        items.add(GpsItem((b0.z + b1.z) / 2f - 0.02f) {
            drawLine(Color(0xFF1B2333), pb0, pb1, 4.6f * u)
            drawLine(steel, pb0, pb1, 3.2f * u)
            drawLine(Color.White.ga(0.55f), pb0 + Offset(0f, -0.8f * u), pb1 + Offset(0f, -0.8f * u), 1.0f * u)
        })
        for (j in 0..1) {
            val xa = s * (0.84f + j * 0.64f * fx)
            val xb = s * (0.84f + j * 0.64f * fx + 0.60f * fx)
            val p1 = loc(xa, -0.44f, 0f)
            val p2 = loc(xa, 0.34f, 0f)
            val p3 = loc(xb, 0.34f, 0f)
            val p4 = loc(xb, -0.44f, 0f)
            // тыльная сторона со сдвигом на толщину панели
            val t1 = loc(xa, -0.44f, -0.05f)
            val t2 = loc(xa, 0.34f, -0.05f)
            val t3 = loc(xb, 0.34f, -0.05f)
            val t4 = loc(xb, -0.44f, -0.05f)
            val q1 = scr(p1)
            val q2 = scr(p2)
            val q3 = scr(p3)
            val q4 = scr(p4)
            val path = quad(q1, q2, q3, q4)
            val back = quad(scr(t1), scr(t2), scr(t3), scr(t4))
            val sweepF = (clock * 0.26f + j * 0.37f + (if (sd < 0) 0f else 0.5f)) % 1f
            val bandC = -0.30f + 1.60f * sweepF
            val spec = wingLit * wingLit * wingLit
            val bandA = (0.10f + 0.55f * spec + 0.10f * energy.coerceAtMost(1f)).coerceAtMost(0.80f)
            items.add(GpsItem((p1.z + p2.z + p3.z + p4.z) / 4f - 0.01f) {
                drawPath(back, Color(0xFF5A6A85))
                drawPath(back, Color.Black.ga(0.6f), style = Stroke(1.0f * u))
                val c0 = colorLerp(Color(0xFF0A1B3D), Color(0xFF1A4590), 0.15f + 0.55f * wingLit)
                val c1 = colorLerp(Color(0xFF12306A), Color(0xFF3A7BD0), 0.10f + 0.55f * wingLit)
                drawPath(path, Brush.linearGradient(listOf(c1, c0, c0), start = q1, end = q3))
                val cols = 5
                val rows = 4
                // отдельные фотоэлементы: лёгкая шахматная разница яркости
                if (sz > 10f * u) {
                    for (cI in 0 until cols) {
                        for (rI in 0 until rows) {
                            if ((cI + rI) % 2 == 0) continue
                            val ca = cI / cols.toFloat()
                            val cb = (cI + 1) / cols.toFloat()
                            val ra = rI / rows.toFloat()
                            val rb = (rI + 1) / rows.toFloat()
                            val cell = quad(
                                gpsLerp(gpsLerp(q1, q4, ca), gpsLerp(q2, q3, ca), ra),
                                gpsLerp(gpsLerp(q1, q4, cb), gpsLerp(q2, q3, cb), ra),
                                gpsLerp(gpsLerp(q1, q4, cb), gpsLerp(q2, q3, cb), rb),
                                gpsLerp(gpsLerp(q1, q4, ca), gpsLerp(q2, q3, ca), rb)
                            )
                            drawPath(cell, Color(0xFF6FB0FF).ga(0.10f + 0.10f * wingLit))
                        }
                    }
                }
                // золотая токопроводящая сетка: тонкие линии + две толстые шины
                for (cI in 1 until cols) {
                    val f = cI / cols.toFloat()
                    val thick = cI == 2 || cI == 3
                    drawLine(busGold.ga(if (thick) 0.95f else 0.60f), q1 + (q4 - q1) * f, q2 + (q3 - q2) * f, (if (thick) 1.5f else 0.8f) * u)
                }
                for (rI in 1 until rows) {
                    val f = rI / rows.toFloat()
                    drawLine(busGold.ga(0.55f), q1 + (q2 - q1) * f, q4 + (q3 - q4) * f, 0.8f * u)
                }
                // солнечный блик: диагональная полоса
                val pw = sqrt((q4.x - q1.x) * (q4.x - q1.x) + (q4.y - q1.y) * (q4.y - q1.y))
                val ga = q1 + (q4 - q1) * bandC
                val gb = q2 + (q3 - q2) * (bandC + 0.30f)
                clipPath(path) {
                    drawLine(Color(0xFF9FD4FF).ga(0.18f * bandA), ga, gb, pw * 0.24f)
                    drawLine(Color(0xFFCDE8FF).ga(0.40f * bandA), ga, gb, pw * 0.10f)
                    drawLine(Color(0xFFFFF6D6).ga(0.90f * bandA), ga, gb, max(1.2f * u, pw * 0.028f), cap = StrokeCap.Round)
                }
                drawPath(path, frame.ga(0.95f), style = Stroke(1.5f * u))
                drawLine(Color.White.ga(0.55f), q1, q4, 1.0f * u)
            })
        }
    }

    // ---- параболические антенны: чаша с толщиной, металлическим ободом, рёбрами, опорами и облучателем
    fun addDish(d: GpsV3Local, rad: Float, rimC: Color, midC: Color, mastFrom: GpsV3Local?, ledCol: Color?, spinDir: Float = 0f) {
        val ax = d.nx
        val ay = d.ny
        val az = d.nz
        val ul = max(sqrt(ay * ay + ax * ax), 0.0001f)
        val ux = ay / ul
        val uy = -ax / ul
        val uz = 0f
        val vx = ay * uz - az * uy
        val vy = az * ux - ax * uz
        val vz = ax * uy - ay * ux
        val m = 28
        val dep = rad * 0.38f
        fun rimW(th: Float, k: Float, off: Float): GpsV3 = loc(
            d.x + ax * off + rad * k * (cos(th) * ux + sin(th) * vx),
            d.y + ay * off + rad * k * (cos(th) * uy + sin(th) * vy),
            d.z + az * off + rad * k * (cos(th) * uz + sin(th) * vz)
        )
        val rimF = List(m) { j -> scr(rimW(twoPi * j / m, 1f, 0f)) }
        val rimB = List(m) { j -> scr(rimW(twoPi * j / m, 0.30f, -dep)) }
        val faceNrm = loc(ax, ay, az)
        val showsInside = faceNrm.z > 0f
        val cw = loc(d.x, d.y, d.z)
        val cp = scr(cw)
        val feedW = loc(d.x + ax * rad * 0.8f, d.y + ay * rad * 0.8f, d.z + az * rad * 0.8f)
        val feedP = scr(feedW)
        val mastP = mastFrom?.let { scr(loc(it.x, it.y, it.z)) }
        val rimPath = Path().apply {
            moveTo(rimF[0].x, rimF[0].y)
            for (j in 1 until m) lineTo(rimF[j].x, rimF[j].y)
            close()
        }
        val spA = spinDir * clock * 0.5f
        items.add(GpsItem(cw.z + 0.05f) {
            if (mastP != null) {
                drawLine(Color(0xFF1B2333), mastP, cp, 3.6f * u)
                drawLine(steel, mastP, cp, 2.2f * u)
            }
            // внешняя оболочка чаши: сегменты с затенением по углу
            for (j in 0 until m) {
                val j2 = (j + 1) % m
                val shell = Path().apply {
                    moveTo(rimF[j].x, rimF[j].y); lineTo(rimF[j2].x, rimF[j2].y)
                    lineTo(rimB[j2].x, rimB[j2].y); lineTo(rimB[j].x, rimB[j].y); close()
                }
                val sh = 0.5f + 0.5f * cos(twoPi * j / m + 0.9f)
                drawPath(shell, colorLerp(Color(0xFF0C121E), Color(0xFF5E6D86), sh))
            }
            if (showsInside) {
                // вогнутая внутренность: тёмный центр, светлый ободок со стороны света
                drawPath(
                    rimPath,
                    Brush.radialGradient(
                        listOf(midC, colorLerp(midC, rimC, 0.45f), rimC),
                        center = cp + Offset(-sz * rad * 0.22f, -sz * rad * 0.20f), radius = sz * rad * 1.25f
                    )
                )
                // концентрические канавки отражателя и радиальные рёбра
                for (kk in floatArrayOf(0.66f, 0.33f)) {
                    val ring = Path().apply {
                        for (j in 0 until m) {
                            val q = gpsLerp(cp, rimF[j], kk)
                            if (j == 0) moveTo(q.x, q.y) else lineTo(q.x, q.y)
                        }
                        close()
                    }
                    drawPath(ring, Color.Black.ga(0.38f), style = Stroke(1.0f * u))
                }
                for (j in 0 until 8) {
                    val a = spA + twoPi * j / 8f
                    val ri = rimAtScr(cp, rimF, a, m)
                    drawLine(Color.Black.ga(0.35f), cp, ri, 1.0f * u)
                    drawLine(Color.White.ga(0.22f), cp + Offset(0.8f * u, -0.8f * u), ri + Offset(0.8f * u, -0.8f * u), 0.7f * u)
                }
            } else {
                drawPath(
                    rimPath,
                    Brush.radialGradient(
                        listOf(Color(0xFFA9B6CC), Color(0xFF4B5A74), Color(0xFF111A2A)),
                        center = cp + Offset(-sz * rad * 0.25f, -sz * rad * 0.25f), radius = sz * rad * 1.3f
                    )
                )
            }
            // толстый металлический обод: тёмная подложка + светлая кромка
            drawPath(rimPath, Color.Black.ga(0.75f), style = Stroke(3.0f * u))
            drawPath(rimPath, frame, style = Stroke(1.8f * u))
            drawPath(rimPath, Color.White.ga(0.60f), style = Stroke(0.8f * u))
            if (showsInside) {
                // три опоры облучателя и сам облучатель
                for (j in intArrayOf(0, 9, 19)) {
                    drawLine(Color(0xFF111826), rimF[j], feedP, 2.2f * u)
                    drawLine(frame.ga(0.90f), rimF[j], feedP, 1.0f * u)
                }
                drawCircle(Color(0xFF0B101C), max(2.4f * u, sz * 0.030f), feedP)
                if (ledCol != null) {
                    drawCircle(ledCol.ga(0.45f), 5f * u, feedP)
                    drawCircle(ledCol, 2.0f * u, feedP)
                } else {
                    drawCircle(Color.White.ga(0.9f), 1.6f * u, feedP)
                }
            }
        })
    }
    for (sd in intArrayOf(-1, 1)) {
        val s = sd.toFloat()
        // верхние тарелки плавно поворачиваются в поиске сигнала: качание по азимуту (две несущие частоты) и лёгкий наклон
        val sw = 0.62f * sin(clock * 0.85f + s * 1.7f) + 0.22f * sin(clock * 1.9f + s)
        val tl = 0.14f * sin(clock * 0.63f + s * 0.9f)
        val cs = cos(sw)
        val sn = sin(sw)
        val bx = s * 0.55f
        val bz = 0.35f
        val dx = bx * cs - bz * sn
        val dz = bx * sn + bz * cs
        val dy = -0.75f + tl
        val l = sqrt(dx * dx + dy * dy + dz * dz)
        addDish(
            GpsV3Local(s * 0.30f, -0.86f, 0f, dx / l, dy / l, dz / l), 0.30f,
            Color(0xFFDCE6F3), Color(0xFF1C2638), GpsV3Local(s * 0.22f, -0.48f, 0f, 0f, 0f, 0f), null, s
        )
    }
    run {
        val l = sqrt(0.5f * 0.5f + 0.7f * 0.7f + 0.5f * 0.5f)
        addDish(
            GpsV3Local(-0.46f, 0.80f, 0.26f, -0.5f / l, 0.7f / l, 0.5f / l), 0.27f,
            Color(0xFF9AA9C2), Color(0xFF121A2A), GpsV3Local(-0.36f, 0.36f, 0.12f, 0f, 0f, 0f), Color(0xFF22FF7A)
        )
    }

    // ---- зелёный мигающий маячок на мачте сверху
    val mTop = loc(0f, -1.12f, 0f)
    val mBase = loc(0f, yT, 0f)
    val mt = scr(mTop)
    val mb = scr(mBase)
    val lph = (clock * lampRate) % 1f
    val bl = 0.10f + 0.90f * gpsSmooth(sin(lph * twoPi) * 1.7f + 0.35f)
    items.add(GpsItem(mTop.z + 0.5f) {
        drawLine(Color(0xFF1B2333), mb, mt, 2.8f * u)
        drawLine(steel, mb, mt, 1.6f * u)
        val gR = sz * (0.28f + 0.80f * bl)
        drawCircle(
            Brush.radialGradient(
                listOf(greenBeacon.ga(0.85f * bl), greenBeacon.ga(0.25f * bl), Color.Transparent), center = mt, radius = gR
            ),
            radius = gR, center = mt
        )
        drawCircle(greenBeacon.ga(0.35f + 0.60f * bl), sz * 0.09f, mt)
        drawCircle(Color.White.ga(0.90f * bl), sz * 0.04f, mt)
        val fl = sz * (0.30f + 0.45f * bl)
        drawLine(greenBeacon.ga(0.7f * bl), Offset(mt.x - fl, mt.y), Offset(mt.x + fl, mt.y), 1.1f * u)
        drawLine(greenBeacon.ga(0.7f * bl), Offset(mt.x, mt.y - fl), Offset(mt.x, mt.y + fl), 1.1f * u)
    })

    // ---- два тонких (1.3 dp) наклонённых 3D-кольца вокруг корпуса (только в крупном пролёте).
    // Задняя дуга рисуется за корпусом, передняя поверх; кольца прецессируют в противоположные стороны, без пестроты
    if (tk > 0.02f) {
        val gyR = (yT + yB) * 0.5f
        val zc = loc(0f, gyR, 0f).z
        val segN = 72
        val lw = 1.3f * u
        for (ri in 0..1) {
            val rad = if (ri == 0) 1.34f else 1.66f
            val tilt = if (ri == 0) 1.00f else 0.78f
            val phi = if (ri == 0) clock * 0.70f else -clock * 0.52f + 1.3f
            val col = if (ri == 0) GPS_RING_CYAN else GPS_RING_SOFT
            val ct = cos(tilt)
            val st = sin(tilt)
            val cphi = cos(phi)
            val sphi = sin(phi)
            val pts3 = List(segN + 1) { j ->
                val th = twoPi * j / segN
                val x0 = rad * cos(th)
                val y0 = -rad * sin(th) * st
                val z0 = rad * sin(th) * ct
                loc(x0 * cphi + z0 * sphi, gyR + y0, -x0 * sphi + z0 * cphi)
            }
            val pts2 = pts3.map { scr(it) }
            val front = Path()
            val back = Path()
            var fOpen = false
            var bOpen = false
            for (j in 0 until segN) {
                val zz = (pts3[j].z + pts3[j + 1].z) * 0.5f - zc
                if (zz >= 0f) {
                    if (!fOpen) { front.moveTo(pts2[j].x, pts2[j].y); fOpen = true }
                    front.lineTo(pts2[j + 1].x, pts2[j + 1].y)
                    bOpen = false
                } else {
                    if (!bOpen) { back.moveTo(pts2[j].x, pts2[j].y); bOpen = true }
                    back.lineTo(pts2[j + 1].x, pts2[j + 1].y)
                    fOpen = false
                }
            }
            items.add(GpsItem(-3f) {
                drawPath(back, col.ga(0.40f * tk), style = Stroke(lw, cap = StrokeCap.Round))
            })
            items.add(GpsItem(3f) {
                drawPath(front, col.ga(0.10f * tk), style = Stroke(lw * 3.2f, cap = StrokeCap.Round))
                drawPath(front, col.ga(0.95f * tk), style = Stroke(lw, cap = StrokeCap.Round))
            })
        }
    }

    items.sortBy { it.z }
    for (item in items) item.draw(this)
}

/** Точка на ободе тарелки в экранных координатах по углу [a] (линейная интерполяция между опорными точками обода). */
private fun rimAtScr(cp: Offset, rim: List<Offset>, a: Float, m: Int): Offset {
    val t = (((a / (2f * PI.toFloat())) % 1f) + 1f) % 1f * m
    val i0 = t.toInt() % m
    val i1 = (i0 + 1) % m
    return gpsLerp(rim[i0], rim[i1], t - t.toInt())
}

/** Точка и направление (единичный вектор взгляда тарелки) в локальных координатах командного спутника. */
private class GpsV3Local(val x: Float, val y: Float, val z: Float, val nx: Float, val ny: Float, val nz: Float)

/**
 * Зонд-разведчик в стиле «Спутник-1»: хромированно-золотой шар с поясом, четыре тонкие антенны-уса, маленькие
 * синие крылья-панели и мигающий красный маячок. Кувыркается мягко, на Землю не смотрит: лучи идут снизу шара.
 */
private fun DrawScope.drawGpsProbe(
    g: GpsRig, clock: Float, tw: Float, accent: Color, unfold: Float, glow: Float, beat: Float
) {
    if (g.sz < 1.5f) return
    val u = 1.dp.toPx()
    val twoPi = 2f * PI.toFloat()
    val c = g.c
    val sz = g.sz
    val body = 0.62f
    val frame = Color(0xFFD6E0F0)
    val steel = Color(0xFFB8C4D8)
    val red = Color(0xFFFF2B3A)
    val ph = clock * 2.6f + c.x * 0.011f
    val items = ArrayList<GpsItem>(20)

    val gr = sz * 2.6f
    drawCircle(
        Brush.radialGradient(listOf(accent.ga(0.07f + 0.10f * glow + 0.08f * beat), Color.Transparent), center = c, radius = gr),
        radius = gr, center = c
    )

    // ---- шар: золото с хромированным бликом
    val bodyPx = body * sz * 1.03f
    items.add(GpsItem(0f) {
        drawCircle(
            Brush.radialGradient(
                listOf(Color(0xFFFFF6CC), Color(0xFFE6B53C), Color(0xFF9A6A12), Color(0xFF3A2405)),
                center = Offset(c.x - bodyPx * 0.34f, c.y - bodyPx * 0.40f), radius = bodyPx * 1.6f
            ),
            radius = bodyPx, center = c
        )
        drawCircle(Color(0xFF3A2405).ga(0.8f), bodyPx, c, style = Stroke(1.4f * u))
    })

    // ---- хромированные пояса (только передняя половина)
    fun addBelt(yy: Float, widthU: Float, col: Color) {
        val rr = sqrt(max(body * body - yy * yy, 0.0001f))
        val n = 44
        fun pt(th: Float): GpsV3 = g.rot(rr * cos(th), yy, rr * sin(th))
        val front = Path()
        var prev = pt(0f)
        for (j in 1..n) {
            val cur = pt(twoPi * j / n)
            if (prev.z >= 0f && cur.z >= 0f) {
                val pa = g.pr(prev)
                val pb = g.pr(cur)
                front.moveTo(pa.x, pa.y)
                front.lineTo(pb.x, pb.y)
            }
            prev = cur
        }
        items.add(GpsItem(0.02f) {
            drawPath(front, Color(0xFF3A2405).ga(0.6f), style = Stroke(widthU * 2.6f * u, cap = StrokeCap.Round))
            drawPath(front, col, style = Stroke(widthU * u, cap = StrokeCap.Round))
        })
    }
    addBelt(0.02f, 2.6f, frame)
    addBelt(0.24f, 1.2f, steel.ga(0.85f))

    // ---- четыре тонкие антенны-уса, сзади-вверх (как у «Спутника-1»)
    for (k in 0..3) {
        val th = PI.toFloat() / 4f + k * PI.toFloat() / 2f
        val vl = sqrt(0.55f * 0.55f + 0.78f * 0.78f + 0.55f * 0.55f)
        val b = g.rot(body * 0.55f * cos(th) / vl * 1.8f, -body * 0.78f / vl * 1.8f, body * 0.55f * sin(th) / vl * 1.8f)
        val dx = 0.55f * cos(th) + 0.65f
        val dy = -0.60f
        val dz = 0.55f * sin(th)
        val dl = sqrt(dx * dx + dy * dy + dz * dz)
        val t = g.rot(
            body * 0.55f * cos(th) / vl * 1.8f + dx / dl * 1.50f,
            -body * 0.78f / vl * 1.8f + dy / dl * 1.50f,
            body * 0.55f * sin(th) / vl * 1.8f + dz / dl * 1.50f
        )
        val pb = g.pr(b)
        val pt = g.pr(t)
        items.add(GpsItem((b.z + t.z) / 2f) {
            drawLine(Color(0xFF1B2333).ga(0.7f), pb, pt, 2.6f * u)
            drawLine(frame, pb, pt, 1.4f * u)
            drawCircle(frame, 1.6f * u, pt)
        })
    }

    // ---- маленькие синие крылья-панели
    val fx = 0.35f + 0.65f * unfold.coerceIn(0f, 1f)
    for (sd in intArrayOf(-1, 1)) {
        val s = sd.toFloat()
        val a0 = g.rot(s * body * 0.97f, 0f, 0f)
        val a1 = g.rot(s * 0.92f, 0f, 0f)
        val pa0 = g.pr(a0)
        val pa1 = g.pr(a1)
        items.add(GpsItem((a0.z + a1.z) / 2f) { drawLine(steel, pa0, pa1, 2.2f * u) })
        val xa = s * 0.94f
        val xb = s * (0.94f + 0.78f * fx)
        val p1 = g.rot(xa, -0.20f, 0f)
        val p2 = g.rot(xa, 0.20f, 0f)
        val p3 = g.rot(xb, 0.24f, 0f)
        val p4 = g.rot(xb, -0.24f, 0f)
        val nrm = gpsCross(
            GpsV3(p2.x - p1.x, p2.y - p1.y, p2.z - p1.z),
            GpsV3(p4.x - p1.x, p4.y - p1.y, p4.z - p1.z)
        )
        val lit = abs(gpsShade(nrm.x, nrm.y, nrm.z))
        val q1 = g.pr(p1)
        val q2 = g.pr(p2)
        val q3 = g.pr(p3)
        val q4 = g.pr(p4)
        val path = Path().apply {
            moveTo(q1.x, q1.y); lineTo(q2.x, q2.y); lineTo(q3.x, q3.y); lineTo(q4.x, q4.y); close()
        }
        val fill = colorLerp(Color(0xFF0D254C), Color(0xFF2F7BE0), 0.20f + 0.55f * lit)
        items.add(GpsItem((p1.z + p2.z + p3.z + p4.z) / 4f) {
            drawPath(path, fill)
            for (f in floatArrayOf(0.33f, 0.66f)) {
                drawLine(frame.ga(0.45f), q1 + (q4 - q1) * f, q2 + (q3 - q2) * f, 0.8f * u)
            }
            drawLine(frame.ga(0.45f), (q1 + q2) * 0.5f, (q4 + q3) * 0.5f, 0.8f * u)
            drawPath(path, frame.ga(0.95f), style = Stroke(1.1f * u))
        })
    }

    // ---- красный мигающий маячок на коротком штыре
    val lTop = g.rot(0f, body * 1.55f, 0f)
    val lBase = g.rot(0f, body * 0.98f, 0f)
    val lp = g.pr(lTop)
    val lb = g.pr(lBase)
    val bl = if (sin(ph) > -0.15f) 0.35f + 0.65f * (0.5f + 0.5f * sin(ph * 1.0f)) else 0.10f
    items.add(GpsItem(lTop.z + 0.5f) {
        drawLine(steel, lb, lp, 1.6f * u)
        val gR = sz * (0.22f + 0.62f * bl)
        drawCircle(
            Brush.radialGradient(listOf(red.ga(0.85f * bl), red.ga(0.25f * bl), Color.Transparent), center = lp, radius = gR),
            radius = gR, center = lp
        )
        drawCircle(red.ga(0.35f + 0.60f * bl), sz * 0.08f, lp)
        drawCircle(Color.White.ga(0.85f * bl), sz * 0.035f, lp)
    })

    items.sortBy { it.z }
    for (item in items) item.draw(this)
}

// ---------------------------------------------------------------- сигналы

private class GroundInfo(val p: Offset, val ang: Float, val zf: Float, val front: Boolean)

private fun gpsGroundInfo(c: Offset, r: Float, v: GpsV3): GroundInfo {
    val l = max(gpsLen(v), 0.001f)
    val nx = v.x / l
    val ny = v.y / l
    val nz = v.z / l
    return GroundInfo(Offset(c.x + nx * r, c.y + ny * r), atan2(ny, nx) / GPS_DEG, max(nz, 0f), nz > 0.03f)
}

/** Расходящиеся круговые волны вокруг точки. */
private fun DrawScope.drawWaveRings(
    center: Offset, clock: Float, minR: Float, maxR: Float, col: Color, count: Int, alpha: Float, period: Float
) {
    if (alpha < 0.01f) return
    val u = 1.dp.toPx()
    for (k in 0 until count) {
        val ph = ((clock / period) + k.toFloat() / count) % 1f
        val rr = minR + (maxR - minR) * ph
        val a = (alpha * (1f - ph) * gpsSmooth(ph * 6f)).coerceIn(0f, 1f)
        drawCircle(col.copy(alpha = a * 0.30f), rr, center, style = Stroke(5f * u * (1f - ph) + 1f * u))
        drawCircle(col.copy(alpha = a), rr, center, style = Stroke(1.5f * u * (1f - ph) + 0.6f * u))
    }
}

/** Световой конус от спутника к поверхности. */
private fun DrawScope.drawCone(sp: Offset, gp: Offset, halfWidth: Float, col: Color, alpha: Float) {
    if (alpha < 0.01f) return
    val dx = gp.x - sp.x
    val dy = gp.y - sp.y
    val len = hypot(dx, dy)
    if (len < 4f) return
    val nx = -dy / len
    val ny = dx / len
    val path = Path().apply {
        moveTo(sp.x, sp.y)
        lineTo(gp.x + nx * halfWidth, gp.y + ny * halfWidth)
        lineTo(gp.x - nx * halfWidth, gp.y - ny * halfWidth)
        close()
    }
    drawPath(
        path,
        Brush.linearGradient(
            listOf(col.copy(alpha = alpha), col.copy(alpha = alpha * 0.12f)),
            start = sp,
            end = gp
        )
    )
}

/** Двойная спираль из двух светящихся нитей вдоль луча. */
private fun DrawScope.drawHelixBeam(a: Offset, b: Offset, clock: Float, amp: Float, c1: Color, c2: Color, alpha: Float) {
    if (alpha < 0.01f) return
    val u = 1.dp.toPx()
    val dx = b.x - a.x
    val dy = b.y - a.y
    val len = hypot(dx, dy)
    if (len < 6f) return
    val nx = -dy / len
    val ny = dx / len
    val n = (len / (9f * u)).toInt().coerceIn(10, 46)
    var p1 = a
    var p2 = a
    val twoPi = 2f * PI.toFloat()
    for (j in 1..n) {
        val s = j / n.toFloat()
        val env = sin(PI.toFloat() * s)
        val ph = s * len / (26f * u) * twoPi - clock * 5f
        val o = amp * env * sin(ph)
        val bx = a.x + dx * s
        val by = a.y + dy * s
        val q1 = Offset(bx + nx * o, by + ny * o)
        val q2 = Offset(bx - nx * o, by - ny * o)
        drawLine(c1.copy(alpha = alpha * 0.25f), p1, q1, 4.5f * u)
        drawLine(c1.copy(alpha = alpha * 0.95f), p1, q1, 1.5f * u)
        drawLine(c2.copy(alpha = alpha * 0.25f), p2, q2, 4.5f * u)
        drawLine(c2.copy(alpha = alpha * 0.95f), p2, q2, 1.5f * u)
        p1 = q1
        p2 = q2
    }
    drawLine(Color.White.copy(alpha = alpha * 0.45f), a, b, 1f * u)
}

/** Светящийся пакет данных с хвостом-кометой. */
private fun DrawScope.drawPacket(p: Offset, from: Offset, col: Color, alpha: Float) {
    if (alpha < 0.01f) return
    val u = 1.dp.toPx()
    val dx = from.x - p.x
    val dy = from.y - p.y
    val l = max(hypot(dx, dy), 0.001f)
    val ux = dx / l
    val uy = dy / l
    for (k in 5 downTo 1) {
        val q = Offset(p.x + ux * k * 5f * u, p.y + uy * k * 5f * u)
        drawCircle(col.copy(alpha = alpha * (1f - k / 6f) * 0.7f), (4.4f - k * 0.55f) * u, q)
    }
    drawCircle(col.copy(alpha = alpha * 0.35f), 10f * u, p)
    drawCircle(Color.White.copy(alpha = alpha), 2.6f * u, p)
}

/**
 * Вихрь вокруг точки: спиральные рукава из светящихся точек вращаются и «стекают» наружу,
 * в начале и в конце пути точки гаснут. [dir] = 1 или -1 — направление закрутки.
 */
private fun DrawScope.drawVortex(
    center: Offset, rIn: Float, rOut: Float, clock: Float, col: Color, col2: Color,
    arms: Int, dir: Float, alpha: Float
) {
    if (alpha < 0.01f) return
    val u = 1.dp.toPx()
    val twoPi = 2f * PI.toFloat()
    val dots = 12
    for (a in 0 until arms) {
        val base = twoPi * a / arms + clock * 2.4f * dir
        for (j in 0 until dots) {
            val f = (j / dots.toFloat() + clock * 0.32f) % 1f
            val rr = rIn + (rOut - rIn) * f
            val ang = base + dir * f * 2.8f
            val pos = Offset(center.x + cos(ang) * rr, center.y + sin(ang) * rr)
            val fade = sin(PI.toFloat() * f)
            val c = if (j % 3 == 0) col2 else col
            drawCircle(c.copy(alpha = (alpha * 0.22f * fade).coerceIn(0f, 1f)), (4.4f * (1f - 0.5f * f) + 1f) * u, pos)
            drawCircle(c.copy(alpha = (alpha * 0.9f * fade).coerceIn(0f, 1f)), (2.0f * (1f - 0.6f * f) + 0.5f) * u, pos)
        }
    }
}

/** Вихрь на поверхности Земли в точке касания луча (сплюснут перспективой). */
private fun DrawScope.drawGroundVortex(g: GroundInfo, clock: Float, col: Color, alpha: Float) {
    if (alpha < 0.01f || !g.front) return
    val u = 1.dp.toPx()
    val zf = 0.25f + 0.75f * g.zf
    val twoPi = 2f * PI.toFloat()
    rotate(g.ang, pivot = g.p) {
        for (a in 0 until 2) {
            val base = twoPi * a / 2f + clock * 3f
            for (j in 0 until 10) {
                val f = (j / 10f + clock * 0.4f) % 1f
                val rr = (3f + 30f * f) * u
                val ang = base + f * 3.2f
                val pos = Offset(g.p.x + cos(ang) * rr * zf, g.p.y + sin(ang) * rr)
                val fade = sin(PI.toFloat() * f)
                drawCircle(col.copy(alpha = (alpha * 0.85f * fade).coerceIn(0f, 1f)), (1.9f * (1f - 0.5f * f) + 0.5f) * u, pos)
            }
        }
    }
}

/** Круги по поверхности Земли в точке касания луча (сплюснуты перспективой). */
private fun DrawScope.drawGroundRipple(g: GroundInfo, clock: Float, col: Color, alpha: Float) {
    if (alpha < 0.01f || !g.front) return
    val u = 1.dp.toPx()
    val zf = 0.25f + 0.75f * g.zf
    drawCircle(
        Brush.radialGradient(listOf(col.copy(alpha = 0.85f * alpha), Color.Transparent), center = g.p, radius = 24f * u),
        radius = 24f * u,
        center = g.p
    )
    for (k in 0..2) {
        val ph = (clock * 0.8f + k / 3f) % 1f
        val rr = (4f + 34f * ph) * u
        rotate(g.ang, pivot = g.p) {
            drawOval(
                col.copy(alpha = (0.85f * (1f - ph) * alpha).coerceIn(0f, 1f)),
                topLeft = Offset(g.p.x - rr * zf, g.p.y - rr),
                size = Size(rr * 2f * zf, rr * 2f),
                style = Stroke(1.7f * u)
            )
        }
    }
    drawCircle(Color.White.copy(alpha = alpha), 2.8f * u, g.p)
}

/** Звёздный блеск (4 луча) вокруг точки. */
/**
 * Лазер-волна от излучателя [a] к точке [b]: яркая жила, неоновое свечение, бегущая синусоидальная волна
 * и кольца, летящие к цели. prog — длина луча (0..1), alpha — общая яркость.
 */
private fun DrawScope.drawLaser(a: Offset, b: Offset, prog: Float, clock: Float, alpha: Float) {
    if (alpha < 0.01f || prog < 0.01f) return
    val u = 1.dp.toPx()
    val head = gpsLerp(a, b, prog)
    val dx = head.x - a.x
    val dy = head.y - a.y
    val len = max(hypot(dx, dy), 1f)
    val nx = -dy / len
    val ny = dx / len
    drawLine(GPS_CYAN.copy(alpha = 0.16f * alpha), a, head, 22f * u, cap = StrokeCap.Round)
    drawLine(GPS_CYAN.copy(alpha = 0.34f * alpha), a, head, 10f * u, cap = StrokeCap.Round)
    drawLine(Color.White.copy(alpha = 0.95f * alpha), a, head, 2.6f * u, cap = StrokeCap.Round)
    // бегущая волна вокруг луча
    val n = 28
    var prev1 = a
    var prev2 = a
    for (k in 1..n) {
        val f = k / n.toFloat()
        val p = gpsLerp(a, head, f)
        val env = sin(PI.toFloat() * f)
        val o = 11f * u * env * sin(f * 22f - clock * 16f)
        val q1 = Offset(p.x + nx * o, p.y + ny * o)
        val q2 = Offset(p.x - nx * o, p.y - ny * o)
        drawLine(GPS_PINK.copy(alpha = 0.85f * alpha), prev1, q1, 1.8f * u)
        drawLine(GPS_VIOLET.copy(alpha = 0.7f * alpha), prev2, q2, 1.5f * u)
        prev1 = q1
        prev2 = q2
    }
    // кольца-импульсы, летящие вдоль луча к цели
    val ang = atan2(dy, dx) / GPS_DEG
    for (j in 0..4) {
        val ph = (clock * 1.7f + j / 5f) % 1f
        val p = gpsLerp(a, head, ph)
        val rr = (4f + 9f * ph) * u
        rotate(ang, pivot = p) {
            drawOval(
                Color.White.copy(alpha = (1f - ph) * 0.9f * alpha),
                topLeft = Offset(p.x - rr * 0.35f, p.y - rr),
                size = Size(rr * 0.7f, rr * 2f),
                style = Stroke(1.6f * u)
            )
        }
    }
    drawCircle(Color.White.copy(alpha = 0.95f * alpha), 5f * u, head)
    drawCircle(GPS_CYAN.copy(alpha = 0.5f * alpha), 12f * u, head)
}

private fun DrawScope.drawFlare(p: Offset, size: Float, col: Color, alpha: Float) {
    if (alpha < 0.01f) return
    val u = 1.dp.toPx()
    drawLine(col.copy(alpha = alpha), Offset(p.x - size, p.y), Offset(p.x + size, p.y), 1.4f * u)
    drawLine(col.copy(alpha = alpha), Offset(p.x, p.y - size), Offset(p.x, p.y + size), 1.4f * u)
    drawLine(col.copy(alpha = alpha * 0.5f), Offset(p.x - size * 0.6f, p.y - size * 0.6f), Offset(p.x + size * 0.6f, p.y + size * 0.6f), 1f * u)
    drawLine(col.copy(alpha = alpha * 0.5f), Offset(p.x - size * 0.6f, p.y + size * 0.6f), Offset(p.x + size * 0.6f, p.y - size * 0.6f), 1f * u)
    drawCircle(Color.White.copy(alpha = alpha), 2.2f * u, p)
}

/**
 * Круг сигнала на поверхности Земли: все точки на угловом расстоянии [rho] от точки под спутником [s]
 * (единичный вектор в системе экрана: x вправо, y вниз, z к зрителю). Рисуется только видимая половина,
 * по кольцу бежит яркая искра.
 */
private fun DrawScope.drawGpsCap(
    c: Offset, r: Float, s: GpsV3, rho: Float, col: Color, alpha: Float, clock: Float
) {
    if (alpha < 0.01f || rho < 0.01f) return
    val u = 1.dp.toPx()
    val twoPi = 2f * PI.toFloat()
    // базис e1, e2 в плоскости, перпендикулярной направлению на спутник
    val nearPole = abs(s.z) >= 0.9f
    val hx = if (nearPole) 1f else 0f
    val hz = if (nearPole) 0f else 1f
    var e1x = -hz * s.y
    var e1y = hz * s.x - hx * s.z
    var e1z = hx * s.y
    val l1 = max(sqrt(e1x * e1x + e1y * e1y + e1z * e1z), 0.0001f)
    e1x /= l1
    e1y /= l1
    e1z /= l1
    val e2x = s.y * e1z - s.z * e1y
    val e2y = s.z * e1x - s.x * e1z
    val e2z = s.x * e1y - s.y * e1x
    val cr = cos(rho)
    val sr = sin(rho)
    val n = 72
    var prev = Offset.Zero
    var prevOk = false
    for (j in 0..n) {
        val ph = twoPi * j / n
        val cp = cos(ph)
        val sn = sin(ph)
        val px = cr * s.x + sr * (cp * e1x + sn * e2x)
        val py = cr * s.y + sr * (cp * e1y + sn * e2y)
        val pz = cr * s.z + sr * (cp * e1z + sn * e2z)
        val ok = pz > 0.02f
        val o = Offset(c.x + px * r, c.y + py * r)
        if (ok && prevOk) {
            drawLine(col.copy(alpha = 0.22f * alpha), prev, o, 7f * u, cap = StrokeCap.Round)
            drawLine(col.copy(alpha = 0.95f * alpha), prev, o, 1.8f * u)
        }
        prev = o
        prevOk = ok
    }
    // бегущая по кольцу искра
    val sa = clock * 1.6f
    val cp = cos(sa)
    val sn = sin(sa)
    val qx = cr * s.x + sr * (cp * e1x + sn * e2x)
    val qy = cr * s.y + sr * (cp * e1y + sn * e2y)
    val qz = cr * s.z + sr * (cp * e1z + sn * e2z)
    if (qz > 0.05f) {
        val o = Offset(c.x + qx * r, c.y + qy * r)
        drawCircle(col.copy(alpha = 0.35f * alpha), 6f * u, o)
        drawCircle(Color.White.copy(alpha = 0.95f * alpha), 2.4f * u, o)
    }
}

// ---------------------------------------------------------------- вся сцена

private fun DrawScope.drawSpace(
    orbit: Float,
    spinDeg: Float,
    tw: Float,
    clock: Float,
    t: Float,
    mode: Int,
    sigOn: Float,
    glowOn: Float,
    shift: Float,
    lockT: Float,
    zoomT: Float,
    zoomAlpha: Float,
    user: Pair<Float, Float>?,
    flagPos: Pair<Float, Float>?,
    countryIso: String?,
    markerT: Float,
    flag: String?,
    flagScale: Float,
    flagPaint: android.graphics.Paint,
    stars: List<FloatArray>,
    geo: GpsGeoData?,
    sat: GpsSatStyle,
    orbitRate: Float,
    showLockV: Float,
    above: Float,
    stationK: Float,
    s2Run: Boolean
) {
    val u = 1.dp.toPx()
    val w = size.width
    val h = size.height
    val twoPi = 2f * PI.toFloat()

    // туманности и звёзды
    val n1 = Offset(w * 0.18f, h * 0.22f)
    drawCircle(
        GpsEarthBrushes.nebulaA.get(w, h, 0f, 0f) {
            Brush.radialGradient(listOf(Color(0x3A5B2AA8), Color.Transparent), center = n1, radius = w * 0.75f)
        },
        radius = w * 0.75f, center = n1
    )
    val n2 = Offset(w * 0.86f, h * 0.74f)
    drawCircle(
        GpsEarthBrushes.nebulaB.get(w, h, 0f, 0f) {
            Brush.radialGradient(listOf(Color(0x2E0E8FA0), Color.Transparent), center = n2, radius = w * 0.8f)
        },
        radius = w * 0.8f, center = n2
    )
    for (s in stars) {
        val k = if (s[4] < 0.5f) 1f else 2f
        val tt = 0.5f + 0.5f * sin(twoPi * (tw * k + s[3]))
        val a = (0.25f + 0.75f * tt).coerceIn(0f, 1f)
        val col = when {
            s[3] < 0.2f -> Color(0xFFBFE8FF)
            s[3] > 0.85f -> Color(0xFFFFE9B8)
            else -> Color.White
        }
        drawCircle(col.copy(alpha = a), s[2] * 0.7f * u, Offset(s[0] * w, s[1] * h))
    }
    // геометрия Земли: базовая (вся планета) и приближенная
    val r0 = min(w * 0.28f, h * 0.27f) * (1f - 0.20f * shift)
    val c0 = Offset(w / 2f, h * (0.46f - 0.20f * shift))
    val bigK = (0.42f * min(w, h * 0.85f) / (r0 * max(zoomAlpha, 0.012f))).coerceIn(1.6f, 26f)
    val zoomScale = exp(ln(bigK) * zoomT)
    val r = r0 * zoomScale

    val tgtLon = flagPos?.first ?: user?.first
    val tgtLat = flagPos?.second ?: user?.second
    val target = if (tgtLon != null) -tgtLon else spinDeg
    val diff = fm360(target - spinDeg + 180f) - 180f
    // в шоу (mode 2) Земля сама поворачивается точкой пользователя к нам, чтобы лазер попал именно в неё
    val showLock = if (mode == 2 && t >= 0f && t <= GPS_SHOW_S + 0.3f) gpsSmooth(showLockV) else 0f
    val lockEff = max(lockT, showLock)
    val rot = spinDeg + diff * lockEff
    val tilt = (tgtLat ?: 0f) * lockEff
    val earth = GpsEarth(c0, r, rot, tilt)

    // три спутника: главный (0, всегда на орбите) и два помощника (1..2, только в сценарии 2). У каждого своя фаза
    // на орбите и своя точка зависания в шоу; помощники сидят внутри станции и вылетают вверх через люк на верху
    val satK = 1f - gpsSmooth(zoomT * 3f)
    val showT = if (mode == 2) t else -1f
    fun screen(v: GpsV3): Offset = Offset(c0.x + v.x * r0, c0.y + v.y * r0)
    val helperK = gpsSmooth(stationK)
    val nSat = if (helperK > 0.02f) 3 else 1

    // люк: над мачтой по оси станции; из него помощники выходят строго вверх
    val axisX = w * (StationLayout.AXIS_X_FRAC + gpsStationSlide(showT) * GPS_SLIDE_W)
    // положение станции на экране: масштаб вокруг центра её вида и сдвиг вниз при подлёте (то же делает StationView3D)
    val stSc = gpsStationScale(showT)
    val stCy = h * StationLayout.VIEW_H_FRAC * 0.5f
    val stLift = gpsStationLift(showT) * h
    val gateY = StationLayout.screenY(StationLayout.BEACON_MODEL_Y + GPS_GATE_ABOVE, h)
    val gateYs = stCy + stLift + (gateY - stCy) * stSc
    val topV = GpsV3((axisX - c0.x) / r0, (gateYs - c0.y) / r0, 0.3f)
    // люк на верху станции: открывается, чтобы выпустить помощников, и снова, чтобы принять их
    val hatchOpen = gpsHatchOpen(showT)
    val helpersOut = gpsHelpersOut(showT)
    val gateP = Offset(axisX, gateYs)

    if (stationK > 0.01f) {
        val stA = stationK * gpsStationFade(showT) * (1f - gpsSmooth(zoomT * 2.5f))
        if (GPS_STATION_3D) {
            // огни и ореолы рисуются в системе координат станции (масштаб и сдвиг при подлёте к экрану)
            withTransform({
                translate(axisX * (1f - stSc), stCy * (1f - stSc) + stLift)
                scale(stSc, stSc, pivot = Offset.Zero)
            }) {
                drawGpsStationGlow(w, h, clock, stA, hatchOpen, helpersOut, axisX, stSc)
            }
        } else {
            drawGpsStation(w, h, clock, stA, hatchOpen, helpersOut)
        }
        drawGpsHatch(gateP, w * stSc, hatchOpen, stA)
    }

    val accent = neonColor((clock * 0.045f) % 1f)
    val beat = MusicPulse.pulse.floatValue
    // в начале шоу спутники делают полный оборот и «собираются»: панели складываются и раскрываются
    val wake = if (mode == 2 && t >= 0f) twoPi * (if (s2Run) gpsSmooth((t - 0.1f) / 1.3f) else gpsSmooth((t - 0.2f) / 3.0f)) else 0f
    val foldK = if (mode == 2 && t >= 0f) {
        if (s2Run) 0.6f * gpsSmooth(t / 0.35f) * (1f - gpsSmooth((t - 0.35f) / 0.9f))
        else 0.6f * gpsSmooth(t / 0.7f) * (1f - gpsSmooth((t - 1.0f) / 2.5f))
    } else 0f
    val chargeK = if (mode == 2 && t >= 0f) gpsSmooth((t - 17.3f) / 1.0f) * (1f - gpsSmooth((t - 19.4f) / 0.5f)) else 0f

    val fleet = ArrayList<GpsFleetSat>(3)
    for (i in 0 until nSat) {
        val so = gpsSatAtH(orbit - GPS_SAT_PHASE[i], showT, above, gpsHoverOf(i, stationK, false), gpsHoverOf(i, stationK, true), s2Run)
        val fi = if (i == 0) 1f else gpsHelperF(i - 1, showT)
        val fsm = gpsSmooth(fi)
        val pos = if (i == 0) so.v else gpsFlight(topV, so.v, fi, i - 1)
        // помощник вырастает из люка: пока он внутри станции, его не видно
        val emK = if (i == 0) 1f else gpsSmooth(fi / GPS_EMERGE_SHARE)
        val mainSc = gpsMainScale(gpsOrbitPos(orbit - GPS_SAT_PHASE[0], above).z, gpsHoverK(showT, s2Run))
        val scI = (if (i == 0) so.sc + (mainSc - so.sc) * helperK else (GPS_SLOT_SCALE + (so.sc - GPS_SLOT_SCALE) * fsm) * GPS_HELPER_SCALE)
        val kI = if (i == 0) 1f else helperK
        val visI = if (i == 0) 1f else helperK * gpsSmooth((fi - 0.7f) / 0.3f)
        val pI = screen(pos)
        val szI = r0 * GPS_SAT_SZ * scI * satK * kI * emK
        val vlI = max(gpsLen(pos), 0.001f)
        val eDir = GpsV3(-pos.x / vlI, -pos.y / vlI, -pos.z / vlI)
        // главный спутник при крупном пролёте поднимает ось корпуса в плоскость экрана: идёт боком, а не дном к камере
        val eRig = if (i == 0) gpsHeroAxis(eDir, gpsHeroTurn(scI), clock) else eDir
        val rigI = GpsRig(pI, szI, sat.yaw + wake + i * 1.7f, sat.pitch, sat.roll, eRig)
        val dockFoldI = if (i == 0) 0f else 0.6f * (1f - gpsSmooth((fsm - 0.15f) / 0.6f))
        val unfoldI = (1f - max(foldK, dockFoldI)) * (0.97f + 0.03f * sin(clock * 0.8f + i))
        val scanI = if (i == 0) 1f else helperK * gpsSmooth((fi - 0.34f) / 0.10f)
        fleet.add(GpsFleetSat(pos, scI, pI, szI, kI, visI, rigI, if (i == 0) rigI.feedAt(0.70f) else rigI.feedAt(0.60f), unfoldI, fi, scanI))
    }
    val main = fleet[0]
    val sat0 = GpsSat(main.v, main.sc)
    val spP = main.p
    val szS = main.sz
    val emit = main.emit

    // спутники по ту сторону планеты рисуются до Земли: она их закрывает (оборот главного спутника с глубиной)
    if (satK > 0.05f) {
        for (fl in fleet) {
            if (fl.v.z >= 0f) continue
            if (fl !== main && fl.sz < 1.5f) continue
            drawGpsFleetSat(
                fl === main, fl.rig, clock, tw, accent, fl.unfold, sat.lampRate, glowOn, beat,
                if (fl === main) chargeK else 0f,
                if (fl === main) gpsHeroTurn(fl.sc) else 0f
            )
        }
    }
    drawGpsEarth(earth, clock * 3f, glowOn, geo, zoomScale, if (zoomT > 0.02f) countryIso else null, gpsSmooth(zoomT * 2f), tw)

    // сигнал главного спутника: он зовёт станцию, и она прилетает справа (0.5–3.0 с), потом открывается люк
    val callA = if (showT >= 0f && stationK > 0.01f) stationK * gpsSmooth((showT - GPS_CALL_T) / 0.4f) * (1f - gpsSmooth((showT - 4.85f) / 0.5f)) * satK else 0f
    if (callA > 0.02f) {
        // луч бьёт в станцию, пока она подлетает, проворачивается и замирает у экрана; кольца волны растут вместе с ней
        val stK2 = max(stSc, 0.5f)
        drawHelixBeam(emit, gateP, clock, 5f * u, GPS_CYAN, GPS_VIOLET, 0.8f * callA)
        drawWaveRings(spP, clock, szS * 0.9f, szS * 3.6f, GPS_CYAN, 3, 0.6f * callA, 1.2f)
        drawWaveRings(gateP, clock + 0.5f, w * 0.015f * stK2, w * 0.10f * stK2, GPS_VIOLET, 3, 0.6f * callA, 1.0f)
    }

    // орбитальное кольцо: дальняя часть бледнее, ближняя ярче (видно, пока спутник вылетел)
    if (satK > 0.05f) {
        val n = 90
        var prev: Offset? = null
        for (j in 0..n) {
            val v = gpsOrbitPos(j.toFloat() / n, above)
            val p = screen(v)
            val pv = prev
            if (pv != null) {
                val al = 0.20f * satK * (0.35f + 0.65f * (v.z * 0.5f + 0.5f))
                drawLine(GPS_CYAN.copy(alpha = al * 0.30f), pv, p, 4f * u)
                drawLine(GPS_CYAN.copy(alpha = al), pv, p, 1.1f * u)
            }
            prev = p
        }
    }

    // переливающийся шлейф за каждым спутником
    if (satK > 0.05f) {
        for (i in fleet.indices) {
            val fl = fleet[i]
            val fi = if (i == 0) 1f else gpsHelperF(i - 1, showT)
            val lf = if (i == 0) 1f else gpsSmooth(fi)
            if (fl.sz <= 2f || lf <= 0.05f) continue
            val n = 26
            var prevP = fl.p
            for (k in 1..n) {
                val tk = if (showT < 0f) showT else showT - k * 0.045f
                val q = gpsSatAtH(
                    orbit - GPS_SAT_PHASE[i] - k * 0.045f * orbitRate,
                    tk,
                    above, gpsHoverOf(i, stationK, false), gpsHoverOf(i, stationK, true), s2Run
                )
                val qv = if (i == 0) q.v else gpsFlight(topV, q.v, gpsHelperF(i - 1, tk), i - 1)
                val p = screen(qv)
                // шлейф главного спутника не рисуется поверх Земли, пока он за планетой
                val behind = i == 0 && qv.z < 0f &&
                    (p.x - c0.x) * (p.x - c0.x) + (p.y - c0.y) * (p.y - c0.y) < r0 * r0 * 0.96f
                val f = (1f - k / (n + 1f)) * lf * fl.k
                if (!behind) {
                    val col = neonColor((clock * 0.045f + k * 0.012f + i * 0.2f) % 1f)
                    drawLine(col.ga(0.30f * f * satK), prevP, p, 8f * u * f, cap = StrokeCap.Round)
                    drawLine(Color.White.ga(0.55f * f * satK), prevP, p, 1.5f * u * f, cap = StrokeCap.Round)
                }
                prevP = p
            }
        }
    }

    // сигналы
    if (sigOn > 0.01f && satK > 0.05f) {
        val sg = sigOn * satK
        if (mode == 1) {
            val g = gpsGroundInfo(c0, r0, sat0.v)
            val ramp = gpsSmooth(t / 0.9f) * sg
            val lockK = gpsSmooth((t - 4.2f) / 2f)
            val col = colorLerp(GPS_CYAN, GPS_GREEN, lockK)
            drawWaveRings(spP, clock, szS * 0.9f, szS * 4.8f, col, 3, 0.65f * ramp, 1.4f)
            drawWaveRings(spP, clock + 0.7f, szS * 0.9f, szS * 3.2f, GPS_GOLD, 2, 0.35f * ramp * lockK, 1.1f)
            drawVortex(spP, szS * 0.9f, szS * 3.6f, clock, col, GPS_GOLD, 3, 1f, 0.80f * ramp)
            drawVortex(spP, szS * 1.2f, szS * 2.6f, clock + 3f, Color.White, col, 2, -1f, 0.45f * ramp)
            if (g.front) {
                drawCone(emit, g.p, (22f + 10f * lockK) * u, col, 0.42f * ramp)
                drawHelixBeam(emit, g.p, clock, (6f + 3f * lockK) * u, col, GPS_GOLD, ramp)
                for (k in 0..2) {
                    val ph = (t * 0.5f + k / 3f) % 1f
                    if (ph < 0.5f) drawPacket(gpsLerp(g.p, emit, ph * 2f), g.p, GPS_CYAN, ramp)
                    else drawPacket(gpsLerp(emit, g.p, (ph - 0.5f) * 2f), emit, GPS_GREEN, ramp)
                }
                drawGroundRipple(g, clock, col, ramp)
                drawGroundVortex(g, clock, col, ramp)
            }
            drawFlare(spP + Offset(0f, -szS * 1.9f), szS * (1.4f + 0.5f * sin(clock * 6f)), Color.White, 0.35f * ramp)
        } else if (mode == 2) {
            val sat0P = spP
            val sz0 = szS

            // ---- 0–3.6 с: ПРОБУЖДЕНИЕ. Спутник делает оборот, кольца раскручиваются, волна уходит в космос
            val callK = gpsSmooth(t / 0.4f) * (1f - gpsSmooth((t - 3.0f) / 0.7f)) * sg
            if (callK > 0.01f) {
                for (q in 0..3) {
                    val ph = (t - 0.35f - 0.60f * q) / 2.1f
                    if (ph in 0f..1f) {
                        val rr = sz0 * 0.8f + ph * r0 * 3.4f
                        val a = (1f - ph) * (1f - ph) * callK
                        drawCircle(GPS_CYAN.copy(alpha = 0.22f * a), rr, sat0P, style = Stroke(8f * u * (1f - ph) + 1.5f * u))
                        drawCircle(Color.White.copy(alpha = 0.85f * a), rr, sat0P, style = Stroke(1.5f * u * (1f - ph) + 0.6f * u))
                    }
                }
                drawWaveRings(sat0P, clock, sz0 * 0.9f, sz0 * 4.2f, GPS_CYAN, 3, 0.7f * callK, 1.2f)
                drawVortex(sat0P, sz0 * 0.9f, sz0 * 3.8f, clock, GPS_CYAN, GPS_VIOLET, 3, 1f, 0.8f * callK)
                drawFlare(sat0P, sz0 * (1.7f + 0.5f * sin(clock * 7f)), Color.White, 0.45f * callK)
            }

            // ---- 3.4–17 с: ПОИСК. Луч с тарелки ощупывает поверхность по спирали и сужает круги вокруг вашей точки
            val scA = gpsSmooth((t - 3.4f) / 0.7f) * (1f - gpsSmooth((t - 16.6f) / 0.8f)) * sg
            if (scA > 0.01f) {
                val shrink = gpsSmooth((t - 9.4f) / 7.6f)
                val rad = 0.60f * (1f - shrink) + 0.03f
                val ang = t * 1.7f
                val gx = rad * cos(ang)
                val gy = rad * sin(ang) * 0.85f
                val gz = sqrt(max(0f, 1f - gx * gx - gy * gy))
                val gp = Offset(earth.c.x + gx * earth.r, earth.c.y + gy * earth.r)
                val gi = GroundInfo(gp, atan2(gy, gx) / GPS_DEG, gz, true)
                drawCone(emit, gp, 14f * u, GPS_CYAN, 0.30f * scA)
                drawHelixBeam(emit, gp, clock, 5f * u, GPS_CYAN, GPS_VIOLET, 0.8f * scA)
                drawGroundRipple(gi, clock, GPS_CYAN, scA)
                drawPacket(gpsLerp(gp, emit, (t * 0.7f) % 1f), gp, GPS_GREEN, scA)
            }
            // два помощника ощупывают поверхность по той же спирали, лучи разведены по фазе на 120° и 240°;
            // перед выстрелом оба одновременно передают энергию главному
            val shrinkH = gpsSmooth((t - 9.4f) / 7.6f)
            val radH = 0.60f * (1f - shrinkH) + 0.03f
            val angH = t * 1.7f
            for (i in 1 until fleet.size) {
                val hs = fleet[i]
                val ha = scA * hs.scan
                if (ha < 0.01f) continue
                val hAng = angH + twoPi * i / 3f
                val hgx = radH * cos(hAng)
                val hgy = radH * sin(hAng) * 0.85f
                val hpSpiral = Offset(earth.c.x + hgx * earth.r, earth.c.y + hgy * earth.r)
                // пролёт на низкой орбите: луч бьёт в поверхность прямо под помощником, потом уходит на общую спираль
                val lowK = gpsSmooth((hs.f - 0.34f) / 0.08f) * (1f - gpsSmooth((hs.f - 0.72f) / 0.22f))
                var bx = hs.v.x
                var by = hs.v.y
                val bl = sqrt(bx * bx + by * by)
                if (bl > 0.92f) {
                    bx *= 0.92f / bl
                    by *= 0.92f / bl
                }
                val hp = gpsLerp(hpSpiral, Offset(earth.c.x + bx * earth.r, earth.c.y + by * earth.r), lowK)
                val hnx = (hp.x - earth.c.x) / earth.r
                val hny = (hp.y - earth.c.y) / earth.r
                val hgz = sqrt(max(0f, 1f - hnx * hnx - hny * hny))
                val hi = GroundInfo(hp, atan2(hny, hnx) / GPS_DEG, hgz, true)
                val hc1 = GPS_HELPER_C1[i - 1]
                val hc2 = GPS_HELPER_C2[i - 1]
                drawCone(hs.emit, hp, 11f * u, hc1, 0.26f * ha)
                drawHelixBeam(hs.emit, hp, clock + i, 4f * u, hc1, hc2, 0.75f * ha)
                drawGroundRipple(hi, clock + 0.4f * i, hc1, ha)
                drawPacket(gpsLerp(hp, hs.emit, (t * 0.7f + i / 3f) % 1f), hp, GPS_GREEN, ha)
            }
            val capA = gpsSmooth((t - 9.3f) / 0.6f) * (1f - gpsSmooth((t - 19.0f) / 1.6f)) * sg
            if (capA > 0.01f) {
                val capCols = arrayOf(GPS_CYAN, GPS_VIOLET, GPS_GOLD, GPS_GREEN)
                for (k in 0..3) {
                    val x = ((t - 9.4f - 0.55f * k) / 6.6f).coerceIn(0f, 1f)
                    val pk = gpsSmooth(x)
                    val rho = 1.30f * (1f - pk) + 0.015f
                    val ka = gpsSmooth((t - 9.3f - 0.55f * k) / 0.5f)
                    drawGpsCap(earth.c, earth.r, GpsV3(0f, 0f, 1f), rho, capCols[k], capA * ka, clock + k)
                }
            }

            // ---- точка пересечения: светится, прицел сходится на ней и вспыхивает
            val tgtGeo = flagPos ?: user
            val tgtP = tgtGeo?.let { earth.proj(it.first, it.second) }
            val tp = tgtP?.o ?: c0
            val uA = gpsSmooth((t - 16.6f) / 0.7f) * (1f - gpsSmooth((t - 21.6f) / 1.0f)) * sg
            if (uA > 0.01f) {
                val ur = r0 * (0.14f + 0.03f * sin(clock * 8f))
                drawCircle(
                    Brush.radialGradient(
                        listOf(Color.White.copy(alpha = 0.95f * uA), GPS_GOLD.copy(alpha = 0.55f * uA), Color.Transparent),
                        center = tp,
                        radius = ur
                    ),
                    radius = ur,
                    center = tp
                )
            }
            val rtT = (t - 17.0f) / 1.6f
            if (rtT in 0f..1f && tgtP != null) {
                val ra = sin(PI.toFloat() * rtT) * sg
                val rr = r0 * (0.55f * (1f - gpsSmooth(rtT)) + 0.10f)
                drawCircle(GPS_GOLD.copy(alpha = 0.9f * ra), rr, tp, style = Stroke(1.6f * u))
                for (q in 0 until 4) {
                    val a = twoPi * q / 4f + rtT * 3f
                    drawLine(
                        GPS_GOLD.copy(alpha = 0.9f * ra),
                        Offset(tp.x + cos(a) * rr * 0.7f, tp.y + sin(a) * rr * 0.7f),
                        Offset(tp.x + cos(a) * rr * 1.3f, tp.y + sin(a) * rr * 1.3f),
                        1.8f * u
                    )
                }
                val fl = 1f - gpsSmooth(rtT / 0.25f)
                if (fl > 0.01f) {
                    drawFlare(tp, r0 * (0.12f + 0.30f * (1f - fl)), Color.White, 0.9f * fl * sg)
                }
            }

            // ---- 17.3–18.3 с: главный спутник заряжает излучатель, 18.3–19.1 с лазер до вашей точки
            val chg = gpsSmooth((t - 17.3f) / 1.0f) * (1f - gpsSmooth((t - 19.4f) / 0.5f)) * sg
            if (chg > 0.01f) {
                val bigSz = sz0 * 1.2f
                for (k in 0..2) {
                    val ph = (clock * 1.1f + k / 3f) % 1f
                    val rr = bigSz * (1.7f * (1f - ph) + 0.12f)
                    drawCircle(GPS_CYAN.copy(alpha = chg * ph * 0.9f), rr, emit, style = Stroke(1.8f * u))
                }
                val gr = bigSz * (0.25f + 0.55f * chg)
                drawCircle(
                    Brush.radialGradient(
                        listOf(Color.White.copy(alpha = 0.95f * chg), GPS_CYAN.copy(alpha = 0.6f * chg), Color.Transparent),
                        center = emit,
                        radius = gr
                    ),
                    radius = gr,
                    center = emit
                )
            }
            // два помощника одновременно передают энергию главному спутнику перед выстрелом
            val feedA = gpsSmooth((t - 15.8f) / 0.8f) * (1f - gpsSmooth((t - 19.0f) / 0.6f)) * sg
            if (feedA > 0.01f) {
                for (i in 1 until fleet.size) {
                    val hs = fleet[i]
                    val fa = feedA * hs.vis
                    val hc = GPS_HELPER_C1[i - 1]
                    drawHelixBeam(hs.emit, emit, clock + i, 3f * u, hc, GPS_CYAN, 0.7f * fa)
                    for (q in 0..1) {
                        val ph = (clock * 0.9f + q * 0.5f + i * 0.25f) % 1f
                        drawPacket(gpsLerp(hs.emit, emit, ph), hs.emit, hc, fa)
                    }
                    drawFlare(hs.emit, hs.sz * (0.9f + 0.4f * sin(clock * 6f + i)), hc, 0.4f * fa)
                }
            }
            val prog = gpsSmooth((t - 18.3f) / 0.8f)
            val beamA = gpsSmooth((t - 18.25f) / 0.15f) * (1f - gpsSmooth((t - 20.4f) / 0.7f)) * sg
            if (beamA > 0.01f) drawLaser(emit, tp, prog, clock, beamA)

            // ---- попадание: рябь на поверхности, вспышка, ударная волна, затем вырастает флаг
            val ia = gpsSmooth((t - GPS_HIT_T) / 0.25f) * (1f - gpsSmooth((t - 21.5f) / 1.2f)) * sg
            if (ia > 0.01f) {
                val gi = GroundInfo(tp, atan2(tp.y - c0.y, tp.x - c0.x) / GPS_DEG, (tgtP?.z ?: 1f).coerceIn(0f, 1f), true)
                drawGroundRipple(gi, clock, GPS_CYAN, ia)
                drawGroundRipple(gi, clock + 0.5f, Color.White, ia * 0.7f)
                drawFlare(tp, r0 * (0.20f + 0.08f * sin(clock * 9f)), Color.White, 0.8f * ia)
                val sw = ((t - GPS_HIT_T) / 1.6f).coerceIn(0f, 1f)
                drawCircle(GPS_CYAN.copy(alpha = (1f - sw) * 0.8f * ia), r0 * 0.8f * sw, tp, style = Stroke(2.4f * u * (1f - sw) + 0.7f * u))
            }

            // ---- финал: помощники улетели, по планете проходит мягкая ударная волна
            val ft = (t - 22.8f) / 2.0f
            if (ft in 0f..1f && sigOn > 0.05f) {
                val fl = sin(PI.toFloat() * ft)
                drawCircle(GPS_CYAN.copy(alpha = 0.5f * (1f - ft)), r0 * (0.95f + 0.7f * ft), c0, style = Stroke(2.4f * u * (1f - ft) + 0.8f * u))
                drawVortex(c0, r0 * 0.95f, r0 * 1.5f, clock * 1.6f, GPS_VIOLET, GPS_PINK, 4, 1f, 0.6f * fl)
            }
        }
    }

    // точка пользователя и флаг на столице
    val mT = if (mode == 2 && t >= 0f) max(markerT, gpsSmooth((t - 19.45f) / 0.45f)) else markerT
    drawGpsMarkers(earth, if (flagPos == user) null else user, flagPos, mT, tw, flag, flagScale, flagPaint, zoomT)

    // спутник поверх всего
    if (satK > 0.05f) {
        for (fl in fleet.sortedBy { it.v.z }) {
            // помощник, который ещё внутри станции, не рисуется; спутники за планетой уже нарисованы до Земли
            if (fl !== main && fl.sz < 1.5f) continue
            if (fl.v.z < 0f) continue
            drawGpsFleetSat(
                fl === main, fl.rig, clock, tw, accent, fl.unfold, sat.lampRate, glowOn, beat,
                if (fl === main) chargeK else 0f,
                if (fl === main) gpsHeroTurn(fl.sc) else 0f
            )
        }
    }
}

// ---------------------------------------------------------------- станция

/** true — станция рисуется как 3D-модель (Sceneview, StationView3D); false — прежний рисунок на Canvas. */
private const val GPS_STATION_3D = true

/**
 * Люк на верху станции: две створки разъезжаются в стороны ([open] 0 — закрыт, 1 — открыт), из шахты бьёт свет.
 * Рисуется на Canvas поверх 3D-станции в точке [c] (над маячком).
 */
private fun DrawScope.drawGpsHatch(c: Offset, w: Float, open: Float, alpha: Float) {
    if (alpha < 0.02f) return
    val u = 1.dp.toPx()
    val hw = w * 0.085f
    val hh = w * 0.020f
    val slide = hw * 0.95f * open
    val steel = Color(0xFF39445A)
    val steelLt = Color(0xFF8FA0B8)
    if (open > 0.02f) {
        drawOval(
            Brush.radialGradient(
                listOf(Color.White.ga(0.9f * open * alpha), GPS_CYAN.ga(0.55f * open * alpha), Color.Transparent),
                center = c, radius = hw * 1.2f
            ),
            topLeft = Offset(c.x - hw, c.y - hh),
            size = Size(hw * 2f, hh * 2f)
        )
    }
    for (side in 0..1) {
        val x0 = if (side == 0) c.x - hw - slide else c.x + slide
        drawRect(steel.ga(0.95f * alpha), topLeft = Offset(x0, c.y - hh), size = Size(hw, hh * 2f))
        drawRect(steelLt.ga(0.80f * alpha), topLeft = Offset(x0, c.y - hh), size = Size(hw, hh * 2f), style = Stroke(1.2f * u))
    }
    drawOval(
        GPS_CYAN.ga(0.45f * alpha),
        topLeft = Offset(c.x - hw * 1.04f, c.y - hh * 1.1f),
        size = Size(hw * 2.08f, hh * 2.2f),
        style = Stroke(1.6f * u)
    )
}

/**
 * Свечение, которое остаётся на Canvas при 3D-станции: огонь причала под станцией (туда садится спутник)
 * и ореол маячка на мачте. Сама станция рисуется отдельно, в StationView3D.
 */
private fun DrawScope.drawGpsStationGlow(w: Float, h: Float, clock: Float, alpha: Float, dockGlow: Float, beacon: Float, axisX: Float, scaleK: Float = 1f) {
    if (alpha < 0.02f || w < 50f) return
    val blue = Color(0xFF38C8FF)
    val dock = Offset(axisX, StationLayout.screenY(StationLayout.BEACON_MODEL_Y + GPS_GATE_ABOVE, h))
    val gl = 0.10f + 0.90f * dockGlow
    val dr = w * (0.025f + 0.070f * dockGlow)
    drawCircle(
        Brush.radialGradient(
            listOf(Color(0xFF00F3FF).ga((0.55f + 0.25f * dockGlow) * alpha * gl), blue.ga(0.35f * alpha * gl), Color.Transparent),
            center = dock, radius = dr
        ),
        radius = dr, center = dock
    )
    // ореолы маячков: зелёный сверху дышит ровно, красный снизу мигает чаще, пока помощники вылетели
    val tip = Offset(axisX, StationLayout.screenY(StationLayout.BEACON_MODEL_Y, h))
    val greenP = 0.55f + 0.45f * sin(clock * 2.4f)
    drawCircle(GPS_GREEN.ga(0.40f * greenP * alpha), 0.034f * w, tip)
    drawCircle(GPS_GREEN.ga(0.90f * greenP * alpha), 0.010f * w, tip)
    val low = Offset(axisX, StationLayout.screenY(StationLayout.RED_BEACON_MODEL_Y, h))
    val redP = 0.5f + 0.5f * sin(clock * (if (beacon > 0.5f) 7f else 3.0f) + 1f)
    drawCircle(Color(0xFFFF2B3A).ga(0.40f * redP * alpha), 0.038f * w, low)
    drawCircle(Color(0xFFFF2B3A).ga(0.90f * redP * alpha), 0.011f * w, low)
    // многослойные вращающиеся неоновые ореолы точно по эллипсам колец (аддитивно, BlendMode.Plus).
    // Секции ореола совпадают с секциями колец модели (8 по 37.5°, голубая и пурпурная по очереди) и бегут вместе с ними,
    // поверх идёт «комета» (яркая голова с шлейфом). Страховка к Bloom модели там, где Bloom на прозрачном фоне отключён драйвером.
    // Размытые Canvas-ореолы колец убраны: сегменты колец светятся только геометрией модели (чистый циан #00F3FF и пурпур #FF00FF,
    // тёмно-бронзовый каркас), без белого пересвета и широкого облака.
}

/**
 * Яркость размытого Canvas-ореола колец: приглушена на 60% (множитель 0.40), чтобы кольца читались чётко за счёт геометрии
 * модели (тёмно-титановые переборки и резкие кромки в station_ring*.glb), а не за счёт размытия.
 */
private const val GPS_RING_HALO_GAIN = 0.40f

/** Кисти-обводки ореолов колец: пересоздаются только при смене ширины экрана, в кадре не создаются. */
private class GpsHaloStrokes(w: Float) {
    val wide = Stroke(w * 0.052f, cap = StrokeCap.Round)
    val mid = Stroke(w * 0.030f, cap = StrokeCap.Round)
    val thin = Stroke(w * 0.014f, cap = StrokeCap.Round)
    val core = Stroke(w * 0.0055f, cap = StrokeCap.Round)
    val key = w
}

private var gpsHaloCache: GpsHaloStrokes? = null

private fun gpsHaloStrokes(w: Float): GpsHaloStrokes {
    val cur = gpsHaloCache
    if (cur != null && cur.key == w) return cur
    return GpsHaloStrokes(w).also { gpsHaloCache = it }
}

/** Центры (высота на оси станции) и радиусы неоновых поясов колец в единицах модели, по файлам station_ring*.glb. */
private val GPS_GLOW_RING_Y = floatArrayOf(0.00f, -0.40f, -0.77f)
private val GPS_GLOW_RING_R = floatArrayOf(1.32f, 1.10f, 0.90f)

// ---------------------------------------------------------------- неоновые кольца и огни станции

/** Радиусы колец станции (единицы модели). Если неон не совпадает с кольцами 3D-модели, меняются только эти числа. */
private val GPS_NEON_RING_R = floatArrayOf(1.35f, 1.10f, 0.85f)

/** Высоты колец на оси станции (единицы модели): верхнее, среднее, нижнее. */
private val GPS_NEON_RING_Y = floatArrayOf(0.55f, 0.15f, -0.25f)

/** Скорость бега неонового блика по кольцам, градусов в секунду (как вращаются кольца модели; минус — в другую сторону). */
private val GPS_NEON_RING_SPEED = floatArrayOf(24f, -16f, 32f)

/** Толщина неоновой полосы кольца в долях ширины экрана (чем больше, тем шире круг). */
private const val GPS_NEON_RING_WIDTH = 0.012f

/** Расстояние камеры до станции в единицах модели (то же число, что в StationLayout). */
private const val GPS_STATION_CAM_DIST = 3.8f


/** Одно неоновое кольцо: широкая светящаяся полоса, по которой бежит яркий блик с шлейфом; ближняя дуга ярче дальней. */
private fun DrawScope.drawNeonRing(c: Offset, rx: Float, ry: Float, headDeg: Float, c1: Color, c2: Color, wd: Float, alpha: Float) {
    val n = 56
    val twoPi = 2f * PI.toFloat()
    val head = fm360(headDeg) * GPS_DEG
    for (k in 0 until n) {
        val a0 = twoPi * k / n
        val a1 = twoPi * (k + 1) / n
        val p0 = Offset(c.x + rx * cos(a0), c.y + ry * sin(a0))
        val p1 = Offset(c.x + rx * cos(a1), c.y + ry * sin(a1))
        val d = (((head - a0) % twoPi) + twoPi) % twoPi / twoPi
        val br = 1f - d
        val br3 = br * br * br
        val depth = 0.55f + 0.45f * (0.5f + 0.5f * sin(a0))
        val col = colorLerp(c1, c2, d)
        drawLine(col.ga(0.14f * depth * alpha), p0, p1, wd * 3.2f, cap = StrokeCap.Round)
        drawLine(col.ga(0.30f * depth * alpha), p0, p1, wd * 1.4f, cap = StrokeCap.Round)
        drawLine(col.ga((0.45f + 0.50f * br3) * depth * alpha), p0, p1, wd * 0.6f * (1f + 0.8f * br3), cap = StrokeCap.Round)
        drawLine(Color.White.ga(0.85f * br3 * depth * alpha), p0, p1, wd * 0.22f, cap = StrokeCap.Round)
    }
}

/** Огонёк: мягкий ореол и яркое ядро. */
private fun DrawScope.drawStationLamp(p: Offset, col: Color, power: Float, w: Float, alpha: Float) {
    drawCircle(col.ga(0.40f * power * alpha), 0.030f * w, p)
    drawCircle(col.ga(0.95f * power * alpha), 0.009f * w, p)
    drawCircle(Color.White.ga(0.70f * power * alpha), 0.004f * w, p)
}

/**
 * Неон станции поверх 3D-модели: три широких светящихся кольца, бегущий блик (в ту же сторону, что вращаются кольца),
 * огни: верхний (маячок) и нижний мигают одинаково и одним цветом (зелёный дышит, красный мигает), боковые
 * (по краям колец) оранжевые: пока спутники вылетели, мигают в противофазе с красными.
 */
private fun DrawScope.drawGpsStationNeon(w: Float, h: Float, clock: Float, alpha: Float, beacon: Float, bc: Color, bp: Float, axisX: Float) {
    val ppu = h * StationLayout.VIEW_H_FRAC * 0.5f /
        (GPS_STATION_CAM_DIST * kotlin.math.tan(StationLayout.FOV_DEG * 0.5 * PI / 180.0).toFloat())
    val ryK = sin(StationLayout.PITCH_DEG * GPS_DEG)
    val wd = GPS_NEON_RING_WIDTH * w
    val pulse = 0.85f + 0.15f * sin(clock * 2.0f)
    val ringC1 = arrayOf(GPS_CYAN, GPS_PINK, GPS_VIOLET)
    val ringC2 = arrayOf(GPS_VIOLET, GPS_CYAN, GPS_PINK)
    // боковые огни: на базе мягко и ровно дышат, при вылете мигают, когда красные погашены
    val orangeP = if (beacon > 0.5f) (if (sin(clock * 7f) < 0f) 1f else 0.12f) else 0.35f + 0.25f * sin(clock * 1.6f + 1.2f)
    for (i in 0..2) {
        val c = Offset(axisX, StationLayout.screenY(GPS_NEON_RING_Y[i], h))
        val rx = GPS_NEON_RING_R[i] * ppu
        val ry = rx * ryK
        drawNeonRing(c, rx, ry, clock * GPS_NEON_RING_SPEED[i], ringC1[i], ringC2[i], wd, alpha * pulse)
        drawStationLamp(Offset(c.x - rx, c.y), GPS_ORANGE, orangeP, w, alpha)
        drawStationLamp(Offset(c.x + rx, c.y), GPS_ORANGE, orangeP, w, alpha)
    }
    // нижний огонь у причала: тот же цвет и тот же ритм, что у маячка наверху
    val bottom = Offset(axisX, StationLayout.screenY(StationLayout.DOCK_MODEL_Y + 0.15f, h))
    drawStationLamp(bottom, bc, bp, w, alpha)
}

/**
 * Футуристическая станция по фото: вертикальная штанга (сверху сталь, снизу медные секции), три больших
 * светящихся кольца, которые вращаются в разные стороны (бегут блик и огни), тарелка с мачтой и маячком,
 * пучок золотых панелей и причал внизу. Маячок: зелёный — спутник на базе, красный мигающий — спутник вылетел.
 * Всё считается от размеров экрана [w] x [h], поэтому станция крупная и читается на любом телефоне.
 */
private fun DrawScope.drawGpsStation(w: Float, h: Float, clock: Float, alpha: Float, dockGlow: Float, beacon: Float) {
    if (alpha < 0.02f || w < 50f) return
    val twoPi = 2f * PI.toFloat()
    val copper = Color(0xFFB8693A)
    val copperDk = Color(0xFF5E3320)
    val copperLt = Color(0xFFE2A56F)
    val steel = Color(0xFF39445A)
    val steelLt = Color(0xFF8FA0B8)
    val blue = Color(0xFF38C8FF)
    val pink = Color(0xFFFF6BD6)
    val gold = Color(0xFFD9B27A)
    val cx = w * 0.85f
    val bob = h * 0.004f * sin(clock * 0.6f)

    translate(0f, bob) {
        // мягкое сияние вокруг колец
        val gc = Offset(cx, h * 0.16f)
        drawCircle(
            Brush.radialGradient(listOf(blue.ga(0.09f * alpha), Color.Transparent), center = gc, radius = w * 0.34f),
            radius = w * 0.34f, center = gc
        )

        // золотые панели: пучок длинных полос от верхней части штанги, веером влево
        for (i in 0 until 7) {
            val y0 = h * (0.050f + i * 0.0105f)
            val a = Offset(cx - 0.02f * w, y0)
            val b = Offset(cx - 0.50f * w, y0 - h * (0.012f + i * 0.0016f))
            drawLine(gold.ga(0.40f * alpha), a, b, 0.014f * w, cap = StrokeCap.Round)
            val shine = 0.22f + 0.22f * sin(clock * 1.3f + i * 0.9f)
            drawLine(Color.White.ga(shine * alpha), a, b, 0.004f * w, cap = StrokeCap.Round)
        }

        // штанга: верхняя часть к тарелке, нижняя — сталь и медные секции с рёбрами
        drawLine(steel.ga(alpha), Offset(cx, h * 0.085f), Offset(cx, h * 0.235f), 0.018f * w)
        drawLine(steel.ga(alpha), Offset(cx, h * 0.235f), Offset(cx, h * 0.300f), 0.030f * w)
        drawLine(copper.ga(alpha), Offset(cx, h * 0.300f), Offset(cx, h * 0.475f), 0.052f * w)
        drawLine(copperLt.ga(0.55f * alpha), Offset(cx - 0.016f * w, h * 0.300f), Offset(cx - 0.016f * w, h * 0.475f), 0.008f * w)
        for (j in 0..7) {
            val y = h * (0.312f + j * 0.0205f)
            drawLine(copperDk.ga(alpha), Offset(cx - 0.028f * w, y), Offset(cx + 0.028f * w, y), 0.005f * w)
        }
        for (cy in floatArrayOf(0.34f, 0.43f)) {
            drawOval(
                copperLt.ga(0.8f * alpha),
                topLeft = Offset(cx - 0.042f * w, h * cy - 0.010f * w),
                size = Size(0.084f * w, 0.020f * w),
                style = Stroke(0.006f * w)
            )
        }

        // причал внизу: корпус, огни и боковые маячки
        drawLine(steel.ga(alpha), Offset(cx, h * 0.475f), Offset(cx, h * 0.512f), 0.075f * w, cap = StrokeCap.Round)
        drawLine(steelLt.ga(0.7f * alpha), Offset(cx - 0.12f * w, h * 0.493f), Offset(cx + 0.12f * w, h * 0.493f), 0.006f * w)
        for (q in -1..1 step 2) {
            drawCircle(pink.ga(0.9f * alpha), 0.008f * w, Offset(cx + q * 0.03f * w, h * 0.488f))
            val ls = Offset(cx + q * 0.125f * w, h * 0.493f)
            val lp = 0.5f + 0.5f * sin(clock * 2.2f + q)
            drawCircle(blue.ga(0.30f * lp * alpha), 0.026f * w, ls)
            drawCircle(Color.White.ga(0.85f * alpha), 0.007f * w, ls)
        }
        val dg = Offset(cx, h * 0.525f)
        val dr = w * (0.035f + 0.060f * dockGlow)
        drawCircle(
            Brush.radialGradient(
                listOf(Color.White.ga((0.7f + 0.3f * dockGlow) * alpha), blue.ga(0.5f * alpha), Color.Transparent),
                center = dg, radius = dr
            ),
            radius = dr, center = dg
        )

        // тарелка, мачта и маячок
        val dc = Offset(cx, h * 0.080f)
        val drx = 0.085f * w
        val dry = 0.026f * w
        drawOval(
            Brush.radialGradient(listOf(Color(0xFFC3CEDE), Color(0xFF5B6880), Color(0xFF232C3E)), center = dc, radius = drx),
            topLeft = Offset(dc.x - drx, dc.y - dry), size = Size(drx * 2f, dry * 2f), alpha = alpha
        )
        drawOval(
            steel.ga(0.75f * alpha),
            topLeft = Offset(dc.x - drx * 0.45f, dc.y - dry * 0.45f), size = Size(drx * 0.9f, dry * 0.9f)
        )
        drawOval(
            steelLt.ga(0.8f * alpha),
            topLeft = Offset(dc.x - drx, dc.y - dry), size = Size(drx * 2f, dry * 2f), style = Stroke(0.004f * w)
        )
        val tip = Offset(cx, h * 0.024f)
        drawLine(steelLt.ga(alpha), Offset(cx, h * 0.074f), tip, 0.010f * w)
        // маячок: на базе спутник — зелёный и ровно дышит, спутник вылетел — красный и часто мигает
        val bc = colorLerp(GPS_GREEN, Color(0xFFFF2B3A), beacon)
        val greenP = 0.55f + 0.45f * sin(clock * 1.6f)
        val redP = if (sin(clock * 7f) > 0f) 1f else 0.12f
        val bp = greenP * (1f - beacon) + redP * beacon
        drawCircle(bc.ga(0.40f * bp * alpha), 0.040f * w, tip)
        drawCircle(bc.ga(0.90f * bp * alpha), 0.014f * w, tip)
        drawCircle(Color.White.ga(0.80f * bp * alpha), 0.006f * w, tip)

        // три кольца: поверх штанги; блик и огни бегут по кольцам, среднее вращается в другую сторону
        val rings = arrayOf(floatArrayOf(0.118f, 0.128f), floatArrayOf(0.158f, 0.145f), floatArrayOf(0.200f, 0.108f))
        for (i in rings.indices) {
            val rcY = h * rings[i][0]
            val rx = w * rings[i][1]
            val ry = rx * (0.28f + 0.04f * sin(clock * 0.5f + i))
            val tl = Offset(cx - rx, rcY - ry)
            val sz = Size(rx * 2f, ry * 2f)
            // спицы к ступице и сама ступица
            drawLine(steel.ga(0.8f * alpha), Offset(cx - rx * 0.96f, rcY), Offset(cx, rcY), 0.006f * w)
            drawLine(steel.ga(0.8f * alpha), Offset(cx, rcY), Offset(cx + rx * 0.96f, rcY), 0.006f * w)
            drawOval(steel.ga(0.95f * alpha), topLeft = Offset(cx - 0.045f * w, rcY - 0.014f * w), size = Size(0.09f * w, 0.028f * w))
            // тёмный корпус кольца и умеренный неон
            drawOval(steel.ga(0.85f * alpha), topLeft = Offset(tl.x, tl.y + 0.008f * w), size = sz, style = Stroke(0.026f * w))
            drawOval(blue.ga(0.09f * alpha), topLeft = tl, size = sz, style = Stroke(0.034f * w))
            drawOval(blue.ga(0.62f * alpha), topLeft = tl, size = sz, style = Stroke(0.014f * w))
            drawOval(Color.White.ga(0.40f * alpha), topLeft = tl, size = sz, style = Stroke(0.004f * w))
            val dir = if (i == 1) -1f else 1f
            val speed = 0.30f + 0.18f * i
            val sweep = (clock * speed * dir * 57.2958f) % 360f
            drawArc(
                color = Color.White.ga(0.60f * alpha), startAngle = sweep, sweepAngle = 48f, useCenter = false,
                topLeft = tl, size = sz, style = Stroke(0.012f * w, cap = StrokeCap.Round)
            )
            for (k in 0 until 12) {
                val th = twoPi * k / 12f + clock * speed * dir
                val front = sin(th) > 0f
                val a = if (front) 1f else 0.35f
                val pt = Offset(cx + cos(th) * rx, rcY + sin(th) * ry)
                val col = if (k % 2 == 0) pink else Color.White
                drawCircle(col.ga(0.16f * a * alpha), 0.016f * w, pt)
                drawCircle(col.ga(0.95f * a * alpha), 0.0055f * w, pt)
            }
        }
    }
}

// ---------------------------------------------------------------- вспомогательные типы и математика

private class GP(val o: Offset, val vis: Boolean, val z: Float)

private class GpsV3(val x: Float, val y: Float, val z: Float)

private fun gpsLen(a: GpsV3): Float = sqrt(a.x * a.x + a.y * a.y + a.z * a.z)

private fun gpsSmooth(x: Float): Float {
    val c = x.coerceIn(0f, 1f)
    return c * c * (3f - 2f * c)
}

private fun gpsHash(i: Int, s: Int): Float {
    val v = sin(i * 12.9898f + s * 78.233f) * 43758.547f
    return v - floor(v)
}

private fun gpsGround(x: Float, y: Float): GpsV3 = GpsV3(x, y, sqrt(max(0f, 1f - x * x - y * y)))

/**
 * Плавный переход между двумя положениями «вокруг центра Земли»: направление и расстояние смешиваются
 * отдельно, поэтому спутник не проваливается сквозь планету, а поднимается и разворачивается над ней.
 */
private fun gpsBlend2(a: GpsV3, b: GpsV3, dirK: Float, radK: Float): GpsV3 {
    val la = max(gpsLen(a), 0.001f)
    val lb = max(gpsLen(b), 0.001f)
    val ax = a.x / la
    val ay = a.y / la
    val az = a.z / la
    val bx = b.x / lb
    val by = b.y / lb
    val bz = b.z / lb
    val mx = ax + (bx - ax) * dirK
    val my = ay + (by - ay) * dirK
    val mz = az + (bz - az) * dirK
    val lm = sqrt(mx * mx + my * my + mz * mz)
    val rad = la + (lb - la) * radK
    return if (lm < 0.12f) GpsV3(bx * rad, by * rad, bz * rad)
    else GpsV3(mx / lm * rad, my / lm * rad, mz / lm * rad)
}

private fun fm360(x: Float): Float = ((x % 360f) + 360f) % 360f

/**
 * Земля: центр, радиус, угол вращения вокруг оси и наклон (tilt — широта точки, которую нужно
 * вывести в центр экрана). Проекция ортографическая, невидимая сторона прижимается к лимбу.
 */
private class GpsEarth(val c: Offset, val r: Float, val rot: Float, val tilt: Float) {
    private val ct = cos(tilt * GPS_DEG)
    private val st = sin(tilt * GPS_DEG)

    /** Проецирует точку без выделения памяти: пишет экранные x, y в out и возвращает глубину z (>0 — видимая сторона). */
    fun projInto(lon: Float, lat: Float, rotDeg: Float, out: FloatArray): Float {
        val dl = (fm360(lon + rotDeg + 180f) - 180f) * GPS_DEG
        val la = lat * GPS_DEG
        val x = cos(la) * sin(dl)
        val y0 = -sin(la)
        val z0 = cos(la) * cos(dl)
        val y = y0 * ct + z0 * st
        val z = -y0 * st + z0 * ct
        var px = x
        var py = y
        if (z <= 0f) {
            val n = sqrt(px * px + py * py)
            if (n > 0.001f) {
                px /= n
                py /= n
            } else {
                px = 1f
                py = 0f
            }
        }
        out[0] = c.x + px * r
        out[1] = c.y + py * r
        return z
    }

    fun proj(lon: Float, lat: Float, rotDeg: Float = rot): GP {
        val out = FloatArray(2)
        val z = projInto(lon, lat, rotDeg, out)
        return GP(Offset(out[0], out[1]), z > 0f, z)
    }
}

// ---------------------------------------------------------------- география (лёд, облака, огни городов)

private fun gpsDensify(poly: List<Pair<Float, Float>>, step: Float): List<Pair<Float, Float>> {
    val out = ArrayList<Pair<Float, Float>>()
    for (i in poly.indices) {
        val a = poly[i]
        val b = poly[(i + 1) % poly.size]
        val steps = max(1, (max(abs(b.first - a.first), abs(b.second - a.second)) / step).toInt())
        for (s in 0 until steps) {
            val t = s / steps.toFloat()
            out.add((a.first + (b.first - a.first) * t) to (a.second + (b.second - a.second) * t))
        }
    }
    return out
}

/** Антарктида и арктический лёд: шапки у полюсов. */
private val GpsIceDense: List<List<Pair<Float, Float>>> = run {
    val south = ArrayList<Pair<Float, Float>>()
    val north = ArrayList<Pair<Float, Float>>()
    for (lon in -180..180 step 20) {
        south.add(lon.toFloat() to (-71f - 2.5f * sin(lon * 0.05f)))
        north.add(lon.toFloat() to (81f + 2f * sin(lon * 0.08f)))
    }
    south.add(180f to -90f)
    south.add(-180f to -90f)
    north.add(180f to 90f)
    north.add(-180f to 90f)
    listOf(gpsDensify(south, 8f), gpsDensify(north, 8f))
}

/** Облачные «клочья»: долгота, широта, размер (доли радиуса), прозрачность. */
private val GpsClouds: List<FloatArray> = run {
    val rnd = Random(5)
    val out = ArrayList<FloatArray>()
    repeat(24) {
        val lon = rnd.nextFloat() * 360f - 180f
        val lat = (rnd.nextFloat() - 0.5f) * 130f
        repeat(3) {
            out.add(
                floatArrayOf(
                    lon + (rnd.nextFloat() - 0.5f) * 14f,
                    lat + (rnd.nextFloat() - 0.5f) * 7f,
                    0.05f + rnd.nextFloat() * 0.06f,
                    0.35f + rnd.nextFloat() * 0.35f
                )
            )
        }
    }
    out
}

/** Крупные города (долгота, широта) для огней на ночной стороне. */
private val GpsCities = floatArrayOf(
    -74f, 40.7f, -118f, 34f, -87.6f, 41.9f, -99f, 19.4f, -46.6f, -23.5f, -58.4f, -34.6f, -77f, -12f,
    -0.1f, 51.5f, 2.3f, 48.9f, 13.4f, 52.5f, 12.5f, 41.9f, 37.6f, 55.7f, 30.5f, 50.4f, 31.2f, 30f,
    3.4f, 6.5f, 28f, -26f, 36.8f, -1.3f, 46.7f, 24.7f, 51.4f, 35.7f, 77.2f, 28.6f, 72.9f, 19f,
    88.4f, 22.6f, 100.5f, 13.8f, 106.8f, -6.2f, 121.5f, 31.2f, 116.4f, 39.9f, 139.7f, 35.7f,
    126.9f, 37.6f, 114.2f, 22.3f, 151.2f, -33.9f, 174.8f, -36.8f, -123f, 49f, -79.4f, 43.7f,
    28.9f, 41f, 24.9f, 60.2f, 18f, 59.3f, 30.3f, 59.9f
)


// ---------------------------------------------------------------- Земля

/** Цвета биомов по широте: тундра, леса, пустыни, саванна, экваториальные леса. */
private val GpsBiomes: List<Pair<Float, Color>> = listOf(
    90f to Color(0xFFEFF5F8),
    81f to Color(0xFFC9D6CC),
    66.6f to Color(0xFF4C8A44),
    46.8f to Color(0xFF5E9A45),
    36f to Color(0xFFC5A765),
    23.4f to Color(0xFF6FA043),
    0f to Color(0xFF2F7A34),
    -23.4f to Color(0xFF6FA043),
    -36f to Color(0xFFC9AA68),
    -54f to Color(0xFF58923F),
    -75.6f to Color(0xFFC9D6CC),
    -90f to Color(0xFFEFF5F8)
)

private fun gpsBiomeAt(lat: Float): Color {
    for (k in 0 until GpsBiomes.size - 1) {
        val a = GpsBiomes[k]
        val b = GpsBiomes[k + 1]
        if (lat <= a.first && lat >= b.first) {
            val f = if (a.first == b.first) 0f else (a.first - lat) / (a.first - b.first)
            return colorLerp(a.second, b.second, f)
        }
    }
    return if (lat > 0f) GpsBiomes.first().second else GpsBiomes.last().second
}

/** Кисть, которая пересоздаётся только при смене ключа (размер, свечение и т. п.). */
private class KeyedBrush {
    private var a = Float.NaN
    private var b = Float.NaN
    private var c = Float.NaN
    private var d = Float.NaN
    private var brush: Brush? = null

    fun get(ka: Float, kb: Float, kc: Float, kd: Float, build: () -> Brush): Brush {
        val cur = brush
        if (cur != null && ka == a && kb == b && kc == c && kd == d) return cur
        val nb = build()
        a = ka; b = kb; c = kc; d = kd; brush = nb
        return nb
    }
}

/**
 * Готовые кисти и пути Земли. Кисти с центром в нуле и радиусом 1 рисуются через translate+scale,
 * поэтому не пересоздаются при смене положения и размера Земли. Экран один, рисование идёт в одном потоке.
 */
private object GpsEarthBrushes {
    val halo = KeyedBrush()
    val fresnel = KeyedBrush()
    val land = KeyedBrush()
    val nebulaA = KeyedBrush()
    val nebulaB = KeyedBrush()

    val ocean: Brush = Brush.radialGradient(
        0f to Color(0xFF4DB3F0),
        0.40f to Color(0xFF1B6BC0),
        0.78f to Color(0xFF0B3A78),
        1f to Color(0xFF041A3A),
        center = Offset(-0.30f, -0.34f),
        radius = 1.5f
    )
    val terminator: Brush = Brush.radialGradient(
        0f to Color.Transparent,
        0.58f to Color.Transparent,
        0.74f to Color(0xFF01030A).copy(alpha = 0.40f),
        0.88f to Color(0xFF01030A).copy(alpha = 0.80f),
        1f to Color(0xFF01030A).copy(alpha = 0.95f),
        center = Offset(-0.52f, -0.58f),
        radius = 1.9f
    )
    val specular: Brush = Brush.radialGradient(
        listOf(Color.White, Color.Transparent),
        center = Offset(-0.36f, -0.40f),
        radius = 0.42f
    )
    val cloud: Brush = Brush.radialGradient(
        listOf(Color.White, Color.Transparent),
        center = Offset.Zero,
        radius = 1f
    )

    /** Один путь на все многоугольники: каждый рисуется сразу после построения, затем путь очищается. */
    val scratch = Path()

    val clip = Path()
    var clipX = Float.NaN
    var clipY = Float.NaN
    var clipR = Float.NaN
}

private fun DrawScope.drawGpsEarth(
    e: GpsEarth,
    cloudRot: Float,
    glow: Float,
    geo: GpsGeoData?,
    zoomScale: Float,
    hiIso: String?,
    hiT: Float,
    tw: Float
) {
    val u = 1.dp.toPx()
    val c = e.c
    val r = e.r
    val sky = Color(0xFF6EC8FF)
    val zoomT = ((zoomScale - 1f) / 3f).coerceIn(0f, 1f)
    val far = zoomScale > 4f

    // атмосфера снаружи (при сильном приближении за кадром)
    if (zoomScale < 3f) {
        val haloBrush = GpsEarthBrushes.halo.get(glow, 0f, 0f, 0f) {
            Brush.radialGradient(
                0f to Color.Transparent,
                0.82f to Color.Transparent,
                0.845f to sky.copy(alpha = 0.50f + 0.20f * glow),
                0.92f to sky.copy(alpha = 0.14f),
                1f to Color.Transparent,
                center = Offset.Zero,
                radius = 1.20f
            )
        }
        withTransform({ translate(c.x, c.y); scale(r, r, Offset.Zero) }) {
            drawCircle(haloBrush, radius = 1.20f, center = Offset.Zero)
        }
    }

    // океан
    withTransform({ translate(c.x, c.y); scale(r, r, Offset.Zero) }) {
        drawCircle(GpsEarthBrushes.ocean, radius = 1f, center = Offset.Zero)
    }

    val out = FloatArray(2)

    fun ringPath(pts: FloatArray): Path? {
        var any = false
        val p = GpsEarthBrushes.scratch
        p.rewind()
        var i = 0
        while (i < pts.size) {
            val z = e.projInto(pts[i], pts[i + 1], e.rot, out)
            if (z > 0f) any = true
            if (i == 0) p.moveTo(out[0], out[1]) else p.lineTo(out[0], out[1])
            i += 2
        }
        if (!any) return null
        p.close()
        return p
    }

    fun pairPath(pts: List<Pair<Float, Float>>): Path? {
        var any = false
        val p = GpsEarthBrushes.scratch
        p.rewind()
        for ((i, pt) in pts.withIndex()) {
            val z = e.projInto(pt.first, pt.second, e.rot, out)
            if (z > 0f) any = true
            if (i == 0) p.moveTo(out[0], out[1]) else p.lineTo(out[0], out[1])
        }
        if (!any) return null
        p.close()
        return p
    }

    // биомы по широте с учётом наклона Земли: кисть пересоздаётся только при смене наклона, центра или радиуса
    val tl = e.tilt
    val landBrush: Brush = GpsEarthBrushes.land.get(tl, c.y, r, 0f) {
        val topLat = min(90f, 90f + tl)
        val botLat = max(-90f, tl - 90f)
        fun yAt(lat: Float): Float = c.y - r * sin((lat - tl) * GPS_DEG)
        val stops = ArrayList<Pair<Float, Color>>()
        val y0 = yAt(topLat)
        val y1 = yAt(botLat)
        stops.add(0f to gpsBiomeAt(topLat))
        for ((lat, col) in GpsBiomes) {
            if (lat < topLat - 0.5f && lat > botLat + 0.5f) {
                val f = (yAt(lat) - y0) / (y1 - y0)
                if (f > stops.last().first + 0.002f && f < 0.998f) stops.add(f to col)
            }
        }
        stops.add(1f to gpsBiomeAt(botLat))
        if (abs(y1 - y0) > 1f && stops.size >= 2) {
            Brush.verticalGradient(*stops.toTypedArray(), startY = y0, endY = y1)
        } else {
            Brush.verticalGradient(listOf(Color(0xFF4C8A44), Color(0xFF4C8A44)))
        }
    }

    val clip = GpsEarthBrushes.clip
    if (GpsEarthBrushes.clipX != c.x || GpsEarthBrushes.clipY != c.y || GpsEarthBrushes.clipR != r) {
        clip.rewind()
        clip.addOval(Rect(c, r))
        GpsEarthBrushes.clipX = c.x
        GpsEarthBrushes.clipY = c.y
        GpsEarthBrushes.clipR = r
    }
    clipPath(clip) {
        // арктический лёд — только на общем плане
        if (zoomScale < 2f) {
            for (poly in GpsIceDense) {
                val p = pairPath(poly) ?: continue
                drawPath(p, Color(0xFFEAF4FA).copy(alpha = 0.96f))
            }
        }

        // страны: на общем плане грубые контуры, при приближении точные границы
        if (geo != null) {
            val useFine = zoomScale > 2.2f
            val set = if (useFine) geo.fine else geo.coarse
            val vLon = (fm360(-e.rot + 180f) - 180f) * GPS_DEG
            val vLat = e.tilt * GPS_DEG
            val reach = hypot(size.width / 2f, max(c.y, size.height - c.y))
            val dr = reach / r
            val viewHalf = if (dr >= 0.98f) 1.75f else (asin(dr) + 0.12f)
            val sv = sin(vLat)
            val cv = cos(vLat)
            val borderCol = colorLerp(Color(0xFF1F4A2A).copy(alpha = 0.55f), Color(0xFFFFF3C4).copy(alpha = 0.85f), zoomT)
            val borderW = (0.7f + 1.1f * zoomT) * u
            for (cty in set.countries) {
                for (poly in cty.polys) {
                    val cosD = sv * sin(poly.cLat) + cv * cos(poly.cLat) * cos(vLon - poly.cLon)
                    val d = acos(cosD.coerceIn(-1f, 1f))
                    if (d - poly.radius > viewHalf) continue
                    val p = ringPath(poly.pts) ?: continue
                    if (!useFine) drawPath(p, Color(0xFF5CE0E8).copy(alpha = 0.18f), style = Stroke(5f * u))
                    drawPath(p, landBrush)
                    drawPath(p, borderCol, style = Stroke(borderW))
                }
            }

            // подсветка страны, где стоит флаг
            if (hiIso != null && hiT > 0.01f) {
                val target = geo.fine.byIso[hiIso]
                if (target != null) {
                    val pulse = 0.85f + 0.15f * sin(tw * 4f * PI.toFloat())
                    for (poly in target.polys) {
                        val p = ringPath(poly.pts) ?: continue
                        drawPath(p, GPS_GREEN.copy(alpha = 0.20f * hiT * pulse))
                        drawPath(p, GPS_GREEN.copy(alpha = 0.30f * hiT), style = Stroke(5f * u))
                        drawPath(p, Color.White.copy(alpha = 0.90f * hiT), style = Stroke(1.4f * u))
                    }
                }
            }
        }

        // облака: дрейфуют чуть быстрее поверхности
        if (!far) {
            for (cl in GpsClouds) {
                val gz = e.projInto(cl[0], cl[1], e.rot + cloudRot, out)
                if (gz <= 0f || gz < 0.05f) continue
                val rad = cl[2] * r * (0.55f + 0.55f * gz)
                val a = cl[3] * (0.30f + 0.70f * gz) * (1f - 0.7f * zoomT)
                val cx = out[0]
                val cy = out[1]
                withTransform({ translate(cx, cy); scale(rad, rad, Offset.Zero) }) {
                    drawCircle(GpsEarthBrushes.cloud, radius = 1f, center = Offset.Zero, alpha = a.coerceIn(0f, 1f))
                }
            }
        }

        // тень терминатора: «солнце» слева-сверху
        val lc = c + Offset(-0.52f * r, -0.58f * r)
        val lr = 1.9f * r
        withTransform({ translate(c.x, c.y); scale(r, r, Offset.Zero) }) {
            drawCircle(GpsEarthBrushes.terminator, radius = 1f, center = Offset.Zero)
        }

        // огни городов на ночной стороне
        if (!far) {
            var i = 0
            while (i < GpsCities.size) {
                val gz = e.projInto(GpsCities[i], GpsCities[i + 1], e.rot, out)
                i += 2
                if (gz <= 0f || gz < 0.06f) continue
                val go = Offset(out[0], out[1])
                val dx = go.x - lc.x
                val dy = go.y - lc.y
                val frac = sqrt(dx * dx + dy * dy) / lr
                val nt = gpsSmooth((frac - 0.70f) / 0.18f)
                if (nt < 0.02f) continue
                drawCircle(Color(0xFFFFC857).copy(alpha = 0.35f * nt), 4f * u, go)
                drawCircle(Color(0xFFFFF1B8).copy(alpha = 0.95f * nt), 1.3f * u, go)
            }
        }

        // блик океана
        withTransform({ translate(c.x, c.y); scale(r, r, Offset.Zero) }) {
            drawCircle(GpsEarthBrushes.specular, radius = 1f, center = Offset.Zero, alpha = (0.20f * (1f - zoomT)).coerceIn(0f, 1f))
        }
        // атмосфера на краю диска (эффект Френеля)
        if (zoomScale < 3f) {
            val fresnelBrush = GpsEarthBrushes.fresnel.get(glow, 0f, 0f, 0f) {
                Brush.radialGradient(
                    0f to Color.Transparent,
                    0.80f to Color.Transparent,
                    0.93f to sky.copy(alpha = 0.30f + 0.15f * glow),
                    1f to Color(0xFFBFE8FF).copy(alpha = 0.75f),
                    center = Offset.Zero,
                    radius = 1f
                )
            }
            withTransform({ translate(c.x, c.y); scale(r, r, Offset.Zero) }) {
                drawCircle(fresnelBrush, radius = 1f, center = Offset.Zero)
            }
        }
    }
    if (zoomScale < 3f) {
        drawArc(
            Color(0xFFD6F0FF).copy(alpha = 0.55f), 195f, 70f, false,
            Offset(c.x - r, c.y - r), Size(2f * r, 2f * r),
            style = Stroke(1.6f * u, cap = StrokeCap.Round)
        )
    }
}

/** Точка пользователя и флаг страны на её столице. */
private fun DrawScope.drawGpsMarkers(
    e: GpsEarth,
    user: Pair<Float, Float>?,
    flagPos: Pair<Float, Float>?,
    markerT: Float,
    tw: Float,
    flag: String?,
    flagScale: Float,
    flagPaint: android.graphics.Paint,
    zoomT: Float
) {
    if (markerT <= 0.01f) return
    val u = 1.dp.toPx()
    val deg = PI.toFloat() / 180f
    val green = GPS_GREEN
    val c = e.c
    val m = markerT
    val ms = 1f + 0.9f * zoomT

    fun ripple(p: Offset, ang: Float, zf: Float, scale: Float, col: Color) {
        for (k in 0..1) {
            val t = (tw + k * 0.5f) % 1f
            val rr = (5f + 22f * t) * u * m * scale
            rotate(ang, pivot = p) {
                drawOval(
                    col.copy(alpha = (0.8f * (1f - t) * m).coerceIn(0f, 1f)),
                    topLeft = Offset(p.x - rr * zf, p.y - rr),
                    size = Size(rr * 2f * zf, rr * 2f),
                    style = Stroke(1.6f * u)
                )
            }
        }
    }

    // точка, где пользователь на самом деле
    if (user != null) {
        val g = e.proj(user.first, user.second)
        if (g.vis && g.z > 0.03f) {
            val p = g.o
            val ang = atan2(p.y - c.y, p.x - c.x) / deg
            val zf = 0.25f + 0.75f * g.z
            val sc = 0.7f * ms
            drawCircle(
                Brush.radialGradient(listOf(GPS_CYAN.copy(alpha = 0.8f * m), Color.Transparent), center = p, radius = 22f * u * m * sc),
                radius = 22f * u * m * sc,
                center = p
            )
            ripple(p, ang, zf, sc, GPS_CYAN)
            drawCircle(Color.White.copy(alpha = m.coerceIn(0f, 1f)), radius = 3.2f * u * m * sc, center = p)
            drawCircle(GPS_CYAN, radius = 1.9f * u * m * sc, center = p)
        }
    }

    // флаг на столице
    if (flagPos != null) {
        val g = e.proj(flagPos.first, flagPos.second)
        if (!(g.vis && g.z > 0.03f)) return
        val p = g.o
        val ang = atan2(p.y - c.y, p.x - c.x) / deg
        val zf = 0.25f + 0.75f * g.z
        drawCircle(
            Brush.radialGradient(listOf(green.copy(alpha = 0.9f * m), Color.Transparent), center = p, radius = 26f * u * m * ms),
            radius = 26f * u * m * ms,
            center = p
        )
        ripple(p, ang, zf, ms, green)
        drawCircle(Color.White.copy(alpha = m.coerceIn(0f, 1f)), radius = 3.6f * u * m, center = p)
        drawCircle(green, radius = 2.2f * u * m, center = p)

        if (flag != null && flagScale > 0.01f) {
            val fs = m * flagScale
            val top = Offset(p.x, p.y - 58f * u * fs)
            val fc = Offset(top.x, top.y - 14f * u * fs)
            drawLine(
                Color.White.copy(alpha = (0.9f * fs).coerceIn(0f, 1f)), p, top,
                strokeWidth = 1.8f * u, cap = StrokeCap.Round
            )
            drawCircle(Color(0xCC02060F), radius = 24f * u * fs, center = fc)
            drawCircle(
                green.copy(alpha = (0.85f * fs).coerceIn(0f, 1f)),
                radius = 24f * u * fs, center = fc, style = Stroke(1.5f * u)
            )
            flagPaint.textSize = 32f * u * fs
            drawContext.canvas.nativeCanvas.drawText(flag, fc.x, fc.y + 11.5f * u * fs, flagPaint)
        }
    }
}
