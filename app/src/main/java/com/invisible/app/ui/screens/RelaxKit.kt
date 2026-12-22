package com.invisible.app.ui.screens

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.invisible.app.ui.components.Back3DButton
import com.invisible.app.ui.components.NeonText
import com.invisible.app.ui.theme.BodyStyle
import com.invisible.app.ui.theme.NeonCyan
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/** Время в секундах, обновляется каждый кадр. Читать .value только внутри draw-лямбд, чтобы не пересобирать UI. */
@Composable
internal fun rememberRelaxTime(): State<Float> {
    val t = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        val start = androidx.compose.runtime.withFrameNanos { it }
        while (true) {
            androidx.compose.runtime.withFrameNanos { now -> t.floatValue = (now - start) / 1_000_000_000f }
        }
    }
    return t
}

/** Общий каркас экранов Relax: тёмный фон, кнопка «Назад», неоновый заголовок. */
@Composable
internal fun RelaxFrame(
    title: String,
    onBack: () -> Unit,
    accent: Color = NeonCyan,
    background: Color = Color(0xFF05070D),
    content: @Composable BoxScope.() -> Unit
) {
    Box(Modifier.fillMaxSize().background(background)) {
        content()
        Row(
            Modifier.statusBarsPadding().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Back3DButton(onClick = onBack, color = accent)
            Spacer(Modifier.width(14.dp))
            NeonText(text = title, color = accent, fontSize = 20.sp)
        }
    }
}

@Composable
internal fun RelaxChip(text: String, selected: Boolean, accent: Color, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Text(
        text = text,
        style = BodyStyle.copy(
            color = if (selected) Color.White else Color.White.copy(alpha = 0.7f),
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
        ),
        modifier = Modifier
            .clip(shape)
            .background(if (selected) accent.copy(alpha = 0.28f) else Color.White.copy(alpha = 0.05f))
            .border(1.dp, accent.copy(alpha = if (selected) 0.9f else 0.35f), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp)
    )
}

@Composable
internal fun RelaxButton(text: String, accent: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(Brush.verticalGradient(listOf(lerp(Color(0xFF0B1120), accent, 0.45f), lerp(Color(0xFF070C18), accent, 0.12f))))
            .border(1.dp, accent.copy(alpha = 0.8f), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 26.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, style = BodyStyle.copy(color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold))
    }
}

/** Короткие «поп»-звуки, синтезируются в коде (без файлов). */
internal class PopSounds {
    private val tracks = ArrayList<AudioTrack>()

    init {
        val freqs = floatArrayOf(520f, 620f, 740f, 880f, 1040f, 1240f)
        for (f in freqs) {
            runCatching { tracks.add(makeTrack(f)) }
        }
    }

    private fun makeTrack(freq: Float): AudioTrack {
        val sr = 22050
        val n = (sr * 0.14f).toInt()
        val data = ShortArray(n) { i ->
            val t = i / sr.toFloat()
            val env = exp(-t * 38f)
            val f = freq * (1f + 0.8f * exp(-t * 60f))
            (sin(2.0 * PI * f * t) * env * 16000.0).toInt().toShort()
        }
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sr)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(n * 2)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        track.write(data, 0, n)
        return track
    }

    fun play(index: Int) {
        if (tracks.isEmpty()) return
        val tr = tracks[((index % tracks.size) + tracks.size) % tracks.size]
        runCatching {
            tr.stop()
            tr.reloadStaticData()
            tr.play()
        }
    }

    fun release() {
        tracks.forEach { runCatching { it.release() } }
        tracks.clear()
    }
}

/** Выпадающий список в виде окна настроек «Планеты». */
@Composable
internal fun RelaxPickerDialog(
    title: String, options: List<String>, accent: Color, isOn: (Int) -> Boolean,
    about: List<String>?, onClose: () -> Unit, onPick: (Int) -> Unit
) = SongDialog(title, accent, onClose) {
    options.forEachIndexed { i, name ->
        SwitchRow(name, isOn(i)) { onPick(i) }
        if (about != null) Text(about[i], style = BodyStyle.copy(color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp))
    }
}
