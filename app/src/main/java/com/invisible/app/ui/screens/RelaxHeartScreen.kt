package com.invisible.app.ui.screens

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.invisible.app.IdleClock
import com.invisible.app.ui.theme.CaptionStyle
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/** Пульс по камере: палец на объективе, вспышка светит, яркость кадра колеблется в такт сердцу. */
private class PulseCamera(private val context: Context) {
    @Volatile var finger = false
    @Volatile var bpm = 0
    @Volatile var beats = 0
    @Volatile var failed = false
    /** Последние значения сигнала для живой кривой на экране. */
    val wave = FloatArray(120)
    @Volatile var waveAt = 0

    private var thread: HandlerThread? = null
    private var device: CameraDevice? = null
    private var reader: ImageReader? = null

    private var slow = 0f
    private var fast = 0f
    private var amp = 0f
    private var prev = 0f
    private var lastBeat = 0L
    private var fingerSince = 0L
    private val gaps = ArrayDeque<Long>()

    @SuppressLint("MissingPermission")
    fun start() {
        stop()
        failed = false
        runCatching {
            val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val id = manager.cameraIdList.first {
                val c = manager.getCameraCharacteristics(it)
                c.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK &&
                    c.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
            val size = manager.getCameraCharacteristics(id)
                .get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)!!
                .getOutputSizes(ImageFormat.YUV_420_888)
                .filter { it.width >= 176 }
                .minBy { it.width * it.height }
            val t = HandlerThread("pulse").also { it.start() }
            thread = t
            val handler = Handler(t.looper)
            val r = ImageReader.newInstance(size.width, size.height, ImageFormat.YUV_420_888, 3)
            reader = r
            r.setOnImageAvailableListener({ src ->
                runCatching {
                    src.acquireLatestImage()?.use { img ->
                        val y = img.planes[0]
                        val v = img.planes[2]
                        // читаем центр кадра по строкам: у цветового канала пиксели идут через pixelStride,
                        // иначе V перемешивается с U и палец не распознаётся
                        var sy = 0L
                        var ny = 0
                        for (row in img.height / 4 until img.height * 3 / 4 step 3) {
                            for (col in img.width / 4 until img.width * 3 / 4 step 3) {
                                sy += y.buffer.get(row * y.rowStride + col * y.pixelStride).toInt() and 255
                                ny++
                            }
                        }
                        var sv = 0L
                        var nv = 0
                        for (row in img.height / 8 until img.height * 3 / 8 step 2) {
                            for (col in img.width / 8 until img.width * 3 / 8 step 2) {
                                sv += v.buffer.get(row * v.rowStride + col * v.pixelStride).toInt() and 255
                                nv++
                            }
                        }
                        sample(sy.toFloat() / ny, sv.toFloat() / nv, img.timestamp / 1_000_000L)
                    }
                }
            }, handler)
            manager.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    device = camera
                    runCatching {
                        val request = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                            addTarget(r.surface)
                            set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                            set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_TORCH)
                        }.build()
                        camera.createCaptureSession(
                            SessionConfiguration(
                                SessionConfiguration.SESSION_REGULAR,
                                listOf(OutputConfiguration(r.surface)),
                                { handler.post(it) },
                                object : CameraCaptureSession.StateCallback() {
                                    override fun onConfigured(session: CameraCaptureSession) {
                                        runCatching { session.setRepeatingRequest(request, null, handler) }
                                    }
                                    override fun onConfigureFailed(session: CameraCaptureSession) { failed = true }
                                }
                            )
                        )
                    }.onFailure { failed = true }
                }
                override fun onDisconnected(camera: CameraDevice) { camera.close() }
                override fun onError(camera: CameraDevice, error: Int) { failed = true; camera.close() }
            }, handler)
        }.onFailure { failed = true }
    }

    private fun sample(luma: Float, red: Float, ms: Long) {
        // палец на объективе: кадр насыщенно красный
        val on = red > 148f && luma > 8f
        if (!on) {
            finger = false
            bpm = 0
            gaps.clear()
            fingerSince = 0L
            return
        }
        if (fingerSince == 0L) {
            fingerSince = ms
            slow = luma
            fast = luma
            amp = 0f
            prev = 0f
        }
        finger = true
        slow += (luma - slow) * 0.05f
        fast += (luma - fast) * 0.35f
        val x = slow - fast // удар сердца: крови больше, света меньше
        amp = maxOf(amp * 0.97f, x)
        val level = amp * 0.4f
        if (ms - fingerSince > 1500 && prev <= level && x > level && x > 0.04f && ms - lastBeat > 330) {
            val gap = ms - lastBeat
            lastBeat = ms
            beats++
            if (gap < 1500) {
                gaps.addLast(gap)
                if (gaps.size > 8) gaps.removeFirst()
                if (gaps.size >= 4) bpm = (60_000L / gaps.sorted()[gaps.size / 2]).toInt()
            }
        }
        prev = x
        wave[waveAt % wave.size] = x
        waveAt++
    }

    fun stop() {
        runCatching { device?.close() }
        runCatching { reader?.close() }
        thread?.quitSafely()
        device = null
        reader = null
        thread = null
        finger = false
        bpm = 0
        fingerSince = 0L
        gaps.clear()
    }
}

@Composable
fun RelaxHeartScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    val owner = LocalLifecycleOwner.current
    val camera = remember { PulseCamera(context.applicationContext) }
    var granted by remember {
        mutableStateOf(context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) { if (!granted) ask.launch(Manifest.permission.CAMERA) }

    LaunchedEffect(granted, owner) {
        if (!granted) return@LaunchedEffect
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            camera.start()
            try { awaitCancellation() } finally { camera.stop() }
        }
    }
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    val time = rememberRelaxTime()
    var finger by remember { mutableStateOf(false) }
    var bpm by remember { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf(false) }
    var calm by remember { mutableFloatStateOf(0f) }
    var beatAt by remember { mutableFloatStateOf(-10f) }

    LaunchedEffect(Unit) {
        var seen = 0
        var startBpm = 0
        var held = 0f
        while (true) {
            finger = camera.finger
            bpm = camera.bpm
            failed = camera.failed
            if (camera.beats != seen) {
                seen = camera.beats
                beatAt = time.value
            }
            if (finger && bpm > 0) {
                if (startBpm == 0) startBpm = bpm
                held += 0.03f
                IdleClock.extendHold(130_000L)
            } else if (!finger) {
                startBpm = 0
                held = 0f
            }
            // спокойствие: время без движения пальца и снижение пульса
            val drop = if (bpm > 0) ((startBpm - bpm) / 10f).coerceIn(0f, 1f) else 0f
            val target = (held / 90f + drop * 0.4f).coerceIn(0f, 1f)
            calm += (target - calm) * 0.02f
            delay(30)
        }
    }

    val accent = lerp(Color(0xFFFF2D55), Color(0xFF35C8FF), calm)
    RelaxFrame(title = "Сердце-солнце", onBack = onBack, accent = accent) {
        Canvas(Modifier.fillMaxSize()) {
            val t = time.value
            val c = Offset(size.width / 2f, size.height * 0.45f)
            val since = t - beatAt
            val kick = exp(-since * 6f)
            val base = size.width * 0.2f
            if (finger) {
                // живая кривая пульса
                val n = camera.wave.size
                val start = camera.waveAt
                var peak = 0.05f
                for (w in camera.wave) peak = maxOf(peak, kotlin.math.abs(w))
                var last = Offset.Zero
                for (i in 0 until n) {
                    val value = camera.wave[(start + i) % n] / peak
                    val p = Offset(size.width * i / (n - 1f), size.height * 0.68f - value * 34.dp.toPx())
                    if (i > 0) drawLine(accent, last, p, 2.dp.toPx(), StrokeCap.Round)
                    last = p
                }
            }
            val r = base * (1f + 0.18f * kick + 0.02f * sin(t * 1.3f))
            drawCircle(
                Brush.radialGradient(listOf(accent.copy(alpha = 0.55f + 0.3f * kick), Color.Transparent), c, r * 3f),
                r * 3f, c
            )
            for (i in 0 until 48) {
                val a = i * (2f * PI.toFloat() / 48f) + t * 0.08f
                val len = r * (0.35f + 0.3f * (0.5f + 0.5f * sin(i * 2.7f + t * 2f)) + 0.6f * kick)
                val d = Offset(cos(a), sin(a))
                drawLine(accent.copy(alpha = 0.55f), c + d * (r * 1.08f), c + d * (r * 1.08f + len), 2.dp.toPx(), StrokeCap.Round, blendMode = BlendMode.Plus)
            }
            drawCircle(Brush.radialGradient(listOf(Color.White, accent, accent.copy(alpha = 0.6f)), c, r), r, c)
            if (since < 1.2f) {
                drawCircle(accent.copy(alpha = 0.5f * (1f - since / 1.2f)), r + since * size.width * 0.5f, c, style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
            }
        }
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (bpm > 0) Text("$bpm", style = CaptionStyle.copy(color = Color.White, fontSize = 48.sp, fontWeight = FontWeight.Bold))
            Text(
                when {
                    !granted -> "нужен доступ к камере"
                    failed -> "камера не запустилась, выйдите и откройте снова"
                    !finger -> "прикройте пальцем заднюю камеру и вспышку, без нажима"
                    bpm == 0 -> "слушаю сердце, не двигайте пальцем…"
                    else -> "дышите медленно, солнце остывает"
                },
                style = CaptionStyle.copy(color = Color.White.copy(alpha = 0.75f), fontSize = 14.sp),
                textAlign = TextAlign.Center
            )
            if (!granted) RelaxButton("разрешить камеру", accent) { ask.launch(Manifest.permission.CAMERA) }
            Text("это игрушка для отдыха, не медицинский прибор", style = CaptionStyle.copy(color = Color.White.copy(alpha = 0.4f), fontSize = 11.sp))
        }
    }
}
