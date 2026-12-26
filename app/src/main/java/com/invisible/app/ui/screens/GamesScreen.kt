package com.invisible.app.ui.screens

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.speech.tts.TextToSpeech
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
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
import com.invisible.app.R
import androidx.compose.ui.res.imageResource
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

private const val GAME_SECONDS = 300f
private const val HINT_AFTER = 15f
private const val PENALTY = 5f
private const val CAT_PAUSE = 14f
private const val CAT_SPEED = 14f
private const val CAT_W = 24f
private val CAT_HOME = Offset(24f, 134f)
private val CAT_LINES = listOf("Кот: мяу. Это значит «ищи сам».", "Кот: я ничего не брал. Почти.", "Кот: колбаса есть? Тогда поговорим.")

private val WIFE = listOf("Ты ключи ищешь или смысл жизни?", "Я же говорила: клади на место!", "Носок в холодильнике не смотрел?",
    "Мусор заодно вынеси.", "Паспорт там, где твоя совесть.", "Соседский робот уже на работе. А ты?", "С Новым 2027 годом. Старый ты.", "Не шуми, ребёнка разбудишь. И кота.")
private val BOSS = listOf("Ты где? Совещание без тебя уже скучает.", "Захвати отчёт. И совесть.", "Твой цифровой двойник не опаздывает. И не ест.", "Нейросеть просит твой стул. Я думаю.",
    "Опоздаешь, будешь работать в субботу.", "Мы тут семья. Поэтому без премии.")

/** Где кухня оказалась на экране: масштаб и сдвиг, чтобы вписать её без искажений. */
private fun fit(size: Size): Pair<Float, Offset> {
    val scale = maxOf(size.width / KITCHEN_W, size.height / KITCHEN_H)   // картинка закрывает весь экран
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
    var say by remember { mutableStateOf(STORY) }
    var sayId by remember { mutableIntStateOf(0) }
    var idle by remember { mutableFloatStateOf(0f) }
    var misses by remember { mutableIntStateOf(0) }
    var flash by remember { mutableStateOf(Offset.Zero) }
    var flashLife by remember { mutableFloatStateOf(0f) }
    var gaze by remember { mutableStateOf(Offset(50f, 60f)) }   // последнее касание: за ним следит кот
    var act by remember { mutableIntStateOf(1) }
    var code by remember { mutableStateOf("") }
    var found by remember { mutableIntStateOf(0) }   // биты найденных записок
    var hintTime by remember { mutableFloatStateOf(0f) }
    val shake = remember { Animatable(0f) }
    var trophy by remember { mutableStateOf<Lost?>(null) }   // только что найденная вещь
    PuzzleFullScreen()
    val kitchen = ImageBitmap.imageResource(R.drawable.monday_kitchen)
    val catPicture = ImageBitmap.imageResource(R.drawable.monday_cat)
    val keys = ImageBitmap.imageResource(R.drawable.item_keys)
    val passport = ImageBitmap.imageResource(R.drawable.item_passport)
    val sock = ImageBitmap.imageResource(R.drawable.item_sock)
    val phone = ImageBitmap.imageResource(R.drawable.item_phone)
    val spoon = ImageBitmap.imageResource(R.drawable.item_spoon)
    val glasses = ImageBitmap.imageResource(R.drawable.item_glasses)
    val flashlight = ImageBitmap.imageResource(R.drawable.item_flashlight)
    val goldKey = ImageBitmap.imageResource(R.drawable.item_key)
    val sausage = ImageBitmap.imageResource(R.drawable.item_sausage)
    fun art(thing: Lost) = when (thing) {
        Lost.KEYS -> keys
        Lost.PASSPORT -> passport
        Lost.SOCK -> sock
        Lost.PHONE -> phone
        Lost.SPOON -> spoon
        Lost.GLASSES -> glasses
    }
    fun toolArt(tool: Tool) = when (tool) {
        Tool.FLASHLIGHT -> flashlight
        Tool.KEY -> goldKey
        Tool.SAUSAGE -> sausage
    }
    val fridge = ImageBitmap.imageResource(R.drawable.monday_fridge)
    val jump = remember { Animatable(0f) }   // прыжок кота от касания
    var clock by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        while (true) withFrameNanos { clock = it % 1_000_000_000_000L / 1e9f }
    }
    var tapAt by remember { mutableStateOf(Offset.Zero) }
    val ripple = remember { Animatable(1f) }   // круги от касания
    val doorAge = remember { mutableStateMapOf<Door, Float>() }   // секунды после открытия
    val scope = rememberCoroutineScope()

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

    fun speak(text: String, pitch: Float, rate: Float = 0.95f) {
        say = text
        sayId++
        if (!AudioEngine.enabled) return
        tts.language = java.util.Locale.forLanguageTag("ru-RU")
        tts.setPitch(pitch)
        tts.setSpeechRate(rate)
        tts.speak(text.substringAfter(": ").removePrefix("😈 ").removePrefix("🙄 "), TextToSpeech.QUEUE_FLUSH, null, "game")
    }

    fun start() {
        hidden.clear()
        openDoors.clear()
        room = Room.KITCHEN
        // все вещи на кухне: тайник для каждой выбирает случай
        Lost.entries.forEach { hidden[it] = Room.KITCHEN to SPOTS.getValue(it).random() }
        // одна вещь всегда под замком и одна в темноте: без инструментов не обойтись
        val (locked, dark) = Lost.entries.shuffled()
        hidden[locked] = Room.KITCHEN to CASKET_SPOT
        hidden[dark] = Room.KITCHEN to UNDERBED_SPOT
        lying.clear()
        lying.addAll(Tool.entries)
        bag.clear()
        held = null
        catPrey = null
        catFed = false
        catWait = 12f
        left = GAME_SECONDS
        act = 1
        found = 0
        hintTime = 0f
        code = List(4) { Random.nextInt(10) }.joinToString("")
        idle = 0f
        misses = 0
        flashLife = 0f
        trophy = null
        played = true
        running = true
        speak("Жена: $STORY Вставай, человек!", 1.3f)
    }

    fun nextAct(line: String) {
        act++
        idle = 0f
        sounds.found()
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        speak(line, 0.8f)
    }

    fun penalty(line: String) {
        left = (left - 10f).coerceAtLeast(0f)
        sounds.miss()
        speak(line, 0.8f)
        scope.launch {
            shake.snapTo(30f)
            shake.animateTo(0f, spring(dampingRatio = 0.2f, stiffness = 900f))
        }
    }

    fun win() {
        running = false
        speak("Ты человек! Приехал за ${left.toInt()} секунд до увольнения. Нейросеть в шоке. А будильник отключил кот.", 1.1f)
    }

    fun hint() {
        if (!running) return
        val (text, targetRoom) = when (act) {
            1 -> hidden.entries.firstOrNull()?.let { evilHint(it.key, it.value.first, it.value.second) to it.value.first }
                ?: return
            2 -> NOTES.indices.firstOrNull { found and (1 shl it) == 0 }?.let {
                "Записка номер ${it + 1}: ${NOTES[it].first.title}. Жёлтая. Как твоя репутация." to NOTES[it].first
            } ?: ("Читай код справа налево. Как ты читаешь договоры." to room)
            3 -> "Просто повтори за кофеваркой. Даже попугай может." to room
            else -> "Отвечай как уставший человек, а не как отличник." to room
        }
        left = (left - 10f).coerceAtLeast(0f)
        room = targetRoom
        catPrey = null
        hintTime = 4f
        speak(text, 0.6f)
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

    fun collect(thing: Lost, spot: Spot) {
        flash = Offset(spot.x, spot.y)
        trophy = thing
        flashLife = 1f
        idle = 0f
        misses = 0
        hidden.remove(thing)
        sounds.found()
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        if (hidden.isEmpty()) {
            flashLife = 0f
            openDoors.remove(Door.FRIDGE)
            nextAct("Замок: Вещи есть. Но дверь я закрыл. Нейросеть платит мне больше.")
        }
    }

    fun take(tool: Tool) {
        lying.remove(tool)
        bag.add(tool)
        misses = 0
        say = "Взяли: " + tool.title + ". Нажмите на него внизу, а потом на место."
        sounds.found()
    }

    /** Видна ли вещь: спрятанная внутри — только когда открыто, лежащая снаружи — пока её не закрыли дверцей. */
    fun visible(spot: Spot): Boolean =
        if (spot.door != null) spot.door in openDoors
        else openDoors.none { it.room == room && it.contains(Offset(spot.x, spot.y)) }

    /** Кот дошёл: вещь переезжает в другой тайник. */
    fun steal(thing: Lost) {
        val old = hidden[thing]?.second
        hidden[thing] = Room.KITCHEN to SPOTS.getValue(thing).filter { it !== old }.random()
        speak("Кот перепрятал вещь: " + thing.title, 1.6f)
    }

    fun moveCat(dt: Float) {
        if (catFed || act != 1) {
            catPrey = null
            return
        }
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
        var joked = 0                              // сколько раз уже шутили за эту паузу
        var finalWait = 0f
        val slow = SLOW_JOKES.shuffled().toMutableList()
        val cruel = FINAL_JOKES.shuffled().toMutableList()
        while (running) {
            val now = withFrameNanos { it }
            val dt = ((now - last) / 1e9f).coerceIn(0f, 0.05f)
            last = now
            left -= dt
            idle += dt
            openDoors.forEach { val age = doorAge[it] ?: 0f; if (age < 1f) doorAge[it] = age + dt }
            event -= dt
            moveCat(dt)
            if (hintTime > 0f) hintTime -= dt
            if (flashLife > 0f) flashLife -= dt * 1.1f
            val pause = (idle / 15f).toInt()       // каждые 15 секунд без успехов
            if (pause < joked) joked = pause
            if (left <= 30f) {
                finalWait -= dt
                event = 14f                        // в финале жена и начальник молчат
                if (finalWait <= 0f && left > 3f) {
                    finalWait = 7f
                    if (cruel.isEmpty()) cruel.addAll(FINAL_JOKES.shuffled())
                    speak("😈 " + cruel.removeAt(0), 0.45f, 1.15f)
                }
            } else if (pause > joked) {
                joked = pause
                event = 14f
                if (slow.isEmpty()) slow.addAll(SLOW_JOKES.shuffled())
                speak("🙄 " + slow.removeAt(0), 1.15f, 0.85f)
            }
            if (event <= 0f) {
                event = 14f
                if (Random.nextBoolean()) speak("Жена: " + WIFE.random(), 1.3f)
                else speak("Начальник: " + BOSS.random(), 0.7f)
            }
            if (left.toInt() < second) {
                second = left.toInt()
                if (second in 0..9) sounds.tick(1f - second / 14f)
                if (second == 150) speak("Нейросеть: Я уже сижу в твоём кресле. Удобное.", 0.5f)
                if (second == 60) speak("Начальник: Минута. Я открыл шаблон увольнения.", 0.7f)
            }
            if (left <= 0f) {
                left = 0f
                running = false
                speak("Опоздал. Начальник уже придумывает тебе субботу.", 0.7f)
            }
        }
    }

    val seconds by remember { derivedStateOf { left.toInt() } }

    RelaxFrame(title = "", onBack = onBack, accent = Color(0xFFFFD54A)) {
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().graphicsLayer { translationX = shake.value }, contentAlignment = Alignment.Center) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            detectTapGestures { tap ->
                                if (!running) return@detectTapGestures
                                val (scale, origin) = fit(Size(size.width.toFloat(), size.height.toFloat()))
                                val p = (tap - origin) / scale
                                gaze = p
                                tapAt = p
                                scope.launch {
                                    ripple.snapTo(0f)
                                    ripple.animateTo(1f, androidx.compose.animation.core.tween(450))
                                }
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
                                if (catPrey == null && distance(CAT_HOME.x, CAT_HOME.y) < CAT_W / 2f) {
                                    say = CAT_LINES.random()
                                    beep(700f, 1100f, 250)
                                    scope.launch {
                                        jump.animateTo(9f, androidx.compose.animation.core.tween(160))
                                        jump.animateTo(0f, spring(dampingRatio = 0.35f))
                                    }
                                    return@detectTapGestures
                                }
                                if (act == 2) {
                                    val note = NOTES.indices.firstOrNull {
                                        NOTES[it].first == room && distance(NOTES[it].second.first, NOTES[it].second.second) < grab
                                    }
                                    if (note != null) {
                                        found = found or (1 shl note)
                                        idle = 0f
                                        sounds.found()
                                        say = "Записка ${note + 1}: цифра ${code[note]}"
                                        return@detectTapGestures
                                    }
                                }
                                val tool = lying.firstOrNull {
                                    val place = TOOL_SPOTS.getValue(it)
                                    place.first == room && visible(place.second) && distance(place.second.x, place.second.y) < grab
                                }
                                if (tool != null) {
                                    take(tool)
                                    return@detectTapGestures
                                }
                                val hit = hidden.entries
                                    .filter { it.value.first == room && visible(it.value.second) }
                                    .minByOrNull { distance(it.value.second.x, it.value.second.y) }
                                    ?.takeIf { distance(it.value.second.x, it.value.second.y) < grab }
                                val door = Door.entries.firstOrNull { it.room == room && it.contains(p) }
                                if (hit != null) {
                                    collect(hit.key, hit.value.second)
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
                                        doorAge[door] = 0f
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
                            onDrawBehind {
                                inScene { kitchenPicture(kitchen) }
                                fun DrawScope.things(inside: Boolean) {
                                    hidden.forEach { (thing, place) ->
                                        val spot = place.second
                                        if (place.first == shownRoom && (spot.door != null) == inside && spot.door != Door.FRIDGE && visible(spot)) {
                                            withTransform({
                                                translate(spot.x, spot.y)
                                                rotate(spot.angle, Offset.Zero)
                                            }) {
                                                softSpot(Color.Black.copy(alpha = 0.45f), 0.8f, 1.2f, 6f)
                                                itemSprite(art(thing), 8.5f, WARM)
                                            }
                                        }
                                    }
                                }
                                fun DrawScope.tools(inside: Boolean) {
                                    lying.forEach { tool ->
                                        val (place, spot) = TOOL_SPOTS.getValue(tool)
                                        if (place == shownRoom && (spot.door != null) == inside && spot.door != Door.FRIDGE && visible(spot)) {
                                            withTransform({
                                                translate(spot.x, spot.y)
                                                rotate(spot.angle, Offset.Zero)
                                            }) { itemSprite(toolArt(tool), 8.5f, WARM) }
                                        }
                                    }
                                }
                                inScene {
                                    Door.entries.forEach { if (it !in openDoors) closedMark(it) }
                                    things(false)
                                    // обманки: чужой сиреневый носок и ржавый ключ
                                    decoysIn(shownRoom).forEach { (at, isKey) ->
                                        withTransform({ translate(at.x, at.y); rotate(if (isKey) 25f else -30f, Offset.Zero) }) {
                                            itemSprite(if (isKey) goldKey else sock, 8.5f, Color(if (isKey) 0xFFB07850 else 0xFFB08ADB))
                                        }
                                    }
                                    tools(false)
                                }
                                inScene {
                                    kitchenAlive(clock)
                                    openDoors.forEach {
                                        if (it.room == shownRoom) {
                                            // пружинка: выскакивает, чуть проскакивает и успокаивается
                                            val t = doorAge[it] ?: 1f
                                            val k = if (t >= 1f) 1f else 1f - kotlin.math.exp(-7f * t) * kotlin.math.cos(16f * t)
                                            withTransform({ scale(k, 0.85f + 0.15f * k, Offset(it.x + it.w / 2f, it.y + it.h / 2f)) }) { opened(it) }
                                        }
                                    }
                                    things(true)
                                    tools(true)
                                    if (catFed && shownRoom == Room.KITCHEN) {
                                        withTransform({ translate(37f, 144f) }) { itemSprite(sausage, 9f, WARM) }
                                    }
                                    if (act == 2) NOTES.forEachIndexed { i, (place, at) ->
                                        if (place == shownRoom && found and (1 shl i) == 0) {
                                            val y = at.second + sin(left * 4f + i) * 0.8f
                                            box(Color(0xFFFFE45C), at.first - 4f, y - 4f, 8f, 8f, 1f)
                                            for (d in 0..i) dot(Color(0xFF3A2430), at.first - 2.4f + d * 1.6f, y, 0.6f)
                                        }
                                    }
                                    // left меняется каждый кадр и двигает лапы
                                    // кот: дома дышит и подпрыгивает, на охоте скачет к вещи
                                    if (catPrey != null) catSprite(catPicture, catAt, CAT_W * 0.8f, 0f, kotlin.math.abs(sin(left * 9f)) * 4f)
                                    else catSprite(catPicture, CAT_HOME, CAT_W, sin(clock * 2.2f), jump.value)
                                    // понедельник наступает: в последние 30 секунд комната краснеет
                                    if (running && left <= 30f) drawRect(
                                        Color(0xFFFF2A1A).copy(alpha = 0.1f + 0.07f * sin(left * 6f)),
                                        Offset.Zero, Size(KITCHEN_W, KITCHEN_H)
                                    )
                                    // подсказка: после паузы без находок блестит вещь или место, где она спрятана
                                    if (hintTime > 0f && act == 1) hidden.values.firstOrNull()?.takeIf { it.first == shownRoom }?.second?.let {
                                        drawCircle(Color(0xFFFF4FD8), 6f + 2f * sin(left * 8f), Offset(it.x, it.y), style = Stroke(1f))
                                    }
                                    if (running && idle > HINT_AFTER && act == 1) {
                                        hidden.values.firstOrNull { it.first == shownRoom }?.second?.let {
                                            val glow = 0.5f + 0.5f * sin(idle * 3f)
                                            drawCircle(Color.White.copy(alpha = 0.3f * glow), 3f + 2f * glow, Offset(it.x, it.y))
                                        }
                                    }
                                    val r = ripple.value
                                    if (r < 1f) for (i in 0..1) drawCircle(
                                        Color.White.copy(alpha = 0.6f * (1f - r)), 1f + r * (5f + i * 3f), tapAt, style = Stroke(0.5f)
                                    )
                                    if (flashLife > 0f) {
                                        val t = (1f - flashLife).coerceIn(0f, 1f)
                                        val a = flashLife.coerceIn(0f, 1f)
                                        val at = Offset(flash.x, flash.y - 22f * t * (2f - t))
                                        drawCircle(Color(0xFFFFD54A).copy(alpha = a), 3f + t * 14f, flash, style = Stroke(1.2f))
                                        for (i in 0..9) {
                                            val angle = i * 0.628f + t * 2f
                                            drawCircle(Color(0xFFFFF2B0).copy(alpha = a), 0.4f + a,
                                                at + Offset(kotlin.math.cos(angle), sin(angle)) * (4f + 16f * t))
                                        }
                                        // найденная вещь взлетает и крутится
                                        trophy?.let { thing ->
                                            withTransform({
                                                translate(at.x, at.y)
                                                rotate(360f * t, Offset.Zero)
                                                scale(1f + 1.6f * sin(t * PI.toFloat()), 1f + 1.6f * sin(t * PI.toFloat()), Offset.Zero)
                                            }) { itemSprite(art(thing), 9f) }
                                        }
                                    }
                                }
                            }
                        }
                )
                if (running) {
                    if (act == 2 && found == 15) LockPanel(code, { penalty("Замок: Мимо! Задом наперёд, гений.") }) {
                        nextAct("Кофеварка: Без кофе не выпущу. Повторяй за мной.")
                    }
                    if (act == 3) CoffeePanel(
                        onTone = { beep(330f + it * 110f, 330f + it * 110f, 250) },
                        onWrong = { penalty("Кофеварка: Нет. Это был декаф твоей памяти.") },
                        onDone = { nextAct("Нейросеть: Кофе выпит. Теперь докажи, что ты человек.") }
                    )
                    if (act == 4) CaptchaPanel({ penalty("Нейросеть: Слишком разумно. Люди так не отвечают.") }, ::win)
                }
                if (!running) RelaxButton(if (played) "Ещё раз" else "Начать", Color(0xFFFFD54A)) { start() }
            }
            // крупный план холодильника: вещи лежат на полках
            if (running && Door.FRIDGE in openDoors) {
                val inside = hidden.entries.filter { it.value.second.door == Door.FRIDGE }.map { it.key }
                val hasSausage = Tool.SAUSAGE in lying
                Box(
                    Modifier.fillMaxSize().background(Color(0xCC05030A))
                        .pointerInput(Unit) { detectTapGestures { openDoors.remove(Door.FRIDGE) } },
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(
                        Modifier.fillMaxWidth(0.94f).aspectRatio(372f / 390f)
                            .pointerInput(Unit) {
                                detectTapGestures { tap ->
                                    val x = tap.x / size.width
                                    val y = tap.y / size.height
                                    val thing = hidden.entries.firstOrNull { it.value.second.door == Door.FRIDGE }
                                    if (thing != null && hypot(x - 0.24f, y - 0.33f) < 0.13f) collect(thing.key, thing.value.second)
                                    else if (Tool.SAUSAGE in lying && hypot(x - 0.70f, y - 0.53f) < 0.13f) take(Tool.SAUSAGE)
                                }
                            }
                    ) {
                        drawImage(fridge, dstSize = androidx.compose.ui.unit.IntSize(size.width.toInt(), size.height.toInt()),
                            colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(WARM, androidx.compose.ui.graphics.BlendMode.Modulate))
                        inside.forEach { thing ->
                            withTransform({ translate(size.width * 0.24f, size.height * 0.33f) }) { itemSprite(art(thing), size.width * 0.2f, WARM) }
                        }
                        if (hasSausage) withTransform({ translate(size.width * 0.70f, size.height * 0.53f) }) {
                            itemSprite(sausage, size.width * 0.22f, WARM)
                        }
                    }
                    Text("Нажми мимо картинки, чтобы закрыть", modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 140.dp),
                        style = BodyStyle.copy(color = Color.White, fontSize = 14.sp))
                }
            }
            val dim = Color(0xB3140B2E)
            val round = androidx.compose.foundation.shape.RoundedCornerShape(18.dp)
            Column(Modifier.align(Alignment.TopCenter).fillMaxWidth().displayCutoutPadding().padding(horizontal = 10.dp)) {
                Text("⏱ $seconds", modifier = Modifier.align(Alignment.End).padding(top = 20.dp).background(dim, round).padding(horizontal = 16.dp, vertical = 6.dp),
                    style = BodyStyle.copy(color = if (seconds < 30 && running) Color(0xFFFF8090) else Color.White, fontSize = 26.sp))
                Column(Modifier.padding(top = 28.dp).fillMaxWidth().background(dim, round).padding(8.dp)) {
                    Text(if (act == 1) "Найди на кухне:" else ACT_GOALS[act - 1], style = BodyStyle.copy(color = Color(0xFF00F3FF), fontSize = 14.sp))
                    if (act == 1) Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                        Lost.entries.forEach { thing ->
                            val done = played && thing !in hidden
                            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                Canvas(Modifier.size(38.dp)) {
                                    drawCircle(if (done) Color(0xFF2E9E5B) else Color(0x33FFFFFF))
                                    withTransform({
                                        translate(size.width / 2f, size.height / 2f)
                                        scale(size.width / 15f, size.width / 15f, Offset.Zero)
                                    }) { itemSprite(art(thing), 11f) }
                                }
                                Text(thing.title.substringBefore(" "), style = BodyStyle.copy(color = Color.White, fontSize = 10.sp))
                            }
                        }
                    }
                }
            }
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(10.dp).background(dim, round).padding(8.dp)) {
                Text(say, style = BodyStyle.copy(color = Color(0xFFFFD54A), fontSize = 14.sp),
                    modifier = Modifier.height(44.dp).verticalScroll(rememberScrollState()))
            Row(
                Modifier.fillMaxWidth().height(46.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (running) RelaxChip("😈 подсказка −10 с", false, Color(0xFFFF4FD8)) { hint() }
                Text("Сумка:", style = BodyStyle.copy(color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp))
                bag.forEach { tool ->
                    RelaxChip(tool.title, held == tool, Color(0xFFFFD54A)) { held = if (held == tool) null else tool }
                }
            }
            }
        }
    }
}
