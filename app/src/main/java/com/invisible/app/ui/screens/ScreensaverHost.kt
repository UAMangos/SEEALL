package com.invisible.app.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import com.invisible.app.IdleClock
import com.invisible.app.audio.AudioEngine
import com.invisible.app.data.datastore.Screensavers
import com.invisible.app.ui.components.ExitOverlayCrack
import com.invisible.app.ui.components.NeonCubesScreensaver
import com.invisible.app.ui.components.NeonVortexScreensaver
import com.invisible.app.ui.components.ScreensaverAurora
import com.invisible.app.ui.components.ScreensaverMetaballs
import com.invisible.app.ui.components.ScreensaverRibbons
import com.invisible.app.ui.components.ScreensaverTunnel
import com.invisible.app.ui.components.ScreensaverXmbWaves
import com.invisible.app.ui.components.WaveGridScreensaver

/** Запрос «запустить заставку сейчас» (кнопка ▶ в настройках). Его подхватывает корень приложения. */
object ScreensaverLauncher {
    val request = mutableStateOf<String?>(null)
}

/**
 * Плазменный шар — отдельный экран со своей музыкой, он занимает экран целиком.
 * Остальные заставки рисуются поверх текущего экрана, а тихий джаз продолжает играть.
 */
fun isFullScreenSaver(id: String): Boolean = id == Screensavers.PLASMA

/** Заставка-эффект поверх текущего экрана. Идёт, пока пользователь не коснётся экрана. */
@Composable
fun EffectScreensaver(id: String, onExit: () -> Unit) {
    // у «Разбитого экрана» музыки нет: только звук удара. У остальных музыка продолжает играть
    LaunchedEffect(id) {
        if (id == Screensavers.CRACK) AudioEngine.stopHomeMusic() else AudioEngine.playHomeMusic()
    }
    // если заставку запустили не с главного экрана (например, из настроек), музыку за ней надо выключить;
    // на главном экране после «Разбитого экрана» музыка возвращается
    DisposableEffect(id) {
        onDispose {
            if (!IdleClock.onHome) AudioEngine.stopHomeMusic()
            else if (id == Screensavers.CRACK) AudioEngine.playHomeMusic()
        }
    }
    Box(Modifier.fillMaxSize()) {
        when (id) {
            Screensavers.CUBES -> NeonCubesScreensaver(onTap = onExit)
            Screensavers.CRACK -> ExitOverlayCrack(onDone = {}, loop = true, onTap = onExit)
            // вихрь бесконечный: выход только кнопкой «Выход» или жестом «Назад», тапы экран не закрывают
            Screensavers.VORTEX -> NeonVortexScreensaver(onExit = onExit)
            // волновая сетка тоже бесконечная: выход кнопкой «Выход» или жестом «Назад»
            Screensavers.WAVEGRID -> WaveGridScreensaver(onExit = onExit)
            Screensavers.XMB_WAVES -> ScreensaverXmbWaves(onExit = onExit)
            Screensavers.RIBBONS -> ScreensaverRibbons(onExit = onExit)
            Screensavers.AURORA -> ScreensaverAurora(onExit = onExit)
            Screensavers.TUNNEL -> ScreensaverTunnel(onExit = onExit)
            Screensavers.METABALLS -> ScreensaverMetaballs(onExit = onExit)
            else -> Unit
        }
    }
}
