package com.invisible.app.ui.screens

import android.content.Context
import android.telephony.TelephonyManager
import java.util.Locale
import kotlin.random.Random

/** Столица для запасной (примерной) точки: центр города. */
internal data class PlanetCapital(val name: String, val country: String, val lat: Double, val lon: Double)

private val CAPITALS: Map<String, PlanetCapital> = mapOf(
    "UA" to PlanetCapital("Киев", "Украина", 50.4501, 30.5234),
    "PL" to PlanetCapital("Варшава", "Польша", 52.2297, 21.0122),
    "DE" to PlanetCapital("Берлин", "Германия", 52.5200, 13.4050),
    "FR" to PlanetCapital("Париж", "Франция", 48.8566, 2.3522),
    "GB" to PlanetCapital("Лондон", "Великобритания", 51.5074, -0.1278),
    "US" to PlanetCapital("Вашингтон", "США", 38.9072, -77.0369),
    "CA" to PlanetCapital("Оттава", "Канада", 45.4215, -75.6972),
    "IT" to PlanetCapital("Рим", "Италия", 41.9028, 12.4964),
    "ES" to PlanetCapital("Мадрид", "Испания", 40.4168, -3.7038),
    "PT" to PlanetCapital("Лиссабон", "Португалия", 38.7223, -9.1393),
    "NL" to PlanetCapital("Амстердам", "Нидерланды", 52.3676, 4.9041),
    "BE" to PlanetCapital("Брюссель", "Бельгия", 50.8503, 4.3517),
    "CZ" to PlanetCapital("Прага", "Чехия", 50.0755, 14.4378),
    "SK" to PlanetCapital("Братислава", "Словакия", 48.1486, 17.1077),
    "AT" to PlanetCapital("Вена", "Австрия", 48.2082, 16.3738),
    "CH" to PlanetCapital("Берн", "Швейцария", 46.9480, 7.4474),
    "SE" to PlanetCapital("Стокгольм", "Швеция", 59.3293, 18.0686),
    "NO" to PlanetCapital("Осло", "Норвегия", 59.9139, 10.7522),
    "FI" to PlanetCapital("Хельсинки", "Финляндия", 60.1699, 24.9384),
    "DK" to PlanetCapital("Копенгаген", "Дания", 55.6761, 12.5683),
    "IE" to PlanetCapital("Дублин", "Ирландия", 53.3498, -6.2603),
    "LT" to PlanetCapital("Вильнюс", "Литва", 54.6872, 25.2797),
    "LV" to PlanetCapital("Рига", "Латвия", 56.9496, 24.1052),
    "EE" to PlanetCapital("Таллин", "Эстония", 59.4370, 24.7536),
    "RO" to PlanetCapital("Бухарест", "Румыния", 44.4268, 26.1025),
    "MD" to PlanetCapital("Кишинёв", "Молдова", 47.0105, 28.8638),
    "HU" to PlanetCapital("Будапешт", "Венгрия", 47.4979, 19.0402),
    "BG" to PlanetCapital("София", "Болгария", 42.6977, 23.3219),
    "GR" to PlanetCapital("Афины", "Греция", 37.9838, 23.7275),
    "HR" to PlanetCapital("Загреб", "Хорватия", 45.8150, 15.9819),
    "RS" to PlanetCapital("Белград", "Сербия", 44.7866, 20.4489),
    "TR" to PlanetCapital("Анкара", "Турция", 39.9334, 32.8597),
    "GE" to PlanetCapital("Тбилиси", "Грузия", 41.7151, 44.8271),
    "IL" to PlanetCapital("Иерусалим", "Израиль", 31.7683, 35.2137),
    "BY" to PlanetCapital("Минск", "Беларусь", 53.9006, 27.5590),
    "KZ" to PlanetCapital("Астана", "Казахстан", 51.1694, 71.4491),
    "AE" to PlanetCapital("Абу-Даби", "ОАЭ", 24.4539, 54.3773),
    "EG" to PlanetCapital("Каир", "Египет", 30.0444, 31.2357),
    "ZA" to PlanetCapital("Претория", "ЮАР", -25.7479, 28.2293),
    "IN" to PlanetCapital("Нью-Дели", "Индия", 28.6139, 77.2090),
    "CN" to PlanetCapital("Пекин", "Китай", 39.9042, 116.4074),
    "JP" to PlanetCapital("Токио", "Япония", 35.6762, 139.6503),
    "KR" to PlanetCapital("Сеул", "Южная Корея", 37.5665, 126.9780),
    "AU" to PlanetCapital("Канберра", "Австралия", -35.2809, 149.1300),
    "BR" to PlanetCapital("Бразилиа", "Бразилия", -15.7939, -47.8828),
    "AR" to PlanetCapital("Буэнос-Айрес", "Аргентина", -34.6037, -58.3816),
    "MX" to PlanetCapital("Мехико", "Мексика", 19.4326, -99.1332)
)

/** Страна по сети оператора, затем по SIM, затем по языку системы; если страны нет в таблице - Киев. */
internal fun fallbackCapital(context: Context): PlanetCapital {
    val tm = runCatching { context.applicationContext.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager }.getOrNull()
    val codes = listOf(
        runCatching { tm?.networkCountryIso }.getOrNull(),
        runCatching { tm?.simCountryIso }.getOrNull(),
        Locale.getDefault().country
    )
    for (c in codes) {
        val cap = c?.takeIf { it.isNotBlank() }?.let { CAPITALS[it.uppercase(Locale.ROOT)] }
        if (cap != null) return cap
    }
    return CAPITALS.getValue("UA")
}

private val EW_JOKES = listOf(
    "Похоже, РЭБ накрыл ваши координаты. Показываю примерное место 📡",
    "РЭБ снова шалит: спутники сбились с пути. Держите центр столицы 📡",
    "РЭБ глушит, а мы всё равно что-нибудь покажем. Примерная точка 📍"
)

private val SPACE_JOKES = listOf(
    "Наверное, началось вторжение из космоса, координаты недоступны 👽",
    "Спутник устал и улетел исследовать космос. Показываю примерную точку 🛰️",
    "Инопланетяне перехватили ваши координаты. Вот примерное место 🛸",
    "Космические пираты украли ваш сигнал. Пока показываю столицу 🏴‍☠️",
    "Спутник ушёл на перекур, вернётся и найдёт вас. Пока примерно здесь ☕",
    "GPS потерялся где-то между Марсом и Юпитером 🪐",
    "Координаты ушли в отпуск без предупреждения. Показываю примерное место 🏖️",
    "Спутники играют в прятки, и вы их пока не нашли 🙈",
    "Космический кот перегрыз провод до спутника 🐈",
    "Сигнал застрял в облаках. Показываю примерную точку ☁️",
    "Спутник считает звёзды и сбился со счёта. Показываю примерно ✨",
    "Радиоволны заблудились в космосе. Вот примерная точка 🌌",
    "Похоже, спутник улетел на техобслуживание к инопланетянам 🔧",
    "Ваши координаты в режиме «не беспокоить». Показываю примерно 🌙",
    "Спутник махнул хвостом и улетел на орбиту повыше 🚀"
)

/** Случайная шутка при сбое. При подмене GPS чаще берутся шутки про РЭБ. */
internal fun pickPlanetJoke(spoofed: Boolean): String {
    val pool = if (spoofed) EW_JOKES else EW_JOKES + SPACE_JOKES
    return pool[Random.nextInt(pool.size)]
}

/** Короткая настоящая причина сбоя - чтобы было понятно, что делать. */
internal fun planetFailReason(status: String, spoof: Int): String = when {
    spoof == 2 -> "спутниковые координаты выглядят подменёнными (почерк РЭБ)"
    spoof != 0 -> "спутниковые координаты выглядят подменёнными"
    status.startsWith("Нет разрешения") -> "нет разрешения на геолокацию, включите его в настройках"
    status.startsWith("Включите") -> "геолокация выключена в телефоне"
    else -> "нет сигнала GPS"
}

/** Город является столицей: совпали имя и координаты со встроенной таблицей столиц. */
internal fun isCapitalPlace(p: com.invisible.app.compass.Place): Boolean =
    !p.isCountry && PlanetCapitals.isCapital(p) || !p.isCountry && CAPITALS.values.any {
        kotlin.math.abs(it.lat - p.lat) < 0.3 && kotlin.math.abs(it.lon - p.lon) < 0.3 && (it.name == p.ru || it.name == p.en)
    }

/** Страна, затем столица, затем остальные (порядок внутри групп сохраняется). */
internal fun capitalFirst(list: List<com.invisible.app.compass.Place>): List<com.invisible.app.compass.Place> =
    list.sortedBy { if (it.isCountry) 0 else if (isCapitalPlace(it)) 1 else 2 }
