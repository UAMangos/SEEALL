package com.invisible.app.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import kotlin.math.PI
import kotlin.math.sin

// Защита AMOLED от выгорания (Galaxy S24): сверхмедленный микро-дрейф картинки и мягкое приглушение яркости.
private const val DRIFT_X = 0.015f                         // амплитуда дрейфа по ширине (±1,5% экрана)
private const val DRIFT_Y = 0.012f                         // амплитуда дрейфа по высоте (±1,2% экрана)
private const val DRIFT_W_X = (2.0 * PI / 97.0).toFloat()  // период 97 с
private const val DRIFT_W_Y = (2.0 * PI / 131.0).toFloat() // период 131 с: траектория не повторяется (фигура Лиссажу)
private const val DIM_START_S = 180f                       // приглушение начинается через 3 минуты работы заставки
private const val DIM_RAMP_S = 120f                        // и плавно нарастает ещё 2 минуты
private const val DIM_MAX = 0.45f                          // максимум: яркость падает до ~55%

/**
 * Обёртка для заставок: содержимое очень медленно «плавает» по экрану (±1–2%), а после нескольких минут работы
 * поверх него мягко нарастает чёрная вуаль. Всё считается в graphicsLayer и drawBehind по общему кадровому таймеру
 * [frameSeconds]: рекомпозиций и аллокаций в кадре нет. Время отсчитывается от появления обёртки в композиции.
 * Фон за обёрткой (чёрный) не двигается, поэтому по краям при дрейфе видна только чернота.
 */
@Composable
fun AmoledGuard(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val clock = frameSeconds()
    val t0 = remember { floatArrayOf(-1f) }
    Box(modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val c = clock.value
                    if (t0[0] < 0f) t0[0] = c
                    val t = c - t0[0]
                    translationX = size.width * DRIFT_X * sin(t * DRIFT_W_X)
                    translationY = size.height * DRIFT_Y * sin(t * DRIFT_W_Y + 1.3f)
                },
            content = content
        )
        // вуаль не перехватывает касания: у Box без pointerInput их обработки нет
        Box(
            Modifier
                .fillMaxSize()
                .drawBehind {
                    val c = clock.value
                    if (t0[0] < 0f) t0[0] = c
                    val x = ((c - t0[0] - DIM_START_S) / DIM_RAMP_S).coerceIn(0f, 1f)
                    val a = DIM_MAX * x * x * (3f - 2f * x)
                    if (a > 0.003f) drawRect(Color.Black, alpha = a)
                }
        )
    }
}
