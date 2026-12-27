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
uniform float2 c; uniform float3 tint; uniform float r; uniform float bass; uniform float t;
half4 main(float2 p) {
    float2 q = (p - c) / r;
    float d = length(q);
    half3 col = half3(tint);
    float z = sqrt(max(0.0, 1.0 - d * d));
    float body = step(d, 1.0);
    float rim = body * pow(1.0 - z, 2.5);
    float spec = body * pow(max(dot(float3(q, z), normalize(float3(-0.42, -0.58, 0.70))), 0.0), 24.0);
    float halo = (1.0 - body) * exp(-(d - 1.0) * 7.0) * (0.35 + 0.35 * bass);
    float flow = sin(q.x * 5.0 + t * 0.9 + 2.0 * sin(q.y * 3.0 - t * 0.6)) * sin(q.y * 6.0 - t * 1.1 + z * 4.0);
    float veil = body * z * pow(abs(flow), 3.0) * (0.35 + 0.5 * bass);
    float a = clamp(body * 0.22 + rim * 0.75 + spec * 0.5 + halo + veil, 0.0, 1.0);
    half3 rgb = col * half(body * 0.10 + rim * 0.75 + halo + veil) + half3(half(spec * 0.5));
    return half4(min(rgb, half3(half(a))), half(a));
}
"""

private const val DOTS = 420
private const val STEPS = 72
/** Цвета шара во время прослушивания, по 6 секунд на переход. */
private val AIR_COLORS = listOf(Color(0xFF26F29E), Color(0xFF38E1FF), Color(0xFF7C8CFF), Color(0xFFD478FF), Color(0xFFFF5CA8), Color(0xFFFFC247))

private fun airColor(t: Float): Color {
    val x = t / 6f
    val i = x.toInt()
    val f = x - i
    return lerp(AIR_COLORS[i % AIR_COLORS.size], AIR_COLORS[(i + 1) % AIR_COLORS.size], f * f * (3f - 2f * f))
}
private val AMBER_WAVE = Color(0xFFFFA726)
private val GREEN_WAVE = Color(0xFF50FFAA)
/** Пять спутников: цвет, наклон орбиты, скорость (рад/с; знак — направление). */
private val SAT_COLORS = arrayOf(Color(0xFF38E1FF), Color(0xFFFF5CA8), Color(0xFFB6FF4D), Color(0xFFB18CFF), Color(0xFFFFD447))
private val SAT_TILT = floatArrayOf(24f, -32f, 58f, -58f, 4f)
private val SAT_SPEED = floatArrayOf(0.75f, -0.6f, 0.5f, -0.42f, 0.34f)
private const val TAU = (2 * PI).toFloat()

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
    modifier: Modifier = Modifier,
    scanning: Boolean = false,
    target: Offset? = null,
    marks: List<Pair<Offset, String>> = emptyList(),
    flag: String? = null,
    link: Offset? = null
) {
    val receiverAt by rememberUpdatedState(link)
    val time = frameSeconds()
    val on by rememberUpdatedState(linked)
    val seek by rememberUpdatedState(busy)
    val name by rememberUpdatedState(station)
    val hunt by rememberUpdatedState(scanning)
    val sound by rememberUpdatedState(level)
    val aimAt by rememberUpdatedState(target)
    val flags by rememberUpdatedState(marks)
    val onAirFlag by rememberUpdatedState(flag)
    val home by rememberUpdatedState(remember(flag) { flagPoint(flag) })

    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
        Spacer(Modifier.fillMaxSize().padding(bottom = 18.dp).drawWithCache {
            val r = min(size.width * 0.40f, size.height * 0.36f)
            val c = Offset(size.width / 2, r * 1.15f)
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
            // стили линий создаются один раз на размер, а не в каждом кадре
            val thinLine = Stroke(thin)
            val thickLine = Stroke(thick)
            val bassLine = Stroke(thick * 2)
            val pressLine = Stroke(thick * 1.6f)
            val scanGlow = Stroke(thick * 4)
            val beamGlow = Stroke(thick * 3.5f, cap = StrokeCap.Round)
            val beamCore = Stroke(thick, cap = StrokeCap.Round)
            val waveLines = Array(8) { Stroke(thick * (0.8f + it / 7f), cap = StrokeCap.Round) }
            var k = 0f
            // вращение копится отдельно, чтобы глобус мог плавно замереть
            var spin = 0f
            var lastT = 0f
            var pace = 1f
            var last = 0f
            var burst = 0f
            var was = false
            // углы копятся по кадрам: при смене скорости ничего не прыгает
            val phase = FloatArray(SAT_COLORS.size) { it * 1.3f }
            var dishPhase = 0f
            var hunting = 0f      // плавное появление и угасание поиска
            var press = 0f        // залп в момент нажатия SCAN
            var wasHunt = false
            val tc = cos(0.38f)
            val ts = sin(0.38f)

            onDrawBehind {
                val t = time.value
                val dt = (t - lastT).coerceIn(0f, 0.1f)
                lastT = t
                pace += ((if (receiverAt != null) 0f else 1f) - pace) * (dt * 2f).coerceAtMost(1f)
                spin += dt * 0.3f * pace
                val dt = (t - last).coerceIn(0f, 0.05f)
                last = t
                hunting += ((if (hunt) 1f else 0f) - hunting) * (1f - exp(-dt * 5f))
                if (hunt && !wasHunt) press = 1f
                wasHunt = hunt
                press = (press - dt * 0.8f).coerceAtLeast(0f)
                dishPhase = (dishPhase + dt * (if (seek) 3.2f else 1.3f)) % TAU
                k += ((if (on) 1f else 0f) - k) * (1f - exp(-dt * 4f))
                val air = airColor(t)
                val wave = lerp(AMBER_WAVE, air, k)
                val bass = sound(0f).coerceIn(0f, 1f)

                shader.setFloatUniform("tint", wave.red, wave.green, wave.blue)
                shader.setFloatUniform("bass", bass * k)
                shader.setFloatUniform("t", t % 600f)
                if (on && !was) burst = 1f // момент установления связи
                was = on
                burst = (burst - dt * 0.8f).coerceAtLeast(0f)
                // мерцающие звёзды эфира
                for (i in 0 until 40) {
                    val sx = (i * 0.618034f % 1f) * size.width
                    val sy = (i * 0.754877f % 1f) * size.height * 0.8f
                    drawCircle(Color.White, dot * 0.35f, Offset(sx, sy), alpha = 0.15f + 0.35f * abs(sin(t * 1.3f + i)))
                }
                drawCircle(orb, r * 1.45f, c)

                var nf = 0
                var nb = 0
                for (i in 0 until DOTS) {
                    val a = lon[i] + spin
                    val x = cos(lat[i]) * sin(a)
                    val y = sin(lat[i])
                    val z = cos(lat[i]) * cos(a)
                    val sx = c.x + x * r
                    val sy = c.y - (y * tc - z * ts) * r
                    if (y * ts + z * tc > 0f) { front[nf++] = sx; front[nf++] = sy } else { back[nb++] = sx; back[nb++] = sy }
                }

                val native = drawContext.canvas.nativeCanvas
                dotPaint.strokeWidth = dot * 0.7f
                dotPaint.color = lerp(Color(0xFFFFC878), air, k).copy(alpha = 0.25f).toArgb()
                native.drawPoints(back, 0, nb, dotPaint)
                dotPaint.strokeWidth = dot
                dotPaint.color = lerp(Color(0xFFFFD08A), lerp(air, Color.White, 0.35f), k).copy(alpha = 0.8f).toArgb()
                native.drawPoints(front, 0, nf, dotPaint)
                for (i in 1..3) {
                    val p = (t * (if (seek) 0.9f else 0.35f) + i / 3f) % 1f
                    drawCircle(wave, r * p, c, alpha = 0.35f * (1f - p), style = thinLine)
                }

                // пять разноцветных спутников: дальняя сторона орбиты тусклее и мельче
                for (o in SAT_COLORS.indices) {
                    phase[o] = (phase[o] + dt * SAT_SPEED[o] * (1f + k * 0.4f + hunting * 1.2f)) % TAU
                    val color = SAT_COLORS[o]
                    val rx = r * (1.16f + o * 0.04f)
                    val ry = r * (0.30f + o * 0.015f)
                    val dir = if (SAT_SPEED[o] > 0f) 1f else -1f
                    rotate(SAT_TILT[o], c) {
                        drawOval(color, Offset(c.x - rx, c.y - ry), Size(rx * 2, ry * 2), alpha = 0.14f, style = thinLine)
                        for (i in 17 downTo 0) {
                            val a = phase[o] - dir * i * 0.035f
                            val x = rx * cos(a)
                            val y = ry * sin(a)
                            val depth = (sin(a) + 1f) / 2f // 0 — позади шара, 1 — перед ним
                            val hidden = sin(a) < 0f && x * x + y * y < r * r
                            val light = (0.45f + 0.55f * depth) * (if (hidden) 0.3f else 1f)
                            val px = dot * (1.7f - i * 0.075f) * (0.75f + 0.4f * depth)
                            val at = Offset(c.x + x, c.y + y)
                            if (i == 0) {
                                drawCircle(color, px * 2.4f, at, alpha = 0.25f * light)
                                drawCircle(color, px * 1.2f, at, alpha = light)
                                drawCircle(Color.White, px * 0.5f, at, alpha = light)
                            } else drawCircle(color, px, at, alpha = (1f - i / 18f) * 0.7f * light)
                        }
                    }
                }
                // локатор во время поиска
                if (seek) rotate(t * 160f % 360f, c) {
                    for (i in 0 until 6) drawArc(
                        wave, -i * 9f, 9f, true, Offset(c.x - r, c.y - r), Size(r * 2, r * 2), alpha = 0.22f * (1f - i / 6f)
                    )
                }
                // вспышка и ударные волны при связи
                if (burst > 0f) for (i in 0..2) drawCircle(
                    GREEN_WAVE, r * (1f + (1f - burst) * (0.5f + i * 0.18f)), c, alpha = burst * (0.7f - i * 0.2f), style = thickLine
                )
                if (k > 0.02f && bass > 0.55f) drawCircle(GREEN_WAVE, r * (1.04f + bass * 0.1f), c, alpha = (bass - 0.55f) * k, style = bassLine)

                // точка станции: своя для каждого названия
                val h = (name?.hashCode() ?: 0) and 0x7fffffff
                val tx = (aimAt ?: home)?.let { c.x + it.x * r } ?: (c.x + r * (-0.5f + (h % 100) / 100f))
                val ty = (aimAt ?: home)?.let { c.y + it.y * r } ?: (c.y - r * (0.1f + (h / 100 % 50) / 100f))

                // услышанные страны и маяк текущего спота: направление от Киева
                flagPaint.textSize = r * 0.14f
                for (i in flags.indices) {
                    val (at, flag) = flags[i]
                    native.drawText(flag, c.x + at.x * r, c.y + at.y * r + r * 0.05f, flagPaint)
                }
                if (aimAt != null) {
                    drawCircle(wave, dot * (3f + 2f * abs(sin(t * 3f))), Offset(tx, ty), style = thickLine)
                }

                // залп по нажатию SCAN: три цветных кольца от глобуса
                if (press > 0f) for (i in 0..2) drawCircle(
                    SAT_COLORS[i], r * (0.6f + (1f - press) * (1f + i * 0.2f)), c, alpha = press * 0.8f, style = pressLine
                )
                // поиск волн: луч-обруч пробегает по шару
                if (hunting > 0.01f) {
                    val y = sin(t * 2.2f) * r * 0.94f
                    val w = sqrt((r * r - y * y).coerceAtLeast(0f))
                    val ring = Offset(c.x - w, c.y + y - w * 0.16f)
                    val oval = Size(w * 2, w * 0.32f)
                    drawOval(SAT_COLORS[0], ring, oval, alpha = 0.25f * hunting, style = scanGlow)
                    drawOval(Color.White, ring, oval, alpha = 0.8f * hunting, style = thinLine)
                }

                // основание тарелки
                for (i in 0..2) {
                    val w = r * (0.78f - i * 0.2f)
                    val y = size.height - r * 0.08f - i * r * 0.09f
                    drawOval(Color(0xFF22140C), Offset(c.x - w, y - r * 0.02f), Size(w * 2, r * 0.17f))
                    drawOval(metal, Offset(c.x - w, y - r * 0.07f), Size(w * 2, r * 0.17f), alpha = 0.85f)
                }
                drawLine(Color(0xFFC99A55), Offset(dish.x, size.height - r * 0.22f), dish, r * 0.08f, StrokeCap.Round)

                val aim = Math.toDegrees(atan2((tx - dish.x).toDouble(), (dish.y - ty).toDouble())).toFloat()
                val scan = sin(dishPhase) * 32f
                val tilt = scan + (aim - scan) * k
                val rad = Math.toRadians(tilt.toDouble()).toFloat()
                val tip = Offset(dish.x + sin(rad) * dishW * 0.55f, dish.y - cos(rad) * dishW * 0.55f)

                if (k > 0.02f) {
                    val mx = (tx + tip.x) / 2 + r * 0.75f
                    val my = (ty + tip.y) / 2
                    // плавные импульсы бегут от глобуса вниз к тарелке
                    beam.rewind()
                    beam.moveTo(tx, ty)
                    for (n in 1..STEPS) {
                        val u = n / STEPS.toFloat()
                        val v = 1f - u
                        val x = v * v * tx + 2 * v * u * mx + u * u * tip.x
                        val y = v * v * ty + 2 * v * u * my + u * u * tip.y
                        val gx = v * (mx - tx) + u * (tip.x - mx) // касательная к дуге
                        val gy = v * (my - ty) + u * (tip.y - my)
                        val len = sqrt(gx * gx + gy * gy).coerceAtLeast(1f)
                        var pulse = 0f
                        for (i in 0 until 3) {
                            val d = u - (t * 0.35f + i / 3f) % 1f
                            pulse += exp(-d * d / 0.006f)
                        }
                        val shift = sin(u * 34f - t * 7f) * pulse * sin(u * PI.toFloat()) * r * 0.09f * (1f + bass)
                        beam.lineTo(x - gy / len * shift, y + gx / len * shift)
                    }
                    drawPath(beam, wave, alpha = 0.2f * k, style = beamGlow)
                    drawPath(beam, wave, alpha = 0.9f * k, style = beamCore)
                    for (i in 0 until 3) {
                        val u = (t * 0.35f + i / 3f) % 1f
                        val v = 1f - u
                        val p = Offset(v * v * tx + 2 * v * u * mx + u * u * tip.x, v * v * ty + 2 * v * u * my + u * u * tip.y)
                        val soft = sin(u * PI.toFloat()) * k
                        drawCircle(wave, dot * 5f * (1f + bass), p, alpha = 0.25f * soft)
                        drawCircle(Color.White, dot * 1.2f, p, alpha = 0.8f * soft)
                    }
                    drawCircle(wave, dot * 2.2f * (1f + bass), Offset(tx, ty), alpha = k)
                }

                // флаг страны, которая сейчас в эфире: отсюда начинается волна
                onAirFlag?.let { f ->
                    if (k > 0.02f) {
                        val at = Offset(tx, ty)
                        drawCircle(wave, r * (0.13f + 0.02f * sin(t * 3f) + 0.03f * bass), at, alpha = 0.3f * k)
                        drawCircle(Color(0xCC07131A), r * 0.11f, at, alpha = k)
                        drawCircle(wave, r * 0.11f, at, alpha = k, style = thinLine)
                        flagPaint.textSize = r * (if (f.length > 4) 0.09f else 0.14f)
                        flagPaint.alpha = (255 * k).toInt()
                        native.drawText(f, tx, ty + r * 0.05f, flagPaint)
                        flagPaint.alpha = 255
                    }
                }

                // связь: антенна приёмника и, если позывной известен, говорящий
                receiverAt?.let { q ->
                    val ear = Offset(c.x + q.x * r, c.y + q.y * r)
                    val from = Offset(tx, ty)
                    val known = onAirFlag != null
                    for (i in 0 until 4) {
                        val p = (t * 0.6f + i / 4f) % 1f
                        if (known) drawCircle(Color(0xFF6BFFB0), dot * 2.2f, from + (ear - from) * p, alpha = 1f - p * 0.5f)
                        else drawCircle(Color(0xFF6BFFB0), r * (0.1f + 0.3f * (1f - p)), ear, alpha = p * 0.8f, style = thinLine)
                    }
                    flagPaint.textSize = r * 0.13f
                    native.drawText("📡", ear.x, ear.y + r * 0.05f, flagPaint)
                    if (known) native.drawText("🎙", tx, ty - r * 0.14f, flagPaint)
                }

                // разноцветные волны летят из тарелки по эфиру
                if (hunting > 0.01f) for (i in 0 until 5) {
                    val p = (t * 0.55f + i / 5f) % 1f
                    val w = r * (0.2f + p * 1.9f)
                    drawArc(
                        SAT_COLORS[i], tilt - 90f - 38f, 76f, false, Offset(tip.x - w, tip.y - w), Size(w * 2, w * 2),
                        alpha = (1f - p) * 0.85f * hunting, style = waveLines[((1f - p) * 7f + 0.5f).toInt()]
                    )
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
            when { scanning -> "Ищу волну…"; linked -> "Связь установлена"; busy -> "Подключаюсь…"; else -> "Эфир ждёт" },
            color = if (linked && !scanning) GREEN_WAVE else AMBER_WAVE, fontSize = 13.sp
        )
    }
}

private val flagPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
    textAlign = android.graphics.Paint.Align.CENTER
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
