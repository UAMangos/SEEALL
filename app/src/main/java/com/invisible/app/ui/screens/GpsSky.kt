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
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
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
    val sweep = rememberInfiniteTransition(label = "radar").animateFloat(
        0f, 360f, infiniteRepeatable(tween(4000, easing = LinearEasing)), label = "sweep"
    )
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
            val cyan = Color(0xFF5CE0E8)
            val turn = sweep.value
            drawCircle(Brush.radialGradient(listOf(Color(0xFF123A55), Color(0xFF071421)), center, radius), radius)
            // вращающийся луч радара
            for (i in 0 until 24) drawArc(cyan, turn - i * 3f - 90f, 3f, true, center - Offset(radius, radius),
                Size(radius * 2, radius * 2), alpha = 0.22f * (1f - i / 24f))
            for (k in 1..3) drawCircle(cyan, radius * k / 3f, alpha = 0.35f, style = Stroke(1.dp.toPx()))
            drawCircle(Color.White, 5.dp.toPx())
            val paint = android.graphics.Paint().apply {
                isAntiAlias = true
                textAlign = android.graphics.Paint.Align.CENTER
                textSize = 13.sp.toPx()
            }
            fun label(text: String, at: Offset, color: Color) {
                paint.color = color.toArgb()
                drawContext.canvas.nativeCanvas.drawText(text, at.x, at.y + paint.textSize * 0.35f, paint)
            }
            label("вы", center + Offset(0f, 18.dp.toPx()), Color.White)
            listOf("С", "В", "Ю", "З").forEachIndexed { i, name ->
                val a = Math.toRadians((i * 90f - heading).toDouble()).toFloat()
                val d = radius - 12.dp.toPx()
                label(name, center + Offset(d * sin(a), -d * cos(a)), if (i == 0) Color(0xFFFF4D4D) else Color.White)
            }
            val pulse = (turn / 360f * 3f) % 1f
            for (s in sats) {
                val p = place(s, size.width, size.height)
                val color = systemColor(s.system)
                drawCircle(color, (10f + 16f * pulse).dp.toPx(), p, alpha = 0.6f * (1f - pulse), style = Stroke(2.dp.toPx()))
                if (s.used) drawLine(color, center, p, 2.dp.toPx(), alpha = 0.6f)
                val u = 1.dp.toPx()
                for (side in listOf(-1f, 1f)) drawRect(color, p + Offset(side * 10 * u - 5 * u, -3 * u), Size(10 * u, 6 * u))
                drawCircle(if (s.used) color else Color(0xFF071421), 5 * u, p)
                drawCircle(color, 5 * u, p, style = Stroke(2 * u))
                if (picked == s.system to s.id) drawCircle(Color.White, 18 * u, p, style = Stroke(1.5f * u))
                label("${s.system} ${s.id}", p + Offset(0f, 22 * u), color)
            }
        }
        Text(
            if (sats.count { it.used } >= 4) "Спутников достаточно, место определяется"
            else "Для точного места нужно минимум 4 спутника. В помещении подойдите к окну.",
            color = Color(0xFFFFC857), fontSize = 13.sp, textAlign = TextAlign.Center
        )
        Text("Центр — прямо над вами, край — горизонт. Луч от точки «вы» — спутник участвует в расчёте.",
            color = Color(0xFF8FA8B8), fontSize = 12.sp, textAlign = TextAlign.Center)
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
