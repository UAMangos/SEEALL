@file:OptIn(ExperimentalTextApi::class)

package com.invisible.app.ui.screens

import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import com.invisible.app.R

/**
 * Шрифты экрана «Планета». Оба — вариативные (ось wght), лежат в res/font и лицензированы по SIL OFL:
 * Exo 2 — для цифр (координаты, время), Manrope — для обычных надписей. minSdk 33: вариативные шрифты
 * поддерживаются системой, сторонние библиотеки не нужны.
 */
private fun variable(resId: Int, weight: Int): Font =
    Font(
        resId = resId,
        weight = FontWeight(weight),
        variationSettings = FontVariation.Settings(FontVariation.weight(weight))
    )

internal val PlanetDigitsFont: FontFamily = FontFamily(
    variable(R.font.planet_exo2, 400),
    variable(R.font.planet_exo2, 500),
    variable(R.font.planet_exo2, 600),
    variable(R.font.planet_exo2, 700)
)

internal val PlanetTextFont: FontFamily = FontFamily(
    variable(R.font.planet_manrope, 400),
    variable(R.font.planet_manrope, 500),
    variable(R.font.planet_manrope, 600),
    variable(R.font.planet_manrope, 700)
)
