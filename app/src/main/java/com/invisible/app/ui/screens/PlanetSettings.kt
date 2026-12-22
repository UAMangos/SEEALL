package com.invisible.app.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.invisible.app.ui.theme.BodyStyle
import com.invisible.app.ui.theme.NeonCyan

private val SOON_LAYERS = listOf("полезные ископаемые", "страны по населению")

private val VIEW_TIMES = listOf(5 to "5 с", 10 to "10 с", 20 to "20 с", 0 to "не прятать")

/** Окно «настройки» расширенного режима «Планеты». viewSec = 0 означает «не прятать и не возвращать». */
@Composable
internal fun PlanetSettingsDialog(
    orthodrome: Boolean,
    distance: Boolean,
    card: Boolean,
    viewSec: Int,
    tapSelect: Boolean,
    layer: Int,
    onTapSelect: (Boolean) -> Unit,
    onLayer: (Int) -> Unit,
    onOrthodrome: (Boolean) -> Unit,
    onDistance: (Boolean) -> Unit,
    onCard: (Boolean) -> Unit,
    onViewSec: (Int) -> Unit,
    onClose: () -> Unit
) {
    val shape = RoundedCornerShape(22.dp)
    Dialog(onDismissRequest = onClose) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(Brush.verticalGradient(listOf(Color(0xFF101B33), Color(0xFF060A14))))
                .border(1.2.dp, NeonCyan.copy(alpha = 0.6f), shape)
                .verticalScroll(rememberScrollState())
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("настройки", style = BodyStyle.copy(color = NeonCyan, fontSize = 20.sp, fontWeight = FontWeight.Bold), modifier = Modifier.weight(1f))
                Text("✕", style = BodyStyle.copy(color = Color.White.copy(alpha = 0.7f), fontSize = 20.sp), modifier = Modifier.clickable(onClick = onClose).padding(10.dp))
            }
            SwitchRow("показывать ортодромию", orthodrome) { onOrthodrome(!orthodrome) }
            SwitchRow("расстояние до выбранной точки", distance) { onDistance(!distance) }
            SwitchRow("плашка внизу", card) { onCard(!card) }
            SwitchRow("выбирать касанием по глобусу", tapSelect) { onTapSelect(!tapSelect) }
            Label("время просмотра")
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                VIEW_TIMES.forEach { (sec, name) -> RelaxChip(name, sec == viewSec, NeonCyan) { onViewSec(sec) } }
            }
            Label("слои")
            GEO_LAYERS.forEachIndexed { i, l -> SwitchRow(l.title, layer == i + 1) { onLayer(if (layer == i + 1) 0 else i + 1) } }
            SOON_LAYERS.forEach { SwitchRow("$it · скоро", false, enabled = false) {} }
        }
    }
}

@Composable
private fun Label(text: String) {
    Text(text, style = BodyStyle.copy(color = NeonCyan.copy(alpha = 0.8f), fontSize = 13.sp), modifier = Modifier.padding(top = 10.dp, bottom = 2.dp))
}

@Composable
private fun SwitchRow(title: String, on: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    val knob by animateDpAsState(if (on) 27.dp else 3.dp, label = "knob")
    val track by animateColorAsState(if (on) NeonCyan.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.10f), label = "track")
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            title,
            style = BodyStyle.copy(color = Color.White.copy(alpha = if (enabled) 1f else 0.4f), fontSize = 15.sp),
            modifier = Modifier.weight(1f).padding(end = 10.dp)
        )
        Box(
            Modifier
                .size(width = 54.dp, height = 30.dp)
                .clip(CircleShape)
                .background(track)
                .border(1.dp, NeonCyan.copy(alpha = if (on) 1f else 0.3f), CircleShape)
        ) {
            Box(
                Modifier
                    .offset(x = knob, y = 3.dp)
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(Brush.verticalGradient(if (on) listOf(Color.White, NeonCyan) else listOf(Color(0xFF9AA4B8), Color(0xFF4A5266))))
            )
        }
    }
}
