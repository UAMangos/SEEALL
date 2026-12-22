package com.invisible.app.ui.screens

import android.Manifest
import android.annotation.SuppressLint
import android.app.WallpaperManager
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.Paint
import android.graphics.Path
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.invisible.app.IdleClock
import com.invisible.app.ui.theme.CaptionStyle
import com.invisible.app.ui.theme.neonColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log2
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random
import android.graphics.Color as AColor

private const val RATE = 22050

private class Voice(val loud: Float, val pitch: Float)

/** Громкость и высота тона (автокорреляция, 70..600 Гц). pitch = 0, если это не ровный голос. */
private fun analyze(buf: ShortArray): Voice {
    val n = buf.size
    var sum = 0.0
    for (s in buf) sum += s.toDouble() * s
    val loud = (sqrt(sum / n) / 32768.0).toFloat()
    if (loud < 0.015f) return Voice(loud, 0f)
    val minLag = RATE / 600
    val maxLag = RATE / 70
    val corr = FloatArray(maxLag + 1)
    var best = 0f
    for (lag in minLag..maxLag) {
        var a = 0.0
        var b = 0.0
        var c = 0.0
        for (i in 0 until n - maxLag step 2) {
            val x = buf[i].toDouble()
            val y = buf[i + lag].toDouble()
            a += x * y
            b += x * x
            c += y * y
        }
        corr[lag] = (a / sqrt(b * c + 1.0)).toFloat()
        if (corr[lag] > best) best = corr[lag]
    }
    if (best < 0.6f) return Voice(loud, 0f)
    // первый сильный пик, чтобы не спутать с октавой ниже
    for (lag in minLag + 1 until maxLag) {
        if (corr[lag] > best * 0.9f && corr[lag] >= corr[lag - 1] && corr[lag] >= corr[lag + 1]) {
            return Voice(loud, RATE.toFloat() / lag)
        }
    }
    return Voice(loud, 0f)
}

/** Рисует одно кольцо лепестков. Чем меньше steady, тем сильнее лепестки разъезжаются. */
private fun ring(bmp: Bitmap, radius: Float, pitch: Float, loud: Float, steady: Float, folds: Int) {
    val canvas = android.graphics.Canvas(bmp)
    val cx = bmp.width / 2f
    val cy = bmp.height / 2f
    val hue = (log2(pitch / 70f) * 140f + radius * 0.25f) % 360f
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        blendMode = BlendMode.PLUS
        color = AColor.HSVToColor(floatArrayOf(hue, 0.75f, 1f))
    }
    val wob = 1f - steady
    val height = bmp.width * (0.025f + (loud * 0.5f).coerceAtMost(0.09f))
    val step = (2f * PI.toFloat()) / folds
    val path = Path()
    for (k in 0 until folds) {
        val a = k * step + radius * 0.004f + (Random.nextFloat() - 0.5f) * step * wob
        val r = radius * (1f + (Random.nextFloat() - 0.5f) * 0.35f * wob)
        val h = height * (1f + (Random.nextFloat() - 0.5f) * 1.6f * wob)
        fun px(ang: Float, d: Float) = cx + cos(ang) * d
        fun py(ang: Float, d: Float) = cy + sin(ang) * d
        path.moveTo(px(a - step / 2, r), py(a - step / 2, r))
        path.quadTo(px(a - step / 5, r + h), py(a - step / 5, r + h), px(a, r + h * 1.3f), py(a, r + h * 1.3f))
        path.quadTo(px(a + step / 5, r + h), py(a + step / 5, r + h), px(a + step / 2, r), py(a + step / 2, r))
    }
    paint.strokeWidth = 9f
    paint.alpha = 28
    canvas.drawPath(path, paint)
    paint.strokeWidth = 2f
    paint.alpha = 190
    canvas.drawPath(path, paint)
}

private fun saveToGallery(context: Context, bmp: Bitmap): Boolean = runCatching {
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, "mandala_${System.currentTimeMillis()}.png")
        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
        put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/SEEALL")
    }
    val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)!!
    context.contentResolver.openOutputStream(uri)!!.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
}.getOrDefault(false)

@SuppressLint("MissingPermission")
@Composable
fun RelaxVoiceScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    var granted by remember {
        mutableStateOf(context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) { if (!granted) ask.launch(Manifest.permission.RECORD_AUDIO) }

    var size by remember { mutableStateOf(IntSize.Zero) }
    val bitmap = remember(size) {
        if (size.width == 0) null
        else Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF05070D.toInt()) }
    }
    var frame by remember { mutableIntStateOf(0) }
    var radius by remember { mutableFloatStateOf(0f) }
    var steady by remember { mutableFloatStateOf(0f) }
    var hearing by remember { mutableStateOf(false) }

    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    LaunchedEffect(granted, bitmap, owner) {
        val bmp = bitmap ?: return@LaunchedEffect
        if (!granted) return@LaunchedEffect
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val rec = runCatching {
                AudioRecord(MediaRecorder.AudioSource.MIC, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, 8192))
            }.getOrNull() ?: return@repeatOnLifecycle
            try {
                rec.startRecording()
                val buf = ShortArray(2048)
                val tones = ArrayDeque<Float>()
                while (currentCoroutineContext().isActive) {
                    val voice = withContext(Dispatchers.Default) {
                        if (rec.read(buf, 0, buf.size) == buf.size) analyze(buf) else null
                    }
                    if (voice == null) {
                        delay(100)
                        continue
                    }
                    hearing = voice.pitch > 0f
                    if (!hearing) {
                        tones.clear()
                        continue
                    }
                    tones.addLast(12f * log2(voice.pitch))
                    if (tones.size > 10) tones.removeFirst()
                    val mean = tones.average().toFloat()
                    val spread = tones.map { abs(it - mean) }.average().toFloat()
                    steady = if (tones.size < 4) 0.5f else (1f - spread / 1.2f).coerceIn(0f, 1f)
                    if (radius < bmp.width * 0.46f) {
                        val folds = if (voice.pitch < 140f) 8 else if (voice.pitch < 250f) 12 else 16
                        ring(bmp, radius + bmp.width * 0.03f, voice.pitch, voice.loud, steady, folds)
                        radius += bmp.width * 0.008f
                        frame++
                        IdleClock.extendHold(130_000L)
                    }
                }
            } finally {
                runCatching { rec.stop() }
                rec.release()
            }
        }
    }

    val accent = neonColor(0.55f)
    RelaxFrame(title = "Голос в мандалу", onBack = onBack, accent = accent) {
        Canvas(Modifier.fillMaxSize().onSizeChanged { size = it }) {
            frame // перерисовать после нового кольца
            bitmap?.let { drawImage(it.asImageBitmap(), Offset.Zero) }
        }
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val full = bitmap != null && radius >= bitmap.width * 0.46f
            Text(
                when {
                    !granted -> "нужен доступ к микрофону"
                    full -> "мандала готова"
                    hearing -> "ровность голоса: ${(steady * 100).toInt()}%"
                    else -> "тяните «ммм»…"
                },
                style = CaptionStyle.copy(color = Color.White.copy(alpha = 0.75f), fontSize = 14.sp)
            )
            if (!granted) RelaxButton("разрешить микрофон", accent) { ask.launch(Manifest.permission.RECORD_AUDIO) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RelaxChip("на обои", false, accent) {
                    val copy = bitmap?.copy(Bitmap.Config.ARGB_8888, false) ?: return@RelaxChip
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) {
                            runCatching { WallpaperManager.getInstance(context).setBitmap(copy) }.isSuccess
                        }
                        Toast.makeText(context, if (ok) "обои установлены" else "не получилось", Toast.LENGTH_SHORT).show()
                    }
                }
                RelaxChip("в галерею", false, accent) {
                    val copy = bitmap?.copy(Bitmap.Config.ARGB_8888, false) ?: return@RelaxChip
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) { saveToGallery(context, copy) }
                        Toast.makeText(context, if (ok) "сохранено в галерею" else "не получилось", Toast.LENGTH_SHORT).show()
                    }
                }
                RelaxChip("заново", false, accent) {
                    bitmap?.eraseColor(0xFF05070D.toInt())
                    radius = 0f
                    frame++
                }
            }
        }
    }
}
