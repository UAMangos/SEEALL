package com.invisible.app.ui.screens

import androidx.compose.runtime.Composable
import androidx.lifecycle.LifecycleOwner
import com.invisible.app.ui.components.HintText
import com.invisible.app.ui.components.ScreenScaffold
import com.invisible.app.ui.theme.NeonCyan

/** Пустой экран IRadio: плеер станций будет сделан заново. */
@Composable
fun IRadioScreen(onBackPress: () -> Unit, lifecycleOwner: LifecycleOwner) {
    ScreenScaffold(title = "IRadio", onBack = onBackPress, accent = NeonCyan) {
        HintText("Скоро здесь будет новое радио.")
    }
}
