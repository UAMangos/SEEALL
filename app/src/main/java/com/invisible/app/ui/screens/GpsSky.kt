package com.invisible.app.ui.screens

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.GnssStatus
import android.location.LocationListener
import android.location.LocationManager
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

private data class SkySat(val system: String, val id: Int, val azimuth: Float, val elevation: Float, val signal: Float, val used: Boolean)

private fun systemName(type: Int) = when (type) {
    GnssStatus.CONSTELLATION_GPS -> "GPS"
    GnssStatus.CONSTELLATION_GLONASS -> "ГЛОНАСС"
    GnssStatus.CONSTELLATION_GALILEO -> "Galileo"
    GnssStatus.CONSTELLATION_BEIDOU -> "BeiDou"
    GnssStatus.CONSTELLATION_QZSS -> "QZSS"
    else -> "Другой"
}

private fun systemColor(name: String) = when (name) {
    "GPS" -> Color(0xFF5CE0E8)
    "ГЛОНАСС" -> Color(0xFFFF6BD6)
    "Galileo" -> Color(0xFFFFC857)
    "BeiDou" -> Color(0xFF00FF9D)
    else -> Color(0xFFC77DFF)
}

/** Строка «Слышу N, использую M», кнопка и купол настоящих спутников. Приём идёт, только пока экран на виду. */
@SuppressLint("MissingPermission")
@Composable
internal fun SkySection(button: @Composable (open: () -> Unit) -> Unit) {
    val context = LocalContext.current
    var sats by remember { mutableStateOf(emptyList<SkySat>()) }
    var open by remember { mutableStateOf(false) }
    DisposableEffect(context) {
        val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val status = object : GnssStatus.Callback() {
            override fun onSatelliteStatusChanged(s: GnssStatus) {
                sats = (0 until s.satelliteCount).map {
                    SkySat(systemName(s.getConstellationType(it)), s.getSvid(it), s.getAzimuthDegrees(it),
                        s.getElevationDegrees(it), s.getCn0DbHz(it), s.usedInFix(it))
                }
            }
        }
        val location = LocationListener { }
        fun start() {
            runCatching {
                manager.registerGnssStatusCallback(status, Handler(Looper.getMainLooper()))
                manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, location, Looper.getMainLooper())
            }
        }
        fun stop() {
            manager.unregisterGnssStatusCallback(status)
            manager.removeUpdates(location)
        }
        val owner = context as? LifecycleOwner
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) start()
            if (event == Lifecycle.Event.ON_STOP) stop()
        }
        // наблюдатель сам получит ON_START, если экран уже открыт
        if (owner != null) owner.lifecycle.addObserver(observer) else start()
        onDispose {
            owner?.lifecycle?.removeObserver(observer)
            stop()
        }
    }
    // спутник без сигнала телефон не «слышит»
    val heard = sats.filter { it.signal > 0f }
    val line = "Слышу ${heard.size}, использую ${heard.count { it.used }}"
    Text(line, color = Color(0xFF5CE0E8), fontSize = 14.sp)
    button { open = true }
    if (open) Dialog({ open = false }, DialogProperties(usePlatformDefaultWidth = false)) {
        SkyDome(heard, line) { open = false }
    }
}

@Composable
private fun SkyDome(sats: List<SkySat>, line: String, onClose: () -> Unit) {
    val context = LocalContext.current
    var heading by remember { mutableFloatStateOf(0f) }
    var picked by remember { mutableStateOf<Pair<String, Int>?>(null) }
    DisposableEffect(Unit) {
        val manager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val listener = object : SensorEventListener {
            val matrix = FloatArray(9)
            val angles = FloatArray(3)
            override fun onSensorChanged(e: SensorEvent) {
                SensorManager.getRotationMatrixFromVector(matrix, e.values)
                SensorManager.getOrientation(matrix, angles)
                heading = Math.toDegrees(angles[0].toDouble()).toFloat()
            }
            override fun onAccuracyChanged(s: Sensor?, a: Int) = Unit
        }
        manager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)?.let {
            manager.registerListener(listener, it, SensorManager.SENSOR_DELAY_UI)
        }
        onDispose { manager.unregisterListener(listener) }
    }
    val current by rememberUpdatedState(sats)
    fun place(s: SkySat, w: Float, h: Float): Offset {
        val r = min(w, h) * 0.45f * (1f - s.elevation.coerceIn(0f, 90f) / 90f)
        val a = Math.toRadians((s.azimuth - heading).toDouble()).toFloat()
        return Offset(w / 2 + r * sin(a), h / 2 - r * cos(a))
    }
    Column(
        Modifier.fillMaxSize().background(Color(0xFF04070D)).systemBarsPadding().padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("Небо надо мной", color = Color.White, fontSize = 22.sp)
        Text(line, color = Color(0xFF5CE0E8), fontSize = 14.sp)
        Canvas(
            Modifier.weight(1f).fillMaxWidth().pointerInput(Unit) {
                detectTapGestures { tap ->
                    val near = current.map { it to (place(it, size.width.toFloat(), size.height.toFloat()) - tap) }
                        .minByOrNull { hypot(it.second.x, it.second.y) }
                    picked = near?.takeIf { hypot(it.second.x, it.second.y) < 24.dp.toPx() }?.let { it.first.system to it.first.id }
                }
            }
        ) {
            val radius = size.minDimension * 0.45f
            val ring = Color(0xFF2A4A5A)
            for (k in 1..3) drawCircle(ring, radius * k / 3f, style = Stroke(1.dp.toPx()))
            // красная метка — север
            val north = Math.toRadians(-heading.toDouble()).toFloat()
            drawCircle(Color(0xFFFF4D4D), 5.dp.toPx(), center + Offset(radius * sin(north), -radius * cos(north)))
            for (s in sats) {
                val p = place(s, size.width, size.height)
                val color = systemColor(s.system).copy(alpha = (s.signal / 40f).coerceIn(0.3f, 1f))
                if (s.used) drawCircle(color, 7.dp.toPx(), p)
                else drawCircle(color, 6.dp.toPx(), p, style = Stroke(2.dp.toPx()))
                if (picked == s.system to s.id) drawCircle(Color.White, 12.dp.toPx(), p, style = Stroke(1.5.dp.toPx()))
            }
        }
        val chosen = sats.firstOrNull { picked == it.system to it.id }
        Text(
            when {
                sats.isEmpty() -> "Спутников пока не слышно. Подойдите к окну или выйдите на улицу."
                chosen != null -> "${chosen.system} №${chosen.id} · высота ${chosen.elevation.toInt()}° · сигнал ${chosen.signal.toInt()} дБ-Гц" +
                    if (chosen.used) " · участвует в расчёте" else ""
                else -> "Держите телефон горизонтально и коснитесь точки"
            },
            color = Color.White, fontSize = 14.sp, textAlign = TextAlign.Center
        )
        Text("ЗАКРЫТЬ", Modifier.clickable(onClick = onClose).padding(16.dp), color = Color(0xFF5CE0E8), fontSize = 16.sp)
    }
}
