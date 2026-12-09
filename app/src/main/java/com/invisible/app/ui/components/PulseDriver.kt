package com.invisible.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalContext
import com.invisible.app.audio.MusicPulse

/**
 * Пока [active] = true, каждый кадр обновляет [MusicPulse.pulse] и следит за подключением к текущей
 * аудиосессии музыки (переподключается при перезапуске плеера, освобождает при остановке).
 * Когда становится false или уходит из композиции, анализатор отключается, пульс обнуляется.
 */
@Composable
fun PulseDriver(active: Boolean) {
    val context = LocalContext.current
    DisposableEffect(active) {
        onDispose { MusicPulse.release() }
    }
    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        var lastCheck = 0L
        while (true) {
            withFrameNanos { now ->
                // Периодически проверяем смену sessionId даже когда анализатор уже активен.
                if (now - lastCheck > 300_000_000L) {
                    lastCheck = now
                    MusicPulse.tryAttach(context)
                }
                MusicPulse.tick()
            }
        }
    }
}
