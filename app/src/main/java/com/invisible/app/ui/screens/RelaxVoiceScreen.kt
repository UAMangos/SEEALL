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
    val sung = remember { ArrayList<Float>() }
    var tested by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<List<NoteResult>?>(null) }
    results?.let { SolfegeResults(it) { results = null } }

    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { front = false; testing = false }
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
            if (testing) sung.add(f.hz)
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

    RelaxFrame(title = "", onBack = onBack, accent = accent) {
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

            if (testing) SolfegeTrainer(sung, Modifier.weight(1f).fillMaxWidth()) {
                results = it; tested = true; testing = false
            } else Canvas(Modifier.weight(1f).fillMaxWidth()) {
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

            if (!granted) RelaxButton("Разрешить микрофон", accent) { ask.launch(Manifest.permission.RECORD_AUDIO) }
            else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                RelaxButton("Стоп", Color(0xFFFF4060)) { testing = false; paused = true }
                RelaxButton(if (tested || paused) "Повторить ещё раз" else "Проверить вокальность", Color(0xFF7CFF6B)) {
                    history.clear(); keys.reset(); key = null; note = -1; cents = 0; low = 999; high = -1; version++
                    results = null; paused = false; testing = true
                }
            }
            if (failed) Text("Микрофон занят или недоступен. Нажмите «Стоп», затем «Повторить ещё раз».",
                style = BodyStyle.copy(color = Color(0xFFFFD54A), fontSize = 13.sp), modifier = Modifier.padding(8.dp))
        }
    }
}
