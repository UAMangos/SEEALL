package com.invisible.app.ui.screens

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.invisible.app.ui.theme.BodyStyle
import kotlinx.coroutines.delay

/** Общий звук, первые подсказки и рекорды по времени трёх режимов. */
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

/** Трубки, картина и кубик подряд; время общее, на паузе при сворачивании и после победы. */
@Composable
fun PuzzleMarathonScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var stage by rememberSaveable { mutableIntStateOf(0) }
    var total by rememberSaveable { mutableIntStateOf(0) }
    var done by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(stage, done) {
        if (!done) owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                delay(1000)
                if (PuzzleStore.seen(context, listOf("pipes", "picture", "cube")[stage])) total++
            }
        }
    }
    val solved: () -> Unit = {
        done = true
        if (stage == 2) {
            val p = context.getSharedPreferences("puzzles", Context.MODE_PRIVATE)
            val old = p.getInt("marathon", 0)
            if (old == 0 || total < old) p.edit().putInt("marathon", total).apply()
        }
    }
    Box(Modifier.fillMaxSize()) {
        key(stage) {
            when (stage) {
                0 -> PipesPuzzleScreen(onBack, solved)
                1 -> PicturePuzzleScreen(onBack, solved)
                else -> CubePuzzleScreen(onBack, solved)
            }
        }
        Box(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 12.dp)) {
            val clock = "%d:%02d".format(total / 60, total % 60)
            if (!done) Text("Марафон ${stage + 1}/3 · $clock", style = BodyStyle.copy(color = Color(0xFFFF4FD8)))
            else RelaxButton(if (stage < 2) "Дальше ›  $clock" else "Финиш $clock · ещё раз", Color(0xFFFF4FD8)) {
                if (stage < 2) stage++ else { stage = 0; total = 0 }
                done = false
            }
        }
    }
}
