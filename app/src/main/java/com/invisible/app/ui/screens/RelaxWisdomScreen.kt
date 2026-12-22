package com.invisible.app.ui.screens

import androidx.compose.ui.draw.drawWithContent
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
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
    Wise("Счастье — это когда тебя понимают.", "фильм «Доживём до понедельника»"),
    Wise("Быть или не быть — вот в чём вопрос.", "Уильям Шекспир"),
    Wise("Краткость — сестра таланта.", "А. П. Чехов"),
    Wise("В человеке всё должно быть прекрасно.", "А. П. Чехов"),
    Wise("Познай самого себя.", "надпись в Дельфах"),
    Wise("Мыслю, следовательно, существую.", "Рене Декарт"),
    Wise("Знание — сила.", "Фрэнсис Бэкон"),
    Wise("Повторенье — мать ученья.", "народная мудрость"),
    Wise("Жизнь коротка, искусство вечно.", "Гиппократ"),
    Wise("Зорко одно лишь сердце.", "Антуан де Сент-Экзюпери"),
    Wise("Мы в ответе за тех, кого приручили.", "Антуан де Сент-Экзюпери"),
    Wise("Всё, что нас не убивает, делает нас сильнее.", "Фридрих Ницше"),
    Wise("Век живи — век учись.", "народная мудрость"),
    Wise("Капля камень точит.", "народная мудрость"),
    Wise("Глаза боятся, а руки делают.", "народная мудрость"),
    Wise("Нет ничего постояннее перемен.", "приписывают Гераклиту"),
    Wise("Счастлив тот, кто счастлив у себя дома.", "Лев Толстой")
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
    Wise("Животные: сова не вращает глазами, зато поворачивает голову примерно на 270 градусов.", "Животные"),
    Wise("Космос: сутки на Венере длиннее её года.", "Космос"),
    Wise("Космос: на Луне следы могут сохраняться миллионы лет, там нет ветра.", "Космос"),
    Wise("Космос: средняя плотность Сатурна меньше плотности воды.", "Космос"),
    Wise("Космос: на Марсе закат выглядит голубоватым.", "Космос"),
    Wise("Космос: свет от Луны идёт до нас чуть больше секунды.", "Космос"),
    Wise("Животные: у коал есть отпечатки пальцев, похожие на человеческие.", "Животные"),
    Wise("Животные: каланы иногда держатся за лапы во сне, чтобы не уплыть друг от друга.", "Животные"),
    Wise("Животные: пчёлы сообщают друг другу о цветах танцем.", "Животные"),
    Wise("Животные: синий кит — самое крупное известное животное в истории Земли.", "Животные"),
    Wise("Животные: кожа белого медведя чёрная.", "Животные"),
    Wise("Растения: бамбук некоторых видов растёт почти на метр в сутки.", "Растения"),
    Wise("Растения: банан с точки зрения ботаники — ягода.", "Растения"),
    Wise("Растения: подсолнухи в молодости поворачиваются вслед за солнцем.", "Растения"),
    Wise("Человек: нос способен различать огромное множество запахов.", "Человек"),
    Wise("Человек: мозг тратит около пятой части энергии тела.", "Человек"),
    Wise("История: Оксфордский университет старше государства ацтеков.", "История"),
    Wise("История: Клеопатра жила ближе по времени к высадке на Луну, чем к постройке пирамиды Хеопса.", "История"),
    Wise("Природа: молния в несколько раз горячее поверхности Солнца.", "Природа")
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
    Wise("Всегда во рту, а не проглотишь.", "Язык"),
    Wise("Сто одёжек и все без застёжек.", "Капуста"),
    Wise("Красна девица сидит в темнице, а коса на улице.", "Морковь"),
    Wise("Не ездок, а со шпорами, не сторож, а всех будит.", "Петух"),
    Wise("Что принадлежит вам, но другие пользуются этим чаще?", "Имя"),
    Wise("Идёт, а с места не сходит.", "Часы"),
    Wise("Кто говорит на всех языках?", "Эхо"),
    Wise("Летит без крыльев, плачет без глаз.", "Туча"),
    Wise("Чем она больше сохнет, тем мокрее становится.", "Полотенце"),
    Wise("У него есть шея, но нет головы.", "Бутылка"),
    Wise("Сам алый, сахарный, кафтан зелёный, бархатный.", "Арбуз"),
    Wise("Маленький, удаленький, сквозь землю прошёл, красну шапочку нашёл.", "Гриб"),
    Wise("Что не вместится даже в самую большую кастрюлю?", "Её крышка"),
    Wise("Всегда приходит, но никогда не бывает сегодня.", "Завтра"),
    Wise("Что становится больше, если его перевернуть вверх ногами?", "Число 6"),
    Wise("Зубов много, а ничего не ест.", "Расчёска"),
    Wise("Что можно сломать, даже не прикасаясь?", "Обещание"),
    Wise("У неё есть листья, но она не дерево.", "Книга"),
    Wise("Города есть, а домов нет; реки есть, а воды нет.", "Карта"),
    Wise("Что идёт вверх и вниз, оставаясь на месте?", "Лестница"),
    Wise("Один глаз, один рог, но не носорог.", "Корова из-за угла"),
    Wise("Что всегда впереди, но увидеть нельзя?", "Будущее"),
    Wise("Чем больше делишься, тем быстрее его не остаётся.", "Секрет"),
    Wise("Что проходит сквозь стекло и не разбивает его?", "Свет"),
    Wise("Без рук, без ног, а ворота открывает.", "Ветер"),
    Wise("Какой рукой лучше размешивать чай?", "Лучше ложкой"),
    Wise("Что можно приготовить, но нельзя съесть?", "Уроки"),
    Wise("Чем меньше весит, тем труднее держать долго.", "Дыхание"),
    Wise("Что имеет ключи, но не открывает замков?", "Пианино"),
    Wise("Его ставят, бьют и боятся пропустить, а он не человек.", "Будильник"),
    Wise("Что растёт корнями вверх?", "Сосулька"),
    Wise("Сколько горошин входит в стакан?", "Ни одной, они не ходят"),
    Wise("Что у жирафа есть, а больше ни у кого?", "Жирафята"),
    Wise("Всегда со мной ходит, а в темноте бросает.", "Тень"),
    Wise("Полон дырок, а воду держит.", "Губка"),
    Wise("Чем закончатся и день, и ночь?", "Мягким знаком"),
    Wise("Что можно взять в левую руку, но нельзя в правую?", "Правый локоть"),
    Wise("Его все просят, а получив, прячутся под зонт.", "Дождь"),
    Wise("Разбей меня, и я стану полезнее.", "Яйцо"),
    Wise("Что принадлежит бедным, нужно богатым, а съешь его и умрёшь?", "Ничего"),
    Wise("Говорит без языка, поёт без горла.", "Радио"),
    Wise("Когда черепаха может спрятать голову, а человек нет?", "Когда пришёл счёт за коммуналку")
)

private val JABS = listOf(
    Wise("Ты не ленивый. Ленивые хоть иногда отдыхают от планов.", ""),
    Wise("У тебя отличная память: все обещания помнишь, особенно чужие.", ""),
    Wise("Выглядишь отдохнувшим. Начальству об этом лучше не знать.", ""),
    Wise("Твой внутренний голос тоже иногда просит тишины.", ""),
    Wise("Ты не опаздываешь. Ты даёшь людям время соскучиться.", ""),
    Wise("Спортзал по тебе скучает. Правда, он уже забыл твоё лицо.", ""),
    Wise("Ты многозадачный: одновременно ничего не делаешь в пяти вкладках.", ""),
    Wise("С твоим оптимизмом можно сдавать бутылки, которые ещё полные.", ""),
    Wise("Ты всегда прав. Особенно когда один в комнате.", ""),
    Wise("Диета идёт отлично: холодильник пустеет по расписанию.", ""),
    Wise("Ты быстро учишься. Жаль, что так же быстро забываешь.", ""),
    Wise("Твои планы на год очень хороши. Их и в прошлом году хвалили.", ""),
    Wise("Ты не толстый. Ты просто в расширенной версии.", ""),
    Wise("Твой режим дня держится на честном слове и холодильнике.", ""),
    Wise("Ты так долго выбираешь фильм, что пора снимать свой.", ""),
    Wise("Будильник уже считает ваши отношения токсичными.", ""),
    Wise("Ты не забыл, зачем зашёл на кухню. Ты зашёл за смыслом, а взял сыр.", ""),
    Wise("Твоя сила воли есть. Просто она работает удалённо.", ""),
    Wise("Ты умеешь хранить секреты: сам не помнишь, что рассказали.", ""),
    Wise("Пароль ты меняешь чаще, чем носки для спорта.", ""),
    Wise("Ты не споришь, ты просто долго объясняешь, где все неправы.", ""),
    Wise("Твой чат с самим собой стал самым содержательным.", ""),
    Wise("Ты так экономишь, что кошелёк забыл вкус денег.", ""),
    Wise("Навигатор перестраивает маршрут и тихо вздыхает.", ""),
    Wise("Ты отличный повар: пожарная сигнализация всегда в курсе.", ""),
    Wise("Твоё «уже выхожу» можно выдерживать, как коньяк.", ""),
    Wise("Ты не сидишь в телефоне. Ты в нём живёшь и даже не платишь аренду.", ""),
    Wise("Гантели дома чувствуют себя дверными стопорами.", ""),
    Wise("У тебя есть план Б. Это тот же план А, но с паникой.", ""),
    Wise("Ты читаешь инструкции только после взрыва.", ""),
    Wise("Твоя уверенность опережает знания на два квартала.", ""),
    Wise("Ты ложишься рано. Рано утром.", ""),
    Wise("Растения у тебя дома учатся выживать без надежды.", ""),
    Wise("Ты не споткнулся, ты проверил пол на серьёзность намерений.", ""),
    Wise("Твоё селфи прошло сорок дублей и всё равно сомневается.", ""),
    Wise("Ты помнишь слова песни, но не помнишь, где паспорт.", ""),
    Wise("Ты сам себе психолог. И оба вам не платят.", ""),
    Wise("Твоя уборка начинается с переноса кучи в другое место.", ""),
    Wise("Ты отвечаешь на сообщения мысленно и искренне считаешь это связью.", ""),
    Wise("Даже автозамена устала угадывать, что ты имел в виду.", ""),
    Wise("Ты покупаешь книги с такой скоростью, будто чтение приложат к чеку.", ""),
    Wise("У тебя талант: из пяти минут сделать три часа роликов.", ""),
    Wise("Твой гардероб полон вещей для жизни, которой пока не было.", ""),
    Wise("Ты не упрямый. Ты постоянный в своих заблуждениях.", ""),
    Wise("Пылесос считает тебя легендой: слышал, но не видел в деле.", ""),
    Wise("Ты начинаешь с понедельника так часто, что он просит отгул.", ""),
    Wise("Твои шутки хороши. Особенно та пауза после них.", ""),
    Wise("Ты мастер тайм-менеджмента: время само от тебя уходит.", ""),
    Wise("Кот смотрит на тебя и понимает, кто тут младший сотрудник.", ""),
    Wise("Ты идеален. Осталось предупредить об этом окружающих.", "")
)

private val EVIL = listOf(
    Wise("Всё будет хорошо. Но не у всех и не сразу.", ""),
    Wise("Деньги не главное. Главное сказать это тому, у кого их нет.", ""),
    Wise("Свет в конце тоннеля отключён за неуплату.", ""),
    Wise("Начальник ценит тебя. Примерно по минимальной ставке.", ""),
    Wise("Мечты сбываются. Иногда у соседа.", ""),
    Wise("Не всё потеряно: кое-что ещё можно испортить.", ""),
    Wise("Жизнь даёт второй шанс, чтобы ошибиться увереннее.", ""),
    Wise("Люди тянутся к тебе. Особенно когда им нужно занять.", ""),
    Wise("Время лечит. Но очередь к нему на полгода.", ""),
    Wise("Ты незаменим, пока дело не дошло до отпуска.", ""),
    Wise("Хорошая новость: хуже уже было. Плохая: это была репетиция.", ""),
    Wise("Совесть чиста: ею почти не пользовались.", ""),
    Wise("Ты копишь на мечту. Мечта тем временем подорожала.", ""),
    Wise("Ипотека тебя не бросит. Единственная.", ""),
    Wise("Коллектив тебя запомнит: ты должен был скинуться на торт.", ""),
    Wise("Отпуск покажет, кто ты без работы. Уставший человек без денег.", ""),
    Wise("Ты открыл приложение банка. Смело. Закрывай.", ""),
    Wise("Твой карьерный рост заметен только по давлению.", ""),
    Wise("Молодость не вернуть. Чек за неё тоже.", ""),
    Wise("Корпоратив: раз в год узнать, что начальник тоже танцует плохо.", ""),
    Wise("Ты нужен семье. Особенно там, где что-то течёт.", ""),
    Wise("Будущее светлое. Это горит кредитная история.", ""),
    Wise("Тебя не уволят: такую зарплату никому больше не предложить.", ""),
    Wise("Сорок лет: спина хрустит громче, чем чипсы.", ""),
    Wise("Бывшая счастлива. Да, это проверено, не проверяй.", ""),
    Wise("Ты сам хозяин своей жизни. Жильё, правда, съёмное.", ""),
    Wise("Друзья познаются в переезде. У тебя их ноль.", ""),
    Wise("Диван принял твою форму. Больше её никто не принял.", ""),
    Wise("Брак учит компромиссам: ты неправ, но можешь выбрать, насколько.", ""),
    Wise("Зарплата пришла попрощаться.", ""),
    Wise("Начальник сказал «мы семья». Значит, платить не будут.", ""),
    Wise("Здоровый образ жизни продлевает жизнь. Долги тоже станут длиннее.", ""),
    Wise("Понедельник не злой. Он просто знает, где ты работаешь.", ""),
    Wise("Твой потенциал огромен. Нетронутый, в заводской упаковке.", ""),
    Wise("Всё впереди: пенсия, очереди, анализы.", ""),
    Wise("Ты был звездой. На утреннике.", ""),
    Wise("Совещание могло быть письмом. Ты мог быть отпуском.", ""),
    Wise("Счастье не купить. Но ты и не приценялся, нечем.", ""),
    Wise("Твоё мнение очень важно. Оставайтесь на линии.", ""),
    Wise("Ты ещё молод, говорит тот, кто хочет дать тебе больше работы.", ""),
    Wise("Романтика жива: она спросила пин-код нежным голосом.", ""),
    Wise("Коньяк не решает проблем. Но отчёт тоже не решает.", ""),
    Wise("Тёща желает тебе здоровья: огород сам себя не вскопает.", ""),
    Wise("Ты оставишь след в истории. Браузера.", ""),
    Wise("Не сдавайся: банк ещё на это рассчитывает.", ""),
    Wise("Жизнь как зебра, а у тебя вид сзади.", ""),
    Wise("Тебя любят таким, какой ты есть. Подпись: сервис доставки.", ""),
    Wise("Зато ты честный человек. Воровать всё равно уже нечего.", ""),
    Wise("Кризис среднего возраста отменён: до среднего достатка не дошло.", ""),
    Wise("Выдыхай. Это пока бесплатно.", "")
)

private val DOUBLE = listOf(
    Wise("Размер имеет значение. Особенно у зарплаты.", ""),
    Wise("Главное в отношениях, чтобы обоим хватало. Розеток.", ""),
    Wise("Она сказала «ещё», и он пошёл жарить третью партию блинов.", ""),
    Wise("Долго, нежно и с перерывами: так заряжается старый телефон.", ""),
    Wise("Он обещал удивить её ночью и правда вымыл посуду.", ""),
    Wise("Мужчина в самом расцвете сил: цветёт, но уже не пахнет спортом.", ""),
    Wise("Всё случилось так быстро, что интернет даже не успел отвалиться.", ""),
    Wise("Она любит, когда глубоко. Дайвинг вообще затягивает.", ""),
    Wise("Первый раз всегда страшно. Потом привыкаешь платить налоги.", ""),
    Wise("Лучше синица в руках, чем объяснять, что ты там держал.", ""),
    Wise("Он продержался всю ночь. Отчёт всё равно вернули.", ""),
    Wise("Хочешь, чтобы тебя раздевали глазами? Купи что-то с ценником.", ""),
    Wise("Сначала он не попадал, потом она посветила на замочную скважину.", ""),
    Wise("Она стонала от удовольствия: наконец сняла туфли.", ""),
    Wise("Мы делали это на кухонном столе. Лепили вареники до утра.", ""),
    Wise("Он вошёл без стука, и бухгалтерия потом долго это обсуждала.", ""),
    Wise("Чем дольше трёшь, тем приятнее результат: старая сковорода.", ""),
    Wise("Она прошептала «сильнее», и он докрутил банку.", ""),
    Wise("Вдвоём управились быстрее, чем обычно он один.", ""),
    Wise("Ей нравится, когда он твёрдый. Матрас выбирали вместе.", ""),
    Wise("Он достал его, и все ахнули. Диплом, оказывается, был.", ""),
    Wise("После этого они лежали молча. Шкаф из магазина всё же собран.", ""),
    Wise("Три минуты, и он уже всё. Лапша быстрого приготовления.", ""),
    Wise("Она любит сверху. Верхнюю полку в поезде.", ""),
    Wise("Сосед услышал крики и ритмичный стук: играли в домино.", ""),
    Wise("Он умеет доводить. До белого каления.", ""),
    Wise("Натянул, вставил, подвигал. Шторы снова на месте.", ""),
    Wise("Ночью он разбудил её и попросил ещё раз показать, где таблетки.", ""),
    Wise("Горячая, влажная, ждёт тебя: тряпка после кипячения.", ""),
    Wise("Не бойся, будет чуть-чуть неприятно, сказал налоговый инспектор.", ""),
    Wise("Он так старался, что вспотел. Колесо всё-таки поменяли.", ""),
    Wise("Она открыла рот и закрыла глаза: стоматолог тоже романтик.", ""),
    Wise("Сначала пальцами, потом языком: так открывают пакет молока не все.", ""),
    Wise("Муж вернулся раньше, а в шкафу только его старые обещания.", ""),
    Wise("Они уединились в машине и наконец поели, пока дети не видят.", ""),
    Wise("Ему хватило одного взгляда, чтобы всё упало. Курс акций тоже.", ""),
    Wise("Она хотела пожёстче, и он купил другую щётку.", ""),
    Wise("Дважды за ночь: вставал проверить, выключен ли утюг.", ""),
    Wise("Раздевайтесь полностью, сказала она. Баня, первый раз с начальством.", ""),
    Wise("Он обещал большой и толстый, а принёс кредитный договор мелким шрифтом.", ""),
    Wise("Засунул не той стороной и долго извинялся перед флешкой.", ""),
    Wise("Они занимались этим всю ночь, а пазл так и не сошёлся.", ""),
    Wise("Мокрый, довольный и без сил: отец после купания собаки.", ""),
    Wise("Она сказала, что у соседа длиннее. Отпуск.", ""),
    Wise("Попробуй сзади, посоветовал мастер про стиральную машину.", ""),
    Wise("Он гладил её нежно и долго: рубашка попалась капризная.", ""),
    Wise("Свечи, вино, повязка на глаза. Так она смотрела на счёт за свет.", ""),
    Wise("Медленно сняла, посмотрела и надела обратно: ценник кусался.", ""),
    Wise("Хочу тебя прямо сейчас, сказала она холодцу.", ""),
    Wise("Утром оба делали вид, что ночного похода к холодильнику не было.", "")
)

private val TABS = listOf(
    WiseTab("q", "Цитаты", QUOTES, false),
    WiseTab("f", "Факты", FACTS, false),
    WiseTab("r", "Загадки", RIDDLES, true),
    WiseTab("j", "Подколки", JABS, false),
    WiseTab("e", "Злые", EVIL, false),
    WiseTab("d", "Двусмысленные", DOUBLE, false)
)

private fun favPrefs(context: Context) = context.getSharedPreferences("relax_wisdom", Context.MODE_PRIVATE)

private class Entry(val id: String, val kind: WiseTab, val item: Wise)

private fun entries(t: WiseTab) = t.items.mapIndexed { i, w -> Entry("${t.key}$i", t, w) }

/** Салют из искр: progress 0..1. */
private fun DrawScope.drawBurst(progress: Float, color: Color) {
    if (progress <= 0f || progress >= 1f) return
    val c = Offset(size.width / 2f, size.height / 2f)
    for (i in 0 until 60) {
        val a = i * 2.39996f
        val d = size.width * (0.15f + (i % 7) * 0.09f) * progress
        val p = c + Offset(cos(a) * d, sin(a) * d + progress * progress * size.height * 0.12f)
        drawCircle(
            (if (i % 3 == 0) Color.White else color).copy(alpha = 1f - progress),
            (2f + i % 4).dp.toPx() * (1f - progress * 0.6f), p, blendMode = BlendMode.Plus
        )
    }
}

@Composable
fun RelaxWisdomScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val accent = NeonAmber
    val time = rememberRelaxTime()
    var tab by remember { mutableIntStateOf(0) }
    var menu by remember { mutableStateOf(false) }
    val favs = remember { mutableStateListOf<String>().also { it.addAll(favPrefs(context).getStringSet("fav", emptySet()) ?: emptySet()) } }
    val burst = remember { Animatable(1f) }
    var burstColor by remember { mutableStateOf(accent) }
    val scope = rememberCoroutineScope()

    fun celebrate(color: Color) {
        burstColor = color
        scope.launch {
            burst.snapTo(0f)
            burst.animateTo(1f, tween(900, easing = LinearOutSlowInEasing))
        }
    }

    fun toggleFav(id: String) {
        if (favs.contains(id)) favs.remove(id) else { favs.add(id); celebrate(Color(0xFFFF4D8D)) }
        favPrefs(context).edit().putStringSet("fav", favs.toSet()).apply()
    }

    RelaxFrame(title = "Мудрость", onBack = onBack, accent = accent) {
        // живой фон: поднимающиеся неоновые огоньки
        Canvas(Modifier.fillMaxSize()) {
            val t = time.value
            for (i in 0 until 46) {
                val speed = 0.012f + (i % 5) * 0.006f
                val y = (1f - (i * 0.137f + t * speed) % 1f) * size.height
                val x = ((i * 0.618f) % 1f) * size.width + sin(t * 0.6f + i) * 18.dp.toPx()
                val col = neonColor(i * 0.07f + t * 0.02f)
                val r = (1.5f + i % 3).dp.toPx()
                drawCircle(col.copy(alpha = 0.12f), r * 4f, Offset(x, y), blendMode = BlendMode.Plus)
                drawCircle(col.copy(alpha = 0.55f), r, Offset(x, y), blendMode = BlendMode.Plus)
            }
        }
        Column(
            Modifier.fillMaxSize().navigationBarsPadding().padding(top = 96.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // раздел выбирается из выпадающего списка
            Box(Modifier.align(Alignment.CenterHorizontally)) {
                val titles = TABS.map { it.title } + "♥ Моё"
                RelaxChip("${titles[tab]}  ▾", true, accent) { menu = true }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    titles.forEachIndexed { i, n ->
                        DropdownMenuItem(text = { Text(if (i == tab) "✓ $n" else n) }, onClick = { tab = i; menu = false })
                    }
                }
            }

            key(tab) {
                val list = if (tab < TABS.size) entries(TABS[tab]) else TABS.flatMap { entries(it) }.filter { favs.contains(it.id) }
                if (list.isEmpty()) {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Text("Нажимай ♡ на карточках, они соберутся здесь", style = BodyStyle.copy(color = Color.White.copy(alpha = 0.6f), fontSize = 15.sp), textAlign = TextAlign.Center)
                    }
                } else {
                    val pager = rememberPagerState(pageCount = { list.size })
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        HorizontalPager(
                            state = pager,
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 10.dp),
                            pageSpacing = 12.dp
                        ) { page ->
                            val e = list.getOrNull(page) ?: return@HorizontalPager
                            var revealed by remember(e.id) { mutableStateOf(false) }
                            val typed = remember(e.id) { Animatable(0f) }
                            val active = pager.currentPage == page
                            LaunchedEffect(e.id, active) {
                                if (active) typed.animateTo(1f, tween(e.item.body.length * 22, easing = LinearEasing))
                            }
                            val col = neonColor(page * 0.11f)
                            val shape = RoundedCornerShape(24.dp)
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        val off = ((pager.currentPage - page) + pager.currentPageOffsetFraction).coerceIn(-1f, 1f)
                                        rotationY = off * 40f
                                        scaleX = 1f - abs(off) * 0.14f
                                        scaleY = scaleX
                                        // карточка мягко «парит»
                                        translationY = sin(time.value * 1.4f) * 5.dp.toPx()
                                        cameraDistance = 14f * density
                                    }
                                    .clip(shape)
                                    .background(Brush.verticalGradient(listOf(lerp(Color(0xFF0B1120), col, 0.28f), Color(0xE6070C18))))
                                    .drawBehind {
                                        // блуждающее сияние внутри карточки
                                        val t = time.value
                                        val c = Offset(size.width * (0.5f + 0.4f * cos(t * 0.5f)), size.height * (0.5f + 0.4f * sin(t * 0.7f)))
                                        drawCircle(Brush.radialGradient(listOf(col.copy(alpha = 0.3f), Color.Transparent), c, size.width * 0.7f), size.width * 0.7f, c)
                                        // искры поднимаются внутри карточки
                                        for (i in 0 until 18) {
                                            val y = (1f - (i * 0.173f + t * (0.04f + i % 4 * 0.015f)) % 1f) * size.height
                                            val x = (i * 0.618f % 1f) * size.width + sin(t + i) * 12.dp.toPx()
                                            drawCircle(col.copy(alpha = 0.25f + 0.25f * sin(t * 2f + i)), (1.5f + i % 3).dp.toPx(), Offset(x, y))
                                        }
                                    }
                                    .drawWithContent {
                                        drawContent()
                                        // переливающаяся неоновая рамка
                                        val t = time.value
                                        val ring = Brush.sweepGradient(List(7) { neonColor(page * 0.11f + (it % 6) / 6f + t * 0.12f) })
                                        val round = androidx.compose.ui.geometry.CornerRadius(24.dp.toPx())
                                        drawRoundRect(ring, cornerRadius = round, style = androidx.compose.ui.graphics.drawscope.Stroke(9.dp.toPx()), alpha = 0.25f + 0.15f * sin(t * 2f))
                                        drawRoundRect(ring, cornerRadius = round, style = androidx.compose.ui.graphics.drawscope.Stroke(3.dp.toPx()))
                                    }
                                    .clickable {
                                        if (e.kind.hasAnswer) {
                                            revealed = !revealed
                                            if (revealed) celebrate(col)
                                        }
                                    }
                                    .padding(22.dp)
                            ) {
                                Text(e.kind.title, style = CaptionStyle.copy(color = col, fontSize = 13.sp, fontWeight = FontWeight.Bold), modifier = Modifier.align(Alignment.TopStart))
                                Column(
                                    Modifier.align(Alignment.Center),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(16.dp)
                                ) {
                                    val shown = (e.item.body.length * typed.value).toInt()
                                    Text(
                                        buildAnnotatedString {
                                            append(e.item.body.take(shown))
                                            withStyle(SpanStyle(color = Color.Transparent)) { append(e.item.body.drop(shown)) }
                                        },
                                        style = BodyStyle.copy(color = Color.White, fontSize = 26.sp, lineHeight = 36.sp, fontWeight = FontWeight.SemiBold),
                                        textAlign = TextAlign.Center
                                    )
                                    if (e.kind.hasAnswer) {
                                        Text(
                                            if (revealed) "Ответ: ${e.item.extra}" else "Нажми, чтобы увидеть ответ",
                                            style = BodyStyle.copy(color = if (revealed) col else Color.White.copy(alpha = 0.5f), fontSize = if (revealed) 24.sp else 16.sp),
                                            textAlign = TextAlign.Center
                                        )
                                    } else if (e.kind.key != "f" && e.item.extra.isNotEmpty()) {
                                        Text("— ${e.item.extra}", style = CaptionStyle.copy(color = col, fontSize = 15.sp), textAlign = TextAlign.Center)
                                    }
                                }
                                val isFav = favs.contains(e.id)
                                Text(
                                    if (isFav) "♥" else "♡",
                                    style = BodyStyle.copy(color = if (isFav) Color(0xFFFF4D8D) else Color.White.copy(alpha = 0.6f), fontSize = 30.sp),
                                    modifier = Modifier.align(Alignment.BottomEnd).clickable { toggleFav(e.id) }.padding(8.dp)
                                )
                            }
                        }
                        Row(
                            Modifier.align(Alignment.CenterHorizontally),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("${(pager.currentPage + 1).coerceAtMost(list.size)} / ${list.size}", style = CaptionStyle.copy(color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp))
                            RelaxChip("✦ Случайная", false, accent) {
                                scope.launch { pager.animateScrollToPage(list.indices.random()) }
                            }
                        }
                    }
                }
            }
        }
        Canvas(Modifier.fillMaxSize()) { drawBurst(burst.value, burstColor) }
    }
}
