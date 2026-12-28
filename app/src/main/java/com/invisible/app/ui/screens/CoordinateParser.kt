package com.invisible.app.ui.screens

private const val SEP = """(?:\s*[,;]\s*|\s+)"""

private fun pairRegex(num: String) = Regex(
    """([NS])?\s*($num)\s*°?\s*([NS])?$SEP([EW])?\s*($num)\s*°?\s*([EW])?"""
)

/** Обе координаты с десятичной запятой: «50,45 30,52». Проверяется первым. */
private val CommaPair = pairRegex("""[+-]?\d+,\d+""")

/** Десятичная точка или целые числа: «50.45, 30.52», «50, 30». */
private val DotPair = pairRegex("""[+-]?\d+(?:\.\d+)?""")

/** Широта и долгота из строки; null, если формат непонятен или значения вне диапазона. */
internal fun parseCoordinates(raw: String): Pair<Double, Double>? {
    val text = raw.trim().uppercase()
    val match = CommaPair.matchEntire(text) ?: DotPair.matchEntire(text) ?: return null
    val g = match.groupValues

    fun value(number: String, hemisphere: String): Double? {
        val v = number.replace(',', '.').toDoubleOrNull() ?: return null
        return if ((hemisphere == "S" || hemisphere == "W") && v > 0) -v else v
    }

    val lat = value(g[2], g[1].ifEmpty { g[3] }) ?: return null
    val lon = value(g[5], g[4].ifEmpty { g[6] }) ?: return null
    if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
    return lat to lon
}
