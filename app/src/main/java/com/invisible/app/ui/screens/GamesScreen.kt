package com.invisible.app.ui.screens

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.speech.tts.TextToSpeech
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.invisible.app.audio.AudioEngine
import com.invisible.app.ui.theme.BodyStyle
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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

private const val GAME_SECONDS = 180f
private const val HINT_AFTER = 15f
private const val PENALTY = 5f
private const val CAT_PAUSE = 20f
private const val CAT_SPEED = 14f

private val WIFE = listOf("Ты ключи ищешь или смысл жизни?", "Я же говорила: клади на место!", "Носок в холодильнике не смотрел?",
    "Мусор заодно вынеси.", "Паспорт там, где твоя совесть.", "Не шуми, ребёнка разбудишь. И кота.")
private val BOSS = listOf("Ты где? Совещание без тебя уже скучает.", "Захвати отчёт. И совесть.",
    "Опоздаешь, будешь работать в субботу.", "Мы тут семья. Поэтому без премии.")

/** Где кухня оказалась на экране: масштаб и сдвиг, чтобы вписать её без искажений. */
private fun fit(size: Size): Pair<Float, Offset> {
    val scale = minOf(size.width / KITCHEN_W, size.height / KITCHEN_H)
    return scale to Offset((size.width - KITCHEN_W * scale) / 2f, (size.height - KITCHEN_H * scale) / 2f)
}

private fun DrawScope.inScene(block: DrawScope.() -> Unit) {
    val (k, origin) = fit(size)
    withTransform({
        translate(origin.x, origin.y)
        scale(k, k, Offset.Zero)
    }, block)
}

@Composable
fun GamesScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val owner = LocalLifecycleOwner.current
    val tts = remember { TextToSpeech(context.applicationContext) {} }
    val sounds = remember { GameSounds() }

    val hidden = remember { mutableStateMapOf<Lost, Pair<Room, Spot>>() }
    val openDoors = remember { mutableStateListOf<Door>() }
    var room by remember { mutableStateOf(Room.KITCHEN) }
    val lying = remember { mutableStateListOf<Tool>() }   // инструменты, ещё не подобранные
    val bag = remember { mutableStateListOf<Tool>() }
    var held by remember { mutableStateOf<Tool?>(null) }
    var catPrey by remember { mutableStateOf<Lost?>(null) }
    var catAt by remember { mutableStateOf(Offset.Zero) }
    var catFed by remember { mutableStateOf(false) }
    var catWait by remember { mutableFloatStateOf(CAT_PAUSE) }
    var running by remember { mutableStateOf(false) }
    var played by remember { mutableStateOf(false) }
    var left by remember { mutableFloatStateOf(GAME_SECONDS) }
    var say by remember { mutableStateOf("Вещи разбросаны по трём комнатам. Найдите всё до выхода.") }
    var sayId by remember { mutableIntStateOf(0) }
    var idle by remember { mutableFloatStateOf(0f) }
    var misses by remember { mutableIntStateOf(0) }
    var flash by remember { mutableStateOf(Offset.Zero) }
    var flashLife by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(Unit) {
        launch(Dispatchers.Default) { sounds.prepare() }.join()
        if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) sounds.playMusic()
    }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) sounds.pauseMusic()
            if (event == Lifecycle.Event.ON_RESUME) sounds.playMusic()
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    DisposableEffect(Unit) {
        onDispose {
            tts.shutdown()
            sounds.release()
        }
    }
    // пока идёт реплика, музыка тише
    LaunchedEffect(sayId) {
        if (sayId == 0) return@LaunchedEffect
        sounds.duck(true)
        delay(3500L)
        sounds.duck(false)
    }

    fun speak(text: String, pitch: Float) {
        say = text
        sayId++
        if (!AudioEngine.enabled) return
        tts.language = java.util.Locale.forLanguageTag("ru-RU")
        tts.setPitch(pitch)
        tts.setSpeechRate(0.95f)
        tts.speak(text.substringAfter(": "), TextToSpeech.QUEUE_FLUSH, null, "game")
    }

    fun start() {
        hidden.clear()
        openDoors.clear()
        room = Room.KITCHEN
        // в каждой комнате по две вещи, какие именно — решает случай
        Lost.entries.shuffled().forEachIndexed { i, thing ->
            val place = Room.entries[i % Room.entries.size]
            val spot = when (place) {
                Room.KITCHEN -> SPOTS.getValue(thing).random()
                Room.HALL -> HALL_SPOTS.getValue(thing)
                Room.BEDROOM -> BEDROOM_SPOTS.getValue(thing)
            }
            hidden[thing] = place to spot
        }
        // одна вещь всегда под замком и одна в темноте: без инструментов не обойтись
        hidden.entries.firstOrNull { it.value.first == Room.HALL }?.key?.let { hidden[it] = Room.HALL to CASKET_SPOT }
        hidden.entries.firstOrNull { it.value.first == Room.BEDROOM }?.key?.let { hidden[it] = Room.BEDROOM to UNDERBED_SPOT }
        lying.clear()
        lying.addAll(Tool.entries)
        bag.clear()
        held = null
        catPrey = null
        catFed = false
        catWait = 12f
        left = GAME_SECONDS
        idle = 0f
        misses = 0
        flashLife = 0f
        played = true
        running = true
        speak("Жена: Опять проспал? Ищи давай!", 1.3f)
    }

    fun miss(comment: String?) {
        misses++
        sounds.miss()
        if (misses >= 3) {
            misses = 0
            left = (left - PENALTY).coerceAtLeast(0f)
            speak("Жена: Не тыкай наугад! Минус пять секунд.", 1.3f)
        } else if (comment != null) {
            speak(comment, 1.3f)
        }
    }

    /** Видна ли вещь: спрятанная внутри — только когда открыто, лежащая снаружи — пока её не закрыли дверцей. */
    fun visible(spot: Spot): Boolean =
        if (spot.door != null) spot.door in openDoors
        else openDoors.none { it.room == room && it.contains(Offset(spot.x, spot.y)) }

    /** Кот дошёл: вещь переезжает в другую комнату. */
    fun steal(thing: Lost) {
        val place = Room.entries.filter { it != room }.random()
        val spot = when (place) {
            Room.KITCHEN -> SPOTS.getValue(thing).random()
            Room.HALL -> HALL_SPOTS.getValue(thing)
            Room.BEDROOM -> BEDROOM_SPOTS.getValue(thing)
        }
        hidden[thing] = place to spot
        speak("Кот унёс вещь: " + place.title, 1.6f)
    }

    fun moveCat(dt: Float) {
        if (catFed) return
        val prey = catPrey
        if (prey == null) {
            catWait -= dt
            if (catWait > 0f) return
            // кот охотится только за тем, что лежит на виду в этой комнате
            val next = hidden.entries.filter { it.value.first == room && it.value.second.door == null && visible(it.value.second) }
                .randomOrNull()
            if (next != null) {
                catPrey = next.key
                catAt = Offset(-10f, next.value.second.y)
                beep(600f, 900f, 450)
            } else {
                catWait = 4f
            }
            return
        }
        val target = hidden[prey]
        if (target == null || target.first != room) {
            catPrey = null
            catWait = CAT_PAUSE
            return
        }
        catAt = Offset(catAt.x + CAT_SPEED * dt, target.second.y)
        if (catAt.x >= target.second.x - 6f) {
            steal(prey)
            catPrey = null
            catWait = CAT_PAUSE
        }
    }

    LaunchedEffect(running) {
        if (!running) return@LaunchedEffect
        var last = withFrameNanos { it }
        var event = 12f
        var second = GAME_SECONDS.toInt()
        while (running) {
            val now = withFrameNanos { it }
            val dt = ((now - last) / 1e9f).coerceIn(0f, 0.05f)
            last = now
            left -= dt
            idle += dt
            event -= dt
            moveCat(dt)
            if (flashLife > 0f) flashLife -= dt * 1.6f
            if (event <= 0f) {
                event = 14f
                if (Random.nextBoolean()) speak("Жена: " + WIFE.random(), 1.3f)
                else speak("Начальник: " + BOSS.random(), 0.7f)
            }
            if (left.toInt() < second) {
                second = left.toInt()
                if (second in 0..9) sounds.tick(1f - second / 14f)
            }
            if (left <= 0f) {
                left = 0f
                running = false
                speak("Опоздал. Начальник уже придумывает тебе субботу.", 0.7f)
            }
        }
    }

    val seconds by remember { derivedStateOf { left.toInt() } }

    RelaxFrame(title = "Утро понедельника", onBack = onBack, accent = Color(0xFFFFD54A)) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(top = 72.dp)) {
            Lost.entries.chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                    row.forEach { thing ->
                        val done = played && thing !in hidden
                        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                            Canvas(Modifier.size(22.dp)) {
                                withTransform({
                                    translate(size.width / 2f, size.height / 2f)
                                    scale(size.width / 12f, size.width / 12f, Offset.Zero)
                                }) { lostThing(thing, if (done) Color(0xFF5CE08A) else Color.White) }
                            }
                            Text(
                                thing.title,
                                style = BodyStyle.copy(color = if (done) Color(0xFF5CE08A) else Color.White, fontSize = 11.sp),
                                modifier = Modifier.padding(start = 4.dp)
                            )
                        }
                    }
                }
            }
            Row(Modifier.align(Alignment.CenterHorizontally), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Room.entries.forEach { r ->
                    RelaxChip(r.title, r == room, Color(0xFF00F3FF)) {
                        room = r
                        catPrey = null
                        catWait = maxOf(catWait, 6f)
                    }
                }
            }
            Text(
                "⏱ $seconds",
                modifier = Modifier.align(Alignment.CenterHorizontally),
                style = BodyStyle.copy(color = if (seconds < 10 && running) Color(0xFFFF8090) else Color.White, fontSize = 24.sp)
            )
            Text(say, style = BodyStyle.copy(color = Color(0xFFFFD54A), fontSize = 14.sp),
                modifier = Modifier.padding(horizontal = 16.dp).height(44.dp))
            Box(Modifier.weight(1f).fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            detectTapGestures { tap ->
                                if (!running) return@detectTapGestures
                                val (scale, origin) = fit(Size(size.width.toFloat(), size.height.toFloat()))
                                val p = (tap - origin) / scale
                                // область касания не меньше 22 dp, даже если вещь мелкая
                                val grab = maxOf(5.5f, 22.dp.toPx() / scale)
                                fun distance(x: Float, y: Float) = hypot(p.x - x, p.y - y)
                                if (catPrey != null && distance(catAt.x, catAt.y) < 11f) {
                                    if (held == Tool.SAUSAGE) {
                                        bag.remove(Tool.SAUSAGE)
                                        held = null
                                        catFed = true
                                        speak("Кот занят колбасой. Теперь он ваш друг.", 1.6f)
                                    } else {
                                        beep(1200f, 300f, 300)
                                        say = "Кот обиделся и ушёл. Временно."
                                    }
                                    catPrey = null
                                    catWait = CAT_PAUSE
                                    return@detectTapGestures
                                }
                                val tool = lying.firstOrNull {
                                    val place = TOOL_SPOTS.getValue(it)
                                    place.first == room && visible(place.second) && distance(place.second.x, place.second.y) < grab
                                }
                                if (tool != null) {
                                    lying.remove(tool)
                                    bag.add(tool)
                                    misses = 0
                                    say = "Взяли: " + tool.title + ". Нажмите на него внизу, а потом на место."
                                    sounds.found()
                                    return@detectTapGestures
                                }
                                val hit = hidden.entries
                                    .filter { it.value.first == room && visible(it.value.second) }
                                    .minByOrNull { distance(it.value.second.x, it.value.second.y) }
                                    ?.takeIf { distance(it.value.second.x, it.value.second.y) < grab }
                                val door = Door.entries.firstOrNull { it.room == room && it.contains(p) }
                                if (hit != null) {
                                    val spot = hit.value.second
                                    flash = Offset(spot.x, spot.y)
                                    flashLife = 1f
                                    idle = 0f
                                    misses = 0
                                    hidden.remove(hit.key)
                                    sounds.found()
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    if (hidden.isEmpty()) {
                                        running = false
                                        flashLife = 0f
                                        speak("Успел! Осталось ${left.toInt()} секунд. Жена в шоке.", 1.1f)
                                    }
                                } else if (door != null) {
                                    // действие в сцене: не промах
                                    val needs = door.needs
                                    if (door !in openDoors && needs != null && held != needs) {
                                        say = if (needs == Tool.KEY) "Шкатулка заперта. Нужен ключик." else "Под кроватью темно. Нужен фонарик."
                                        sounds.miss()
                                    } else if (door !in openDoors) {
                                        if (needs != null) {
                                            bag.remove(needs)
                                            held = null
                                        }
                                        openDoors.add(door)
                                        say = door.action
                                        sounds.miss()
                                    } else if (!door.once) {
                                        openDoors.remove(door)
                                    }
                                } else if (decoysIn(room).any { distance(it.first.x, it.first.y) < 5.5f }) {
                                    miss("Жена: Это не твоё! Смотри внимательнее.")
                                } else {
                                    miss(null)
                                }
                            }
                        }
                        .drawWithCache {
                            // комната рисуется в две картинки один раз и заново только при смене комнаты
                            val shownRoom = room
                            fun layer(draw: DrawScope.() -> Unit): ImageBitmap {
                                val image = ImageBitmap(size.width.toInt().coerceAtLeast(1), size.height.toInt().coerceAtLeast(1))
                                CanvasDrawScope().draw(this, layoutDirection, androidx.compose.ui.graphics.Canvas(image), size) {
                                    inScene(draw)
                                }
                                return image
                            }
                            val back = layer { roomBack(shownRoom) }
                            val front = layer { roomFront(shownRoom) }
                            onDrawBehind {
                                drawImage(back)
                                fun DrawScope.things(inside: Boolean) {
                                    hidden.forEach { (thing, place) ->
                                        val spot = place.second
                                        if (place.first == shownRoom && (spot.door != null) == inside && visible(spot)) {
                                            withTransform({
                                                translate(spot.x, spot.y)
                                                rotate(spot.angle, Offset.Zero)
                                            }) { lostThing(thing, spot.color) }
                                        }
                                    }
                                }
                                fun DrawScope.tools(inside: Boolean) {
                                    lying.forEach { tool ->
                                        val (place, spot) = TOOL_SPOTS.getValue(tool)
                                        if (place == shownRoom && (spot.door != null) == inside && visible(spot)) {
                                            withTransform({
                                                translate(spot.x, spot.y)
                                                rotate(spot.angle, Offset.Zero)
                                            }) { toolThing(tool, spot.color) }
                                        }
                                    }
                                }
                                inScene {
                                    things(false)
                                    decoysIn(shownRoom).forEach { decoy(it.first, it.second) }
                                    tools(false)
                                }
                                drawImage(front)
                                inScene {
                                    openDoors.forEach { if (it.room == shownRoom) opened(it) }
                                    things(true)
                                    tools(true)
                                    if (catFed && shownRoom == Room.KITCHEN) {
                                        cat(Offset(82f, 112f), 0f, true)
                                        withTransform({ translate(92f, 116f) }) { toolThing(Tool.SAUSAGE, Color(0xFFB4503F)) }
                                    }
                                    // left меняется каждый кадр и двигает лапы
                                    if (catPrey != null) cat(catAt, left, false)
                                    // подсказка: после паузы без находок блестит вещь или место, где она спрятана
                                    if (running && idle > HINT_AFTER) {
                                        hidden.values.firstOrNull { it.first == shownRoom }?.second?.let {
                                            val glow = 0.5f + 0.5f * sin(idle * 3f)
                                            drawCircle(Color.White.copy(alpha = 0.3f * glow), 3f + 2f * glow, Offset(it.x, it.y))
                                        }
                                    }
                                    if (flashLife > 0f) {
                                        drawCircle(Color(0xFFFFD54A).copy(alpha = flashLife.coerceIn(0f, 1f)),
                                            3f + (1f - flashLife) * 12f, flash, style = Stroke(1.2f))
                                    }
                                }
                            }
                        }
                )
                if (!running) RelaxButton(if (played) "Ещё раз" else "Начать", Color(0xFFFFD54A)) { start() }
            }
            Row(
                Modifier.fillMaxWidth().height(46.dp).padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Сумка:", style = BodyStyle.copy(color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp))
                bag.forEach { tool ->
                    RelaxChip(tool.title, held == tool, Color(0xFFFFD54A)) { held = if (held == tool) null else tool }
                }
            }
        }
    }
}
