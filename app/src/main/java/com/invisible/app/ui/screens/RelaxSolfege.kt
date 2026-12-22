package com.invisible.app.ui.screens

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.invisible.app.ui.theme.BodyStyle
import com.invisible.app.ui.theme.neonColor
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sin

private val NAMES = listOf("до", "ре", "ми", "фа", "соль", "ля", "си", "до")
private val TARGETS = floatArrayOf(261.63f, 293.66f, 329.63f, 349.23f, 392f, 440f, 493.88f, 523.25f)
private const val TONE_MS = 900
private const val SING_SEC = 2.5f

/** Результат одной ноты; hz = 0, если голоса не было. */
internal class NoteResult(val name: String, val target: Float, val hz: Float, val cents: Int, val score: Int)

/** Сравнение с эталоном без учёта октавы: низкие и высокие голоса равны. */
private fun judgeNote(i: Int, frames: List<Float>): NoteResult {
    val target = TARGETS[i]
    val voiced = frames.filter { it > 0f }
    if (voiced.size < 8) return NoteResult(NAMES[i], target, 0f, 0, 0)
    val offsets = voiced.map {
        val cents = 1200.0 * ln((it / target).toDouble()) / ln(2.0)
        (cents - 1200.0 * (cents / 1200.0).roundToInt()).toFloat()
    }.sorted()
    val cents = offsets[offsets.size / 2].roundToInt()
    val score = ((100 - abs(cents)) * 100 / 90).coerceIn(0, 100)
    return NoteResult(NAMES[i], target, voiced.sorted()[voiced.size / 2], cents, score)
}

private suspend fun playTone(hz: Float) {
    val rate = 44100
    val count = rate * TONE_MS / 1000
    val pcm = ShortArray(count) {
        val fade = minOf(1f, it / (rate * 0.04f), (count - it) / (rate * 0.15f))
        val a = 2.0 * PI * hz * it / rate
        ((sin(a) + 0.25 * sin(2 * a)) * fade * 9000).toInt().toShort()
    }
    val track = AudioTrack.Builder()
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
        .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
        .setTransferMode(AudioTrack.MODE_STATIC)
        .setBufferSizeInBytes(count * 2)
        .build()
    try {
        track.write(pcm, 0, count)
        track.play()
        delay(TONE_MS.toLong())
    } finally {
        track.release()
    }
}

/** Упражнение: прозвучала нота — повторите её голосом. [sung] пополняется частотами с микрофона. */
@Composable
internal fun SolfegeTrainer(sung: ArrayList<Float>, modifier: Modifier, onDone: (List<NoteResult>) -> Unit) {
    var index by remember { mutableIntStateOf(0) }
    var singing by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    val done = remember { mutableStateListOf<NoteResult>() }
    val pop = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        for (i in NAMES.indices) {
            index = i
            singing = false
            progress = 0f
            playTone(TARGETS[i])
            delay(250)
            sung.clear()
            singing = true
            val start = withFrameNanos { it }
            while (progress < 1f) progress = ((withFrameNanos { it } - start) / (SING_SEC * 1e9f)).coerceAtMost(1f)
            done.add(judgeNote(i, sung))
        }
        onDone(done.toList())
    }
    LaunchedEffect(index) {
        pop.snapTo(0f)
        pop.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow))
    }

    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text(if (singing) "пойте!" else "слушайте…", style = BodyStyle.copy(color = Color.White, fontSize = 18.sp))
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val color = neonColor(index / 8f)
                val radius = size.minDimension * 0.34f
                val wave = progress * SING_SEC
                for (r in 0..2) {
                    val life = (wave + r / 3f) % 1f
                    drawCircle(color.copy(alpha = 0.45f * (1f - life)), radius * (0.8f + 0.55f * life), style = Stroke(3.dp.toPx()))
                }
                drawCircle(color.copy(alpha = 0.14f), radius * pop.value)
                val corner = Offset(center.x - radius, center.y - radius)
                drawArc(color, -90f, 360f * progress, false, corner, androidx.compose.ui.geometry.Size(radius * 2, radius * 2),
                    style = Stroke(8.dp.toPx(), cap = StrokeCap.Round), blendMode = BlendMode.Plus)
            }
            Text(
                NAMES[index],
                style = BodyStyle.copy(color = neonColor(index / 8f), fontSize = 72.sp),
                modifier = Modifier.graphicsLayer {
                    scaleX = 0.4f + 0.6f * pop.value
                    scaleY = scaleX
                    rotationZ = (1f - pop.value) * -25f
                }
            )
        }
        Canvas(Modifier.fillMaxWidth().height(28.dp)) {
            val step = size.width / NAMES.size
            for (i in NAMES.indices) {
                val at = Offset(step * (i + 0.5f), size.height / 2f)
                val result = done.getOrNull(i)
                val color = if (result == null) Color.White.copy(alpha = 0.2f) else neonColor(result.score / 300f)
                drawCircle(color, (if (i == index) 10 else 7).dp.toPx(), at)
            }
        }
    }
}

@Composable
internal fun SolfegeResults(results: List<NoteResult>, onClose: () -> Unit) {
    val total = results.sumOf { it.score } / results.size.coerceAtLeast(1)
    SongDialog("совпадение $total%", Color(0xFFB66CFF), onClose) {
        results.forEach { r ->
            val sign = if (r.cents > 0) "+" else ""
            Text(
                if (r.hz == 0f) "${r.name}: не слышно (нужно ${r.target.roundToInt()} Гц)"
                else "${r.name}: ${r.hz.roundToInt()} Гц, эталон ${r.target.roundToInt()} Гц, $sign${r.cents} ц · ${r.score}%",
                style = BodyStyle.copy(color = neonColor(r.score / 300f), fontSize = 14.sp)
            )
        }
        Text("Октава не учитывается. 100 центов равны полутону.",
            style = BodyStyle.copy(color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp))
    }
}
