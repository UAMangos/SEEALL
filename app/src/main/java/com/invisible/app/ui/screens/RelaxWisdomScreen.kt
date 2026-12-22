package com.invisible.app.ui.screens

import androidx.compose.ui.draw.drawWithContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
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
import androidx.compose.runtime.snapshotFlow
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
    Wise("Героин когда-то продавали в аптеках как средство от кашля. Фирма Bayer считала это удачной новинкой.", "Медицина"),
    Wise("Виагру разрабатывали от стенокардии. Испытуемые заметили побочный эффект и не спешили возвращать таблетки.", "Медицина"),
    Wise("Врач Земмельвейс предложил коллегам мыть руки перед родами. Его высмеяли, а умер он в психиатрической лечебнице.", "Медицина"),
    Wise("За лоботомию дали Нобелевскую премию. В 1949 году это считалось прорывом.", "Медицина"),
    Wise("Плацебо может помогать, даже если пациент знает, что это пустышка. Это показали при синдроме раздражённого кишечника.", "Медицина"),
    Wise("Сам мозг не чувствует боли, поэтому некоторые операции на нём делают, пока человек в сознании и разговаривает.", "Тело"),
    Wise("Бактерий в вашем теле примерно столько же, сколько ваших собственных клеток. Кто тут у кого в гостях, вопрос открытый.", "Тело"),
    Wise("Клетки Генриетты Лакс взяли в 1951 году без её согласия. Они до сих пор делятся в лабораториях всего мира.", "Наука"),
    Wise("Актриса Хеди Ламарр запатентовала со-изобретение: скачки радиочастоты. Эта идея потом пригодилась в беспроводной связи.", "Наука"),
    Wise("Факс запатентовали в 1843 году, на три десятилетия раньше телефона.", "Техника"),
    Wise("Зажигалка появилась раньше, чем привычные спички с тёркой.", "Техника"),
    Wise("Во Франции гильотиной в последний раз казнили в 1977 году, в год выхода «Звёздных войн».", "История"),
    Wise("Самая короткая известная война, Англо-занзибарская 1896 года, длилась меньше часа.", "История"),
    Wise("В 1932 году Австралия отправила солдат с пулемётами против страусов эму. Победили эму.", "История"),
    Wise("В 1919 году Бостон затопила волна патоки из лопнувшего резервуара. Погиб 21 человек.", "История"),
    Wise("В 1518 году в Страсбурге десятки людей танцевали днями и не могли остановиться. Причину спорят до сих пор.", "История"),
    Wise("Наполеон не был коротышкой: его рост, около 168–170 см, был обычным для того времени.", "История"),
    Wise("Швеция перешла с левостороннего движения на правостороннее за одну ночь в 1967 году.", "История"),
    Wise("Nintendo основана в 1889 году и начинала с игральных карт.", "Бизнес"),
    Wise("Первые в Европе банкноты выпустил шведский банк в 1661 году. Напечатал он их столько, что вскоре попал в беду.", "Деньги"),
    Wise("У некоторых удильщиков крошечный самец прирастает к самке навсегда и живёт за счёт её крови. Идеальный иждивенец.", "Природа"),
    Wise("Гриб офиокордицепс заставляет заражённого муравья залезть повыше и вцепиться в лист, чтобы удобнее рассеять споры.", "Природа"),
    Wise("Медуза Turritopsis умеет возвращаться из взрослого состояния в молодое. Кризис возраста она решает буквально.", "Природа"),
    Wise("Чайная ложка вещества нейтронной звезды весила бы на Земле миллиарды тонн.", "Космос"),
    Wise("Свет, который греет вас сегодня, пробирался из ядра Солнца к поверхности тысячи лет, а до Земли долетел за 8 минут.", "Космос")
)

private val ATTENTION = listOf(
    Wise("Сколько месяцев в году имеют 28 дней?", "Все двенадцать"),
    Wise("У фермера было 17 овец. Все, кроме девяти, убежали. Сколько осталось?", "Девять"),
    Wise("Сколько раз можно вычесть 5 из 25?", "Один раз: потом вычитаешь уже из 20"),
    Wise("У отца Мэри пять дочерей: Чача, Чече, Чичи, Чочо. Как зовут пятую?", "Мэри"),
    Wise("Петух снёс яйцо на крыше. В какую сторону оно покатится?", "Петухи не несут яиц"),
    Wise("Горело семь свечей, три задули. Сколько свечей останется к утру?", "Три: остальные догорят"),
    Wise("В тёмной комнате свеча, лампа и печь, а спичка одна. Что зажечь первым?", "Спичку"),
    Wise("Что тяжелее: килограмм ваты или килограмм гвоздей?", "Весят одинаково")
)

private val MATH = listOf(
    Wise("Продолжите ряд: 2, 6, 12, 20, 30…", "42"),
    Wise("Кирпич весит килограмм и ещё полкирпича. Сколько весит кирпич?", "2 килограмма"),
    Wise("Улитка днём поднимается по столбу на 3 м, ночью сползает на 2 м. Высота 10 м. На какой день она долезет?", "На восьмой"),
    Wise("Сколько раз цифра 9 встречается в числах от 1 до 100?", "20 раз"),
    Wise("Бутылка с пробкой стоят 11 монет, бутылка на 10 монет дороже пробки. Сколько стоит пробка?", "Полмонеты"),
    Wise("Три кошки ловят трёх мышей за три минуты. Сколько кошек поймают 100 мышей за 100 минут?", "Три кошки"),
    Wise("Половина от половины числа равна 5. Что это за число?", "20"),
    Wise("В комнате четыре угла, в каждом сидит кот и видит трёх других. Сколько котов?", "Четыре")
)

private val MODERN = listOf(
    Wise("Что тает тем быстрее, чем дольше на него смотришь?", "Заряд телефона"),
    Wise("Где друзей тысяча, а помочь с переездом некому?", "В соцсетях"),
    Wise("Клавиш много, а ни один замок не открывают. Что это?", "Клавиатура"),
    Wise("Какое облако хранит твои фото и не проливается дождём?", "Облачное хранилище"),
    Wise("Кто знает все дороги, но сам никуда не ходит?", "Навигатор"),
    Wise("Робот просит доказать, что ты не робот. Как его зовут?", "Капча"),
    Wise("Что остаётся в сети после каждого шага и плохо стирается?", "Цифровой след"),
    Wise("Что гости спрашивают раньше, чем «как дела»?", "Пароль от Wi-Fi")
)

private val CURIOUS = listOf(
    Wise("Что можно увидеть с закрытыми глазами?", "Сон"),
    Wise("Где есть города без домов и реки без воды?", "На карте"),
    Wise("Что всегда впереди, но увидеть его нельзя?", "Будущее"),
    Wise("Что становится тем больше, чем больше из него берут?", "Яма"),
    Wise("Что становится мокрее, пока сушит?", "Полотенце"),
    Wise("Что принадлежит тебе, но другие пользуются им чаще?", "Имя"),
    Wise("Что можно нарушить, даже не прикоснувшись?", "Тишину"),
    Wise("Что объезжает весь мир, оставаясь в углу?", "Почтовая марка")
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
    Wise("Ты идеален. Осталось предупредить об этом окружающих.", ""),
    Wise("Ты не прокрастинируешь. Ты выдерживаешь задачи до состояния пожара.", ""),
    Wise("Твоё «я подумаю» давно пора оформить как отказ.", ""),
    Wise("Ты так убедительно киваешь, что никто не догадывается.", ""),
    Wise("Подписка на спортзал у тебя в отличной форме.", ""),
    Wise("Ты перечитал своё сообщение пять раз и всё равно отправил с ошибкой.", ""),
    Wise("Твоя скромность прекрасна. Жаль, ты о ней так много рассказываешь.", ""),
    Wise("Ты не злопамятный. У тебя просто архив с поиском по датам.", ""),
    Wise("Ты умеешь слушать: терпеливо ждёшь, когда можно перебить.", ""),
    Wise("Твоя спонтанность всегда хорошо спланирована и отменена.", ""),
    Wise("Ты взрослый человек: сам решаешь, что на ужин будут пельмени.", ""),
    Wise("У тебя есть вкус. Иногда даже свой.", ""),
    Wise("Ты не навязываешь мнение. Ты его просто повторяешь до согласия.", ""),
    Wise("Ты пришёл вовремя. Все проверили, не перевели ли часы.", ""),
    Wise("Твоя интуиция никогда не подводит. Она просто не приходит.", ""),
    Wise("Ты закрыл сорок вкладок и почувствовал себя осиротевшим.", ""),
    Wise("Твой совет бесценен: за него действительно никто не заплатит.", ""),
    Wise("Ты не тратишь деньги. Ты помогаешь им увидеть мир.", ""),
    Wise("Ты отлично держишь паузу. Особенно в переписке с теми, кому должен.", ""),
    Wise("Ты сказал «коротко», и люди успели состариться.", ""),
    Wise("У тебя всё под контролем. Кроме того, что происходит.", "")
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
    Wise("Выдыхай. Это пока бесплатно.", ""),
    Wise("Тебе повысили ответственность. Зарплату попросили не беспокоить.", ""),
    Wise("Твоя должность звучит гордо. Особенно отдельно от суммы.", ""),
    Wise("Ты работаешь на мечту. Жаль, что на чужую.", ""),
    Wise("Начальник открыт к диалогу. Диалог закрыт.", ""),
    Wise("Премия существует. Её даже видели в другом отделе.", ""),
    Wise("Твой отпуск согласован. На ноябрь и с ноутбуком.", ""),
    Wise("Тебя называют опытным. Это значит, что стажёры дороже.", ""),
    Wise("Инвестиция в себя пока не окупается.", ""),
    Wise("Ты вырос из этой работы. Из одежды тоже, но это другое.", ""),
    Wise("Гороскоп обещал деньги. Забыл уточнить, что твои и что уйдут.", ""),
    Wise("Ты душа компании. Бухгалтерия души не оплачивает.", ""),
    Wise("Твой звонок очень важен всем, кроме того, кому ты звонишь.", ""),
    Wise("Скидка 70 процентов. Всё равно не по карману.", ""),
    Wise("Ты нашёл себя. Осталось понять, куда вернуть.", ""),
    Wise("Бывшие вспоминают тебя. Как пример.", ""),
    Wise("Судьба стучится в дверь. С квитанцией.", ""),
    Wise("Коллеги тебе доверяют. Всё, что не хотят делать сами.", ""),
    Wise("Ремонт почти закончен. Это «почти» уже ходит в школу.", ""),
    Wise("Ты выглядишь на свои деньги. Молодо.", ""),
    Wise("Всё приходит к тому, кто ждёт. Курьер не в счёт.", "")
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
    Wise("Утром оба делали вид, что ночного похода к холодильнику не было.", ""),
    Wise("Она сказала: «Только медленно, у меня это впервые». И села за руль.", ""),
    Wise("Он спросил: «Тебе так удобно?» Подушка в самолёте всё равно мешала.", ""),
    Wise("Они договорились: сегодня без защиты. Зонт остался дома.", ""),
    Wise("Вошло туго, зато сидит крепко: новый ключ от старой двери.", ""),
    Wise("Она просила нежнее, но чемодан уже не закрывался.", ""),
    Wise("Начальница велела остаться после работы и показать всё, что он умеет в таблицах.", ""),
    Wise("Он кончил раньше всех и гордо сдал экзамен.", ""),
    Wise("Три раза за вечер, а соседи всё просят повторить караоке.", ""),
    Wise("Она взяла в руки, взвесила и вздохнула: арбузы нынче мелковаты.", ""),
    Wise("Он долго искал заветную точку. Вай-фай ловил только у туалета.", ""),
    Wise("Мужчина с большим опытом ищет женщину с большим терпением. Для ремонта.", ""),
    Wise("Она кричала «да, да, ещё!», пока он парковался.", ""),
    Wise("Сначала было узко и неудобно, потом разносила. Туфли.", ""),
    Wise("Он предложил попробовать что-то новое, и они переключили тариф.", ""),
    Wise("Всё, что было ночью в офисе, осталось в отчёте о пропавшей колбасе.", ""),
    Wise("Она увидела его без всего: без денег, машины и планов.", ""),
    Wise("Он шепнул, что у него стоит. Тесто, уже второй час.", ""),
    Wise("Быстро разделись и прыгнули в постель: отопление так и не дали.", ""),
    Wise("Она сказала, что ей нужен мужчина с инструментом. Кран течёт.", ""),
    Wise("Он обещал не останавливаться и проехал свою остановку.", "")
)

private const val LOCKED_KEY = "d"

private val TABS = listOf(
    WiseTab("q", "Цитаты", QUOTES, false),
    WiseTab("f2", "Факты", FACTS, false),
    WiseTab("za", "Загадки: внимание", ATTENTION, true),
    WiseTab("zm", "Загадки: математика", MATH, true),
    WiseTab("zs", "Загадки: современные", MODERN, true),
    WiseTab("zi", "Загадки: интересные", CURIOUS, true),
    WiseTab("j", "Подколки", JABS, false),
    WiseTab("e", "Злые", EVIL, false),
    WiseTab("d", "Двусмысленные", DOUBLE, false)
)

private fun favPrefs(context: Context) = context.getSharedPreferences("relax_wisdom", Context.MODE_PRIVATE)

private class Entry(val id: String, val kind: WiseTab, val item: Wise)

private fun entries(t: WiseTab) = t.items.mapIndexed { i, w -> Entry("${t.key}$i", t, w) }

@Composable
fun RelaxWisdomScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val accent = NeonAmber
    val time = rememberRelaxTime()
    var tab by remember { mutableIntStateOf(favPrefs(context).getInt("tab", 0).coerceIn(0, TABS.size)) }
    var menu by remember { mutableStateOf(false) }
    var unlocked by remember { mutableStateOf(false) }
    var askCode by remember { mutableStateOf(false) }
    // закрытый раздел не открывается по сохранённой позиции
    remember { if (TABS.getOrNull(tab)?.key == LOCKED_KEY) tab = 0 }
    val favs = remember { mutableStateListOf<String>().also { it.addAll(favPrefs(context).getStringSet("fav", emptySet()) ?: emptySet()) } }
    fun toggleFav(id: String) {
        if (favs.contains(id)) favs.remove(id) else { favs.add(id) }
        favPrefs(context).edit().putStringSet("fav", favs.toSet()).apply()
    }

    RelaxFrame(title = "", onBack = onBack, accent = accent) {
        Column(
            Modifier.fillMaxSize().navigationBarsPadding().padding(top = 96.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // раздел выбирается из выпадающего списка
            Box(Modifier.align(Alignment.CenterHorizontally)) {
                val titles = TABS.map { it.title } + "♥ Моё"
                RelaxChip("${titles[tab]}  ▾", true, accent) { menu = true }
                if (menu) RelaxPickerDialog("раздел", titles, accent, { it == tab }, null, { menu = false }) {
                    menu = false
                    if (TABS.getOrNull(it)?.key == LOCKED_KEY && !unlocked) askCode = true
                    else { tab = it; favPrefs(context).edit().putInt("tab", it).apply() }
                }
            }

            if (askCode) RelaxCodeDialog(accent, { askCode = false }) {
                askCode = false; unlocked = true
                tab = TABS.indexOfFirst { it.key == LOCKED_KEY }
            }

            key(tab, unlocked) {
                val list = if (tab < TABS.size) entries(TABS[tab]) else TABS.flatMap { entries(it) }.filter { favs.contains(it.id) && (unlocked || it.kind.key != LOCKED_KEY) }
                if (list.isEmpty()) {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Text("Нажимай ♡ на карточках, они соберутся здесь", style = BodyStyle.copy(color = Color.White.copy(alpha = 0.6f), fontSize = 15.sp), textAlign = TextAlign.Center)
                    }
                } else {
                    val posKey = "pos_" + (if (tab < TABS.size) TABS[tab].key else "fav")
                    val pager = rememberPagerState(
                        initialPage = favPrefs(context).getInt(posKey, 0).coerceIn(0, list.lastIndex),
                        pageCount = { list.size }
                    )
                    LaunchedEffect(pager) {
                        snapshotFlow { pager.currentPage }.collect { favPrefs(context).edit().putInt(posKey, it).apply() }
                    }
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
                                    if (e.kind.hasAnswer) {
                                        if (!RiddleScene(e.item.body, revealed) { time.value }) RiddleArt(e.item.body, col, revealed) { time.value }
                                        RiddleText(e.item.body) { time.value }
                                    } else {
                                    val shown = (e.item.body.length * typed.value).toInt()
                                    Text(
                                        buildAnnotatedString {
                                            append(e.item.body.take(shown))
                                            withStyle(SpanStyle(color = Color.Transparent)) { append(e.item.body.drop(shown)) }
                                        },
                                        style = BodyStyle.copy(color = Color.White, fontSize = if (e.item.body.length > 80) 22.sp else 26.sp, lineHeight = if (e.item.body.length > 80) 31.sp else 36.sp, fontWeight = FontWeight.SemiBold),
                                        textAlign = TextAlign.Center
                                    )
                                    }
                                    if (e.kind.hasAnswer) {
                                        RelaxAnswer(e.item.extra, revealed)
                                    } else if (e.kind.key != "f2" && e.item.extra.isNotEmpty()) {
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
                        }
                    }
                }
            }
        }
    }
}
