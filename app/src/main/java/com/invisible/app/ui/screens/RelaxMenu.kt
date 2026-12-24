package com.invisible.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.unit.sp
import com.invisible.app.ui.components.Neon3DButton

/** Ставит панель слева от кнопки раздела и не даёт ей выйти за экран. */
private object SideOfAnchor : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize
    ) = IntOffset(
        (anchorBounds.left - popupContentSize.width - 16).coerceAtLeast(0),
        anchorBounds.top.coerceAtMost(windowSize.height - popupContentSize.height).coerceAtLeast(0)
    )
}

/** Единое правое меню Relax: после выбора пункта сворачивается. */
internal class RelaxMenu {
    var open by mutableStateOf(false)
    private var group by mutableStateOf("")

    @Composable
    fun Group(title: String, value: String, color: Color, content: @Composable ColumnScope.() -> Unit) {
        val shown = group == title
        Box {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .background(if (shown) color.copy(alpha = 0.25f) else Color.White.copy(alpha = 0.06f))
                    .clickable { group = if (shown) "" else title }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(if (shown) "▶" else "◀", color = color, fontSize = 10.sp, modifier = Modifier.padding(end = 6.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, color = color, fontSize = 12.sp, maxLines = 1)
                    if (value.isNotEmpty()) Text(value, color = Color.White, fontSize = 13.sp, maxLines = 1)
                }
            }
            // список выезжает сбоку, слева от меню
            if (shown) Popup(popupPositionProvider = SideOfAnchor) {
                Column(
                    Modifier.width(170.dp).heightIn(max = 360.dp)
                        .background(Color(0xF50A1122), RoundedCornerShape(16.dp))
                        .border(1.dp, color.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
                        .verticalScroll(rememberScrollState()).padding(6.dp),
                    content = content
                )
            }
        }
    }

    @Composable
    fun Item(name: String, selected: Boolean, color: Color, dot: Boolean = false, onClick: () -> Unit) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                .background(if (selected) color.copy(alpha = 0.3f) else Color.Transparent)
                .clickable { onClick(); open = false }
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (dot) Box(Modifier.padding(end = 8.dp).size(14.dp).background(color, CircleShape))
            Text(name, color = Color.White, fontSize = 14.sp, maxLines = 1)
        }
    }

    /** Ползунок меню не закрывает: значение удобно подбирать. */
    @Composable
    fun Level(name: String, value: Float, range: ClosedFloatingPointRange<Float>, onDone: (Float) -> Unit) {
        var live by remember(value) { mutableFloatStateOf(value) }
        Text(name, color = Color.White, fontSize = 12.sp, modifier = Modifier.padding(start = 10.dp, top = 4.dp))
        Slider(value = live, onValueChange = { live = it }, onValueChangeFinished = { onDone(live) }, valueRange = range)
    }
}

@Composable
internal fun BoxScope.RightMenu(menu: RelaxMenu, content: @Composable RelaxMenu.() -> Unit) {
    Column(
        Modifier.align(Alignment.TopEnd).padding(8.dp),
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Neon3DButton(
            color = INKS[0], onClick = { menu.open = !menu.open }, depth = 4.dp, cornerRadius = 12.dp,
            horizontalPadding = 12.dp, verticalPadding = 7.dp
        ) { Text(if (menu.open) "✕ закрыть" else "☰ меню", color = Color.White, fontSize = 13.sp, maxLines = 1) }
        if (menu.open) Column(
            Modifier.width(140.dp).weight(1f, fill = false)
                .background(Color(0xF00A1122), RoundedCornerShape(16.dp))
                .verticalScroll(rememberScrollState()).padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) { menu.content() }
    }
}
