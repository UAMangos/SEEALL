package com.invisible.app.ui.screens

/** Запрещённое по названию: взрослое, насилие, продажи и реклама. */
internal val Banned = Regex(
    "\\b(xxx|sex|sexy|porn\\w*|erot\\w*|adult|playboy|hustler|brazzers|18\\+|shop\\w*|teleshop\\w*|qvc\\w*|hsn|hse\\w*|juwelo|mediashop|sonnenklar|jewel\\w*|televendit\\w*|teletienda|infomercial\\w*|ideal world|tjc|promo|advert\\w*|" +
        "ufc|mma|gore|slasher|scary|zombie\\w*|\\w*uzhas|boets|боец|fight\\w*|wrestling|horror|crimes?\\b)|эрот|порно|магазин|реклам|ужас|криминал",
    RegexOption.IGNORE_CASE
)

/** Ключ канала без качества, города в скобках и сдвига по времени: «Россия 1 HD +2 (Орёл)» = «россия 1». */
internal fun channelKey(name: String): String = name.lowercase()
    .replace(Regex("""\([^)]*\)|\[[^\]]*\]"""), " ")
    .replace(Regex("""\+\d+\b|\b(uhd|fhd|hd|sd|4k|international)\b"""), " ")
    .replace(Regex("""\s+"""), " ").trim()
    .ifEmpty { name.lowercase() }
