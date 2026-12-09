package com.invisible.app.ui.screens

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.location.Location
import android.location.LocationManager
import android.location.LocationListener
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import android.view.Surface
import android.view.WindowManager
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.telephony.CellIdentityNr
import android.telephony.CellInfo
import android.telephony.CellInfoGsm
import android.telephony.CellInfoLte
import android.telephony.CellInfoNr
import android.telephony.CellInfoWcdma
import android.telephony.CellSignalStrengthNr
import android.telephony.TelephonyManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.invisible.app.R
import com.invisible.app.audio.AudioEngine
import com.invisible.app.audio.TowerSfx
import com.invisible.app.data.datastore.SettingsRepository
import com.invisible.app.data.system.CellSnapshot
import com.invisible.app.data.system.CellularTools
import com.invisible.app.data.system.FixState
import com.invisible.app.data.system.TowerFix
import com.invisible.app.data.system.TowerLocator
import com.invisible.app.data.system.TowerRecord
import com.invisible.app.data.system.WeatherNow
import com.invisible.app.data.system.TowerWeatherTools
import com.invisible.app.ui.components.HintText
import com.invisible.app.ui.components.InfoRow
import com.invisible.app.ui.components.NeonCard
import com.invisible.app.ui.components.PermissionGate
import com.invisible.app.ui.components.ScreenScaffold
import com.invisible.app.ui.components.SectionTitle
import com.invisible.app.ui.theme.BodyStyle
import com.invisible.app.ui.theme.NeonAmber
import com.invisible.app.ui.theme.NeonCyan
import com.invisible.app.ui.theme.NeonGreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

private val CellAccent = NeonAmber

/** Импульс передачи сигнала от вышки к телефону (3 с). */
private const val SOTA_PULSE_MS = 3000

/** Пауза между импульсами передачи сигнала от вышки к телефону. */
private const val SOTA_PAUSE_MS = 3000

/** Полный цикл: импульс + пауза. */
private const val SOTA_PERIOD_MS = SOTA_PULSE_MS + SOTA_PAUSE_MS

/**
 * Момент касания волной телефона (мс от начала импульса): вспышка на экране смартфона
 * и старт звука приёма R.raw.sota_ping.
 */
private const val SOTA_RECV_MS = 1600f

/** Ответный импульс телефона стартует через 0.4 с после касания и летит к вышке 2.4 с. */
private const val SOTA_REPLY_MS = 2000f
private const val SOTA_REPLY_DUR = 2400f

/**
 * Звук приёма стартует в момент касания волной телефона: вспышка экрана на дисплее (rs = 0) = SOTA_RECV_MS.
 * Небольшое опережение компенсирует задержку старта SoundPool и вывода звука, чтобы звук и вспышка совпали на слух
 * (если на слух звук опаздывает — увеличьте значение, если спешит — уменьшите).
 */
private const val SOTA_PING_LEAD_MS = 30f

/**
 * Звук приёма сигнала SOTA: готовый ресурс [R.raw.sota_ping] через [SoundPool].
 * Не больше одного потока: новый запуск сначала обрывает предыдущий, звуки не накладываются.
 * [stop] обрывает звук мгновенно, [release] освобождает пул (один раз, при уходе с экрана).
 */
private class SotaPingPlayer(private val context: Context) {
    private val pool: SoundPool = SoundPool.Builder()
        .setMaxStreams(1)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        )
        .build()

    @Volatile private var soundId = 0
    @Volatile private var streamId = 0
    @Volatile private var loaded = false
    @Volatile private var released = false

    /** Предзагрузка (декодирование) ресурса при входе на экран. */
    fun preload() {
        if (released || soundId != 0) return
        pool.setOnLoadCompleteListener { _, _, status -> if (status == 0) loaded = true }
        soundId = pool.load(context, R.raw.sota_ping, 1)
    }

    /** Запуск «с начала»; если ресурс ещё не загрузился или экран закрыт — тихо пропускаем. */
    fun play() {
        if (released || !loaded) return
        val old = streamId
        if (old != 0) pool.stop(old)
        streamId = pool.play(soundId, 1f, 1f, 1, 0, 1f)
    }

    /** Мгновенная остановка (выход по «< Назад» или жесту «Назад»). */
    fun stop() {
        val id = streamId
        streamId = 0
        if (id != 0) pool.stop(id)
    }

    fun release() {
        if (released) return
        stop()
        released = true
        loaded = false
        pool.release()
    }
}

@Composable
fun CellularScreen(onBack: () -> Unit) {
    val appContext = LocalContext.current.applicationContext
    val ping = remember { SotaPingPlayer(appContext) }
    // предзагрузка при входе на экран, освобождение пула при выходе
    DisposableEffect(ping) {
        ping.preload()
        onDispose { ping.release() }
    }
    // звуки сцены (треск искр, гул передачи): синтезируются в коде, включаются в настройках сцены
    val sfx = remember { TowerSfx() }
    val sfxOn by remember { SettingsRepository.isTowerSfxEnabled(appContext) }.collectAsState(initial = true)
    LaunchedEffect(sfxOn) {
        sfx.enabled = sfxOn
        if (!sfxOn) sfx.stop()
    }
    LaunchedEffect(sfx) { withContext(Dispatchers.Default) { sfx.preload() } }
    DisposableEffect(sfx) { onDispose { sfx.release() } }
    // выход (кнопка «< Назад» или жест «Назад»): звук обрывается сразу, до начала перехода между экранами
    val leave = remember(onBack, ping, sfx) { { ping.stop(); sfx.stop(); onBack() } }
    BackHandler(onBack = leave)

    ScreenScaffold(
        title = "",
        onBack = leave,
        accent = CellAccent,
        titleSize = 20.sp,
        titleGap = 48.dp
    ) {
        PermissionGate(
            permissions = listOf(
                android.Manifest.permission.READ_PHONE_STATE,
                android.Manifest.permission.ACCESS_FINE_LOCATION
            ),
            rationale = "Чтобы прочитать данные сотовой сети, Android требует доступ к состоянию телефона и геолокации. Данные никуда не отправляются.",
            accent = CellAccent
        ) {
            CellularContent(onArrive = ping::play, sfx = sfx)
        }
    }
}

@SuppressLint("MissingPermission")
@Composable
private fun CellularContent(onArrive: () -> Unit, sfx: TowerSfx) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var snap by remember { mutableStateOf<CellSnapshot?>(null) }
    var savedKey by remember { mutableStateOf("") }
    var keyInput by remember { mutableStateOf("") }
    var dbMsg by remember { mutableStateOf<String?>(null) }
    var looking by remember { mutableStateOf(false) }
    var extra by remember { mutableStateOf<CellExtra?>(null) }
    var hoToken by remember { mutableIntStateOf(0) }
    var failToken by remember { mutableIntStateOf(0) }
    var dbRec by remember { mutableStateOf<TowerRecord?>(null) }
    // положение прежней вышки (для эффекта переключения на радаре) и последнее известное положение текущей
    var prevPos by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    val posHolder = remember { DoubleArray(3) }
    // соседние вышки с известным положением (из базы) и погода для сцены
    val nbCache = remember { HashMap<String, TowerRecord?>() }
    var nbDots by remember { mutableStateOf<List<NbDot>>(emptyList()) }
    var weather by remember { mutableStateOf<WeatherNow?>(null) }
    val weatherOn by remember { SettingsRepository.isTowerWeatherEnabled(context) }.collectAsState(initial = true)
    val sfxOn by remember { SettingsRepository.isTowerSfxEnabled(context) }.collectAsState(initial = true)

    // положение телефона обновляется на ходу, замеры вышки копятся по пути
    val myLoc = rememberLiveLocation(context)
    val locator = remember { TowerLocator() }
    var fix by remember { mutableStateOf(TowerFix.NONE) }

    // погода обновляется раз в полчаса; наружу уходят только координаты, округлённые до 0,1° (около 10 км)
    val wKey = myLoc.value?.let { "${Math.round(it.latitude * 10.0)}|${Math.round(it.longitude * 10.0)}" } ?: ""
    LaunchedEffect(weatherOn, wKey) {
        if (!weatherOn || wKey.isEmpty()) {
            weather = null
            return@LaunchedEffect
        }
        val loc = myLoc.value ?: return@LaunchedEffect
        while (true) {
            val w = TowerWeatherTools.fetch(loc.latitude, loc.longitude)
            if (w != null) weather = w
            delay(1_800_000L)
        }
    }

    LaunchedEffect(Unit) {
        val k = SettingsRepository.getOpenCellIdKey(context) ?: ""
        savedKey = k
        keyInput = k
    }

    // Обновляем данные вышки каждые 3 секунды
    LaunchedEffect(Unit) {
        var prevKey = ""
        var prevDbm: Int? = null
        while (true) {
            val r = withContext(Dispatchers.Default) { CellularTools.read(context) to readExtra(context) }
            val ns = r.first
            snap = ns
            extra = r.second
            // смена обслуживающей вышки (cell id / PCI): короткая анимация «переключения» в сцене
            val key = "${ns.cellId}|${ns.pci}"
            if (prevKey.any { it.isDigit() } && key.any { it.isDigit() } && key != prevKey) {
                hoToken++
            }
            prevKey = key
            // сбой сети: сигнал пропал или резко упал (на 20 dB и больше) — вышка коротко «моргнёт»
            val pd = prevDbm
            val nd = ns.dbm
            if (pd != null && ((nd == null && ns.level == 0) || (nd != null && nd < pd - 20))) failToken++
            prevDbm = nd
            // замер для поиска вышки: только по свежей позиции; на месте новых замеров нет (шума нет)
            val loc = myLoc.value
            val siteKey = siteKeyOf(ns)
            if (loc != null && siteKey.isNotEmpty() && isFreshLocation(loc)) {
                if (locator.add(siteKey, loc.latitude, loc.longitude, loc.accuracy, ns.timingAdvance)) {
                    fix = locator.fix
                }
            }
            delay(3000)
        }
    }

    val s = snap
    val nbs = extra?.neighbors.orEmpty()
    val secCount = sectorCountOf(s)
    // запись вышки в OpenCellID запрашивается сама при смене соты (если сохранён ключ), чтобы направление было известно сразу
    val curCell = s?.let { "${it.mcc}|${it.mnc}|${it.area}|${it.cellId}" } ?: ""
    LaunchedEffect(savedKey, curCell) {
        // переключение вышки: прежнее положение запоминается, радар покажет, как точка гаснет
        if (posHolder[2] > 0.5) prevPos = Pair(posHolder[0], posHolder[1])
        dbRec = null
        dbMsg = null
        val sn = snap
        if (savedKey.isNotBlank() && sn != null && sn.cidNum != null) {
            looking = true
            try {
                val rec = CellularTools.fetchTowerRecord(savedKey, sn)
                if (rec != null) dbRec = rec else dbMsg = "вышка не найдена в базе (или нет интернета)"
            } finally {
                looking = false
            }
        }
    }

    // координаты соседей из базы: только для тех, чей идентификатор телефон сообщил (до трёх, результат запоминается)
    val nbKey = nbs.take(3).mapNotNull { it.key }.joinToString(";")
    LaunchedEffect(savedKey, nbKey) {
        if (savedKey.isBlank() || nbKey.isEmpty()) {
            nbDots = emptyList()
            return@LaunchedEffect
        }
        val list = ArrayList<NbDot>()
        for (n in nbs.take(3)) {
            val k = n.key ?: continue
            val rec = if (nbCache.containsKey(k)) nbCache[k] else {
                val r = CellularTools.fetchTowerRecordFor(savedKey, n.mcc ?: "", n.mnc ?: "", n.lac ?: 0, n.cid ?: 0L)
                nbCache[k] = r
                r
            }
            if (rec != null) list.add(NbDot(k, rec.lat, rec.lon))
        }
        nbDots = list
    }

    SotaScene(
        level = s?.level ?: 0,
        dbm = s?.dbm,
        known = s != null,
        operator = s?.operator.orEmpty(),
        tech = s?.tech.orEmpty(),
        color = CellAccent,
        modifier = Modifier.fillMaxWidth(),
        onArrive = onArrive,
        nq0 = if (nbs.size > 0) ((nbs[0].dbm + 120f) / 45f).coerceIn(0.15f, 1f) else -1f,
        nq1 = if (nbs.size > 1) ((nbs[1].dbm + 120f) / 45f).coerceIn(0.15f, 1f) else -1f,
        nq2 = if (nbs.size > 2) ((nbs[2].dbm + 120f) / 45f).coerceIn(0.15f, 1f) else -1f,
        hoToken = hoToken,
        sectors = secCount,
        serving = servingSectorOf(s, secCount),
        failToken = failToken,
        weather = weather,
        onHum = { sfx.hum() },
        onCrackle = { strength, big -> sfx.crackle(strength, big) }
    )

    if (s == null) {
        HintText("Читаю данные сети…")
        return
    }

    if (!s.simReady) {
        HintText("SIM-карта не готова или нет сети. Данные вышки могут быть недоступны.")
    }

    NeonCard(CellAccent) {
        SectionTitle("Сеть", CellAccent)
        InfoRow("Оператор", s.operator)
        InfoRow("Тип сети", s.networkType)
        InfoRow("Технология вышки", s.tech)
        InfoRow("Cell ID", s.cellId)
        InfoRow(if (s.tech.startsWith("LTE") || s.tech.startsWith("5G")) "TAC" else "LAC", s.area)
        InfoRow("PCI", s.pci)
        InfoRow(
            "Сигнал",
            if (s.dbm != null) "${s.dbm} dBm (${s.level} из 4)" else "недоступно"
        )
        s.asu?.let { InfoRow("ASU", it.toString()) }
        extra?.rsrq?.let { InfoRow("RSRQ", "$it dB") }
        extra?.sinr?.let { InfoRow("SINR", String.format(java.util.Locale.US, "%.1f dB", it)) }
        if (extra?.roaming == true) InfoRow("Роуминг", "Да, вы в роуминге", NeonAmber)
    }

    val me = myLoc.value
    val taDist = s.timingAdvance?.let { if (it == 0) 20.0 else it * TowerLocator.TA_STEP_M }
    val rec = dbRec
    val target = resolveTarget(me, fix, rec, taDist)
    SideEffect {
        if (target != null) {
            posHolder[0] = target.lat
            posHolder[1] = target.lon
            posHolder[2] = 1.0
        }
    }
    // соседи для радара и прежняя вышка для эффекта переключения
    val out2 = FloatArray(2)
    val radarNbs = nbs.take(3).map { n ->
        val dot = n.key?.let { k -> nbDots.firstOrNull { it.key == k } }
        if (dot != null && me != null) {
            Location.distanceBetween(me.latitude, me.longitude, dot.lat, dot.lon, out2)
            RadarNb(n.label, n.dbm, (out2[1] + 360f) % 360f, out2[0])
        } else {
            RadarNb(n.label, n.dbm, Float.NaN, Float.NaN)
        }
    }
    val radarPrev = prevPos?.let { p ->
        if (me != null) {
            Location.distanceBetween(me.latitude, me.longitude, p.first, p.second, out2)
            RadarPrev((out2[1] + 360f) % 360f, out2[0])
        } else {
            null
        }
    }

    val est = CellularTools.estimateDistance(s)
    NeonCard(NeonCyan) {
        SectionTitle("Расстояние до вышки")
        if (est != null) {
            InfoRow("Примерно", CellularTools.formatDistanceHuman(est.first), NeonGreen)
            HintText("Метод: ${est.second}. Android не сообщает координаты вышки, поэтому это только оценка. Timing Advance считает шагами по 78 м, поэтому число меняется ступеньками, а ближе 80 м пишем «рядом».")
        } else {
            HintText("Недостаточно данных для оценки. Попробуйте на открытом месте с сетью.")
        }
        if (rec != null) {
            if (me != null) {
                val out = FloatArray(1)
                Location.distanceBetween(me.latitude, me.longitude, rec.lat, rec.lon, out)
                InfoRow(
                    "По базе OpenCellID",
                    CellularTools.formatDistanceHuman(out[0].toDouble()),
                    if (rec.doubtful) NeonAmber else NeonGreen
                )
            } else {
                InfoRow("По базе OpenCellID", "вышка найдена, но нет координат телефона", NeonAmber)
            }
            rec.samples?.let {
                InfoRow("Записей в базе", CellularTools.measurementsText(it), if (rec.doubtful) NeonAmber else NeonCyan)
            }
            if (rec.doubtful) {
                HintText("В базе всего одно измерение: координаты вышки могут оказаться случайной точкой. Радар сверит их с вашими замерами.")
            }
        } else if (dbMsg != null) {
            InfoRow("По базе OpenCellID", dbMsg.orEmpty(), NeonAmber)
        }
    }

    TowerRadarCard(
        me = me,
        target = target,
        status = radarStatus(me, target, fix, noTa = s.timingAdvance == null && fix.count == 0),
        neighbors = radarNbs,
        prev = radarPrev,
        hoToken = hoToken
    )

    // Сцена: погода и звуки
    NeonCard(NeonCyan) {
        SectionTitle("Сцена с вышкой")
        HintText("Погода рисуется на сцене по данным открытого сервиса Open-Meteo: на сервер уходят только координаты, округлённые до 10 км. Звуки (треск искр, гул передачи) синтезируются на телефоне.")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            VolumeButton(if (weatherOn) "Погода: вкл" else "Погода: выкл", NeonCyan) {
                scope.launch {
                    SettingsRepository.setTowerWeatherEnabled(context, !weatherOn)
                    AudioEngine.click()
                }
            }
            VolumeButton(if (sfxOn) "Звуки: вкл" else "Звуки: выкл", NeonCyan) {
                scope.launch {
                    SettingsRepository.setTowerSfxEnabled(context, !sfxOn)
                    AudioEngine.click()
                }
            }
        }
    }

    // Ключ OpenCellID (необязательно)
    NeonCard(CellAccent) {
        SectionTitle("OpenCellID (необязательно)", CellAccent)
        HintText("Если вы введёте свой API-ключ OpenCellID, приложение запросит координаты вышки из их базы, посчитает реальное расстояние и сразу покажет направление. Без ключа направление ищется по вашим замерам: нужен 4G (LTE) и прогулка по дуге.")
        val shape = RoundedCornerShape(10.dp)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(Color(0x22FFFFFF))
                .border(1.dp, CellAccent.copy(alpha = 0.6f), shape)
                .padding(12.dp)
        ) {
            BasicTextField(
                value = keyInput,
                onValueChange = { keyInput = it },
                singleLine = true,
                textStyle = BodyStyle.copy(color = Color.White, fontSize = 15.sp),
                cursorBrush = SolidColor(CellAccent),
                modifier = Modifier.fillMaxWidth()
            )
            if (keyInput.isEmpty()) {
                HintText("Вставьте API-ключ")
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            VolumeButton("Сохранить ключ", CellAccent) {
                scope.launch {
                    SettingsRepository.saveOpenCellIdKey(context, keyInput)
                    savedKey = keyInput.trim()
                    AudioEngine.click()
                }
            }
            if (savedKey.isNotBlank()) {
                VolumeButton(if (looking) "Ищу…" else "Уточнить по базе", NeonCyan) {
                    if (!looking) {
                        scope.launch {
                            looking = true
                            dbMsg = null
                            try {
                                val r = CellularTools.fetchTowerRecord(savedKey, s)
                                if (r == null) {
                                    dbRec = null
                                    dbMsg = "вышка не найдена в базе (или нет интернета)"
                                } else {
                                    dbRec = r
                                }
                            } finally {
                                looking = false
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Площадка вышки для замеров: у LTE старшие биты Cell ID — номер eNB, поэтому смена сектора замеры не сбрасывает. */
private fun siteKeyOf(s: CellSnapshot): String {
    val cid = s.cidNum ?: return ""
    val site = if (s.tech.startsWith("LTE")) cid shr 8 else cid
    return "${s.mcc}|${s.mnc}|${s.area}|$site"
}

private fun isFreshLocation(l: Location): Boolean =
    (SystemClock.elapsedRealtimeNanos() - l.elapsedRealtimeNanos) / 1_000_000L <= 15_000L

/**
 * Живая позиция телефона (раз в секунду по GPS, сеть — запасной вариант). Старая «последняя известная» позиция
 * годится только для старта: по ней замеры не берутся, они требуют свежей точки.
 */
@SuppressLint("MissingPermission")
@Composable
private fun rememberLiveLocation(context: Context): State<Location?> {
    val state = remember { mutableStateOf<Location?>(null) }
    DisposableEffect(context) {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        state.value = lastKnown(context)
        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                val old = state.value
                val better = old == null ||
                    location.provider == LocationManager.GPS_PROVIDER ||
                    !isFreshLocation(old) ||
                    location.accuracy < old.accuracy
                if (better) state.value = location
            }

            @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
            override fun onProviderEnabled(provider: String) {}
            override fun onProviderDisabled(provider: String) {}
        }
        try {
            if (lm != null) {
                if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                    lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 1f, listener, Looper.getMainLooper())
                }
                if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                    lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 3000L, 5f, listener, Looper.getMainLooper())
                }
            }
        } catch (_: Exception) {
            // нет разрешения или провайдера: остаётся последняя известная позиция
        }
        onDispose { lm?.removeUpdates(listener) }
    }
    return state
}

// ============================================================================
//  Дополнительные данные сети: RSRQ/SINR, роуминг и соседние вышки (читаются прямо из TelephonyManager)
// ============================================================================

private class NeighborCell(
    val label: String,
    val dbm: Int,
    val mcc: String? = null,
    val mnc: String? = null,
    val lac: Int? = null,
    val cid: Long? = null
) {
    /** Идентификатор для запроса в OpenCellID; null, если телефон не сообщил его целиком. */
    val key: String? get() = if (mcc != null && mnc != null && lac != null && cid != null) "$mcc|$mnc|$lac|$cid" else null
}

private class CellExtra(
    val rsrq: Int?,
    val sinr: Float?,
    val roaming: Boolean,
    val neighbors: List<NeighborCell>
)

@SuppressLint("MissingPermission")
private fun readExtra(context: Context): CellExtra {
    val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
    var rsrq: Int? = null
    var sinr: Float? = null
    val nb = ArrayList<NeighborCell>()
    val roaming = try { tm?.isNetworkRoaming == true } catch (_: Throwable) { false }
    val infos = try { tm?.allCellInfo } catch (_: Throwable) { null } ?: emptyList()
    val un = CellInfo.UNAVAILABLE
    for (ci in infos) {
        try {
            when (ci) {
                is CellInfoLte -> {
                    val ss = ci.cellSignalStrength
                    if (ci.isRegistered) {
                        if (ss.rsrq != un) rsrq = ss.rsrq
                        if (ss.rssnr != un) sinr = ss.rssnr / 10f   // LTE отдаёт SINR в десятых долях dB
                    } else if (ss.dbm != un && ss.dbm < 0) {
                        val id = ci.cellIdentity
                        nb.add(
                            NeighborCell(
                                "LTE · PCI ${id.pci}", ss.dbm, id.mccString, id.mncString,
                                id.tac.takeIf { it != un && it >= 0 },
                                id.ci.takeIf { it != un && it >= 0 }?.toLong()
                            )
                        )
                    }
                }
                is CellInfoNr -> {
                    val ss = ci.cellSignalStrength as? CellSignalStrengthNr
                    if (ss != null) {
                        if (ci.isRegistered) {
                            val rq = if (ss.ssRsrq != un) ss.ssRsrq else ss.csiRsrq
                            if (rq != un) rsrq = rq
                            val sn = if (ss.ssSinr != un) ss.ssSinr else ss.csiSinr
                            if (sn != un) sinr = sn.toFloat()
                        } else if (ss.dbm != un && ss.dbm < 0) {
                            val pci = (ci.cellIdentity as? CellIdentityNr)?.pci
                            nb.add(NeighborCell("5G · PCI ${pci ?: "?"}", ss.dbm))
                        }
                    }
                }
                is CellInfoWcdma -> if (!ci.isRegistered) {
                    val d = ci.cellSignalStrength.dbm
                    if (d != un && d < 0) {
                        val id = ci.cellIdentity
                        nb.add(
                            NeighborCell(
                                "3G · PSC ${id.psc}", d, id.mccString, id.mncString,
                                id.lac.takeIf { it != un && it >= 0 },
                                id.cid.takeIf { it != un && it >= 0 }?.toLong()
                            )
                        )
                    }
                }
                is CellInfoGsm -> if (!ci.isRegistered) {
                    val d = ci.cellSignalStrength.dbm
                    if (d != un && d < 0) {
                        val id = ci.cellIdentity
                        nb.add(
                            NeighborCell(
                                "2G · ARFCN ${id.arfcn}", d, id.mccString, id.mncString,
                                id.lac.takeIf { it != un && it >= 0 },
                                id.cid.takeIf { it != un && it >= 0 }?.toLong()
                            )
                        )
                    }
                }
                else -> {}
            }
        } catch (_: Throwable) {
        }
    }
    nb.sortByDescending { it.dbm }
    return CellExtra(rsrq, sinr, roaming, nb)
}

private enum class TowerSrc { DB, MEASURED, DB_DOUBTFUL }

/** Куда показывать вышку на радаре: азимут (от истинного севера) и расстояние от текущей позиции. */
private class RadarTarget(
    val lat: Double,
    val lon: Double,
    val bearing: Float,
    val distM: Float,
    val src: TowerSrc,
    val sigmaM: Float,      // погрешность положения, м (0 — не известна)
    val doubt: String?      // чем сомнительна запись в базе (null — ничем)
)

/** Положение соседней вышки из базы (если телефон сообщил её идентификатор и ключ OpenCellID сохранён). */
private class NbDot(val key: String, val lat: Double, val lon: Double)

/** Соседняя вышка для радара; [bearing] = NaN, если положение неизвестно (тогда только строка с уровнем сигнала). */
private class RadarNb(val label: String, val dbm: Int, val bearing: Float, val distM: Float)

/** Прежняя вышка при переключении: радар рисует её гаснущей. */
private class RadarPrev(val bearing: Float, val distM: Float)

/**
 * Выбор источника положения вышки. Надёжная запись из базы (больше одного измерения и сходится с Timing Advance)
 * даёт направление сразу. Иначе берётся найденное по замерам положение. Если нет и его, сомнительная запись
 * из базы всё равно показывается, но пунктиром.
 */
private fun resolveTarget(me: Location?, fix: TowerFix, db: TowerRecord?, taDistM: Double?): RadarTarget? {
    if (me == null) return null
    val out = FloatArray(2)
    var dbTarget: RadarTarget? = null
    if (db != null) {
        Location.distanceBetween(me.latitude, me.longitude, db.lat, db.lon, out)
        val dist = out[0]
        val bearing = (out[1] + 360f) % 360f
        val mismatch = taDistM != null && abs(dist - taDistM) > max(300.0, 0.6 * taDistM)
        val doubt = when {
            db.doubtful -> "В базе только ${CellularTools.measurementsText(db.samples ?: 1)}: запись сомнительная"
            mismatch -> "Координаты из базы не сходятся с Timing Advance"
            else -> null
        }
        dbTarget = RadarTarget(db.lat, db.lon, bearing, dist, if (doubt == null) TowerSrc.DB else TowerSrc.DB_DOUBTFUL, 0f, doubt)
        if (doubt == null) return dbTarget
    }
    if (fix.state == FixState.FIXED) {
        Location.distanceBetween(me.latitude, me.longitude, fix.lat, fix.lon, out)
        return RadarTarget(fix.lat, fix.lon, (out[1] + 360f) % 360f, out[0], TowerSrc.MEASURED, fix.sigmaM.toFloat(), dbTarget?.doubt)
    }
    return dbTarget
}

private fun radarStatus(me: Location?, target: RadarTarget?, fix: TowerFix, noTa: Boolean): String {
    if (me == null) return "Жду GPS: выйдите на открытое место."
    if (target != null) {
        return when (target.src) {
            TowerSrc.DB -> "Положение вышки взято из базы OpenCellID и сходится с Timing Advance."
            TowerSrc.MEASURED -> {
                val acc = ((target.sigmaM / 10f).roundToInt() * 10).coerceAtLeast(10)
                "Положение вышки найдено по вашим замерам (${CellularTools.samplesText(fix.count)}), точность около $acc м." +
                    (target.doubt?.let { " $it." } ?: "")
            }
            TowerSrc.DB_DOUBTFUL ->
                "${target.doubt}, точка показана пунктиром. Пройдите 100 м по дуге или зигзагом: радар найдёт вышку по замерам."
        }
    }
    return when {
        noTa -> "У этой соты нет Timing Advance (он есть только в 4G LTE), поэтому по замерам направление не найти. Помогает ключ OpenCellID."
        fix.state == FixState.AMBIGUOUS ->
            if (fix.ringM.isNaN()) "С какой стороны вышка, пока неясно. Сверните в сторону: нужна дуга или зигзаг, а не прямая."
            else "Вышка где-то в ${CellularTools.formatDistanceHuman(fix.ringM)} от вас, но с какой стороны, пока неясно. Сверните в сторону: нужна дуга или зигзаг шириной 40–60 м, а не прямая."
        else -> "Собираю замеры: ${CellularTools.samplesText(fix.count)}. Пройдите 100 м по дуге или зигзагом шириной 40–60 м, не по прямой. Если стоять на месте, замеры не копятся."
    }
}

private val RadarScales = floatArrayOf(150f, 300f, 600f, 1200f, 2500f, 5000f, 10000f, 20000f, 40000f)

/** Внешнее кольцо радара: ближайшая «круглая» дистанция, в которую вышка помещается с запасом. */
private fun radarScale(distM: Float): Float {
    for (s in RadarScales) if (distM * 1.1f <= s) return s
    return RadarScales[RadarScales.size - 1]
}

/** Разность углов a − b в градусах, приведённая к −180..180. */
private fun angDiff(a: Float, b: Float): Float {
    var d = (a - b) % 360f
    if (d > 180f) d -= 360f
    if (d < -180f) d += 360f
    return d
}

@Suppress("DEPRECATION")
private fun displayRotation(context: Context): Int = try {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) context.display?.rotation ?: 0
    else (context.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.rotation
} catch (_: Throwable) {
    0
}

/** Матрица «экран → мир»: учитывает поворот экрана, чтобы стрелка не уезжала на 90° в альбомной ориентации. */
private fun screenMatrix(rm: FloatArray, out: FloatArray, rot: Int): FloatArray {
    val ok = when (rot) {
        Surface.ROTATION_90 ->
            SensorManager.remapCoordinateSystem(rm, SensorManager.AXIS_Y, SensorManager.AXIS_MINUS_X, out)
        Surface.ROTATION_180 ->
            SensorManager.remapCoordinateSystem(rm, SensorManager.AXIS_MINUS_X, SensorManager.AXIS_MINUS_Y, out)
        Surface.ROTATION_270 ->
            SensorManager.remapCoordinateSystem(rm, SensorManager.AXIS_MINUS_Y, SensorManager.AXIS_X, out)
        else -> return rm
    }
    return if (ok) out else rm
}

/**
 * Куда смотрит телефон, градусы по магнитному северу. Лежит ровно — по верхнему краю экрана; стоит
 * вертикально (как при ходьбе с экраном перед собой) — по задней крышке, то есть по камере.
 * Матрица [r] переводит оси телефона в мир (восток, север, вверх).
 */
private fun deviceHeadingDeg(r: FloatArray): Float {
    val flat = abs(r[8]) > 0.7f
    val east = if (flat) r[1] else -r[2]
    val north = if (flat) r[4] else -r[5]
    var a = Math.toDegrees(atan2(east.toDouble(), north.toDouble())).toFloat()
    if (a < 0f) a += 360f
    return a
}

private val CompassDirs = arrayOf("С", "СВ", "В", "ЮВ", "Ю", "ЮЗ", "З", "СЗ")

private fun dirName(deg: Float): String {
    val d = ((deg % 360f) + 360f) % 360f
    return CompassDirs[((d / 45f) + 0.5f).toInt() % 8]
}

/**
 * Радар-компас. Круг привязан к сторонам света (север вверху, буквы С, В, Ю, З по краю), вышка стоит в точке,
 * которую определил пеленг: азимут задаёт направление, расстояние задаёт удаление от центра. При повороте телефона
 * вышка не двигается, поворачивается только стрелка «куда смотрит телефон». Волны расходятся от центра во все стороны,
 * как сонар на корабле: пеленг идёт вокруг, а не в одну сторону. Когда волна проходит через вышку (или соседа),
 * она вспыхивает, а рядом появляется расстояние. Совпала стрелка с вышкой, кольцо вспыхивает: можно идти.
 * При переключении на другую вышку прежняя гаснет, а новая вспыхивает.
 */
@Composable
private fun TowerRadarCard(
    me: Location?,
    target: RadarTarget?,
    status: String,
    neighbors: List<RadarNb>,
    prev: RadarPrev?,
    hoToken: Int
) {
    val context = LocalContext.current
    val measurer = rememberTextMeasurer()

    // компас телефона смотрит на магнитный север, а азимут вышки посчитан от истинного
    val declKey = me?.let { (it.latitude * 10.0).toInt() * 4000 + (it.longitude * 10.0).toInt() } ?: 0
    val declination = remember(declKey) {
        me?.let {
            GeomagneticField(
                it.latitude.toFloat(), it.longitude.toFloat(), it.altitude.toFloat(), System.currentTimeMillis()
            ).declination
        } ?: 0f
    }
    val decl by rememberUpdatedState(declination)

    var heading by remember { mutableFloatStateOf(Float.NaN) }
    var hasSensor by remember { mutableStateOf(true) }
    var sensorAcc by remember { mutableIntStateOf(SensorManager.SENSOR_STATUS_ACCURACY_HIGH) }

    DisposableEffect(Unit) {
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val sensor = sm?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        if (sm == null || sensor == null) {
            hasSensor = false
            onDispose { }
        } else {
            val rm = FloatArray(9)
            val rs = FloatArray(9)
            val rot = displayRotation(context)
            val l = object : SensorEventListener {
                override fun onSensorChanged(e: SensorEvent) {
                    SensorManager.getRotationMatrixFromVector(rm, e.values)
                    val az = (deviceHeadingDeg(screenMatrix(rm, rs, rot)) + decl + 360f) % 360f
                    val cur = heading
                    heading = if (cur.isNaN()) az else {
                        // сглаживание по кругу: дрожание компаса гасится, переход через 0°/360° без рывка
                        (cur + angDiff(az, cur) * 0.22f + 360f) % 360f
                    }
                }

                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
                    sensorAcc = accuracy
                }
            }
            sm.registerListener(l, sensor, SensorManager.SENSOR_DELAY_UI)
            onDispose { sm.unregisterListener(l) }
        }
    }

    val inf = rememberInfiniteTransition(label = "radar")
    val wave by inf.animateFloat(
        0f, 1f, infiniteRepeatable(tween(3000, easing = LinearEasing)), label = "radarWave"
    )
    // переключение на другую вышку: 0 → 1 (1 — покой)
    val ho = remember { Animatable(1f) }
    LaunchedEffect(hoToken) {
        if (hoToken > 0) {
            ho.snapTo(0f)
            ho.animateTo(1f, tween(2600, easing = LinearEasing))
        }
    }

    val letterStyle = remember { TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 14.sp) }
    val lN = remember(measurer) { measurer.measure(text = "С", style = letterStyle, softWrap = false, maxLines = 1) }
    val lE = remember(measurer) { measurer.measure(text = "В", style = letterStyle, softWrap = false, maxLines = 1) }
    val lS = remember(measurer) { measurer.measure(text = "Ю", style = letterStyle, softWrap = false, maxLines = 1) }
    val lW = remember(measurer) { measurer.measure(text = "З", style = letterStyle, softWrap = false, maxLines = 1) }
    val distText = target?.let { CellularTools.formatDistanceHuman(it.distM.toDouble()) }
    val labelStyle = remember { TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 13.sp) }
    val labelLayout = remember(distText) {
        distText?.let { measurer.measure(text = it, style = labelStyle, softWrap = false, maxLines = 1) }
    }
    val nbStyle = remember { TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 11.sp) }
    val nbKey = neighbors.joinToString("|") { it.label }
    val nbLayouts = remember(nbKey) {
        neighbors.map { measurer.measure(text = it.label.substringAfter("· "), style = nbStyle, softWrap = false, maxLines = 1) }
    }

    // общий масштаб: в круг помещаются вышка и все соседи с известным положением
    var maxDist = target?.distM ?: 0f
    for (n in neighbors) if (!n.bearing.isNaN() && n.distM <= 40000f) maxDist = max(maxDist, n.distM)
    val scale = radarScale(maxDist)

    NeonCard(NeonCyan) {
        SectionTitle("Направление на вышку")
        Box(Modifier.fillMaxWidth().height(244.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(240.dp)) {
                val dp = 1.dp.toPx()
                val c = center
                val radius = size.minDimension / 2f - 24f * dp
                val toRad = 0.0174533f
                val hd = if (heading.isNaN()) 0f else heading
                val hdRad = hd * toRad
                val hoV = ho.value
                val diff = if (target != null) angDiff(target.bearing, hd) else 180f
                // совпадение стрелки с вышкой: полностью в пределах 6°, исчезает за 14°
                val lock = if (target != null) ((14f - abs(diff)) / 8f).coerceIn(0f, 1f) else 0f
                val pulse = 0.65f + 0.35f * sin(wave * 2f * TW_PI * 2f)
                val wcol = lerp(NeonCyan, NeonGreen, lock)

                // вспышка точки: фронт любой из трёх волн прошёл через расстояние rf (доля радиуса) не так давно
                fun passFlash(rf: Float): Float {
                    var f = 0f
                    for (k in 0..2) {
                        val dtp = (wave + k / 3f) % 1f - rf
                        if (dtp >= 0f && dtp < 0.30f) f = max(f, 1f - dtp / 0.30f)
                    }
                    return f
                }

                // --- диск, кольца, оси и шкала
                drawCircle(Color.White.copy(alpha = 0.035f), radius, c)
                drawCircle(Color.White.copy(alpha = 0.07f), radius * 0.5f, c, style = Stroke(1.dp.toPx()))
                drawLine(Color.White.copy(alpha = 0.06f), Offset(c.x, c.y - radius), Offset(c.x, c.y + radius), strokeWidth = dp)
                drawLine(Color.White.copy(alpha = 0.06f), Offset(c.x - radius, c.y), Offset(c.x + radius, c.y), strokeWidth = dp)
                for (i in 0 until 36) {
                    val a = i * 10f * toRad
                    val major = i % 9 == 0
                    val len = if (major) 9f * dp else if (i % 3 == 0) 6f * dp else 3.5f * dp
                    val sx = sin(a)
                    val sy = -cos(a)
                    val col = if (i == 0) NeonAmber else Color.White.copy(alpha = if (major) 0.55f else 0.22f)
                    drawLine(
                        col,
                        Offset(c.x + sx * (radius - len), c.y + sy * (radius - len)),
                        Offset(c.x + sx * radius, c.y + sy * radius),
                        strokeWidth = if (major) 2f * dp else dp
                    )
                }

                // --- стороны света по краю: север своей меткой (янтарная буква), остальные белые
                val lr = radius + 13f * dp
                drawText(lN, color = NeonAmber, topLeft = Offset(c.x - lN.size.width / 2f, c.y - lr - lN.size.height / 2f))
                drawText(lE, color = Color.White.copy(alpha = 0.78f), topLeft = Offset(c.x + lr - lE.size.width / 2f, c.y - lE.size.height / 2f))
                drawText(lS, color = Color.White.copy(alpha = 0.78f), topLeft = Offset(c.x - lS.size.width / 2f, c.y + lr - lS.size.height / 2f))
                drawText(lW, color = Color.White.copy(alpha = 0.78f), topLeft = Offset(c.x - lr - lW.size.width / 2f, c.y - lW.size.height / 2f))

                // --- сонар: волны расходятся от центра во все стороны; в направлении стрелки дуга чуть ярче
                for (k in 0..2) {
                    val p = (wave + k / 3f) % 1f
                    val rw = radius * p
                    if (rw < 3f * dp) continue
                    val fade = (1f - p).coerceIn(0f, 1f)
                    drawCircle(wcol.copy(alpha = 0.30f * fade), rw, c, style = Stroke(2f * dp))
                    drawArc(
                        wcol.copy(alpha = 0.50f * fade), hd - 90f - 26f, 52f, false,
                        Offset(c.x - rw, c.y - rw), Size(rw * 2f, rw * 2f),
                        style = Stroke(2.8f * dp, cap = StrokeCap.Round)
                    )
                }

                // --- переключение на другую вышку: по кругу бежит кольцо, прежняя вышка гаснет
                if (hoV < 1f) {
                    drawCircle(NeonCyan.copy(alpha = 0.55f * (1f - hoV)), radius * smooth01(hoV), c, style = Stroke(3f * dp))
                    if (prev != null) {
                        val pa = prev.bearing * toRad
                        val pr = (radius * prev.distM / scale).coerceIn(radius * 0.10f, radius * 0.95f)
                        val pp = Offset(c.x + pr * sin(pa), c.y - pr * cos(pa))
                        val fa = 1f - smooth01(hoV)
                        drawCircle(NeonAmber.copy(alpha = 0.30f * fa), (10f + 18f * smooth01(hoV)) * dp, pp)
                        drawCircle(NeonAmber.copy(alpha = 0.85f * fa), 6f * dp, pp)
                        drawCircle(NeonAmber.copy(alpha = 0.60f * fa), (8f + 22f * smooth01(hoV)) * dp, pp, style = Stroke(1.5f * dp))
                    }
                }

                // --- соседние вышки: всегда в списке ниже, а на радаре там, где их положение известно
                for (i in neighbors.indices) {
                    val n = neighbors[i]
                    if (n.bearing.isNaN() || n.distM > 40000f) continue
                    val na = n.bearing * toRad
                    val nr = (radius * n.distM / scale).coerceIn(radius * 0.10f, radius * 0.97f)
                    val np = Offset(c.x + nr * sin(na), c.y - nr * cos(na))
                    val strength = ((n.dbm + 120f) / 45f).coerceIn(0.25f, 1f)
                    val nf = passFlash(nr / radius)
                    drawCircle(NeonCyan.copy(alpha = (0.10f + 0.35f * nf) * strength), (9f + 4f * nf) * dp, np)
                    drawCircle(NeonCyan.copy(alpha = 0.40f + 0.50f * strength), 4.2f * dp, np, style = Stroke(1.5f * dp))
                    drawCircle(NeonCyan.copy(alpha = 0.55f * strength), 1.6f * dp, np)
                    val nl = nbLayouts.getOrNull(i)
                    if (nl != null && nf > 0.05f) {
                        val lw = nl.size.width.toFloat()
                        val lx = if (np.x + 9f * dp + lw > size.width - 2f * dp) np.x - 9f * dp - lw else np.x + 9f * dp
                        drawText(nl, color = NeonCyan.copy(alpha = nf), topLeft = Offset(lx, np.y - nl.size.height / 2f))
                    }
                }

                // --- вышка в точке пеленга
                if (target != null) {
                    val az = target.bearing * toRad
                    val rT = (radius * target.distM / scale).coerceIn(radius * 0.10f, radius * 0.95f)
                    val tp = Offset(c.x + rT * sin(az), c.y - rT * cos(az))
                    // вспышка: фронт волны прошёл через вышку; при переключении новая вышка вспыхивает сама
                    val flash = max(passFlash(rT / radius), if (hoV < 1f) sin(hoV * TW_PI) else 0f)
                    if (target.src == TowerSrc.MEASURED && target.sigmaM > 0f) {
                        val rs = (radius * target.sigmaM / scale).coerceIn(6f * dp, radius * 0.6f)
                        drawCircle(NeonAmber.copy(alpha = 0.10f), rs, tp)
                        drawCircle(NeonAmber.copy(alpha = 0.28f), rs, tp, style = Stroke(dp))
                    }
                    val doubtful = target.src == TowerSrc.DB_DOUBTFUL
                    val base = if (doubtful) 0.55f else 1f
                    drawCircle(NeonAmber.copy(alpha = ((0.16f + 0.50f * flash + 0.25f * lock) * base).coerceIn(0f, 1f)), (14f + 6f * flash) * dp, tp)
                    if (doubtful) {
                        drawCircle(
                            NeonAmber.copy(alpha = 0.85f), 7f * dp, tp,
                            style = Stroke(1.6f * dp, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f * dp, 3f * dp)))
                        )
                    } else {
                        drawCircle(NeonAmber, 6f * dp, tp)
                        drawCircle(Color.White, 2.4f * dp, tp)
                    }
                    // расстояние рядом с вышкой: появляется, когда её накрыла волна или стрелка смотрит на неё
                    val la = max(flash, 0.65f * lock)
                    val ll = labelLayout
                    if (ll != null && la > 0.02f) {
                        val lw = ll.size.width.toFloat()
                        val lh = ll.size.height.toFloat()
                        val lx = if (tp.x + 12f * dp + lw > size.width - 2f * dp) tp.x - 12f * dp - lw else tp.x + 12f * dp
                        val ly = tp.y - lh / 2f
                        drawRoundRect(
                            Color(0xFF02040C).copy(alpha = 0.78f * la),
                            Offset(lx - 4f * dp, ly - 2f * dp), Size(lw + 8f * dp, lh + 4f * dp), CornerRadius(6f * dp)
                        )
                        drawText(ll, color = Color.White.copy(alpha = la), topLeft = Offset(lx, ly))
                    }
                }

                // --- кольцо вспыхивает, когда стрелка попала на вышку
                drawCircle(
                    lerp(Color.White.copy(alpha = 0.10f), NeonGreen.copy(alpha = 0.90f), lock),
                    radius, c, style = Stroke((1.5f + 2.5f * lock) * dp)
                )
                if (lock > 0.02f) {
                    drawCircle(NeonGreen.copy(alpha = 0.22f * lock * pulse), radius, c, style = Stroke(9f * dp))
                }

                // --- подвижная стрелка: куда смотрит телефон
                val dx = sin(hdRad)
                val dy = -cos(hdRad)
                val tip = Offset(c.x + dx * radius * 0.80f, c.y + dy * radius * 0.80f)
                val tail = Offset(c.x - dx * radius * 0.20f, c.y - dy * radius * 0.20f)
                val acol = lerp(NeonCyan, NeonGreen, lock)
                val sw = 4f * dp
                drawLine(acol.copy(alpha = 0.30f), tail, tip, strokeWidth = sw * 2.4f, cap = StrokeCap.Round)
                drawLine(acol, tail, tip, strokeWidth = sw, cap = StrokeCap.Round)
                for (sgn in intArrayOf(-1, 1)) {
                    val a = hdRad + 2.6f * sgn
                    drawLine(
                        acol, tip,
                        Offset(tip.x + sin(a) * radius * 0.22f, tip.y - cos(a) * radius * 0.22f),
                        strokeWidth = sw, cap = StrokeCap.Round
                    )
                }
                drawCircle(Color.White, 3f * dp, c)
            }
        }
        if (target != null) {
            InfoRow("Азимут", "${target.bearing.toInt()}° · ${dirName(target.bearing)}", NeonGreen)
            InfoRow("Расстояние", CellularTools.formatDistanceHuman(target.distM.toDouble()), NeonGreen)
            InfoRow(
                "Источник",
                when (target.src) {
                    TowerSrc.DB -> "база OpenCellID"
                    TowerSrc.MEASURED -> "ваши замеры"
                    TowerSrc.DB_DOUBTFUL -> "база OpenCellID, запись сомнительная"
                },
                if (target.src == TowerSrc.DB_DOUBTFUL) NeonAmber else NeonCyan
            )
        }
        // соседние вышки показываются всегда: уровень сигнала, а при известном положении ещё и направление
        if (neighbors.isEmpty()) {
            HintText("Соседних вышек сейчас не слышно: телефон их не сообщает.")
        } else {
            for (n in neighbors) {
                val where = if (n.bearing.isNaN()) "положение неизвестно"
                else "${CellularTools.formatDistanceHuman(n.distM.toDouble())} · ${dirName(n.bearing)}"
                InfoRow("Сосед · ${n.label.substringAfter("· ")}", "${n.dbm} dBm · $where", NeonCyan)
            }
        }
        HintText(status)
        if (!hasSensor) {
            HintText("В телефоне нет датчика поворота: стрелка недоступна.")
        } else if (sensorAcc <= SensorManager.SENSOR_STATUS_ACCURACY_LOW) {
            HintText("Компас сбился: помашите телефоном «восьмёркой».")
        }
        HintText(
            "Круг привязан к сторонам света: С вверху. Волны идут от центра во все стороны, как сонар. Вышка стоит на месте, " +
                "поворачивается только стрелка, куда смотрит телефон. Повернитесь, чтобы стрелка совпала с вышкой " +
                "(кольцо вспыхнет), и идите. " +
                (if (target != null || neighbors.any { !it.bearing.isNaN() })
                    "Внешнее кольцо — ${CellularTools.formatDistance(scale.toDouble())}. " else "") +
                "Расстояние меняется ступеньками по 78 м, ближе 80 м пишем «рядом»."
        )
    }
}

/** Вид погоды на сцене: 0..1 для дождя, снега, тумана, изморози и грозы. */
private class WeatherLook(val rain: Float, val snow: Float, val fog: Float, val frost: Float, val storm: Float)

private val NoWeather = WeatherLook(0f, 0f, 0f, 0f, 0f)

/** Код погоды WMO и осадки в вид сцены. Изморозь появляется при температуре около нуля и ниже. */
private fun weatherLook(w: WeatherNow?): WeatherLook {
    if (w == null) return NoWeather
    var rain = 0f
    var snow = 0f
    var fog = 0f
    var storm = 0f
    when (w.code) {
        45, 48 -> fog = 0.9f
        51, 53, 55, 56, 57 -> rain = 0.25f + 0.1f * (w.code - 51).coerceAtMost(2)
        61, 63, 65, 66, 67 -> rain = if (w.code == 65 || w.code == 67) 0.85f else if (w.code == 63) 0.6f else 0.4f
        71, 73, 75, 77 -> snow = if (w.code == 75) 0.9f else if (w.code == 73) 0.65f else 0.4f
        80, 81, 82 -> rain = 0.5f + 0.2f * (w.code - 80)
        85, 86 -> snow = if (w.code == 86) 0.85f else 0.6f
        95, 96, 99 -> {
            rain = 0.9f
            storm = 1f
        }
    }
    // реальные осадки (мм) усиливают или ослабляют картинку, но не создают дождь без кода
    if (rain > 0f && w.precipMm > 0.0) rain = max(rain, (w.precipMm / 3.0).toFloat().coerceAtMost(1f))
    if (w.tempC <= 0.5 && rain > 0f && snow == 0f) {
        snow = rain
        rain = 0f
    }
    val frost = if (w.tempC <= 0.5) ((1.5 - w.tempC) / 6.0).toFloat().coerceIn(0.25f, 1f) else 0f
    return WeatherLook(rain, snow, fog, frost, storm)
}

/** Данные соседних вышек для сцены: сила (0..1, −1 = нет) для трёх силуэтов. */
private class NbState {
    var q0 = -1f
    var q1 = -1f
    var q2 = -1f
    fun q(i: Int): Float = when (i) {
        0 -> q0
        1 -> q1
        else -> q2
    }
}

@SuppressLint("MissingPermission")
private fun lastKnown(context: Context): Location? =
    try {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)
            ?: lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
            ?: lm.getLastKnownLocation(LocationManager.PASSIVE_PROVIDER)
    } catch (_: Exception) {
        null
    }

// ============================================================================
//  Сцена SOTA: вышка (слева) → радиоволна → смартфон (справа)
// ============================================================================

/**
 * Цикл 6 с: импульс 3 с + пауза 3 с. Излучатель на вышке вращается непрерывно.
 * Импульс: ~1.6 с — волна касается телефона (в этот же кадр стартует звук приёма R.raw.sota_ping):
 * телефон дрожит, на экране появляется название оператора (~2 с), затем экран плавно гаснет
 * и остаётся тёмным до следующего приёма.
 */
@Composable
private fun SotaScene(
    level: Int,
    dbm: Int?,
    known: Boolean,
    operator: String,
    tech: String,
    color: Color,
    modifier: Modifier = Modifier,
    onArrive: () -> Unit,
    nq0: Float = -1f,
    nq1: Float = -1f,
    nq2: Float = -1f,
    hoToken: Int = 0,
    sectors: Int = 3,
    serving: Int = 0,
    failToken: Int = 0,
    weather: WeatherNow? = null,
    onHum: () -> Unit = {},
    onCrackle: (Float, Boolean) -> Unit = { _, _ -> }
) {
    val clock = remember { Animatable(0f) }
    // данные соты (число секторов, обслуживающий сектор) — в кадре читаются как обычные числа
    val live = remember { TowerLive() }
    SideEffect {
        live.sectors = sectors
        live.serving = serving
        val wl = weatherLook(weather)
        live.rain = wl.rain
        live.snow = wl.snow
        live.fog = wl.fog
        live.frost = wl.frost
        live.storm = wl.storm
    }
    val hum by rememberUpdatedState(onHum)
    val crackle by rememberUpdatedState(onCrackle)
    // треск: рисующий код отмечает каждый новый разряд, здесь он превращается в звук
    LaunchedEffect(live) {
        var seen = live.sparkSeq
        while (true) {
            delay(40)
            val cur = live.sparkSeq
            if (cur != seen) {
                seen = cur
                crackle(live.sparkStrength, live.sparkKind == 1)
            }
        }
    }
    // сбой сети: короткое «моргание» всей вышки (0 → 1, 1 = покой)
    val failAnim = remember { Animatable(1f) }
    LaunchedEffect(failToken) {
        if (failToken > 0) {
            failAnim.snapTo(0f)
            failAnim.animateTo(1f, tween(1500, easing = LinearEasing))
        }
    }
    // время суток: ночной режим, обновляется раз в минуту и плавно переходит
    var nightTarget by remember { mutableFloatStateOf(nightAmount()) }
    LaunchedEffect(Unit) {
        while (true) {
            nightTarget = nightAmount()
            delay(60_000L)
        }
    }
    val nightAnim by animateFloatAsState(nightTarget, tween(2500, easing = LinearEasing), label = "sotaNight")
    // соседние вышки (призрачные силуэты) и анимация переключения на другую вышку (0..1, 1 = нет)
    val nb = remember { NbState() }
    SideEffect {
        nb.q0 = nq0
        nb.q1 = nq1
        nb.q2 = nq2
    }
    val hoAnim = remember { Animatable(1f) }
    LaunchedEffect(hoToken) {
        if (hoToken > 0) {
            hoAnim.snapTo(0f)
            hoAnim.animateTo(1f, tween(2600, easing = LinearEasing))
        }
    }
    val inf = rememberInfiniteTransition(label = "sota")
    val blink by inf.animateFloat(
        0f, 1f, infiniteRepeatable(tween(1600, easing = LinearEasing)), label = "blink"
    )
    // непрерывные часы потока пакетов (около часа за круг, дальше цикл): независимы от 6-секундного цикла волны
    val flowT by inf.animateFloat(
        0f, 3600f, infiniteRepeatable(tween(3_600_000, easing = LinearEasing)), label = "flow"
    )
    val rateAnim by animateFloatAsState(netRate(tech), tween(900, easing = LinearEasing), label = "sotaRate")
    val flowAmt by animateFloatAsState(if (known) 1f else 0f, tween(600, easing = LinearEasing), label = "sotaFlow")
    val fs = remember { FlowState() }
    val arrive by rememberUpdatedState(onArrive)
    val measurer = rememberTextMeasurer()
    // реальный уровень сигнала (dBm) плавно ведёт цвет и плотность волн и число делений на экране телефона
    val qAnim by animateFloatAsState(
        signalQuality(dbm, level, known), tween(900, easing = LinearEasing), label = "sotaQ"
    )
    val barsAnim by animateFloatAsState(
        signalBars(dbm, level, known).toFloat(), tween(700, easing = LinearEasing), label = "sotaBars"
    )

    LaunchedEffect(Unit) {
        while (true) {
            clock.snapTo(0f)
            hum()
            coroutineScope {
                // звук привязан к тем же часам, что рисуют волну: стартует в кадре вспышки на телефоне
                launch {
                    snapshotFlow { clock.value }.first { it >= SOTA_RECV_MS - SOTA_PING_LEAD_MS }
                    arrive()
                }
                clock.animateTo(SOTA_PERIOD_MS.toFloat(), tween(SOTA_PERIOD_MS, easing = LinearEasing))
            }
        }
    }

    // кэши телефона и вышки (геометрия, кисти, пути, раскладка текста) строятся один раз на размер/оператора
    Spacer(
        modifier = modifier
            .height(230.dp)
            .drawWithCache {
                val pc = buildPhoneCache(size.width, size.height, operator, measurer)
                val tc = buildTowerCache(size.width, size.height, color)
                val gc = SceneCache(size.width, size.height, tc)
                val fx = TowerFx(size.width, size.height, tc)
                onDrawBehind {
                    drawSota(
                        clock.value, blink, barsAnim, qAnim, color, pc, tc, gc, fs, flowT, rateAnim, flowAmt, nb,
                        hoAnim.value, fx, live, nightAnim, failAnim.value
                    )
                }
            }
    )
}

/** Фазы потоков пакетов данных (копятся по времени кадра, поэтому смена скорости идёт без скачков). Ничего не создаётся в кадре. */
private class FlowState {
    var last = -1f
    var down = 0f    // вышка → телефон, 0..1
    var up = 0f      // телефон → вышка, 0..1
    var cable = 0f   // импульсы по кабелям шахты, 0..1
}

/** Скорость потока пакетов по типу сети: 5G быстрее всего, 2G медленнее всего. */
private fun netRate(tech: String): Float {
    val t = tech.uppercase()
    return when {
        t.startsWith("5G") || t.contains("NR") -> 1.00f
        t.startsWith("LTE") || t.contains("4G") -> 0.72f
        t.contains("WCDMA") || t.contains("UMTS") || t.contains("HSPA") || t.contains("3G") || t.contains("SCDMA") -> 0.45f
        t.contains("GSM") || t.contains("EDGE") || t.contains("GPRS") || t.contains("2G") -> 0.30f
        else -> 0.60f
    }
}

private fun smooth01(x: Float): Float {
    val t = x.coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

// ============================================================================
//  Смартфон SOTA: псевдо-3D (кэш геометрии, кистей, путей и раскладки текста строится один раз)
// ============================================================================

private val SotaGlass = Color(0xFF00E5FF)

/** Локальные координаты телефона: (0,0) — центр корпуса. Ничего из этого не создаётся в кадре. */
private class PhoneCache(
    val u: Float,
    val pw: Float,
    val ph: Float,
    val depth: Float,
    val dirX: Float,
    val dirY: Float,
    val corner: CornerRadius,
    val bezelCorner: CornerRadius,
    val inset: Float,
    val sl: Float,
    val st: Float,
    val sw: Float,
    val sh: Float,
    val scrCorner: CornerRadius,
    val layerColors: Array<Color>,
    val plateBrush: Brush,
    val edgeBrush: Brush,
    val sheen: Brush,
    val screenBrush: Brush,
    val glowBrush: Brush,
    val screenPath: Path,
    val gloss: Path,
    val glint: Path,
    val halo: Brush,
    val shock: Brush,
    val ringWide: Stroke,
    val ringThin: Stroke,
    val edgeStroke: Stroke,
    val iconStroke: Stroke,
    val nameLayout: TextLayoutResult,
    val nameTopLeft: Offset,
    val nameShadow: Shadow,
    val glossBrush: Brush,
    val gloss2: Path,
    val flashBrush: Brush,
    val iconHalo: Brush,
    val iconCy: Float
)

private fun Density.buildPhoneCache(w: Float, h: Float, operator: String, measurer: TextMeasurer): PhoneCache {
    val u = 1.dp.toPx()
    val ph = h * 0.60f
    val pw = ph * 0.50f
    val depth = 9f * u
    val n = 14
    // слои толщины корпуса — боковая грань: у лицевой кромки светлый титан, в середине зеркальный блик-«ребро»,
    // к задней стенке тёмный металл
    val layerColors = Array(n) { i ->
        val f = i / (n - 1f)
        val metal = lerp(Color(0xFFD5DDE7), Color(0xFF2A313B), smooth01(f))
        val k = (f - 0.30f) / 0.12f
        lerp(metal, Color.White, 0.38f * exp(-k * k))
    }
    val inset = pw * 0.07f
    val sl = -pw / 2f + inset
    val st = -ph / 2f + inset * 1.5f
    val sw = pw - inset * 2f
    val sh = ph - inset * 3f
    val scrCorner = CornerRadius(pw * 0.11f)
    val iconCy = st + sh * 0.30f

    // название оператора: шрифт подгоняется под ширину экрана, раскладка считается один раз
    val name = operator.trim().ifBlank { "Нет сети" }
    val maxW = sw * 0.88f
    var fs = pw * 0.19f
    var layout = measurer.measure(
        text = name,
        style = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = fs.toSp()),
        softWrap = false,
        maxLines = 1
    )
    if (layout.size.width > maxW) {
        fs *= maxW / layout.size.width
        layout = measurer.measure(
            text = name,
            style = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = fs.toSp()),
            softWrap = false,
            maxLines = 1
        )
    }

    return PhoneCache(
        u = u, pw = pw, ph = ph, depth = depth, dirX = 0.80f, dirY = 0.36f,
        corner = CornerRadius(pw * 0.16f),
        bezelCorner = CornerRadius(pw * 0.135f),
        inset = inset, sl = sl, st = st, sw = sw, sh = sh, scrCorner = scrCorner,
        layerColors = layerColors,
        plateBrush = Brush.linearGradient(
            0f to Color(0xFF7B8898),
            0.45f to Color(0xFF28313D),
            1f to Color(0xFF414E5F),
            start = Offset(-pw / 2f, -ph / 2f),
            end = Offset(pw / 2f, ph / 2f)
        ),
        edgeBrush = Brush.verticalGradient(
            0f to Color.White.copy(alpha = 0.85f),
            1f to Color.White.copy(alpha = 0.06f),
            startY = -ph / 2f,
            endY = ph / 2f
        ),
        // стеклянный глянец по всей лицевой стороне
        sheen = Brush.linearGradient(
            0f to Color.White.copy(alpha = 0.20f),
            0.38f to Color.Transparent,
            start = Offset(-pw / 2f, -ph / 2f),
            end = Offset(pw / 2f, ph / 2f)
        ),
        screenBrush = Brush.verticalGradient(
            listOf(Color(0xFF07131D), Color(0xFF0B2A3A)),
            startY = st,
            endY = st + sh
        ),
        glowBrush = Brush.radialGradient(
            listOf(SotaGlass.copy(alpha = 0.62f), SotaGlass.copy(alpha = 0.12f)),
            center = Offset(0f, st + sh * 0.45f),
            radius = sh * 0.75f
        ),
        screenPath = Path().apply {
            addRoundRect(RoundRect(sl, st, sl + sw, st + sh, scrCorner))
        },
        gloss = Path().apply {
            moveTo(sl, st + sh * 0.05f)
            lineTo(sl + sw * 0.70f, st)
            lineTo(sl, st + sh * 0.50f)
            close()
        },
        glint = Path(),
        halo = Brush.radialGradient(
            listOf(SotaGlass, Color.Transparent),
            center = Offset.Zero,
            radius = ph * 0.85f
        ),
        // шаровая оболочка волны приёма: прозрачная середина, яркая кромка
        shock = Brush.radialGradient(
            0f to Color.Transparent,
            0.62f to SotaGlass.copy(alpha = 0.04f),
            0.93f to SotaGlass.copy(alpha = 0.38f),
            1f to Color.Transparent,
            center = Offset.Zero,
            radius = ph * 0.8f
        ),
        ringWide = Stroke(6f * u, cap = StrokeCap.Round),
        ringThin = Stroke(1.8f * u, cap = StrokeCap.Round),
        edgeStroke = Stroke(1.4f * u),
        iconStroke = Stroke(2f * u, cap = StrokeCap.Round),
        nameLayout = layout,
        nameTopLeft = Offset(-layout.size.width / 2f, st + sh * 0.56f - layout.size.height / 2f),
        nameShadow = Shadow(SotaGlass.copy(alpha = 0.9f), Offset.Zero, 10f),
        // мягкий угловой блик по стеклу и вторая диагональная полоса отражения
        glossBrush = Brush.linearGradient(
            0f to Color.White.copy(alpha = 0.18f),
            1f to Color.Transparent,
            start = Offset(sl, st),
            end = Offset(sl + sw * 0.7f, st + sh * 0.5f)
        ),
        gloss2 = Path().apply {
            moveTo(sl + sw * 0.78f, st)
            lineTo(sl + sw * 0.92f, st)
            lineTo(sl + sw * 0.18f, st + sh)
            lineTo(sl + sw * 0.04f, st + sh)
            close()
        },
        // вспышка приёма: заливка экрана от иконки и яркий ореол вокруг неё
        flashBrush = Brush.radialGradient(
            0f to Color.White.copy(alpha = 0.85f),
            0.35f to SotaGlass.copy(alpha = 0.45f),
            1f to Color.Transparent,
            center = Offset(0f, iconCy),
            radius = sh * 0.7f
        ),
        iconHalo = Brush.radialGradient(
            listOf(Color.White.copy(alpha = 0.95f), SotaGlass.copy(alpha = 0.40f), Color.Transparent),
            center = Offset(0f, iconCy + pw * 0.05f),
            radius = pw * 0.34f
        ),
        iconCy = iconCy
    )
}

/**
 * Волны приёма вокруг телефона в 3D: горизонтальные кольца-эллипсы и шаровая оболочка.
 * Задняя дуга ([front] = false) рисуется ДО корпуса, передняя ([front] = true) — ПОСЛЕ, поэтому волна
 * огибает телефон. Начало координат — центр телефона.
 */
private fun DrawScope.drawRecvRings(pc: PhoneCache, t: Float, front: Boolean, glow: Color, core: Color, q: Float) {
    val base = t - 0.54f
    if (base < 0f || base > 1.4f) return
    val start = if (front) 0f else 180f
    val mul = if (front) 1f else 0.40f
    // число колец приёма и их яркость зависят от уровня сигнала
    val nR = 1.5f + 1.5f * q
    val am = 0.6f + 0.4f * q
    for (k in 0..2) {
        val wk = (nR - k).coerceIn(0f, 1f)
        if (wk <= 0f) continue
        val qq = (base - k * 0.11f) / 0.62f
        if (qq <= 0f || qq >= 1f) continue
        val e = qq * (2f - qq)
        val r = pc.pw * (0.80f + 2.0f * e)
        val ry = r * 0.36f
        val a = sin(qq * 3.14159f) * (1f - 0.18f * k) * mul * wk * am
        val tl = Offset(-r, -ry)
        val sz = Size(r * 2f, ry * 2f)
        drawArc(glow.copy(alpha = 0.10f * a), start, 180f, false, tl, sz, style = pc.ringWide)
        drawArc(core.copy(alpha = 0.85f * a), start, 180f, false, tl, sz, style = pc.ringThin)
    }
    if (!front) {
        val qs = (base / 0.75f).coerceIn(0f, 1f)
        if (qs > 0.001f && qs < 0.999f) {
            scale(0.45f + 1.0f * qs, Offset.Zero) {
                drawCircle(pc.shock, pc.ph * 0.8f, Offset.Zero, alpha = ((1f - qs) * 0.9f * am).coerceIn(0f, 1f))
            }
        }
    }
}

/**
 * Объёмный смартфон (разворот 3/4): титановый корпус выдавлен слоями с металлическим градиентом боковой грани,
 * на правом торце три кнопки, на нижнем — порт USB-C и динамики. Лицевая панель — тёмное стекло с угловым бликом,
 * диагональными отражениями и бегущей полосой. При касании волной ([flash]) на экране вспыхивает индикатор приёма.
 * Начало координат — центр телефона.
 */
private fun DrawScope.drawPhone3D(pc: PhoneCache, ms: Float, scr: Float, rs: Float, flash: Float) {
    val u = pc.u
    val pw = pc.pw
    val ph = pc.ph
    val left = -pw / 2f
    val top = -ph / 2f
    val body = Size(pw, ph)
    val d = pc.depth
    val fa = flash.coerceIn(0f, 1f)

    // тень корпуса
    drawRoundRect(
        Color.Black.copy(alpha = 0.35f),
        Offset(left + pc.dirX * d * 1.25f + 2f * u, top + pc.dirY * d * 1.25f + 4f * u),
        body,
        pc.corner
    )
    // боковая металлическая грань: слои от дальнего к ближнему
    val n = pc.layerColors.size
    for (i in n - 1 downTo 0) {
        val f = (i + 1f) / n
        drawRoundRect(pc.layerColors[i], Offset(left + pc.dirX * d * f, top + pc.dirY * d * f), body, pc.corner)
    }
    // боковые кнопки на правом торце: питание и две клавиши громкости
    val bx = pw / 2f + pc.dirX * d * 0.55f - 1.2f * u
    val by0 = pc.dirY * d * 0.55f
    val btnH = ph * 0.15f
    drawRoundRect(Color(0xFFC9D3DF), Offset(bx, by0 - ph * 0.05f), Size(2.6f * u, btnH), CornerRadius(1.3f * u))
    drawRoundRect(Color(0xFF47515E), Offset(bx + 1.6f * u, by0 - ph * 0.05f), Size(1.0f * u, btnH), CornerRadius(0.5f * u))
    drawRoundRect(Color.White.copy(alpha = 0.60f), Offset(bx + 0.3f * u, by0 - ph * 0.05f + 1f * u), Size(0.8f * u, btnH - 2f * u), CornerRadius(0.4f * u))
    for (k in 0..1) {
        val y = by0 - ph * (0.32f - 0.11f * k)
        val vh = ph * 0.085f
        drawRoundRect(Color(0xFFC9D3DF), Offset(bx, y), Size(2.6f * u, vh), CornerRadius(1.3f * u))
        drawRoundRect(Color(0xFF47515E), Offset(bx + 1.6f * u, y), Size(1.0f * u, vh), CornerRadius(0.5f * u))
        drawRoundRect(Color.White.copy(alpha = 0.60f), Offset(bx + 0.3f * u, y + 0.8f * u), Size(0.8f * u, vh - 1.6f * u), CornerRadius(0.4f * u))
    }
    // нижний торец: порт USB-C и два ряда отверстий динамика
    val portX = pc.dirX * d * 0.5f
    val portY = ph / 2f + pc.dirY * d * 0.5f
    drawRoundRect(Color(0xFF0A0D12), Offset(portX - pw * 0.085f, portY - 0.8f * u), Size(pw * 0.17f, 1.6f * u), CornerRadius(0.8f * u))
    for (si in 0..1) {
        val s = if (si == 0) -1f else 1f
        for (q in 0..2) {
            drawCircle(Color(0xFF0A0D12), 0.45f * u, Offset(portX + s * (pw * 0.17f + q * 2.4f * u), portY))
        }
    }

    // лицевая панель: титановая рамка, глянец, тёмное стекло
    drawRoundRect(pc.plateBrush, Offset(left, top), body, pc.corner)
    drawRoundRect(pc.sheen, Offset(left, top), body, pc.corner)
    drawRoundRect(pc.edgeBrush, Offset(left, top), body, pc.corner, style = pc.edgeStroke)
    drawRoundRect(
        Color(0xFF04070B),
        Offset(left + pc.inset * 0.45f, top + pc.inset * 0.45f),
        Size(pw - pc.inset * 0.9f, ph - pc.inset * 0.9f),
        pc.bezelCorner
    )

    // экран
    val sl = pc.sl
    val st = pc.st
    val sw = pc.sw
    val sh = pc.sh
    drawRoundRect(pc.screenBrush, Offset(sl, st), Size(sw, sh), pc.scrCorner)
    // свечение экрана: зажигается при приёме и плавно гаснет
    if (scr > 0f) {
        drawRoundRect(pc.glowBrush, Offset(sl, st), Size(sw, sh), pc.scrCorner, alpha = scr)
    }
    // вспышка приёма: яркая заливка экрана от иконки сигнала
    if (fa > 0.01f) {
        drawRoundRect(pc.flashBrush, Offset(sl, st), Size(sw, sh), pc.scrCorner, alpha = fa)
    }
    // вырез камеры
    drawRoundRect(Color.Black, Offset(-pw * 0.12f, st + 4f * u), Size(pw * 0.24f, 5f * u), CornerRadius(3f * u))
    drawCircle(Color(0xFF123A5C), 1.2f * u, Offset(pw * 0.07f, st + 6.5f * u))

    if (scr > 0.01f) {
        // иконка приёма: три дуги зажигаются по очереди, в момент вспышки белеют
        val icx = 0f
        val icy = pc.iconCy
        val arcCol = lerp(SotaGlass, Color.White, fa)
        for (i in 1..3) {
            val rr = pw * 0.075f * i
            val on = (rs * 4f - (i - 1) * 0.7f).coerceIn(0f, 1f)
            drawArc(
                arcCol.copy(alpha = (0.25f + 0.75f * on) * scr),
                -135f, 90f, false,
                Offset(icx - rr, icy - rr), Size(rr * 2f, rr * 2f),
                style = pc.iconStroke
            )
        }
        drawCircle(Color.White.copy(alpha = 0.9f * scr), radius = 2.8f * u, center = Offset(icx, icy + pw * 0.05f))
        // название мобильного оператора (раскладка из кэша)
        drawText(
            pc.nameLayout,
            color = Color.White,
            topLeft = pc.nameTopLeft,
            alpha = scr,
            shadow = pc.nameShadow
        )
        // строки «данных»
        for (i in 0..2) {
            val lw = sw * (0.62f - 0.12f * i)
            drawRoundRect(
                SotaGlass.copy(alpha = 0.30f * scr),
                topLeft = Offset(sl + sw * 0.12f, st + sh * 0.83f + i * 6f * u),
                size = Size(lw, 3f * u),
                cornerRadius = CornerRadius(1.5f * u)
            )
        }
    }
    // яркая вспышка индикатора приёма: ореол и расходящееся кольцо вокруг иконки
    if (fa > 0.01f) {
        val cy = pc.iconCy + pw * 0.05f
        drawCircle(pc.iconHalo, pw * 0.34f, Offset(0f, cy), alpha = fa)
        drawCircle(
            Color.White.copy(alpha = 0.9f * fa),
            pw * (0.10f + 0.30f * (1f - fa)),
            Offset(0f, cy),
            style = pc.ringThin
        )
    }

    // стеклянные блики по экрану: угловой градиент, диагональная полоса отражения и бегущий блик (клип по экрану)
    clipPath(pc.screenPath) {
        drawPath(pc.gloss, pc.glossBrush)
        drawPath(pc.gloss2, Color.White.copy(alpha = 0.05f))
        val gp = (ms / 4200f) % 1f
        if (gp < 0.5f) {
            val f = gp / 0.5f
            val skew = sh * 0.45f
            val bw = sw * 0.20f
            val x0 = sl - skew + f * (sw + skew + bw)
            val p = pc.glint
            p.reset()
            p.moveTo(x0, st)
            p.lineTo(x0 + bw, st)
            p.lineTo(x0 + bw - skew, st + sh)
            p.lineTo(x0 - skew, st + sh)
            p.close()
            drawPath(p, Color.White.copy(alpha = 0.16f * sin(f * 3.14159f)))
        }
    }
    drawRoundRect(Color.White.copy(alpha = 0.16f), Offset(sl, st), Size(sw, sh), pc.scrCorner, style = pc.edgeStroke)
    // полоса «домой»
    drawRoundRect(
        Color.White.copy(alpha = 0.55f),
        topLeft = Offset(-pw * 0.14f, top + ph - pc.inset * 0.95f),
        size = Size(pw * 0.28f, 2.6f * u),
        cornerRadius = CornerRadius(1.3f * u)
    )
}

// ============================================================================
//  Объёмная вышка связи (серебристая сталь): четырёхгранная ферма в перспективе, две площадки с перилами,
//  бетонный постамент, массив барабанов РРЛ, цветные микро-диоды, три кольца неоновой дымки и голубой маяк на шпиле.
//  Геометрия: ось вышки — вертикаль x = tx; в плане X вправо, Z к зрителю (камера чуть сверху),
//  проекция: sx = tx + X·(1 + pk·Z), sy = y + Z·TW_TILT. Все узлы пересчитываются в массивы кэша —
//  в кадре ничего не создаётся.
// ============================================================================

// имена оставлены прежними, цвета — серебристо-стальные (тёмная сталь → полированный хром)
private val TwBronzeDeep = Color(0xFF1C232B)
private val TwBronzeDark = Color(0xFF47535F)
private val TwBronze = Color(0xFF8593A2)
private val TwGold = Color(0xFFC4D0DC)
private val TwGoldHi = Color(0xFFE4ECF4)
private val TwGoldPale = Color(0xFFF7FBFF)
private val TwSteelFill = Color(0xFFB9CDE2)
private val TwBeaconBlue = Color(0xFF3AA6FF)
private val TwLedGold = Color(0xFFFFC94D)
private val TwGroundGlow = Color(0xFF19E6D0)
private val TwCable = Color(0xFF14100A)
private val TwRed = Color(0xFFFF5252)
private val TwGreen = Color(0xFF00FF9D)

private const val TW_N = 8                 // отметки по высоте: верх фермы, 6 ярусов, низ
private const val TW_TILT = 0.22f          // наклон камеры: ближние точки смещаются вниз
private const val TW_PI = 3.1415927f
private const val TW_SQRT2 = 1.4142135f
private const val TW_2PI_3 = 2.0943952f


/** Индексы отметок, на которых стоят технологические площадки (балконы). */
private val TW_DECKS = intArrayOf(3, 5)

/** Цвет индикатора яруса: 0 — красный, 1 — зелёный, 2 — акцент, 3 — циан. */
private val TW_LED_MAP = intArrayOf(0, 1, 2, 3, 0, 1)

private class TowerCache(
    val u: Float,
    val tx: Float,
    val ground: Float,
    val topY: Float,
    val spireTop: Float,
    val bw: Float,
    val tw: Float,
    val pedHalf: Float,
    val pedH: Float,
    val pk: Float,
    val ys: FloatArray,
    val beacon: Offset,
    val shadowCenter: Offset,
    val shadowR: Float,
    val towerGlow: Brush,
    val phoneGlow: Brush,
    val pedShadow: Brush,
    val ledCols: Array<Color>,
    val ledGlow: Array<Brush>,
    val beaconGlow: Brush,
    val beaconCore: Brush,
    val arcWide: Stroke,
    val arcThin: Stroke,
    val hair: Stroke
) {
    // узлы ферм: [опора * TW_N + отметка]
    val px = FloatArray(4 * TW_N)
    val py = FloatArray(4 * TW_N)
    val pz = FloatArray(4 * TW_N)      // глубина: > 0 — ближе к зрителю
    val pl = FloatArray(4 * TW_N)      // освещённость узла 0..1
    val fl = FloatArray(4)             // освещённость граней
    // углы площадки и призмы (экранные координаты, глубина)
    val dbx = FloatArray(4)
    val dby = FloatArray(4)
    val dbz = FloatArray(4)
    val cbx = FloatArray(4)
    val cby = FloatArray(4)
    // переиспользуемые контуры
    val quad = Path()
    val quad2 = Path()
    // секторные антенны: контур светового конуса и кисти (кэш, в кадре ничего не создаётся)
    val cone = Path()
    val coneBrush: Array<Brush> = Array(3) { n ->
        val cc = CONE_COL[n]
        Brush.radialGradient(
            0f to cc.copy(alpha = 0.55f),
            0.55f to cc.copy(alpha = 0.20f),
            1f to Color.Transparent,
            center = Offset.Zero, radius = bw * 2.5f
        )
    }
    // мятная подсветка конусов при хорошем сигнале (кисть в кэше, в кадре не создаётся)
    val coneMint: Brush = Brush.radialGradient(
        0f to Color(0xFF00E8A8).copy(alpha = 0.40f),
        0.55f to Color(0xFF00E8A8).copy(alpha = 0.14f),
        1f to Color.Transparent,
        center = Offset.Zero, radius = bw * 2.5f
    )
    // армиллярная сфера: проекции точек колец
    val arX = FloatArray(3 * (AR_SEG + 1))
    val arY = FloatArray(3 * (AR_SEG + 1))
    val arZ = FloatArray(3 * (AR_SEG + 1))
    // внутренняя шахта: проекции рельс и фидеров по отметкам, углы поворота и полуширина грани
    val hfA = FloatArray(TW_N)
    val caA = FloatArray(TW_N)
    val saA = FloatArray(TW_N)
    val shX = FloatArray(SH_CH * TW_N)
    val shY = FloatArray(SH_CH * TW_N)
    val shZ = FloatArray(SH_CH * TW_N)

    // v7: живое состояние кадра (выставляется в drawSota/drawTower; в кадре ничего не создаётся)
    var gPos = -1e6f        // положение бегущего блика вдоль его оси, px
    val gW = 15f * u        // ширина блика
    var lk = 1f             // яркость огней: сигнал, ночь, «моргание»
    var steady = 0f         // ровность огней (хороший сигнал горит ровнее)
    var ledDecay = 5f       // скорость затухания вспышки огня (слабый сигнал — вспышка короче)
    var night = 0f          // 0..1 — ночной режим
    var fFlick = 1f         // 1 — норма, меньше — «моргание» вышки при сбое сети
    var cPh = 0f            // фаза импульсов по кабелям шахты
    var cAmt = 0f           // видимость импульсов по кабелям
    var cBoost = 0f         // 0..1 — усиление электричества по кабелям при передаче в сторону телефона
    var flowT = 0f          // непрерывные часы потока, с: от них считаются слоты дуг по кабелям
    var sN = 3              // число секторов вышки
    var sServing = 0        // обслуживающий сектор
    var sW = 0f             // наведение секторов на телефон 0..1
    var sS = 0f             // угол вращения вышки для секторов
    var sLock = 0f          // доворот, при котором обслуживающий сектор смотрит на телефон
    var mimo = 0f           // появление панелей massive MIMO (5G)
    var storm = 0f          // 0..1 — гроза: молнии чаще и крупнее
    var frost = 0f          // 0..1 — изморозь на громоотводе и антеннах
    var sparkSeq = 0        // счётчик новых разрядов (для звука)
    var sparkKind = 0
    var sparkStrength = 0f
    var boltSlot = -1       // слот последней молнии: считается один раз на слот
    val elmoSlot = IntArray(8) { -1 }   // то же для огней Эльма: по одному на громоотвод и антенны

    /** Яркость бегущего блика в точке экрана (0..1). */
    fun glint(x: Float, y: Float): Float {
        val d = ((x - tx) * G_DX + (y - spireTop) * G_DY - gPos) / gW
        val a = d * d
        return if (a > 4f) 0f else exp(-a)
    }
}

private fun Density.buildTowerCache(w: Float, h: Float, color: Color): TowerCache {
    val u = 1.dp.toPx()
    val tx = w * 0.24f
    val ground = h * 0.84f
    val topY = h * 0.26f
    val bw = w * 0.096f
    val tw = w * 0.029f
    val pedHalf = bw + 8f * u
    val pedH = 8f * u
    val fr = floatArrayOf(0f, 0.14f, 0.30f, 0.46f, 0.62f, 0.78f, 0.92f, 1f)
    val ys = FloatArray(TW_N) { topY + (ground - topY) * fr[it] }
    val spireTop = topY - 44f * u
    val baseY = ground + pedH
    val shadowCenter = Offset(tx + pedHalf * 0.35f, baseY + pedHalf * 0.06f)
    val shadowR = pedHalf * 1.9f
    val ledCols = arrayOf(TwRed, TwGreen, color, SotaGlass)
    return TowerCache(
        u = u, tx = tx, ground = ground, topY = topY, spireTop = spireTop,
        bw = bw, tw = tw, pedHalf = pedHalf, pedH = pedH,
        pk = 0.0016f / u,
        ys = ys,
        beacon = Offset(tx, spireTop),
        shadowCenter = shadowCenter,
        shadowR = shadowR,
        towerGlow = Brush.radialGradient(
            listOf(TwGroundGlow.copy(alpha = 0.16f), Color.Transparent),
            center = Offset(tx, baseY),
            radius = w * 0.2f
        ),
        phoneGlow = Brush.radialGradient(
            listOf(SotaGlass, Color.Transparent),
            center = Offset(w * 0.80f, h * 0.92f),
            radius = w * 0.2f
        ),
        pedShadow = Brush.radialGradient(
            0f to Color.Black.copy(alpha = 0.60f),
            0.55f to Color.Black.copy(alpha = 0.28f),
            1f to Color.Transparent,
            center = shadowCenter,
            radius = shadowR
        ),
        ledCols = ledCols,
        ledGlow = Array(4) {
            Brush.radialGradient(listOf(ledCols[it], Color.Transparent), center = Offset.Zero, radius = 4.5f * u)
        },
        beaconGlow = Brush.radialGradient(
            listOf(TwBeaconBlue, Color.Transparent),
            center = Offset.Zero,
            radius = 28f * u
        ),
        beaconCore = Brush.radialGradient(
            listOf(Color.White, TwBeaconBlue),
            center = Offset(-1f * u, -1f * u),
            radius = 5f * u
        ),
        arcWide = Stroke(2f * u, cap = StrokeCap.Round),
        arcThin = Stroke(1.5f * u, cap = StrokeCap.Round),
        hair = Stroke(1.1f * u)
    )
}

/** Пересчёт проекций узлов ферм при повороте [base] и закрутке [twist] (верх закручен относительно основания). */
private fun updateTowerNodes(tc: TowerCache, base: Float, twist: Float) {
    val span = tc.ground - tc.topY
    for (i in 0 until TW_N) {
        val y = tc.ys[i]
        val f = (y - tc.topY) / span
        val r = (tc.tw + (tc.bw - tc.tw) * f) * TW_SQRT2
        for (k in 0..3) {
            val a = base + TW_PI / 4f + k * (TW_PI / 2f) + twist * (1f - f)
            val s = sin(a)
            val c = cos(a)
            val idx = k * TW_N + i
            tc.pz[idx] = c
            tc.px[idx] = tc.tx + r * s * (1f + tc.pk * r * c)
            tc.py[idx] = y + r * c * TW_TILT
            tc.pl[idx] = (0.5f + 0.5f * (-0.7f * s + 0.55f * c)).coerceIn(0f, 1f)
        }
    }
}

/**
 * Один пролёт грани фермы [k] между отметками [i] и [i + 1]: прозрачная панель, перекрёстные раскосы
 * и пояс. [front] = true — ближние грани (золотисто-бронзовый металл), false — дальние (тёмная бронза).
 */
private fun DrawScope.drawFaceSeg(tc: TowerCache, k: Int, i: Int, front: Boolean, color: Color) {
    val k2 = (k + 1) and 3
    val a1 = k * TW_N + i
    val a2 = k2 * TW_N + i
    val b1 = a1 + 1
    val b2 = a2 + 1
    val z = (tc.pz[a1] + tc.pz[a2] + tc.pz[b1] + tc.pz[b2]) * 0.25f
    if ((z >= 0f) != front) return
    val u = tc.u
    val pa1 = Offset(tc.px[a1], tc.py[a1])
    val pa2 = Offset(tc.px[a2], tc.py[a2])
    val pb1 = Offset(tc.px[b1], tc.py[b1])
    val pb2 = Offset(tc.px[b2], tc.py[b2])
    val q = tc.quad
    q.reset()
    q.moveTo(pa1.x, pa1.y)
    q.lineTo(pa2.x, pa2.y)
    q.lineTo(pb2.x, pb2.y)
    q.lineTo(pb1.x, pb1.y)
    q.close()
    if (front) {
        val lit = tc.fl[k]
        val vis = 0.55f + 0.45f * z
        drawPath(q, TwSteelFill.copy(alpha = 0.05f + 0.10f * vis))
        drawLine(
            color = lerp(TwBronze, TwGold, lit).copy(alpha = 0.85f * vis),
            start = pa1, end = pb2, strokeWidth = 1.3f * u
        )
        drawLine(
            color = lerp(TwBronzeDark, TwBronze, lit).copy(alpha = 0.90f * vis),
            start = pa2, end = pb1, strokeWidth = 1.3f * u
        )
        val tie = lerp(TwGold, TwGoldHi, lit).copy(alpha = 0.90f * vis)
        drawLine(color = tie, start = pa1, end = pa2, strokeWidth = 1.9f * u)
        if (i == TW_N - 2) {
            drawLine(color = tie, start = pb1, end = pb2, strokeWidth = 2.2f * u)
        }
        // бегущий блик по раскосам и поясам
        val gm = tc.glint((pa1.x + pb2.x) * 0.5f, (pa1.y + pb2.y) * 0.5f)
        if (gm > 0.04f) {
            drawPath(q, Color.White.copy(alpha = (0.10f * gm * vis).coerceIn(0f, 1f)))
            drawLine(Color.White.copy(alpha = (0.85f * gm * vis).coerceIn(0f, 1f)), pa1, pb2, strokeWidth = 1.5f * u, cap = StrokeCap.Round)
            drawLine(Color.White.copy(alpha = (0.65f * gm * vis).coerceIn(0f, 1f)), pa2, pb1, strokeWidth = 1.2f * u, cap = StrokeCap.Round)
        }
        val gt = tc.glint((pa1.x + pa2.x) * 0.5f, (pa1.y + pa2.y) * 0.5f)
        if (gt > 0.04f) {
            drawLine(Color.White.copy(alpha = (0.90f * gt * vis).coerceIn(0f, 1f)), pa1, pa2, strokeWidth = 2.2f * u, cap = StrokeCap.Round)
        }
    } else {
        val a = 0.45f - 0.25f * z
        drawPath(q, TwBronzeDeep.copy(alpha = 0.10f))
        drawLine(color = TwBronzeDark.copy(alpha = a), start = pa1, end = pb2, strokeWidth = 1.0f * u)
        drawLine(color = TwBronzeDeep.copy(alpha = a), start = pa2, end = pb1, strokeWidth = 1.0f * u)
        drawLine(color = TwBronzeDark.copy(alpha = a + 0.1f), start = pa1, end = pa2, strokeWidth = 1.4f * u)
        if (i == TW_N - 2) {
            drawLine(color = TwBronzeDark.copy(alpha = a + 0.1f), start = pb1, end = pb2, strokeWidth = 1.6f * u)
        }
    }
}

/**
 * Один пролёт несущей опоры [k] между отметками [i] и [i + 1]. Ближние опоры — полированное золото с
 * бегущим бликом, дальние — тёмная бронза. Для опор 0..2 в верхних пролётах идёт фидерный кабель антенн.
 */
private fun DrawScope.drawLegSeg(tc: TowerCache, k: Int, i: Int, front: Boolean) {
    val i1 = k * TW_N + i
    val i2 = i1 + 1
    val z = (tc.pz[i1] + tc.pz[i2]) * 0.5f
    if ((z >= 0f) != front) return
    val u = tc.u
    val p1 = Offset(tc.px[i1], tc.py[i1])
    val p2 = Offset(tc.px[i2], tc.py[i2])
    if (front) {
        val ll = (tc.pl[i1] + tc.pl[i2]) * 0.5f
        val wm = 0.75f + 0.25f * z
        val vis = 0.55f + 0.45f * z
        drawLine(
            color = TwBronzeDeep.copy(alpha = 0.90f * vis), start = p1, end = p2,
            strokeWidth = 5.4f * u * wm, cap = StrokeCap.Round
        )
        drawLine(
            color = lerp(TwBronze, TwGoldHi, ll).copy(alpha = vis), start = p1, end = p2,
            strokeWidth = 3.6f * u * wm, cap = StrokeCap.Round
        )
        drawLine(
            color = TwGoldPale.copy(alpha = (0.25f + 0.55f * ll) * vis),
            start = Offset(p1.x - 0.9f * u, p1.y), end = Offset(p2.x - 0.9f * u, p2.y),
            strokeWidth = 1.3f * u * wm
        )
        // бегущий зеркальный блик на металле
        val spec = ((ll - 0.62f) / 0.38f).coerceIn(0f, 1f)
        if (spec > 0.01f) {
            val dx = p2.x - p1.x
            val dy = p2.y - p1.y
            drawLine(
                color = Color.White.copy(alpha = 0.90f * spec * spec * vis),
                start = Offset(p1.x + dx * 0.20f, p1.y + dy * 0.20f),
                end = Offset(p1.x + dx * 0.62f, p1.y + dy * 0.62f),
                strokeWidth = 1.5f * u * wm, cap = StrokeCap.Round
            )
        }
        // бегущий блик по опоре: две половины, чтобы полоса не была «ступенькой»
        val mx = (p1.x + p2.x) * 0.5f
        val my = (p1.y + p2.y) * 0.5f
        val gA = tc.glint((p1.x + mx) * 0.5f, (p1.y + my) * 0.5f)
        val gB = tc.glint((mx + p2.x) * 0.5f, (my + p2.y) * 0.5f)
        if (gA > 0.04f) {
            drawLine(
                Color.White.copy(alpha = (0.90f * gA * vis).coerceIn(0f, 1f)), p1, Offset(mx, my),
                strokeWidth = 2.2f * u * wm, cap = StrokeCap.Round
            )
        }
        if (gB > 0.04f) {
            drawLine(
                Color.White.copy(alpha = (0.90f * gB * vis).coerceIn(0f, 1f)), Offset(mx, my), p2,
                strokeWidth = 2.2f * u * wm, cap = StrokeCap.Round
            )
        }
        // объёмные узловые пластины с болтами
        drawNode(tc, p1.x, p1.y, wm, ll, vis, tc.glint(p1.x, p1.y))
        if (i == TW_N - 2) drawNode(tc, p2.x, p2.y, wm * 1.3f, ll, vis, tc.glint(p2.x, p2.y))
    } else {
        val vis = 0.45f - 0.45f * z
        drawLine(
            color = TwBronzeDeep.copy(alpha = 0.85f * vis), start = p1, end = p2,
            strokeWidth = 4.2f * u, cap = StrokeCap.Round
        )
        drawLine(
            color = TwBronzeDark.copy(alpha = 0.95f * vis), start = p1, end = p2,
            strokeWidth = 2.7f * u, cap = StrokeCap.Round
        )
        drawLine(color = TwBronze.copy(alpha = 0.35f * vis), start = p1, end = p2, strokeWidth = 0.9f * u)
        drawCircle(TwBronzeDeep.copy(alpha = 0.7f * vis), 2.2f * u, p1)
    }
}

/**
 * Технологическая площадка (балкон) на отметке [lvl]. [part]: 0 — дальние перила (до настила),
 * 1 — настил с боковой кромкой, 2 — ближние перила (после настила).
 */
private fun DrawScope.drawDeck(tc: TowerCache, gc: SceneCache, lvl: Int, base: Float, twist: Float, part: Int, blink: Float) {
    val u = tc.u
    val y = tc.ys[lvl]
    val f = (y - tc.topY) / (tc.ground - tc.topY)
    val ang = base + twist * (1f - f)
    val r = (tc.tw + (tc.bw - tc.tw) * f + 4.5f * u) * TW_SQRT2
    for (k in 0..3) {
        val a = ang + TW_PI / 4f + k * (TW_PI / 2f)
        val z = r * cos(a)
        tc.dbx[k] = tc.tx + r * sin(a) * (1f + tc.pk * z)
        tc.dby[k] = y + z * TW_TILT
        tc.dbz[k] = z
    }
    val rh = 6.5f * u
    if (part != 1) {
        val front = part == 2
        val cTop = if (front) TwGoldHi else TwBronzeDark
        val cMid = if (front) TwGold.copy(alpha = 0.75f) else TwBronzeDark.copy(alpha = 0.70f)
        val cPost = if (front) TwGold else TwBronzeDark
        for (k in 0..3) {
            val k2 = (k + 1) and 3
            if ((tc.dbz[k] + tc.dbz[k2] >= 0f) == front) {
                val x1 = tc.dbx[k]
                val y1 = tc.dby[k]
                val x2 = tc.dbx[k2]
                val y2 = tc.dby[k2]
                drawLine(
                    color = cTop, start = Offset(x1, y1 - rh), end = Offset(x2, y2 - rh),
                    strokeWidth = (if (front) 1.5f else 1.2f) * u, cap = StrokeCap.Round
                )
                drawLine(
                    color = cMid, start = Offset(x1, y1 - rh * 0.5f), end = Offset(x2, y2 - rh * 0.5f),
                    strokeWidth = 1.0f * u, cap = StrokeCap.Round
                )
                val mx = (x1 + x2) * 0.5f
                val my = (y1 + y2) * 0.5f
                drawLine(color = cMid, start = Offset(mx, my), end = Offset(mx, my - rh), strokeWidth = 1.1f * u)
            }
            if ((tc.dbz[k] >= 0f) == front) {
                drawLine(
                    color = cPost, start = Offset(tc.dbx[k], tc.dby[k]),
                    end = Offset(tc.dbx[k], tc.dby[k] - rh),
                    strokeWidth = 1.5f * u, cap = StrokeCap.Round
                )
                // парные рубиновые заградительные огни на углах среднего балкона
                if (lvl == TW_RUBY_DECK) {
                    drawRubyPair(tc, gc, tc.dbx[k], tc.dby[k] - rh, blink, if (front) 1f else 0.6f)
                }
            }
        }
        return
    }
    // настил
    val th = 2.2f * u
    for (k in 0..3) {
        val k2 = (k + 1) and 3
        if (tc.dbz[k] + tc.dbz[k2] >= 0f) {
            val en = ang + (k + 1) * (TW_PI / 2f)
            val lit = (0.5f + 0.5f * (-0.7f * sin(en) + 0.55f * cos(en))).coerceIn(0f, 1f)
            val s = tc.quad2
            s.reset()
            s.moveTo(tc.dbx[k], tc.dby[k])
            s.lineTo(tc.dbx[k2], tc.dby[k2])
            s.lineTo(tc.dbx[k2], tc.dby[k2] + th)
            s.lineTo(tc.dbx[k], tc.dby[k] + th)
            s.close()
            drawPath(s, lerp(TwBronzeDark, TwBronze, lit))
        }
    }
    val q = tc.quad
    q.reset()
    q.moveTo(tc.dbx[0], tc.dby[0])
    q.lineTo(tc.dbx[1], tc.dby[1])
    q.lineTo(tc.dbx[2], tc.dby[2])
    q.lineTo(tc.dbx[3], tc.dby[3])
    q.close()
    drawPath(q, Color(0xFF39424C))
    // решётчатый настил: внутренний тёмный контур
    val cx = (tc.dbx[0] + tc.dbx[1] + tc.dbx[2] + tc.dbx[3]) * 0.25f
    val cy = (tc.dby[0] + tc.dby[1] + tc.dby[2] + tc.dby[3]) * 0.25f
    val g = tc.quad2
    g.reset()
    for (k in 0..3) {
        val gx = tc.dbx[k] + (cx - tc.dbx[k]) * 0.22f
        val gy = tc.dby[k] + (cy - tc.dby[k]) * 0.22f
        if (k == 0) g.moveTo(gx, gy) else g.lineTo(gx, gy)
    }
    g.close()
    drawPath(g, Color(0xFF1B2128).copy(alpha = 0.55f))
    // светлая кромка ближних сторон, заклёпки по ней и бегущий блик
    for (k in 0..3) {
        val k2 = (k + 1) and 3
        if (tc.dbz[k] + tc.dbz[k2] >= 0f) {
            val x1 = tc.dbx[k]
            val y1 = tc.dby[k]
            val x2 = tc.dbx[k2]
            val y2 = tc.dby[k2]
            drawLine(
                color = TwGoldPale.copy(alpha = 0.85f),
                start = Offset(x1, y1), end = Offset(x2, y2),
                strokeWidth = 1.2f * u
            )
            for (r in 1..3) {
                val f = r * 0.25f
                drawCircle(TwBronzeDeep.copy(alpha = 0.70f), 0.62f * u, Offset(x1 + (x2 - x1) * f, y1 + (y2 - y1) * f + 0.9f * u))
                drawCircle(TwGoldHi.copy(alpha = 0.90f), 0.38f * u, Offset(x1 + (x2 - x1) * f, y1 + (y2 - y1) * f + 0.7f * u))
            }
            val gd = tc.glint((x1 + x2) * 0.5f, (y1 + y2) * 0.5f)
            if (gd > 0.04f) {
                drawLine(Color.White.copy(alpha = (0.95f * gd).coerceIn(0f, 1f)), Offset(x1, y1), Offset(x2, y2), strokeWidth = 1.9f * u, cap = StrokeCap.Round)
            }
        }
    }
    // кронштейны-подкосы под углами настила с болтами
    for (k in 0..3) {
        if (tc.dbz[k] < -0.25f) continue
        val bx = tc.dbx[k]
        val by = tc.dby[k] + th
        val ex = bx + (tc.tx - bx) * 0.20f
        val ey = by + 8f * u
        drawLine(TwBronzeDeep, Offset(bx, by), Offset(ex, ey), strokeWidth = 2.3f * u, cap = StrokeCap.Round)
        drawLine(TwBronze, Offset(bx - 0.3f * u, by), Offset(ex - 0.3f * u, ey), strokeWidth = 1.1f * u, cap = StrokeCap.Round)
        drawCircle(TwBronzeDeep, 1.8f * u, Offset(bx, by + 0.3f * u))
        drawCircle(TwGoldHi, 1.1f * u, Offset(bx, by))
        drawCircle(Color.White.copy(alpha = 0.80f), 0.40f * u, Offset(bx - 0.3f * u, by - 0.3f * u))
        drawCircle(TwBronzeDeep, 1.2f * u, Offset(ex, ey))
        drawCircle(TwGold, 0.7f * u, Offset(ex, ey))
    }
}

/**
 * Параллелепипед в проекции вышки. [cx], [cz] — центр основания в плане (px), [ang] — поворот вокруг
 * вертикали (локальная ось +Z смотрит наружу), [hw] — полуширина вдоль касательной, [hd] — полутолщина,
 * [baseY] — y низа на оси, [height] — высота вверх. Рисуются только обращённые к зрителю грани и верх.
 * При [relief] на внешней грани — вставная панель с рёбрами и светодиодом [led] (антенна LTE/5G).
 */
private fun DrawScope.drawPrism(
    tc: TowerCache,
    cx: Float,
    cz: Float,
    ang: Float,
    hw: Float,
    hd: Float,
    baseY: Float,
    height: Float,
    top: Color,
    dark: Color,
    light: Color,
    relief: Boolean = false,
    led: Color = Color.Transparent,
    ledA: Float = 0f
) {
    val u = tc.u
    val ca = cos(ang)
    val sa = sin(ang)
    for (j in 0..3) {
        val lx = if (j == 0 || j == 3) -hw else hw
        val lz = if (j <= 1) -hd else hd
        val x = cx + lx * ca + lz * sa
        val z = cz - lx * sa + lz * ca
        tc.cbx[j] = tc.tx + x * (1f + tc.pk * z)
        tc.cby[j] = baseY + z * TW_TILT
    }
    for (j in 0..3) {
        val j2 = (j + 1) and 3
        val nlx = when (j) {
            1 -> 1f
            3 -> -1f
            else -> 0f
        }
        val nlz = when (j) {
            0 -> -1f
            2 -> 1f
            else -> 0f
        }
        val nx = nlx * ca + nlz * sa
        val nz = -nlx * sa + nlz * ca
        if (nz <= 0.02f) continue
        val lit = (0.55f + 0.45f * (-0.7f * nx + 0.55f * nz)).coerceIn(0f, 1f)
        val x0 = tc.cbx[j]
        val y0 = tc.cby[j]
        val x1 = tc.cbx[j2]
        val y1 = tc.cby[j2]
        val q = tc.quad
        q.reset()
        q.moveTo(x0, y0)
        q.lineTo(x1, y1)
        q.lineTo(x1, y1 - height)
        q.lineTo(x0, y0 - height)
        q.close()
        drawPath(q, lerp(dark, light, lit))
        if (relief && j == 2) {
            val ua = 0.14f
            val ub = 0.86f
            val va = 0.07f
            val vb = 0.93f
            val s = tc.quad2
            s.reset()
            s.moveTo(x0 + (x1 - x0) * ua, y0 + (y1 - y0) * ua - height * va)
            s.lineTo(x0 + (x1 - x0) * ub, y0 + (y1 - y0) * ub - height * va)
            s.lineTo(x0 + (x1 - x0) * ub, y0 + (y1 - y0) * ub - height * vb)
            s.lineTo(x0 + (x1 - x0) * ua, y0 + (y1 - y0) * ua - height * vb)
            s.close()
            drawPath(s, lerp(dark, light, (lit + 0.22f).coerceAtMost(1f)))
            drawPath(s, Color.White.copy(alpha = 0.35f), style = tc.hair)
            // рёбра жёсткости
            for (g in 1..3) {
                val v = va + (vb - va) * g * 0.22f
                drawLine(
                    color = dark.copy(alpha = 0.55f),
                    start = Offset(x0 + (x1 - x0) * ua, y0 + (y1 - y0) * ua - height * v),
                    end = Offset(x0 + (x1 - x0) * ub, y0 + (y1 - y0) * ub - height * v),
                    strokeWidth = 0.9f * u
                )
            }
            // индикатор диапазона
            if (ledA > 0.01f) {
                val lxa = x0 + (x1 - x0) * 0.40f
                val lya = y0 + (y1 - y0) * 0.40f - height * 0.84f
                val lxb = x0 + (x1 - x0) * 0.60f
                val lyb = y0 + (y1 - y0) * 0.60f - height * 0.84f
                drawCircle(led.copy(alpha = 0.35f * ledA), 3.2f * u, Offset((lxa + lxb) * 0.5f, (lya + lyb) * 0.5f))
                drawLine(
                    color = led.copy(alpha = ledA), start = Offset(lxa, lya), end = Offset(lxb, lyb),
                    strokeWidth = 1.8f * u, cap = StrokeCap.Round
                )
            }
        }
    }
    val t = tc.quad
    t.reset()
    t.moveTo(tc.cbx[0], tc.cby[0] - height)
    t.lineTo(tc.cbx[1], tc.cby[1] - height)
    t.lineTo(tc.cbx[2], tc.cby[2] - height)
    t.lineTo(tc.cbx[3], tc.cby[3] - height)
    t.close()
    drawPath(t, top)
    drawPath(t, Color.White.copy(alpha = 0.25f), style = tc.hair)
}

/**
 * Вся вышка: вращение с закруткой при передаче, постамент, ферма, площадки, антенны, индикаторы и маяк.
 * [send] — вспышка в момент отправки, [rf] — вспышка при приходе ответа телефона.
 */
private fun DrawScope.drawTower(
    tc: TowerCache, gc: SceneCache, fx: TowerFx, ms: Float, blink: Float, color: Color,
    send: Float, rf: Float, q: Float, flowT: Float
) {
    val u = tc.u
    val pi = TW_PI
    val tx = tc.tx
    val ground = tc.ground
    val topY = tc.topY

    // разгон, два оборота, мягкая остановка; в конце цикла угол равен 4π — петля без рывка
    val spinP = smooth01(ms / SOTA_PERIOD_MS)
    val base = spinP * 4f * pi
    val twist = sin(spinP * pi) * 1.1f
    updateTowerNodes(tc, base, twist)
    for (k in 0..3) {
        val an = base + (k + 1) * (pi / 2f) + twist * 0.5f
        tc.fl[k] = (0.5f + 0.5f * (-0.7f * sin(an) + 0.55f * cos(an))).coerceIn(0.05f, 1f)
    }
    val headAng = base + twist

    // ---- v7: огни по сигналу (слабый — тусклее и вспышки короче, хороший — ярче и ровнее), ночь и «моргание» ----
    tc.lk = (0.38f + 0.62f * q) * (1f + 0.45f * tc.night) * tc.fFlick
    tc.steady = smooth01((q - 0.55f) / 0.45f) * 0.65f
    tc.ledDecay = 5f + 9f * (1f - q)
    // ---- v7: бегущий блик (два прохода за цикл, потом пауза) ----
    val gLo = -tc.bw * 1.5f * G_DX - tc.gW * 2f
    val gHi = (ground + tc.pedH - tc.spireTop) * G_DY + tc.bw * 1.5f * G_DX + tc.gW * 2f
    tc.gPos = gLo + (gHi - gLo) * ((ms / 3000f) % 1f / 0.78f).coerceIn(0f, 1f)
    // ---- v7: наведение секторов на телефон: обслуживающий сектор разворачивается к телефону ----
    tc.sW = steerEnv(ms)
    tc.sS = if (ms < 3400f) headAng else headAng - 4f * pi
    tc.sLock = pi / 3f - tc.sServing * (2f * pi / tc.sN)
    // ---- v7: какой барабан РРЛ смотрит на телефон (он вспыхивает при ответе) ----
    var flashM = 0
    var bestS = -2f
    for (m in 0..5) {
        val sm = sin(headAng + m * (pi / 3f) + dishScan(m, ms))
        if (sm > bestS) {
            bestS = sm
            flashM = m
        }
    }
    val scanA = ms / SOTA_PERIOD_MS * 4f * pi
    val pulse = abs(sin(blink * pi))

    // ---- земля: тёплое свечение и мягкая тень постамента ----
    val gw = size.width * 0.2f
    drawOval(
        tc.towerGlow,
        topLeft = Offset(tx - gw, ground + tc.pedH - size.height * 0.04f),
        size = Size(gw * 2f, size.height * 0.10f)
    )
    scale(scaleX = 1f, scaleY = 0.30f, pivot = tc.shadowCenter) {
        drawCircle(tc.pedShadow, tc.shadowR, tc.shadowCenter)
    }
    scale(scaleX = 1f, scaleY = 0.30f, pivot = gc.shelterShadowC) {
        drawCircle(gc.shelterShadow, gc.shelterShadowR, gc.shelterShadowC)
    }
    // v7: длинная тень вышки, отражения маяка и барабанов в «стеклянном» полу, дальняя дымка у основания
    drawFloorFx(tc, fx, ms, headAng, (0.45f + 0.25f * pulse + 0.5f * send + 0.5f * rf) * tc.fFlick, flashM, rf)
    drawBaseHaze(tc, fx, ms, q, false)

    // ---- бетонный постамент: фундаментная плита и тумба, вращаются вместе с вышкой ----
    val footR = tc.pedHalf * 1.10f
    drawPrism(
        tc, 0f, 0f, base, footR, footR, ground + tc.pedH + 2.5f * u, 2.5f * u,
        top = Color(0xFF77746C), dark = Color(0xFF34322E), light = Color(0xFF7C7870)
    )
    drawPrism(
        tc, 0f, 0f, base, tc.pedHalf, tc.pedHalf, ground + tc.pedH, tc.pedH,
        top = Color(0xFF9A968D), dark = Color(0xFF3D3B37), light = Color(0xFF8A867D)
    )

    // ---- контейнер базовой станции и кабель-мост, входящий в основание вышки ----
    drawShelter(gc, tc, blink)
    drawBaseHaze(tc, fx, ms, q, true)

    // ---- задние конусы секторных антенн (за фермой) и задние панели massive MIMO ----
    drawSectorAntennas(tc, blink, send, false, q)
    drawMimo(tc, headAng, blink, tc.mimo, false, send)

    // ---- задняя половина: дальние грани и опоры, затем площадки ----
    for (i in 0 until TW_N - 1) for (k in 0..3) drawFaceSeg(tc, k, i, false, color)
    for (i in 0 until TW_N - 1) for (k in 0..3) drawLegSeg(tc, k, i, false)
    for (d in TW_DECKS) {
        drawDeck(tc, gc, d, base, twist, 0, blink)
        drawDeck(tc, gc, d, base, twist, 1, blink)
    }

    // ---- внутренняя шахта: кабель-рост, лестница, дуги безопасности (три слоя глубины) ----
    updateShaft(tc, base, twist)
    drawShaft(tc)

    // ---- передняя половина: ближние грани и опоры, затем ближние перила ----
    for (i in 0 until TW_N - 1) for (k in 0..3) drawFaceSeg(tc, k, i, true, color)
    for (i in 0 until TW_N - 1) for (k in 0..3) drawLegSeg(tc, k, i, true)
    for (d in TW_DECKS) drawDeck(tc, gc, d, base, twist, 2, blink)

    // ---- передние конусы секторных антенн (перед фермой) и передние панели massive MIMO ----
    drawSectorAntennas(tc, blink, send, true, q)
    drawMimo(tc, headAng, blink, tc.mimo, true, send)

    // ---- цветные микро-диоды на узлах граней ----
    drawMicroLeds(tc, blink)

    // ---- индикаторы ярусов: вспышка бежит от основания к вершине ----
    for (j in 0..5) {
        val idx = (j % 4) * TW_N + (j + 1)
        val z = tc.pz[idx]
        val vis = 0.45f + 0.55f * (0.5f + 0.5f * z)
        val ph = (blink - (5 - j) * 0.12f + 1f) % 1f
        val b = mixF(0.25f + 0.75f * exp(-ph * tc.ledDecay), 0.85f, tc.steady) * vis
        val lx = tc.px[idx]
        val ly = tc.py[idx]
        val ci = TW_LED_MAP[j]
        translate(lx, ly) {
            drawCircle(tc.ledGlow[ci], 4.5f * u, Offset.Zero, alpha = (0.75f * b * tc.lk).coerceIn(0f, 1f))
        }
        drawCircle(tc.ledCols[ci].copy(alpha = ((0.5f + 0.5f * b) * tc.lk.coerceAtMost(1f)).coerceIn(0f, 1f)), 1.15f * u, Offset(lx, ly))
    }

    // ---- оголовок: площадка и массив из шести белых барабанов РРЛ вокруг мачты ----
    val deckTop = topY - 3f * u
    drawPrism(
        tc, 0f, 0f, headAng, tc.tw + 3f * u, tc.tw + 3f * u, topY + 1f * u, 4f * u,
        top = TwGoldHi, dark = TwBronzeDark, light = TwGold
    )
    // дальняя половина колец армиллярной сферы (за барабанами и мачтой)
    drawArmillary(tc, ms, false)
    // m чётные — нижний ярус (крупнее), нечётные — верхний, сдвинут на 60°; дальние рисуются до мачты, ближние после
    for (m in 0..5) {
        val ang = headAng + m * (TW_PI / 3f) + dishScan(m, ms)
        if (cos(ang) < 0f) {
            val fl = if (m == flashM) rf else 0f
            if ((m and 1) == 0) drawDish(tc, ang, deckTop - 10f * u, 13.5f * u, 8.85f * u, 6.3f * u, fl, scanA + m * 1.1f)
            else drawDish(tc, ang, deckTop - 26f * u, 12.5f * u, 7.5f * u, 5.4f * u, fl, scanA + m * 1.1f)
        }
    }
    val beacon = tc.beacon
    val mastBase = Offset(tx, deckTop)
    drawLine(color = TwBronzeDeep, start = mastBase, end = beacon, strokeWidth = 3.4f * u, cap = StrokeCap.Round)
    drawLine(color = TwGold, start = mastBase, end = beacon, strokeWidth = 2.2f * u, cap = StrokeCap.Round)
    drawLine(
        color = TwGoldPale.copy(alpha = 0.6f),
        start = Offset(tx - 0.7f * u, deckTop), end = Offset(tx - 0.7f * u, beacon.y),
        strokeWidth = 0.8f * u
    )
    // бегущий блик по мачте
    for (sg in 0..2) {
        val ya = deckTop + (beacon.y - deckTop) * (sg / 3f)
        val yb = deckTop + (beacon.y - deckTop) * ((sg + 1) / 3f)
        val gm = tc.glint(tx, (ya + yb) * 0.5f)
        if (gm > 0.04f) {
            drawLine(Color.White.copy(alpha = (0.90f * gm).coerceIn(0f, 1f)), Offset(tx, ya), Offset(tx, yb), strokeWidth = 1.5f * u, cap = StrokeCap.Round)
        }
    }
    for (m in 0..5) {
        val ang = headAng + m * (TW_PI / 3f) + dishScan(m, ms)
        if (cos(ang) >= 0f) {
            val fl = if (m == flashM) rf else 0f
            if ((m and 1) == 0) drawDish(tc, ang, deckTop - 10f * u, 13.5f * u, 8.85f * u, 6.3f * u, fl, scanA + m * 1.1f)
            else drawDish(tc, ang, deckTop - 26f * u, 12.5f * u, 7.5f * u, 5.4f * u, fl, scanA + m * 1.1f)
        }
    }

    // ближняя половина колец армиллярной сферы (перед барабанами)
    drawArmillary(tc, ms, true)

    // ---- маяк на шпиле ----
    val spin = base * 1.25f + ms / SOTA_PERIOD_MS * pi
    val beaconPulse = (0.45f + 0.25f * pulse + 0.5f * send + 0.5f * rf) * (0.55f + 0.45f * tc.lk.coerceAtMost(1.4f)) * tc.fFlick
    // тонкий стальной шпиль громоотвода над маяком
    val tip = Offset(tx, beacon.y - 14f * u)
    drawLine(Color(0xFF2B323B), Offset(tx, beacon.y - 2f * u), tip, strokeWidth = 1.8f * u, cap = StrokeCap.Round)
    drawLine(Color(0xFFC5D0DC), Offset(tx, beacon.y - 2f * u), tip, strokeWidth = 0.9f * u, cap = StrokeCap.Round)
    for (m in 1..2) {
        val yy = beacon.y - (2f + 4.5f * m) * u
        drawLine(
            Color(0xFF8795A4), Offset(tx - 2.2f * u, yy), Offset(tx + 2.2f * u, yy),
            strokeWidth = 1.0f * u, cap = StrokeCap.Round
        )
    }
    translate(tip.x, tip.y) {
        drawCircle(gc.tipGlow, 6f * u, Offset.Zero, alpha = (0.35f + 0.40f * pulse + 0.5f * send).coerceIn(0f, 1f))
    }
    drawCircle(Color.White.copy(alpha = 0.9f), 1.0f * u, tip)
    rotate(spin * 180f / pi, pivot = beacon) {
        drawArc(
            TwBeaconBlue.copy(alpha = 0.55f), -35f, 70f, false,
            Offset(beacon.x - 17f * u, beacon.y - 17f * u), Size(34f * u, 34f * u), style = tc.arcWide
        )
    }
    rotate(-spin * 180f / pi * 1.6f, pivot = beacon) {
        drawArc(
            SotaGlass.copy(alpha = 0.40f), 145f, 50f, false,
            Offset(beacon.x - 11f * u, beacon.y - 11f * u), Size(22f * u, 22f * u), style = tc.arcThin
        )
    }
    translate(beacon.x, beacon.y) {
        val sc = (14f + 14f * send) / 28f
        scale(sc, Offset.Zero) {
            drawCircle(tc.beaconGlow, 28f * u, Offset.Zero, alpha = beaconPulse.coerceIn(0f, 1f))
        }
        val fl = ((0.35f + 0.25f * pulse + 0.5f * send + 0.5f * rf) * tc.fFlick).coerceIn(0f, 1f)
        drawLine(
            color = Color.White.copy(alpha = 0.6f * fl), start = Offset(-13f * u, 0f), end = Offset(13f * u, 0f),
            strokeWidth = 1.1f * u, cap = StrokeCap.Round
        )
        drawLine(
            color = Color.White.copy(alpha = 0.6f * fl), start = Offset(0f, -13f * u), end = Offset(0f, 13f * u),
            strokeWidth = 1.1f * u, cap = StrokeCap.Round
        )
        drawCircle(tc.beaconCore, 4.2f * u, Offset.Zero)
    }
    // v9: искры и разряды всегда; при хорошем сигнале огни Эльма, при слабом большие молнии
    drawSparks(tc, flowT, q)
}

/** Мелкие цветные диоды (красные, зелёные, золотые) на узлах ближних граней: мерцают со сдвигом фаз. */
private fun DrawScope.drawMicroLeds(tc: TowerCache, blink: Float) {
    val u = tc.u
    for (k in 0..3) {
        for (i in 1 until TW_N - 1) {
            val idx = k * TW_N + i
            val z = tc.pz[idx]
            if (z < -0.15f) continue
            val vis = (0.35f + 0.65f * (0.5f + 0.5f * z)).coerceIn(0f, 1f)
            val b = mixF(0.35f + 0.65f * abs(sin((blink + (k * 7 + i) * 0.173f) * TW_PI)), 0.80f, tc.steady)
            val col = when ((k * 3 + i) % 3) {
                0 -> TwRed
                1 -> TwGreen
                else -> TwLedGold
            }
            val x = tc.px[idx]
            val y = tc.py[idx]
            drawCircle(col.copy(alpha = (0.22f * b * vis * tc.lk).coerceIn(0f, 1f)), 1.7f * u, Offset(x, y))
            drawCircle(col.copy(alpha = ((0.55f + 0.45f * b) * vis * tc.lk.coerceAtMost(1f)).coerceIn(0f, 1f)), 0.6f * u, Offset(x, y))
        }
    }
}

// ============================================================================
//  Секторные антенны с конусами покрытия и армиллярная сфера на оголовке
// ============================================================================

private val CONE_COL = arrayOf(Color(0xFF2FE8F0), Color(0xFF3F86FF), Color(0xFFFF5CC8))
private const val CONE_SPREAD = 0.30f               // полуугол конуса, рад

private const val AR_SEG = 40                       // сегментов в кольце
private val AR_COS = FloatArray(AR_SEG + 1) { cos(it * 2f * TW_PI / AR_SEG) }
private val AR_SIN = FloatArray(AR_SEG + 1) { sin(it * 2f * TW_PI / AR_SEG) }
private val AR_R = floatArrayOf(26f, 31f, 36f)      // радиусы колец, dp
private val AR_TILT = floatArrayOf(1.22f, 0.62f, 0.21f)   // наклон плоскости колец
private val AR_SPIN = floatArrayOf(3f, -2f, 4f)     // обороты оси за цикл (целые: без шва)
private val AR_BEAD = floatArrayOf(5f, -4f, 3f)     // обороты «бусины» за цикл
private val AR_COL = arrayOf(Color(0xFF4FE8F5), Color(0xFFFFC857), Color(0xFFFF5CC8))

/**
 * Три панельные антенны по 120° под оголовком и от каждой — полупрозрачный конус покрытия, расходящийся вниз и
 * наружу; по конусу к основанию бегут волны. Антенны вращаются вместе с вышкой. [front] — только ближняя половина
 * (после фермы), иначе дальняя (до фермы).
 */
private fun DrawScope.drawSectorAntennas(tc: TowerCache, blink: Float, send: Float, front: Boolean, q: Float) {
    val u = tc.u
    val span = tc.ground - tc.topY
    val pulse = 0.5f + 0.5f * sin(blink * 2f * TW_PI)
    val rp = tc.tw * TW_SQRT2 + 3f * u
    val n = tc.sN
    // реальный сигнал ведёт конусы: слабый — короче, уже и тусклее; хороший — длиннее, шире и с мятным свечением
    val qs = 0.62f + 0.38f * q
    val spread = CONE_SPREAD * (0.70f + 0.30f * q) * (if (n > 3) 0.62f else 1f)
    val rf = (tc.tw * 1.4f + tc.bw * 1.7f) * qs
    val mr = rf * 1.14f
    val side = if (front) 1f else 0.62f
    val nk = (1f + 0.25f * tc.night) * tc.fFlick
    for (k in 0 until n) {
        // азимут сектора: вращается с вышкой, а при наведении обслуживающий сектор смотрит на телефон
        val ang = antAng(tc, k)
        val c = cos(ang)
        if ((c >= 0f) != front) continue
        val sv = if (k == tc.sServing) 1f else 0.74f
        val sn = sin(ang)
        val px = tc.tx + rp * sn * (1f + tc.pk * rp * c)
        val py = tc.topY + 8f * u + rp * c * TW_TILT
        val ay = py + 3f * u
        val yFar = py + span * 0.27f * qs
        val aL = ang - spread
        val aR = ang + spread
        val lx = tc.tx + rf * sin(aL) * (1f + tc.pk * rf * cos(aL))
        val ly = yFar + rf * cos(aL) * TW_TILT
        val rx = tc.tx + rf * sin(aR) * (1f + tc.pk * rf * cos(aR))
        val ry = yFar + rf * cos(aR) * TW_TILT
        val mx = tc.tx + mr * sn * (1f + tc.pk * mr * c)
        val my = yFar + mr * c * TW_TILT
        val path = tc.cone
        path.reset()
        path.moveTo(0f, 0f)
        path.lineTo(lx - px, ly - ay)
        // квадратичная кривая основания конуса через кубическую (Path.quadTo в этой версии Compose нет)
        val q0x = lx - px
        val q0y = ly - ay
        val q1x = mx - px
        val q1y = my - ay
        val q2x = rx - px
        val q2y = ry - ay
        path.cubicTo(
            q0x + (q1x - q0x) * 0.6667f, q0y + (q1y - q0y) * 0.6667f,
            q2x + (q1x - q2x) * 0.6667f, q2y + (q1y - q2y) * 0.6667f,
            q2x, q2y
        )
        path.close()
        val a = ((0.42f + 0.30f * pulse + 0.35f * send) * (0.60f + 0.40f * q) * side * sv * nk).coerceIn(0f, 1f)
        val mintA = (((q - 0.55f) / 0.45f).coerceIn(0f, 1f) * (0.50f + 0.30f * pulse + 0.25f * send) * side * sv * nk).coerceIn(0f, 1f)
        translate(px, ay) {
            drawPath(path, tc.coneBrush[k % 3], alpha = a)
            if (mintA > 0.01f) drawPath(path, tc.coneMint, alpha = mintA)
        }
        // волны бегут от антенны к краю конуса
        for (j in 0..2) {
            val f = (blink + j / 3f) % 1f
            drawLine(
                CONE_COL[k % 3].copy(alpha = ((1f - f) * 0.75f * side * sv * tc.fFlick).coerceIn(0f, 1f)),
                Offset(px + (lx - px) * f, ay + (ly - ay) * f),
                Offset(px + (rx - px) * f, ay + (ry - ay) * f),
                strokeWidth = 1.2f * u, cap = StrokeCap.Round
            )
        }
        // сама панельная антенна: корпус, кант и цветной индикатор сектора
        val pw = 1.4f * u + 3.6f * u * abs(c)
        val ph = 15f * u
        drawRoundRect(
            Color(0xFF2B323B).copy(alpha = side), Offset(px - pw / 2f - 0.5f * u, py - ph / 2f - 0.5f * u),
            Size(pw + 1f * u, ph + 1f * u), CornerRadius(1.2f * u)
        )
        drawRoundRect(
            Color(0xFFD3DAE3).copy(alpha = side), Offset(px - pw / 2f, py - ph / 2f), Size(pw, ph), CornerRadius(1f * u)
        )
        val gl = tc.glint(px, py)
        if (gl > 0.04f) {
            drawRoundRect(
                Color.White.copy(alpha = (0.65f * gl * side).coerceIn(0f, 1f)), Offset(px - pw / 2f, py - ph / 2f),
                Size(pw, ph), CornerRadius(1f * u)
            )
        }
        drawLine(
            CONE_COL[k % 3].copy(alpha = ((0.6f + 0.4f * pulse) * side * (if (k == tc.sServing) 1f else 0.7f) * tc.fFlick).coerceIn(0f, 1f)),
            Offset(px - pw / 2f, py - ph / 2f + 1.2f * u), Offset(px + pw / 2f, py - ph / 2f + 1.2f * u),
            strokeWidth = 1.1f * u, cap = StrokeCap.Round
        )
    }
}

/**
 * Армиллярная сфера вокруг оголовка: три тонких проволочных обруча под разными углами, каждый вращается вокруг
 * своей оси (с лёгким покачиванием наклона), по обручам бегут светящиеся «бусины» с затухающим хвостом.
 * Обороты целые за цикл 6 с — без шва. [front] — только ближняя половина, иначе дальняя.
 */
private fun DrawScope.drawArmillary(tc: TowerCache, ms: Float, front: Boolean) {
    val u = tc.u
    val cyc = ms / SOTA_PERIOD_MS * (2f * TW_PI)
    val rn = 1f + 0.6f * tc.night      // ночью кольца дымки ярче
    val cy = tc.topY - 21f * u
    val n1 = AR_SEG + 1
    for (r in 0..2) {
        val rad = AR_R[r] * u
        val tilt = AR_TILT[r] + 0.12f * sin(cyc * (1 + r) + r)
        val yaw = cyc * AR_SPIN[r] + r * 1.7f
        val ct = cos(tilt)
        val st = sin(tilt)
        val cp = cos(yaw)
        val sp = sin(yaw)
        val col = AR_COL[r]
        for (i in 0..AR_SEG) {
            val bx = rad * AR_COS[i]
            val bz = rad * AR_SIN[i]
            val y1 = -bz * st
            val z1 = bz * ct
            val z2 = -bx * sp + z1 * cp
            val x2 = bx * cp + z1 * sp
            tc.arX[r * n1 + i] = tc.tx + x2 * (1f + tc.pk * z2)
            tc.arY[r * n1 + i] = cy + y1 + z2 * TW_TILT
            tc.arZ[r * n1 + i] = z2
        }
        for (i in 0 until AR_SEG) {
            val a = r * n1 + i
            val z = (tc.arZ[a] + tc.arZ[a + 1]) * 0.5f
            if ((z >= 0f) != front) continue
            val k = if (front) 0.55f + 0.45f * (z / rad).coerceIn(0f, 1f) else 0.32f
            val p1 = Offset(tc.arX[a], tc.arY[a])
            val p2 = Offset(tc.arX[a + 1], tc.arY[a + 1])
            if (front) drawLine(col.copy(alpha = (0.16f * k * rn).coerceIn(0f, 1f)), p1, p2, strokeWidth = (3.4f + 1.2f * tc.night) * u, cap = StrokeCap.Round)
            drawLine(col.copy(alpha = (0.9f * k * rn).coerceIn(0f, 1f)), p1, p2, strokeWidth = 1.1f * u, cap = StrokeCap.Round)
        }
        // бусина с хвостом
        for (j in 0..2) {
            val th = cyc * AR_BEAD[r] + r * 2f - j * 0.13f * (if (AR_BEAD[r] < 0f) -1f else 1f)
            val bx = rad * cos(th)
            val bz = rad * sin(th)
            val y1 = -bz * st
            val z1 = bz * ct
            val z2 = -bx * sp + z1 * cp
            if ((z2 >= 0f) != front) continue
            val x2 = bx * cp + z1 * sp
            val o = Offset(tc.tx + x2 * (1f + tc.pk * z2), cy + y1 + z2 * TW_TILT)
            val f = 1f - j * 0.32f
            drawCircle(col.copy(alpha = (0.28f * f * rn).coerceIn(0f, 1f)), 4.6f * u * f, o)
            drawCircle(Color.White.copy(alpha = 0.95f * f), 1.5f * u * f, o)
        }
    }
}

// ============================================================================
//  Живая синхронизация с реальным уровнем сигнала (dBm)
// ============================================================================

private val WaveWeakGlow = Color(0xFF12C4D6)   // слабый сигнал: бирюзовое свечение
private val WaveWeakCore = Color(0xFFFFB84D)   // слабый сигнал: янтарное ядро
private val WaveGoodGlow = Color(0xFF00E8A8)   // хороший сигнал: изумрудно-бирюзовое свечение
private val WaveGoodCore = Color(0xFF9CFFE4)   // хороший сигнал: светлая мята

/**
 * Качество сигнала 0..1 по реальному dBm: ≥ -85 dBm — 1 (яркие плотные волны), -100 dBm — 0.25,
 * ≤ -105 dBm — 0 (редкие бирюзово-янтарные волны). Пока данные не прочитаны — нейтральное значение.
 */
private fun signalQuality(dbm: Int?, level: Int, known: Boolean): Float = when {
    dbm != null -> ((dbm + 105f) / 20f).coerceIn(0f, 1f)
    !known -> 0.75f
    else -> (level / 4f).coerceIn(0f, 1f)
}

/** Число горящих делений шкалы над телефоном: > -75 → 4, > -85 → 3, > -105 → 2, иначе 1. */
private fun signalBars(dbm: Int?, level: Int, known: Boolean): Int = when {
    dbm != null -> when {
        dbm > -75 -> 4
        dbm > -85 -> 3
        dbm > -105 -> 2
        else -> 1
    }
    !known -> 3
    else -> level.coerceIn(0, 4)
}

// ============================================================================
//  Внутренняя шахта вышки: кабель-рост, лестница и дуги безопасности (средний слой глубины)
// ============================================================================

private const val SH_CH = 5                       // каналы: 0/1 — рейки лестницы, 2/3/4 — фидеры
private const val TW_RUBY_DECK = 3                // средний балкон с парными заградительными огнями

/** Локальные координаты каналов шахты в долях полуширины грани: lx — вдоль плоскости лестницы, lz — вглубь. */
private val SH_LX = floatArrayOf(-0.22f, 0.22f, -0.17f, 0f, 0.17f)
private val SH_LZ = floatArrayOf(0f, 0f, -0.36f, -0.36f, -0.36f)

/** Полуокружность дуги безопасности: cos и sin пяти опорных точек. */
private val HOOP_C = floatArrayOf(1f, 0.7071f, 0f, -0.7071f, -1f)
private val HOOP_S = floatArrayOf(0f, 0.7071f, 1f, 0.7071f, 0f)

private val ShaftSteel = Color(0xFFAAB6C4)
private val ShaftRung = Color(0xFF8795A4)
private val ShaftCable = Color(0xFF0B0805)
private val ShaftCableHi = Color(0xFF7C8794)

private val RubyLamp = Color(0xFFFF2D55)

private val DishWhite = Color(0xFFEFF4F9)
private val DishShell = Color(0xFF98A3B0)
private val DishBowl = Color(0xFF6C7683)
private val DishBowlHi = Color(0xFFB5C0CC)

/** Пересчёт проекций каналов шахты (поворачиваются вместе с вышкой и закруткой). */
private fun updateShaft(tc: TowerCache, base: Float, twist: Float) {
    val span = tc.ground - tc.topY
    for (i in 0 until TW_N) {
        val y = tc.ys[i]
        val f = (y - tc.topY) / span
        val hf = tc.tw + (tc.bw - tc.tw) * f
        tc.hfA[i] = hf
        val a = base + twist * (1f - f)
        val ca = cos(a)
        val sa = sin(a)
        tc.caA[i] = ca
        tc.saA[i] = sa
        for (c in 0 until SH_CH) {
            val lx = SH_LX[c] * hf
            val lz = SH_LZ[c] * hf
            val x = lx * ca + lz * sa
            val z = -lx * sa + lz * ca
            val idx = c * TW_N + i
            tc.shX[idx] = tc.tx + x * (1f + tc.pk * z)
            tc.shY[idx] = y + z * TW_TILT
            tc.shZ[idx] = z / hf
        }
    }
}

/** Толстый кабель-рост: тёмная подложка пучка, три фидера, блик и хомуты на каждом пролёте. */
private fun DrawScope.drawShaftCables(tc: TowerCache) {
    val u = tc.u
    val cl = 2 * TW_N
    val cc = 3 * TW_N
    val cr = 4 * TW_N
    for (i in 0 until TW_N - 1) {
        val hf = (tc.hfA[i] + tc.hfA[i + 1]) * 0.5f
        val zn = (tc.shZ[cc + i] + tc.shZ[cc + i + 1]) * 0.5f
        val vis = (0.65f + 0.9f * zn).coerceIn(0.35f, 1f)
        drawLine(
            color = TwCable.copy(alpha = 0.55f * vis),
            start = Offset(tc.shX[cc + i], tc.shY[cc + i]),
            end = Offset(tc.shX[cc + i + 1], tc.shY[cc + i + 1]),
            strokeWidth = 0.34f * hf + 1.6f * u, cap = StrokeCap.Round
        )
        for (c in 2..4) {
            val o = c * TW_N + i
            drawLine(
                color = ShaftCable.copy(alpha = 0.95f * vis),
                start = Offset(tc.shX[o], tc.shY[o]), end = Offset(tc.shX[o + 1], tc.shY[o + 1]),
                strokeWidth = (if (c == 3) 1.9f else 1.5f) * u, cap = StrokeCap.Round
            )
        }
        drawLine(
            color = ShaftCableHi.copy(alpha = 0.35f * vis),
            start = Offset(tc.shX[cc + i] - 0.5f * u, tc.shY[cc + i]),
            end = Offset(tc.shX[cc + i + 1] - 0.5f * u, tc.shY[cc + i + 1]),
            strokeWidth = 0.6f * u
        )
        // хомут пучка в середине пролёта
        drawLine(
            color = TwBronze.copy(alpha = 0.85f * vis),
            start = Offset((tc.shX[cl + i] + tc.shX[cl + i + 1]) * 0.5f, (tc.shY[cl + i] + tc.shY[cl + i + 1]) * 0.5f),
            end = Offset((tc.shX[cr + i] + tc.shX[cr + i + 1]) * 0.5f, (tc.shY[cr + i] + tc.shY[cr + i + 1]) * 0.5f),
            strokeWidth = 1.3f * u, cap = StrokeCap.Round
        )
    }
    // световые импульсы бегут вверх по фидерам к антеннам
    drawShaftPulses(tc)
}

/** Вертикальная лестница: две рейки и перекладины (по три на пролёт). */
private fun DrawScope.drawShaftLadder(tc: TowerCache) {
    val u = tc.u
    for (i in 0 until TW_N - 1) {
        val zn = (tc.shZ[i] + tc.shZ[TW_N + i]) * 0.5f
        val vis = (0.75f + 0.9f * zn).coerceIn(0.45f, 1f)
        val lx0 = tc.shX[i]
        val ly0 = tc.shY[i]
        val lx1 = tc.shX[i + 1]
        val ly1 = tc.shY[i + 1]
        val rx0 = tc.shX[TW_N + i]
        val ry0 = tc.shY[TW_N + i]
        val rx1 = tc.shX[TW_N + i + 1]
        val ry1 = tc.shY[TW_N + i + 1]
        drawLine(ShaftSteel.copy(alpha = vis), Offset(lx0, ly0), Offset(lx1, ly1), strokeWidth = 1.15f * u, cap = StrokeCap.Round)
        drawLine(ShaftSteel.copy(alpha = vis), Offset(rx0, ry0), Offset(rx1, ry1), strokeWidth = 1.15f * u, cap = StrokeCap.Round)
        for (r in 0..2) {
            val s = r / 3f
            drawLine(
                ShaftRung.copy(alpha = 0.85f * vis),
                Offset(lx0 + (lx1 - lx0) * s, ly0 + (ly1 - ly0) * s),
                Offset(rx0 + (rx1 - rx0) * s, ry0 + (ry1 - ry0) * s),
                strokeWidth = 0.85f * u
            )
        }
    }
}

/** Защитные дуги вокруг лестницы: полуокружность на каждом пролёте, повёрнутая вместе с вышкой. */
private fun DrawScope.drawShaftHoops(tc: TowerCache) {
    val u = tc.u
    for (i in 1 until TW_N - 1) {
        val ymid = (tc.ys[i] + tc.ys[i + 1]) * 0.5f
        val hf = (tc.hfA[i] + tc.hfA[i + 1]) * 0.5f
        val ca = (tc.caA[i] + tc.caA[i + 1]) * 0.5f
        val sa = (tc.saA[i] + tc.saA[i + 1]) * 0.5f
        val rh = hf * 0.32f
        var prevX = 0f
        var prevY = 0f
        for (k in 0..4) {
            val lx = rh * HOOP_C[k]
            val lz = rh * HOOP_S[k]
            val x = lx * ca + lz * sa
            val z = -lx * sa + lz * ca
            val px = tc.tx + x * (1f + tc.pk * z)
            val py = ymid + z * TW_TILT
            if (k > 0) {
                val zn = z / rh
                drawLine(
                    color = TwGold.copy(alpha = (0.55f + 0.35f * zn).coerceIn(0.25f, 0.95f)),
                    start = Offset(prevX, prevY), end = Offset(px, py),
                    strokeWidth = 1.0f * u, cap = StrokeCap.Round
                )
            }
            prevX = px
            prevY = py
        }
    }
}

/** Шахта целиком: слои рисуются от дальнего к ближнему в зависимости от поворота вышки. */
private fun DrawScope.drawShaft(tc: TowerCache) {
    if (tc.caA[4] >= 0f) {
        drawShaftCables(tc)
        drawShaftLadder(tc)
        drawShaftHoops(tc)
    } else {
        drawShaftHoops(tc)
        drawShaftLadder(tc)
        drawShaftCables(tc)
    }
}

// ============================================================================
//  Радиорелейный «барабан» (РРЛ): белый радом, цилиндрический кожух и металлическая задняя чаша
// ============================================================================

/**
 * Лицевая сторона барабана: белый защитный кожух (радом). [sc] — сжатие эллипса от поворота. [scan] — угол
 * радарной развёртки на лице (барабан «сканирует»), [flash] — вспышка при ответе телефона.
 */
private fun DrawScope.drawDishFace(tc: TowerCache, cx: Float, cy: Float, r: Float, sc: Float, flash: Float, scan: Float) {
    val c = Offset(cx, cy)
    scale(scaleX = sc, scaleY = 1f, pivot = c) {
        drawCircle(DishWhite, r, c)
        drawCircle(Color(0xFF9AA6B3), r, c, style = tc.hair)
        drawCircle(Color(0xFFD8E1EA), r * 0.62f, c, style = tc.hair)
        drawCircle(Color(0xFF8795A4), r * 0.16f, c)
        drawArc(
            Color.White.copy(alpha = 0.75f), 200f, 70f, false,
            Offset(cx - r * 0.8f, cy - r * 0.8f), Size(r * 1.6f, r * 1.6f), style = tc.hair
        )
        // радарная развёртка: тонкий голубой луч по лицу
        drawLine(
            Color(0xFF3FA9E8).copy(alpha = 0.60f), c,
            Offset(cx + r * 0.78f * cos(scan), cy + r * 0.78f * sin(scan)), strokeWidth = 0.8f * tc.u, cap = StrokeCap.Round
        )
        if (flash > 0.01f) {
            drawCircle(DishFlash.copy(alpha = (0.50f * flash).coerceIn(0f, 1f)), r * 1.12f, c)
            drawCircle(Color.White.copy(alpha = (0.85f * flash).coerceIn(0f, 1f)), r * (0.30f + 0.55f * (1f - flash)), c, style = tc.hair)
        }
    }
}

/** Тыльная сторона барабана: металлическая чаша со ступицей и рёбрами жёсткости. */
private fun DrawScope.drawDishBack(tc: TowerCache, cx: Float, cy: Float, r: Float, sc: Float, flash: Float) {
    val u = tc.u
    val c = Offset(cx, cy)
    scale(scaleX = sc, scaleY = 1f, pivot = c) {
        drawCircle(DishBowl, r, c)
        drawCircle(DishBowlHi.copy(alpha = 0.7f), r, c, style = tc.hair)
        drawCircle(Color(0xFF3C444E), r * 0.55f, c, style = tc.hair)
        for (k in 0..2) {
            val a = k * TW_2PI_3 + 0.5f
            drawLine(
                Color(0xFF3C444E), c,
                Offset(cx + r * 0.95f * cos(a), cy + r * 0.95f * sin(a)),
                strokeWidth = 0.9f * u
            )
        }
        drawCircle(DishBowlHi, r * 0.20f, c)
        if (flash > 0.01f) {
            drawCircle(DishFlash.copy(alpha = (0.35f * flash).coerceIn(0f, 1f)), r * 1.08f, c)
        }
    }
}

/**
 * Объёмный барабан на мачте: [ang] — азимут оси антенны (в плане), [y] — высота крепления, [arm] — вынос
 * лицевой стороны от оси, [r] — радиус, [depth] — глубина барабана. Ближний торец рисуется последним.
 * [flash] — вспышка при ответе телефона, [scan] — угол радарной развёртки.
 */
private fun DrawScope.drawDish(tc: TowerCache, ang: Float, y: Float, arm: Float, r: Float, depth: Float, flash: Float, scan: Float) {
    val u = tc.u
    val sa = sin(ang)
    val ca = cos(ang)
    val fz = arm * ca
    val bz = (arm - depth) * ca
    val fx = tc.tx + arm * sa * (1f + tc.pk * fz)
    val fy = y + fz * TW_TILT
    val bx = tc.tx + (arm - depth) * sa * (1f + tc.pk * bz)
    val by = y + bz * TW_TILT
    val sc = abs(ca).coerceAtLeast(0.05f)
    // кронштейн от мачты к тыльной чаше
    drawLine(TwBronzeDeep, Offset(tc.tx, y), Offset(bx, by), strokeWidth = 2.4f * u, cap = StrokeCap.Round)
    drawLine(TwGold, Offset(tc.tx, y), Offset(bx, by), strokeWidth = 1.2f * u, cap = StrokeCap.Round)
    val q = tc.quad
    q.reset()
    q.moveTo(fx, fy - r)
    q.lineTo(bx, by - r)
    q.lineTo(bx, by + r)
    q.lineTo(fx, fy + r)
    q.close()
    if (ca >= 0f) drawDishBack(tc, bx, by, r, sc, flash) else drawDishFace(tc, fx, fy, r, sc, flash, scan)
    drawPath(q, DishShell)
    drawLine(
        Color.White.copy(alpha = 0.55f),
        Offset(fx, fy - r * 0.78f), Offset(bx, by - r * 0.78f), strokeWidth = 0.9f * u
    )
    // бегущий блик по цилиндрическому кожуху
    val gs = tc.glint((fx + bx) * 0.5f, (fy + by) * 0.5f)
    if (gs > 0.04f) drawPath(q, Color.White.copy(alpha = (0.55f * gs).coerceIn(0f, 1f)))
    if (ca >= 0f) drawDishFace(tc, fx, fy, r, sc, flash, scan) else drawDishBack(tc, bx, by, r, sc, flash)
}

// ============================================================================
//  Парные рубиновые заградительные огни на углах среднего балкона
// ============================================================================

/** Пара ламп на стойке ограждения: огни мигают поочерёдно, вокруг — мягкий блик на металле. */
private fun DrawScope.drawRubyPair(tc: TowerCache, gc: SceneCache, x: Float, y: Float, blink: Float, vis: Float) {
    val u = tc.u
    val a = sin(blink * TW_PI)
    val a2 = a * a
    drawLine(
        TwBronzeDeep.copy(alpha = 0.9f * vis), Offset(x - 1.8f * u, y - 1.0f * u), Offset(x + 1.8f * u, y - 1.0f * u),
        strokeWidth = 1.0f * u
    )
    for (s in 0..1) {
        val lx = x + (if (s == 0) -1.8f else 1.8f) * u
        val ly = y - 2.2f * u
        val b = (if (s == 0) 0.35f + 0.65f * a2 else 0.35f + 0.65f * (1f - a2)) * vis * (0.55f + 0.45f * tc.lk.coerceAtMost(1.5f))
        translate(lx, ly) {
            // ночью заградительные огни крупнее и ярче
            scale(1f + 0.55f * tc.night, Offset.Zero) {
                drawCircle(gc.rubyGlow, 7f * u, Offset.Zero, alpha = (0.85f * b).coerceIn(0f, 1f))
            }
        }
        if (tc.night > 0.05f) {
            drawCircle(RubyLamp.copy(alpha = (0.20f * tc.night * b).coerceIn(0f, 1f)), 4.6f * u, Offset(lx, ly))
        }
        drawCircle(RubyLamp.copy(alpha = (0.55f + 0.45f * b).coerceIn(0f, 1f)), (1.5f + 0.4f * tc.night) * u, Offset(lx, ly))
        drawCircle(Color.White.copy(alpha = (0.7f * b).coerceIn(0f, 1f)), 0.55f * u, Offset(lx - 0.4f * u, ly - 0.4f * u))
    }
}

// ============================================================================
//  Статичная часть сцены: радарная сетка земли, контейнер базовой станции и кабель-мост.
//  Вся геометрия строится один раз (drawWithCache), в кадре только рисуются готовые пути и кисти.
// ============================================================================

private class SceneCache(w: Float, h: Float, tc: TowerCache) {
    // перспективная сетка земли
    val gridPath = Path()
    val gridBrush: Brush
    val stGrid: Stroke

    // контейнер: грани, детали, кондиционер, светодиоды
    val frontPath = Path()
    val rightPath = Path()
    val topPath = Path()
    val frontBrush: Brush
    val rightBrush: Brush
    val seamPath = Path()
    val handlePath = Path()
    val louverPath = Path()
    val spokePath = Path()
    val edgePath = Path()
    val ledX = FloatArray(4)
    val ledY = FloatArray(4)
    val acX: Float
    val acY: Float
    val acR: Float
    val shelterShadow: Brush
    val shelterShadowC: Offset
    val shelterShadowR: Float

    // кабель-мост
    val bridgePath = Path()
    val postPath = Path()
    val convX: Float
    val convY: Float

    // кисти и штрихи, которые раньше создавались в кадре
    val rubyGlow: Brush
    val tipGlow: Brush
    val packetWhite: Brush
    val replyHead: Brush
    val replyBurst: Brush
    val sw14: Stroke
    val sw6: Stroke
    val sw16: Stroke
    val sw12: Stroke
    val sw15: Stroke
    val stPost: Stroke
    val stBridgeA: Stroke
    val stBridgeB: Stroke
    val stBridgeC: Stroke
    val stBridgeD: Stroke
    val stHandle: Stroke

    init {
        val u = tc.u
        val tx = tc.tx
        val baseY = tc.ground + tc.pedH

        // ---- радарная сетка земли под фундаментом: сходящиеся линии, глубина затухает ----
        val yFar = baseY + 1f * u
        val yNear = h - 1f * u
        val vpx = w * 0.5f
        val vpy = yFar - (yNear - yFar) * 1.25f
        val kf = (yFar - vpy) / (yNear - vpy)
        val nL = 17
        for (i in 0 until nL) {
            val xb = vpx + (i - (nL - 1) / 2f) * w * 0.12f
            val xf = vpx + (xb - vpx) * kf
            gridPath.moveTo(xf, yFar)
            gridPath.lineTo(xb, yNear)
        }
        val nT = 7
        for (j in 0..nT) {
            val s = (j + 0.4f) / (nT + 0.4f)
            val y = yFar + (yNear - yFar) * s * s
            gridPath.moveTo(0f, y)
            gridPath.lineTo(w, y)
        }
        val gridCol = Color(0xFF19E6D0)
        gridBrush = Brush.radialGradient(
            0f to gridCol.copy(alpha = 0.55f),
            0.55f to gridCol.copy(alpha = 0.28f),
            1f to Color.Transparent,
            center = Offset(w * 0.5f, h * 1.02f),
            radius = w * 0.60f
        )
        stGrid = Stroke(0.9f * u)

        // ---- контейнер базовой станции в перспективе 3/4 ----
        val hw = 17f * u
        val hd = 10f * u
        val hh = 25f * u
        val cx = tc.pedHalf * 1.10f + hw * 1.45f + 6f * u
        val cz = tc.pedHalf * 0.95f
        val ang = -0.50f
        val ca = cos(ang)
        val sa = sin(ang)
        fun gx(lx: Float, lz: Float): Float = cx + lx * ca + lz * sa
        fun gz(lx: Float, lz: Float): Float = cz - lx * sa + lz * ca
        fun sx(lx: Float, lz: Float): Float = tx + gx(lx, lz) * (1f + tc.pk * gz(lx, lz))
        fun sy(lx: Float, lz: Float): Float = baseY + gz(lx, lz) * TW_TILT

        val flx = sx(-hw, hd)
        val fly = sy(-hw, hd)
        val frx = sx(hw, hd)
        val fry = sy(hw, hd)
        val brx = sx(hw, -hd)
        val bry = sy(hw, -hd)
        val blx = sx(-hw, -hd)
        val bly = sy(-hw, -hd)

        frontPath.moveTo(flx, fly)
        frontPath.lineTo(frx, fry)
        frontPath.lineTo(frx, fry - hh)
        frontPath.lineTo(flx, fly - hh)
        frontPath.close()
        rightPath.moveTo(frx, fry)
        rightPath.lineTo(brx, bry)
        rightPath.lineTo(brx, bry - hh)
        rightPath.lineTo(frx, fry - hh)
        rightPath.close()
        topPath.moveTo(flx, fly - hh)
        topPath.lineTo(frx, fry - hh)
        topPath.lineTo(brx, bry - hh)
        topPath.lineTo(blx, bly - hh)
        topPath.close()
        edgePath.moveTo(flx, fly - hh)
        edgePath.lineTo(frx, fry - hh)
        edgePath.lineTo(brx, bry - hh)

        frontBrush = Brush.verticalGradient(
            0f to Color(0xFF7E8A98),
            1f to Color(0xFF46505C),
            startY = minOf(fly, fry) - hh,
            endY = maxOf(fly, fry)
        )
        rightBrush = Brush.verticalGradient(
            0f to Color(0xFF4F5A66),
            1f to Color(0xFF29303A),
            startY = minOf(fry, bry) - hh,
            endY = maxOf(fry, bry)
        )

        // координаты на лицевой грани (a — вдоль грани, v — вверх) и на правом торце
        fun fX(a: Float): Float = flx + (frx - flx) * a
        fun fY(a: Float, v: Float): Float = fly + (fry - fly) * a - hh * v
        fun rX(a: Float): Float = frx + (brx - frx) * a
        fun rY(a: Float, v: Float): Float = fry + (bry - fry) * a - hh * v

        // дверь с ручкой
        seamPath.moveTo(fX(0.07f), fY(0.07f, 0.07f))
        seamPath.lineTo(fX(0.47f), fY(0.47f, 0.07f))
        seamPath.lineTo(fX(0.47f), fY(0.47f, 0.92f))
        seamPath.lineTo(fX(0.07f), fY(0.07f, 0.92f))
        seamPath.close()
        handlePath.moveTo(fX(0.42f), fY(0.42f, 0.40f))
        handlePath.lineTo(fX(0.42f), fY(0.42f, 0.58f))
        // жалюзи на торце
        for (m in 0..6) {
            val v = 0.18f + 0.08f * m
            louverPath.moveTo(rX(0.22f), rY(0.22f, v))
            louverPath.lineTo(rX(0.78f), rY(0.78f, v))
        }
        // решётка кондиционера
        acX = fX(0.74f)
        acY = fY(0.74f, 0.50f)
        val faceW = sqrt((frx - flx) * (frx - flx) + (fry - fly) * (fry - fly))
        acR = minOf(faceW * 0.20f, hh * 0.26f)
        for (s in 0..5) {
            val a = s * (TW_PI / 3f)
            spokePath.moveTo(acX, acY)
            spokePath.lineTo(acX + acR * 0.96f * cos(a), acY + acR * 0.96f * sin(a))
        }
        // светодиоды статуса над кондиционером
        for (i in 0..3) {
            val a = 0.52f + 0.10f * i
            ledX[i] = fX(a)
            ledY[i] = fY(a, 0.88f)
        }
        // тень контейнера на земле
        shelterShadowC = Offset((flx + brx) * 0.5f + 4f * u, (fly + fry + bry + bly) * 0.25f)
        shelterShadowR = hw * 2.2f
        shelterShadow = Brush.radialGradient(
            0f to Color.Black.copy(alpha = 0.60f),
            0.55f to Color.Black.copy(alpha = 0.28f),
            1f to Color.Transparent,
            center = shelterShadowC,
            radius = shelterShadowR
        )

        // ---- широкий изогнутый кабель-мост от центра основания вышки на крышу контейнера ----
        val sX = tx
        val sY = tc.ground + tc.pedH * 0.15f
        val eX = (flx + frx + brx + blx) * 0.25f
        val eY = (fly + fry + bry + bly) * 0.25f - hh
        convX = eX
        convY = eY
        val c1x = sX + (eX - sX) * 0.20f
        val c1y = sY - 26f * u
        val c2x = eX - 10f * u
        val c2y = eY - 22f * u
        bridgePath.moveTo(sX, sY)
        bridgePath.cubicTo(c1x, c1y, c2x, c2y, eX, eY)

        // ---- кисти и штрихи, вынесенные из кадра ----
        val rc = Color(0xFF00FF9D)
        rubyGlow = Brush.radialGradient(listOf(RubyLamp, Color.Transparent), center = Offset.Zero, radius = 7f * u)
        tipGlow = Brush.radialGradient(listOf(Color(0xFFBFF6FF), Color.Transparent), center = Offset.Zero, radius = 6f * u)
        packetWhite = Brush.radialGradient(
            listOf(Color.White.copy(alpha = 0.95f), Color.Transparent), center = Offset.Zero, radius = 12f * u
        )
        replyHead = Brush.radialGradient(
            listOf(Color.White.copy(alpha = 0.9f), rc.copy(alpha = 0.45f), Color.Transparent),
            center = Offset.Zero, radius = 11f * u
        )
        replyBurst = Brush.radialGradient(listOf(rc, Color.Transparent), center = Offset.Zero, radius = 26f * u)
        sw14 = Stroke(14f * u, cap = StrokeCap.Round)
        sw6 = Stroke(6f * u, cap = StrokeCap.Round)
        sw16 = Stroke(1.6f * u)
        sw12 = Stroke(1.2f * u)
        sw15 = Stroke(15f * u, cap = StrokeCap.Round)
        stPost = Stroke(1.4f * u)
        stBridgeA = Stroke(11.0f * u, cap = StrokeCap.Round)
        stBridgeB = Stroke(8.0f * u, cap = StrokeCap.Round)
        stBridgeC = Stroke(5.2f * u, cap = StrokeCap.Round)
        stBridgeD = Stroke(1.2f * u, cap = StrokeCap.Round)
        stHandle = Stroke(1.6f * u, cap = StrokeCap.Round)
    }
}

/** Контейнер базовой станции с кондиционером, мигающими светодиодами и кабель-мостом к основанию вышки. */
private fun DrawScope.drawShelter(gc: SceneCache, tc: TowerCache, blink: Float) {
    val u = tc.u
    // корпус: торец, лицо и крыша
    drawPath(gc.rightPath, gc.rightBrush)
    drawPath(gc.frontPath, gc.frontBrush)
    drawPath(gc.topPath, Color(0xFFA3AEBB))
    drawPath(gc.frontPath, Color.Black.copy(alpha = 0.35f), style = tc.hair)
    drawPath(gc.rightPath, Color.Black.copy(alpha = 0.35f), style = tc.hair)
    drawPath(gc.topPath, Color.White.copy(alpha = 0.25f), style = tc.hair)
    drawPath(gc.edgePath, Color.White.copy(alpha = 0.60f), style = tc.hair)
    // дверь, ручка, жалюзи на торце
    drawPath(gc.seamPath, Color(0xFF1B222A).copy(alpha = 0.85f), style = tc.hair)
    drawPath(gc.handlePath, Color(0xFFD7DEE7), style = gc.stHandle)
    drawPath(gc.louverPath, Color(0xFF14191F).copy(alpha = 0.80f), style = tc.hair)

    // широкий мост: лоток, пучок кабелей, блик — от центра основания башни на крышу контейнера
    drawPath(gc.bridgePath, Color(0xFF1A2027), style = gc.stBridgeA)
    drawPath(gc.bridgePath, Color(0xFF5B6672), style = gc.stBridgeB)
    drawPath(gc.bridgePath, Color(0xFF0D0A07), style = gc.stBridgeC)
    translate(0f, -1.3f * u) {
        drawPath(gc.bridgePath, Color(0xFFAAB6C4).copy(alpha = 0.45f), style = gc.stBridgeD)
    }
    // кабельный ввод на крыше контейнера
    drawRoundRect(
        Color(0xFF2A323B), Offset(gc.convX - 5f * u, gc.convY - 2.2f * u), Size(10f * u, 4.4f * u), CornerRadius(1.4f * u)
    )
    drawLine(
        Color(0xFF8795A4), Offset(gc.convX - 5f * u, gc.convY), Offset(gc.convX + 5f * u, gc.convY),
        strokeWidth = 0.9f * u
    )

    // кондиционер: тёмный проём, вращающиеся лопасти, решётка со спицами
    val c = Offset(gc.acX, gc.acY)
    drawCircle(Color(0xFF151B21), gc.acR, c)
    val spin = blink * (2f * TW_PI) * 2f
    for (b in 0..2) {
        val a = spin + b * TW_2PI_3
        drawLine(
            Color(0xFF7D8896).copy(alpha = 0.70f), c,
            Offset(gc.acX + gc.acR * 0.85f * cos(a), gc.acY + gc.acR * 0.85f * sin(a)),
            strokeWidth = 1.3f * u, cap = StrokeCap.Round
        )
    }
    drawCircle(Color(0xFF9AA6B3).copy(alpha = 0.85f), gc.acR, c, style = tc.hair)
    drawCircle(Color(0xFF9AA6B3).copy(alpha = 0.60f), gc.acR * 0.55f, c, style = tc.hair)
    drawPath(gc.spokePath, Color(0xFF9AA6B3).copy(alpha = 0.60f), style = tc.hair)
    drawCircle(Color(0xFFB5C0CC), gc.acR * 0.14f, c)

    // крохотные светодиоды статуса: каждый мигает в своём ритме
    for (i in 0..3) {
        val m = if (i == 1) 2f else if (i == 2) 3f else 1f
        val b = 0.30f + 0.70f * (0.5f + 0.5f * sin(2f * TW_PI * (blink * m + i * 0.25f)))
        val col = tc.ledCols[if (i == 3) 1 else i + 1]
        val p = Offset(gc.ledX[i], gc.ledY[i])
        drawCircle(col.copy(alpha = 0.32f * b), 2.8f * u, p)
        drawCircle(col.copy(alpha = 0.60f + 0.40f * b), 1.0f * u, p)
    }
}

private fun DrawScope.drawSota(
    ms: Float,
    blink: Float,
    bars: Float,
    q: Float,
    color: Color,
    pc: PhoneCache,
    tc: TowerCache,
    gc: SceneCache,
    fs: FlowState,
    flowT: Float,
    rate: Float,
    flowAmt: Float,
    nb: NbState,
    ho: Float,
    fx: TowerFx,
    live: TowerLive,
    night: Float,
    failP: Float
) {
    // t: 0..1 — импульс передачи, дальше (до 2) — пауза; волна и вспышка в паузе уже погасли
    val t = ms / SOTA_PULSE_MS
    val u = tc.u
    val w = size.width
    val h = size.height
    val pi = PI.toFloat()
    val glassCyan = Color(0xFF00E5FF)

    // ---- цвета волн и делений по реальному уровню сигнала (q: 0 — слабый, 1 — хороший) ----
    // поколение сети: 5G — узкие «направленные» лучи в сиренево-голубых тонах, 2G/3G — шире, мягче и реже
    val nar5 = smooth01((rate - 0.72f) / 0.28f)
    val lowG = smooth01((0.60f - rate) / 0.30f)
    val glowC = lerp(lerp(WaveWeakGlow, WaveGoodGlow, q), Color(0xFFA77BFF), 0.38f * nar5)
    val coreC = lerp(lerp(WaveWeakCore, WaveGoodCore, q), Color(0xFFE6D6FF), 0.35f * nar5)
    val barColor = lerp(WaveWeakCore, WaveGoodGlow, q)

    // ---- v7: ночное небо, данные соты и состояние сбоя сети — в кэш вышки (числа, без объектов) ----
    drawNightBackdrop(fx, night, blink, tc.u)
    tc.night = night
    tc.fFlick = flickOf(failP)
    tc.sN = live.sectors
    tc.sServing = live.serving.coerceIn(0, live.sectors - 1)
    tc.mimo = nar5
    tc.storm = live.storm
    tc.frost = live.frost

    // ---- геометрия ----
    val tx = tc.tx
    val ground = tc.ground
    val topY = tc.topY
    val bw = tc.bw
    val emitter = tc.beacon       // волна стартует с маяка на шпиле
    val beacon = tc.beacon

    val px = w * 0.80f
    val py = h * 0.56f
    val ph = h * 0.60f
    val pw = ph * 0.50f
    val target = Offset(px - pw * 0.52f, py - ph * 0.12f)

    // ---- приём: g — «вспышка» на телефоне ----
    val g = when {
        t < 0.50f -> 0f
        t < 0.58f -> (t - 0.50f) / 0.08f
        else -> exp(-(t - 0.58f) * 5.5f)
    }.coerceIn(0f, 1f)

    // ---- потоки пакетов данных: скорость по типу сети и силе сигнала, фазы копятся по времени кадра ----
    val dtF = if (fs.last < 0f) 0f else (flowT - fs.last).coerceIn(0f, 0.05f)
    fs.last = flowT
    val flowSpeed = 0.75f * rate * (0.45f + 0.55f * q)      // проходов луча в секунду
    fs.down = (fs.down + dtF * flowSpeed) % 1f
    fs.up = (fs.up + dtF * flowSpeed * 0.85f) % 1f
    // электричество по кабелям шахты: скорость задаёт тип сети и сила сигнала, а при передаче в сторону телефона
    // (первые ~2 с цикла волны) оно разгоняется и вспыхивает ярче; пик и спад плавные, скачков нет
    val txBoost = smooth01(t / 0.08f) * (1f - smooth01((t - 0.25f) / 0.35f))
    fs.cable = (fs.cable + dtF * (0.30f + 0.95f * rate) * (0.55f + 0.45f * q) * (1f + 1.6f * txBoost)) % 1f
    tc.cPh = fs.cable
    tc.cAmt = flowAmt * (0.60f + 0.40f * q)
    tc.cBoost = txBoost
    tc.flowT = flowT

    // ---- перспективная радарная сетка земли под фундаментом (слабый сигнал — тусклее) ----
    drawPath(gc.gridPath, gc.gridBrush, alpha = ((0.55f + 0.45f * q) * (1f + 0.3f * night)).coerceIn(0f, 1f), style = gc.stGrid)

    // ---- земля под телефоном ----
    drawOval(
        tc.phoneGlow,
        topLeft = Offset(px - w * 0.2f, h * 0.92f - h * 0.04f),
        size = Size(w * 0.4f, h * 0.10f),
        alpha = 0.10f + 0.12f * g
    )

    // ---- кольца-эхо по земле: от основания вышки при отправке и от телефона при приёме ----
    if (t < 0.70f) {
        val gy = ground + tc.pedH + 2f * u
        for (k in 0..1) {
            val e = smooth01((t - k * 0.08f) / 0.62f)
            if (e <= 0f || e >= 1f) continue
            val rx = tc.pedHalf * 1.2f + w * 0.44f * e
            val ry = rx * 0.12f
            val a = (1f - e) * (0.22f + 0.30f * q) * (if (k == 0) 1f else 0.6f)
            drawOval(glowC.copy(alpha = a), Offset(tx - rx, gy - ry), Size(rx * 2f, ry * 2f), style = gc.sw12)
        }
    }
    val gr = (t - 0.53f) / 0.45f
    if (gr > 0f && gr < 1f) {
        val e = smooth01(gr)
        val rx = pw * 0.45f + pw * 1.5f * e
        val ry = rx * 0.14f
        drawOval(
            glowC.copy(alpha = (1f - e) * 0.45f),
            Offset(px - rx, h * 0.93f - ry), Size(rx * 2f, ry * 2f), style = gc.sw12
        )
    }

    // ================= ВЫШКА (3D) =================
    // ответ телефона долетает до вышки: маяк коротко вспыхивает
    val rm = (ms - SOTA_REPLY_MS) / SOTA_REPLY_DUR
    val rf = if (rm in 0.72f..1.25f) sin((rm - 0.72f) / 0.53f * pi) else 0f
    val send = (1f - t / 0.25f).coerceAtLeast(0f)
    drawGhostTowers(nb, w, h, u, blink, ho, glowC, target, pc.ringThin)
    drawTower(tc, gc, fx, ms, blink, color, send, rf, q, flowT)
    // v10: разряды отдают счётчик звуку, погода рисуется поверх вышки
    live.sparkSeq = tc.sparkSeq
    live.sparkKind = tc.sparkKind
    live.sparkStrength = tc.sparkStrength
    drawWeather(tc, live, flowT)

    // ================= РАДИОВОЛНА =================
    val dx = target.x - emitter.x
    val dy = target.y - emitter.y
    val dist = sqrt(dx * dx + dy * dy)
    val angleDeg = atan2(dy, dx) * 180f / pi


    // ---- ПОТОК ПАКЕТОВ ВНИЗ (вышка → телефон): светящиеся «бусины» бегут по лучу непрерывно; слабый сигнал — их мало и они тусклые ----
    if (flowAmt > 0.01f) {
        val nD = (1.5f + 5.5f * q * (0.6f + 0.4f * rate)) * flowAmt
        val ux = dx / dist
        val uy = dy / dist
        for (i in 0 until 8) {
            val wk = (nD - i).coerceIn(0f, 1f)
            if (wk <= 0f) break
            val pos = (fs.down + i / 8f) % 1f
            val env = sin(pos * pi)
            val wob = sin(pos * 2f * pi + i * 1.7f) * 1.6f * u
            for (tl in 0..2) {
                val pp = (pos - tl * 0.022f).coerceAtLeast(0f)
                val e2 = sin(pp * pi) * wk * (1f - tl * 0.32f)
                val cx0 = emitter.x + dx * pp - uy * wob
                val cy0 = emitter.y + dy * pp + ux * wob
                if (tl == 0) {
                    drawCircle(glowC.copy(alpha = 0.30f * e2), 4.6f * u, Offset(cx0, cy0))
                    drawCircle(coreC.copy(alpha = (0.55f + 0.40f * q) * e2), 1.7f * u, Offset(cx0, cy0))
                } else {
                    drawCircle(glowC.copy(alpha = 0.34f * e2), (1.5f - 0.3f * tl) * u, Offset(cx0, cy0))
                }
            }
            if (env > 0.85f) {
                drawCircle(Color.White.copy(alpha = 0.55f * wk), 0.8f * u, Offset(emitter.x + dx * pos - uy * wob, emitter.y + dy * pos + ux * wob))
            }
        }
    }

    // круговое кольцо в момент отправки
    if (t < 0.30f) {
        val k = smooth01(t / 0.30f)
        drawCircle(glowC.copy(alpha = 0.5f * (1f - k)), radius = (6f + 0.30f * dist / u * k) * u, center = beacon, style = gc.sw16)
    }

    // фронты: число и густота зависят от реального уровня сигнала — при хорошем сигнале их больше и они плотнее
    val nF = (2f + 4f * q) * (0.55f + 0.45f * smooth01((rate - 0.30f) / 0.42f))
    val spacing = 0.075f - 0.035f * q
    val am = 0.55f + 0.45f * q
    for (k in 0..5) {
        val wk = (nF - k).coerceIn(0f, 1f)
        if (wk <= 0f) continue
        // радиус растёт по smoothstep — плавный разгон и торможение у телефона
        val e = smooth01((t - k * spacing) / 0.50f)
        if (e <= 0f || e >= 1f) continue
        val r = 8f * u + (dist - 8f * u) * e
        val a = sin(e * pi).let { it * sqrt(it) } * (1f - k * 0.12f) * wk * am * (1f - 0.25f * lowG)
        val sweep = (62f - 10f * e) * (1f + 0.22f * lowG) * (1f - 0.38f * nar5)
        rotate(angleDeg, pivot = emitter) {
            val tl = Offset(emitter.x - r, emitter.y - r)
            val sz = Size(r * 2f, r * 2f)
            drawArc(glowC.copy(alpha = 0.12f * a), -sweep / 2f, sweep, false, tl, sz, style = gc.sw14)
            drawArc(glowC.copy(alpha = 0.26f * a), -sweep / 2f, sweep, false, tl, sz, style = gc.sw6)
            drawArc(coreC.copy(alpha = 0.85f * a), -sweep / 2f, sweep, false, tl, sz, style = pc.ringThin)
        }
    }

    // 5G: тонкий направленный луч (beamforming) от вышки к телефону
    if (nar5 > 0.02f && t < 0.62f) {
        val bp = smooth01(t / 0.52f)
        val ba = nar5 * sin(smooth01(t / 0.62f) * pi) * 0.6f
        val bt = Offset(emitter.x + dx * bp, emitter.y + dy * bp)
        drawLine(glowC.copy(alpha = 0.35f * ba), emitter, bt, strokeWidth = 4.5f * u, cap = StrokeCap.Round)
        drawLine(coreC.copy(alpha = ba), emitter, bt, strokeWidth = 1.2f * u, cap = StrokeCap.Round)
    }

    // светящийся «пакет» с хвостом вдоль луча (хвост короче при слабом сигнале)
    val pe = smooth01(t / 0.52f)
    if (t < 0.56f) {
        val trail = 4 + (4f * q).toInt()
        for (i in 0 until trail) {
            val qq = (pe - i * 0.022f).coerceAtLeast(0f)
            val p = Offset(emitter.x + dx * qq, emitter.y + dy * qq)
            val fade = (1f - i / trail.toFloat()) * sin(pe.coerceIn(0f, 1f) * pi).coerceAtLeast(0.15f)
            drawCircle(glowC.copy(alpha = 0.6f * fade), radius = (5f - 0.45f * i) * u, center = p)
        }
        val head = Offset(emitter.x + dx * pe, emitter.y + dy * pe)
        drawCircle(coreC.copy(alpha = 0.45f), radius = 9f * u, center = head)
        translate(head.x, head.y) {
            drawCircle(gc.packetWhite, 12f * u, Offset.Zero)
        }
    }

    // ================= СМАРТФОН (псевдо-3D) =================
    // секунды с момента касания волной телефона
    val rs = (ms - SOTA_RECV_MS) / 1000f
    // экран: быстро загорается, ~2 с держит название оператора, затем плавно гаснет до следующего приёма
    val scr = when {
        rs < 0f -> 0f
        rs < 0.30f -> smooth01(rs / 0.30f)
        rs < 2.0f -> 1f
        rs < 3.5f -> 1f - smooth01((rs - 2.0f) / 1.5f)
        else -> 0f
    }
    // дрожание: затухающая вибрация сразу после касания (~1 с)
    val shk = if (rs < 0f || rs > 2.0f) 0f else exp(-rs * 1.6f) * (1f - smooth01((rs - 1.6f) / 0.4f))
    val shakeX = (sin(rs * 118f) * 6.5f + sin(rs * 53f) * 2.0f) * u * shk
    val shakeY = cos(rs * 97f) * 4.2f * u * shk
    val wobble = sin(rs * 74f) * 7.5f * shk

    translate(px, py) {
        // ореол
        drawCircle(pc.halo, ph * 0.85f, Offset.Zero, alpha = (0.10f + 0.45f * g).coerceIn(0f, 1f))
        // задние дуги объёмных волн приёма (за корпусом)
        drawRecvRings(pc, t, false, glowC, coreC, q)
    }
    // кольцо «приёма» на телефоне
    val rt = ((t - 0.54f) / 0.32f)
    if (rt in 0f..1f) {
        drawCircle(glowC.copy(alpha = 0.7f * (1f - rt)), radius = (10f + 0.38f * ph / u * smooth01(rt)) * u, center = target, style = pc.ringThin)
    }
    // «вибро-дуги» по бокам телефона на время дрожания
    if (shk > 0.02f) {
        for (sideIdx in 0..1) {
            val side = if (sideIdx == 0) -1 else 1
            for (i in 1..3) {
                val rr = pw * (0.14f + 0.12f * i)
                val cX = px + side * pw * 0.60f + shakeX
                val cY = py + shakeY
                drawArc(
                    glassCyan.copy(alpha = 0.75f * shk / i),
                    if (side > 0) -38f else 142f, 76f, false,
                    Offset(cX - rr, cY - rr), Size(rr * 2f, rr * 2f),
                    style = pc.ringThin
                )
            }
        }
    }

    translate(px + shakeX, py + shakeY) {
        rotate(-7f + wobble, pivot = Offset.Zero) {
            drawPhone3D(pc, ms, scr, rs, g)
        }
    }
    // передние дуги волн приёма (поверх корпуса)
    translate(px, py) { drawRecvRings(pc, t, true, glowC, coreC, q) }

    // ---- шкала сигнала над телефоном: появляется при приёме, деления зажигаются медленно по очереди, потом плавно гаснет ----
    // своя видимость, медленнее экрана: плавно появляется, деления зажигаются по одному (~2,1 с), держится, потом плавно гаснет (к ~4,3 с)
    val sVis = if (rs < 0f) 0f else smooth01(rs / 0.5f) * (1f - smooth01((rs - 3.3f) / 1.0f))
    drawSignalScale(px + ph * 0.06f + shakeX, py - ph * 0.5f + shakeY, u, bars, barColor, sVis, rs)

    // ---- ПОТОК ПАКЕТОВ ВВЕРХ (телефон → вышка): мятные «бусины» идут по линии ответа, их меньше, чем вниз ----
    if (flowAmt > 0.01f) {
        val uc = Color(0xFF00FF9D)
        val uro = Offset(px - pw * 0.18f, py - ph * 0.30f)
        val uaim = Offset(tx + bw * 1.1f, topY + (ground - topY) * 0.32f)
        val udx = uaim.x - uro.x
        val udy = uaim.y - uro.y
        val nU = (1f + 3.5f * q * (0.6f + 0.4f * rate)) * flowAmt
        for (i in 0 until 5) {
            val wk = (nU - i).coerceIn(0f, 1f)
            if (wk <= 0f) break
            val pos = (fs.up + i / 5f) % 1f
            for (tl in 0..2) {
                val pp = (pos - tl * 0.025f).coerceAtLeast(0f)
                val e2 = sin(pp * pi) * wk * (1f - tl * 0.32f)
                val cx0 = uro.x + udx * pp
                val cy0 = uro.y + udy * pp
                if (tl == 0) {
                    drawCircle(uc.copy(alpha = 0.28f * e2), 4.2f * u, Offset(cx0, cy0))
                    drawCircle(Color.White.copy(alpha = (0.50f + 0.40f * q) * e2), 1.5f * u, Offset(cx0, cy0))
                } else {
                    drawCircle(uc.copy(alpha = 0.34f * e2), (1.4f - 0.3f * tl) * u, Offset(cx0, cy0))
                }
            }
        }
    }

    // ================= ОТВЕТНЫЙ ИМПУЛЬС ТЕЛЕФОНА → ЭФИР =================
    if (rm in 0f..1f) {
        val rc = Color(0xFF00FF9D)
        val ro = Offset(px - pw * 0.18f, py - ph * 0.30f)
        val aim = Offset(tx + bw * 1.1f, topY + (ground - topY) * 0.32f)
        val rdx = aim.x - ro.x
        val rdy = aim.y - ro.y
        val rdist = sqrt(rdx * rdx + rdy * rdy)
        val rAng = atan2(rdy, rdx) * 180f / pi
        // вспышка в точке отправки
        val burst = (1f - rm / 0.22f).coerceAtLeast(0f)
        if (burst > 0f) {
            translate(ro.x, ro.y) {
                drawCircle(gc.replyBurst, 26f * u, Offset.Zero, alpha = (0.75f * burst).coerceIn(0f, 1f))
            }
        }
        for (k in 0..3) {
            val e = smooth01((rm - k * 0.10f) / 0.72f)
            if (e <= 0f || e >= 1f) continue
            val r = 8f * u + (rdist * 0.96f - 8f * u) * e
            val a = sin(e * pi).let { it * sqrt(it) } * (1f - k * 0.15f)
            val sweep = 78f - 14f * e
            // полное мягкое кольцо-эхо
            drawCircle(rc.copy(alpha = 0.16f * a), r, ro, style = gc.sw12)
            rotate(rAng, pivot = ro) {
                val tl = Offset(ro.x - r, ro.y - r)
                val sz = Size(r * 2f, r * 2f)
                drawArc(rc.copy(alpha = 0.12f * a), -sweep / 2f, sweep, false, tl, sz, style = gc.sw15)
                drawArc(rc.copy(alpha = 0.30f * a), -sweep / 2f, sweep, false, tl, sz, style = gc.sw6)
                drawArc(Color.White.copy(alpha = 0.60f * a), -sweep / 2f, sweep, false, tl, sz, style = pc.ringThin)
            }
        }
        // светящийся «пакет» с хвостом летит к вышке
        val pe2 = smooth01(rm / 0.78f)
        if (rm < 0.82f) {
            for (i in 0..6) {
                val qq = (pe2 - i * 0.022f).coerceAtLeast(0f)
                val p = Offset(ro.x + rdx * qq, ro.y + rdy * qq)
                val fade = (1f - i / 7f) * sin(pe2.coerceIn(0f, 1f) * pi).coerceAtLeast(0.15f)
                drawCircle(rc.copy(alpha = 0.55f * fade), radius = (4.5f - 0.45f * i) * u, center = p)
            }
            val head = Offset(ro.x + rdx * pe2, ro.y + rdy * pe2)
            translate(head.x, head.y) {
                drawCircle(gc.replyHead, 11f * u, Offset.Zero)
            }
        }
    }
}

/**
 * Соседние вышки: до трёх тонких голографических силуэтов в небе сцены; чем сильнее сигнал соседа, тем ярче силуэт и маяк.
 * При смене обслуживающей вышки ([ho] идёт 0 → 1) самый сильный сосед вспыхивает, расходится кольцо, к телефону летит огонёк.
 * Объекты не создаются: только числа и готовая кисть [thin].
 */
private fun DrawScope.drawGhostTowers(
    nb: NbState, w: Float, h: Float, u: Float, blink: Float, ho: Float, glow: Color, target: Offset, thin: Stroke
) {
    val steel = Color(0xFF9CC4E4)
    for (i in 0..2) {
        // соседи показываются всегда: без данных — бледный силуэт, с данными ярче по силе сигнала
        val has = nb.q(i) >= 0f
        val q = if (has) nb.q(i) else 0f
        val x = w * (0.47f + 0.095f * i)
        val base = h * (0.215f - 0.022f * i)
        val hg = h * (0.15f - 0.025f * i)
        val half = hg * 0.20f
        val top = base - hg
        val tipY = top - hg * 0.18f
        val flare = ho < 1f && i == 0
        val boost = if (flare) sin(ho * 3.14159f) else 0f
        val a = ((if (has) 0.16f + 0.30f * q else 0.10f) + 0.45f * boost).coerceAtMost(0.95f)
        val sw = 1.1f * u
        val c = steel.copy(alpha = a)
        drawLine(c, Offset(x, top), Offset(x - half, base), strokeWidth = sw)
        drawLine(c, Offset(x, top), Offset(x + half, base), strokeWidth = sw)
        for (k in 1..3) {
            val f = k / 4f
            val yy = top + hg * f
            val hw = half * f
            drawLine(c, Offset(x - hw, yy), Offset(x + hw, yy), strokeWidth = sw * 0.8f)
        }
        drawLine(c, Offset(x, top), Offset(x, tipY), strokeWidth = sw)
        val bl = 0.45f + 0.55f * (0.5f + 0.5f * sin(blink * 6.2832f + i * 2.1f))
        drawCircle(glow.copy(alpha = ((0.25f + 0.5f * q) * bl + 0.5f * boost).coerceIn(0f, 1f)), 2.2f * u, Offset(x, tipY))
        if (flare) {
            drawCircle(glow.copy(alpha = 0.7f * (1f - ho)), (4f + 26f * smooth01(ho)) * u, Offset(x, tipY), style = thin)
            val la = boost * 0.55f
            drawLine(glow.copy(alpha = la), Offset(x, tipY), target, strokeWidth = 1.3f * u)
            val bp = smooth01(ho * 1.25f)
            drawCircle(
                Color.White.copy(alpha = (la + 0.2f).coerceAtMost(1f)), 2.4f * u,
                Offset(x + (target.x - x) * bp, tipY + (target.y - tipY) * bp)
            )
        }
    }
}

/**
 * Шкала сигнала над телефоном: появляется в момент приёма и зажигает деления по очереди до реального уровня
 * (1, 2, 3 или 4 по dBm), потом гаснет вместе с экраном телефона. Цвет — от янтарного к мятному по качеству сигнала.
 * Соединена с телефоном тонкой пунктирной линией. [vis] (0..1) — общая видимость (как у экрана), [rs] — секунды с момента приёма.
 * Всё считается из чисел кадра, объекты не создаются. Начало координат — экран сцены.
 */
private fun DrawScope.drawSignalScale(
    cx: Float, phoneTop: Float, u: Float, bars: Float, color: Color, vis: Float, rs: Float
) {
    if (vis < 0.01f) return
    val bw = 7.5f * u
    val gap = 3.4f * u
    val totalW = 4f * bw + 3f * gap
    val x0 = cx - totalW / 2f
    val base = phoneTop - 17f * u
    // пунктирная связь шкала → телефон
    val dashA = base + 3.5f * u
    val dashB = phoneTop - 2f * u
    val seg = (dashB - dashA) / 5f
    for (k in 0..4) {
        if ((k % 2) != 0) continue
        val y1 = dashA + seg * k
        val y2 = (y1 + seg * 0.8f).coerceAtMost(dashB)
        drawLine(color.copy(alpha = 0.50f * vis), Offset(cx, y1), Offset(cx, y2), strokeWidth = 1.3f * u, cap = StrokeCap.Round)
    }
    drawCircle(color.copy(alpha = 0.65f * vis), 1.9f * u, Offset(cx, dashB))
    // деления: контуры видны всегда, горят медленно по очереди (около 0,55 с на деление), в момент зажигания белая вспышка
    for (i in 0..3) {
        val bh = (6f + 5f * i) * u
        val bx = x0 + i * (bw + gap)
        val ign = ((rs - 0.35f - 0.55f * i) / 0.45f).coerceIn(0f, 1f)
        val lit = (bars - i).coerceIn(0f, 1f) * ign
        drawRoundRect(Color.White.copy(alpha = 0.14f * vis), Offset(bx, base - bh), Size(bw, bh), CornerRadius(1.8f * u))
        if (lit > 0.01f) {
            val flash = sin(ign * 3.14159f)
            drawRoundRect(
                color.copy(alpha = (0.22f + 0.30f * flash) * lit * vis),
                Offset(bx - 2.2f * u, base - bh - 2.2f * u), Size(bw + 4.4f * u, bh + 4.4f * u), CornerRadius(3.2f * u)
            )
            drawRoundRect(color.copy(alpha = lit * vis), Offset(bx, base - bh), Size(bw, bh), CornerRadius(1.8f * u))
            if (flash > 0.02f) {
                drawRoundRect(
                    Color.White.copy(alpha = 0.75f * flash * lit * vis),
                    Offset(bx + 1.6f * u, base - bh + 1.6f * u), Size(bw - 3.2f * u, bh - 3.2f * u), CornerRadius(1.2f * u)
                )
            }
        }
    }
}

// ============================================================================
//  v7: живая вышка — блики металла, тень и отражения, дымка, наведение антенн на телефон, 5G MIMO,
//  импульсы по кабелям, огни от сигнала, разряды при слабом сигнале, ночной режим.
//  Всё считается из чисел кадра; пути, кисти и массивы строятся один раз (Zero-GC).
// ============================================================================

private const val G_DX = 0.34f                  // направление бегущего блика (доли по x и y)
private const val G_DY = 0.94f
private const val REFL_K = 0.105f               // сжатие отражения в «стеклянном» полу
private const val MIMO_N = 8                    // узких панелей massive MIMO вокруг верхушки
private const val STAR_N = 18                   // звёзды ночного неба

private val CABLE_PULSE = arrayOf(Color(0xFF4FE8F5), Color(0xFF00FF9D), Color(0xFFFFC857))
private val SparkGlow = Color(0xFF9D7BFF)
private val SparkCore = Color(0xFFEBE4FF)
private val MimoViolet = Color(0xFFA77BFF)
private val DishFlash = Color(0xFF00FF9D)
private val NightInk = Color(0xFF02040C)

/** Угловые позиции трёх болтов на узловой пластине (cos и sin). */
private val BOLT_C = floatArrayOf(0f, -0.8660254f, 0.8660254f)
private val BOLT_S = floatArrayOf(-1f, 0.5f, 0.5f)

/** Данные соты и время суток для сцены: выставляются из Compose, читаются в кадре (ничего не создаётся). */
private class TowerLive {
    var sectors = 3        // число секторов вышки: 3 или 6
    var serving = 0        // какой сектор обслуживает телефон
    var rain = 0f          // погода: дождь, снег, туман, изморозь, гроза (0..1)
    var snow = 0f
    var fog = 0f
    var frost = 0f
    var storm = 0f
    var sparkSeq = 0       // счётчик разрядов: растёт, когда сцена рисует новую искру или молнию
    var sparkKind = 0      // 0 — искра на антенне, 1 — молния
    var sparkStrength = 0f // сила последнего разряда 0..1
}

/** Кэш дополнительных эффектов вышки: пути, кисти, звёзды. Строится один раз на размер сцены. */
private class TowerFx(w: Float, h: Float, tc: TowerCache) {
    val shadowPath = Path()
    val shadowBrush: Brush
    val hazeTeal: Brush
    val hazeMint: Brush
    val nightBrush: Brush
    val starX = FloatArray(STAR_N)
    val starY = FloatArray(STAR_N)
    val starP = FloatArray(STAR_N)

    init {
        val u = tc.u
        val baseY = tc.ground + tc.pedH
        // длинная мягкая тень вышки на земле: от основания влево (контейнер стоит справа)
        val tipX = tc.tx - w * 0.21f
        val tipY = baseY + 5f * u
        shadowPath.moveTo(tc.tx - 8f * u, baseY - 1.5f * u)
        shadowPath.lineTo(tipX, tipY - 1.2f * u)
        shadowPath.lineTo(tipX - 3f * u, tipY + 0.6f * u)
        shadowPath.lineTo(tc.tx + 8f * u, baseY + 3.5f * u)
        shadowPath.close()
        shadowBrush = Brush.linearGradient(
            0f to Color.Black.copy(alpha = 0.42f),
            0.55f to Color.Black.copy(alpha = 0.16f),
            1f to Color.Transparent,
            start = Offset(tc.tx, baseY), end = Offset(tipX, tipY)
        )
        // дымка у основания: круглая кисть радиуса 100 px, растягивается масштабом
        hazeTeal = Brush.radialGradient(
            0f to TwGroundGlow.copy(alpha = 0.55f),
            0.6f to TwGroundGlow.copy(alpha = 0.18f),
            1f to Color.Transparent,
            center = Offset.Zero, radius = 100f
        )
        hazeMint = Brush.radialGradient(
            0f to Color(0xFF9CFFE4).copy(alpha = 0.60f),
            0.6f to Color(0xFF00E8A8).copy(alpha = 0.16f),
            1f to Color.Transparent,
            center = Offset.Zero, radius = 100f
        )
        // ночная вуаль: по краям сцены прозрачная, чтобы не было шва
        nightBrush = Brush.verticalGradient(
            0f to Color.Transparent,
            0.16f to NightInk.copy(alpha = 0.75f),
            0.84f to NightInk.copy(alpha = 0.75f),
            1f to Color.Transparent,
            startY = 0f, endY = h
        )
        for (i in 0 until STAR_N) {
            starX[i] = w * hash01(i * 7 + 1)
            starY[i] = h * 0.04f + h * 0.46f * hash01(i * 7 + 2)
            starP[i] = hash01(i * 7 + 3) * 6.2831855f
        }
    }
}

/** Дешёвый детерминированный «случайный» 0..1 из целого. */
private fun hash01(n: Int): Float {
    var x = n * -1640531535
    x = x xor (x ushr 15)
    x *= 0x2C1B3C6D
    x = x xor (x ushr 12)
    x *= 0x297A2D39
    x = x xor (x ushr 15)
    return (x and 0xFFFFFF) / 16777216f
}

private fun mixF(a: Float, b: Float, t: Float): Float = a + (b - a) * t

/**
 * Степень «ночи» 0..1 по часам: ночь с 21:00 до 05:00, вечерний переход 18:00–21:00, утренний 05:00–07:00.
 * Вызывается раз в минуту, не в кадре.
 */
private fun nightAmount(): Float {
    val t = java.time.LocalTime.now()
    val h = t.hour + t.minute / 60f
    return when {
        h >= 21f || h < 5f -> 1f
        h >= 18f -> smooth01((h - 18f) / 3f)
        h >= 5f && h < 7f -> 1f - smooth01((h - 5f) / 2f)
        else -> 0f
    }
}

/**
 * Число секторов вышки. Android его не сообщает, поэтому оценка по номеру сектора в Cell ID (младший байт
 * у LTE/5G): последняя цифра 4–6 — шестисекторная площадка, иначе три сектора.
 */
private fun sectorCountOf(s: CellSnapshot?): Int {
    val cid = s?.cidNum ?: return 3
    if (!(s.tech.startsWith("LTE") || s.tech.startsWith("5G"))) return 3
    val d = (cid and 0xFFL).toInt() % 10
    return if (d in 4..6) 6 else 3
}

/** Обслуживающий сектор по PCI: у площадки из 3 (или 6) секторов PCI mod 3 (mod 6) различает сектора. */
private fun servingSectorOf(s: CellSnapshot?, sectors: Int): Int {
    val pci = s?.pci?.toIntOrNull() ?: return 0
    return pci % sectors
}

/**
 * Огибающая «наведения» антенн на телефон по циклу 6 с: 1 — секторы развёрнуты на телефон (передача и приём),
 * после приёма плавно отпускают и вращаются вместе с вышкой, к концу цикла снова наводятся. Значения на
 * концах цикла равны — петля без рывка.
 */
private fun steerEnv(ms: Float): Float = when {
    ms < 2300f -> 1f
    ms < 3400f -> 1f - smooth01((ms - 2300f) / 1100f)
    ms < 5200f -> 0f
    else -> smooth01((ms - 5200f) / 800f)
}

/** Азимут сектора [k] из [n]: базовое положение + вращение вышки (ослабляется при наведении) + доворот на телефон. */
private fun antAng(tc: TowerCache, k: Int): Float =
    TW_PI / 6f + k * (2f * TW_PI / tc.sN) + (1f - tc.sW) * tc.sS + tc.sW * tc.sLock

/** Небольшой поворот барабана РРЛ «посмотреть по сторонам»: у каждого своя отмашка раз за цикл. */
private fun dishScan(m: Int, ms: Float): Float {
    val p = (ms / SOTA_PERIOD_MS + m * 0.173f) % 1f
    val a = smooth01((p - 0.08f) / 0.14f) * (1f - smooth01((p - 0.30f) / 0.14f))
    return a * 0.55f * (if ((m and 1) == 0) 1f else -1f)
}

/** Ночное небо: тёмная вуаль и мерцающие звёзды (только при заметной ночи). */
private fun DrawScope.drawNightBackdrop(fx: TowerFx, night: Float, blink: Float, u: Float) {
    if (night < 0.02f) return
    drawRect(fx.nightBrush, alpha = 0.62f * night)
    for (i in 0 until STAR_N) {
        val tw = 0.45f + 0.55f * (0.5f + 0.5f * sin(blink * 6.2831855f * (1f + (i % 3)) + fx.starP[i]))
        val r = (0.55f + 0.5f * hash01(i * 7 + 4)) * u
        drawCircle(Color.White.copy(alpha = 0.55f * tw * night), r, Offset(fx.starX[i], fx.starY[i]))
    }
}

/**
 * Низкий светящийся туман у фундамента: три дрейфующих пятна. При хорошем сигнале плотнее и мятнее,
 * ночью ярче. [front] — только ближнее пятно (после постамента), иначе два дальних.
 */
private fun DrawScope.drawBaseHaze(tc: TowerCache, fx: TowerFx, ms: Float, q: Float, front: Boolean) {
    val u = tc.u
    val baseY = tc.ground + tc.pedH
    val cyc = ms / SOTA_PERIOD_MS * 6.2831855f
    val dens = (0.10f + 0.26f * q) * (1f + 0.85f * tc.night)
    val j0 = if (front) 2 else 0
    val j1 = if (front) 2 else 1
    for (j in j0..j1) {
        val dx = sin(cyc * (1 + (j and 1)) + j * 2.1f) * tc.pedHalf * (0.9f + 0.25f * j)
        val rx = tc.pedHalf * (2.1f + 0.45f * j)
        val ry = rx * 0.17f
        val cy = baseY + (if (front) 2.5f * u else -0.5f * u) + cos(cyc + j * 1.3f) * 1.6f * u
        val a = (dens * (if (front) 0.75f else 1f)).coerceIn(0f, 1f)
        translate(tc.tx + dx, cy) {
            scale(rx / 100f, ry / 100f, Offset.Zero) {
                drawCircle(fx.hazeTeal, 100f, Offset.Zero, alpha = a)
                if (q > 0.45f) drawCircle(fx.hazeMint, 100f, Offset.Zero, alpha = a * (q - 0.45f) / 0.55f * 0.8f)
            }
        }
    }
}

/** Длинная мягкая тень вышки на земле и отражения маяка и барабанов в «стеклянном» полу сцены. */
private fun DrawScope.drawFloorFx(
    tc: TowerCache, fx: TowerFx, ms: Float, headAng: Float, beaconA: Float, flashM: Int, rf: Float
) {
    val u = tc.u
    val baseY = tc.ground + tc.pedH
    drawPath(fx.shadowPath, fx.shadowBrush, alpha = 0.9f - 0.35f * tc.night)
    // отражение маяка: вытянутое пятно и тонкий след от основания
    val hb = baseY - tc.beacon.y
    val yb = (baseY + hb * REFL_K).coerceAtMost(size.height - 4f * u)
    drawLine(
        TwBeaconBlue.copy(alpha = 0.10f * beaconA), Offset(tc.tx, baseY + 2f * u), Offset(tc.tx, yb),
        strokeWidth = 1.4f * u, cap = StrokeCap.Round
    )
    translate(tc.tx, yb) {
        scale(0.55f, 0.30f, Offset.Zero) {
            drawCircle(tc.beaconGlow, 28f * u, Offset.Zero, alpha = (0.55f * beaconA).coerceIn(0f, 1f))
        }
    }
    // отражения барабанов: маленькие светлые овалы, сдвинутые по азимуту вместе с вращением
    val deckTop = tc.topY - 3f * u
    for (m in 0..5) {
        val ang = headAng + m * (TW_PI / 3f) + dishScan(m, ms)
        val even = (m and 1) == 0
        val arm = if (even) 13.5f * u else 12.5f * u
        val hd = baseY - (deckTop - (if (even) 10f * u else 26f * u))
        val x = tc.tx + arm * sin(ang)
        val y = (baseY + hd * REFL_K).coerceAtMost(size.height - 3f * u)
        val vis = 0.10f + 0.07f * (0.5f + 0.5f * cos(ang))
        val a = if (m == flashM) (vis + 0.45f * rf).coerceAtMost(0.8f) else vis
        val col = if (m == flashM && rf > 0.05f) DishFlash else DishWhite
        drawOval(col.copy(alpha = a), Offset(x - 3.4f * u, y - 0.9f * u), Size(6.8f * u, 1.8f * u))
    }
}

/**
 * 5G: поясок из узких панелей massive MIMO вокруг верхушки под секторными антеннами. Появляется плавно ([amt] 0..1,
 * растёт в высоту и проявляется), вращается с вышкой, ячейки панелей бегут «электронным лучом».
 */
private fun DrawScope.drawMimo(tc: TowerCache, headAng: Float, blink: Float, amt: Float, front: Boolean, send: Float) {
    if (amt < 0.02f) return
    val u = tc.u
    val yc = tc.topY + 24f * u
    val f = (yc - tc.topY) / (tc.ground - tc.topY)
    val r = (tc.tw + (tc.bw - tc.tw) * f) * TW_SQRT2 + 3.6f * u
    val hP = 12f * u * (0.35f + 0.65f * amt)
    val side = if (front) 1f else 0.55f
    for (j in 0 until MIMO_N) {
        val a = headAng + TW_PI / MIMO_N + j * (2f * TW_PI / MIMO_N)
        val c = cos(a)
        if ((c >= 0f) != front) continue
        val x = tc.tx + r * sin(a) * (1f + tc.pk * r * c)
        val y = yc + r * c * TW_TILT
        val pw = 0.9f * u + 2.3f * u * abs(c)
        val al = (amt * side * tc.fFlick).coerceIn(0f, 1f)
        drawRoundRect(
            Color(0xFF232A33).copy(alpha = al), Offset(x - pw / 2f - 0.5f * u, y - hP / 2f - 0.5f * u),
            Size(pw + 1f * u, hP + 1f * u), CornerRadius(1f * u)
        )
        drawRoundRect(
            Color(0xFFC9D4E0).copy(alpha = al), Offset(x - pw / 2f, y - hP / 2f), Size(pw, hP), CornerRadius(0.8f * u)
        )
        for (n in 0..3) {
            val run = 0.5f + 0.5f * sin(blink * 12.566371f - n * 0.95f + j * 0.7f)
            val lit = (0.25f + 0.75f * run * run + 0.6f * send).coerceIn(0f, 1f)
            drawRect(
                MimoViolet.copy(alpha = (0.35f + 0.65f * lit) * al),
                Offset(x - pw * 0.30f, y - hP / 2f + hP * (0.08f + 0.23f * n)),
                Size(pw * 0.60f, hP * 0.15f)
            )
        }
        drawLine(
            Color.White.copy(alpha = 0.45f * al), Offset(x - pw / 2f + 0.3f * u, y - hP / 2f + 0.5f * u),
            Offset(x - pw / 2f + 0.3f * u, y + hP / 2f - 0.5f * u), strokeWidth = 0.5f * u
        )
    }
}

/** Точка вдоль канала шахты [c] на отметке [pos] (0 — верх, TW_N − 1 — низ): интерполяция по проекциям. */
private fun shaftX(tc: TowerCache, c: Int, pos: Float): Float {
    val seg = pos.toInt().coerceIn(0, TW_N - 2)
    val i = c * TW_N + seg
    return tc.shX[i] + (tc.shX[i + 1] - tc.shX[i]) * (pos - seg)
}

private fun shaftY(tc: TowerCache, c: Int, pos: Float): Float {
    val seg = pos.toInt().coerceIn(0, TW_N - 2)
    val i = c * TW_N + seg
    return tc.shY[i] + (tc.shY[i + 1] - tc.shY[i]) * (pos - seg)
}

private fun shaftDepth(tc: TowerCache, c: Int, pos: Float): Float {
    val seg = pos.toInt().coerceIn(0, TW_N - 2)
    return (0.65f + 0.9f * tc.shZ[c * TW_N + seg]).coerceIn(0.35f, 1f)
}

/** Верх громоотвода (m = 0) или верх панельной антенны m − 1 (m = 1..sN): координаты и видимость (дальние тусклее). */
private fun antTopX(tc: TowerCache, m: Int): Float {
    if (m == 0) return tc.tx
    val ang = antAng(tc, m - 1)
    val rp = tc.tw * TW_SQRT2 + 3f * tc.u
    return tc.tx + rp * sin(ang) * (1f + tc.pk * rp * cos(ang))
}

private fun antTopY(tc: TowerCache, m: Int): Float {
    if (m == 0) return tc.spireTop - 1f * tc.u
    val ang = antAng(tc, m - 1)
    val rp = tc.tw * TW_SQRT2 + 3f * tc.u
    return tc.topY + 8f * tc.u + rp * cos(ang) * TW_TILT - 7.5f * tc.u
}

private fun antTopVis(tc: TowerCache, m: Int): Float =
    if (m == 0 || cos(antAng(tc, m - 1)) >= 0f) 1f else 0.6f

private const val CABLE_PKTS = 3        // пакетов на каждый фидер
private const val CABLE_TRAIL = 6       // звеньев светящегося следа

/**
 * Электричество по фидерам: яркие светящиеся пакеты со следом бегут вверх к антеннам, а между проводами
 * иногда проскакивает дуга. При передаче в сторону телефона ([TowerCache.cBoost]) всё быстрее, ярче и дуги чаще.
 */
private fun DrawScope.drawShaftPulses(tc: TowerCache) {
    if (tc.cAmt < 0.02f) return
    val u = tc.u
    val nSeg = (TW_N - 1).toFloat()
    val boost = tc.cBoost
    val amt = tc.cAmt.coerceIn(0f, 1f)
    val gain = (0.80f + 0.55f * boost) * amt * tc.fFlick
    for (c in 2..4) {
        val col = CABLE_PULSE[c - 2]
        for (p in 0 until CABLE_PKTS) {
            val s = (tc.cPh + p / CABLE_PKTS.toFloat() + (c - 2) * 0.21f) % 1f
            // у краёв пути пакет плавно появляется и гаснет, посередине горит ровно
            val env = smooth01(s / 0.10f) * smooth01((1f - s) / 0.10f)
            if (env < 0.02f) continue
            val head = (1f - s) * nSeg
            val hv = shaftDepth(tc, c, head)
            var px = shaftX(tc, c, head)
            var py = shaftY(tc, c, head)
            // след: звенья позади головы (ниже по кабелю), яркость и толщина падают к хвосту
            for (j in 1..CABLE_TRAIL) {
                val pos = head + j * 0.13f
                if (pos > nSeg) break
                val qx = shaftX(tc, c, pos)
                val qy = shaftY(tc, c, pos)
                val f = 1f - j / (CABLE_TRAIL + 1f)
                val a = (f * f * 0.85f * env * gain * hv).coerceIn(0f, 1f)
                drawLine(col.copy(alpha = a), Offset(px, py), Offset(qx, qy), strokeWidth = (0.9f + 2.3f * f) * u, cap = StrokeCap.Round, blendMode = BlendMode.Plus)
                px = qx
                py = qy
            }
            val hx = shaftX(tc, c, head)
            val hy = shaftY(tc, c, head)
            val e = (env * gain * hv).coerceIn(0f, 1f)
            drawCircle(col.copy(alpha = 0.34f * e), (5.4f + 1.8f * boost) * u, Offset(hx, hy), blendMode = BlendMode.Plus)
            drawCircle(col.copy(alpha = 0.75f * e), 2.6f * u, Offset(hx, hy), blendMode = BlendMode.Plus)
            drawCircle(Color.White.copy(alpha = 0.95f * e), 1.3f * u, Offset(hx, hy))
        }
    }
    // дуга между двумя фидерами: короткая ломаная вспышка в случайном месте шахты
    val slotF = tc.flowT * (3.2f + 2.4f * boost)
    val slot = slotF.toInt()
    val ph = slotF - slot
    if (ph < 0.42f && hash01(slot * 11 + 5) < 0.22f + 0.45f * boost) {
        val pair = (hash01(slot * 11 + 7) * 3f).toInt().coerceIn(0, 2)
        val c0 = if (pair == 2) 2 else pair + 2
        val c1 = if (pair == 0) 3 else 4
        val pos = nSeg * (0.12f + 0.76f * hash01(slot * 11 + 6))
        val ax = shaftX(tc, c0, pos)
        val ay = shaftY(tc, c0, pos)
        val bx = shaftX(tc, c1, pos)
        val byy = shaftY(tc, c1, pos)
        val fade = (1f - ph / 0.42f) * (if (ph in 0.14f..0.20f) 0.4f else 1f) * amt * tc.fFlick
        val nx = -(byy - ay)
        val ny = bx - ax
        val nl = sqrt(nx * nx + ny * ny).coerceAtLeast(1f)
        val col = CABLE_PULSE[(slot and 1) + 1]
        var lx = ax
        var ly = ay
        for (sgm in 1..5) {
            val f = sgm / 5f
            val jit = if (sgm == 5) 0f else (hash01(slot * 19 + sgm) - 0.5f) * 7f * u
            val qx = ax + (bx - ax) * f + nx / nl * jit
            val qy = ay + (byy - ay) * f + ny / nl * jit
            drawLine(col.copy(alpha = 0.55f * fade), Offset(lx, ly), Offset(qx, qy), strokeWidth = 3.6f * u, cap = StrokeCap.Round, blendMode = BlendMode.Plus)
            drawLine(Color.White.copy(alpha = 0.95f * fade), Offset(lx, ly), Offset(qx, qy), strokeWidth = 1.1f * u, cap = StrokeCap.Round)
            lx = qx
            ly = qy
        }
        drawCircle(col.copy(alpha = 0.55f * fade), 4.2f * u, Offset(ax, ay), blendMode = BlendMode.Plus)
        drawCircle(col.copy(alpha = 0.55f * fade), 4.2f * u, Offset(bx, byy), blendMode = BlendMode.Plus)
    }
}

private val ElmoGlow = Color(0xFF3FA9FF)
private val ElmoCore = Color(0xFFD9F1FF)

/** Ломаный разряд из [x0, y0] в [x1, y1]: [segs] звеньев с боковым разбросом [jit]; [seed] делает каждый разряд своим. */
private fun DrawScope.drawBolt(
    x0: Float, y0: Float, x1: Float, y1: Float, seed: Int, segs: Int, jit: Float,
    glowW: Float, coreW: Float, glow: Color, core: Color, fade: Float
) {
    val nx = -(y1 - y0)
    val ny = x1 - x0
    val nl = sqrt(nx * nx + ny * ny).coerceAtLeast(1f)
    var px = x0
    var py = y0
    for (s in 1..segs) {
        val f = s / segs.toFloat()
        val j = if (s == segs) 0f else (hash01(seed * 17 + s) - 0.5f) * 2f * jit
        val qx = x0 + (x1 - x0) * f + nx / nl * j
        val qy = y0 + (y1 - y0) * f + ny / nl * j
        drawLine(glow.copy(alpha = 0.40f * fade), Offset(px, py), Offset(qx, qy), strokeWidth = glowW, cap = StrokeCap.Round, blendMode = BlendMode.Plus)
        drawLine(core.copy(alpha = 0.95f * fade), Offset(px, py), Offset(qx, qy), strokeWidth = coreW, cap = StrokeCap.Round)
        px = qx
        py = qy
    }
}

/**
 * Молнии и искры всегда. Хороший сигнал: редкие маленькие голубые искры на громоотводе и антеннах (огни Эльма)
 * и совсем редкие тонкие разряды. Чем слабее сигнал (и в грозу), тем чаще и крупнее ломаные разряды вокруг верхушки,
 * иногда они бьют в громоотвод. Каждый новый разряд отмечается в [TowerCache.sparkSeq]: по нему играет треск.
 */
private fun DrawScope.drawSparks(tc: TowerCache, flowT: Float, q: Float) {
    val u = tc.u
    val weak = max(((0.80f - q) / 0.80f).coerceIn(0f, 1f), 0.75f * tc.storm)
    val fl = tc.fFlick
    val cx = tc.tx
    val cy = tc.topY - 21f * u

    // ---- огни Эльма: точки на кончике громоотвода и на верхушках антенн ----
    val big = 1f + 0.5f * weak
    for (m in 0..tc.sN) {
        val ex = antTopX(tc, m)
        val ey = antTopY(tc, m)
        val vis = antTopVis(tc, m)
        val slotF = flowT * 5.5f + m * 0.37f
        val slot = slotF.toInt()
        val ph = slotF - slot
        if (ph > 0.60f) continue
        if (hash01(slot * 13 + m * 101 + 7) > (if (m == 0) 0.16f else 0.10f)) continue
        if (tc.elmoSlot[m] != slot) {
            tc.elmoSlot[m] = slot
            tc.sparkSeq++
            tc.sparkKind = 0
            tc.sparkStrength = 0.30f + 0.2f * weak
        }
        val fade = (1f - ph / 0.60f) * (if (ph in 0.22f..0.32f) 0.45f else 1f) * vis * fl
        val rays = 3 + (hash01(slot * 5 + m) * 2.99f).toInt()
        for (r in 0 until rays) {
            // лучи только вверх и в стороны: от −160° до −20° (вверх по экрану)
            val a = (-2.79f + 2.44f * hash01(slot * 23 + m * 7 + r))
            val len = (3.0f + 4.5f * hash01(slot * 29 + m * 11 + r)) * u * big
            val x1 = ex + cos(a) * len
            val y1 = ey + sin(a) * len
            drawBolt(ex, ey, x1, y1, slot * 3 + m * 5 + r, 2, 1.2f * u, 2.6f * u, 0.8f * u, ElmoGlow, ElmoCore, fade)
        }
        drawCircle(ElmoGlow.copy(alpha = 0.55f * fade), 3.6f * u * big, Offset(ex, ey), blendMode = BlendMode.Plus)
        drawCircle(Color.White.copy(alpha = 0.90f * fade), 1.1f * u, Offset(ex, ey))
    }

    // ---- ломаные разряды вокруг верхушки: всегда; при хорошем сигнале тонкие и редкие, при слабом и в грозу крупные и частые ----
    val pBolt = 0.06f + 0.60f * weak * (0.35f + 0.65f * weak)
    val slotF = flowT / 0.22f
    val slot = slotF.toInt()
    val ph = slotF - slot
    if (ph > 0.55f) return
    val fade = (1f - ph / 0.55f) * (if (ph in 0.20f..0.30f) 0.35f else 1f) * fl
    val nb = if (weak > 0.6f) 2 else 1
    var any = false
    for (b in 0 until nb) {
        val sd = slot * 7 + b * 131
        if (hash01(sd + 1) > pBolt) continue
        any = true
        val rr = (16f + 18f * hash01(sd + 2)) * u * (0.7f + 0.6f * weak)
        val dir = if (hash01(sd + 3) > 0.5f) 1f else -1f
        val a0 = hash01(sd + 4) * 6.2831855f
        val a1 = a0 + dir * (0.7f + 0.9f * hash01(sd + 5))
        val sx0 = cx + rr * cos(a0)
        val sy0 = cy + rr * sin(a0) * 0.8f
        // часть разрядов бьёт в громоотвод
        val toRod = hash01(sd + 6) < 0.40f
        val ex = if (toRod) cx else cx + rr * cos(a1)
        val ey = if (toRod) tc.spireTop else cy + rr * sin(a1) * 0.8f
        val segs = if (weak > 0.5f) 6 else 4
        val gw = (2.4f + 2.8f * weak) * u
        drawBolt(sx0, sy0, ex, ey, sd, segs, (6f + 6f * weak) * u, gw, (0.8f + 0.6f * weak) * u, SparkGlow, SparkCore, fade)
        // боковая ветка из середины разряда
        if (weak > 0.45f && hash01(sd + 8) < 0.6f) {
            val mx = (sx0 + ex) / 2f
            val my = (sy0 + ey) / 2f
            val ba = hash01(sd + 9) * 6.2831855f
            drawBolt(mx, my, mx + cos(ba) * 11f * u, my + sin(ba) * 11f * u, sd + 40, 3, 4f * u, gw * 0.7f, 0.8f * u, SparkGlow, SparkCore, fade * 0.8f)
        }
        drawCircle(SparkGlow.copy(alpha = 0.45f * fade), 5f * u, Offset(ex, ey), blendMode = BlendMode.Plus)
        drawCircle(Color.White.copy(alpha = 0.85f * fade), 1.3f * u, Offset(ex, ey))
    }
    if (any) {
        if (tc.boltSlot != slot) {
            tc.boltSlot = slot
            tc.sparkSeq++
            tc.sparkKind = 1
            tc.sparkStrength = 0.25f + 0.75f * weak
        }
        // вспышка: на мгновение подсвечивается вся верхушка
        drawCircle(SparkGlow.copy(alpha = 0.06f * fade + 0.12f * fade * weak), 30f * u, Offset(cx, cy), blendMode = BlendMode.Plus)
    }
}

/**
 * Погода поверх сцены: туман (медленные облака и вуаль), дождь (косые штрихи), снег (хлопья с покачиванием)
 * и изморозь на громоотводе и антеннах (маленькие мерцающие кристаллы). Число штрихов растёт с силой осадков.
 */
private fun DrawScope.drawWeather(tc: TowerCache, live: TowerLive, flowT: Float) {
    val u = tc.u
    val w = size.width
    val h = size.height
    val fog = live.fog
    if (fog > 0.02f) {
        drawRect(Color(0xFFCFD8E3).copy(alpha = 0.10f * fog), Offset(0f, h * 0.30f), Size(w, h * 0.70f))
        for (i in 0..3) {
            val x = ((flowT * (6f + 3f * i) + i * w * 0.37f) % (w * 1.5f)) - w * 0.25f
            val y = h * (0.52f + 0.11f * i)
            drawOval(Color(0xFFDCE4EE).copy(alpha = 0.11f * fog), Offset(x - w * 0.30f, y - h * 0.06f), Size(w * 0.60f, h * 0.12f))
        }
    }
    val rain = live.rain
    if (rain > 0.02f) {
        val n = (12 + 48 * rain).toInt()
        val col = Color(0xFFBFE3FF).copy(alpha = 0.18f + 0.30f * rain)
        for (i in 0 until n) {
            val x0 = w * hash01(i * 3 + 1)
            val ph = (flowT * (1.1f + 0.8f * hash01(i * 3 + 5)) + hash01(i * 3 + 2)) % 1f
            val y0 = ph * h * 1.1f - h * 0.05f
            val len = (7f + 9f * hash01(i * 3 + 3)) * u
            drawLine(col, Offset(x0, y0), Offset(x0 - len * 0.22f, y0 + len), strokeWidth = 0.9f * u, cap = StrokeCap.Round)
        }
    }
    val snow = live.snow
    if (snow > 0.02f) {
        val n = (10 + 34 * snow).toInt()
        for (i in 0 until n) {
            val ph = (flowT * (0.22f + 0.18f * hash01(i * 3 + 5)) + hash01(i * 3 + 2)) % 1f
            val x0 = w * hash01(i * 3 + 1) + sin(flowT * (0.8f + hash01(i * 3 + 4)) + i) * 6f * u
            val y0 = ph * h * 1.1f - h * 0.05f
            drawCircle(Color.White.copy(alpha = 0.45f + 0.4f * hash01(i * 3 + 3)), (1.0f + 1.2f * hash01(i * 3 + 6)) * u, Offset(x0, y0))
        }
    }
    val frost = live.frost
    if (frost > 0.02f) {
        for (m in 0..tc.sN) {
            val x = antTopX(tc, m)
            val y = antTopY(tc, m)
            val tw = 0.65f + 0.35f * sin(flowT * 2.2f + m * 1.7f)
            val a = (0.85f * frost * tw * antTopVis(tc, m)).coerceIn(0f, 1f)
            val len = (2.4f + 1.4f * frost) * u
            for (k in 0..2) {
                val ang = k * 1.0471976f + 0.3f
                drawLine(
                    Color(0xFFDFF4FF).copy(alpha = a), Offset(x - cos(ang) * len, y - sin(ang) * len),
                    Offset(x + cos(ang) * len, y + sin(ang) * len), strokeWidth = 0.9f * u, cap = StrokeCap.Round
                )
            }
            drawCircle(Color.White.copy(alpha = 0.55f * a), 1.0f * u, Offset(x, y))
        }
    }
}

/** «Моргание» вышки при сбое сети: [fa] идёт 0 → 1; сначала тёмный провал, потом частые вспышки и плавный возврат. */
private fun flickOf(fa: Float): Float {
    if (fa >= 1f) return 1f
    val sq = if (sin(fa * 58f) > 0.1f) 1f else 0.08f
    return mixF(sq, 1f, smooth01((fa - 0.78f) / 0.22f))
}

/** Объёмный узел фермы: тень, выпуклая пластина с бликом и три болта (тёмное кольцо + светлая шляпка). */
private fun DrawScope.drawNode(tc: TowerCache, x: Float, y: Float, sc: Float, ll: Float, vis: Float, gl: Float) {
    val u = tc.u
    val r = 3.1f * u * sc
    drawCircle(TwBronzeDeep.copy(alpha = 0.90f * vis), r + 0.5f * u, Offset(x + 0.3f * u, y + 0.5f * u))
    drawCircle(lerp(TwBronze, TwGoldHi, ll).copy(alpha = vis), r, Offset(x, y))
    drawCircle(lerp(TwGold, TwGoldPale, ll).copy(alpha = 0.85f * vis), r * 0.62f, Offset(x - 0.35f * u, y - 0.4f * u))
    for (b in 0..2) {
        val bx = x + BOLT_C[b] * r * 0.62f
        val by = y + BOLT_S[b] * r * 0.62f
        drawCircle(TwBronzeDeep.copy(alpha = 0.90f * vis), 0.74f * u * sc, Offset(bx, by + 0.15f * u))
        drawCircle(TwGoldHi.copy(alpha = vis), 0.48f * u * sc, Offset(bx - 0.08f * u, by - 0.1f * u))
    }
    if (gl > 0.04f) drawCircle(Color.White.copy(alpha = (0.75f * gl * vis).coerceIn(0f, 1f)), r * 0.9f, Offset(x, y))
}

/** Небольшой помощник: подмешивает цвет неона в белый core волны (чтобы край не был «стерильно белым»). */
private fun Color.compositeOverColor(base: Color, a: Float): Color =
    androidx.compose.ui.graphics.lerp(this, base, 0.35f).copy(alpha = (alpha * (0.6f + 0.4f * a)).coerceIn(0f, 1f))
