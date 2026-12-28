package com.invisible.app.ui.screens

/** Запрещённое по названию: взрослое, насилие, продажи и реклама. */
internal val Banned = Regex(
    "\\b(xxx|sex|sexy|porn\\w*|erot\\w*|adult|playboy|hustler|brazzers|18\\+|shop\\w*|teleshop\\w*|qvc\\w*|hsn|hse\\w*|juwelo|mediashop|sonnenklar|jewel\\w*|televendit\\w*|teletienda|infomercial\\w*|ideal world|tjc|promo|advert\\w*|" +
        "ufc|mma|fight\\w*|wrestling|horror|crimes?\\b)|эрот|порно|магазин|реклам|ужас|криминал",
    RegexOption.IGNORE_CASE
)
