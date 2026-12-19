package com.invisible.app.ui.components

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.invisible.app.audio.MusicPulse
import kotlin.math.max

/**
 * Заставка «Радужная волна»: переливающаяся неоновая синусоида с мягким шлейфом на чёрном фоне.
 * Идёт, пока пользователь сам не выйдет: способ выхода (кнопка, тап или удержание) выбирается в «Настройки → Заставки»
 * и обслуживается общим [ExitOverlay]; жест «Назад» работает всегда. Дрейф и приглушение для AMOLED даёт [AmoledGuard] внутри него.
 *
 * Музыка ([MusicPulse]) подаётся сырой: нормировку по недавнему пику экран волны делает сам по dt кадра (одинаково на 60 и 120 Гц),
 * а удары берутся из единого быстрого детектора [MusicPulse.beatSeq] / [MusicPulse.beatStrength] через [MusicPulse.beatFlash]:
 * на каждый удар шлейф вытягивается, а вся лента коротко вспыхивает. Без звука волна просто спокойно плывёт.
 */
@Composable
fun RainbowWaveScreensaver(onExit: () -> Unit) {
    // пульсом управляет MainActivity по настройке «Настройки → Заставка → пульс»: здесь его принудительно не включаем
    ExitOverlay(onExit = onExit) {
        RainbowWaveScreen(
            modifier = Modifier.fillMaxSize(),
            heightScale = 3.4f,
            autoNormalize = true,
            // бас + середина; общий пульс подстраховывает, когда полос нет
            pulse = { max(MusicPulse.bass.floatValue * 0.7f + MusicPulse.mid.floatValue * 0.3f, MusicPulse.pulse.floatValue) },
            treble = { MusicPulse.treb.floatValue },
            beat = { MusicPulse.beatFlash.floatValue }
        )
    }
}
