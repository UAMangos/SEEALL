package com.invisible.app.ui.screens

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.invisible.app.ui.theme.BodyStyle
import com.invisible.app.ui.theme.neonColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File
import java.net.URL
import java.util.zip.ZipInputStream
import kotlin.math.abs
import kotlin.math.sin

private class SpeechLang(val title: String, val folder: String, val mb: Int)

private val LANGS = listOf(
    SpeechLang("русский", "vosk-model-small-ru-0.22", 45),
    SpeechLang("українська", "vosk-model-small-uk-v3-nano", 73)
)

private fun modelDir(context: Context, lang: SpeechLang) = File(context.filesDir, "vosk/${lang.folder}")

/** Один раз скачивает модель распознавания и распаковывает её в память приложения. */
private suspend fun download(context: Context, lang: SpeechLang, progress: (Float) -> Unit) = withContext(Dispatchers.IO) {
    val temp = File(context.filesDir, "vosk/tmp")
    temp.deleteRecursively()
    temp.mkdirs()
    val connection = URL("https://alphacephei.com/vosk/models/${lang.folder}.zip").openConnection()
    connection.connectTimeout = 15000
    connection.readTimeout = 30000
    var done = 0L
    val buffer = ByteArray(64 * 1024)
    ZipInputStream(connection.getInputStream().buffered()).use { zip ->
        while (true) {
            val entry = zip.nextEntry ?: break
            val file = File(temp, entry.name)
            require(file.canonicalPath.startsWith(temp.canonicalPath + File.separator))
            if (entry.isDirectory) file.mkdirs() else {
                file.parentFile?.mkdirs()
                file.outputStream().use { out ->
                    while (true) {
                        ensureActive()
                        val n = zip.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        done += n
                        progress((done / (lang.mb * 1_800_000f)).coerceAtMost(0.99f))
                    }
                }
            }
        }
    }
    check(File(temp, lang.folder).renameTo(modelDir(context, lang)))
}

/** Расшифровка с временем каждого слова; запись режется на куски по словам. */
private fun transcribe(model: Model, pcm: FloatArray): List<SungWord> {
    val small = ShortArray((pcm.size.toLong() * 16000 / VOICE_RATE).toInt()) { i ->
        val from = (i.toLong() * VOICE_RATE / 16000).toInt()
        val to = minOf(pcm.size, from + 3)
        var s = 0f
        for (k in from until to) s += pcm[k]
        (s / (to - from) * 32767f).toInt().toShort()
    }
    val words = ArrayList<SungWord>()
    fun read(json: String) {
        val list = JSONObject(json).optJSONArray("result") ?: return
        for (i in 0 until list.length()) {
            val item = list.getJSONObject(i)
            val from = ((item.getDouble("start") - 0.03) * VOICE_RATE).toInt().coerceIn(0, pcm.size)
            val to = ((item.getDouble("end") + 0.05) * VOICE_RATE).toInt().coerceIn(from, pcm.size)
            if (to - from > 1000) words.add(SungWord(item.getString("word"), pcm.copyOfRange(from, to)))
        }
    }
    Recognizer(model, 16000f).use { rec ->
        rec.setWords(true)
        var at = 0
        while (at < small.size) {
            val chunk = small.copyOfRange(at, minOf(small.size, at + 4000))
            if (rec.acceptWaveForm(chunk, chunk.size)) read(rec.result)
            at += chunk.size
        }
        read(rec.finalResult)
    }
    return words
}

/** Пишет микрофон, пока keep() == true, не дольше минуты. */
@SuppressLint("MissingPermission")
private suspend fun record(keep: () -> Boolean, level: (Float) -> Unit): FloatArray = withContext(Dispatchers.Default) {
    val min = AudioRecord.getMinBufferSize(VOICE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
    val mic = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, VOICE_RATE, AudioFormat.CHANNEL_IN_MONO,
        AudioFormat.ENCODING_PCM_16BIT, maxOf(min, 16384))
    try {
        val all = FloatArray(VOICE_RATE * 60)
        val chunk = ShortArray(1024)
        var size = 0
        mic.startRecording()
        while (keep() && size + chunk.size <= all.size) {
            val got = mic.read(chunk, 0, chunk.size)
            if (got <= 0) break
            var peak = 0f
            for (i in 0 until got) {
                all[size] = chunk[i] / 32768f
                peak = maxOf(peak, abs(all[size]))
                size++
            }
            level(peak)
        }
        all.copyOf(size)
    } finally {
        runCatching { mic.stop() }
        mic.release()
    }
}

private suspend fun play(song: Song, position: (Int) -> Unit) = withContext(Dispatchers.Default) {
    val track = AudioTrack.Builder()
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
        .setAudioFormat(AudioFormat.Builder().setSampleRate(VOICE_RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
        .setBufferSizeInBytes(32768)
        .build()
    try {
        track.play()
        var at = 0
        while (at < song.pcm.size) {
            ensureActive()
            val n = track.write(song.pcm, at, minOf(2048, song.pcm.size - at))
            if (n <= 0) break
            at += n
            position(track.playbackHeadPosition)
        }
        delay(300)
    } finally {
        runCatching { track.stop() }
        track.release()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RelaxSongScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val accent = Color(0xFFFF8A2D)
    var lang by remember { mutableIntStateOf(0) }
    var ready by remember(lang) { mutableStateOf(modelDir(context, LANGS[lang]).exists()) }
    var loading by remember { mutableStateOf<Float?>(null) }
    var model by remember { mutableStateOf<Pair<Int, Model>?>(null) }
    val words = remember { mutableStateListOf<SungWord>() }
    var selected by remember { mutableIntStateOf(-1) }
    var replace by remember { mutableStateOf(false) }
    var recording by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    val prefs = remember { context.getSharedPreferences("relax_song", Context.MODE_PRIVATE) }
    var genre by remember { mutableIntStateOf(0) }
    var effect by remember { mutableIntStateOf(0) }
    var variant by remember { mutableIntStateOf(0) }
    var bank by remember { mutableStateOf<SampleBank?>(null) }
    var leaving by remember { mutableStateOf(false) }
    var list by remember { mutableIntStateOf(0) } // 1 жанры, 2 эффекты
    var tips by remember { mutableStateOf(prefs.getBoolean("tips", true)) }
    var intro by remember { mutableStateOf(prefs.getBoolean("intro", true)) }
    var playing by remember { mutableStateOf<Job?>(null) }
    var singing by remember { mutableIntStateOf(-1) }
    val levels = remember { FloatArray(64) }
    var version by remember { mutableIntStateOf(0) }
    val time = rememberRelaxTime()

    fun stopSong() {
        playing?.cancel()
        playing = null
        singing = -1
    }

    fun startRecording() {
        stopSong()
        recording = true
        message = ""
        scope.launch {
            try {
                val pcm = record({ recording }) { peak ->
                    levels[version % levels.size] = peak
                    version++
                }
                recording = false
                busy = "Расшифровываю…"
                val index = lang
                val found = withContext(Dispatchers.Default) {
                    val loaded = model?.takeIf { it.first == index }?.second
                        ?: Model(modelDir(context, LANGS[index]).absolutePath).also { fresh ->
                            model?.second?.close()
                            model = index to fresh
                        }
                    transcribe(loaded, pcm)
                }
                if (found.isEmpty()) message = "Слова не распознаны. Говорите чётче и ближе к микрофону."
                else {
                    // новые слова встают после выбранного или вместо него
                    var at = if (selected in words.indices) selected + 1 else words.size
                    if (replace && selected in words.indices) {
                        words.removeAt(selected)
                        at = selected
                    }
                    words.addAll(at, found)
                    selected = -1
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                message = "Не получилось записать или расшифровать"
            } finally {
                recording = false
                replace = false
                busy = ""
            }
        }
    }

    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) startRecording() else message = "Без микрофона записать голос нельзя"
    }
    fun mic() {
        if (recording) recording = false
        else if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) startRecording()
        else ask.launch(Manifest.permission.RECORD_AUDIO)
    }

    fun sing() {
        stopSong()
        val sung = words.toList()
        val style = genre
        val fx = effect
        val take = variant
        playing = scope.launch {
            busy = "Делаю песню…"
            val song = try {
                withContext(Dispatchers.Default) {
                    val samples = bank ?: SampleBank(context).also { bank = it }
                    renderSong(samples, sung, style, fx, take)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                message = "Не получилось собрать песню"
                playing = null
                return@launch
            } finally {
                busy = ""
            }
            play(song) { head -> singing = song.starts.indexOfLast { it <= head } }
            playing = null
            singing = -1
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {
        recording = false
        stopSong()
    }
    DisposableEffect(Unit) {
        onDispose {
            recording = false
            if (busy.isEmpty()) model?.second?.close()
        }
    }

    if (intro) SongDialog("Песня", accent, {
        intro = false
        prefs.edit().putBoolean("intro", false).apply()
    }) {
        Text(
            "1. Скажите фразу.\n2. Она появится словами.\n3. Переставляйте, убирайте и переговаривайте слова.\n" +
                "4. Выберите жанр и эффект и нажмите «Спеть». «Другой вариант» меняет аккорды и мелодию.\nИнструменты: FluidR3 (CC BY 3.0), VSCO 2 (CC0).\n\nНовое слово нужно произнести: набранный текст вашим голосом не зазвучит.",
            style = BodyStyle.copy(color = Color.White, fontSize = 16.sp)
        )
    }
    if (list == 1) RelaxPickerDialog("жанр", GENRES.map { it.title }, accent, { it == genre }, GENRES.map { it.about }, { list = 0 }) {
        stopSong(); genre = it; list = 0
    }
    if (list == 2) RelaxPickerDialog("эффект", EFFECTS, accent, { it == effect }, null, { list = 0 }) {
        stopSong(); effect = it; list = 0
    }

    // перед выходом предлагаем удалить скачанные модели
    val leave: () -> Unit = {
        if (busy.isEmpty() && loading == null && LANGS.any { modelDir(context, it).exists() }) leaving = true else onBack()
    }
    BackHandler(onBack = leave)
    if (leaving) SongDialog("перед выходом", accent, { leaving = false }) {
        Text("Удалить скачанную модель распознавания, чтобы освободить память? Потом её придётся скачать снова.",
            style = BodyStyle.copy(color = Color.White, fontSize = 16.sp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RelaxButton("Оставить", accent) { leaving = false; onBack() }
            RelaxButton("Удалить", Color(0xFFFF4060)) {
                model?.second?.close()
                model = null
                LANGS.forEach { modelDir(context, it).deleteRecursively() }
                ready = false
                leaving = false
                onBack()
            }
        }
    }

    RelaxFrame(title = "Песня", onBack = leave, accent = accent) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()
                .padding(start = 16.dp, end = 16.dp, top = 80.dp, bottom = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val free = !recording && busy.isEmpty() && loading == null
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LANGS.forEachIndexed { i, l -> RelaxChip(l.title, i == lang, accent) { if (free) lang = i } }
            }
            // живая волна: запись, затем танец во время песни
            Canvas(Modifier.fillMaxWidth().height(90.dp)) {
                val t = time.value
                val n = version
                val w = size.width / levels.size
                for (i in levels.indices) {
                    val v = when {
                        recording -> levels[(n + i) % levels.size]
                        playing != null -> abs(sin(t * 6f + i * 0.4f) * sin(t * 2.2f + i * 0.13f)) * 0.7f
                        else -> 0.05f + 0.04f * sin(t * 2f + i * 0.3f)
                    }
                    val h = 2.dp.toPx() + (v * 2f).coerceAtMost(1f) * size.height * 0.45f
                    val x = (i + 0.5f) * w
                    drawLine(neonColor(i / 64f + t * 0.1f), Offset(x, center.y - h), Offset(x, center.y + h), w * 0.6f, cap = StrokeCap.Round)
                }
            }
            if (!ready) {
                val l = LANGS[lang]
                Text("Для расшифровки один раз нужно скачать модель, около ${l.mb} МБ. Дальше она работает без интернета.",
                    style = BodyStyle.copy(color = Color.White, fontSize = 15.sp))
                val p = loading
                if (p != null) Text("Скачиваю… ${(p * 100).toInt()}%", style = BodyStyle.copy(color = accent, fontSize = 18.sp))
                else RelaxButton("Скачать", accent) {
                    loading = 0f
                    message = ""
                    scope.launch {
                        try {
                            download(context, l) { loading = it }
                            ready = true
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            message = "Не скачалось. Проверьте интернет и свободное место."
                        } finally {
                            loading = null
                        }
                    }
                }
            } else {
                RelaxButton(
                    if (recording) "■ Готово" else if (replace) "● Сказать замену" else if (words.isEmpty()) "● Записать" else "● Дозаписать",
                    if (recording) Color(0xFFFF4060) else accent
                ) { if (busy.isEmpty()) mic() }
            }
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    words.forEachIndexed { i, word ->
                        RelaxChip(word.text, i == selected || i == singing, if (i == singing) Color(0xFF7CFF6B) else accent) {
                            selected = if (selected == i) -1 else i
                            replace = false
                        }
                    }
                }
            }
            val i = selected
            if (i in words.indices && free) {
                BasicTextField(
                    value = words[i].text, onValueChange = { words[i] = SungWord(it.take(30), words[i].pcm) },
                    singleLine = true, textStyle = BodyStyle.copy(color = Color.White, fontSize = 18.sp),
                    cursorBrush = SolidColor(accent), modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp)
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    RelaxChip("◀", false, accent) { if (i > 0) { stopSong(); words.add(i - 1, words.removeAt(i)); selected = i - 1 } }
                    RelaxChip("▶", false, accent) { if (i < words.lastIndex) { stopSong(); words.add(i + 1, words.removeAt(i)); selected = i + 1 } }
                    RelaxChip("повторить", false, accent) { stopSong(); words.add(i + 1, words[i]) }
                    RelaxChip("сказать иначе", replace, accent) { replace = !replace }
                    RelaxChip("удалить", false, Color(0xFFFF4060)) { stopSong(); words.removeAt(i); selected = -1 }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RelaxChip("жанр: ${GENRES[genre].title} ▾", list == 1, accent) { list = 1 }
                RelaxChip("эффект: ${EFFECTS[effect]} ▾", list == 2, accent) { list = 2 }
            }
            RelaxChip("другой вариант · ${variant + 1}", false, accent) {
                if (words.isNotEmpty() && free) { variant++; sing() }
            }
            if (tips) Text(
                when {
                    !ready -> "Совет: модель скачивайте по Wi-Fi."
                    recording -> "Говорите чётко, делайте короткие паузы и нажмите «Готово»."
                    words.isEmpty() -> "Нажмите «Записать» и скажите фразу, например «Привет, как дела»."
                    selected in words.indices -> "Переставьте или повторите слово. Чтобы заменить его, нажмите «сказать иначе» и произнесите новое."
                    genre == 0 || genre == 6 -> "Этот жанр сохраняет мелодику речи: говорите выразительно."
                    else -> "Протяжные гласные поются лучше. Коснитесь слова, чтобы изменить его."
                },
                style = BodyStyle.copy(color = Color.White.copy(alpha = 0.65f), fontSize = 13.sp)
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                RelaxChip(if (tips) "советы: вкл" else "советы: выкл", tips, accent) {
                    tips = !tips
                    prefs.edit().putBoolean("tips", tips).apply()
                }
                RelaxChip("?", false, accent) { intro = true }
                if (playing != null) RelaxButton("Стоп", Color(0xFFFF4060)) { stopSong() }
                else RelaxButton("▶ Спеть", Color(0xFF7CFF6B)) { if (words.isNotEmpty() && free) sing() }
            }
            val status = busy.ifEmpty { message }
            if (status.isNotEmpty()) Text(status, style = BodyStyle.copy(color = Color(0xFFFFD54A), fontSize = 14.sp))
        }
    }
}

/** Окно в стиле настроек «Планеты». */
@Composable
internal fun SongDialog(title: String, accent: Color, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Dialog(onDismissRequest = onClose) {
        Column(
            Modifier.fillMaxWidth().clip(shape)
                .background(Brush.verticalGradient(listOf(Color(0xFF101B33), Color(0xFF060A14))))
                .border(1.2.dp, accent.copy(alpha = 0.6f), shape)
                .verticalScroll(rememberScrollState()).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = BodyStyle.copy(color = accent, fontSize = 20.sp), modifier = Modifier.weight(1f))
                Text("✕", style = BodyStyle.copy(color = Color.White, fontSize = 20.sp), modifier = Modifier.clickable(onClick = onClose).padding(10.dp))
            }
            content()
        }
    }
}
