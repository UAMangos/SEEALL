package com.invisible.app.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.invisible.app.ui.theme.BodyStyle
import com.invisible.app.ui.theme.CaptionStyle
import com.invisible.app.ui.theme.NeonPurple
import com.invisible.app.ui.theme.neonColor
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.sin

private fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}

private val SLEEP_TIMERS = listOf(15, 30, 60)

@Composable
fun RelaxSleepScreen(onBack: () -> Unit) {
    val time = rememberRelaxTime()
    val context = LocalContext.current
    val view = LocalView.current
    val engine = remember { RelaxNoiseEngine() }
    var minutes by remember { mutableIntStateOf(30) }
    var sound by remember { mutableStateOf(true) }
    var started by remember { mutableStateOf(false) }
    var startT by remember { mutableFloatStateOf(0f) }
    var showUi by remember { mutableStateOf(true) }
    var clock by remember { mutableStateOf("") }
    val accent = NeonPurple

    // экран не гаснет, пока идёт режим сна; яркость убирается почти в ноль
    DisposableEffect(started) {
        val activity = context.findActivity()
        if (started) {
            view.keepScreenOn = true
            activity?.window?.let { w ->
                val lp = w.attributes
                lp.screenBrightness = 0.02f
                w.attributes = lp
            }
        }
        onDispose {
            view.keepScreenOn = false
            activity?.window?.let { w ->
                val lp = w.attributes
                lp.screenBrightness = -1f
                w.attributes = lp
            }
        }
    }
    DisposableEffect(Unit) {
        onDispose { engine.stop() }
    }
    LaunchedEffect(Unit) {
        val fmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        while (true) {
            clock = fmt.format(Date())
            delay(10_000)
        }
    }
    // таймер: звук затухает последние 60 секунд, потом полностью чёрный экран
    LaunchedEffect(started, minutes) {
        if (!started) return@LaunchedEffect
        val total = minutes * 60f
        while (true) {
            val left = total - (time.value - startT)
            if (left <= 0f) {
                engine.stop()
                break
            }
            engine.master = if (left < 60f) left / 60f else 1f
            delay(500)
        }
    }

    RelaxFrame(title = if (showUi || !started) "Сон" else "", onBack = onBack, accent = accent, background = Color.Black) {
        Canvas(
            Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { if (started) showUi = !showUi }
        ) {
            if (!started) return@Canvas
            val t = time.value
            val total = minutes * 60f
            val fade = (1f - ((t - startT) / total)).coerceIn(0f, 1f)
            if (fade <= 0f) return@Canvas
            for (j in 0 until 3) {
                val p = Path()
                val baseY = size.height * (0.45f + 0.06f * j)
                val steps = 36
                for (k in 0..steps) {
                    val x = size.width * k / steps
                    val y = baseY + size.height * 0.035f * sin(2.0 * PI * (k / steps.toFloat() * 1.3 + t * 0.02 + j * 0.3)).toFloat()
                    if (k == 0) p.moveTo(x, y) else p.lineTo(x, y)
                }
                val col = neonColor(j * 0.25f + t * 0.01f)
                drawPath(p, col.copy(alpha = 0.06f * fade), style = Stroke(width = 18f, cap = StrokeCap.Round))
                drawPath(p, col.copy(alpha = 0.16f * fade), style = Stroke(width = 3f, cap = StrokeCap.Round))
            }
        }

        if (started) {
            Text(
                clock,
                style = BodyStyle.copy(color = Color.White.copy(alpha = 0.18f), fontSize = 56.sp, fontWeight = FontWeight.Light),
                modifier = Modifier.align(Alignment.Center)
            )
        }

        if (showUi || !started) {
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (!started) {
                    Text(
                        "Экран станет тёмным, волна и звук будут медленно затухать",
                        style = CaptionStyle.copy(color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SLEEP_TIMERS.forEach { m -> RelaxChip("$m мин", m == minutes, accent) { minutes = m } }
                        RelaxChip("Шум", sound, accent) { sound = !sound }
                    }
                    RelaxButton("Спать", accent) {
                        startT = time.value
                        showUi = false
                        started = true
                        if (sound) {
                            engine.vols[1] = 0.6f
                            engine.vols[0] = 0.25f
                            engine.master = 1f
                            engine.start()
                        }
                    }
                } else {
                    RelaxButton("Отмена", accent) {
                        engine.stop()
                        started = false
                        showUi = true
                    }
                }
            }
        }
    }
}
