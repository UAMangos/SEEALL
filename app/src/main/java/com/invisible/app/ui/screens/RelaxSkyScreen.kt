package com.invisible.app.ui.screens

import android.content.Context
import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.invisible.app.compass.CompassAstro
import com.invisible.app.compass.CompassGps
import com.invisible.app.ui.theme.BodyStyle
import com.invisible.app.ui.theme.CaptionStyle
import com.invisible.app.ui.theme.NeonAmber
import com.invisible.app.ui.theme.NeonElectricBlue
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

private const val KYIV_LAT = 50.45
private const val KYIV_LON = 30.52

private fun phaseName(p: Float): String = when {
    p < 0.03f || p > 0.97f -> "Новолуние"
    p < 0.22f -> "Растущий серп"
    p < 0.28f -> "Первая четверть"
    p < 0.47f -> "Растущая Луна"
    p < 0.53f -> "Полнолуние"
    p < 0.72f -> "Убывающая Луна"
    p < 0.78f -> "Последняя четверть"
    else -> "Убывающий серп"
}

private fun DrawScope.drawMoon(center: Offset, radius: Float, phase: Float, south: Boolean) {
    drawCircle(Color(0xFF2A3040), radius, center)
    val t = cos(2.0 * PI * phase).toFloat()
    val waxing = phase < 0.5f
    val flip = if (south) -1f else 1f
    val side = (if (waxing) 1f else -1f) * flip
    val term = (if (waxing) t else -t) * flip
    val p = Path()
    val steps = 36
    for (i in 0..steps) {
        val a = (PI * i / steps).toFloat()
        val x = center.x + side * radius * sin(a)
        val y = center.y - radius * cos(a)
        if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
    }
    for (i in steps downTo 0) {
        val a = (PI * i / steps).toFloat()
        p.lineTo(center.x + term * radius * sin(a), center.y - radius * cos(a))
    }
    p.close()
    drawPath(p, Color(0xFFF4F1E4))
    drawCircle(Color.White.copy(alpha = 0.35f), radius, center, style = Stroke(width = 1.5f))
}

@Composable
fun RelaxSkyScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val gps = remember { CompassGps(context.applicationContext as Context) }
    val now = remember { mutableLongStateOf(System.currentTimeMillis()) }
    val accent = NeonElectricBlue

    DisposableEffect(Unit) {
        if (gps.hasPermission()) gps.start()
        onDispose { gps.stop() }
    }
    LaunchedEffect(Unit) {
        while (true) {
            now.longValue = System.currentTimeMillis()
            delay(30_000)
        }
    }

    val loc = gps.location
    val lat = loc?.latitude ?: KYIV_LAT
    val lon = loc?.longitude ?: KYIV_LON
    val sky = remember(lat, lon, now.longValue) { CompassAstro.compute(lat, lon, now.longValue) }
    val fmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    val stars = remember {
        val rnd = java.util.Random(7)
        FloatArray(120) { rnd.nextFloat() }
    }
    val paint = remember {
        Paint().apply {
            isAntiAlias = true
            textAlign = Paint.Align.CENTER
            color = android.graphics.Color.argb(200, 200, 220, 255)
        }
    }

    RelaxFrame(title = "Небо", onBack = onBack, accent = accent, background = Color(0xFF03050C)) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(start = 18.dp, end = 18.dp, top = 96.dp, bottom = 24.dp)
        ) {
            Canvas(Modifier.fillMaxWidth().aspectRatio(1f)) {
                val c = Offset(size.width / 2f, size.height / 2f)
                val rad = min(size.width, size.height) * 0.40f
                for (i in 0 until 60) {
                    val x = stars[i * 2] * size.width
                    val y = stars[i * 2 + 1] * size.height
                    drawCircle(Color.White.copy(alpha = 0.25f + 0.4f * stars[(i + 7) % 120]), 1.6f, Offset(x, y))
                }
                val skyTint = when {
                    sky.sunAlt > 0f -> Color(0xFF1B4E8F)
                    sky.sunAlt > -6f -> Color(0xFF4B2E6B)
                    sky.sunAlt > -12f -> Color(0xFF16203E)
                    else -> Color(0xFF070B18)
                }
                drawCircle(skyTint.copy(alpha = 0.55f), rad, c)
                drawCircle(accent.copy(alpha = 0.7f), rad, c, style = Stroke(width = 2.5f))
                drawCircle(accent.copy(alpha = 0.22f), rad * 2f / 3f, c, style = Stroke(width = 1f))
                drawCircle(accent.copy(alpha = 0.22f), rad / 3f, c, style = Stroke(width = 1f))

                fun pos(az: Float, alt: Float): Offset {
                    val r = rad * (90f - alt) / 90f
                    val a = Math.toRadians(az.toDouble())
                    // вид снизу вверх: север сверху, восток слева
                    return Offset(c.x - r * sin(a).toFloat(), c.y - r * cos(a).toFloat())
                }

                drawIntoCanvas { cv ->
                    paint.textSize = 15.sp.toPx()
                    val d = rad + 22.sp.toPx()
                    cv.nativeCanvas.drawText("С", c.x, c.y - d + 6f, paint)
                    cv.nativeCanvas.drawText("Ю", c.x, c.y + d + 6f, paint)
                    cv.nativeCanvas.drawText("В", c.x - d, c.y + 6f, paint)
                    cv.nativeCanvas.drawText("З", c.x + d, c.y + 6f, paint)
                }

                val sp = pos(sky.sunAz, sky.sunAlt)
                val sunA = if (sky.sunAlt > -8f) 1f else 0.25f
                drawCircle(NeonAmber.copy(alpha = 0.18f * sunA), 30f, sp)
                drawCircle(NeonAmber.copy(alpha = 0.9f * sunA), 11f, sp)

                val mp = pos(sky.moonAz, sky.moonAlt)
                val moonVisible = sky.moonAlt > -8f
                if (moonVisible) {
                    drawCircle(Color.White.copy(alpha = 0.10f), 30f, mp)
                    drawMoon(mp, 14f, sky.moonPhase, sky.south)
                }
            }

            val illum = ((1f - cos(2.0 * PI * sky.moonPhase).toFloat()) / 2f * 100f).toInt()
            val daytime = when {
                sky.sunAlt > 6f -> "Сейчас день"
                sky.golden -> "Золотой час"
                sky.blue -> "Синий час"
                sky.sunAlt > -6f -> "Сумерки"
                sky.sunAlt > -12f -> "Глубокие сумерки"
                else -> "Ночь"
            }
            Text(
                daytime,
                style = BodyStyle.copy(color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold),
                modifier = Modifier.padding(top = 8.dp)
            )
            Text(
                "Луна: ${phaseName(sky.moonPhase)}, освещено около $illum%" +
                    if (sky.moonAlt > 0f) ", над горизонтом" else ", под горизонтом",
                style = BodyStyle.copy(color = Color.White.copy(alpha = 0.85f), fontSize = 15.sp),
                modifier = Modifier.padding(top = 6.dp)
            )
            Text(
                "Восход Солнца: ${sky.sunriseMs?.let { fmt.format(Date(it)) } ?: "—"}    Закат: ${sky.sunsetMs?.let { fmt.format(Date(it)) } ?: "—"}",
                style = BodyStyle.copy(color = Color.White.copy(alpha = 0.85f), fontSize = 15.sp),
                modifier = Modifier.padding(top = 6.dp)
            )
            Text(
                if (loc != null) "Расчёт по вашим координатам" else "Координаты не получены, расчёт для Киева",
                style = CaptionStyle.copy(color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp),
                modifier = Modifier.padding(top = 10.dp)
            )
            Text(
                "Схема неба как при взгляде вверх: север сверху, восток слева. Расчёт приблизительный, до градуса.",
                style = CaptionStyle.copy(color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp),
                modifier = Modifier.padding(top = 4.dp)
            )
        }
    }
}
