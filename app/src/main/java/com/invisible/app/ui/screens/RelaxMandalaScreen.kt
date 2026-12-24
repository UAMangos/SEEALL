package com.invisible.app.ui.screens

import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.draw.clipToBounds
import com.invisible.app.ui.components.Neon3DButton
import androidx.compose.ui.unit.sp
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.foundation.background
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.lerp
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.invisible.app.ui.theme.BodyStyle
import com.invisible.app.ui.theme.neonColor
import kotlin.math.abs
import kotlin.math.cos
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.BlendMode
import kotlin.math.sin

private class Ink(val color: Color, val width: Float, var effect: Int) { val pts = ArrayList<Offset>() }

private val MOTIONS = listOf(1 to "молния", 2 to "спираль", 3 to "огонь", 4 to "комета", 5 to "сияние", 7 to "радуга", 11 to "вода", 12 to "дым")
private val WIDTHS = listOf(1.2f, 2.5f, 5f, 9f)
private val WIDTH_NAMES = listOf("тонкая", "средняя", "толстая", "жирная")
internal val INKS = listOf(Color(0xFF00F3FF), Color(0xFFFF4FD8), Color(0xFF7CFF6B), Color(0xFFFFD54A), Color.White,
    Color(0xFFFF8A2D), Color(0xFFFF3B5C), Color(0xFFB66CFF), Color(0xFF3D7BFF))
private val INK_NAMES = listOf("голубой", "розовый", "зелёный", "жёлтый", "белый", "оранжевый", "красный", "фиолетовый", "синий")
private fun DrawScope.neon(path: Path, color: Color, core: Float, glow: Float = 1f) {
    fun line(w: Float, c: Color) = drawPath(path, c, style = Stroke(w.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round), blendMode = BlendMode.Plus)
    line(core * 7f, color.copy(alpha = 0.06f * glow))
    line(core * 4.2f, color.copy(alpha = 0.12f * glow))
    line(core * 2.3f, color.copy(alpha = 0.28f * glow))
    line(core, color.copy(alpha = minOf(1f, glow)))
    line(core * 0.35f, Color.White.copy(alpha = 0.6f * minOf(1f, glow)))
}

/** Псевдослучайное число 0..1 без создания объектов. */
private fun noise(i: Int): Float {
    var x = i * 374761393 + 668265263
    x = (x xor (x ushr 13)) * 1274126177
    return ((x xor (x ushr 16)) and 0xFFFF) / 65535f
}

/** Один штрих со своим эффектом; n — номер штриха, t — время в секундах. */
private fun DrawScope.stroke(ink: Ink, n: Int, t: Float, path: Path) {
    val pts = ink.pts
    val last = pts.size - 1
    val d = 1.dp.toPx()
    val w = ink.width
    val effect = ink.effect
    val color = ink.color
    /** Плавная кривая по точкам, сдвинутым поперёк линии на shift(i) пикселей. */
    fun build(shift: (Int) -> Float) {
        path.reset()
        var px = 0f
        var py = 0f
        for (i in 0..last) {
            val a = pts[maxOf(0, i - 1)]
            val b = pts[minOf(last, i + 1)]
            val len = (b - a).getDistance().coerceAtLeast(1f)
            val s = shift(i)
            val x = pts[i].x - (b.y - a.y) / len * s
            val y = pts[i].y + (b.x - a.x) / len * s
            if (i == 0) path.moveTo(x, y) else path.quadraticTo(px, py, (px + x) / 2f, (py + y) / 2f)
            px = x
            py = y
        }
        path.lineTo(px + 0.1f, py)
    }
    /** Точка на линии в дробной позиции: движение без рывков. */
    fun along(pos: Float): Offset {
        val p = pos.coerceIn(0f, last.toFloat())
        val i = p.toInt()
        val a = pts[i]
        return a + (pts[minOf(last, i + 1)] - a) * (p - i)
    }
    fun spot(at: Offset, r: Float, c: Color, a: Float) {
        drawCircle(c.copy(alpha = a * 0.12f), r * 4.5f, at, blendMode = BlendMode.Plus)
        drawCircle(c.copy(alpha = a * 0.3f), r * 2.2f, at, blendMode = BlendMode.Plus)
        drawCircle(c.copy(alpha = a), r, at, blendMode = BlendMode.Plus)
    }
    when (effect) {
        0 -> stream(pts, color, w, n, t)
        1 -> {
            val time = t * 11f
            val frame = time.toInt()
            val f = (time - frame).let { it * it * (3f - 2f * it) }
            // разряд плавно перетекает из одной формы в другую
            fun jolt(i: Int, seed: Int): Float {
                val a = noise(i * 31 + frame * 7919 + seed)
                val b = noise(i * 31 + (frame + 1) * 7919 + seed)
                return (a + (b - a) * f - 0.5f) * 18f * d
            }
            val flash = 0.75f + 0.25f * sin(t * 23f + n) * sin(t * 7f)
            build { jolt(it, n) }
            neon(path, color, w, flash)
            for (k in 1..2) {
                build { jolt(it, n + 99 * k) * (1.4f + 0.5f * k) }
                drawPath(path, lerp(color, Color.White, 0.6f).copy(alpha = 0.45f / k), style = Stroke(maxOf(1f, w * 0.3f * d)), blendMode = BlendMode.Plus)
            }
            strikes(pts, color, w, n, t)
            spot(pts[0], (w + 2f) * d, Color.White, 0.6f * flash)
            spot(pts[last], (w + 2f) * d, Color.White, 0.6f * flash)
        }
        2 -> helix(pts, color, neonColor(n * 0.2f + 0.5f), w, t)
        3 -> fire(pts, w, n, t)
        4 -> comet(pts, color, w, n, t)
        5 -> aurora(pts, color, w, n, t)
        6 -> particles(pts, color, w, n, t, Matter.DUST)
        7 -> rainbow(pts, w, n, t)
        8 -> pulse(pts, color, w, n, t)
        9 -> { build { 0f }; neon(path, color, w) }
        11 -> { build { 0f }; neon(path, color, w * 0.4f, 0.35f); particles(pts, Color(0xFF39B8FF), w, n, t, Matter.WATER) }
        12 -> particles(pts, lerp(color, Color(0xFF8C93A3), 0.75f), w, n, t, Matter.SMOKE)
        13 -> particles(pts, color, w, n, t, Matter.PLASMA)
        else -> {
            build { 0f }
            drawPath(path, color, style = Stroke((w * d).coerceAtLeast(d), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

@Composable
fun RelaxMandalaScreen(onBack: () -> Unit) {
    val lines = remember { ArrayList<Ink>() }
    var version by remember { mutableIntStateOf(0) }
    var color by remember { mutableStateOf(INKS[0]) }
    var effect by remember { mutableIntStateOf(-1) }
    var width by remember { mutableIntStateOf(1) }
    var full by remember { mutableStateOf(false) }

    var menu by remember { mutableStateOf(false) }
    var group by remember { mutableIntStateOf(-1) }

    val board: @Composable (Modifier) -> Unit = { modifier ->
        val time = rememberRelaxTime()
        val path = remember { Path() }
        Box(modifier) {
            Canvas(Modifier.fillMaxSize().clipToBounds().pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    menu = false // начали рисовать: меню убирается само
                    val ink = Ink(color, WIDTHS[width], effect).also { it.pts.add(down.position); lines.add(it) }
                    version++
                    drag(down.id) {
                        if ((it.position - ink.pts.last()).getDistance() > 4.dp.toPx()) { ink.pts.add(it.position); version++ }
                        it.consume()
                    }
                }
            }) {
                version
                val t = time.value
                lines.forEachIndexed { n, ink -> stroke(ink, n, t, path) }
            }
            Column(
                Modifier.align(Alignment.TopEnd).padding(8.dp),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Neon3DButton(
                    color = INKS[0], onClick = { menu = !menu }, depth = 4.dp, cornerRadius = 12.dp,
                    horizontalPadding = 12.dp, verticalPadding = 7.dp
                ) { Text(if (menu) "✕ закрыть" else "☰ меню", color = Color.White, fontSize = 13.sp, maxLines = 1) }
                if (menu) Column(
                    Modifier.width(210.dp).weight(1f, fill = false)
                        .background(Color(0xF00A1122), RoundedCornerShape(16.dp))
                        .verticalScroll(rememberScrollState()).padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    fun toggle(i: Int) { group = if (group == i) -1 else i }
                    val motion = MOTIONS.indexOfFirst { it.first == effect }

                    Group("цвет", INK_NAMES.getOrElse(INKS.indexOf(color)) { "" }, color, group == 0, { toggle(0) }) {
                        INKS.forEachIndexed { i, c -> Item(INK_NAMES[i], c == color, c, dot = true) { color = c } }
                    }
                    Group("толщина", WIDTH_NAMES[width], INKS[3], group == 1, { toggle(1) }) {
                        WIDTH_NAMES.forEachIndexed { i, name -> Item(name, i == width, INKS[3]) { width = i } }
                    }
                    Group("эффект", if (motion >= 0) MOTIONS[motion].second else "без эффекта", INKS[2], group == 2, { toggle(2) }) {
                        Item("без эффекта", effect == -1, INKS[2]) { effect = -1 }
                        MOTIONS.forEach { (id, name) -> Item(name, effect == id, INKS[2]) { effect = id } }
                        Item("убрать со всего рисунка", false, INKS[3]) {
                            effect = -1; lines.forEach { it.effect = -1 }; version++
                        }
                    }
                    Group("рисунок", "отмена, очистка", INKS[1], group == 3, { toggle(3) }) {
                        Item("отменить штрих", false, INKS[0]) { lines.removeLastOrNull(); version++ }
                        Item("очистить всё", false, INKS[1]) { lines.clear(); version++; menu = false }
                    }
                    Item(if (full) "свернуть экран" else "⛶ весь экран", false, INKS[2]) { full = !full; menu = false }
                }
            }
        }
    }

    RelaxFrame(title = "", onBack = onBack, accent = INKS[1]) {
        if (!full) board(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(top = 80.dp))
    }
    if (full) Dialog(
        onDismissRequest = { full = false },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        board(Modifier.fillMaxSize().background(Color(0xFF050814)).statusBarsPadding().navigationBarsPadding())
    }
}

/** Список вариантов прямо в панели; повторное нажатие на эффект выключает его. */
@Composable
internal fun Section(title: String, options: List<String>, selected: Int, color: Color, onPick: (Int) -> Unit) {
    Text(title, color = color, fontSize = 12.sp, modifier = Modifier.padding(start = 10.dp, top = 6.dp))
    options.forEachIndexed { i, name ->
        Text(
            name, color = Color.White, fontSize = 14.sp, maxLines = 1,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                .background(if (i == selected) color.copy(alpha = 0.35f) else Color.Transparent)
                .clickable { onPick(i) }.padding(horizontal = 10.dp, vertical = 8.dp)
        )
    }
}

/** Кнопка «настройки» как в «Планете»: открывает боковую панель. */
@Composable
internal fun BoxScope.SidePanel(content: @Composable ColumnScope.() -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column(Modifier.align(Alignment.TopEnd).padding(8.dp), horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Neon3DButton(
            color = INKS[0], onClick = { open = !open }, depth = 4.dp, cornerRadius = 12.dp,
            horizontalPadding = 12.dp, verticalPadding = 7.dp
        ) { Text(if (open) "закрыть" else "настройки", color = Color.White, fontSize = 13.sp, maxLines = 1) }
        if (open) Column(
            Modifier.width(190.dp).weight(1f, fill = false).background(Color(0xE60A1122), RoundedCornerShape(16.dp))
                .verticalScroll(rememberScrollState()).padding(8.dp),
            content = content
        )
    }
}

/** Выпадающий раздел меню: в заголовке видно, что выбрано сейчас. */
@Composable
private fun Group(title: String, value: String, color: Color, open: Boolean, onToggle: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().background(Color.White.copy(alpha = 0.06f), RoundedCornerShape(12.dp))) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onToggle)
                .padding(horizontal = 10.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, color = color, fontSize = 12.sp, maxLines = 1)
                Text(value, color = Color.White, fontSize = 14.sp, maxLines = 1)
            }
            Text(if (open) "▲" else "▼", color = color, fontSize = 11.sp)
        }
        if (open) Column(Modifier.padding(start = 4.dp, end = 4.dp, bottom = 4.dp), content = content)
    }
}

@Composable
private fun Item(name: String, selected: Boolean, color: Color, dot: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
            .background(if (selected) color.copy(alpha = 0.3f) else Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (dot) Box(Modifier.padding(end = 8.dp).size(14.dp).background(color, CircleShape))
        Text(name, color = Color.White, fontSize = 14.sp, maxLines = 1)
    }
}
