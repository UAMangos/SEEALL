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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.invisible.app.audio.AudioEngine
import com.invisible.app.audio.MusicPulse
import com.invisible.app.data.datastore.ScreensaverInfo
import com.invisible.app.data.datastore.ScreensaverSettings
import com.invisible.app.data.datastore.Screensavers
import com.invisible.app.data.datastore.SettingsRepository
import com.invisible.app.ui.components.HintText
import com.invisible.app.ui.components.Neon3DButton
import com.invisible.app.ui.components.ScreenScaffold
import com.invisible.app.ui.components.SectionTitle
import com.invisible.app.ui.theme.BodyStyle
import com.invisible.app.ui.theme.CaptionStyle
import com.invisible.app.ui.theme.NeonCyan
import com.invisible.app.ui.theme.NeonGreen
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(onBack: () -> Unit) {
    var page by remember { mutableStateOf(0) }
    BackHandler(enabled = page != 0) { page = 0 }

    if (page == 1) {
        ScreensaverPage(onBack = { page = 0 })
    } else {
        ScreenScaffold(title = "Настройки", onBack = onBack, accent = NeonCyan) {
            Volume3DSection(accent = NeonCyan) {
                Neon3DButton(
                    color = NeonCyan,
                    onClick = {
                        AudioEngine.click()
                        page = 1
                    },
                    modifier = Modifier.fillMaxWidth(),
                    depth = 8.dp,
                    cornerRadius = 16.dp,
                    verticalPadding = 14.dp,
                    fillWidth = true
                ) {
                    Text(
                        text = "Заставки",
                        style = BodyStyle.copy(color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    )
                }
            }
        }
    }
}

@Composable
private fun Volume3DSection(
    accent: Color,
    itemSpacing: Dp = 8.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val outerShape = RoundedCornerShape(22.dp)
    val innerShape = RoundedCornerShape(20.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(
                elevation = 16.dp,
                shape = outerShape,
                ambientColor = accent.copy(alpha = 0.30f),
                spotColor = Color.Black.copy(alpha = 0.90f)
            )
            .clip(outerShape)
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        accent.copy(alpha = 0.35f),
                        Color(0xFF070A12),
                        Color(0xFF030509)
                    )
                )
            )
            .padding(start = 1.5.dp, end = 1.5.dp, top = 1.dp, bottom = 6.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(innerShape)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color(0xFF212B40),
                            Color(0xFF141B29),
                            Color(0xFF0D121D)
                        )
                    )
                )
                .border(
                    width = 1.2.dp,
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.32f),
                            accent.copy(alpha = 0.45f),
                            Color.Black.copy(alpha = 0.70f)
                        )
                    ),
                    shape = innerShape
                )
                .padding(horizontal = 14.dp, vertical = 11.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(itemSpacing),
                content = content
            )
        }
    }
}

@Composable
private fun ScreensaverPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val enabledFlow = remember { SettingsRepository.enabledScreensavers(context) }
    val enabledIds by enabledFlow.collectAsState(initial = listOf(Screensavers.PLASMA))

    LaunchedEffect(Unit) {
        ScreensaverSettings.load(context)
        if (ScreensaverSettings.startS.value != 60) {
            ScreensaverSettings.setStartS(context, 60)
        }
    }

    ScreenScaffold(title = "Заставки", onBack = onBack, accent = NeonCyan) {
        SectionTitle("Заставки")
        Volume3DSection(accent = NeonCyan, itemSpacing = 8.dp) {
            Screensavers.all.forEach { info ->
                ScreensaverRow(info) {
                    if (info.id != Screensavers.CRACK) AudioEngine.click()
                    ScreensaverLauncher.request.value = info.id
                }
            }
            if (enabledIds.isEmpty()) {
                HintText("Сейчас выбрано ноль заставок: включите хотя бы одну тумблером.")
            }
        }
        EffectsLaunchCard()
    }
}

@Composable
private fun PlayChip(onClick: () -> Unit) {
    Neon3DButton(
        color = NeonCyan,
        onClick = onClick,
        depth = 4.dp,
        cornerRadius = 10.dp,
        horizontalPadding = 11.dp,
        verticalPadding = 5.dp
    ) {
        Text(text = "\u25B6", style = BodyStyle.copy(color = Color.White, fontSize = 13.sp))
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
verticalArrangement = Arrangement.spacedBy(1.dp)
) {
Text(
text = info.title,
style = BodyStyle.copy(
color = Color.White,
fontSize = 15.sp,
fontWeight = FontWeight.SemiBold
)
)
Text(text = info.description, style = CaptionStyle.copy(fontSize = 12.sp))
}
Spacer(Modifier.width(8.dp))
PlayChip(onPlay)
Spacer(Modifier.width(8.dp))
NeonSwitch(
checked = enabled,
accent = NeonGreen,
onCheckedChange = { value ->
if (value && info.id == Screensavers.CRACK) AudioEngine.playCrackHit() else AudioEngine.click()
scope.launch { SettingsRepository.setScreensaverEnabled(context, info.id, value) }
}
)
}
}
@Composable
private fun NeonSwitch(
checked: Boolean,
accent: Color,
onCheckedChange: (Boolean) -> Unit
) {
Switch(
checked = checked,
onCheckedChange = onCheckedChange,
colors = SwitchDefaults.colors(
checkedThumbColor = Color.White,
checkedTrackColor = accent,
uncheckedThumbColor = Color(0xFFAAAAAA),
uncheckedTrackColor = Color(0xFF232736),
uncheckedBorderColor = Color(0xFF4C536B)
)
)
}
@Composable
private fun EffectToggleRow(
title: String,
checked: Boolean,
accent: Color,
onCheckedChange: (Boolean) -> Unit
) {
Row(
modifier = Modifier.fillMaxWidth(),
verticalAlignment = Alignment.CenterVertically
) {
Text(
text = title,
modifier = Modifier.weight(1f),
style = BodyStyle.copy(
color = Color.White,
fontSize = 15.sp,
fontWeight = FontWeight.SemiBold
)
)
Spacer(Modifier.width(8.dp))
NeonSwitch(checked = checked, accent = accent, onCheckedChange = onCheckedChange)
}
}
private fun Context.findComponentActivity(): ComponentActivity? {
var c: Context? = this
while (c is ContextWrapper) {
if (c is ComponentActivity) return c
c = c.baseContext
}
return null
}
@Composable
private fun EffectsLaunchCard() {
val context = LocalContext.current
val scope = rememberCoroutineScope()
val pulseFlow = remember { SettingsRepository.isPulseEnabled(context) }
val pulseEnabled by pulseFlow.collectAsState(initial = false)
remember { MusicPulse.loadPrefs(context) }
val micOn by MusicPulse.micEnabled
var granted by remember { mutableStateOf(MusicPulse.hasPermission(context)) }
val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
granted = ok
}
val activity = remember(context) { context.findComponentActivity() }
DisposableEffect(activity) {
val lifecycle = activity?.lifecycle
val observer = LifecycleEventObserver { _, event ->
if (event == Lifecycle.Event.ON_RESUME) granted = MusicPulse.hasPermission(context)
}
lifecycle?.addObserver(observer)
onDispose { lifecycle?.removeObserver(observer) }
}
val musicBeatOn = pulseEnabled && !micOn
val micBeatOn = pulseEnabled && micOn
val allEffectsOn = pulseEnabled && micOn
val toggleMusic: (Boolean) -> Unit = { value ->
AudioEngine.click()
if (value) {
scope.launch { SettingsRepository.setPulseEnabled(context, true) }
MusicPulse.setMicEnabled(context, false)
if (!granted) launcher.launch(Manifest.permission.RECORD_AUDIO)
} else {
scope.launch { SettingsRepository.setPulseEnabled(context, false) }
}
}
val toggleMic: (Boolean) -> Unit = { value ->
AudioEngine.click()
if (value) {
scope.launch { SettingsRepository.setPulseEnabled(context, true) }
MusicPulse.setMicEnabled(context, true)
if (!granted) launcher.launch(Manifest.permission.RECORD_AUDIO)
} else {
MusicPulse.setMicEnabled(context, false)
}
}
val toggleAll: (Boolean) -> Unit = { value ->
AudioEngine.click()
if (value) {
scope.launch { SettingsRepository.setPulseEnabled(context, true) }
MusicPulse.setMicEnabled(context, true)
if (!granted) launcher.launch(Manifest.permission.RECORD_AUDIO)
} else {
scope.launch { SettingsRepository.setPulseEnabled(context, false) }
MusicPulse.setMicEnabled(context, false)
}
}
SectionTitle("Запуск эффектов")
Volume3DSection(accent = NeonGreen, itemSpacing = 4.dp) {
EffectToggleRow(
title = "В такт музыки",
checked = musicBeatOn,
accent = NeonCyan,
onCheckedChange = toggleMusic
)
HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
EffectToggleRow(
title = "В такт через микрофон",
checked = micBeatOn,
accent = NeonGreen,
onCheckedChange = toggleMic
)
if (pulseEnabled && !granted) {
Spacer(Modifier.height(2.dp))
HintText("Нужен доступ к звуку: без него заставка не слышит ритм.")
Neon3DButton(
color = NeonCyan,
onClick = {
AudioEngine.click()
launcher.launch(Manifest.permission.RECORD_AUDIO)
},
modifier = Modifier.fillMaxWidth(),
depth = 5.dp,
cornerRadius = 12.dp,
verticalPadding = 8.dp,
fillWidth = true
) {
Text(
text = "Разрешить",
style = BodyStyle.copy(color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
)
}
}
Spacer(Modifier.height(4.dp))
val actionColor = if (allEffectsOn) Color(0xFFFF3B5C) else NeonGreen
val actionLabel = if (allEffectsOn) "выключить все эффекты" else "включить все эффекты"
Neon3DButton(
color = actionColor,
onClick = { toggleAll(!allEffectsOn) },
modifier = Modifier.fillMaxWidth(),
depth = 5.dp,
cornerRadius = 13.dp,
verticalPadding = 9.dp,
fillWidth = true
) {
Text(
text = actionLabel,
style = BodyStyle.copy(color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
)
}
}
}