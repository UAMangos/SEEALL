package com.invisible.app.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.view.TextureView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.invisible.app.compass.CompassLocation
import com.invisible.app.compass.CompassTerrain
import com.invisible.app.compass.HZ_AZ_STEPS
import com.invisible.app.compass.HZ_BANDS
import com.invisible.app.compass.HorizonProfile
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

private const val PI_F = 3.14159265f

/** Кодирование угла рельефа в текстуре горизонта: 16 бит на угол в диапазоне [HZ_MIN, HZ_MIN + HZ_RANGE]. */
private const val HZ_MIN = -0.30f
private const val HZ_RANGE = 1.0f

private const val ST_NONE = 0
private const val ST_LOADING = 1
private const val ST_REAL = 2
private const val ST_FLAT = 3
private const val ST_ERROR = 4

private class LandscapePlace(val title: String, val lat: Double, val lon: Double)

/** Первое место — ваше (по координате Compass), остальные — виртуальные точки наблюдения с реальными высотами. */
private val PLACES = arrayOf(
    LandscapePlace("Моё место", 0.0, 0.0),
    LandscapePlace("Тромсё, Норвегия", 69.6492, 18.9553),
    LandscapePlace("Исландия, Йёкюльсаурлоун", 64.0485, -16.1795),
    LandscapePlace("Карпаты, Ворохта", 48.2833, 24.5667)
)

/**
 * Режим «Аврора 3D».
 *
 * Виртуальный пейзаж: небо, звёзды, Млечный Путь, сияние, три слоя гор (реальные по данным высот или
 * вымышленные), озеро с отражением, ели, туман и снег.
 * Камера: реальный мир, сияние поверх него; если известен реальный рельеф, сияние уходит за настоящие хребты
 * (палец двигает профиль для совмещения с горизонтом, двойной тап сбрасывает).
 */
private const val LANDSCAPE_SHADER = """
uniform float2 iResolution;
uniform float iTime;
uniform float2 iTan;
uniform float3 iRow0;
uniform float3 iRow1;
uniform float3 iRow2;
uniform float iAim;
uniform float iPulse;
uniform float iBurst;
uniform float iVirtual;
uniform float iHasTerr;
uniform float iHzMin;
uniform float iHzRange;
uniform float2 iAlign;
uniform float2 iPan;
uniform shader horizonTex;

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

float hzSample(float i, float row) {
  float ii = i - floor(i / 720.0) * 720.0;
  half4 c = horizonTex.eval(float2(ii + 0.5, row + 0.5));
  float hi = floor(float(c.r) * 255.0 + 0.5);
  float lo = floor(float(c.g) * 255.0 + 0.5);
  return iHzMin + (hi * 256.0 + lo) / 65535.0 * iHzRange;
}

float hzAngle(float az, float row) {
  float x = az * 114.591559;
  float f0 = floor(x - 0.5);
  float fr = x - 0.5 - f0;
  return mix(hzSample(f0, row), hzSample(f0 + 1.0, row), fr);
}

float ridgeProc(float az, float k) {
  float2 c = float2(cos(az), sin(az));
  float2 o = float2(k * 13.7 + 2.0, k * 5.3 + 7.0);
  float n1 = vnoise(c * (1.1 + 0.25 * k) + o);
  float n2 = vnoise(c * (2.9 + 0.5 * k) + o * 1.7);
  float n3 = vnoise(c * (7.0 + 1.0 * k) + o * 2.9);
  float h = n1 * 0.60 + n2 * 0.28 + n3 * 0.12;
  float r = 1.0 - abs(2.0 * h - 1.0);
  r = mix(h, r, 0.5);
  float ampK = 0.20 - 0.055 * k;
  return -0.012 + ampK * clamp((r - 0.2) * 1.5, 0.0, 1.0);
}

float bandTop(float az, float k) {
  if (iHasTerr > 0.5) {
    return hzAngle(az, k);
  }
  return ridgeProc(az, k);
}

float glowAt(float az) {
  return exp(-az * az / 1.6) * (0.45 + 0.9 * iAim + 0.6 * iBurst);
}

float3 curtain(float az, float el, float t, float off, float gain) {
  float a = az + off;
  float arc = exp(-a * a / 1.1);
  float wave = vnoise(float2(a * 2.2 + t * 0.12, t * 0.07 + off * 5.0));
  float base = 0.08 + 0.07 * wave;
  float h = 0.50 + 0.22 * sin(a * 1.7 + t * 0.27) + 0.35 * iAim + 0.30 * iBurst;
  float s = (el - base) / h;
  float edge = smoothstep(0.0, 0.05, s);
  float fall = exp(-max(s, 0.0) * 2.0) * (1.0 - smoothstep(0.9, 1.5, s));
  float rays = vnoise(float2(a * 38.0 + wave * 3.0, t * 0.4 + off * 10.0));
  rays = pow(rays, 1.6) * 1.6 + 0.2 + 0.5 * iBurst;
  float lowEdge = exp(-max(s, 0.0) * 14.0) * smoothstep(-0.02, 0.02, s);
  float inten = edge * fall * rays * arc;
  float3 cLow = float3(0.10, 1.00, 0.45);
  float3 cHigh = float3(0.45, 0.30, 0.95);
  float3 c = mix(cLow, cHigh, smoothstep(0.1, 0.9, s));
  c = mix(c, float3(1.0, 0.35, 0.70), iBurst * 0.55 * exp(-max(s, 0.0) * 5.0));
  return c * inten * (0.9 + 1.4 * lowEdge) * gain * (1.0 + 0.9 * iBurst);
}

float3 auroraLight(float az, float el, float t) {
  float scale = 0.85 + 1.1 * iAim;
  float3 light = curtain(az, el, t, 0.0, 1.0) + curtain(az, el, t * 0.8 + 3.0, 0.45, 0.55);
  light *= scale;
  float za = az / 0.03;
  float pil = exp(-za * za) * smoothstep(-0.05, 0.05, el) * exp(-max(el, 0.0) * 1.2) * (0.35 + 0.65 * iAim);
  light += float3(0.40, 1.00, 0.90) * pil * 0.8;
  light += float3(0.0, 0.5, 0.4) * exp(-abs(el) * 22.0) * exp(-az * az / 2.0) * 0.18 * (0.5 + iAim);
  if (iPulse < 1.0) {
    light += float3(0.30, 1.00, 0.90) * exp(-iPulse * 5.0) * 0.25 * (1.0 - iPulse);
  }
  return light;
}

float3 skyBase(float az, float el, float t) {
  float3 sky = mix(float3(0.004, 0.008, 0.020), float3(0.012, 0.030, 0.075), smoothstep(-0.1, 0.9, el));
  sky += float3(0.010, 0.045, 0.050) * exp(-abs(el) * 9.0) * (0.4 + 0.6 * iAim);
  float2 sp = float2(az * cos(clamp(el, -1.4, 1.4)), el) * 70.0;
  float sid = hash12(floor(sp));
  float st = step(0.985, sid) * (1.0 - smoothstep(0.0, 0.45, length(fract(sp) - 0.5)));
  st *= 0.5 + 0.5 * sin(t * 2.5 + sid * 60.0);
  sky += float3(0.80, 0.90, 1.00) * st * 0.8 * smoothstep(0.0, 0.12, el);
  float3 d = float3(sin(az) * cos(el), cos(az) * cos(el), sin(el));
  float mwd = dot(d, normalize(float3(0.35, -0.55, 0.76)));
  float mw = exp(-mwd * mwd * 28.0) * (0.4 + 0.6 * vnoise(float2(az * 6.0, el * 6.0 + 3.0)));
  sky += float3(0.10, 0.13, 0.20) * mw * 0.35 * smoothstep(0.0, 0.2, el);
  return sky;
}

float3 terrainLayer(float az, float el, float k, float3 col, float3 glow) {
  float depth = k * 0.5;
  float f = 0.2 + 0.8 * depth;
  float azb = az - iPan.x * f;
  float elb = el - iPan.y * f;
  float top = bandTop(azb, k);
  float m = 1.0 - smoothstep(top - 0.0015, top + 0.0015, elb);
  float3 body = mix(float3(0.026, 0.050, 0.100), float3(0.003, 0.006, 0.014), depth);
  float rim = exp(-max(top - elb, 0.0) * mix(38.0, 85.0, depth)) * step(elb, top);
  body += glow * rim * mix(0.60, 0.28, depth);
  float haze = exp(-max(elb, 0.0) * mix(9.0, 20.0, depth));
  body = mix(body, float3(0.020, 0.075, 0.090) * (0.4 + 0.6 * iAim), haze * 0.30 * (1.0 - depth));
  return mix(col, body, m);
}

float3 worldColor(float az, float el, float t) {
  float3 col = skyBase(az, el, t);
  float3 light = auroraLight(az, el, t);
  light = light / (1.0 + 0.35 * light);
  col += light;
  float3 glow = float3(0.12, 0.85, 0.55) * (0.35 + 0.65 * glowAt(az));
  col = terrainLayer(az, el, 0.0, col, glow);
  col = terrainLayer(az, el, 1.0, col, glow);
  col = terrainLayer(az, el, 2.0, col, glow);
  return col;
}

float treeTop(float az, float t) {
  float cl = vnoise(float2(cos(az) * 1.6 + 4.0, sin(az) * 1.6 + 9.0));
  float amp = smoothstep(0.58, 0.68, cl);
  if (amp < 0.01) {
    return -9.0;
  }
  float x = az * 11.0 - iPan.x * 11.0 * 1.6;
  float n = floor(x);
  float u = fract(x);
  float tri = 1.0 - abs(u * 2.0 - 1.0);
  float hh = 0.5 + 0.5 * hash12(float2(n, 3.7));
  float tiers = 0.88 + 0.12 * step(0.5, fract(tri * 4.0));
  float sway = 0.004 * sin(t * 0.9 + n * 1.7) * tri;
  return -0.12 + amp * (0.06 + 0.34 * hh * pow(tri, 1.3)) * tiers + sway;
}

float snowLayer(float2 p, float t, float sc, float speed) {
  float2 q = p * sc;
  q.y -= t * speed;
  q.x += sin(q.y * 0.7 + t * 0.3) * 0.4;
  float2 c = floor(q);
  float2 f = fract(q) - 0.5;
  float h = hash12(c);
  float2 off = float2(hash12(c + 7.1) - 0.5, hash12(c + 3.3) - 0.5) * 0.6;
  float d = length(f - off);
  return step(0.55, h) * (1.0 - smoothstep(0.0, 0.07 + 0.05 * h, d));
}

half4 main(float2 fragCoord) {
  float t = iTime;
  float2 ndc = float2(fragCoord.x / iResolution.x * 2.0 - 1.0, 1.0 - fragCoord.y / iResolution.y * 2.0);
  float3 rd = normalize(float3(ndc.x * iTan.x, ndc.y * iTan.y, -1.0));
  float3 w = float3(dot(iRow0, rd), dot(iRow1, rd), dot(iRow2, rd));
  float az = atan(w.x, w.y);
  float el = asin(clamp(w.z, -1.0, 1.0));

  if (iVirtual < 0.5) {
    float azT = az + iAlign.x;
    float elT = el + iAlign.y;
    float3 light = auroraLight(az, el, t);
    float occ = 0.0;
    float rim = 0.0;
    if (iHasTerr > 0.5) {
      float top = max(max(hzAngle(azT, 0.0), hzAngle(azT, 1.0)), hzAngle(azT, 2.0));
      occ = 1.0 - smoothstep(top - 0.0025, top + 0.0025, elT);
      rim = exp(-abs(elT - top) * 260.0);
    }
    light *= (1.0 - occ);
    light += float3(0.03, 0.16, 0.12) * exp(-az * az / 2.0) * (1.0 - smoothstep(-0.3, 0.02, el)) * (0.3 + iAim) * 0.35;
    light += float3(0.15, 0.90, 0.70) * rim * 0.22 * iHasTerr * glowAt(az);
    light = light / (1.0 + 0.35 * light);
    float dark = (0.22 + 0.30 * iAim) * mix(0.55, 1.0, smoothstep(-0.05, 0.05, el));
    float alpha = clamp(max(dark, max(light.x, max(light.y, light.z))), 0.0, 1.0);
    return half4(half3(light), half(alpha));
  }

  float3 glow = float3(0.12, 0.85, 0.55) * (0.35 + 0.65 * glowAt(az));
  float3 col;
  if (el >= 0.0) {
    col = worldColor(az, el, t);
  } else {
    float rip = 0.0035 * sin(-el * 160.0 + t * 1.3 + az * 40.0) * clamp(-el * 7.0, 0.12, 1.0);
    float rip2 = 0.0020 * sin(-el * 90.0 - t * 0.9 + az * 23.0);
    float3 refl = worldColor(az + rip, -el + rip2, t);
    float fres = 0.18 + 0.72 * pow(1.0 - clamp(-el / 0.9, 0.0, 1.0), 2.0);
    float3 water = float3(0.002, 0.007, 0.012) + float3(0.0, 0.02, 0.02) * (0.3 + 0.7 * iAim);
    col = mix(water, refl * 0.9, fres);
    col += float3(0.02, 0.06, 0.07) * exp(-abs(el) * 14.0) * (0.5 + 0.5 * sin(az * 9.0 + t * 0.15 + el * 30.0)) * 0.3;
  }

  float tt = treeTop(az, t);
  float tm = 1.0 - smoothstep(tt - 0.002, tt + 0.002, el);
  float3 treeCol = float3(0.002, 0.004, 0.009);
  treeCol += float3(0.10, 0.50, 0.40) * exp(-max(tt - el, 0.0) * 70.0) * step(el, tt) * glowAt(az) * 0.18;
  col = mix(col, treeCol, tm);

  float2 sp = fragCoord / iResolution.y;
  float snow = snowLayer(sp, t, 14.0, 0.6) * 0.55 + snowLayer(sp + 3.7, t, 7.0, 1.1) * 0.8;
  col += float3(0.70, 0.85, 1.00) * snow * 0.30;

  float2 vq = fragCoord / iResolution - 0.5;
  col *= 1.0 - 0.9 * dot(vq, vq);
  return half4(half3(clamp(col, 0.0, 1.0)), half(1.0));
}
"""

private class LandscapeUniforms {
    val tick = mutableIntStateOf(0)
    var time = 0f
    val rot = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
    var aim = 0f
    var pulse = 1f
    var burst = 0f
    var panX = 0f
    var panY = 0f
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

private fun nearestShader(bmp: Bitmap): BitmapShader {
    val s = BitmapShader(bmp, Shader.TileMode.REPEAT, Shader.TileMode.CLAMP)
    s.filterMode = BitmapShader.FILTER_MODE_NEAREST
    return s
}

/** Профиль горизонта → текстура 720×3: R и G хранят 16-битный угол, A всегда 255. */
private fun buildHorizonShader(p: HorizonProfile): BitmapShader {
    val bmp = Bitmap.createBitmap(HZ_AZ_STEPS, HZ_BANDS, Bitmap.Config.ARGB_8888)
    val px = IntArray(HZ_AZ_STEPS * HZ_BANDS)
    for (i in px.indices) {
        val v = ((p.angles[i] - HZ_MIN) / HZ_RANGE).coerceIn(0f, 1f)
        val code = (v * 65535f + 0.5f).toInt()
        px[i] = (0xFF shl 24) or ((code shr 8) shl 16) or ((code and 255) shl 8)
    }
    bmp.setPixels(px, 0, HZ_AZ_STEPS, 0, 0, HZ_AZ_STEPS, HZ_BANDS)
    return nearestShader(bmp)
}

@Composable
fun CompassAuroraLandscape(modifier: Modifier = Modifier, lastLocation: CompassLocation? = null) {
    val context = LocalContext.current
    val snap = rememberRotSnapshot()
    val u = remember { LandscapeUniforms() }
    val shader = remember { RuntimeShader(LANDSCAPE_SHADER) }
    val brush = remember { ShaderBrush(shader) }
    val haptic = LocalHapticFeedback.current

    var virtualMode by rememberSaveable { mutableStateOf(true) }
    var placeIdx by rememberSaveable { mutableIntStateOf(0) }
    var camDenied by remember { mutableStateOf(false) }

    // ---------- камера (разрешение просим только при выборе режима «Камера») ----------
    val granted = remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted.value = ok
        camDenied = !ok
        virtualMode = !ok
    }
    val camFailed = remember { mutableStateOf(false) }
    val camStarted = remember { mutableStateOf(false) }
    val camOn = granted.value && !camFailed.value && !virtualMode
    LaunchedEffect(virtualMode) {
        if (virtualMode) camStarted.value = false
    }
    LaunchedEffect(camFailed.value) {
        if (camFailed.value) virtualMode = true
    }

    // ---------- рельеф ----------
    val usePlace = if (virtualMode) placeIdx else 0
    val tLat: Double? = if (usePlace == 0) lastLocation?.latitude else PLACES[usePlace].lat
    val tLon: Double? = if (usePlace == 0) lastLocation?.longitude else PLACES[usePlace].lon
    val keyLat = tLat?.let { (it * 100.0).roundToInt() }
    val keyLon = tLon?.let { (it * 100.0).roundToInt() }

    var profile by remember { mutableStateOf<HorizonProfile?>(null) }
    var status by remember { mutableIntStateOf(ST_NONE) }
    val cache = remember { HashMap<String, HorizonProfile>() }

    LaunchedEffect(keyLat, keyLon) {
        if (tLat == null || tLon == null) {
            profile = null
            status = ST_NONE
            return@LaunchedEffect
        }
        val key = "$keyLat/$keyLon"
        val cached = cache[key]
        val p = cached ?: run {
            status = ST_LOADING
            profile = null
            CompassTerrain.loadHorizon(context.applicationContext, tLat, tLon)?.also { cache[key] = it }
        }
        profile = p
        status = when {
            p == null -> ST_ERROR
            p.maxAngleRad > 0.02f -> ST_REAL
            else -> ST_FLAT
        }
    }

    val dummyShader = remember {
        nearestShader(Bitmap.createBitmap(HZ_AZ_STEPS, HZ_BANDS, Bitmap.Config.ARGB_8888))
    }
    var hzShader by remember { mutableStateOf<BitmapShader?>(null) }
    LaunchedEffect(profile) {
        hzShader = profile?.let { buildHorizonShader(it) }
    }

    // Совмещение профиля с настоящим горизонтом в режиме «Камера»
    var alignAz by remember { mutableFloatStateOf(0f) }
    var alignEl by remember { mutableFloatStateOf(0f) }
    var degUi by remember { mutableIntStateOf(0) }

    // ---------- кадровый цикл ----------
    LaunchedEffect(snap) {
        var last = 0L
        var t0 = 0L
        var lastAz = 0f
        var lastEl = 0f
        var inited = false
        var holdT = 0f
        var locked = false
        var pulseStart = -10f
        var lastUi = -1f
        var nextBurst = 14f
        var burstStart = -100f
        var panX = 0f
        var panY = 0f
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
            val fx = -r[2]
            val fy = -r[5]
            val fz = -r[8]
            val hl = hypot(fx, fy)
            val kp = 1f - exp(-dt * 6f)
            if (hl > 0.15f) {
                val az = atan2(fx, fy)
                val el = asin(fz.coerceIn(-1f, 1f))
                if (inited) {
                    val daz = wrapPi(az - lastAz) / dt
                    val del = (el - lastEl) / dt
                    panX += ((-daz * 0.012f).coerceIn(-0.025f, 0.025f) - panX) * kp
                    panY += ((-del * 0.012f).coerceIn(-0.025f, 0.025f) - panY) * kp
                }
                inited = true
                lastAz = az
                lastEl = el
            } else {
                panX -= panX * kp
                panY -= panY * kp
            }
            u.panX = panX
            u.panY = panY

            // фокус на севере: усиление сияния и «защёлка» после 0.5 с
            val aimT = if (hl > 0.15f) 1f - smooth01(0.10f, 1.2f, abs(lastAz)) else 0f
            u.aim += (aimT - u.aim) * (1f - exp(-dt * 4f))
            if (hl > 0.15f && abs(lastAz) < 0.10f) holdT += dt else holdT = 0f
            if (holdT > 0.5f && !locked) {
                locked = true
                pulseStart = t
                burstStart = t
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            }
            if (abs(lastAz) > 0.20f || hl <= 0.15f) locked = false
            u.pulse = ((t - pulseStart) / 1.2f).coerceIn(0f, 1f)

            // самопроизвольные «взрывы сияния» раз в 20–40 секунд
            if (t > nextBurst) {
                burstStart = t
                nextBurst = t + 22f + 18f * ((t * 7.31f) % 1f)
            }
            val bt = t - burstStart
            u.burst = when {
                bt < 0f -> 0f
                bt < 0.9f -> bt / 0.9f
                bt < 3.4f -> 1f
                bt < 7.0f -> 1f - (bt - 3.4f) / 3.6f
                else -> 0f
            }

            // подписи сторон света
            val tx = u.tanX
            val ty = u.tanY
            for (i in 0..3) {
                val b = i * (PI_F / 2f)
                val wx = sin(b) * 0.99f
                val wy = cos(b) * 0.99f
                val wz = 0.10f
                val dx = r[0] * wx + r[3] * wy + r[6] * wz
                val dy = r[1] * wx + r[4] * wy + r[7] * wz
                val dz = r[2] * wx + r[5] * wy + r[8] * wz
                if (dz < -0.05f) {
                    u.lx[i] = dx / -dz / tx
                    u.ly[i] = dy / -dz / ty
                    u.la[i] = 1f
                } else {
                    u.la[i] = 0f
                }
            }

            u.tick.intValue += 1
            if (t - lastUi > 0.12f) {
                lastUi = t
                degUi = (((atan2(fx, fy) * 180f / PI_F) + 360f) % 360f).roundToInt() % 360
            }
        }
    }

    fun selectMode(toVirtual: Boolean) {
        if (toVirtual) {
            virtualMode = true
        } else if (granted.value) {
            camDenied = false
            virtualMode = false
        } else {
            launcher.launch(Manifest.permission.CAMERA)
        }
    }

    Box(
        modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(virtualMode) {
                if (!virtualMode) {
                    detectDragGestures { change, drag ->
                        change.consume()
                        alignAz -= drag.x / size.width * 2f * u.tanX
                        alignEl += drag.y / size.height * 2f * u.tanY
                    }
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = {
                    alignAz = 0f
                    alignEl = 0f
                })
            }
    ) {
        if (camOn) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    TextureView(ctx).also { tv ->
                        tv.surfaceTextureListener = CamController(
                            ctx, tv,
                            onInfo = { tanShort, aspect ->
                                u.tanShort = tanShort
                                u.contentAspect = aspect
                            },
                            onStarted = { camStarted.value = true },
                            onFail = { camFailed.value = true }
                        )
                    }
                }
            )
        }

        Canvas(Modifier.fillMaxSize()) {
            u.tick.intValue
            val w = size.width
            val h = size.height
            u.vw = w
            u.vh = h
            val isVirtual = virtualMode || !camOn || !camStarted.value

            // поле зрения: камера задаёт короткую сторону, без камеры — фиксированный угол
            val short = if (isVirtual) 0.62f else u.tanShort
            if (w <= h) {
                u.tanX = short
                u.tanY = short * h / w
            } else {
                u.tanY = short
                u.tanX = short * w / h
            }
            val terrReady = status == ST_REAL && profile != null

            shader.setFloatUniform("iResolution", w, h)
            shader.setFloatUniform("iTime", u.time)
            shader.setFloatUniform("iTan", u.tanX, u.tanY)
            shader.setFloatUniform("iRow0", u.rot[0], u.rot[1], u.rot[2])
            shader.setFloatUniform("iRow1", u.rot[3], u.rot[4], u.rot[5])
            shader.setFloatUniform("iRow2", u.rot[6], u.rot[7], u.rot[8])
            shader.setFloatUniform("iAim", u.aim)
            shader.setFloatUniform("iPulse", u.pulse)
            shader.setFloatUniform("iBurst", u.burst)
            shader.setFloatUniform("iVirtual", if (isVirtual) 1f else 0f)
            shader.setFloatUniform("iHasTerr", if (terrReady) 1f else 0f)
            shader.setFloatUniform("iHzMin", HZ_MIN)
            shader.setFloatUniform("iHzRange", HZ_RANGE)
            shader.setFloatUniform("iAlign", if (isVirtual) 0f else alignAz, if (isVirtual) 0f else alignEl)
            shader.setFloatUniform("iPan", if (isVirtual) u.panX else 0f, if (isVirtual) u.panY else 0f)
            shader.setInputShader("horizonTex", hzShader ?: dummyShader)
            drawRect(brush)
        }

        // подписи С / В / Ю / З
        val names = arrayOf("С", "В", "Ю", "З")
        for (i in 0..3) {
            Box(
                Modifier
                    .align(Alignment.Center)
                    .size(24.dp)
                    .graphicsLayer {
                        u.tick.intValue
                        alpha = u.la[i] * 0.85f
                        translationX = u.lx[i] * u.vw * 0.5f
                        translationY = -u.ly[i] * u.vh * 0.5f
                    },
                contentAlignment = Alignment.Center
            ) {
                BasicText(
                    names[i],
                    style = TextStyle(
                        color = if (i == 0) Color(0xFFB9FFE6) else Color(0xCCBFF8FF),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                )
            }
        }

        // верхние элементы управления
        Column(
            Modifier
                .align(Alignment.TopCenter)
                .padding(top = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            LandscapeSwitch(virtual = virtualMode, onSelect = { selectMode(it) })
            if (virtualMode) {
                BasicText(
                    "Место: ${PLACES[placeIdx].title}  ▸",
                    modifier = Modifier
                        .padding(top = 8.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0x66000000))
                        .clickable { placeIdx = (placeIdx + 1) % PLACES.size }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    style = TextStyle(color = Color(0xE6BFF8FF), fontSize = 12.sp, fontWeight = FontWeight.Medium)
                )
            }
        }

        // нижние подписи: курс и состояние рельефа
        val statusText = when {
            camDenied -> "Для режима «Камера» нужен доступ к камере"
            camFailed.value -> "Камера недоступна — виртуальный пейзаж"
            status == ST_REAL && usePlace != 0 -> "Реальный рельеф: ${PLACES[usePlace].title}"
            status == ST_REAL -> "Реальный рельеф вашего места"
            status == ST_LOADING -> "Загружаю рельеф…"
            status == ST_FLAT && virtualMode -> "Местность ровная — горы вымышленные"
            status == ST_FLAT -> "Горизонт ровный — сияние над реальным миром"
            status == ST_ERROR && virtualMode -> "Нет сети или данных высот — горы вымышленные"
            status == ST_ERROR -> "Нет сети или данных высот — рельеф не показан"
            virtualMode -> "Нет координат — горы вымышленные"
            else -> "Нет координат — рельеф не показан"
        }
        val hint = if (!virtualMode && status == ST_REAL) {
            "Проведите пальцем, чтобы совместить хребет с горизонтом · двойной тап — сброс"
        } else null

        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 28.dp, start = 24.dp, end = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            BasicText(
                "${degUi}° ${dirName(degUi)}",
                style = TextStyle(color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            )
            BasicText(
                statusText,
                modifier = Modifier.padding(top = 4.dp),
                style = TextStyle(color = Color(0xB3BFF8FF), fontSize = 12.sp)
            )
            if (hint != null) {
                BasicText(
                    hint,
                    modifier = Modifier.padding(top = 2.dp),
                    style = TextStyle(color = Color(0x99BFF8FF), fontSize = 11.sp)
                )
            }
            if (status == ST_REAL) {
                BasicText(
                    "Высоты: Mapzen / AWS Terrain Tiles",
                    modifier = Modifier.padding(top = 2.dp),
                    style = TextStyle(color = Color(0x66BFF8FF), fontSize = 10.sp)
                )
            }
        }
    }
}

@Composable
private fun LandscapeSwitch(virtual: Boolean, onSelect: (Boolean) -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier
            .clip(shape)
            .border(1.2.dp, Color(0x997DFFD6), shape)
            .background(Color(0x66000000))
    ) {
        LandscapeSegment("Камера", !virtual) { onSelect(false) }
        LandscapeSegment("Виртуальный пейзаж", virtual) { onSelect(true) }
    }
}

@Composable
private fun LandscapeSegment(title: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .background(if (selected) Color(0x337DFFD6) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        BasicText(
            title,
            maxLines = 1,
            style = TextStyle(
                color = if (selected) Color.White else Color(0xB3BFF8FF),
                fontSize = 13.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
            )
        )
    }
}
