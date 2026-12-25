package com.invisible.app.ui.screens

import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.platform.LocalView
import android.view.WindowInsetsController
import android.view.WindowInsets
import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.invisible.app.ui.theme.BodyStyle

/** Общий звук, первые подсказки и рекорды по времени режимов. */
internal object PuzzleStore {
    private fun prefs(c: Context) = c.getSharedPreferences("puzzles", Context.MODE_PRIVATE)
    fun sound(c: Context) = prefs(c).getBoolean("sound", true)
    fun setSound(c: Context, on: Boolean) = prefs(c).edit().putBoolean("sound", on).apply()
    fun seen(c: Context, id: String) = prefs(c).getBoolean("hint_$id", false)
    fun markSeen(c: Context, id: String) = prefs(c).edit().putBoolean("hint_$id", true).apply()

    fun saveTime(p: SharedPreferences, level: Int, seconds: Int) {
        val old = p.getInt("time$level", 0)
        if (seconds > 0 && (old == 0 || seconds < old)) p.edit().putInt("time$level", seconds).apply()
    }
    fun timeLabel(p: SharedPreferences, level: Int): String {
        val t = p.getInt("time$level", 0)
        return if (t > 0) " · лучшее %d:%02d".format(t / 60, t % 60) else ""
    }
}

@Composable
internal fun PuzzleHint(text: String, accent: Color, onClose: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Color(0xDD05041A)).clickable(onClick = onClose), contentAlignment = Alignment.Center) {
        Column(Modifier.padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp)) {
            Text(text, style = BodyStyle.copy(color = Color.White, fontSize = 18.sp, textAlign = TextAlign.Center))
            RelaxButton("Понятно", accent, onClick = onClose)
        }
    }
}

/** Во весь экран: системные панели скрыты, свайп от края показывает их на время. */
@Composable
internal fun PuzzleFullScreen() {
    val view = LocalView.current
    DisposableEffect(view) {
        val bars = (view.context as? Activity)?.window?.insetsController
        bars?.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars?.hide(WindowInsets.Type.systemBars())
        fullScreenUsers++
        // при переходе между экранами головоломок новый экран уже скрыл панели
        onDispose { if (--fullScreenUsers == 0) bars?.show(WindowInsets.Type.systemBars()) }
    }
}

private var fullScreenUsers = 0

/** Боковая грань объёмной плитки: слои от тёмного низа к более светлому верху. */
internal fun DrawScope.tileSide(color: Color, at: Offset, size: Size, round: CornerRadius, depth: Float) {
    drawRoundRect(Color.Black.copy(alpha = 0.4f), at + Offset(0f, depth * 1.6f), size, round)
    for (i in 6 downTo 1) drawRoundRect(lerp(color, Color.Black, 0.25f + i * 0.08f), at + Offset(0f, depth * i / 6f), size, round)
}
