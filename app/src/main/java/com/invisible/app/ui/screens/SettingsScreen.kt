package com.invisible.app.ui.screens

import androidx.compose.runtime.DisposableEffect
import com.invisible.app.compass.NorthTone
import com.invisible.app.compass.CompassSound
import android.Manifest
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
import com.invisible.app.audio.AudioEngine
import com.invisible.app.audio.MusicPulse
import com.invisible.app.data.datastore.ScreensaverInfo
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
            CompassNorthToneCard()
        }
    }
}

@Composable
private fun CompassNorthToneCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val toneId by remember { SettingsRepository.compassNorthTone(context) }
        .collectAsState(initial = NorthTone.PULSE.id)
    val selected = NorthTone.fromId(toneId)
    val previewSound = remember { CompassSound() }
    DisposableEffect(previewSound) {
        onDispose { previewSound.release() }
    }

    SectionTitle("Компас · звук Севера (N)")
    NeonCard(color = NeonCyan) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            NorthTone.entries.forEach { tone ->
                val isSelected = tone == selected
                val rowShape = RoundedCornerShape(10.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(rowShape)
                        .background(if (isSelected) NeonCyan.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.03f))
                        .border(1.dp, if (isSelected) NeonCyan else Color.White.copy(alpha = 0.10f), rowShape)
                        .clickable {
                            if (tone == NorthTone.OFF) AudioEngine.click() else previewSound.previewNorth(tone)
                            scope.launch { SettingsRepository.setCompassNorthTone(context, tone.id) }
                        }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = tone.title,
                            style = BodyStyle.copy(
                                color = if (isSelected) NeonCyan else Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        )
                        Text(
                            text = tone.subtitle,
                            style = CaptionStyle.copy(fontSize = 12.sp)
                        )
                    }
                    if (tone != NorthTone.OFF) {
                        Spacer(Modifier.width(8.dp))
                        NorthPlayChip { previewSound.previewNorth(tone) }
                    }
                }
            }
        }
    }
}

@Composable
private fun NorthPlayChip(onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(NeonCyan.copy(alpha = 0.18f))
            .border(1.dp, NeonCyan, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text = "▶", style = BodyStyle.copy(color = NeonCyan, fontSize = 14.sp))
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
        PulseCard()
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

/** Цвет кнопки «Выключить». */
private val NeonOff = Color(0xFFFF4D6D)

/** Тумблер «движение в такт» (по умолчанию выключен), переключатель микрофона и запрос доступа к звуку. */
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
    val switchColors = SwitchDefaults.colors(
        checkedThumbColor = Color.White,
        checkedTrackColor = NeonGreen,
        uncheckedThumbColor = Color(0xFFAAAAAA),
        uncheckedTrackColor = Color(0xFF2A2A36),
        uncheckedBorderColor = Color(0xFF555566)
    )

    SectionTitle("Пульс")
    NeonCard(color = NeonGreen) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = "движение в такт",
                    style = BodyStyle.copy(
                        color = Color.White,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                )
                Text(
                    text = "заставка откликается на такт музыки",
                    style = CaptionStyle.copy(fontSize = 13.sp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Switch(
                checked = enabled,
                onCheckedChange = { value ->
                    AudioEngine.click()
                    scope.launch { SettingsRepository.setPulseEnabled(context, value) }
                    if (value && !granted) launcher.launch(Manifest.permission.RECORD_AUDIO)
                },
                colors = switchColors
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Слушать через микрофон",
                modifier = Modifier.weight(1f),
                style = BodyStyle.copy(
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold
                )
            )
            Spacer(Modifier.width(12.dp))
            Switch(
                checked = micOn,
                onCheckedChange = { value ->
                    AudioEngine.click()
                    MusicPulse.setMicEnabled(context, value)
                    if (value && !granted) launcher.launch(Manifest.permission.RECORD_AUDIO)
                },
                colors = switchColors
            )
        }
        Spacer(Modifier.height(10.dp))
        // «Включить» ↔ «Выключить»: пульс и микрофон включены вместе и разрешение выдано — предлагаем выключить
        val pulseActive = enabled && micOn && granted
        if (pulseActive) {
            NeonButton(text = "Выключить", color = NeonOff) {
                AudioEngine.click()
                scope.launch { SettingsRepository.setPulseEnabled(context, false) }
                MusicPulse.setMicEnabled(context, false)
            }
        } else {
            NeonButton(text = "Включить", color = NeonGreen) {
                AudioEngine.click()
                scope.launch { SettingsRepository.setPulseEnabled(context, true) }
                MusicPulse.setMicEnabled(context, true)
                if (!granted) launcher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }
}
