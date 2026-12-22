package com.invisible.app.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import kotlin.math.cos
import kotlin.math.sin

private const val SPARKS = 36
private const val CODE = "qwerty"
private val SPARK_COLORS = arrayOf(Color(0xFFFF4D8D), Color(0xFFFFC34D), Color(0xFF4DFFB0), Color(0xFF4DD8FF), Color(0xFFB28DFF))
private val ANSWER_BRUSH = Brush.linearGradient(SPARK_COLORS.toList())
private val DIR_X = FloatArray(SPARKS) { cos(it * 6.2831855f / SPARKS) }
private val DIR_Y = FloatArray(SPARKS) { sin(it * 6.2831855f / SPARKS) }

/** Ответ загадки: плавное проявление и разноцветный салют. */
@Composable
fun RelaxAnswer(answer: String, revealed: Boolean) {
    val progress = remember(answer) { Animatable(0f) }
    LaunchedEffect(revealed) {
        if (revealed) progress.animateTo(1f, tween(1400, easing = FastOutSlowInEasing))
        else progress.snapTo(0f)
    }
    Text(
        if (revealed) answer else "Нажми, чтобы увидеть ответ",
        style = if (revealed) TextStyle(brush = ANSWER_BRUSH, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        else TextStyle(color = Color.White.copy(alpha = 0.55f), fontSize = 16.sp),
        textAlign = TextAlign.Center,
        modifier = Modifier
            .drawBehind {
                val p = progress.value
                if (p <= 0f || p >= 1f) return@drawBehind
                for (i in 0 until SPARKS) {
                    val reach = (60 + (i % 4) * 26).dp.toPx() * p
                    val point = Offset(center.x + DIR_X[i] * reach, center.y + DIR_Y[i] * reach + 50.dp.toPx() * p * p)
                    drawCircle(SPARK_COLORS[i % SPARK_COLORS.size], (2 + i % 3).dp.toPx() * (1f - p * 0.6f), point, alpha = 1f - p)
                }
            }
            .graphicsLayer {
                if (revealed) {
                    val p = progress.value
                    alpha = p.coerceIn(0f, 1f)
                    scaleX = 0.7f + 0.3f * p
                    scaleY = scaleX
                }
            }
    )
}

/** Ввод кода для закрытого раздела. */
@Composable
fun RelaxCodeDialog(accent: Color, onDismiss: () -> Unit, onSuccess: () -> Unit) {
    var code by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(20.dp)
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.background(Color(0xFF0B1120), shape).border(1.dp, accent, shape).padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(if (wrong) "Неверный код" else "Введите код", color = if (wrong) Color(0xFFFF6B6B) else Color.White, fontSize = 16.sp)
            BasicTextField(
                value = code,
                onValueChange = { code = it; wrong = false },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (code == CODE) onSuccess() else { wrong = true; code = "" } }),
                textStyle = TextStyle(color = Color.White, fontSize = 22.sp, textAlign = TextAlign.Center),
                cursorBrush = SolidColor(accent),
                modifier = Modifier.background(Color.White.copy(alpha = 0.08f), shape).padding(12.dp)
            )
            Text("Нажмите «Готово» на клавиатуре", color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp)
        }
    }
}
