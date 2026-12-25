package com.invisible.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Composable
fun GamesHubScreen(onBack: () -> Unit, onOpen: (String) -> Unit) {
    RelaxFrame(title = "Игры", onBack = onBack, accent = Color(0xFFFFD54A)) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().padding(start = 24.dp, end = 24.dp, top = 110.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            RelaxButton("⏰ Утро понедельника", Color(0xFFFFD54A), Modifier.fillMaxWidth()) { onOpen("games_monday") }
            RelaxButton("⚡ Пятнашки: световые трубки", Color(0xFF00F3FF), Modifier.fillMaxWidth()) { onOpen("games_pipes") }
        }
    }
}
