package com.invisible.app.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.invisible.app.ui.theme.BodyStyle

@Composable
fun GamesHubScreen(onBack: () -> Unit, onOpen: (String) -> Unit) {
    val time = rememberRelaxTime()
    val path = remember { Path() }
    val shape = RoundedCornerShape(28.dp)
    RelaxFrame(title = "Игры", onBack = onBack, accent = Color(0xFFFFD54A)) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(start = 24.dp, end = 24.dp, top = 110.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            RelaxButton("⏰ Утро понедельника", Color(0xFFFFD54A), Modifier.fillMaxWidth()) { onOpen("games_monday") }
            Column(
                Modifier.fillMaxWidth().clip(shape)
                    .background(Brush.verticalGradient(listOf(Color(0xFF241252), Color(0xFF0A0722))))
                    .border(1.dp, Color(0xAAFF4FD8), shape)
                    .clickable { onOpen("games_puzzles") }.padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Canvas(Modifier.size(220.dp)) { fifteenIcon(time.value, path) }
                Text("15шки", style = BodyStyle.copy(color = Color.White, fontSize = 24.sp))
            }
        }
    }
}
