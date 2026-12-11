package com.invisible.app.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.invisible.app.audio.AudioEngine
import com.invisible.app.audio.MusicPulse
import com.invisible.app.ui.screens.VolumeButton
import com.invisible.app.ui.theme.NeonCyan
import kotlinx.coroutines.delay
import kotlin.math.max

private const val RW_HIDE_MS = 3000L          // через сколько кнопка «Выход» скрывается

/**
 * Заставка «Радужная волна»: переливающаяся неоновая синусоида с мягким шлейфом на чёрном фоне.
 * В такт музыке ([MusicPulse]) амплитуда слегка пульсирует. Идёт бесконечно: выход кнопкой «Выход» или жестом «Назад».
 * Кнопка гаснет через 3 с и возвращается от любого касания; невидимая кнопка не нажимается (первое касание её только показывает).
 */
@Composable
fun RainbowWaveScreensaver(onExit: () -> Unit) {
    BackHandler { onExit() }
    // пульсом управляет MainActivity по настройке «Настройки → Заставка → пульс»: здесь его принудительно не включаем
    var touchTick by remember { mutableIntStateOf(0) }
    var shown by remember { mutableStateOf(true) }
    val armed = remember { booleanArrayOf(false) }
    val peak = remember { floatArrayOf(0.25f) }
    val tpeak = remember { floatArrayOf(0.15f) }
    LaunchedEffect(touchTick) {
        shown = true
        delay(RW_HIDE_MS)
        shown = false
    }
    val btnAlpha = animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = tween(if (shown) 140 else 700),
        label = "rainbowWaveExitAlpha"
    )

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(Unit) {
                awaitEachGesture {
                    // касание только показывает кнопку «Выход»; ничего не поглощаем, кнопка под пальцем остаётся рабочей
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    armed[0] = btnAlpha.value > 0.6f
                    touchTick++
                }
            }
    ) {
        RainbowWaveScreen(
            modifier = Modifier.fillMaxSize(),
            heightScale = 3.4f,
            pulse = {
                // бас + середина, нормированные по недавнему пику; без звука волна просто спокойно плывёт
                val raw = max(MusicPulse.bass.floatValue * 0.7f + MusicPulse.mid.floatValue * 0.3f, MusicPulse.pulse.floatValue)
                peak[0] = max(0.25f, max(peak[0] - 0.0005f, raw))
                raw / peak[0]
            },
            treble = {
                // высокие частоты, нормированные по своему недавнему пику
                val raw = MusicPulse.treb.floatValue
                tpeak[0] = max(0.15f, max(tpeak[0] - 0.0005f, raw))
                raw / tpeak[0]
            }
        )
        VolumeButton(
            text = "Выход",
            color = NeonCyan,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 36.dp)
                .graphicsLayer { alpha = btnAlpha.value },
            onClick = {
                if (armed[0]) {
                    AudioEngine.back()
                    onExit()
                }
            }
        )
    }
}
