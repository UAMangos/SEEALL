package com.invisible.app.ui.screens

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
