package com.invisible.app.ui.screens

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.speech.tts.TextToSpeech
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.invisible.app.audio.AudioEngine
import com.invisible.app.ui.theme.BodyStyle
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

private class Thing(val icon: String, var x: Float, var y: Float, var room: Int, val drawer: Int = -1) {
    var vx = 0f
    var vy = 0f
    var angle = Random.nextFloat() * 70f - 35f
}

private val TARGETS = listOf("🔑" to "ключи", "📕" to "паспорт", "🧦" to "второй носок", "📱" to "телефон")
private val JUNK = listOf("👕", "👖", "🧢", "📰", "🍕", "🧸", "🥄", "☕", "🎧", "📦", "🧻", "🍌", "👟", "🧽", "📺", "🥒")
private val ROOMS = listOf("прихожая" to Color(0xFF2A1E3F), "кухня" to Color(0xFF12343A), "спальня" to Color(0xFF3A1E2A))
private val WIFE = listOf("Ты ключи ищешь или смысл жизни?", "Я же говорила: клади на место!", "Носок в холодильнике не смотрел?",
    "Мусор заодно вынеси.", "Ты опять в этом пойдёшь?", "Паспорт там, где твоя совесть.", "Не шуми, ребёнка разбудишь. И кота.")
private val BOSS = listOf("Ты где? Совещание без тебя уже скучает.", "Захвати отчёт. И совесть.", "Опоздаешь, будешь работать в субботу.", "Мы тут семья. Поэтому без премии.")

/** Короткий синтезированный звук: частота скользит от from к to. */
internal fun beep(from: Float, to: Float, ms: Int, noise: Float = 0f) {
    if (!AudioEngine.enabled) return
    runCatching {
        val rate = 22050
        val n = rate * ms / 1000
        var phase = 0.0
        val data = ShortArray(n) { i ->
            val k = i / n.toFloat()
            phase += 2 * PI * (from + (to - from) * k) / rate
            val v = sin(phase).toFloat() * (1f - noise) + (Random.nextFloat() * 2f - 1f) * noise
            (v * (1f - k) * minOf(1f, i / 200f) * 9000f).toInt().toShort()
        }
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(n * 2).build()
        track.write(data, 0, n)
        track.notificationMarkerPosition = n - 1
        track.setPlaybackPositionUpdateListener(object : AudioTrack.OnPlaybackPositionUpdateListener {
            override fun onMarkerReached(t: AudioTrack) { t.release() }
            override fun onPeriodicNotification(t: AudioTrack) {}
        })
        track.play()
    }
}

@Composable
fun GamesScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val tts = remember { TextToSpeech(context.applicationContext) {} }
    DisposableEffect(Unit) { onDispose { tts.shutdown() } }

    val things = remember { ArrayList<Thing>() }
    val found = remember { mutableStateListOf<String>() }
    var room by remember { mutableIntStateOf(0) }
    var running by remember { mutableStateOf(false) }
    var left by remember { mutableFloatStateOf(60f) }
    var frame by remember { mutableIntStateOf(0) }
    var say by remember { mutableStateOf("Утро понедельника. 60 секунд до выхода.") }
    var drawer by remember { mutableIntStateOf(-1) }
    var world by remember { mutableStateOf(Size.Zero) }
    // cat[0], cat[1] — положение; cat[2] > 0 — кот на охоте
    val cat = remember { FloatArray(3) }
    var flash by remember { mutableStateOf(Offset.Zero) }
    var flashLife by remember { mutableFloatStateOf(0f) }

    fun speak(text: String, pitch: Float) {
        say = text
        if (!AudioEngine.enabled) return
        tts.language = java.util.Locale.forLanguageTag("ru-RU")
        tts.setPitch(pitch)
        tts.speak(text.substringAfter(": "), TextToSpeech.QUEUE_FLUSH, null, "game")
    }

    fun start() {
        things.clear(); found.clear()
        fun rx() = 0.12f + Random.nextFloat() * 0.76f
        fun ry() = 0.12f + Random.nextFloat() * 0.55f
        // цели кладутся первыми, поэтому оказываются под кучей; одна прячется в ящике
        val hidden = Random.nextInt(TARGETS.size)
        TARGETS.forEachIndexed { i, t ->
            things.add(Thing(t.first, rx(), ry(), Random.nextInt(3), if (i == hidden) Random.nextInt(3) else -1))
        }
        for (r in 0..2) repeat(22) { things.add(Thing(JUNK.random(), rx(), ry(), r)) }
        room = 0; drawer = -1; left = 60f; cat[2] = 0f; running = true
        speak("Жена: Опять проспал? Ищи давай!", 1.4f)
    }

    fun visible(t: Thing) = t.room == room && (t.drawer < 0 || t.drawer == drawer)
    // предметы из ящика лежат прямо над своим ящиком
    fun px(t: Thing) = if (t.drawer >= 0) world.width * (t.drawer + 0.5f) / 3f else t.x * world.width
    fun py(t: Thing) = if (t.drawer >= 0) world.height * 0.76f else t.y * world.height

    LaunchedEffect(running) {
        if (!running) return@LaunchedEffect
        var last = withFrameNanos { it }
        var event = 7f
        var catIn = 11f
        var second = 60
        while (running) {
            val now = withFrameNanos { it }
            val dt = ((now - last) / 1e9f).coerceAtMost(0.05f)
            last = now
            left -= dt
            event -= dt
            catIn -= dt
            if (event <= 0f) {
                event = 9f
                if (Random.nextBoolean()) speak("Жена: " + WIFE.random(), 1.4f)
                else { beep(900f, 900f, 350); speak("Начальник: " + BOSS.random(), 0.6f) }
            }
            val prey = things.firstOrNull { t -> t.room == room && t.drawer < 0 && TARGETS.any { it.first == t.icon } }
            if (catIn <= 0f && prey != null && cat[2] == 0f) {
                cat[0] = -0.1f; cat[1] = prey.y; cat[2] = 1f
                beep(600f, 900f, 450)
            }
            if (cat[2] > 0f) {
                cat[0] += dt * 0.35f
                if (prey != null && cat[0] >= prey.x) {
                    prey.room = (prey.room + 1 + Random.nextInt(2)) % 3
                    speak("Кот унёс вещь: " + ROOMS[prey.room].first, 1.8f)
                    cat[2] = 0f; catIn = 13f
                }
                if (cat[0] > 1.1f) { cat[2] = 0f; catIn = 8f }
            }
            for (t in things) {
                t.x = (t.x + t.vx * dt).coerceIn(0.06f, 0.94f)
                t.y = (t.y + t.vy * dt).coerceIn(0.06f, 0.7f)
                t.angle += t.vx * dt * 300f
                t.vx *= 0.92f
                t.vy *= 0.92f
            }
            flashLife -= dt * 2f
            if (left.toInt() < second) { second = left.toInt(); if (second in 0..9) beep(1500f, 1500f, 60) }
            if (left <= 0f) {
                left = 0f; running = false
                beep(220f, 90f, 900)
                speak("Опоздал. Начальник уже придумывает тебе субботу.", 0.6f)
            }
            frame++
        }
    }

    RelaxFrame(title = "Утро понедельника", onBack = onBack, accent = Color(0xFFFFD54A)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(top = 80.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                TARGETS.forEach { Text((if (it.first in found) "✅ " else it.first + " ") + it.second, style = BodyStyle.copy(color = Color.White, fontSize = 12.sp)) }
            }
            val urgent = left < 10f && running
            Text("⏱ ${left.toInt()}", modifier = Modifier.align(Alignment.CenterHorizontally),
                style = BodyStyle.copy(color = if (urgent) Color(0xFFFF4060) else Color.White, fontSize = if (urgent && left % 1f > 0.5f) 30.sp else 24.sp))
            Text(say, style = BodyStyle.copy(color = Color(0xFFFFD54A), fontSize = 14.sp), modifier = Modifier.padding(horizontal = 16.dp).height(44.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(horizontal = 12.dp)) {
                ROOMS.forEachIndexed { i, r -> RelaxChip(r.first, i == room, Color(0xFF00F3FF)) { room = i; drawer = -1; cat[2] = 0f } }
            }
            val paint = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { textAlign = android.graphics.Paint.Align.CENTER } }
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize().pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        if (!running) return@awaitEachGesture
                        world = Size(size.width.toFloat(), size.height.toFloat())
                        val p = down.position
                        val grab = 30.dp.toPx()
                        if (cat[2] > 0f && hypot(p.x - cat[0] * size.width, p.y - cat[1] * size.height) < grab * 1.6f) {
                            cat[2] = 0f; beep(1200f, 300f, 300); say = "Кот обиделся и ушёл. Временно."
                            return@awaitEachGesture
                        }
                        val hit = things.lastOrNull { visible(it) && hypot(px(it) - p.x, py(it) - p.y) < grab }
                        if (hit == null) {
                            if (p.y > size.height * 0.82f) {
                                val d = (p.x / size.width * 3).toInt().coerceIn(0, 2)
                                drawer = if (drawer == d) -1 else d
                                beep(180f, 320f, 250, 0.5f)
                            }
                            return@awaitEachGesture
                        }
                        var moved = 0f
                        drag(down.id) {
                            val d = it.positionChange()
                            moved += d.getDistance()
                            if (hit.drawer < 0) {
                                hit.x = (hit.x + d.x / size.width).coerceIn(0.06f, 0.94f)
                                hit.y = (hit.y + d.y / size.height).coerceIn(0.06f, 0.7f)
                                hit.vx = d.x / size.width * 40f
                                hit.vy = d.y / size.height * 40f
                                for (o in things) if (o !== hit && visible(o) && o.drawer < 0 && hypot(px(o) - px(hit), py(o) - py(hit)) < grab * 1.4f) {
                                    o.vx += (o.x - hit.x) * 3f + d.x / size.width * 8f
                                    o.vy += (o.y - hit.y) * 3f + d.y / size.height * 8f
                                }
                            }
                            it.consume()
                        }
                        if (moved > grab / 2) beep(140f, 80f, 90, 0.8f)
                        else if (TARGETS.any { it.first == hit.icon }) {
                            flash = Offset(px(hit), py(hit)); flashLife = 1f
                            things.remove(hit); found.add(hit.icon)
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            beep(700f, 1400f, 250)
                            if (found.size == TARGETS.size) {
                                running = false
                                beep(520f, 1560f, 800)
                                speak("Успел! Осталось ${left.toInt()} секунд. Жена в шоке.", 1.1f)
                            }
                        } else {
                            hit.vy = -0.5f
                            beep(200f, 150f, 80)
                        }
                    }
                }) {
                    frame
                    world = size
                    drawRoundRect(ROOMS[room].second, size = size, cornerRadius = CornerRadius(24.dp.toPx()))
                    for (d in 0..2) {
                        val w = size.width / 3f
                        val top = size.height * if (drawer == d) 0.84f else 0.86f
                        drawRoundRect(Color(0xFF8A5A33), Offset(d * w + 8f, top), Size(w - 16f, size.height - top - 8f), CornerRadius(16f))
                        drawCircle(Color(0xFFFFD54A), 6.dp.toPx(), Offset(d * w + w / 2f, top + (size.height - top) / 2f))
                    }
                    val canvas = drawContext.canvas.nativeCanvas
                    paint.textSize = 40.dp.toPx()
                    for (t in things) if (visible(t)) {
                        val x = px(t)
                        val y = py(t)
                        drawOval(Color(0x66000000), Offset(x - 22.dp.toPx(), y + 10.dp.toPx()), Size(44.dp.toPx(), 14.dp.toPx()))
                        canvas.save()
                        canvas.rotate(t.angle, x, y)
                        canvas.drawText(t.icon, x, y + 14.dp.toPx(), paint)
                        canvas.restore()
                    }
                    if (cat[2] > 0f) {
                        paint.textSize = 64.dp.toPx()
                        val x = cat[0] * size.width
                        val y = cat[1] * size.height + sin(cat[0] * 60f) * 6.dp.toPx()
                        canvas.save()
                        canvas.scale(-1f, 1f, x, y)
                        canvas.drawText("🐈", x, y + 20.dp.toPx(), paint)
                        canvas.restore()
                    }
                    if (flashLife > 0f) for (i in 0..11) {
                        val a = i * 0.5236f
                        val r = (1f - flashLife) * 90.dp.toPx()
                        drawCircle(Color(0xFFFFD54A).copy(alpha = flashLife.coerceAtMost(1f)), 5.dp.toPx(),
                            flash + Offset(kotlin.math.cos(a) * r, sin(a) * r))
                    }
                }
                if (!running) RelaxButton(if (found.isEmpty() && left == 60f) "Начать" else "Ещё раз", Color(0xFFFFD54A)) { start() }
            }
        }
    }
}
