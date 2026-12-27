package com.invisible.app.ui.screens

import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** Страна по префиксу позывного. x, y — направление и дальность от Киева (-1..1, север вверху). */
internal data class Dx(val call: String, val flag: String, val country: String, val x: Float, val y: Float)

/** «префиксы|флаг|страна|широта|долгота»; диапазон UR-UZ — одна первая буква, вторая из диапазона. */
private val TABLE = """
UR-UZ,EM-EO|🇺🇦|Украина|49|32
R,UA-UI|🇷🇺|Россия|56|38
EU-EW|🇧🇾|Беларусь|54|28
ER|🇲🇩|Молдова|47|29
SP-SR,SN,SO,HF,3Z|🇵🇱|Польша|52|20
YO-YR|🇷🇴|Румыния|46|25
LZ|🇧🇬|Болгария|43|25
HA,HG|🇭🇺|Венгрия|47|19
OK,OL|🇨🇿|Чехия|50|15
OM|🇸🇰|Словакия|49|19
OE|🇦🇹|Австрия|48|15
S5|🇸🇮|Словения|46|15
9A|🇭🇷|Хорватия|45|16
YT,YU|🇷🇸|Сербия|44|21
SV-SZ|🇬🇷|Греция|39|22
TA-TC,YM|🇹🇷|Турция|39|33
DA-DR|🇩🇪|Германия|51|10
G,M,2E|🏴󠁧󠁢󠁥󠁮󠁧󠁿|Англия|52|-1
GM,MM,2M|🏴󠁧󠁢󠁳󠁣󠁴󠁿|Шотландия|56|-4
GW,MW,2W|🏴󠁧󠁢󠁷󠁬󠁳󠁿|Уэльс|52|-4
GI,MI,2I|🇬🇧|Северная Ирландия|55|-7
EI,EJ|🇮🇪|Ирландия|53|-8
F|🇫🇷|Франция|47|2
EA-EH|🇪🇸|Испания|40|-4
CT,CS|🇵🇹|Португалия|39|-8
I|🇮🇹|Италия|42|12
ON-OT|🇧🇪|Бельгия|51|4
PA-PI|🇳🇱|Нидерланды|52|5
HB|🇨🇭|Швейцария|47|8
OZ,OU|🇩🇰|Дания|56|10
LA-LN|🇳🇴|Норвегия|61|9
SA-SM|🇸🇪|Швеция|60|15
OF-OJ|🇫🇮|Финляндия|62|26
ES|🇪🇪|Эстония|59|26
YL|🇱🇻|Латвия|57|25
LY|🇱🇹|Литва|55|24
4L|🇬🇪|Грузия|42|44
UN-UQ|🇰🇿|Казахстан|48|67
4X,4Z|🇮🇱|Израиль|31|35
K,N,W,AA-AL|🇺🇸|США|39|-98
VA-VG,VE,VO,VY|🇨🇦|Канада|56|-100
XE,XF|🇲🇽|Мексика|23|-102
PP-PY,ZV-ZZ|🇧🇷|Бразилия|-10|-52
LU,LW|🇦🇷|Аргентина|-35|-64
B|🇨🇳|Китай|35|103
BM-BQ,BU-BX|🇹🇼|Тайвань|24|121
JA-JS,7J-7N|🇯🇵|Япония|36|138
HL,DS,DT,6K-6N|🇰🇷|Корея|36|128
VU|🇮🇳|Индия|21|78
HS,E2|🇹🇭|Таиланд|15|101
YB-YH|🇮🇩|Индонезия|-2|118
VK,AX|🇦🇺|Австралия|-25|134
ZL|🇳🇿|Новая Зеландия|-41|174
ZR-ZU|🇿🇦|ЮАР|-30|25
SU|🇪🇬|Египет|27|30
CN|🇲🇦|Марокко|32|-6
""".trim().lines().map { it.split('|') }

private fun matches(prefix: String, call: String) =
    if ('-' in prefix) call[0] == prefix[0] && call[1] in prefix[1]..prefix[4] else call.startsWith(prefix)

internal fun findDx(label: String): Dx? {
    // у EA8/DL1ABC страну задаёт короткая часть, служебные /P, /M, /QRP не считаются
    val call = label.uppercase()
    val part = call.split('/').filter { it.length >= 2 && it !in setOf("MM", "AM", "QRP") }.minByOrNull { it.length } ?: return null
    if (call.none { it.isDigit() } || call.any { it !in 'A'..'Z' && it !in '0'..'9' && it != '/' }) return null
    // сначала двухбуквенные префиксы, затем однобуквенные
    val row = TABLE.firstOrNull { r -> r[0].split(',').any { it.length > 1 && matches(it, part) } }
        ?: TABLE.firstOrNull { r -> r[0].split(',').any { it.length == 1 && matches(it, part) } }
        ?: return null
    val (x, y) = fromKyiv(row[3].toDouble(), row[4].toDouble())
    return Dx(call, row[1], row[2], x, y)
}

/** Место флага на шаре по направлению от Киева; null — страны нет в таблице. */
internal fun flagPoint(flag: String?): androidx.compose.ui.geometry.Offset? {
    val row = TABLE.firstOrNull { it[1] == flag?.take(4) } ?: return null
    val (x, y) = fromKyiv(row[3].toDouble(), row[4].toDouble())
    return androidx.compose.ui.geometry.Offset(x, y)
}

internal fun flagLatLon(flag: String?): Pair<Double, Double>? =
    TABLE.firstOrNull { it[1] == flag?.take(4) }?.let { it[3].toDouble() to it[4].toDouble() }

internal fun fromKyiv(lat: Double, lon: Double): Pair<Float, Float> {
    val a = 50.45 * PI / 180
    val b = lat * PI / 180
    val d = (lon - 30.52) * PI / 180
    val distance = acos((sin(a) * sin(b) + cos(a) * cos(b) * cos(d)).coerceIn(-1.0, 1.0))
    val bearing = atan2(sin(d) * cos(b), cos(a) * sin(b) - sin(a) * cos(b) * cos(d))
    val r = 0.22 + 0.65 * (distance / 2.0).coerceAtMost(1.0)
    return (sin(bearing) * r).toFloat() to (-cos(bearing) * r).toFloat()
}
