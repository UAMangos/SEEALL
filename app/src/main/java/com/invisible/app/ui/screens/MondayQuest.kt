package com.invisible.app.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.invisible.app.ui.theme.BodyStyle
import kotlinx.coroutines.delay

internal const val STORY = "4 января 2027, понедельник. Будильник отключён ночью. Кем? " +
    "В 9:00 нейросеть займёт твоё место на работе, если ты не явишься лично."

internal val ACT_GOALS = listOf(
    "Акт 1/4. Собери 6 доказательств, что ты человек",
    "Акт 2/4. Умный замок взбунтовался: найди 4 записки",
    "Акт 3/4. Уговори кофеварку: повтори её сигналы",
    "Акт 4/4. Капча от нейросети-начальника"
)

/** Записки с цифрами кода: комната и место. Порядковый номер показан точками. */
internal val NOTES = listOf(
    Room.KITCHEN to (12f to 66f), Room.KITCHEN to (48f to 82f),
    Room.KITCHEN to (88f to 110f), Room.KITCHEN to (62f to 146f)
)

/** Злая подсказка: где искать вещь. */
internal fun evilHint(thing: Lost, room: Room, spot: Spot): String {
    val side = if (spot.x < 35f) "слева" else if (spot.x > 65f) "справа" else "посередине"
    val height = if (spot.y < 40f) "вверху" else if (spot.y > 90f) "внизу" else "на уровне твоих амбиций"
    val lock = when (spot.door?.needs) {
        Tool.SAUSAGE -> ""
        Tool.KEY -> " Нужен ключик, гений."
        Tool.FLASHLIGHT -> " Захвати фонарик, там темно, как в твоих планах."
        null -> if (spot.door != null) " И да, придётся что-то открыть. Руками." else ""
    }
    val joke = listOf("Даже кот уже нашёл бы.", "Нейросеть справилась бы за миллисекунду.",
        "Эволюция старалась зря.", "Запиши это в резюме: не видит дальше носа.").random()
    return "Пропажа: ${thing.title}. Комната: ${room.title}, $height $side.$lock $joke"
}

private class Question(val text: String, val answers: List<String>, val right: Int)

private val CAPTCHA = listOf(
    Question("Сколько будильников нужно человеку?", listOf("Один", "Семь, и все мимо", "Ноль, я сервер"), 1),
    Question("Что значит «буду через 5 минут»?", listOf("300 секунд", "Ещё не вышел", "Ошибка 404"), 1),
    Question("Что ты чувствуешь в понедельник?", listOf("Прилив сил", "Оптимизацию", "Ничего цензурного"), 2),
    Question("Кто ночью отключил будильник?", listOf("Нейросеть", "Кот. За подписку на колбасу", "Жена"), 1),
    Question("Отчёт нужен ещё вчера. Твои действия?", listOf("Изобрести машину времени", "Сделать вид, что отправил", "Сгенерировать 900 страниц"), 1)
)

private val PADS = listOf("☕" to Color(0xFFFFB347), "🥛" to Color(0xFF9CDCFF), "🍬" to Color(0xFFFF6FD8), "🔥" to Color(0xFFFF6B5E))

@Composable
private fun Panel(title: String, content: @Composable ColumnScope.() -> Unit) {
    val appear = remember { Animatable(0.7f) }
    LaunchedEffect(Unit) { appear.animateTo(1f, spring(dampingRatio = 0.45f)) }
    Column(
        Modifier.fillMaxSize()
            .graphicsLayer { scaleX = appear.value; scaleY = appear.value }
            .background(Color(0xF2140B2E))
            .pointerInput(Unit) { detectTapGestures { } }
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically)
    ) {
        Text(title, style = BodyStyle.copy(color = Color.White, fontSize = 18.sp, textAlign = TextAlign.Center))
        content()
    }
}

/** Клавиатура замка. Подвох: код вводится задом наперёд. */
@Composable
internal fun LockPanel(code: String, onWrong: () -> Unit, onOpen: () -> Unit) {
    var typed by remember { mutableStateOf("") }
    Panel("Замок: «Введи код ЗАДОМ НАПЕРЁД. Записки: $code»") {
        Text(typed.padEnd(4, '•'), style = BodyStyle.copy(color = Color(0xFF00F3FF), fontSize = 36.sp))
        (0..9).chunked(5).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { d ->
                    RelaxChip("  $d  ", false, Color(0xFF00F3FF)) {
                        typed += d
                        if (typed.length == 4) {
                            if (typed == code.reversed()) onOpen() else { typed = ""; onWrong() }
                        }
                    }
                }
            }
        }
    }
}

/** Три раунда на память: 3, 4 и 5 сигналов. */
@Composable
internal fun CoffeePanel(onTone: (Int) -> Unit, onWrong: () -> Unit, onDone: () -> Unit) {
    var length by remember { mutableIntStateOf(3) }
    var attempt by remember { mutableIntStateOf(0) }
    var pressed by remember { mutableIntStateOf(0) }
    var lit by remember { mutableIntStateOf(-1) }
    var showing by remember { mutableStateOf(true) }
    val order = remember(length, attempt) { List(length) { PADS.indices.random() } }
    LaunchedEffect(order) {
        showing = true
        pressed = 0
        delay(900)
        order.forEach { lit = it; onTone(it); delay(550); lit = -1; delay(200) }
        showing = false
    }
    Panel("Кофеварка 2027 с подпиской. Раунд ${length - 2}/3\n" + if (showing) "Смотри и запоминай" else "Повторяй!") {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PADS.forEachIndexed { i, (icon, color) ->
                RelaxChip(" $icon ", lit == i, color) {
                    if (!showing) {
                        onTone(i)
                        if (order[pressed] != i) { showing = true; attempt++; onWrong() }
                        else if (++pressed == order.size) {
                            showing = true
                            if (length == 5) onDone() else length++
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun CaptchaPanel(onWrong: () -> Unit, onDone: () -> Unit) {
    var index by remember { mutableIntStateOf(0) }
    val q = CAPTCHA[index]
    Panel("Докажи, что ты человек (${index + 1}/${CAPTCHA.size})\n\n${q.text}") {
        q.answers.forEachIndexed { i, answer ->
            RelaxButton(answer, Color(0xFFFFD54A), Modifier.fillMaxWidth()) {
                if (i != q.right) onWrong()
                else if (index == CAPTCHA.lastIndex) onDone()
                else index++
            }
        }
    }
}

/** Шутки, когда долго нет успехов. */
internal val SLOW_JOKES = listOf(
    "Не торопись. Увольнение подождёт. Хотя нет.",
    "Ты ищешь так медленно, что вещь успела состариться.",
    "Археологи находят быстрее. И у них кисточки.",
    "Может, это не вещь потерялась, а ты?",
    "Нейросеть посмотрела на тебя и перестала бояться конкуренции.",
    "Кот поставил на твой провал три сосиски.",
    "Отличная стратегия: стоять и надеяться.",
    "Жена уже гуглит, можно ли вернуть мужа по гарантии.",
    "В 2027 году роботы летают на Марс. Ты не нашёл носок.",
    "Твой навигатор сказал: дальше без меня."
)

/** Последние 30 секунд: цинично и без жалости. */
internal val FINAL_JOKES = listOf(
    "Всё. Можешь не обуваться, безработным и в тапках хорошо.",
    "Я уже пишу твоё резюме. Пока там только фамилия.",
    "Начальник улыбается. Ты знаешь, что это значит.",
    "Нейросеть выкинула твой кактус. Он не сопротивлялся.",
    "Поздравляю, ты доказал: человека заменить легко.",
    "Паника тебе идёт. Больше тебе ничего не идёт.",
    "Даже будильник рад, что его отключили.",
    "Жена освобождает твою полку. С песней."
)
