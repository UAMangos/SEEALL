package com.invisible.app.ui.screens

import android.Manifest
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.invisible.app.audio.AudioEngine
import com.invisible.app.audio.MusicPulse
import com.invisible.app.data.datastore.ExitMode
import com.invisible.app.data.datastore.ScreensaverInfo
import com.invisible.app.data.datastore.ScreensaverSettings
import com.invisible.app.data.datastore.Screensavers
import com.invisible.app.data.datastore.SettingsRepository
import com.invisible.app.ui.components.HintText
import com.invisible.app.ui.components.Neon3DButton
import com.invisible.app.ui.components.NeonButton
import com.invisible.app.ui.components.NeonCard
import com.invisible.app.ui.components.ScreenScaffold
import com.invisible.app.ui.components.SectionTitle
import com.invisible.app.ui.theme.BodyStyle
import com.invisible.app.ui.theme.CaptionStyle
import com.invisible.app.ui.theme.NeonCyan
import com.invisible.app.ui.theme.NeonGreen
import kotlinx.coroutines.launch

/**
 * Экран «Настройки»: главная страница с кнопкой «заставки» (кнопка звука теперь на главном экране под «Настройки»). Всё, что относится к заставке
 * (список заставок и пульс под музыку), живёт на странице «Заставка». Сюда будут добавляться другие пункты.
 */
@Composable
fun SettingsScreen(onBack: () -> Unit) {
    // 0 — главная страница настроек, 1 — страница «заставки»
    var page by remember { mutableStateOf(0) }
    BackHandler(enabled = page != 0) { page = 0 }

    if (page == 1) {
        ScreensaverPage(onBack = { page = 0 })
    } else {
        ScreenScaffold(title = "Настройки", onBack = onBack, accent = NeonCyan) {
            Neon3DButton(
                color = NeonCyan,
                onClick = {
                    AudioEngine.click()
                    page = 1
                },
                modifier = Modifier.fillMaxWidth(),
                depth = 7.dp,
                cornerRadius = 16.dp,
                verticalPadding = 14.dp,
                fillWidth = true
            ) {
                Text(
                    text = "заставки",
                    style = BodyStyle.copy(color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                )
            }
        }
    }
}

/** Страница «Заставка»: список заставок (тумблер и ▶ у каждой) и пульс под музыку. */
@Composable
private fun ScreensaverPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val enabledFlow = remember { SettingsRepository.enabledScreensavers(context) }
    val enabledIds by enabledFlow.collectAsState(initial = listOf(Screensavers.PLASMA))

    ScreenScaffold(title = "заставки", onBack = onBack, accent = NeonCyan) {
        NeonCard(color = NeonCyan) {
            Screensavers.all.forEach { info ->
                ScreensaverRow(info) {
                    // у «Разбитого экрана» звук удара играет сама заставка
                    if (info.id != Screensavers.CRACK) AudioEngine.click()
                    ScreensaverLauncher.request.value = info.id
                }
            }
            if (enabledIds.isEmpty()) {
                HintText("Сейчас выбрано ноль заставок: включите хотя бы одну тумблером.")
            }
        }
        LaunchCard()
        PulseCard()
    }
}

/** Выбор из нескольких вариантов в одну строку: заголовок и ряд равных по ширине «таблеток». */
@Composable
private fun ChoiceRow(title: String, labels: List<String>, selected: Int, color: Color, onSelect: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = title,
            style = BodyStyle.copy(color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        )
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            labels.forEachIndexed { i, label ->
                val on = i == selected
                val shape = RoundedCornerShape(10.dp)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(shape)
                        .background(if (on) color.copy(alpha = 0.22f) else Color(0xFF1A1A26))
                        .border(1.dp, if (on) color else Color(0xFF3A3A4A), shape)
                        .clickable { if (!on) onSelect(i) }
                        .padding(vertical = 9.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        style = BodyStyle.copy(
                            color = if (on) Color.White else Color(0xFFAAAAB8),
                            fontSize = 13.sp,
                            fontWeight = if (on) FontWeight.Bold else FontWeight.Normal
                        )
                    )
                }
            }
        }
    }
}

/** Когда запускать заставку, сколько её показывать и как из неё выходить (для Вихря и Радужной волны). */
@Composable
private fun LaunchCard() {
    val context = LocalContext.current
    remember { ScreensaverSettings.load(context) }
    val startS by ScreensaverSettings.startS
    val durMin by ScreensaverSettings.durationMin
    val exitMode by ScreensaverSettings.exitMode

    val startLabels = ScreensaverSettings.startOptionsS.map { if (it < 60) "$it с" else "${it / 60} мин" }
    val durLabels = ScreensaverSettings.durationOptionsMin.map { "$it мин" }

    SectionTitle("Запуск и выход")
    NeonCard(color = NeonCyan) {
        ChoiceRow(
            title = "Когда запускать",
            labels = startLabels,
            selected = ScreensaverSettings.startOptionsS.indexOf(startS).coerceAtLeast(0),
            color = NeonCyan
        ) { i ->
            AudioEngine.click()
            ScreensaverSettings.setStartS(context, ScreensaverSettings.startOptionsS[i])
        }
        Spacer(Modifier.height(10.dp))
        ChoiceRow(
            title = "Сколько показывать",
            labels = durLabels,
            selected = ScreensaverSettings.durationOptionsMin.indexOf(durMin).coerceAtLeast(0),
            color = NeonCyan
        ) { i ->
            AudioEngine.click()
            ScreensaverSettings.setDurationMin(context, ScreensaverSettings.durationOptionsMin[i])
        }
        Spacer(Modifier.height(10.dp))
        ChoiceRow(
            title = "Как выйти (Вихрь, Волна)",
            labels = ExitMode.labels,
            selected = exitMode,
            color = NeonCyan
        ) { i ->
            AudioEngine.click()
            ScreensaverSettings.setExitMode(context, i)
        }
    }
}

/** Маленькая объёмная кнопка «запустить сейчас». */
@Composable
private fun PlayChip(onClick: () -> Unit) {
    Neon3DButton(
        color = NeonCyan,
        onClick = onClick,
        depth = 4.dp,
        cornerRadius = 10.dp,
        horizontalPadding = 12.dp,
        verticalPadding = 5.dp
    ) {
        Text(text = "▶", style = BodyStyle.copy(color = Color.White, fontSize = 14.sp))
    }
}

@Composable
private fun ScreensaverRow(info: ScreensaverInfo, onPlay: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val flow = remember(info.id) { SettingsRepository.isScreensaverEnabled(context, info.id) }
    val enabled by flow.collectAsState(initial = info.enabledByDefault)

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = info.title,
                style = BodyStyle.copy(
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold
                )
            )
            Text(text = info.description, style = CaptionStyle.copy(fontSize = 13.sp))
        }
        Spacer(Modifier.width(8.dp))
        PlayChip(onPlay)
        Spacer(Modifier.width(8.dp))
        Switch(
            checked = enabled,
            onCheckedChange = { value ->
                // у «Разбитого экрана» при включении звучит треск стекла, у остальных обычный щелчок
                if (value && info.id == Screensavers.CRACK) AudioEngine.playCrackHit() else AudioEngine.click()
                scope.launch { SettingsRepository.setScreensaverEnabled(context, info.id, value) }
            },
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = NeonGreen,
                uncheckedThumbColor = Color(0xFFAAAAAA),
                uncheckedTrackColor = Color(0xFF2A2A36),
                uncheckedBorderColor = Color(0xFF555566)
            )
        )
    }
}

/** Ищет Activity под обёртками контекста (нужна ради жизненного цикла: перепроверить разрешение при возврате). */
private fun Context.findComponentActivity(): ComponentActivity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is ComponentActivity) return c
        c = c.baseContext
    }
    return null
}

/**
 * Карточка «Пульс»: один выбор источника — «Выкл», «Музыка» (плеер приложения) или «Микрофон» (звук вокруг).
 * Для обоих источников нужен доступ к звуку (RECORD_AUDIO). Он перепроверяется при каждом возврате на экран
 * (ON_RESUME): пользователь мог выдать или отозвать его в системных настройках.
 */
@Composable
private fun PulseCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val flow = remember { SettingsRepository.isPulseEnabled(context) }
    val enabled by flow.collectAsState(initial = false)
    remember { MusicPulse.loadPrefs(context) }
    val micOn by MusicPulse.micEnabled
    var granted by remember { mutableStateOf(MusicPulse.hasPermission(context)) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok
    }

    // ON_RESUME: observer получает событие и сразу при подписке, если экран уже на переднем плане
    val activity = remember(context) { context.findComponentActivity() }
    DisposableEffect(activity) {
        val lifecycle = activity?.lifecycle
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) granted = MusicPulse.hasPermission(context)
        }
        lifecycle?.addObserver(observer)
        onDispose { lifecycle?.removeObserver(observer) }
    }

    val source = if (!enabled) 0 else if (micOn) 2 else 1

    SectionTitle("Пульс")
    NeonCard(color = NeonGreen) {
        ChoiceRow(
            title = "Движение в такт",
            labels = listOf("Выкл", "Музыка", "Микрофон"),
            selected = source,
            color = NeonGreen
        ) { i ->
            AudioEngine.click()
            when (i) {
                0 -> scope.launch { SettingsRepository.setPulseEnabled(context, false) }
                1 -> {
                    scope.launch { SettingsRepository.setPulseEnabled(context, true) }
                    MusicPulse.setMicEnabled(context, false)
                }
                else -> {
                    scope.launch { SettingsRepository.setPulseEnabled(context, true) }
                    MusicPulse.setMicEnabled(context, true)
                }
            }
            if (i != 0 && !granted) launcher.launch(Manifest.permission.RECORD_AUDIO)
        }
        Spacer(Modifier.height(8.dp))
        when {
            source == 0 -> HintText("Заставка движется сама, без реакции на звук.")
            !granted -> {
                HintText("Нужен доступ к звуку: без него заставка не слышит ритм.")
                Spacer(Modifier.height(8.dp))
                NeonButton(text = "Разрешить", color = NeonGreen) {
                    AudioEngine.click()
                    launcher.launch(Manifest.permission.RECORD_AUDIO)
                }
            }
            source == 1 -> HintText("Заставка отзывается на музыку приложения.")
            else -> HintText("Слушает звук вокруг. Ничего не записывается и никуда не отправляется.")
        }
    }
}
