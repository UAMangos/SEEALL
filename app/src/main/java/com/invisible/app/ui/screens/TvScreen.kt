package com.invisible.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp
import com.invisible.app.ui.theme.BodyStyle

/** Раздел TV: пока заглушка. */
@Composable
fun TvScreen(onBack: () -> Unit) {
    RelaxFrame(title = "TV", onBack = onBack, accent = Color(0xFFFFD54A)) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Раздел в разработке", style = BodyStyle.copy(color = Color.White, fontSize = 20.sp))
        }
    }
}
