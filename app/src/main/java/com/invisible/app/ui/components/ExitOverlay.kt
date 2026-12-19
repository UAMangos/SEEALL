package com.invisible.app.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.invisible.app.audio.AudioEngine
import com.invisible.app.data.datastore.ExitMode
import com.invisible.app.data.datastore.ScreensaverSettings
import com.invisible.app.ui.screens.VolumeButton
import com.invisible.app.ui.theme.BodyStyle
import com.invisible.app.ui.theme.NeonCyan
import kotlinx.coroutines.delay

private const val EXIT_HIDE_MS = 3000L    // через сколько кнопка или подсказка гаснет
private const val EXIT_LONG_MS = 700L     // сколько надо удерживать палец в режиме «Удержание»

/**
 * Единый слой выхода для заставок-эффектов (Вихрь, Радужная волна): чёрный фон, [AmoledGuard] вокруг содержимого и
 * выход по выбранному в «Настройки → Заставки» способу:
 *  - «Кнопка» (по умолчанию): касание показывает кнопку «Выход» на 3 с, потом она плавно гаснет. Невидимая кнопка не
 *    нажимается: нажать можно только ту, что была видна в момент касания (флаг armed);
 *  - «Тап»: любое касание экрана закрывает заставку;
 *  - «Удержание»: палец надо удерживать ~0,7 с.
 * Системный жест «Назад» закрывает заставку при любом режиме. Касания не поглощаются, содержимое получает их как обычно.
 */
@Composable
fun ExitOverlay(
    onExit: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val context = LocalContext.current
    remember { ScreensaverSettings.load(context) }
    val mode = ScreensaverSettings.exitMode.intValue
    val exit by rememberUpdatedState(onExit)

    BackHandler { exit() }

    var touchTick by remember { mutableIntStateOf(0) }
    var shown by remember { mutableStateOf(true) }
    val armed = remember { booleanArrayOf(false) }
    LaunchedEffect(touchTick) {
        shown = true
        delay(EXIT_HIDE_MS)
        shown = false
    }
    val uiAlpha = animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = tween(if (shown) 140 else 700),
        label = "exitOverlayAlpha"
    )

    Box(
        modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(mode) {
                awaitEachGesture {
                    // смотрим касание первыми и ничего не поглощаем: кнопка под пальцем остаётся рабочей
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    armed[0] = uiAlpha.value > 0.6f
                    touchTick++
                    when (mode) {
                        ExitMode.TAP -> {
                            if (waitForUpOrCancellation() != null) {
                                AudioEngine.back()
                                exit()
                            }
                        }
                        ExitMode.LONG_PRESS -> {
                            // null = таймер вышел раньше, чем палец отпустили
                            val released = withTimeoutOrNull(EXIT_LONG_MS) {
                                waitForUpOrCancellation()
                                Unit
                            }
                            if (released == null) {
                                AudioEngine.back()
                                exit()
                            }
                        }
                        else -> Unit
                    }
                }
            }
    ) {
        AmoledGuard(content = content)

        if (mode == ExitMode.BUTTON) {
            VolumeButton(
                text = "Выход",
                color = NeonCyan,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 36.dp)
                    .graphicsLayer { alpha = uiAlpha.value },
                onClick = {
                    if (armed[0]) {
                        AudioEngine.back()
                        exit()
                    }
                }
            )
        } else {
            Text(
                text = if (mode == ExitMode.TAP) "Коснитесь экрана, чтобы выйти" else "Удерживайте палец, чтобы выйти",
                style = BodyStyle.copy(color = Color.White.copy(alpha = 0.75f), fontSize = 15.sp),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 40.dp)
                    .graphicsLayer { alpha = uiAlpha.value }
            )
        }
    }
}
