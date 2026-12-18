package com.invisible.app.ui.screens

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Matrix
import android.graphics.RuntimeShader
import android.graphics.SurfaceTexture
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/*
 * Режим компаса «Аврора в AR».
 *
 *  - Камера (Camera2, без новых зависимостей) показывает реальный мир.
 *  - Поверх — AGSL-шейдер: две завесы северного сияния (циан/зелёный/пурпур, лучи, мерцание),
 *    закреплённые в пространстве по ROTATION_VECTOR: на горизонте строго на севере.
 *  - Чем точнее камера смотрит на север, тем ярче и выше завеса, тем темнее мир вокруг.
 *  - Световой столб на севере, тонкие нити на В/Ю/З, подписи С/В/Ю/З прикреплены к горизонту.
 *  - Держите камеру на север 0.5 с — вспышка света и вибрация.
 *  - Нет разрешения на камеру или камера недоступна — режим «ночное небо» (звёзды + сияние).
 *
 * Использование:
 *     CompassAuroraAR(Modifier.fillMaxSize())
 * или готовый экран:
 *     AuroraARScreen(onBack = { navController.popBackStack() })
 *
 * Нужно разрешение CAMERA в AndroidManifest.xml. API 33+ (AGSL). Портретная ориентация.
 */

private const val PI_F = 3.14159265f

private const val AURORA_SHADER = """
uniform float2 iResolution;
uniform float iTime;
uniform float2 iTan;
uniform float3 iRow0;
uniform float3 iRow1;
uniform float3 iRow2;
uniform float iAim;
uniform float iPulse;
uniform float iHasCam;

float hash12(float2 p) {
  float3 p3 = fract(float3(p.x, p.y, p.x) * 0.1031);
  p3 += dot(p3, float3(p3.y, p3.z, p3.x) + 33.33);
  return fract((p3.x + p3.y) * p3.z);
}

float vnoise(float2 p) {
  float2 i = floor(p);
  float2 f = fract(p);
  f = f * f * (3.0 - 2.0 * f);
  float a = hash12(i);
  float b = hash12(i + float2(1.0, 0.0));
  float c = hash12(i + float2(0.0, 1.0));
  float d = hash12(i + float2(1.0, 1.0));
  return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
}

float3 curtain(float az, float el, float t, float off, float gain) {
  float a = az + off;
  float arc = exp(-a * a / 1.1);
  float wave = 0.5 * sin(a * 2.6 + t * 0.35) + 0.3 * sin(a * 6.1 - t * 0.5) + 0.2 * sin(a * 11.0 + t * 0.9);
  float base = 0.08 + 0.07 * wave;
  float h = 0.50 + 0.22 * sin(a * 1.7 + t * 0.27) + 0.35 * iAim;
  float s = (el - base) / h;
  float edge = smoothstep(0.0, 0.05, s);
  float fall = exp(-max(s, 0.0) * 2.0) * (1.0 - smoothstep(0.9, 1.5, s));
  float rays = vnoise(float2(a * 38.0 + wave * 3.0, t * 0.4 + off * 10.0));
  rays = pow(rays, 1.6) * 1.6 + 0.2;
  float lowEdge = exp(-max(s, 0.0) * 14.0) * smoothstep(-0.02, 0.02, s);
  float inten = edge * fall * rays * arc;
  float3 cLow = float3(0.10, 1.00, 0.45);
  float3 cMid = float3(0.00, 0.85, 1.00);
  float3 cTop = float3(0.85, 0.20, 1.00);
  float3 c = mix(cLow, cMid, smoothstep(0.0, 0.45, s));
  c = mix(c, cTop, smoothstep(0.4, 1.0, s));
  return c * inten * (0.9 + 1.4 * lowEdge) * gain;
}

float thread(float d) {
  float x = d / 0.004;
  return exp(-x * x);
}

half4 main(float2 fragCoord) {
  float t = iTime;
  float2 ndc = float2(fragCoord.x / iResolution.x * 2.0 - 1.0, 1.0 - fragCoord.y / iResolution.y * 2.0);
  float3 rd = normalize(float3(ndc.x * iTan.x, ndc.y * iTan.y, -1.0));
  float3 w = float3(dot(iRow0, rd), dot(iRow1, rd), dot(iRow2, rd));
  float az = atan(w.x, w.y);
  float el = asin(clamp(w.z, -1.0, 1.0));

  float scale = 0.85 + 1.1 * iAim;
  float3 light = curtain(az, el, t, 0.0, 1.0) + curtain(az, el, t * 0.8 + 3.0, 0.45, 0.55);
  light *= scale;

  float za = az / 0.03;
  float pil = exp(-za * za) * smoothstep(-0.05, 0.05, el) * exp(-max(el, 0.0) * 1.2) * (0.35 + 0.65 * iAim);
  light += float3(0.4, 1.0, 0.9) * pil * 0.8;

  float dN = abs(az);
  float dE = abs(atan(sin(az - 1.5708), cos(az - 1.5708)));
  float dS = abs(atan(sin(az - 3.14159), cos(az - 3.14159)));
  float dW = abs(atan(sin(az + 1.5708), cos(az + 1.5708)));
  float thr = thread(dE) + thread(dS) + thread(dW) + 1.5 * thread(dN);
  float vf = smoothstep(-0.03, 0.0, el) * (1.0 - smoothstep(0.10, 0.45, el));
  light += float3(0.5, 0.8, 1.0) * thr * vf * 0.55;

  light += float3(0.0, 0.5, 0.4) * exp(-abs(el) * 22.0) * exp(-az * az / 2.0) * 0.18 * (0.5 + iAim);

  if (iPulse < 1.0) {
    light += float3(0.3, 1.0, 0.9) * exp(-iPulse * 5.0) * 0.25 * (1.0 - iPulse);
  }

  light = light / (1.0 + 0.35 * light);

  if (iHasCam < 0.5) {
    float3 sky = mix(float3(0.004, 0.008, 0.02), float3(0.01, 0.03, 0.07), smoothstep(-0.1, 0.9, el));
    sky = mix(sky * 0.3, sky, smoothstep(-0.02, 0.02, el));
    float2 sp = float2(az, el) * 70.0;
    float sid = hash12(floor(sp));
    float st = step(0.985, sid) * (1.0 - smoothstep(0.0, 0.45, length(fract(sp) - 0.5))) * (0.5 + 0.5 * sin(t * 2.5 + sid * 60.0));
    sky += float3(0.8, 0.9, 1.0) * st * 0.8 * smoothstep(0.0, 0.1, el);
    return half4(half3(clamp(sky + light, 0.0, 1.0)), half(1.0));
  }

  float dark = 0.22 + 0.30 * iAim;
  float alpha = clamp(max(dark, max(light.x, max(light.y, light.z))), 0.0, 1.0);
  return half4(half3(light), half(alpha));
}
"""

internal class RotSnapshot {
    val r = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
    @Volatile var has = false
}

private class AuroraUniforms {
    val tick = mutableIntStateOf(0)
    var time = 0f
    val rot = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
    var aim = 0f
    var pulse = 1f
    var tanShort = 0.55f
    var contentAspect = 0.5625f
    var tanX = 0.55f
    var tanY = 0.9f
    var vw = 0f
    var vh = 0f
    val lx = FloatArray(4)
    val ly = FloatArray(4)
    val la = FloatArray(4)
}

private fun wrapPi(x: Float): Float {
    var y = (x + PI_F) % (2f * PI_F)
    if (y < 0f) y += 2f * PI_F
    return y - PI_F
}

private fun smooth01(e0: Float, e1: Float, x: Float): Float {
    val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

private val DIRS = arrayOf("С", "СВ", "В", "ЮВ", "Ю", "ЮЗ", "З", "СЗ")

private fun dirName(deg: Int): String = DIRS[((deg + 22) / 45) % 8]

@Composable
internal fun rememberRotSnapshot(): RotSnapshot {
    val context = LocalContext.current
    val snap = remember { RotSnapshot() }
    DisposableEffect(context) {
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val rot = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent?) {
                val e = event ?: return
                SensorManager.getRotationMatrixFromVector(snap.r, e.values)
                snap.has = true
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        rot?.let { sm.registerListener(listener, it, SensorManager.SENSOR_DELAY_GAME) }
        onDispose { sm.unregisterListener(listener) }
    }
    return snap
}

/** Camera2-превью в TextureView: без CameraX и новых зависимостей. */
internal class CamController(
    private val ctx: Context,
    private val tv: TextureView,
    private val onInfo: (tanShort: Float, contentAspect: Float) -> Unit,
    private val onStarted: () -> Unit,
    private val onFail: () -> Unit
) : TextureView.SurfaceTextureListener {

    private val mgr = ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var contentAspect = 0.5625f
    private var starting = false

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        start()
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
        applyTransform()
    }

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        stop()
        return true
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {}

    private fun applyTransform() {
        val vw = tv.width.toFloat()
        val vh = tv.height.toFloat()
        if (vw <= 0f || vh <= 0f) return
        val ca = contentAspect
        val va = vw / vh
        val m = Matrix()
        if (ca > va) m.setScale(ca / va, 1f, vw / 2f, vh / 2f)
        else m.setScale(1f, va / ca, vw / 2f, vh / 2f)
        tv.setTransform(m)
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    fun start() {
        if (starting) return
        starting = true
        try {
            val t = HandlerThread("aurora-cam").also { it.start() }
            thread = t
            val h = Handler(t.looper)
            handler = h

            val id = mgr.cameraIdList.firstOrNull {
                mgr.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) ==
                    CameraCharacteristics.LENS_FACING_BACK
            }
            if (id == null) {
                onFail()
                return
            }
            val ch = mgr.getCameraCharacteristics(id)
            val map = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            if (map == null) {
                onFail()
                return
            }
            val sizes = map.getOutputSizes(SurfaceTexture::class.java)
            val size = sizes.filter { it.width <= 1920 && it.height <= 1080 && it.width * 9 == it.height * 16 }
                .maxByOrNull { it.width }
                ?: sizes.filter { it.width <= 1920 }.maxByOrNull { it.width * it.height }
                ?: sizes[0]

            var tanShort = 0.55f
            val phys = ch.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
            val focal = ch.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull()
            if (phys != null && focal != null && focal > 0f) {
                tanShort = min(phys.width, phys.height) / (2f * focal)
            }
            contentAspect = size.height.toFloat() / size.width.toFloat()
            onInfo(tanShort, contentAspect)
            applyTransform()

            val st = tv.surfaceTexture
            if (st == null) {
                onFail()
                return
            }
            st.setDefaultBufferSize(size.width, size.height)
            val surface = Surface(st)

            mgr.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    device = camera
                    try {
                        val req = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                            addTarget(surface)
                            set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                        }
                        camera.createCaptureSession(
                            listOf(surface),
                            object : CameraCaptureSession.StateCallback() {
                                override fun onConfigured(s: CameraCaptureSession) {
                                    session = s
                                    try {
                                        s.setRepeatingRequest(req.build(), null, handler)
                                        onStarted()
                                    } catch (e: Exception) {
                                        onFail()
                                    }
                                }

                                override fun onConfigureFailed(s: CameraCaptureSession) {
                                    onFail()
                                }
                            },
                            handler
                        )
                    } catch (e: Exception) {
                        onFail()
                    }
                }

                override fun onDisconnected(camera: CameraDevice) {
                    camera.close()
                    device = null
                }

                override fun onError(camera: CameraDevice, error: Int) {
                    camera.close()
                    device = null
                    onFail()
                }
            }, h)
        } catch (e: Exception) {
            onFail()
        }
    }

    fun stop() {
        try {
            session?.close()
        } catch (_: Exception) {
        }
        try {
            device?.close()
        } catch (_: Exception) {
        }
        session = null
        device = null
        thread?.quitSafely()
        thread = null
        handler = null
        starting = false
    }
}

/** Fallback-шейдер «ночное небо» (звёзды + лёгкое сияние) — работает везде без AGSL-компиляции. */
private const val FALLBACK_SHADER = """
uniform float2 iResolution;
uniform float iTime;
uniform float2 iTan;
uniform float3 iRow0;
uniform float3 iRow1;
uniform float3 iRow2;
uniform float iAim;
uniform float iPulse;
uniform float iHasCam;

float hash12(float2 p) {
  float3 p3 = fract(float3(p.x, p.y, p.x) * 0.1031);
  p3 += dot(p3, float3(p3.y, p3.z, p3.x) + 33.33);
  return fract((p3.x + p3.y) * p3.z);
}

half4 main(float2 fragCoord) {
  float t = iTime;
  float2 ndc = float2(fragCoord.x / iResolution.x * 2.0 - 1.0, 1.0 - fragCoord.y / iResolution.y * 2.0);
  float3 rd = normalize(float3(ndc.x * iTan.x, ndc.y * iTan.y, -1.0));
  float3 w = float3(dot(iRow0, rd), dot(iRow1, rd), dot(iRow2, rd));
  float az = atan(w.x, w.y);
  float el = asin(clamp(w.z, -1.0, 1.0));
  
  // Базовое небо
  float3 sky = mix(float3(0.004, 0.008, 0.02), float3(0.01, 0.03, 0.07), smoothstep(-0.1, 0.9, el));
  sky = mix(sky * 0.3, sky, smoothstep(-0.02, 0.02, el));
  
  // Звёзды
  float2 sp = float2(az, el) * 70.0;
  float sid = hash12(floor(sp));
  float st = step(0.985, sid) * (1.0 - smoothstep(0.0, 0.45, length(fract(sp) - 0.5))) * (0.5 + 0.5 * sin(t * 2.5 + sid * 60.0));
  sky += float3(0.8, 0.9, 1.0) * st * 0.8 * smoothstep(0.0, 0.1, el);
  
  // Лёгкое сияние на севере (az=0)
  float aurora = exp(-az * az / 0.5) * smoothstep(-0.05, 0.1, el) * (0.3 + 0.5 * sin(t * 0.7));
  sky += float3(0.1, 1.0, 0.5) * aurora * 0.15;
  
  return half4(half3(clamp(sky, 0.0, 1.0)), half(1.0));
}
"""

@Composable
fun CompassAuroraAR(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val snap = rememberRotSnapshot()
    val u = remember { AuroraUniforms() }
    val haptic = LocalHapticFeedback.current
    
    // Создаём основной шейдер с защитой через runCatching
    val shader = remember {
        runCatching { RuntimeShader(AURORA_SHADER) }.getOrElse {
            RuntimeShader(FALLBACK_SHADER)
        }
    }
    val brush = remember { ShaderBrush(shader) }

    val granted = remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        granted.value = it
    }
    LaunchedEffect(Unit) {
        if (!granted.value) launcher.launch(Manifest.permission.CAMERA)
    }
    val camFailed = remember { mutableStateOf(false) }
    val camStarted = remember { mutableStateOf(false) }
    val camOn = granted.value && !camFailed.value

    val degState = remember { mutableIntStateOf(-1) }
    val lockState = remember { mutableStateOf(false) }
    val aimState = remember { mutableStateOf(0f) }

    LaunchedEffect(snap) {
        var last = 0L
        var t0 = 0L
        var lastAz = 0f
        var holdT = 0f
        var locked = false
        var pulseStart = -10f
        var lastUi = -1f
        while (true) {
            val now = withFrameNanos { it }
            if (t0 == 0L) {
                t0 = now
                last = now
            }
            val dt = ((now - last) / 1e9f).coerceIn(0.001f, 0.033f)
            last = now
            val t = (now - t0) / 1e9f
            u.time = t

            if (snap.has) {
                val k = 1f - exp(-dt * 25f)
                for (i in 0..8) u.rot[i] += (snap.r[i] - u.rot[i]) * k
            }
            val r = u.rot

            // Куда смотрит камера (задняя сторона: -Z устройства) в мировых осях E/N/U
            val fx = -r[2]
            val fy = -r[5]
            val hl = hypot(fx, fy)
            if (hl > 0.15f) lastAz = atan2(fx, fy)
            val aimT = 1f - smooth01(0.1f, 1.2f, abs(lastAz))
            u.aim += (aimT - u.aim) * (1f - exp(-dt * 4f))

            if (abs(lastAz) < 0.07f && hl > 0.15f) {
                holdT += dt
            } else {
                holdT = 0f
                locked = false
            }
            if (!locked && holdT > 0.5f) {
                locked = true
                pulseStart = t
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            }
            u.pulse = ((t - pulseStart) / 1.4f).coerceIn(0f, 1f)

            // Подписи сторон света: проекция точек горизонта на экран
            if (u.vw > 0f && u.vh > 0f) {
                for (i in 0..3) {
                    val a = i * (PI_F / 2f)
                    val wx = sin(a)
                    val wy = cos(a)
                    val wz = 0.07f
                    val dx = r[0] * wx + r[3] * wy + r[6] * wz
                    val dy = r[1] * wx + r[4] * wy + r[7] * wz
                    val dz = r[2] * wx + r[5] * wy + r[8] * wz
                    if (dz < -0.05f) {
                        val nx = dx / (-dz) / u.tanX
                        val ny = dy / (-dz) / u.tanY
                        u.lx[i] = (nx * 0.5f + 0.5f) * u.vw
                        u.ly[i] = (0.5f - ny * 0.5f) * u.vh
                        val edge = max(abs(nx), abs(ny))
                        u.la[i] = ((1.1f - edge) / 0.2f).coerceIn(0f, 1f)
                    } else {
                        u.la[i] = 0f
                    }
                }
            }

            u.tick.intValue += 1

            if (t - lastUi > 0.2f) {
                lastUi = t
                val deg = ((Math.toDegrees(lastAz.toDouble()) + 360.0) % 360.0).roundToInt() % 360
                if (deg != degState.intValue) degState.intValue = deg
                if (locked != lockState.value) lockState.value = locked
                aimState.value = u.aim
            }
        }
    }

    Box(modifier.fillMaxSize().background(Color.Black)) {
        if (camOn) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    TextureView(ctx).also { tv ->
                        tv.surfaceTextureListener = CamController(
                            ctx,
                            tv,
                            onInfo = { ts, ca ->
                                u.tanShort = ts
                                u.contentAspect = ca
                            },
                            onStarted = { camStarted.value = true },
                            onFail = { camFailed.value = true }
                        )
                    }
                }
            )
        }

        Canvas(Modifier.fillMaxSize()) {
            @Suppress("UNUSED_VARIABLE")
            val subscribe = u.tick.intValue
            val w = size.width
            val h = size.height
            u.vw = w
            u.vh = h
            val va = w / h
            val ca = if (camOn) u.contentAspect else 0.5625f
            val tanX = if (ca > va) u.tanShort * (va / ca) else u.tanShort
            val tanY = tanX / va
            u.tanX = tanX
            u.tanY = tanY
            val r = u.rot
            shader.setFloatUniform("iResolution", w, h)
            shader.setFloatUniform("iTime", u.time)
            shader.setFloatUniform("iTan", tanX, tanY)
            shader.setFloatUniform("iRow0", r[0], r[1], r[2])
            shader.setFloatUniform("iRow1", r[3], r[4], r[5])
            shader.setFloatUniform("iRow2", r[6], r[7], r[8])
            shader.setFloatUniform("iAim", u.aim)
            shader.setFloatUniform("iPulse", u.pulse)
            shader.setFloatUniform("iHasCam", if (camOn && camStarted.value) 1f else 0f)
            drawRect(brush = brush)
        }

        val labels = arrayOf("С", "В", "Ю", "З")
        for (i in 0..3) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .align(Alignment.TopStart)
                    .graphicsLayer {
                        @Suppress("UNUSED_VARIABLE")
                        val subscribe = u.tick.intValue
                        translationX = u.lx[i] - 24.dp.toPx()
                        translationY = u.ly[i] - 24.dp.toPx()
                        alpha = u.la[i]
                    },
                contentAlignment = Alignment.Center
            ) {
                BasicText(
                    text = labels[i],
                    style = TextStyle(
                        color = if (i == 0) Color(0xFF7DFFD6) else Color(0xCCBFF8FF),
                        fontSize = if (i == 0) 26.sp else 18.sp,
                        fontWeight = if (i == 0) FontWeight.Bold else FontWeight.Normal
                    )
                )
            }
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 36.dp)
        ) {
            val d = degState.intValue
            BasicText(
                text = if (lockState.value) "◆ СЕВЕР" else "$d° ${dirName(d.coerceAtLeast(0))}",
                style = TextStyle(
                    color = if (lockState.value) Color(0xFF7DFFD6) else Color(0xFFBFF8FF),
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Light,
                    letterSpacing = 2.sp
                )
            )
            if (!lockState.value && aimState.value < 0.2f) {
                BasicText(
                    text = "Найдите север — сияние там",
                    style = TextStyle(color = Color(0x99BFF8FF), fontSize = 13.sp, letterSpacing = 1.sp),
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            if (!granted.value) {
                BasicText(
                    text = "Режим ночного неба. Нажмите, чтобы разрешить камеру — сияние появится над реальным миром",
                    style = TextStyle(color = Color(0xCCFF7AD9), fontSize = 12.sp),
                    modifier = Modifier
                        .padding(top = 8.dp)
                        .clickable { launcher.launch(Manifest.permission.CAMERA) }
                )
            } else if (camFailed.value) {
                BasicText(
                    text = "Камера недоступна — режим ночного неба",
                    style = TextStyle(color = Color(0xCCFF7AD9), fontSize = 12.sp),
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
        }
    }
}

/** Готовый экран: режим на весь экран + системная кнопка «Назад». */
@Composable
fun AuroraARScreen(onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    CompassAuroraAR(Modifier.fillMaxSize())
}
