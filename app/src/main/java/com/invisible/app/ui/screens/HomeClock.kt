package com.invisible.app.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.invisible.app.audio.AudioEngine
import com.invisible.app.ui.theme.BodyStyle
import java.time.Duration
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay

private val DATE = DateTimeFormatter.ofPattern("EE, d MMMM", Locale("ru"))

/** Цифровые часы с датой; по нажатию переворачиваются и показывают, сколько осталось до Нового года. */
@Composable
internal fun HomeClock() {
    val owner = LocalLifecycleOwner.current
    var now by remember { mutableStateOf(ZonedDateTime.now()) }
    var flipped by rememberSaveable { mutableStateOf(false) }
    val angle by animateFloatAsState(if (flipped) 180f else 0f, spring(dampingRatio = 0.7f, stiffness = 120f), label = "flip")
    // тикаем только на видимом экране, ровно на границе секунды
    LaunchedEffect(owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                now = ZonedDateTime.now()
                delay(1000L - now.nano / 1_000_000)
            }
        }
    }
    val back = angle > 90f
    val accent = if (back) Color(0xFFFF4FD8) else Color(0xFF00E5FF)
    val shape = RoundedCornerShape(20.dp)
    Column(
        Modifier.widthIn(max = 200.dp).fillMaxWidth().height(96.dp)
            .graphicsLayer {
                rotationY = if (angle > 90f) angle - 180f else angle
                cameraDistance = 14f * density
            }
            .clip(shape)
            .background(Brush.verticalGradient(listOf(Color(0xFF1B1650), Color(0xFF070519))))
            .border(1.5.dp, Brush.verticalGradient(listOf(accent, accent.copy(alpha = 0.25f))), shape)
            .clickable { AudioEngine.click(); flipped = !flipped },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        val big = BodyStyle.copy(
            color = Color.White, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold,
            shadow = Shadow(accent, Offset.Zero, 18f)
        )
        val small = BodyStyle.copy(color = accent, fontSize = 12.sp)
        if (!back) {
            Text("%02d:%02d:%02d".format(now.hour, now.minute, now.second), style = big.copy(fontSize = 28.sp), maxLines = 1, softWrap = false)
            Text(now.format(DATE), style = small, maxLines = 1)
        } else {
            val newYear = ZonedDateTime.of(now.year + 1, 1, 1, 0, 0, 0, 0, now.zone)
            val left = Duration.between(now, newYear)
            Text("До ${now.year + 1} года", style = small)
            Text("${left.toDays()} дн.", style = big.copy(fontSize = 24.sp))
            Text("%02d:%02d:%02d".format(left.toHoursPart(), left.toMinutesPart(), left.toSecondsPart()), style = big.copy(fontSize = 18.sp))
        }
    }
}
