package com.invisible.app.ui.screens

import android.app.Activity
import java.io.File
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.Stroke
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

private data class TvChannel(val name: String, val url: String, val agent: String?, val referrer: String?, val id: String, val group: String = "Другие")

private val Countries = listOf(
    "ua" to "Украина", "pl" to "Польша", "de" to "Германия", "it" to "Италия",
    "fr" to "Франция", "uk" to "Великобритания", "us" to "США"
)

private const val ALL = "Все"
private val Groups = listOf(
    ALL, "Новости", "Спорт", "Фильмы и сериалы", "Мультики и детские",
    "История и познавательные", "Музыка", "Развлекательные", "Общие", "Другие"
)

/** Запрещённое по названию: взрослое, насилие, продажи и реклама. */
private val Banned = Regex(
    "\\b(xxx|sex|sexy|porn\\w*|erot\\w*|adult|playboy|hustler|brazzers|18\\+|shop\\w*|teleshop\\w*|qvc|hsn|promo|advert\\w*|" +
        "ufc|mma|fight\\w*|wrestling|horror|crime)|эрот|порно|магазин|реклам|ужас|криминал",
    RegexOption.IGNORE_CASE
)

/** Группа по категориям базы iptv-org; null означает, что канал запрещён. */
private fun groupOf(name: String, categories: Set<String>, nsfw: Boolean): String? {
    if (nsfw || "xxx" in categories || "shop" in categories || Banned.containsMatchIn(name)) return null
    fun has(vararg keys: String) = keys.any { it in categories }
    return when {
        name.contains("histor", true) || name.contains("истор", true) || name.contains("істор", true) -> "История и познавательные"
        has("kids", "animation") -> "Мультики и детские"
        has("news", "weather") -> "Новости"
        has("sports") -> "Спорт"
        has("movies", "series", "classic") -> "Фильмы и сериалы"
        has("documentary", "education", "science", "culture", "travel", "outdoor") -> "История и познавательные"
        has("music") -> "Музыка"
        has("entertainment", "comedy", "lifestyle", "cooking", "family", "relax", "auto") -> "Развлекательные"
        has("general") -> "Общие"
        else -> "Другие"
    }
}

/** Только http(s)-ссылки, без DASH (плеера для него нет). */
private fun parseM3u(text: String): List<TvChannel> {
    val result = mutableListOf<TvChannel>()
    var name: String? = null
    var id = ""
    var agent: String? = null
    var referrer: String? = null
    for (line in text.lineSequence().map { it.trim() }) {
        when {
            line.startsWith("#EXTINF") -> {
                name = line.substringAfterLast("\",", line.substringAfter(',')).trim()
                id = line.substringAfter("tvg-id=\"", "").substringBefore('"').substringBefore('@')
                agent = null
                referrer = null
            }
            line.startsWith("#EXTVLCOPT:http-user-agent=") -> agent = line.substringAfter('=')
            line.startsWith("#EXTVLCOPT:http-referrer=") -> referrer = line.substringAfter('=')
            line.startsWith("http://") || line.startsWith("https://") -> {
                val title = name
                if (!title.isNullOrEmpty() && !line.substringBefore('?').endsWith(".mpd")) {
                    result += TvChannel(title, line, agent, referrer, id)
                }
                name = null
            }
        }
    }
    return result
}

private fun fetch(address: String): String {
    val connection = URL(address).openConnection() as HttpURLConnection
    connection.connectTimeout = 10_000
    connection.readTimeout = 20_000
    try {
        check(connection.responseCode == 200)
        return connection.inputStream.bufferedReader().use { it.readText() }
    } finally {
        connection.disconnect()
    }
}

/** Разбор строки CSV с кавычками. */
private fun csvFields(line: String): List<String> {
    val out = mutableListOf<String>()
    val field = StringBuilder()
    var quoted = false
    for (ch in line) {
        when {
            ch == '"' -> quoted = !quoted
            ch == ',' && !quoted -> { out += field.toString(); field.clear() }
            else -> field.append(ch)
        }
    }
    out += field.toString()
    return out
}

/** База категорий (около 3 МБ): хранится в кэше и обновляется раз в неделю. */
private fun database(context: Context): String {
    val file = File(context.cacheDir, "tv_channels.csv")
    if (file.exists() && System.currentTimeMillis() - file.lastModified() < 7 * 24 * 3_600_000L) return file.readText()
    return runCatching {
        fetch("https://raw.githubusercontent.com/iptv-org/database/master/data/channels.csv").also { file.writeText(it) }
    }.getOrElse { if (file.exists()) file.readText() else throw it }
}

/** Без базы категорий список не показываем: иначе запрещённые каналы не отсеять. */
private fun download(context: Context, code: String): List<TvChannel>? = runCatching {
    val list = parseM3u(fetch("https://iptv-org.github.io/iptv/countries/$code.m3u"))
    val wanted = list.map { it.id }.toHashSet()
    val info = HashMap<String, Pair<Set<String>, Boolean>>()
    database(context).lineSequence().forEach { line ->
        val id = line.substringBefore(',')
        if (id in wanted) {
            val f = csvFields(line.trim())
            if (f.size > 7) info[id] = f[6].split(';').toSet() to f[7].equals("TRUE", true)
        }
    }
    list.mapNotNull { channel ->
        val (categories, nsfw) = info[channel.id] ?: (emptySet<String>() to false)
        groupOf(channel.name, categories, nsfw)?.let { channel.copy(group = it) }
    }
}.getOrNull()

/** Раздел TV: объёмный телевизор, кнопки полного экрана и горизонтального режима. */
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
    var mode by remember { mutableIntStateOf(0) } // 0 телевизор, 1 полный экран, 2 горизонтально
    var group by remember { mutableStateOf(ALL) }
    val full = mode != 0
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
        group = ALL
        view.keepScreenOn = false
        status = "Ищем каналы…"
        val loaded = withContext(Dispatchers.IO) { download(context, country) }
        if (loaded.isNullOrEmpty()) {
            status = "Нет связи. Коснитесь, чтобы повторить"
        } else {
            channels = loaded
            tune(loaded.first())
        }
    }

    val activity = context as? Activity
    DisposableEffect(mode) {
        activity?.requestedOrientation =
            if (mode == 2) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        onDispose { activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
    }
    BackHandler(enabled = full) { mode = 0 }

    fun chooseCountry(code: String) {
        country = code
        prefs.edit().putString("country", code).apply()
    }

    val countryMenu: @Composable (Modifier, () -> Unit, () -> Unit) -> Unit = { modifier, opened, closed ->
        Picker(Countries.first { it.first == country }.second, Countries, { it.second }, modifier, opened, closed) {
            chooseCountry(it.first)
        }
    }
    val groupMenu: @Composable (Modifier, () -> Unit, () -> Unit) -> Unit = { modifier, opened, closed ->
        val present = Groups.filter { g -> g == ALL || channels.any { it.group == g } }
        Picker(group, present, { it }, modifier, opened, closed) { picked ->
            group = picked
            channels.firstOrNull { picked == ALL || it.group == picked }?.let { tune(it) }
        }
    }
    val channelMenu: @Composable (Modifier, () -> Unit, () -> Unit) -> Unit = { modifier, opened, closed ->
        Picker(current?.name ?: "Канал", channels.filter { group == ALL || it.group == group }, { it.name }, modifier, opened, closed) { tune(it) }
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
                    onClick = { mode = 0 },
                    modifier = Modifier.align(Alignment.TopStart).displayCutoutPadding().padding(16.dp),
                    color = Gold
                )
                val opened = { menu = true }
                val closed = { menu = false }
                RelaxButton(
                    if (mode == 1) "↻ Горизонтально" else "⛶ Вертикально", Gold,
                    Modifier.align(Alignment.TopEnd).displayCutoutPadding().padding(16.dp)
                ) { mode = if (mode == 1) 2 else 1 }
                val bottom = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().displayCutoutPadding().padding(16.dp)
                if (mode == 2) {
                    Row(bottom.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        channelMenu(Modifier.weight(1.3f), opened, closed)
                        groupMenu(Modifier.weight(1f), opened, closed)
                        countryMenu(Modifier.weight(1f), opened, closed)
                    }
                } else {
                    Column(bottom.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        countryMenu(Modifier.fillMaxWidth(), opened, closed)
                        groupMenu(Modifier.fillMaxWidth(), opened, closed)
                        channelMenu(Modifier.fillMaxWidth(), opened, closed)
                    }
                }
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
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Back3DButton(onClick = onBack, color = Gold)
            TvSet(on = status.isEmpty()) {
                Box(
                    Modifier.fillMaxSize().clickable { if (current != null) { mode = 2 } else { reload++ }; Unit },
                    contentAlignment = Alignment.Center
                ) {
                    Video(player, aspect, Modifier)
                    Signal(status, Modifier.fillMaxSize())
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally)) {
                RelaxChip("⛶ Полный экран", false, Gold) { mode = 1 }
                RelaxChip("↻ Горизонтально", false, Gold) { mode = 2 }
            }
            countryMenu(Modifier.fillMaxWidth(), {}, {})
            groupMenu(Modifier.fillMaxWidth(), {}, {})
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

/** Деревянный корпус: шпон, латунный кант, тканевая решётка динамика, выпуклое стекло. */
@Composable
private fun TvSet(on: Boolean, screen: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(1.08f)) {
        val w = maxWidth
        val h = maxHeight
        Canvas(Modifier.fillMaxSize()) {
            val d = 16.dp.toPx()
            val bw = size.width - d
            val bh = size.height - d * 2
            val round = CornerRadius(20.dp.toPx())
            drawOval(
                Brush.radialGradient(listOf(Color.Black, Color.Transparent), Offset(size.width / 2, size.height - d / 2), bw * 0.55f),
                Offset(0f, size.height - d * 1.6f), Size(size.width, d * 2)
            )
            // объём: задние слои темнеют вглубь
            for (i in 16 downTo 1) {
                val k = i / 16f
                drawRoundRect(lerp(Color(0xFF6B3F1D), Color(0xFF160A03), k), Offset(d * k, d * (1f - k)), Size(bw, bh), round)
            }
            drawRoundRect(
                Brush.linearGradient(listOf(Color(0xFF9A5F2E), Color(0xFF4A2812), Color(0xFF7A4520), Color(0xFF35190A))),
                Offset(0f, d), Size(bw, bh), round
            )
            // волокна дерева
            val random = Random(7)
            clipRect(4f, d + 4f, bw - 4f, d + bh - 4f) {
                repeat(70) {
                    val y = d + random.nextFloat() * bh
                    val grain = Path().apply {
                        moveTo(0f, y)
                        cubicTo(bw * 0.3f, y + random.nextFloat() * 14f - 7f, bw * 0.65f, y + random.nextFloat() * 14f - 7f, bw, y)
                    }
                    val tone = if (it % 3 == 0) Color(0xFFD9A066) else Color(0xFF1E0D04)
                    drawPath(grain, tone.copy(alpha = 0.10f + random.nextFloat() * 0.16f), style = Stroke(1f + random.nextFloat() * 2.5f))
                }
            }
            drawRoundRect(
                Brush.verticalGradient(listOf(Color(0x99FFE0B0), Color.Transparent, Color(0x88000000)), d, d + bh),
                Offset(2f, d + 2f), Size(bw - 4f, bh - 4f), round, style = Stroke(3.dp.toPx())
            )
            // решётка динамика внизу
            val gx = bw * 0.09f
            val gy = d + bh * 0.80f
            val gw = bw * 0.72f
            val gh = bh * 0.13f
            drawRoundRect(Color(0xFF17110B), Offset(gx, gy), Size(gw, gh), CornerRadius(8.dp.toPx()))
            var x = gx + 6f
            while (x < gx + gw - 6f) {
                drawLine(Color(0xFF8C7652), Offset(x, gy + 5f), Offset(x, gy + gh - 5f), 2f)
                x += 7f
            }
            drawRoundRect(Color(0xFFC9A35B), Offset(gx, gy), Size(gw, gh), CornerRadius(8.dp.toPx()), style = Stroke(2.dp.toPx()))
            // лампочка: зелёная, когда идёт эфир
            val lamp = Offset(bw * 0.89f, gy + gh / 2)
            val light = if (on) Color(0xFF5CFF8A) else Color(0xFFFF5A3C)
            drawCircle(light.copy(alpha = 0.3f), 11.dp.toPx(), lamp)
            drawCircle(Color(0xFFC9A35B), 6.dp.toPx(), lamp)
            drawCircle(light, 4.dp.toPx(), lamp)
        }
        // экран в латунной рамке с глубоким чёрным вырезом
        Box(
            Modifier
                .offset(x = w * 0.055f, y = 16.dp + h * 0.055f)
                .size(width = w * 0.95f - 33.dp, height = h * 0.66f)
                .background(Brush.linearGradient(listOf(Color(0xFFF3D48A), Color(0xFF6E521F), Color(0xFFC9A35B))), RoundedCornerShape(34.dp))
                .padding(3.dp)
                .background(Brush.linearGradient(listOf(Color(0xFF050505), Color(0xFF3A3A3A))), RoundedCornerShape(32.dp))
                .padding(9.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(Color.Black)
        ) {
            screen()
            Canvas(Modifier.fillMaxSize()) {
                var y = 0f
                while (y < size.height) {
                    drawLine(Color.Black.copy(alpha = 0.12f), Offset(0f, y), Offset(size.width, y), 1f)
                    y += 4f
                }
                // затемнение по краям и блики на выпуклом стекле
                drawRect(Brush.radialGradient(0.6f to Color.Transparent, 1f to Color(0xCC000000), radius = size.width * 0.68f))
                drawOval(
                    Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.20f), Color.Transparent), 0f, size.height * 0.36f),
                    Offset(size.width * 0.05f, size.height * 0.02f), Size(size.width * 0.62f, size.height * 0.34f)
                )
                drawOval(Color.White.copy(alpha = 0.06f), Offset(size.width * 0.62f, size.height * 0.72f), Size(size.width * 0.28f, size.height * 0.16f))
            }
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
