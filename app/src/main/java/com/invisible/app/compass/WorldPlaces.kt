package com.invisible.app.compass

import java.text.Normalizer
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Город или страна для поиска на «Планете»: двуязычное название, координаты, часовой пояс.
 * У страны координаты — примерный центр, часовой пояс — по столице.
 */
class Place(
    val ru: String,
    val en: String,
    val lat: Double,
    val lon: Double,
    val tzId: String,
    val isCountry: Boolean,
    aliases: List<String>
) {
    /** Нормализованные ключи поиска: русское, английское названия и синонимы. */
    internal val keys: List<String> = (listOf(ru, en) + aliases).map { WorldPlaces.norm(it) }

    /** Часовой пояс; если идентификатора нет в базе устройства, берётся пояс по долготе. */
    val zone: ZoneId by lazy(LazyThreadSafetyMode.NONE) { WorldPlaces.resolveZone(tzId, lon) }

    val title: String get() = if (ru.equals(en, true)) ru else "$ru · $en"
}

/** Местное время в точке: время, дата и смещение от UTC. */
class LocalClock(val time: String, val date: String, val utc: String)

object WorldPlaces {

    private val MONTHS = arrayOf("янв", "фев", "мар", "апр", "мая", "июн", "июл", "авг", "сен", "окт", "ноя", "дек")
    private val DIRS = arrayOf("С", "СВ", "В", "ЮВ", "Ю", "ЮЗ", "З", "СЗ")
    private const val EARTH_KM = 6371.0088

    /** Все места: сначала города, потом страны. */
    val all: List<Place> by lazy(LazyThreadSafetyMode.SYNCHRONIZED) { parse(CITIES, false) + parse(COUNTRIES, true) }

    /** Нижний регистр, без диакритики («й»→«и», «ё»→«е»), дефисы и апострофы как пробелы, схлопнутые пробелы. */
    fun norm(s: String): String {
        val d = Normalizer.normalize(s, Normalizer.Form.NFD)
        val sb = StringBuilder(d.length)
        var lastSpace = true
        for (ch in d) {
            val t = Character.getType(ch)
            if (t == Character.NON_SPACING_MARK.toInt()) continue
            val c = if (ch == '-' || ch == '’' || ch == '\'' || ch == '.' || ch == ',') ' ' else ch.lowercaseChar()
            if (c == ' ') {
                if (!lastSpace) sb.append(' ')
                lastSpace = true
            } else {
                sb.append(c)
                lastSpace = false
            }
        }
        return sb.toString().trim()
    }

    /**
     * Подсказки по началу названия на русском и английском: точное совпадение, начало названия,
     * начало любого слова, вхождение. Города и страны вперемешку, при равенстве выше страна.
     */
    fun search(query: String, limit: Int = 7): List<Place> {
        val q = norm(query)
        if (q.isEmpty()) return emptyList()
        val scored = ArrayList<Pair<Int, Place>>()
        for (p in all) {
            var best = 0
            for (k in p.keys) {
                val s = when {
                    k == q -> 100
                    k.startsWith(q) -> 80
                    k.split(' ').any { it.startsWith(q) } -> 60
                    q.length >= 3 && k.contains(q) -> 40
                    else -> 0
                }
                if (s > best) best = s
            }
            if (best > 0) scored.add((best + if (p.isCountry) 3 else 0) to p)
        }
        scored.sortWith(compareByDescending<Pair<Int, Place>> { it.first }.thenBy { it.second.ru.length })
        return scored.take(limit).map { it.second }
    }

    /** Расстояние по большому кругу, км (гаверсинус). */
    fun distanceKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val p1 = Math.toRadians(lat1)
        val p2 = Math.toRadians(lat2)
        val dp = p2 - p1
        val dl = Math.toRadians(lon2 - lon1)
        val a = sin(dp / 2) * sin(dp / 2) + cos(p1) * cos(p2) * sin(dl / 2) * sin(dl / 2)
        return 2 * EARTH_KM * asin(sqrt(a.coerceIn(0.0, 1.0)))
    }

    /** Начальный азимут от точки 1 к точке 2, градусы от истинного севера по часовой [0, 360). */
    fun bearingDeg(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val p1 = Math.toRadians(lat1)
        val p2 = Math.toRadians(lat2)
        val dl = Math.toRadians(lon2 - lon1)
        val y = sin(dl) * cos(p2)
        val x = cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dl)
        return (Math.toDegrees(atan2(y, x)) + 360.0) % 360.0
    }

    /** Румб на русском: С, СВ, В, ЮВ, Ю, ЮЗ, З, СЗ. */
    fun directionName(deg: Double): String = DIRS[(((deg % 360.0) + 360.0) % 360.0 / 45.0 + 0.5).toInt() % 8]

    /** «50.450° с. ш., 30.523° в. д.» */
    fun formatCoords(lat: Double, lon: Double): String =
        String.format(Locale.US, "%.3f° %s, %.3f° %s", abs(lat), if (lat >= 0) "с. ш." else "ю. ш.", abs(lon), if (lon >= 0) "в. д." else "з. д.")

    /** Местное время в точке на момент [nowMs]. */
    fun clock(p: Place, nowMs: Long): LocalClock {
        val z = Instant.ofEpochMilli(nowMs).atZone(p.zone)
        val sec = z.offset.totalSeconds
        val a = abs(sec)
        val h = a / 3600
        val m = a % 3600 / 60
        val utc = "UTC" + (if (sec >= 0) "+" else "−") + h + (if (m != 0) String.format(Locale.US, ":%02d", m) else "")
        return LocalClock(
            time = String.format(Locale.US, "%02d:%02d:%02d", z.hour, z.minute, z.second),
            date = "${z.dayOfMonth} ${MONTHS[z.monthValue - 1]}",
            utc = utc
        )
    }

    internal fun resolveZone(id: String, lon: Double): ZoneId {
        runCatching { return ZoneId.of(id) }
        // старые базы часовых поясов знают Киев под прежним именем
        if (id == "Europe/Kyiv") runCatching { return ZoneId.of("Europe/Kiev") }
        return ZoneOffset.ofHours((lon / 15.0).roundToInt().coerceIn(-12, 14))
    }

    private fun parse(src: String, country: Boolean): List<Place> {
        val out = ArrayList<Place>(256)
        for (line in src.lineSequence()) {
            val t = line.trim()
            if (t.isEmpty()) continue
            val f = t.split('|')
            if (f.size < 5) continue
            val lat = f[2].toDoubleOrNull() ?: continue
            val lon = f[3].toDoubleOrNull() ?: continue
            val aliases = if (f.size > 5 && f[5].isNotBlank()) f[5].split(';').map { it.trim() } else emptyList()
            out.add(Place(f[0].trim(), f[1].trim(), lat, lon, f[4].trim(), country, aliases))
        }
        return out
    }

    // Формат: русское | английское | широта | долгота | часовой пояс | синонимы через «;»
    private const val CITIES = """
Киев|Kyiv|50.4501|30.5234|Europe/Kyiv|Kiev;Київ
Борисполь|Boryspil|50.3501|30.9504|Europe/Kyiv|
Харьков|Kharkiv|49.9935|36.2304|Europe/Kyiv|Kharkov;Харків
Одесса|Odesa|46.4825|30.7233|Europe/Kyiv|Odessa;Одеса
Днепр|Dnipro|48.4647|35.0462|Europe/Kyiv|Dnepr;Dnipropetrovsk;Днепропетровск;Дніпро
Львов|Lviv|49.8397|24.0297|Europe/Kyiv|Lvov;Lwow;Львів
Запорожье|Zaporizhzhia|47.8388|35.1396|Europe/Kyiv|Zaporozhye;Запоріжжя
Винница|Vinnytsia|49.2331|28.4682|Europe/Kyiv|Vinnitsa;Вінниця
Полтава|Poltava|49.5883|34.5514|Europe/Kyiv|
Черновцы|Chernivtsi|48.2921|25.9358|Europe/Kyiv|Chernovtsy;Чернівці
Ужгород|Uzhhorod|48.6208|22.2879|Europe/Kyiv|Uzhgorod
Николаев|Mykolaiv|46.9750|31.9946|Europe/Kyiv|Nikolaev;Миколаїв
Херсон|Kherson|46.6354|32.6169|Europe/Kyiv|
Чернигов|Chernihiv|51.4982|31.2893|Europe/Kyiv|Chernigov;Чернігів
Сумы|Sumy|50.9077|34.7981|Europe/Kyiv|Суми
Ивано-Франковск|Ivano-Frankivsk|48.9226|24.7111|Europe/Kyiv|Ivano Frankovsk;Івано-Франківськ
Луцк|Lutsk|50.7472|25.3254|Europe/Kyiv|Луцьк
Ровно|Rivne|50.6199|26.2516|Europe/Kyiv|Rovno;Рівне
Тернополь|Ternopil|49.5535|25.5948|Europe/Kyiv|Ternopol;Тернопіль
Житомир|Zhytomyr|50.2547|28.6587|Europe/Kyiv|Zhitomir
Черкассы|Cherkasy|49.4444|32.0598|Europe/Kyiv|Cherkassy;Черкаси
Кропивницкий|Kropyvnytskyi|48.5079|32.2623|Europe/Kyiv|Kirovohrad;Кировоград
Москва|Moscow|55.7558|37.6173|Europe/Moscow|
Санкт-Петербург|Saint Petersburg|59.9343|30.3351|Europe/Moscow|St Petersburg;Петербург;Питер
Новосибирск|Novosibirsk|55.0084|82.9357|Asia/Novosibirsk|
Екатеринбург|Yekaterinburg|56.8389|60.6057|Asia/Yekaterinburg|Ekaterinburg
Владивосток|Vladivostok|43.1155|131.8855|Asia/Vladivostok|
Минск|Minsk|53.9006|27.5590|Europe/Minsk|
Варшава|Warsaw|52.2297|21.0122|Europe/Warsaw|Warszawa
Краков|Krakow|50.0647|19.9450|Europe/Warsaw|Cracow;Kraków
Гданьск|Gdansk|54.3520|18.6466|Europe/Warsaw|
Вроцлав|Wroclaw|51.1079|17.0385|Europe/Warsaw|
Берлин|Berlin|52.5200|13.4050|Europe/Berlin|
Мюнхен|Munich|48.1351|11.5820|Europe/Berlin|Munchen;München
Гамбург|Hamburg|53.5511|9.9937|Europe/Berlin|
Франкфурт|Frankfurt|50.1109|8.6821|Europe/Berlin|Frankfurt am Main
Кёльн|Cologne|50.9375|6.9603|Europe/Berlin|Koln;Köln;Кельн
Париж|Paris|48.8566|2.3522|Europe/Paris|
Марсель|Marseille|43.2965|5.3698|Europe/Paris|
Лион|Lyon|45.7640|4.8357|Europe/Paris|
Лондон|London|51.5074|-0.1278|Europe/London|
Манчестер|Manchester|53.4808|-2.2426|Europe/London|
Эдинбург|Edinburgh|55.9533|-3.1883|Europe/London|
Дублин|Dublin|53.3498|-6.2603|Europe/Dublin|
Мадрид|Madrid|40.4168|-3.7038|Europe/Madrid|
Барселона|Barcelona|41.3851|2.1734|Europe/Madrid|
Лиссабон|Lisbon|38.7223|-9.1393|Europe/Lisbon|Lisboa
Рим|Rome|41.9028|12.4964|Europe/Rome|Roma
Милан|Milan|45.4642|9.1900|Europe/Rome|Milano
Неаполь|Naples|40.8518|14.2681|Europe/Rome|Napoli
Венеция|Venice|45.4408|12.3155|Europe/Rome|Venezia
Афины|Athens|37.9838|23.7275|Europe/Athens|Athina
Стамбул|Istanbul|41.0082|28.9784|Europe/Istanbul|
Анкара|Ankara|39.9334|32.8597|Europe/Istanbul|
Вена|Vienna|48.2082|16.3738|Europe/Vienna|Wien
Прага|Prague|50.0755|14.4378|Europe/Prague|Praha
Будапешт|Budapest|47.4979|19.0402|Europe/Budapest|
Братислава|Bratislava|48.1486|17.1077|Europe/Bratislava|
Бухарест|Bucharest|44.4268|26.1025|Europe/Bucharest|
София|Sofia|42.6977|23.3219|Europe/Sofia|
Белград|Belgrade|44.7866|20.4489|Europe/Belgrade|Beograd
Загреб|Zagreb|45.8150|15.9819|Europe/Zagreb|
Амстердам|Amsterdam|52.3676|4.9041|Europe/Amsterdam|
Брюссель|Brussels|50.8503|4.3517|Europe/Brussels|
Цюрих|Zurich|47.3769|8.5417|Europe/Zurich|Zürich
Женева|Geneva|46.2044|6.1432|Europe/Zurich|Geneve
Берн|Bern|46.9480|7.4474|Europe/Zurich|
Стокгольм|Stockholm|59.3293|18.0686|Europe/Stockholm|
Осло|Oslo|59.9139|10.7522|Europe/Oslo|
Копенгаген|Copenhagen|55.6761|12.5683|Europe/Copenhagen|
Хельсинки|Helsinki|60.1699|24.9384|Europe/Helsinki|
Рига|Riga|56.9496|24.1052|Europe/Riga|
Вильнюс|Vilnius|54.6872|25.2797|Europe/Vilnius|
Таллин|Tallinn|59.4370|24.7536|Europe/Tallinn|
Кишинёв|Chisinau|47.0105|28.8638|Europe/Chisinau|Kishinev;Кишинев
Рейкьявик|Reykjavik|64.1466|-21.9426|Atlantic/Reykjavik|
Тбилиси|Tbilisi|41.7151|44.8271|Asia/Tbilisi|
Ереван|Yerevan|40.1792|44.4991|Asia/Yerevan|
Баку|Baku|40.4093|49.8671|Asia/Baku|
Астана|Astana|51.1694|71.4491|Asia/Almaty|Nur-Sultan;Нур-Султан
Алматы|Almaty|43.2220|76.8512|Asia/Almaty|Alma-Ata
Ташкент|Tashkent|41.2995|69.2401|Asia/Tashkent|
Дубай|Dubai|25.2048|55.2708|Asia/Dubai|
Абу-Даби|Abu Dhabi|24.4539|54.3773|Asia/Dubai|
Эр-Рияд|Riyadh|24.7136|46.6753|Asia/Riyadh|Рияд
Доха|Doha|25.2854|51.5310|Asia/Qatar|
Тегеран|Tehran|35.6892|51.3890|Asia/Tehran|
Багдад|Baghdad|33.3152|44.3661|Asia/Baghdad|
Иерусалим|Jerusalem|31.7683|35.2137|Asia/Jerusalem|
Тель-Авив|Tel Aviv|32.0853|34.7818|Asia/Jerusalem|
Каир|Cairo|30.0444|31.2357|Africa/Cairo|
Дели|Delhi|28.6139|77.2090|Asia/Kolkata|New Delhi;Нью-Дели
Мумбаи|Mumbai|19.0760|72.8777|Asia/Kolkata|Bombay;Бомбей
Бангалор|Bengaluru|12.9716|77.5946|Asia/Kolkata|Bangalore
Калькутта|Kolkata|22.5726|88.3639|Asia/Kolkata|Calcutta
Карачи|Karachi|24.8607|67.0011|Asia/Karachi|
Исламабад|Islamabad|33.6844|73.0479|Asia/Karachi|
Дакка|Dhaka|23.8103|90.4125|Asia/Dhaka|Dacca
Катманду|Kathmandu|27.7172|85.3240|Asia/Kathmandu|
Коломбо|Colombo|6.9271|79.8612|Asia/Colombo|
Кабул|Kabul|34.5553|69.2075|Asia/Kabul|
Бангкок|Bangkok|13.7563|100.5018|Asia/Bangkok|
Ханой|Hanoi|21.0285|105.8542|Asia/Ho_Chi_Minh|
Хошимин|Ho Chi Minh City|10.8231|106.6297|Asia/Ho_Chi_Minh|Saigon;Сайгон
Сингапур|Singapore|1.3521|103.8198|Asia/Singapore|
Куала-Лумпур|Kuala Lumpur|3.1390|101.6869|Asia/Kuala_Lumpur|
Джакарта|Jakarta|-6.2088|106.8456|Asia/Jakarta|
Манила|Manila|14.5995|120.9842|Asia/Manila|
Гонконг|Hong Kong|22.3193|114.1694|Asia/Hong_Kong|
Пекин|Beijing|39.9042|116.4074|Asia/Shanghai|Peking
Шанхай|Shanghai|31.2304|121.4737|Asia/Shanghai|
Шэньчжэнь|Shenzhen|22.5431|114.0579|Asia/Shanghai|
Гуанчжоу|Guangzhou|23.1291|113.2644|Asia/Shanghai|Canton
Чэнду|Chengdu|30.5728|104.0668|Asia/Shanghai|
Тайбэй|Taipei|25.0330|121.5654|Asia/Taipei|Тайбей
Сеул|Seoul|37.5665|126.9780|Asia/Seoul|
Пусан|Busan|35.1796|129.0756|Asia/Seoul|Pusan
Токио|Tokyo|35.6762|139.6503|Asia/Tokyo|
Осака|Osaka|34.6937|135.5023|Asia/Tokyo|
Киото|Kyoto|35.0116|135.7681|Asia/Tokyo|
Саппоро|Sapporo|43.0618|141.3545|Asia/Tokyo|
Улан-Батор|Ulaanbaatar|47.8864|106.9057|Asia/Ulaanbaatar|Ulan Bator
Лагос|Lagos|6.5244|3.3792|Africa/Lagos|
Абуджа|Abuja|9.0765|7.3986|Africa/Lagos|
Найроби|Nairobi|-1.2921|36.8219|Africa/Nairobi|
Аддис-Абеба|Addis Ababa|9.0300|38.7400|Africa/Addis_Ababa|
Йоханнесбург|Johannesburg|-26.2041|28.0473|Africa/Johannesburg|
Кейптаун|Cape Town|-33.9249|18.4241|Africa/Johannesburg|
Претория|Pretoria|-25.7479|28.2293|Africa/Johannesburg|
Касабланка|Casablanca|33.5731|-7.5898|Africa/Casablanca|
Алжир|Algiers|36.7538|3.0588|Africa/Algiers|Alger
Тунис|Tunis|36.8065|10.1815|Africa/Tunis|
Аккра|Accra|5.6037|-0.1870|Africa/Accra|
Дакар|Dakar|14.7167|-17.4677|Africa/Dakar|
Киншаса|Kinshasa|-4.4419|15.2663|Africa/Kinshasa|
Луанда|Luanda|-8.8390|13.2894|Africa/Luanda|
Дар-эс-Салам|Dar es Salaam|-6.7924|39.2083|Africa/Dar_es_Salaam|
Хартум|Khartoum|15.5007|32.5599|Africa/Khartoum|
Триполи|Tripoli|32.8872|13.1913|Africa/Tripoli|
Нью-Йорк|New York|40.7128|-74.0060|America/New_York|NYC;New York City
Лос-Анджелес|Los Angeles|34.0522|-118.2437|America/Los_Angeles|LA
Чикаго|Chicago|41.8781|-87.6298|America/Chicago|
Хьюстон|Houston|29.7604|-95.3698|America/Chicago|
Даллас|Dallas|32.7767|-96.7970|America/Chicago|
Майами|Miami|25.7617|-80.1918|America/New_York|
Вашингтон|Washington|38.9072|-77.0369|America/New_York|Washington DC
Бостон|Boston|42.3601|-71.0589|America/New_York|
Сан-Франциско|San Francisco|37.7749|-122.4194|America/Los_Angeles|
Сиэтл|Seattle|47.6062|-122.3321|America/Los_Angeles|
Лас-Вегас|Las Vegas|36.1699|-115.1398|America/Los_Angeles|
Денвер|Denver|39.7392|-104.9903|America/Denver|
Финикс|Phoenix|33.4484|-112.0740|America/Phoenix|
Атланта|Atlanta|33.7490|-84.3880|America/New_York|
Анкоридж|Anchorage|61.2181|-149.9003|America/Anchorage|
Гонолулу|Honolulu|21.3069|-157.8583|Pacific/Honolulu|
Донегол|Donegal|54.6500|-8.1100|Europe/Dublin|Donegal;Доногал
Торонто|Toronto|43.6532|-79.3832|America/Toronto|
Монреаль|Montreal|45.5017|-73.5673|America/Toronto|
Ванкувер|Vancouver|49.2827|-123.1207|America/Vancouver|
Оттава|Ottawa|45.4215|-75.6972|America/Toronto|
Мехико|Mexico City|19.4326|-99.1332|America/Mexico_City|Ciudad de Mexico
Гавана|Havana|23.1136|-82.3666|America/Havana|
Панама|Panama City|8.9824|-79.5199|America/Panama|
Богота|Bogota|4.7110|-74.0721|America/Bogota|
Лима|Lima|-12.0464|-77.0428|America/Lima|
Кито|Quito|-0.1807|-78.4678|America/Guayaquil|
Каракас|Caracas|10.4806|-66.9036|America/Caracas|
Ла-Пас|La Paz|-16.4897|-68.1193|America/La_Paz|
Сантьяго|Santiago|-33.4489|-70.6693|America/Santiago|
Буэнос-Айрес|Buenos Aires|-34.6037|-58.3816|America/Argentina/Buenos_Aires|
Монтевидео|Montevideo|-34.9011|-56.1645|America/Montevideo|
Сан-Паулу|Sao Paulo|-23.5505|-46.6333|America/Sao_Paulo|São Paulo
Рио-де-Жанейро|Rio de Janeiro|-22.9068|-43.1729|America/Sao_Paulo|Рио
Бразилиа|Brasilia|-15.7939|-47.8828|America/Sao_Paulo|Brasília
Сидней|Sydney|-33.8688|151.2093|Australia/Sydney|
Мельбурн|Melbourne|-37.8136|144.9631|Australia/Melbourne|
Брисбен|Brisbane|-27.4698|153.0251|Australia/Brisbane|
Перт|Perth|-31.9505|115.8605|Australia/Perth|
Аделаида|Adelaide|-34.9285|138.6007|Australia/Adelaide|
Канберра|Canberra|-35.2809|149.1300|Australia/Sydney|
Окленд|Auckland|-36.8485|174.7633|Pacific/Auckland|
Веллингтон|Wellington|-41.2866|174.7756|Pacific/Auckland|
Сува|Suva|-18.1248|178.4501|Pacific/Fiji|
"""

    private const val COUNTRIES = """
Украина|Ukraine|49.0|32.0|Europe/Kyiv|Україна
Россия|Russia|61.5|99.0|Europe/Moscow|Russian Federation;РФ
Беларусь|Belarus|53.7|27.9|Europe/Minsk|Белоруссия;Belorussia
Польша|Poland|52.0|19.4|Europe/Warsaw|Polska
Германия|Germany|51.2|10.4|Europe/Berlin|Deutschland
Франция|France|46.6|2.5|Europe/Paris|
Великобритания|United Kingdom|54.0|-2.5|Europe/London|UK;Британия;Англия;England;Great Britain
Ирландия|Ireland|53.2|-8.0|Europe/Dublin|
Донегол|Donegal|54.6500|-8.1100|Europe/Dublin|
Испания|Spain|40.0|-3.7|Europe/Madrid|España
Португалия|Portugal|39.6|-8.0|Europe/Lisbon|
Италия|Italy|42.8|12.5|Europe/Rome|Italia
Греция|Greece|39.0|22.0|Europe/Athens|
Турция|Turkey|39.0|35.0|Europe/Istanbul|Türkiye;Turkiye
Австрия|Austria|47.5|14.0|Europe/Vienna|
Чехия|Czechia|49.8|15.5|Europe/Prague|Czech Republic
Словакия|Slovakia|48.7|19.7|Europe/Bratislava|
Венгрия|Hungary|47.0|19.5|Europe/Budapest|
Румыния|Romania|45.9|25.0|Europe/Bucharest|
Болгария|Bulgaria|42.7|25.5|Europe/Sofia|
Сербия|Serbia|44.0|21.0|Europe/Belgrade|
Хорватия|Croatia|45.1|15.2|Europe/Zagreb|
Словения|Slovenia|46.1|14.8|Europe/Ljubljana|
Босния и Герцеговина|Bosnia and Herzegovina|44.0|17.8|Europe/Sarajevo|Босния;Bosnia
Албания|Albania|41.0|20.0|Europe/Tirane|
Северная Македония|North Macedonia|41.6|21.7|Europe/Skopje|Македония;Macedonia
Черногория|Montenegro|42.7|19.3|Europe/Podgorica|
Швейцария|Switzerland|46.8|8.2|Europe/Zurich|
Нидерланды|Netherlands|52.2|5.3|Europe/Amsterdam|Holland;Голландия
Бельгия|Belgium|50.5|4.5|Europe/Brussels|
Швеция|Sweden|62.0|15.0|Europe/Stockholm|
Норвегия|Norway|62.0|10.0|Europe/Oslo|
Дания|Denmark|56.0|10.0|Europe/Copenhagen|
Финляндия|Finland|64.0|26.0|Europe/Helsinki|
Исландия|Iceland|65.0|-18.0|Atlantic/Reykjavik|
Эстония|Estonia|58.6|25.0|Europe/Tallinn|
Латвия|Latvia|57.0|25.0|Europe/Riga|
Литва|Lithuania|55.3|23.9|Europe/Vilnius|
Молдова|Moldova|47.2|28.5|Europe/Chisinau|Молдавия;Moldavia
Кипр|Cyprus|35.0|33.0|Asia/Nicosia|
Мальта|Malta|35.9|14.4|Europe/Malta|
Грузия|Georgia|42.3|43.4|Asia/Tbilisi|
Армения|Armenia|40.2|45.0|Asia/Yerevan|
Азербайджан|Azerbaijan|40.4|47.7|Asia/Baku|
Казахстан|Kazakhstan|48.0|67.0|Asia/Almaty|
Узбекистан|Uzbekistan|41.4|64.6|Asia/Tashkent|
Монголия|Mongolia|46.9|103.8|Asia/Ulaanbaatar|
Китай|China|35.0|103.0|Asia/Shanghai|КНР
Япония|Japan|36.2|138.2|Asia/Tokyo|Nippon
Южная Корея|South Korea|36.5|127.8|Asia/Seoul|Корея;Korea
Северная Корея|North Korea|40.0|127.2|Asia/Pyongyang|КНДР
Индия|India|22.0|79.0|Asia/Kolkata|
Пакистан|Pakistan|30.4|69.3|Asia/Karachi|
Бангладеш|Bangladesh|23.7|90.3|Asia/Dhaka|
Непал|Nepal|28.4|84.1|Asia/Kathmandu|
Шри-Ланка|Sri Lanka|7.9|80.7|Asia/Colombo|
Афганистан|Afghanistan|33.9|67.7|Asia/Kabul|
Индонезия|Indonesia|-2.0|118.0|Asia/Jakarta|
Таиланд|Thailand|15.9|101.0|Asia/Bangkok|Тайланд
Вьетнам|Vietnam|16.0|107.8|Asia/Ho_Chi_Minh|
Филиппины|Philippines|12.9|122.5|Asia/Manila|
Малайзия|Malaysia|4.2|102.0|Asia/Kuala_Lumpur|
Иран|Iran|32.4|53.7|Asia/Tehran|
Ирак|Iraq|33.0|44.0|Asia/Baghdad|
Израиль|Israel|31.5|35.0|Asia/Jerusalem|
Иордания|Jordan|31.0|36.5|Asia/Amman|
Ливан|Lebanon|33.9|35.9|Asia/Beirut|
Сирия|Syria|35.0|38.5|Asia/Damascus|
Саудовская Аравия|Saudi Arabia|24.0|45.0|Asia/Riyadh|Аравия
ОАЭ|United Arab Emirates|24.0|54.0|Asia/Dubai|UAE;Эмираты;Объединённые Арабские Эмираты
Катар|Qatar|25.3|51.2|Asia/Qatar|
Кувейт|Kuwait|29.3|47.5|Asia/Kuwait|
Египет|Egypt|26.8|30.8|Africa/Cairo|
Ливия|Libya|27.0|17.0|Africa/Tripoli|
Тунис|Tunisia|33.9|9.5|Africa/Tunis|
Алжир|Algeria|28.0|2.6|Africa/Algiers|
Марокко|Morocco|31.8|-7.1|Africa/Casablanca|
Нигерия|Nigeria|9.1|8.7|Africa/Lagos|
Гана|Ghana|7.9|-1.0|Africa/Accra|
Сенегал|Senegal|14.5|-14.5|Africa/Dakar|
Эфиопия|Ethiopia|9.1|40.5|Africa/Addis_Ababa|
Кения|Kenya|0.0|37.9|Africa/Nairobi|
Танзания|Tanzania|-6.4|34.9|Africa/Dar_es_Salaam|
Ангола|Angola|-11.2|17.9|Africa/Luanda|
ЮАР|South Africa|-29.0|24.0|Africa/Johannesburg|Южная Африка
США|United States|39.8|-98.6|America/New_York|USA;US;Америка;Соединённые Штаты;Соединенные Штаты Америки
Канада|Canada|58.0|-100.0|America/Toronto|
Мексика|Mexico|23.6|-102.5|America/Mexico_City|
Куба|Cuba|21.5|-79.5|America/Havana|
Колумбия|Colombia|4.6|-74.0|America/Bogota|
Венесуэла|Venezuela|7.0|-66.0|America/Caracas|
Перу|Peru|-9.2|-75.0|America/Lima|
Чили|Chile|-35.0|-71.0|America/Santiago|
Аргентина|Argentina|-34.0|-64.0|America/Argentina/Buenos_Aires|
Бразилия|Brazil|-10.0|-53.0|America/Sao_Paulo|Brasil
Австралия|Australia|-25.7|134.0|Australia/Sydney|
Новая Зеландия|New Zealand|-41.0|173.0|Pacific/Auckland|
"""
}
