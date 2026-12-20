package com.invisible.app.ui.screens

import android.Manifest
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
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
import com.invisible.app.ui.components.ScreenScaffold
import com.invisible.app.ui.components.SectionTitle
import com.invisible.app.ui.theme.BodyStyle
import com.invisible.app.ui.theme.CaptionStyle
import com.invisible.app.ui.theme.NeonCyan
import com.invisible.app.ui.theme.NeonGreen
import java.util.Locale
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(onBack: () -> Unit) {
    var page by remember { mutableStateOf(0) }
    BackHandler(enabled = page != 0) { page = 0 }

    if (page == 1) {
        ScreensaverPage(onBack = { page = 0 })
    } else {
        ScreenScaffold(title = "настройки", onBack = onBack, accent = NeonCyan) {
            SButton(
                text = "заставки",
                accent = NeonCyan,
                fill = true,
                onClick = {
                    AudioEngine.click()
                    page = 1
                }
            )
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Объёмные элементы в стиле экрана «Мой телефон» (боковая стенка, выпуклая грань,
// стеклянный блик, неоновая окантовка).
// ─────────────────────────────────────────────────────────────────────────────

private val CardDepth = 7.dp
private val CardCorner = 16.dp

/** Объёмная карточка: тёмная боковая стенка, выпуклая грань, блик сверху и неоновая кромка. */
@Composable
private fun SCard(
    accent: Color,
    itemSpacing: Dp = 8.dp,
    verticalPadding: Dp = 12.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(CardCorner)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = CardDepth)
    ) {
        Box(
            Modifier
                .matchParentSize()
                .offset(y = CardDepth)
                .clip(shape)
                .background(
                    Brush.verticalGradient(
                        listOf(
                            lerp(Color(0xFF0B1120), accent, 0.50f),
                            lerp(Color(0xFF070C18), accent, 0.24f),
                            Color(0xFF03050B)
                        )
                    )
                )
                .border(1.dp, accent.copy(alpha = 0.55f), shape)
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(
                    Brush.verticalGradient(
                        0.0f to lerp(Color(0xFF22305A), accent, 0.30f),
                        0.42f to Color(0xFF131C38),
                        1.0f to Color(0xFF0A1022)
                    )
                )
                .drawBehind {
                    val r = CardCorner.toPx()
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            listOf(
                                Color.White.copy(alpha = 0.14f),
                                Color.White.copy(alpha = 0.04f),
                                Color.Transparent
                            ),
                            startY = 0f,
                            endY = size.height * 0.52f
                        ),
                        cornerRadius = CornerRadius(r, r)
                    )
                    val inset = r * 0.82f
                    drawLine(
                        color = Color.White.copy(alpha = 0.55f),
                        start = Offset(inset, 1.6.dp.toPx()),
                        end = Offset(size.width - inset, 1.6.dp.toPx()),
                        strokeWidth = 1.3.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
                .border(
                    width = 1.4.dp,
                    brush = Brush.linearGradient(
                        listOf(
                            accent.copy(alpha = 1.0f),
                            accent.copy(alpha = 0.40f),
                            accent.copy(alpha = 0.25f),
                            accent.copy(alpha = 0.75f)
                        )
                    ),
                    shape = shape
                )
                .padding(horizontal = 14.dp, vertical = verticalPadding),
            verticalArrangement = Arrangement.spacedBy(itemSpacing),
            content = content
        )
    }
}

/** Объёмная кнопка: при нажатии грань «вдавливается» к боковой стенке. */
@Composable
private fun SButton(
    text: String,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    fill: Boolean = false,
    depth: Dp = 7.dp,
    corner: Dp = 16.dp,
    horizontalPadding: Dp = 16.dp,
    verticalPadding: Dp = 14.dp,
    fontSize: Int = 17
) {
    val shape = RoundedCornerShape(corner)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val dip = if (pressed) depth * 0.6f else 0.dp

    Box(
        modifier = modifier
            .then(if (fill) Modifier.fillMaxWidth() else Modifier)
            .padding(bottom = depth)
    ) {
        Box(
            Modifier
                .matchParentSize()
                .offset(y = depth)
                .clip(shape)
                .background(
                    Brush.verticalGradient(
                        listOf(
                            lerp(Color(0xFF0B1120), accent, 0.60f),
                            lerp(Color(0xFF070C18), accent, 0.30f),
                            Color(0xFF03050B)
                        )
                    )
                )
                .border(1.dp, accent.copy(alpha = 0.60f), shape)
        )
        Box(
            modifier = Modifier
                .offset(y = dip)
                .then(if (fill) Modifier.fillMaxWidth() else Modifier)
                .clip(shape)
                .background(
                    Brush.verticalGradient(
                        0.0f to lerp(Color(0xFF2A3A6A), accent, 0.55f),
                        0.45f to lerp(Color(0xFF16204A), accent, 0.22f),
                        1.0f to Color(0xFF0C1226)
                    )
                )
                .drawBehind {
                    val r = corner.toPx()
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            listOf(
                                Color.White.copy(alpha = 0.22f),
                                Color.White.copy(alpha = 0.05f),
                                Color.Transparent
                            ),
                            startY = 0f,
                            endY = size.height * 0.55f
                        ),
                        cornerRadius = CornerRadius(r, r)
                    )
                    val inset = r * 0.8f
                    drawLine(
                        color = Color.White.copy(alpha = 0.65f),
                        start = Offset(inset, 1.6.dp.toPx()),
                        end = Offset(size.width - inset, 1.6.dp.toPx()),
                        strokeWidth = 1.3.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
                .border(
                    width = 1.5.dp,
                    brush = Brush.linearGradient(
                        listOf(
                            accent,
                            accent.copy(alpha = 0.45f),
                            accent.copy(alpha = 0.30f),
                            accent.copy(alpha = 0.85f)
                        )
                    ),
                    shape = shape
                )
                .clickable(
                    interactionSource = interaction,
                    indication = null,
                    role = Role.Button,
                    onClick = onClick
                )
                .padding(horizontal = horizontalPadding, vertical = verticalPadding),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = text,
                style = BodyStyle.copy(
                    color = Color.White,
                    fontSize = fontSize.sp,
                    fontWeight = FontWeight.Bold
                )
            )
        }
    }
}

/** Объёмный тумблер: утопленный жёлоб, светящаяся дорожка во включённом состоянии, выпуклый шарик. */
@Composable
private fun SSwitch(
    checked: Boolean,
    accent: Color,
    onCheckedChange: (Boolean) -> Unit
) {
    val t by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = tween(durationMillis = 180),
        label = "sswitch"
    )
    val trackShape = RoundedCornerShape(50)
    val trackW = 54.dp
    val trackH = 30.dp
    val thumb = 24.dp
    val margin = 3.dp
    val travel = trackW - thumb - margin * 2

    Box(
        modifier = Modifier
            .size(width = trackW, height = trackH)
            .toggleable(
                value = checked,
                role = Role.Switch,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onValueChange = onCheckedChange
            )
            .drawBehind {
                // неоновое свечение вокруг включённой дорожки
                if (t > 0.01f) {
                    drawRoundRect(
                        color = accent.copy(alpha = 0.30f * t),
                        topLeft = Offset(-3.dp.toPx(), -3.dp.toPx()),
                        size = androidx.compose.ui.geometry.Size(size.width + 6.dp.toPx(), size.height + 6.dp.toPx()),
                        cornerRadius = CornerRadius(size.height, size.height)
                    )
                }
            }
            .clip(trackShape)
            .background(
                Brush.verticalGradient(
                    listOf(
                        lerp(Color(0xFF05080F), lerp(accent, Color.Black, 0.25f), t),
                        lerp(Color(0xFF111A2E), accent, t)
                    )
                )
            )
            .border(
                width = 1.3.dp,
                brush = Brush.verticalGradient(
                    listOf(
                        lerp(Color(0xFF020409), Color.White.copy(alpha = 0.55f), t),
                        lerp(Color(0xFF5A6C94), accent, t)
                    )
                ),
                shape = trackShape
            ),
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .offset(x = margin + travel * t)
                .size(thumb)
                .shadow(5.dp, CircleShape, ambientColor = Color.Black, spotColor = Color.Black)
                .clip(CircleShape)
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.White,
                            lerp(Color(0xFFC3CEE6), Color(0xFFEAFFF4), t),
                            Color(0xFF8795B3)
                        )
                    )
                )
                .border(1.dp, Color.White.copy(alpha = 0.7f), CircleShape)
        )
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

    ScreenScaffold(title = "заставки", onBack = onBack, accent = NeonCyan) {
        SectionTitle("заставки")
        SCard(accent = NeonCyan, itemSpacing = 8.dp) {
            Screensavers.all.forEach { info ->
                ScreensaverRow(info) {
                    if (info.id != Screensavers.CRACK) AudioEngine.click()
                    ScreensaverLauncher.request.value = info.id
                }
            }
            if (enabledIds.isEmpty()) {
                HintText("сейчас выбрано ноль заставок: включите хотя бы одну тумблером.")
            }
        }
        EffectsLaunchCard()
    }
}

@Composable
private fun PlayChip(onClick: () -> Unit) {
    SButton(
        text = "\u25B6",
        accent = NeonCyan,
        onClick = onClick,
        depth = 4.dp,
        corner = 10.dp,
        horizontalPadding = 11.dp,
        verticalPadding = 5.dp,
        fontSize = 13
    )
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
                text = info.title.lowercase(Locale.getDefault()),
                style = BodyStyle.copy(
                    color = Color(0xFFF0F5FF),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
            )
            Text(
                text = info.description.lowercase(Locale.getDefault()),
                style = CaptionStyle.copy(color = Color(0xFFB6C3DA), fontSize = 12.sp)
            )
        }
        Spacer(Modifier.width(8.dp))
        PlayChip(onPlay)
        Spacer(Modifier.width(8.dp))
        SSwitch(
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
private fun EffectToggleRow(
    title: String,
    checked: Boolean,
    accent: Color,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(40.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            modifier = Modifier.weight(1f),
            style = BodyStyle.copy(
                color = Color(0xFFF0F5FF),
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold
            )
        )
        Spacer(Modifier.width(8.dp))
        SSwitch(checked = checked, accent = accent, onCheckedChange = onCheckedChange)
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

    // два тумблера взаимоисключающие: «в такт музыки» (звук приложения) и «через микрофон»
    val musicBeatOn = pulseEnabled && !micOn
    val micBeatOn = pulseEnabled && micOn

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
            // раньше здесь выключался только микрофон, а pulse оставался включённым,
            // из-за чего тумблер «в такт музыки» сам загорался. Теперь гасим оба.
            MusicPulse.setMicEnabled(context, false)
            scope.launch { SettingsRepository.setPulseEnabled(context, false) }
        }
    }

    SectionTitle("запуск эффектов")
    SCard(accent = NeonGreen, itemSpacing = 2.dp, verticalPadding = 8.dp) {
        EffectToggleRow(
            title = "в такт музыки",
            checked = musicBeatOn,
            accent = NeonCyan,
            onCheckedChange = toggleMusic
        )
        HorizontalDivider(color = Color.White.copy(alpha = 0.14f))
        EffectToggleRow(
            title = "в такт через микрофон",
            checked = micBeatOn,
            accent = NeonGreen,
            onCheckedChange = toggleMic
        )
        if (pulseEnabled && !granted) {
            Spacer(Modifier.height(2.dp))
            HintText("нужен доступ к звуку: без него заставка не слышит ритм.")
            SButton(
                text = "разрешить",
                accent = NeonCyan,
                fill = true,
                depth = 5.dp,
                corner = 12.dp,
                verticalPadding = 8.dp,
                fontSize = 14,
                onClick = {
                    AudioEngine.click()
                    launcher.launch(Manifest.permission.RECORD_AUDIO)
                }
            )
        }
    }
}
