package com.invisible.app.ui.screens

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.invisible.app.ui.theme.BodyStyle
import com.invisible.app.ui.theme.CaptionStyle
import com.invisible.app.ui.theme.NeonAmber
import com.invisible.app.ui.theme.neonColor
import java.util.Calendar

/** body — основной текст, extra — автор (цитаты, смешное) или ответ (загадки). */
private class Wise(val body: String, val extra: String)

private class WiseTab(val key: String, val title: String, val items: List<Wise>, val hasAnswer: Boolean)

private val QUOTES = listOf(
    Wise("Путь в тысячу ли начинается с первого шага.", "Лао-цзы"),
    Wise("Воображение важнее знания.", "Альберт Эйнштейн"),
    Wise("Красота спасёт мир.", "Ф. М. Достоевский"),
    Wise("Всё течёт, всё меняется.", "Гераклит"),
    Wise("Человек рождён для счастья, как птица для полёта.", "В. Г. Короленко"),
    Wise("Единственный способ делать великие дела — любить то, что делаешь.", "Стив Джобс"),
    Wise("Я знаю, что ничего не знаю.", "Сократ"),
    Wise("Мы то, что мы постоянно делаем.", "Уилл Дюрант"),
    Wise("Не бойся медленно идти, бойся стоять на месте.", "китайская пословица"),
    Wise("Дорогу осилит идущий.", "народная мудрость"),
    Wise("Терпение и труд всё перетрут.", "народная мудрость"),
    Wise("Тише едешь — дальше будешь.", "народная мудрость"),
    Wise("Лучшее — враг хорошего.", "Вольтер"),
    Wise("Счастье — это когда тебя понимают.", "фильм «Доживём до понедельника»")
)

private val FACTS = listOf(
    Wise("Земля: свет от Солнца добирается до нас примерно за 8 минут 20 секунд.", "Земля"),
    Wise("Земля: если мерить от подножия на дне океана, самая высокая гора — Мауна-Кеа, около 10 200 метров.", "Земля"),
    Wise("Земля: самая глубокая точка океана — впадина Челленджера в Марианском жёлобе, около 10 900 метров.", "Земля"),
    Wise("Вода: около 71% поверхности Земли покрыто водой.", "Вода"),
    Wise("Вода: лёд легче воды, поэтому водоёмы замерзают сверху, и под льдом зимой сохраняется жизнь.", "Вода"),
    Wise("Вода: в Байкале около пятой части мировых запасов поверхностной пресной воды.", "Вода"),
    Wise("Человек: сердце сокращается примерно 100 тысяч раз в сутки.", "Человек"),
    Wise("Человек: отпечатки пальцев формируются до рождения и не повторяются, даже у близнецов.", "Человек"),
    Wise("Человек: у взрослого около 206 костей, а у новорождённого примерно 300.", "Человек"),
    Wise("Животные: у осьминога три сердца.", "Животные"),
    Wise("Животные: у жирафа и у человека одинаковое число шейных позвонков — семь.", "Животные"),
    Wise("Животные: сова не вращает глазами, зато поворачивает голову примерно на 270 градусов.", "Животные")
)

private val RIDDLES = listOf(
    Wise("Не лает, не кусает, а в дом не пускает.", "Замок"),
    Wise("Зимой и летом одним цветом.", "Ёлка"),
    Wise("Без окон, без дверей полна горница людей.", "Огурец"),
    Wise("Сидит дед, во сто шуб одет; кто его раздевает, тот слёзы проливает.", "Лук"),
    Wise("Что можно увидеть с закрытыми глазами?", "Сон"),
    Wise("Чем больше из неё берёшь, тем больше она становится.", "Яма"),
    Wise("Висит груша — нельзя скушать.", "Лампочка"),
    Wise("Два брюшка, четыре ушка.", "Подушка"),
    Wise("Всегда во рту, а не проглотишь.", "Язык")
)

private val FUNNY = listOf(
    Wise("Хочешь быть счастливым — будь им.", "Козьма Прутков"),
    Wise("Бдительность — наше всё!", "Козьма Прутков"),
    Wise("Никто не обнимет необъятное.", "Козьма Прутков"),
    Wise("Никогда не откладывай на завтра то, что можно сделать послезавтра.", "приписывают Марку Твену"),
    Wise("Работа не волк — в лес не убежит.", "народное"),
    Wise("Если долго мучиться, что-нибудь получится.", "народное"),
    Wise("Я не ленивый, я в режиме энергосбережения.", "интернет-шутка"),
    Wise("Утро не бывает добрым, пока не выпит кофе.", "интернет-шутка")
)

private val TABS = listOf(
    WiseTab("q", "Цитаты", QUOTES, false),
    WiseTab("f", "Факты", FACTS, false),
    WiseTab("r", "Загадки", RIDDLES, true),
    WiseTab("s", "Смешное", FUNNY, false)
)

private fun favPrefs(context: Context) = context.getSharedPreferences("relax_wisdom", Context.MODE_PRIVATE)

@Composable
fun RelaxWisdomScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val accent = NeonAmber
    var tab by remember { mutableIntStateOf(0) }
    val favs = remember { mutableStateListOf<String>().also { it.addAll(favPrefs(context).getStringSet("fav", emptySet()) ?: emptySet()) } }
    val dayIdx = remember { Calendar.getInstance().get(Calendar.DAY_OF_YEAR) }
    val today = QUOTES[dayIdx % QUOTES.size]

    fun toggleFav(id: String) {
        if (favs.contains(id)) favs.remove(id) else favs.add(id)
        favPrefs(context).edit().putStringSet("fav", favs.toSet()).apply()
    }

    RelaxFrame(title = "Мудрость", onBack = onBack, accent = accent) {
        Column(
            Modifier
                .fillMaxSize()
                .navigationBarsPadding()
                .padding(top = 96.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // фраза дня
            Column(
                Modifier
                    .padding(horizontal = 18.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(accent.copy(alpha = 0.10f))
                    .border(1.dp, accent.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                    .padding(14.dp)
            ) {
                Text("Фраза дня", style = CaptionStyle.copy(color = accent, fontSize = 12.sp, fontWeight = FontWeight.Bold))
                Text(
                    "«${today.body}»  — ${today.extra}",
                    style = BodyStyle.copy(color = Color.White, fontSize = 15.sp),
                    modifier = Modifier.padding(top = 4.dp)
                )
            }

            Row(
                Modifier.padding(horizontal = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TABS.forEachIndexed { i, t -> RelaxChip(t.title, i == tab, accent) { tab = i } }
            }

            key(tab) {
                val cur = TABS[tab]
                val pager = rememberPagerState(pageCount = { cur.items.size })
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    HorizontalPager(
                        state = pager,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 24.dp),
                        pageSpacing = 14.dp
                    ) { page ->
                        val item = cur.items[page]
                        val id = "${cur.key}$page"
                        var revealed by remember(id) { mutableStateOf(false) }
                        val col = neonColor(page * 0.11f)
                        val shape = RoundedCornerShape(22.dp)
                        Box(
                            Modifier
                                .fillMaxSize()
                                .clip(shape)
                                .background(Brush.verticalGradient(listOf(lerp(Color(0xFF0B1120), col, 0.22f), Color(0xFF070C18))))
                                .border(1.dp, col.copy(alpha = 0.6f), shape)
                                .clickable { if (cur.hasAnswer) revealed = !revealed }
                                .padding(22.dp)
                        ) {
                            Column(
                                Modifier.align(Alignment.Center),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                Text(
                                    item.body,
                                    style = BodyStyle.copy(color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold),
                                    textAlign = TextAlign.Center
                                )
                                if (cur.hasAnswer) {
                                    Text(
                                        if (revealed) "Ответ: ${item.extra}" else "Нажми, чтобы увидеть ответ",
                                        style = BodyStyle.copy(color = if (revealed) col else Color.White.copy(alpha = 0.5f), fontSize = 16.sp),
                                        textAlign = TextAlign.Center
                                    )
                                } else if (cur.key == "q" || cur.key == "s") {
                                    Text(
                                        "— ${item.extra}",
                                        style = CaptionStyle.copy(color = col, fontSize = 15.sp),
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                            val isFav = favs.contains(id)
                            Text(
                                if (isFav) "♥" else "♡",
                                style = BodyStyle.copy(color = if (isFav) Color(0xFFFF4D8D) else Color.White.copy(alpha = 0.6f), fontSize = 28.sp),
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .clickable { toggleFav(id) }
                                    .padding(8.dp)
                            )
                        }
                    }
                    Text(
                        "${pager.currentPage + 1} / ${cur.items.size}",
                        style = CaptionStyle.copy(color = Color.White.copy(alpha = 0.5f), fontSize = 13.sp),
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    )
                }
            }
        }
    }
}
