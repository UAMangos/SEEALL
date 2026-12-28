package com.invisible.app.ui.screens

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.invisible.app.ui.components.Back3DButton
import com.invisible.app.ui.theme.BodyStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import kotlin.random.Random

private val Gold = Color(0xFFFFD54A)

private data class TvChannel(val name: String, val url: String, val agent: String?, val referrer: String?)

private val Countries = listOf(
    "ua" to "Украина", "pl" to "Польша", "de" to "Германия", "it" to "Италия",
    "fr" to "Франция", "uk" to "Великобритания", "us" to "США"
)

/** Только данные из плейлиста iptv-org: http(s)-ссылки, без взрослых каналов и без DASH (плеера для него нет). */
private fun parseM3u(text: String): List<TvChannel> {
    val result = mutableListOf<TvChannel>()
    var name: String? = null
    var agent: String? = null
    var referrer: String? = null
    var adult = false
    for (line in text.lineSequence().map { it.trim() }) {
        when {
            line.startsWith("#EXTINF") -> {
                name = line.substringAfterLast("\",", line.substringAfter(',')).trim()
                adult = line.contains("XXX", ignoreCase = false)
                agent = null
                referrer = null
            }
            line.startsWith("#EXTVLCOPT:http-user-agent=") -> agent = line.substringAfter('=')
            line.startsWith("#EXTVLCOPT:http-referrer=") -> referrer = line.substringAfter('=')
            line.startsWith("http://") || line.startsWith("https://") -> {
                val title = name
                if (!title.isNullOrEmpty() && !adult && !line.substringBefore('?').endsWith(".mpd")) {
                    result += TvChannel(title, line, agent, referrer)
                }
                name = null
            }
        }
    }
    return result
}

private fun download(code: String): List<TvChannel>? = runCatching {
    val connection = URL("https://iptv-org.github.io/iptv/countries/$code.m3u").openConnection() as HttpURLConnection
    connection.connectTimeout = 10_000
    connection.readTimeout = 15_000
    try {
        parseM3u(connection.inputStream.bufferedReader().use { it.readText() })
    } finally {
        connection.disconnect()
    }
}.getOrNull()

/** Раздел TV: объёмный телевизор, касание экрана разворачивает эфир на весь дисплей. */
@Composable
fun TvScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    val prefs = remember { context.getSharedPreferences("tv", Context.MODE_PRIVATE) }
    var country by remember { mutableStateOf(prefs.getString("country", "ua") ?: "ua") }
    var channels by remember { mutableStateOf(emptyList<TvChannel>()) }
    var current by remember { mutableStateOf<TvChannel?>(null) }
    var status by remember { mutableStateOf("Ищем каналы…") }
    var aspect by remember { mutableFloatStateOf(16f / 9f) }
    var full by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }

    val player = remember {
        ExoPlayer.Builder(context).build().apply {
            setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true
            )
            setHandleAudioBecomingNoisy(true)
        }
    }

    PuzzleFullScreen()

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_BUFFERING) status = "Настройка…"
                if (playbackState == Player.STATE_READY) status = ""
                if (playbackState == Player.STATE_ENDED) status = "Нет сигнала"
            }
            override fun onPlayerError(error: PlaybackException) {
                status = "Нет сигнала"
            }
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    aspect = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
                }
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
            view.keepScreenOn = false
        }
    }

    // в фоне эфир не играет, при возврате продолжается с прямого эфира
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner, player) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) player.pause()
            if (event == Lifecycle.Event.ON_START && current != null) {
                player.seekToDefaultPosition()
                player.play()
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }

    fun tune(channel: TvChannel) {
        current = channel
        status = "Настройка…"
        aspect = 16f / 9f
        view.keepScreenOn = true
        val http = DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true)
        channel.agent?.let { http.setUserAgent(it) }
        channel.referrer?.let { http.setDefaultRequestProperties(mapOf("Referer" to it)) }
        player.setMediaSource(DefaultMediaSourceFactory(http).createMediaSource(MediaItem.fromUri(channel.url)))
        player.prepare()
        player.play()
    }

    LaunchedEffect(country, reload) {
        player.stop()
        current = null
        channels = emptyList()
        view.keepScreenOn = false
        status = "Ищем каналы…"
        val loaded = withContext(Dispatchers.IO) { download(country) }
        if (loaded.isNullOrEmpty()) {
            status = "Нет связи. Коснитесь, чтобы повторить"
        } else {
            channels = loaded
            tune(loaded.first())
        }
    }

    val activity = context as? Activity
    DisposableEffect(full) {
        activity?.requestedOrientation =
            if (full) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        onDispose { activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
    }
    BackHandler(enabled = full) { full = false }

    fun chooseCountry(code: String) {
        country = code
        prefs.edit().putString("country", code).apply()
    }

    val countryMenu: @Composable (Modifier, () -> Unit, () -> Unit) -> Unit = { modifier, opened, closed ->
        Picker(Countries.first { it.first == country }.second, Countries, { it.second }, modifier, opened, closed) {
            chooseCountry(it.first)
        }
    }
    val channelMenu: @Composable (Modifier, () -> Unit, () -> Unit) -> Unit = { modifier, opened, closed ->
        Picker(current?.name ?: "Канал", channels, { it.name }, modifier, opened, closed) { tune(it) }
    }

    if (full) {
        var controls by remember { mutableStateOf(true) }
        var menu by remember { mutableStateOf(false) }
        LaunchedEffect(controls, menu) {
            if (controls && !menu) {
                delay(3000)
                controls = false
            }
        }
        Box(Modifier.fillMaxSize().background(Color.Black).clickable { controls = !controls }) {
            Video(player, aspect, Modifier.align(Alignment.Center))
            Signal(status, Modifier.fillMaxSize())
            if (controls) {
                Back3DButton(
                    onClick = { full = false },
                    modifier = Modifier.align(Alignment.TopStart).displayCutoutPadding().padding(16.dp),
                    color = Gold
                )
                val opened = { menu = true }
                val closed = { menu = false }
                channelMenu(Modifier.align(Alignment.BottomStart).displayCutoutPadding().padding(16.dp).width(260.dp), opened, closed)
                countryMenu(Modifier.align(Alignment.BottomEnd).displayCutoutPadding().padding(16.dp).width(240.dp), opened, closed)
            }
        }
    } else {
        Column(
            Modifier
                .fillMaxSize()
                .background(Brush.radialGradient(listOf(Color(0xFF14243F), Color(0xFF03060D))))
                .statusBarsPadding()
                .displayCutoutPadding()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            Back3DButton(onClick = onBack, color = Gold)
            Spacer(Modifier.height(16.dp))
            TvSet {
                Box(
                    Modifier.fillMaxSize().clickable { if (current != null) { full = true } else { reload++ }; Unit },
                    contentAlignment = Alignment.Center
                ) {
                    Video(player, aspect, Modifier)
                    Signal(status, Modifier.fillMaxSize())
                }
            }
            countryMenu(Modifier.fillMaxWidth(), {}, {})
            channelMenu(Modifier.fillMaxWidth(), {}, {})
        }
    }
}

@Composable
private fun Video(player: ExoPlayer, aspect: Float, modifier: Modifier) {
    var texture by remember { mutableStateOf<TextureView?>(null) }
    AndroidView(
        factory = { TextureView(it).also { v -> texture = v; player.setVideoTextureView(v) } },
        modifier = modifier.aspectRatio(aspect)
    )
    DisposableEffect(player) { onDispose { texture?.let { player.clearVideoTextureView(it) } } }
}

/** Помехи и надпись, пока картинки нет. */
@Composable
private fun Signal(status: String, modifier: Modifier) {
    if (status.isEmpty()) return
    var frame by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(80)
            frame++
        }
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val random = Random(frame)
            drawRect(Color(0xFF07121B))
            repeat(700) {
                drawRect(
                    Color.White.copy(alpha = random.nextFloat() * 0.35f),
                    Offset(random.nextFloat() * size.width, random.nextFloat() * size.height),
                    Size(5f, 3f)
                )
            }
        }
        Text(
            status,
            style = BodyStyle.copy(color = Color.White, fontSize = 18.sp),
            modifier = Modifier.background(Color(0xAA000000)).padding(10.dp)
        )
    }
}

/** Деревянный корпус с верхней и боковой гранями. */
@Composable
private fun TvSet(screen: @Composable () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(1.2f)
            .drawBehind {
                val d = 18.dp.toPx()
                val w = size.width - d
                val h = size.height - d
                val round = CornerRadius(22.dp.toPx())
                drawOval(Color.Black.copy(alpha = 0.55f), Offset(d, size.height - d), Size(w, d * 1.8f))
                val top = Path().apply {
                    moveTo(d, 0f); lineTo(size.width, 0f); lineTo(w - 6f, d * 2); lineTo(6f, d * 2); close()
                }
                drawPath(top, Brush.verticalGradient(listOf(Color(0xFFB07C45), Color(0xFF6D4220)), 0f, d * 2))
                val side = Path().apply {
                    moveTo(size.width, 0f); lineTo(size.width, h - d); lineTo(w - 6f, size.height - 6f); lineTo(w - 6f, d * 2); close()
                }
                drawPath(side, Color(0xFF241308))
                drawRoundRect(
                    Brush.linearGradient(listOf(Color(0xFF8A5528), Color(0xFF3D2211), Color(0xFF5C3417))),
                    Offset(0f, d), Size(w, h), round
                )
            }
            .padding(start = 18.dp, top = 36.dp, end = 36.dp, bottom = 18.dp)
            .background(Brush.linearGradient(listOf(Color(0xFF111111), Color(0xFF666666))), RoundedCornerShape(36.dp))
            .padding(10.dp)
            .clip(RoundedCornerShape(30.dp))
            .background(Color.Black)
    ) {
        screen()
        // блик на выпуклом стекле
        Canvas(Modifier.fillMaxSize()) {
            drawOval(
                Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.22f), Color.Transparent), 0f, size.height * 0.35f),
                Offset(size.width * 0.05f, size.height * 0.03f), Size(size.width * 0.6f, size.height * 0.3f)
            )
        }
    }
}

@Composable
private fun <T> Picker(
    title: String,
    list: List<T>,
    label: (T) -> String,
    modifier: Modifier,
    onOpen: () -> Unit,
    onClose: () -> Unit,
    onPick: (T) -> Unit
) {
    var open by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(14.dp)
    Box(modifier) {
        Text(
            "$title  ▾",
            style = BodyStyle.copy(color = Color.White, fontSize = 16.sp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(Color(0xDD0D1A2E))
                .border(1.dp, Gold.copy(alpha = 0.6f), shape)
                .clickable { open = true; onOpen() }
                .padding(16.dp)
        )
        // каналов бывают сотни: ленивый список, иначе меню тормозит
        DropdownMenu(open, { open = false; onClose() }) {
            LazyColumn(Modifier.size(260.dp, 300.dp)) {
                items(list) { item ->
                    DropdownMenuItem(text = { Text(label(item), maxLines = 1, overflow = TextOverflow.Ellipsis) }, onClick = {
                        open = false
                        onClose()
                        onPick(item)
                    })
                }
            }
        }
    }
}
