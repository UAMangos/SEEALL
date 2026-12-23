package com.invisible.app

import android.content.Context
import android.content.ContextWrapper
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import com.invisible.app.audio.AudioEngine
import com.invisible.app.audio.MusicPulse
import com.invisible.app.data.datastore.ScreensaverSettings
import com.invisible.app.data.datastore.Screensavers
import com.invisible.app.data.datastore.SettingsRepository
import com.invisible.app.ui.components.AmoledGuard
import com.invisible.app.ui.components.PulseDriver
import com.invisible.app.ui.navigation.AppNavGraph
import com.invisible.app.ui.screens.EffectScreensaver
import com.invisible.app.ui.screens.ScreensaverLauncher
import com.invisible.app.ui.screens.SplashScreen
import com.invisible.app.ui.screens.isFullScreenSaver
import com.invisible.app.ui.theme.BgVoid
import com.invisible.app.ui.theme.InvisibleTheme
import kotlinx.coroutines.delay
import kotlin.math.max

/**
 * Через сколько без касаний (всего) приложение перестаёт держать экран включённым: он гаснет сам.
 * Если заставки включены, срок автоматически продлевается так, чтобы не кончиться раньше запуска заставки
 * (см. [IdleClock.screenOffMs]); а когда заставка идёт, экран держится на весь её срок («Настройки → Заставки → сколько показывать»).
 * Через сколько заставка запускается, задаёт [ScreensaverSettings.startS].
 */
private const val SCREEN_OFF_MS = 120_000L

/** Запас между запуском заставки и концом 120-секундного таймера, чтобы они не сработали в один момент. */
private const val SAVER_MARGIN_MS = 5_000L

/** Счётчик возвратов приложения на экран: по его изменению музыка запускается заново. */
object AppLifecycle {
    var resumeCount by mutableIntStateOf(0)
}

/** Часы бездействия пользователя. [onHome] выставляет главный экран: заставка включается только на нём. */
object IdleClock {
    @Volatile
    var lastTouchMs: Long = SystemClock.elapsedRealtime()

    @Volatile
    var onHome: Boolean = false

    fun touch() {
        lastTouchMs = SystemClock.elapsedRealtime()
    }

    fun idleMs(): Long = SystemClock.elapsedRealtime() - lastTouchMs

    /**
     * Защита от гашения экрана: пока [holdScreenUntilMs] не наступил, таймер бездействия (120 с)
     * не снимает FLAG_KEEP_SCREEN_ON. Ставит IRadio на время полноэкранной заставки (5 минут).
     */
    @Volatile
    var holdScreenUntilMs: Long = 0L

    fun holdScreenFor(ms: Long) {
        holdScreenUntilMs = SystemClock.elapsedRealtime() + ms
    }

    fun releaseHold() {
        holdScreenUntilMs = 0L
    }

    /** Продлевает защиту не короче чем на [ms] от сейчас (не сокращает уже поставленную, например 5-минутную у IRadio). */
    fun extendHold(ms: Long) {
        holdScreenUntilMs = max(holdScreenUntilMs, SystemClock.elapsedRealtime() + ms)
    }

    /** Включена ли хотя бы одна заставка: если нет, таймер экрана остаётся прежним (120 с). Выставляет AppRoot. */
    @Volatile
    var saverEnabled: Boolean = false

    /** Сколько держать экран без касаний: 120 с, а при включённых заставках не меньше «когда запускать» + запас. */
    fun screenOffMs(): Long =
        if (saverEnabled) max(SCREEN_OFF_MS, ScreensaverSettings.startMs() + SAVER_MARGIN_MS) else SCREEN_OFF_MS

    fun holdRemainingMs(): Long = (holdScreenUntilMs - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
}

/**
 * Единственная Activity: заставка и навигация между экранами.
 *
 * Цикл бездействия:
 *  1) минута без касаний на главном экране -> заставка с ритмичной музыкой (шар пульсирует в такт);
 *  2) ещё минута -> приложение снимает «не гасить экран», музыка стихает, и телефон сам гасит
 *     и блокирует экран по обычным настройкам системы. Исключение: пока играет полноэкранная заставка
 *     IRadio (5 минут), [IdleClock.holdScreenUntilMs] откладывает гашение до конца защиты.
 */
class MainActivity : ComponentActivity() {

    private val handler = Handler(Looper.getMainLooper())
    private val releaseScreen = object : Runnable {
        override fun run() {
            // идёт защищённая 5-минутная заставка IRadio: откладываем гашение до конца защиты
            val hold = IdleClock.holdRemainingMs()
            if (hold > 0L) {
                handler.postDelayed(this, hold + 50L)
                return
            }
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            AudioEngine.silenceMusic()
        }
    }

    /** Держит экран включённым и заново отсчитывает время бездействия. */
    private fun keepAwake() {
        IdleClock.touch()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        handler.removeCallbacks(releaseScreen)
        handler.postDelayed(releaseScreen, IdleClock.screenOffMs())
    }

    /**
     * Заставка пошла: ставим «не гасить экран» и сразу прогоняем [releaseScreen]. Пока [IdleClock.holdScreenUntilMs]
     * не вышел, он сам переносится на конец защиты, поэтому 120-секундный таймер экран раньше срока не погасит.
     */
    fun holdAwake() {
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        handler.removeCallbacks(releaseScreen)
        handler.post(releaseScreen)
    }

    /** Срок заставки вышел: снимаем защиту, экран гаснет по обычным настройкам системы (флаг снимает [releaseScreen]). */
    fun releaseAwake() {
        IdleClock.releaseHold()
        handler.removeCallbacks(releaseScreen)
        handler.post(releaseScreen)
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        keepAwake()
    }

    /**
     * Просит у системы максимальную частоту обновления при текущем разрешении экрана
     * (Mi 11 Lite: 90 Гц, Galaxy S24: 120 Гц). Это подсказка: система может её снизить
     * (режим экономии энергии, перегрев, «Стандартная» частота в настройках экрана).
     */
    private fun requestMaxRefreshRate() {
        runCatching {
            val d = display ?: return
            val cur = d.mode
            val best = d.supportedModes
                .filter { it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight }
                .maxOfOrNull { it.refreshRate } ?: return
            val lp = window.attributes
            if (lp.preferredRefreshRate != best) {
                lp.preferredRefreshRate = best
                window.attributes = lp
            }
        }
    }

    override fun onResume() {
        super.onResume()
        requestMaxRefreshRate()
        keepAwake()
        AppLifecycle.resumeCount++
    }

    override fun onPause() {
        super.onPause()
        IdleClock.releaseHold()
        handler.removeCallbacks(releaseScreen)
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    override fun onStop() {
        super.onStop()
        // приложение ушло с экрана или экран погас: фоновая музыка не должна играть «в пустоту»
        AudioEngine.silenceMusic()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        AudioEngine.init(applicationContext)
        AudioEngine.warmUp()
        ScreensaverSettings.load(applicationContext)

        setContent {
            InvisibleTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = BgVoid
                ) {
                    com.invisible.app.ui.components.ProvideFrameClock { AppRoot() }
                    CrashReportDialog()
                }
            }
        }
    }
}

private enum class Stage { Splash, Main }

/** Ищет MainActivity под обёртками контекста (Compose отдаёт ContextWrapper). */
private fun Context.findMainActivity(): MainActivity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is MainActivity) return c
        c = c.baseContext
    }
    return null
}

@Composable
fun AppRoot() {
    var stage by remember { mutableStateOf(Stage.Splash) }
    var idle by remember { mutableStateOf(false) }

    // заставка по бездействию работает, только пока включена хотя бы одна в «Настройки → Заставка»
    val context = LocalContext.current
    val enabledFlow = remember { SettingsRepository.enabledScreensavers(context) }
    val enabledIds by enabledFlow.collectAsState(initial = listOf(Screensavers.PLASMA))
    var saverId by remember { mutableStateOf(Screensavers.PLASMA) }
    val activity = remember(context) { context.findMainActivity() }
    remember { ScreensaverSettings.load(context) }
    // после окончания срока заставка не запускается снова, пока пользователь не коснётся экрана (время касания, на котором остановились)
    val blockedTouchMs = remember { longArrayOf(-1L) }
    SideEffect { IdleClock.saverEnabled = enabledIds.isNotEmpty() }
    val pulseFlow = remember { SettingsRepository.isPulseEnabled(context) }
    val pulseOn by pulseFlow.collectAsState(initial = false)

    // плавный переход заставки в приложение
    Crossfade(targetState = stage, animationSpec = tween(900), label = "stage") { s ->
        when (s) {
            Stage.Splash -> SplashScreen(onFinished = {
                IdleClock.touch()
                stage = Stage.Main
            })

            Stage.Main -> {
                // минута без касаний на главном экране: включаем следующую заставку из выбранных
                // «когда запускать» берётся из настроек при каждой проверке: смена значения действует сразу
                LaunchedEffect(idle, enabledIds) {
                    if (!idle && enabledIds.isNotEmpty()) {
                        while (true) {
                            delay(1000L)
                            if (IdleClock.onHome && IdleClock.idleMs() >= ScreensaverSettings.startMs() &&
                                IdleClock.lastTouchMs != blockedTouchMs[0]
                            ) {
                                val next = Screensavers.pickNext(context, enabledIds)
                                if (next != null) {
                                    saverId = next
                                    idle = true
                                }
                                break
                            }
                        }
                    }
                }
                // «сколько показывать»: на весь срок экран не гаснет (120-секундный таймер откладывается), потом заставка
                // закрывается сама и экран гаснет по системным настройкам. «Разбитый экран» живёт по-прежнему, без таймеров.
                // Возврат в приложение (resumeCount) заново ставит защиту: onPause её снимает.
                LaunchedEffect(idle, saverId, AppLifecycle.resumeCount) {
                    if (idle && saverId != Screensavers.CRACK) {
                        val duration = ScreensaverSettings.durationMs()
                        IdleClock.extendHold(duration + 1_000L)
                        activity?.holdAwake()
                        delay(duration)
                        blockedTouchMs[0] = IdleClock.lastTouchMs
                        idle = false
                        activity?.releaseAwake()
                    }
                }
                // кнопка ▶ в настройках: запуск заставки сразу, не дожидаясь простоя
                val launchRequest = ScreensaverLauncher.request.value
                LaunchedEffect(launchRequest) {
                    if (launchRequest != null) {
                        ScreensaverLauncher.request.value = null
                        if (!idle) {
                            saverId = launchRequest
                            idle = true
                        }
                    }
                }
                val leaveSaver = {
                    IdleClock.touch()
                    IdleClock.releaseHold()
                    idle = false
                }
                if (idle && isFullScreenSaver(saverId)) {
                    // по бездействию играет музыка главного экрана, а не музыка заставки
                    LaunchedEffect(Unit) { AudioEngine.playHomeMusic() }
                    Box(Modifier.fillMaxSize().background(BgVoid)) {
                        // защита AMOLED: микро-дрейф и приглушение после нескольких минут
                        AmoledGuard { SplashScreen(idle = true, onFinished = leaveSaver) }
                    }
                } else {
                    // пульс: у плазменного шара свой ритм, у разбитого экрана пульса нет по замыслу
                    val pulseActive = idle && pulseOn && saverId != Screensavers.CRACK
                    PulseDriver(active = pulseActive)
                    Box(Modifier.fillMaxSize()) {
                        // главный экран под заставкой тоже слегка пульсирует в такт музыке
                        Box(
                            Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    if (pulseActive) {
                                        val k = 1f + 0.02f * MusicPulse.pulse.floatValue
                                        scaleX = k
                                        scaleY = k
                                    }
                                }
                        ) {
                            AppContent()
                        }
                        if (idle) EffectScreensaver(id = saverId, onExit = leaveSaver)
                    }
                }
            }
        }
    }
}

@Composable
fun AppContent() {
    AppNavGraph()
}
