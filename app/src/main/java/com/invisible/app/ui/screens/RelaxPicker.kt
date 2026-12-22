package com.invisible.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog

/** Компактное меню выбора раздела или настройки. */
@Composable
internal fun RelaxPickerDialog(
    title: String, options: List<String>, accent: Color, isOn: (Int) -> Boolean,
    about: List<String>?, onClose: () -> Unit, onPick: (Int) -> Unit
) = Dialog(onDismissRequest = onClose) {
    val shape = RoundedCornerShape(16.dp)
    val rowShape = RoundedCornerShape(10.dp)
    Column(
        Modifier
            .width(250.dp)
            .heightIn(max = 440.dp)
            .background(Color(0xF20B1120), shape)
            .border(1.dp, accent.copy(alpha = 0.7f), shape)
            .padding(8.dp)
            .verticalScroll(rememberScrollState())
    ) {
        Text(title, color = accent, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
        options.forEachIndexed { i, name ->
            val on = isOn(i)
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(rowShape)
                    .background(if (on) accent.copy(alpha = 0.18f) else Color.Transparent)
                    .clickable { onPick(i) }
                    .padding(horizontal = 10.dp, vertical = 7.dp)
            ) {
                Text(name, color = if (on) accent else Color.White, fontSize = 15.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal)
                if (about != null) Text(about[i], color = Color.White.copy(alpha = 0.55f), fontSize = 11.sp, lineHeight = 13.sp)
            }
        }
    }
}
