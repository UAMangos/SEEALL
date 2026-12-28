package com.invisible.app.ui.screens

import android.app.Activity
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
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
import androidx.compose.ui.text.style.TextAlign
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

private data class TvChannel(val name: String, val url: String, val agent: String?, val referrer: String?, val id: String, val group: String = "Главные каналы")

private val Countries = listOf(
    "ua" to "🇺🇦 Украина", "de" to "🇩🇪 Германия", "it" to "🇮🇹 Италия", "fr" to "🇫🇷 Франция",
    "uk" to "🇬🇧 Британия", "us" to "🇺🇸 США", "ie" to "🇮🇪 Ирландия"
)

private val Groups = listOf(
    "Главные каналы", "Новости", "Спорт", "Фильмы и сериалы", "Мультики и детские",
    "История и познавательные", "Музыка", "Развлекательные"
)

/** Порядок популярности (ориентировочный): эти каналы идут в начале списка. */
private val Popular = mapOf(
    "ua" to "1Plus1Marafon ICTV 1Plus1International SuspilneKyiv Pershyi FREEDOM 24Kanal EspresoTV RadaTV K2 NTN PLUSPLUS M1 SuspilneSport SuspilneKultura",
    "de" to "ZDF DasErste RTL VOX tagesschau24 WELT ntv arte 3sat phoenix KiKA RTLZwei SAT1Gold",
    "it" to "Rai1 Canale5 Rai2 Rai3 Italia1 Rete4 LA7 TV8 Nove RaiNews24 Rai4 RaiMovie LA7d",
    "fr" to "France2 TF1 France3 M6 France5 BFMTV CNews LCI arte TMC W9 Franceinfo France24 Gulli",
    "uk" to "BBCOne ITV1 BBCTwo Channel4 BBCNews GBNews ITV2 BBCFour CBBC TalkTV",
    "us" to "ABCNewsLive CBSNews247 NBCNewsNOW LiveNOWfromFOX CNN FoxWeather PBS PBSKids ScrippsNews BloombergTV CourtTV AccuWeatherNOW",
    "ie" to "TG4 OireachtasTV"
).mapValues { it.value.lowercase().split(' ') }

/** Только каналы самой страны, самые популярные сверху. */
private fun ranked(list: List<TvChannel>, code: String): List<TvChannel> {
    val order = Popular[code].orEmpty()
    return list.filter { it.id.endsWith(".$code", ignoreCase = true) }
        .sortedBy { order.indexOf(it.id.substringBeforeLast('.').lowercase()).let { i -> if (i < 0) order.size else i } }
        // один канал — один раз: разные ссылки, качество и версии (Marafon, International) не дублируются
        .distinctBy { it.id.lowercase().replace("international", "").replace("marafon", "") }
        .distinctBy { it.name.substringBefore(" (").substringBefore(" [").trim().lowercase() }
        .distinctBy { it.url }
}

/** Запрещённое по названию: взрослое, насилие, продажи и реклама. */
private val Banned = Regex(
    "\\b(xxx|sex|sexy|porn\\w*|erot\\w*|adult|playboy|hustler|brazzers|18\\+|shop\\w*|teleshop\\w*|qvc\\w*|hsn|hse\\w*|juwelo|mediashop|sonnenklar|jewel\\w*|televendit\\w*|teletienda|infomercial\\w*|ideal world|tjc|promo|advert\\w*|" +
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
        has("general", "public") -> "Главные каналы"
        has("business", "legislative") -> "Новости"
        else -> null // тематики нет или она не из нашего меню: канал не показываем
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
        val (categories, nsfw) = info[channel.id] ?: return@mapNotNull null
        if (categories.all { it.isBlank() }) return@mapNotNull null
        groupOf(channel.name, categories, nsfw)?.let {
            // 1+1 и ICTV показываем среди новостных
            val news = channel.id.startsWith("1Plus1") || channel.id == "ICTV.ua"
            channel.copy(group = if (news) "Новости" else it)
        }
    }
}.getOrNull()

/** Раздел TV: объёмный телевизор, кнопки полного экрана и горизонтального режима. */
@Composable
fun TvScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    val prefs = remember { context.getSharedPreferences("tv", Context.MODE_PRIVATE) }
    var country by remember {
        val saved = prefs.getString("country", "ua")
        mutableStateOf(Countries.firstOrNull { it.first == saved }?.first ?: "ua")
    }
    var channels by remember { mutableStateOf(emptyList<TvChannel>()) }
    var current by remember { mutableStateOf<TvChannel?>(null) }
    var status by remember { mutableStateOf("") }
    var air by remember { mutableIntStateOf(0) } // 0 выключен, 1 настройка, 2 эфир, 3 нет сигнала
    var scanning by remember { mutableStateOf(false) }
    var aspect by remember { mutableFloatStateOf(16f / 9f) }
    var mode by remember { mutableIntStateOf(0) } // 0 телевизор, 1 полный экран, 2 горизонтально
    var group by remember { mutableStateOf("") } // пусто: тематика не выбрана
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
                if (playbackState == Player.STATE_BUFFERING) air = 1
                if (playbackState == Player.STATE_READY) { air = 2; status = "" }
                if (playbackState == Player.STATE_ENDED) { air = 3; status = "Нет сигнала" }
            }
            override fun onPlayerError(error: PlaybackException) {
                air = 3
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
        status = ""
        air = 1
        aspect = 16f / 9f
        view.keepScreenOn = true
        val http = DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true)
        channel.agent?.let { http.setUserAgent(it) }
        channel.referrer?.let { http.setDefaultRequestProperties(mapOf("Referer" to it)) }
        player.setMediaSource(DefaultMediaSourceFactory(http).createMediaSource(MediaItem.fromUri(channel.url)))
        player.prepare()
        player.play()
    }

    fun off() {
        player.stop()
        current = null
        air = 0
        status = ""
        view.keepScreenOn = false
    }

    // при открытии и смене страны экран пуст и тих: эфир включает пользователь
    LaunchedEffect(country, reload) {
        scanning = false
        off()
        channels = emptyList()
        val loaded = withContext(Dispatchers.IO) { download(context, country) }
        if (loaded == null) status = "Нет связи. Нажмите «Обновить»"
        else channels = ranked(loaded, country)
    }

    val present = Groups.filter { g -> channels.any { it.group == g } }
    val top = channels.filter { group.isEmpty() || it.group == group }.take(15)
    fun numbered(channel: TvChannel): String {
        val n = top.indexOfFirst { it.url == channel.url }
        return if (n < 0) channel.name else "${n + 1}. ${channel.name}"
    }

    // SCAN: перебирает список, пока не найдётся живой эфир; следующее нажатие ищет дальше
    LaunchedEffect(scanning) {
        if (!scanning) return@LaunchedEffect
        val start = top.indexOfFirst { it.url == current?.url }
        for (n in 1..top.size) {
            tune(top[(start + n).mod(top.size)])
            val result = withTimeoutOrNull(9_000) { snapshotFlow { air }.first { it >= 2 } }
            if (result == 2) break
            if (n == top.size) { off(); status = "Эфир не найден" }
        }
        scanning = false
    }
    val scan: () -> Unit = {
        if (scanning) { scanning = false; off() } else if (top.isNotEmpty()) scanning = true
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
            scanning = false
            group = ""
            chooseCountry(it.first)
        }
    }
    val groupMenu: @Composable (Modifier, () -> Unit, () -> Unit) -> Unit = { modifier, opened, closed ->
        Picker(group.ifEmpty { "Выбрать тематику" }, present, { it }, modifier, opened, closed) { picked ->
            scanning = false
            off()
            group = picked
        }
    }
    val channelMenu: @Composable (Modifier, () -> Unit, () -> Unit) -> Unit = { modifier, opened, closed ->
        Picker(current?.let { numbered(it) } ?: "Канал", top, { numbered(it) }, modifier, opened, closed) { scanning = false; tune(it) }
    }

    // SCAN только для первого поиска, дальше это NEXT
    val scanLabel = if (scanning) "■ STOP" else if (current == null) "SCAN" else "NEXT ▶"
    val gap = Arrangement.spacedBy(8.dp)

    /** Экран в тонкой рамке. */
    val screen: @Composable (Modifier, () -> Unit) -> Unit = { modifier, onTap ->
        Box(
            modifier.clip(RoundedCornerShape(10.dp)).background(Color.Black)
                .border(2.dp, Gold.copy(alpha = 0.8f), RoundedCornerShape(10.dp)).padding(2.dp)
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onTap),
            contentAlignment = Alignment.Center
        ) {
            Video(player, aspect, Modifier)
            Signal(air, status, Modifier.fillMaxSize())
            val playing = current
            if (full && playing != null) {
                Text(
                    numbered(playing),
                    style = BodyStyle.copy(color = Color.White, fontSize = 15.sp),
                    modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp)
                        .background(Color(0x99000000), RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }
    }

    if (full) {
        var controls by remember { mutableStateOf(true) }
        var menu by remember { mutableStateOf(false) }
        var touches by remember { mutableIntStateOf(0) }
        LaunchedEffect(controls, menu, touches) {
            if (controls && !menu) {
                delay(10_000)
                controls = false
            }
        }
        val opened: () -> Unit = { menu = true }
        val closed: () -> Unit = { menu = false; touches++ }
        val next: () -> Unit = { touches++; scan() }
        val refresh: () -> Unit = { touches++; reload++ }
        Column(
            Modifier.fillMaxSize().background(Color.Black).statusBarsPadding().navigationBarsPadding()
                .displayCutoutPadding().padding(8.dp),
            verticalArrangement = gap,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // экран занимает всё место над кнопками
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                screen(Modifier.aspectRatio(16f / 9f, matchHeightConstraintsFirst = mode == 2)) { controls = !controls }
            }
            if (controls) {
                if (mode == 2) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = gap, verticalAlignment = Alignment.CenterVertically) {
                        Btn3D("‹ Назад", Modifier.weight(0.8f)) { mode = 0 }
                        countryMenu(Modifier.weight(1f), opened, closed)
                        groupMenu(Modifier.weight(1.2f), opened, closed)
                        channelMenu(Modifier.weight(1.3f), opened, closed)
                        Btn3D(scanLabel, Modifier.weight(0.9f), next)
                        Btn3D("Обновить", Modifier.weight(0.9f), refresh)
                        Btn3D("⛶", Modifier.weight(0.5f)) { mode = 1 }
                    }
                } else {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = gap) {
                        countryMenu(Modifier.weight(1f), opened, closed)
                        groupMenu(Modifier.weight(1.2f), opened, closed)
                        channelMenu(Modifier.weight(1f), opened, closed)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = gap) {
                        Btn3D("‹ Назад", Modifier.weight(1f)) { mode = 0 }
                        Btn3D(scanLabel, Modifier.weight(1.2f), next)
                        Btn3D("Обновить", Modifier.weight(1.4f), refresh)
                        Btn3D("↻", Modifier.weight(0.7f)) { mode = 2 }
                    }
                }
            }
        }
    } else {
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.radialGradient(listOf(Color(0xFF14243F), Color(0xFF03060D))))
                .statusBarsPadding()
                .displayCutoutPadding()
                .padding(16.dp)
        ) {
            Back3DButton(onClick = onBack, color = Gold, modifier = Modifier.align(Alignment.TopStart))
            // телевизор с кнопками — посередине экрана
            Column(
                Modifier.align(Alignment.Center).fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                screen(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) { if (current != null) mode = 2 }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = gap) {
                    countryMenu(Modifier.weight(1f), {}, {})
                    groupMenu(Modifier.weight(1.2f), {}, {})
                    channelMenu(Modifier.weight(1f), {}, {})
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = gap) {
                    Btn3D(scanLabel, Modifier.weight(1.2f), scan)
                    Btn3D("Обновить", Modifier.weight(1.4f)) { reload++ }
                    Btn3D("⛶", Modifier.weight(0.7f)) { mode = 1 }
                    Btn3D("↻", Modifier.weight(0.7f)) { mode = 2 }
                }
            }
        }
    }
}

/** Объёмная кнопка: тёмная «ступенька» снизу, при нажатии верх проседает. */
@Composable
private fun Btn3D(text: String, modifier: Modifier, onClick: () -> Unit) {
    val touch = remember { MutableInteractionSource() }
    val down by touch.collectIsPressedAsState()
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier
            .clickable(touch, indication = null, onClick = onClick)
            .background(Color(0xFF6E521F), shape)
            .padding(top = if (down) 4.dp else 0.dp, bottom = if (down) 1.dp else 5.dp)
            .background(Brush.verticalGradient(listOf(Color(0xFF2B4570), Color(0xFF0D1A2E))), shape)
            .border(1.dp, Gold.copy(alpha = 0.8f), shape)
            .heightIn(min = 36.dp)
            .padding(horizontal = 6.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, style = BodyStyle.copy(color = Color.White, fontSize = 13.sp, textAlign = TextAlign.Center), maxLines = 2, overflow = TextOverflow.Ellipsis)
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

/** Пока эфира нет, на экране цветные полосы настроечной таблицы, без звука. */
@Composable
private fun Signal(air: Int, status: String, modifier: Modifier) {
    if (air == 2) return
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width / Bars.size
            val split = size.height * 0.75f
            Bars.forEachIndexed { i, color ->
                drawRect(color, Offset(i * w, 0f), Size(w + 1f, split))
                drawRect(Bars[Bars.lastIndex - i], Offset(i * w, split), Size(w + 1f, size.height - split))
            }
        }
        if (status.isNotEmpty()) {
            Text(
                status,
                style = BodyStyle.copy(color = Color.White, fontSize = 15.sp),
                modifier = Modifier.background(Color(0xCC000000)).padding(8.dp)
            )
        }
    }
}

private val Bars = listOf(
    Color(0xFFC0C0C0), Color(0xFFC0C000), Color(0xFF00C0C0), Color(0xFF00C000),
    Color(0xFFC000C0), Color(0xFFC00000), Color(0xFF0000C0)
)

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
    Box(modifier) {
        Btn3D("$title  ▾", Modifier.fillMaxWidth()) { open = true; onOpen() }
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
