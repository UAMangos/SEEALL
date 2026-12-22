package com.invisible.app.ui.screens

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.cos
import kotlin.math.sin

private val PICTURES = mapOf(
    "Сколько месяцев в году имеют 28 дней?" to "📅",
    "У фермера было 17 овец. Все, кроме девяти, убежали. Сколько осталось?" to "🐑",
    "Сколько раз можно вычесть 5 из 25?" to "➖",
    "У отца Мэри пять дочерей: Чача, Чече, Чичи, Чочо. Как зовут пятую?" to "👧",
    "Петух снёс яйцо на крыше. В какую сторону оно покатится?" to "🐓",
    "Горело семь свечей, три задули. Сколько свечей останется к утру?" to "🕯️",
    "В тёмной комнате свеча, лампа и печь, а спичка одна. Что зажечь первым?" to "🌑",
    "Что тяжелее: килограмм ваты или килограмм гвоздей?" to "⚖️",
    "Продолжите ряд: 2, 6, 12, 20, 30…" to "🔢",
    "Кирпич весит килограмм и ещё полкирпича. Сколько весит кирпич?" to "🧱",
    "Улитка днём поднимается по столбу на 3 м, ночью сползает на 2 м. Высота 10 м. На какой день она долезет?" to "🐌",
    "Сколько раз цифра 9 встречается в числах от 1 до 100?" to "9️⃣",
    "Бутылка с пробкой стоят 11 монет, бутылка на 10 монет дороже пробки. Сколько стоит пробка?" to "🍾",
    "Три кошки ловят трёх мышей за три минуты. Сколько кошек поймают 100 мышей за 100 минут?" to "🐱",
    "Половина от половины числа равна 5. Что это за число?" to "➗",
    "В комнате четыре угла, в каждом сидит кот и видит трёх других. Сколько котов?" to "📦",
    "Что тает тем быстрее, чем дольше на него смотришь?" to "👀",
    "Где друзей тысяча, а помочь с переездом некому?" to "👥",
    "Клавиш много, а ни один замок не открывают. Что это?" to "🔐",
    "Какое облако хранит твои фото и не проливается дождём?" to "☁️",
    "Кто знает все дороги, но сам никуда не ходит?" to "🗺️",
    "Робот просит доказать, что ты не робот. Как его зовут?" to "🤖",
    "Что остаётся в сети после каждого шага и плохо стирается?" to "👣",
    "Что гости спрашивают раньше, чем «как дела»?" to "🎉",
    "Что можно увидеть с закрытыми глазами?" to "😌",
    "Где есть города без домов и реки без воды?" to "🏙️",
    "Что всегда впереди, но увидеть его нельзя?" to "🔭",
    "Что становится тем больше, чем больше из него берут?" to "⛏️",
    "Что становится мокрее, пока сушит?" to "💧",
    "Что принадлежит тебе, но другие пользуются им чаще?" to "🏷️",
    "Что можно нарушить, даже не прикоснувшись?" to "🤫",
    "Что объезжает весь мир, оставаясь в углу?" to "🌍"
)

private val ORBIT = arrayOf(Color(0xFFFF4D8D), Color(0xFFFFC34D), Color(0xFF4DFFB0), Color(0xFF4DD8FF), Color(0xFFB28DFF))

/** Живая картинка загадки: парит, качается и крутится при открытии ответа. */
@Composable
internal fun RiddleArt(question: String, accent: Color, revealed: Boolean, time: () -> Float) {
    val picture = PICTURES[question] ?: return
    val turn by animateFloatAsState(
        if (revealed) 1f else 0f,
        spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessVeryLow),
        label = "turn"
    )
    Box(
        Modifier.size(120.dp).drawBehind {
            val t = time()
            drawCircle(accent.copy(alpha = 0.14f), size.minDimension * (0.40f + 0.05f * sin(t * 2f)))
            for (i in 0 until 10) {
                val angle = t * 0.8f + i * 0.628f
                val radius = size.minDimension * (0.46f + 0.05f * sin(t * 3f + i))
                val at = Offset(center.x + cos(angle) * radius, center.y + sin(angle) * radius)
                drawCircle(ORBIT[i % ORBIT.size], (2.5f + 1.5f * sin(t * 4f + i)).dp.toPx(), at, blendMode = BlendMode.Plus)
            }
        },
        contentAlignment = Alignment.Center
    ) {
        Text(
            picture,
            fontSize = 60.sp,
            modifier = Modifier.graphicsLayer {
                val t = time()
                translationY = sin(t * 1.8f) * 6.dp.toPx()
                rotationZ = sin(t * 1.2f) * 8f
                rotationY = turn * 360f
                scaleX = 1f + 0.05f * sin(t * 2.4f)
                scaleY = scaleX
            }
        )
    }
}
