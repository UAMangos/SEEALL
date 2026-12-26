package com.invisible.app.ui.screens

import android.graphics.RuntimeShader
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.invisible.app.audio.MusicPulse
import com.invisible.app.ui.components.frameSeconds
import kotlin.math.*

private const val ORB = """
uniform float2 c; uniform float r; uniform float k; uniform float bass;
half4 main(float2 p) {
    float2 q = (p - c) / r;
    float d = length(q);
    half3 col = half3(mix(float3(1.0, 0.55, 0.12), float3(0.15, 0.95, 0.62), k));
    float z = sqrt(max(0.0, 1.0 - d * d));
    float body = step(d, 1.0);
    float rim = body * pow(1.0 - z, 2.5);
    float spec = body * pow(max(dot(float3(q, z), normalize(float3(-0.42, -0.58, 0.70))), 0.0), 24.0);
    float halo = (1.0 - body) * exp(-(d - 1.0) * 7.0) * (0.35 + 0.35 * bass);
    float a = clamp(body * 0.22 + rim * 0.75 + spec * 0.5 + halo, 0.0, 1.0);
    half3 rgb = col * half(body * 0.10 + rim * 0.75 + halo) + half3(half(spec * 0.5));
    return half4(min(rgb, half3(half(a))), half(a));
}
"""

private const val DOTS = 420
private val AMBER_WAVE = Color(0xFFFFA726)
private val GREEN_WAVE = Color(0xFF50FFAA)
private val METAL = listOf(Color(0xFF5A3A22), Color(0xFFF3E0BB), Color(0xFF8A6A42), Color(0xFFE8C88C), Color(0xFF5A3A22))

/**
 * «Шар эфира» с приёмной тарелкой: пока связи нет, тарелка водит по эфиру;
 * при связи наводится на станцию, волна по экватору оживает, по лучу идут импульсы.
 * [level] — уровень 0..1 для доли окружности 0..1, читается на каждом кадре.
 */
@Composable
internal fun EtherSphere(
    linked: Boolean,
    busy: Boolean,
    station: String?,
    level: (Float) -> Float,
    modifier: Modifier = Modifier
) {
    val time = frameSeconds()
    val on by rememberUpdatedState(linked)
    val seek by rememberUpdatedState(busy)
    val name by rememberUpdatedState(station)
    val sound by rememberUpdatedState(level)

    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
        Spacer(Modifier.fillMaxSize().padding(bottom = 18.dp).drawWithCache {
            val r = min(size.width * 0.36f, size.height * 0.31f)
            val c = Offset(size.width / 2, r * 1.3f)
            val dishW = r * 0.46f
            val dish = Offset(c.x, size.height - r * 0.42f)
            val shader = RuntimeShader(ORB)
            shader.setFloatUniform("c", c.x, c.y)
            shader.setFloatUniform("r", r)
            val orb = ShaderBrush(shader)
            val metal = Brush.horizontalGradient(METAL, dish.x - dishW, dish.x + dishW)
            val dot = 2.2.dp.toPx()
            val thin = 1.5.dp.toPx()
            val thick = 2.5.dp.toPx()
            // решётка Фибоначчи считается один раз
            val lat = FloatArray(DOTS) { asin(1f - 2f * (it + 0.5f) / DOTS) }
            val lon = FloatArray(DOTS) { it * 2.39996f }
            val front = FloatArray(DOTS * 2)
            val back = FloatArray(DOTS * 2)
            val beam = Path()
            var k = 0f
            var last = 0f
            val tc = cos(0.38f)
            val ts = sin(0.38f)

            onDrawBehind {
                val t = time.value
                val dt = (t - last).coerceIn(0f, 0.05f)
                last = t
                k += ((if (on) 1f else 0f) - k) * (1f - exp(-dt * 4f))
                val wave = lerp(AMBER_WAVE, GREEN_WAVE, k)
                val bass = sound(0f).coerceIn(0f, 1f)

                shader.setFloatUniform("k", k)
                shader.setFloatUniform("bass", bass * k)
                drawCircle(orb, r * 1.45f, c)

                var nf = 0
                var nb = 0
                for (i in 0 until DOTS) {
                    val a = lon[i] + t * 0.3f
                    val x = cos(lat[i]) * sin(a)
                    val y = sin(lat[i])
                    val z = cos(lat[i]) * cos(a)
                    val sx = c.x + x * r
                    val sy = c.y - (y * tc - z * ts) * r
                    if (y * ts + z * tc > 0f) { front[nf++] = sx; front[nf++] = sy } else { back[nb++] = sx; back[nb++] = sy }
                }

                fun equator(near: Boolean) {
                    for (i in 0 until 120) {
                        val a = i * (2f * PI.toFloat() / 120) + t * 0.3f
                        val x = sin(a)
                        val z = cos(a)
                        if ((z > 0f) != near) continue
                        val live = sound(abs(i - 60) / 60f).coerceIn(0f, 1f)
                        val idle = abs(sin(i * 0.4f + t * 5f)) * 0.12f
                        val out = 1.13f + 0.015f + 0.2f * (live * k + idle * (1f - k))
                        drawLine(
                            wave,
                            Offset(c.x + x * r * 1.13f, c.y + z * ts * r * 1.13f),
                            Offset(c.x + x * r * out, c.y + z * ts * r * out),
                            thick, StrokeCap.Round, alpha = if (near) 0.95f else 0.25f
                        )
                    }
                }

                equator(false)
                val native = drawContext.canvas.nativeCanvas
                dotPaint.strokeWidth = dot * 0.7f
                dotPaint.color = 0x40FFC878
                native.drawPoints(back, 0, nb, dotPaint)
                dotPaint.strokeWidth = dot
                dotPaint.color = 0xCCFFD08A.toInt()
                native.drawPoints(front, 0, nf, dotPaint)
                for (i in 1..3) {
                    val p = (t * (if (seek) 0.9f else 0.35f) + i / 3f) % 1f
                    drawCircle(wave, r * p, c, alpha = 0.35f * (1f - p), style = Stroke(thin))
                }
                equator(true)

                // точка станции: своя для каждого названия
                val h = (name?.hashCode() ?: 0) and 0x7fffffff
                val tx = c.x + r * (-0.5f + (h % 100) / 100f)
                val ty = c.y - r * (0.1f + (h / 100 % 50) / 100f)

                // основание тарелки
                for (i in 0..2) {
                    val w = r * (0.78f - i * 0.2f)
                    val y = size.height - r * 0.08f - i * r * 0.09f
                    drawOval(Color(0xFF22140C), Offset(c.x - w, y - r * 0.02f), Size(w * 2, r * 0.17f))
                    drawOval(metal, Offset(c.x - w, y - r * 0.07f), Size(w * 2, r * 0.17f), alpha = 0.85f)
                }
                drawLine(Color(0xFFC99A55), Offset(dish.x, size.height - r * 0.22f), dish, r * 0.08f, StrokeCap.Round)

                val aim = Math.toDegrees(atan2((tx - dish.x).toDouble(), (dish.y - ty).toDouble())).toFloat()
                val scan = sin(t * (if (seek) 3.2f else 1.3f)) * 32f
                val tilt = scan + (aim - scan) * k
                val rad = Math.toRadians(tilt.toDouble()).toFloat()
                val tip = Offset(dish.x + sin(rad) * dishW * 0.55f, dish.y - cos(rad) * dishW * 0.55f)

                if (k > 0.02f) {
                    val mx = (tx + tip.x) / 2 + r * 0.75f
                    val my = (ty + tip.y) / 2
                    beam.rewind()
                    beam.moveTo(tx, ty)
                    beam.quadraticTo(mx, my, tip.x, tip.y)
                    drawPath(beam, GREEN_WAVE, alpha = 0.18f * k, style = Stroke(thick * 3))
                    drawPath(beam, GREEN_WAVE, alpha = 0.85f * k, style = Stroke(thin))
                    for (i in 0 until 4) {
                        val u = (t * 0.6f + i / 4f) % 1f
                        val v = 1f - u
                        val p = Offset(v * v * tx + 2 * v * u * mx + u * u * tip.x, v * v * ty + 2 * v * u * my + u * u * tip.y)
                        drawCircle(Color(0xFFD8FFE9), dot * (1f + bass), p, alpha = k)
                    }
                    drawCircle(GREEN_WAVE, dot * 2.2f * (1f + bass), Offset(tx, ty), alpha = k)
                }

                rotate(tilt, dish) {
                    val top = Offset(dish.x - dishW, dish.y - dishW * 0.24f)
                    drawArc(metal, 0f, 180f, true, Offset(top.x, dish.y - dishW * 0.45f), Size(dishW * 2, dishW * 0.9f))
                    drawOval(metal, top, Size(dishW * 2, dishW * 0.48f))
                    drawOval(Color(0x553A2416), Offset(dish.x - dishW * 0.68f, dish.y - dishW * 0.15f), Size(dishW * 1.36f, dishW * 0.32f))
                    drawLine(Color(0xFFF3E0BB), dish, Offset(dish.x, dish.y - dishW * 0.55f), thick)
                    val lamp = if (seek && sin(t * 10f) < 0f) Color(0xFF6B3B10) else wave
                    drawCircle(lamp, dot * 2f, Offset(dish.x, dish.y - dishW * 0.55f))
                }
            }
        })
        Text(
            when { linked -> "Связь установлена"; busy -> "Ищу волну…"; else -> "Эфир ждёт" },
            color = if (linked) GREEN_WAVE else AMBER_WAVE, fontSize = 13.sp
        )
    }
}

private val dotPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
    strokeCap = android.graphics.Paint.Cap.ROUND
}

/** Подключает анализатор к звуку плеера, пока станция играет. Без разрешения на микрофон волна остаётся спокойной. */
@Composable
internal fun RadioPulse(playing: Boolean, session: Int) {
    val context = LocalContext.current
    DisposableEffect(playing, session) {
        if (playing) MusicPulse.attachExternal(context, session)
        onDispose { MusicPulse.detachExternal() }
    }
    LaunchedEffect(playing) {
        while (playing) withFrameNanos { MusicPulse.tick() }
    }
}
