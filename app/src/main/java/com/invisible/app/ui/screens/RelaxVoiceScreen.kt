package com.invisible.app.ui.screens

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.invisible.app.ui.theme.BodyStyle
import com.invisible.app.ui.theme.neonColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private const val HISTORY = 260
private const val HOP = 1024

@SuppressLint("MissingPermission")
private suspend fun listen(onFrame: (VoiceFrame) -> Unit, onError: () -> Unit) = withContext(Dispatchers.Default) {
    val min = AudioRecord.getMinBufferSize(VOICE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
    val record = runCatching {
        AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, VOICE_RATE, AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT, maxOf(min, VOICE_WINDOW * 4))
    }.getOrNull()
    try {
        if (record == null || record.state != AudioRecord.STATE_INITIALIZED) {
            withContext(Dispatchers.Main) { onError() }
            return@withContext
        }
        record.startRecording()
        val analyzer = VoiceAnalyzer()
        val pcm = ShortArray(HOP)
        val window = FloatArray(VOICE_WINDOW)
        while (isActive) {
            val got = record.read(pcm, 0, HOP)
            if (got <= 0) {
                withContext(Dispatchers.Main) { onError() }
                break
            }
            window.copyInto(window, 0, got, VOICE_WINDOW)
            for (i in 0 until got) window[VOICE_WINDOW - got + i] = pcm[i] / 32768f
            val frame = analyzer.analyze(window)
            withContext(Dispatchers.Main) { onFrame(frame) }
        }
    } finally {
        runCatching { record?.stop() }
        record?.release()
    }
}

private fun noteColor(midi: Float) = neonColor((((midi % 12f) + 12f) % 12f) / 12f)

private fun noteName(midi: Int) = NOTE_NAMES[midi % 12] + " " + (midi / 12 - 1)

@Composable
fun RelaxVoiceScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val accent = Color(0xFFB66CFF)
    var granted by remember {
        mutableStateOf(context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    var front by remember { mutableStateOf(true) }
    var paused by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val history = remember { ArrayDeque<VoiceFrame>() }
    var version by remember { mutableIntStateOf(0) }
    val keys = remember { KeyFinder() }
    var key by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableIntStateOf(-1) }
    var cents by remember { mutableIntStateOf(0) }
    var hz by remember { mutableIntStateOf(0) }
    var low by remember { mutableIntStateOf(999) }
    var high by remember { mutableIntStateOf(-1) }
    val time = rememberRelaxTime()
    val label = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG) }
    val view = LocalView.current

    var testing by remember { mutableStateOf(false) }
    val taken = remember { ArrayList<Float>() }
    var progress by remember { mutableFloatStateOf(0f) }
    var verdict by remember { mutableStateOf<VocalResult?>(null) }
    LaunchedEffect(testing) {
        if (!testing) return@LaunchedEffect
        taken.clear()
        val start = androidx.compose.runtime.withFrameNanos { it }
        while (progress < 1f) progress = (androidx.compose.runtime.withFrameNanos { it } - start) / (TEST_SEC * 1e9f)
        verdict = judge(taken)
        testing = false
        progress = 0f
    }
    verdict?.let { VocalDialog(it) { verdict = null } }

    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { front = false; testing = false; progress = 0f }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        front = true
        granted = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    }
    LaunchedEffect(Unit) { if (!granted) ask.launch(Manifest.permission.RECORD_AUDIO) }
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    LaunchedEffect(granted, front, paused) {
        if (!granted || !front || paused) return@LaunchedEffect
        failed = false
        var last = -1f
        var steady = 0
        listen({ f ->
            history.addLast(f)
            if (history.size > HISTORY) history.removeFirst()
            version++
            if (testing) taken.add(f.midi)
            if (f.midi >= 0f) {
                // нота засчитывается, когда держится хотя бы три кадра подряд
                steady = if (kotlin.math.abs(f.midi - last) < 0.7f) steady + 1 else 0
                last = f.midi
                if (steady >= 2) {
                    val m = f.midi.roundToInt()
                    note = m
                    cents = ((f.midi - m) * 100).roundToInt()
                    hz = f.hz.roundToInt()
                    low = minOf(low, m)
                    high = maxOf(high, m)
                    keys.add(f.midi)
                    key = keys.key()
                }
            } else {
                steady = 0
            }
        }, { failed = true })
    }

    RelaxFrame(title = "Голос", onBack = onBack, accent = accent) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(top = 80.dp, bottom = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            val color = if (note >= 0) noteColor(note.toFloat()) else accent
            Text(if (note >= 0) noteName(note) else "—", style = BodyStyle.copy(color = color, fontSize = 54.sp))
            Text(
                if (note >= 0) "$hz Гц · ${if (cents > 0) "+" else ""}$cents ц" else "Пойте или говорите",
                style = BodyStyle.copy(color = Color.White, fontSize = 15.sp)
            )
            // тюнер: в центре чистая нота
            Canvas(Modifier.fillMaxWidth().height(34.dp).padding(horizontal = 40.dp)) {
                val y = size.height / 2f
                for (i in -5..5) {
                    val x = size.width * (0.5f + i / 10f)
                    val h = (if (i == 0) 12 else 5).dp.toPx()
                    drawLine(Color.White.copy(alpha = 0.4f), Offset(x, y - h), Offset(x, y + h), 1.5.dp.toPx())
                }
                val at = Offset(size.width * (0.5f + cents / 100f), y)
                val dot = if (kotlin.math.abs(cents) <= 12) Color(0xFF7CFF6B) else color
                drawCircle(dot.copy(alpha = 0.3f), 14.dp.toPx(), at)
                drawCircle(dot, 6.dp.toPx(), at)
            }
            Text("тональность: ${key ?: "слушаю…"}", style = BodyStyle.copy(color = accent, fontSize = 18.sp))
            if (high >= 0) Text("диапазон: ${noteName(low)} — ${noteName(high)}", style = BodyStyle.copy(color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp))

            Canvas(Modifier.weight(1f).fillMaxWidth()) {
                version
                val t = time.value
                val step = size.width * 0.82f / HISTORY
                val headX = size.width * 0.82f
                val lane = size.height / VOICE_BINS
                fun yOf(midi: Float) = size.height - (midi - 36f + 0.5f) * lane
                label.textSize = 11.sp.toPx()
                for (m in 36 until 96 step 12) {
                    val y = yOf(m.toFloat())
                    drawLine(Color.White.copy(alpha = 0.10f), Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
                    label.color = Color.White.copy(alpha = 0.45f).toArgb()
                    drawContext.canvas.nativeCanvas.drawText(noteName(m), 6.dp.toPx(), y - 3.dp.toPx(), label)
                }
                val n = history.size
                // след обертонов: чем громче полутон, тем ярче искра
                for (i in 0 until n step 3) {
                    val f = history[i]
                    val x = headX - (n - 1 - i) * step
                    val age = i / HISTORY.toFloat()
                    for (b in 0 until VOICE_BINS) {
                        val v = f.bins[b]
                        if (v > 0.06f) drawCircle(noteColor(36f + b).copy(alpha = (v * 1.6f).coerceAtMost(0.55f) * (0.3f + 0.7f * age)),
                            lane * (0.3f + v), Offset(x, yOf(36f + b)), blendMode = BlendMode.Plus)
                    }
                }
                // неоновая лента высоты голоса
                for (i in 1 until n) {
                    val a = history[i - 1]
                    val b = history[i]
                    if (a.midi < 0f || b.midi < 0f || kotlin.math.abs(a.midi - b.midi) > 3f) continue
                    val from = Offset(headX - (n - i) * step, yOf(a.midi))
                    val to = Offset(headX - (n - 1 - i) * step, yOf(b.midi))
                    val c = noteColor(b.midi)
                    val w = (3f + b.level * 40f).coerceAtMost(11f).dp.toPx()
                    drawLine(c.copy(alpha = 0.18f), from, to, w * 3f, cap = StrokeCap.Round, blendMode = BlendMode.Plus)
                    drawLine(c, from, to, w, cap = StrokeCap.Round)
                    drawLine(Color.White.copy(alpha = 0.7f), from, to, w * 0.3f, cap = StrokeCap.Round)
                }
                val now = history.lastOrNull() ?: return@Canvas
                val loud = (now.level * 8f).coerceIn(0f, 1f)
                // спектр «сейчас» у правого края
                for (b in 0 until VOICE_BINS) {
                    val y = yOf(36f + b)
                    drawLine(noteColor(36f + b).copy(alpha = 0.85f), Offset(size.width, y),
                        Offset(size.width - now.bins[b] * size.width * 0.16f - 1f, y), lane * 0.6f, cap = StrokeCap.Round)
                }
                if (now.midi >= 0f) {
                    val at = Offset(headX, yOf(now.midi))
                    val c = noteColor(now.midi)
                    drawCircle(Brush.radialGradient(listOf(c.copy(alpha = 0.7f), Color.Transparent), at, 30.dp.toPx() + 50.dp.toPx() * loud),
                        30.dp.toPx() + 50.dp.toPx() * loud, at, blendMode = BlendMode.Plus)
                    for (r in 0..2) {
                        val life = (t * 1.4f + r / 3f) % 1f
                        drawCircle(c.copy(alpha = 0.6f * (1f - life)), 8.dp.toPx() + life * 46.dp.toPx(), at, style = Stroke(2.dp.toPx()))
                    }
                    for (p in 0 until 18) {
                        val life = (t * 0.9f + p * 0.137f) % 1f
                        val angle = p * 2.4f + t
                        drawCircle(Color.White.copy(alpha = (1f - life) * loud), 2.dp.toPx(),
                            at + Offset(cos(angle), sin(angle)) * (life * (40f + 80f * loud).dp.toPx()), blendMode = BlendMode.Plus)
                    }
                }
            }

            if (granted) {
                if (testing) {
                    Text("тяните «а-а-а»: ровно, выше, ниже · ${((1f - progress) * TEST_SEC).toInt().coerceAtLeast(0)} с",
                        style = BodyStyle.copy(color = Color(0xFF7CFF6B), fontSize = 15.sp))
                    Canvas(Modifier.fillMaxWidth().height(14.dp).padding(horizontal = 30.dp)) {
                        val y = size.height / 2f
                        drawLine(Color.White.copy(alpha = 0.15f), Offset(0f, y), Offset(size.width, y), 8.dp.toPx(), cap = StrokeCap.Round)
                        drawLine(neonColor(progress), Offset(0f, y), Offset(size.width * progress.coerceAtMost(1f), y), 8.dp.toPx(), cap = StrokeCap.Round)
                    }
                } else RelaxButton("Проверить вокальность", Color(0xFF7CFF6B)) { paused = false; progress = 0f; testing = true }
                Spacer(Modifier.height(10.dp))
            }
            if (!granted) RelaxButton("Разрешить микрофон", accent) { ask.launch(Manifest.permission.RECORD_AUDIO) }
            else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                RelaxButton(if (paused) "Слушать" else "Пауза", accent) { paused = !paused }
                RelaxButton("Сброс", Color(0xFFFF4060)) {
                    history.clear(); keys.reset(); key = null; note = -1; cents = 0; low = 999; high = -1; version++
                }
            }
            if (failed) Text("Микрофон занят или недоступен. Нажмите «Пауза», затем «Слушать».",
                style = BodyStyle.copy(color = Color(0xFFFFD54A), fontSize = 13.sp), modifier = Modifier.padding(8.dp))
        }
    }
}

private const val TEST_SEC = 15

/** Оценки 0..100: ровность, точность нот, дыхание, диапазон. score < 0: голоса не было. */
private class VocalResult(val score: Int, val parts: List<Pair<String, Int>>)

private fun judge(frames: List<Float>): VocalResult {
    val voiced = frames.filter { it >= 0f }.sorted()
    if (voiced.size < 60) return VocalResult(-1, emptyList())
    var pairs = 0
    var steady = 0
    var run = 0
    var longest = 0
    var off = 0f
    for (i in 1 until frames.size) {
        val a = frames[i - 1]
        val b = frames[i]
        if (b >= 0f) longest = maxOf(longest, ++run) else run = 0
        if (a < 0f || b < 0f) continue
        pairs++
        if (kotlin.math.abs(a - b) < 0.3f) {
            steady++
            off += kotlin.math.abs(b - b.roundToInt())
        }
    }
    val even = if (pairs > 0) steady * 100 / pairs else 0
    val exact = if (steady > 0) ((1f - off / steady / 0.4f) * 100).toInt().coerceIn(0, 100) else 0
    val breath = (longest * TEST_SEC.toFloat() / frames.size / 8f * 100).toInt().coerceIn(0, 100)
    val range = ((voiced[voiced.size * 95 / 100] - voiced[voiced.size * 5 / 100]) / 12f * 100).toInt().coerceIn(0, 100)
    return VocalResult(
        (even * 35 + exact * 25 + breath * 20 + range * 20) / 100,
        listOf("ровность" to even, "точность нот" to exact, "дыхание" to breath, "диапазон" to range)
    )
}

@Composable
private fun VocalDialog(result: VocalResult, onClose: () -> Unit) {
    val grow = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(Unit) { grow.animateTo(1f, androidx.compose.animation.core.tween(1600)) }
    val accent = Color(0xFFB66CFF)
    SongDialog("ваш голос", accent, onClose) {
        if (result.score < 0) Text("Голоса почти не было слышно. Попробуйте ещё раз, ближе к микрофону.",
            style = BodyStyle.copy(color = Color.White, fontSize = 16.sp))
        else {
            Box(Modifier.align(Alignment.CenterHorizontally).size(150.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.matchParentSize().padding(8.dp)) {
                    drawArc(Color.White.copy(alpha = 0.1f), 0f, 360f, false, style = Stroke(12.dp.toPx()))
                    drawArc(neonColor(result.score / 300f), -90f, 3.6f * result.score * grow.value, false,
                        style = Stroke(12.dp.toPx(), cap = StrokeCap.Round))
                }
                Text("${(result.score * grow.value).toInt()}", style = BodyStyle.copy(color = Color.White, fontSize = 40.sp))
            }
            Text(when {
                result.score >= 75 -> "Отличные вокальные данные!"
                result.score >= 50 -> "Хороший голос, есть что развивать."
                else -> "Начало положено: тяните ноту ровнее и дольше."
            }, style = BodyStyle.copy(color = accent, fontSize = 17.sp))
            result.parts.forEach { (name, value) ->
                Text("$name · $value", style = BodyStyle.copy(color = Color.White, fontSize = 14.sp))
                Canvas(Modifier.fillMaxWidth().height(10.dp)) {
                    val y = size.height / 2f
                    drawLine(neonColor(value / 300f), Offset(0f, y), Offset((size.width * value / 100f * grow.value).coerceAtLeast(1f), y), 6.dp.toPx(), cap = StrokeCap.Round)
                }
            }
            Text("Это игровая оценка, а не мнение педагога по вокалу.",
                style = BodyStyle.copy(color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp))
        }
    }
}
