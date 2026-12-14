package com.invisible.app.ui.screens

import android.content.Context
import android.graphics.RuntimeShader
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * Режим компаса «Видимое поле».
 *
 *  - Десятки тысяч «железных опилок» (один AGSL-шейдер, без частиц) выстраиваются по
 *    силовым линиям поля: поле Земли + диполь самой капли + диполь внешнего магнита.
 *  - Внешний магнит определяется по реальному магнитометру (TYPE_MAGNETIC_FIELD):
 *    поднесите магнит/металл к телефону — опилки закрутятся вокруг него.
 *  - Ферромагнитная капля: главный шип тянется на север (направление из ROTATION_VECTOR),
 *    венец малых шипов, пружинная инерция.
 *  - Линза «жидкое стекло»: преломление, хроматическая аберрация, блики.
 *  - Север «под курсом» держится 0.5 с: ударная волна света + вибрация.
 *
 * Использование:
 *     CompassMagneticField(Modifier.fillMaxSize())
 * или готовый экран:
 *     MagneticCompassScreen(onBack = { navController.popBackStack() })
 *
 * Требует API 33+ (AGSL). Ничего из существующего кода проекта не затрагивает.
 */

private const val PI_F = 3.14159265f

private const val MAGNETIC_FIELD_SHADER = """
uniform float2 iResolution;
uniform float iTime;
uniform float2 iNorth;
uniform float2 iNorthLag;
uniform float2 iMag;
uniform float iAnom;
uniform float iField;
uniform float iLock;
uniform float iPulse;
uniform float iNoise;

const float CELL = 0.014;
const float R0 = 0.13;
const float RL = 0.46;

float hash12(float2 p) {
  float3 p3 = fract(float3(p.x, p.y, p.x) * 0.1031);
  p3 += dot(p3, float3(p3.y, p3.z, p3.x) + 33.33);
  return fract((p3.x + p3.y) * p3.z);
}

float2 fieldAt(float2 q, float2 nrm, float2 mpos) {
  float2 B = nrm;
  float r2 = dot(q, q) + 0.0006;
  float r = sqrt(r2);
  float2 rh = q / r;
  float2 m = nrm * (0.0035 * iField);
  B += (3.0 * dot(m, rh) * rh - m) / (r2 * r);
  float2 d = q - mpos;
  float rd2 = dot(d, d) + 0.002;
  float rd = sqrt(rd2);
  float2 dh = d / rd;
  float2 mm = iMag * (0.02 * iAnom);
  B += (3.0 * dot(mm, dh) * dh - mm) / (rd2 * rd);
  return B;
}

float3 filings(float2 q, float2 mpos, float minDim) {
  float2 g = q / CELL;
  float2 id = floor(g);
  float2 f = fract(g) - 0.5;
  float h1 = hash12(id);
  float h2 = hash12(id + 17.7);
  float2 cq = (id + 0.5) * CELL;
  float2 nn = normalize(mix(iNorth, iNorthLag, h1) + float2(0.0001, 0.0));
  float2 B = fieldAt(cq, nn, mpos);
  float bl = length(B);
  float ang = atan(B.y, B.x);
  ang += iNoise * 0.9 * sin(iTime * 6.0 + h2 * 40.0);
  ang += 0.05 * sin(iTime * 1.3 + h1 * 30.0);
  float2 p = f - (float2(h1, h2) - 0.5) * 0.12;
  float c = cos(ang);
  float s = sin(ang);
  float u = p.x * c + p.y * s;
  float v = -p.x * s + p.y * c;
  float L = 0.30 + 0.08 * h2;
  float px = 1.0 / (minDim * CELL);
  float th = 0.11;
  float d = length(float2(max(abs(u) - L, 0.0), v));
  float a = 1.0 - smoothstep(th - px * 0.6, th + px * 0.6, d);
  float3 base = mix(float3(0.10, 0.30, 1.00), float3(0.00, 0.95, 1.00), clamp(bl * 0.45, 0.0, 1.0));
  float mi = iAnom * exp(-length(cq - mpos) * 3.5);
  base = mix(base, float3(1.00, 0.12, 0.90), clamp(mi * 1.5, 0.0, 1.0));
  base = mix(base, float3(0.35, 1.00, 0.75), iLock * 0.25);
  float br = a * clamp(0.28 + 0.40 * bl, 0.25, 1.5);
  return base * br;
}

float dropSD(float2 q) {
  float r = length(q);
  float ph = atan(q.y, q.x);
  float phn = atan(iNorth.y, iNorth.x);
  float dl = ph - phn;
  float dw = atan(sin(dl), cos(dl));
  float side = 0.5 + 0.5 * cos(dl);
  float fld = clamp(iField, 0.5, 1.3);
  float cs = 0.5 + 0.5 * cos(13.0 * dl + 0.4 * sin(iTime * 0.8));
  float crown = pow(cs, 4.0) * (0.22 + 0.40 * side * side) * fld;
  crown *= 1.0 + iNoise * 0.35 * sin(iTime * 9.0 + dl * 23.0);
  float mainS = exp(-abs(dw) * 9.0) * (1.2 + 0.4 * iLock) * fld;
  float southS = exp(-abs(abs(dw) - 3.14159) * 10.0) * 0.45 * fld;
  float rr = R0 * (1.0 + crown + mainS + southS) * (1.0 + 0.03 * sin(iTime * 1.6));
  rr = min(rr, 0.43);
  float steep = (crown + mainS + southS) * 1.4;
  return (r - rr) / (1.0 + steep);
}

half4 main(float2 fragCoord) {
  float mn = min(iResolution.x, iResolution.y);
  float2 q = (fragCoord - 0.5 * iResolution) / mn;
  float r = length(q);
  float px = 1.5 / mn;
  float2 mpos = iMag * 0.5;

  float3 col = mix(float3(0.012, 0.016, 0.028), float3(0.02, 0.06, 0.11), exp(-r * 2.2));
  col += float3(0.0, 0.05, 0.08) * iLock * exp(-r * 3.0);
  col += float3(0.25, 0.0, 0.22) * iAnom * exp(-length(q - mpos) * 4.0);

  float lensMask = 1.0 - smoothstep(RL - px, RL + px, r);
  col = mix(col, col * 0.8 + float3(0.0, 0.012, 0.025), lensMask);

  float u = clamp(r / RL, 0.0, 1.0);
  float2 ql = q;
  if (r < RL) {
    ql = q * (0.82 + 0.68 * u * u * u);
  }
  float3 fcol = filings(ql, mpos, mn);
  if (r < RL && u > 0.55) {
    float ca = 0.035 * (u - 0.55) / 0.45;
    float3 fr = filings(ql * (1.0 + ca), mpos, mn);
    float3 fb = filings(ql * (1.0 - ca), mpos, mn);
    fcol = float3(fr.x, fcol.y, fb.z);
  }
  col += fcol * mix(0.5, 1.0, lensMask);

  if (r < 0.5) {
    float d0 = dropSD(q);
    if (d0 < px * 3.0) {
      float e = 0.003;
      float dx = dropSD(q + float2(e, 0.0)) - dropSD(q - float2(e, 0.0));
      float dy = dropSD(q + float2(0.0, e)) - dropSD(q - float2(0.0, e));
      float2 g = float2(dx, dy) / (2.0 * e);
      float2 gn = g / (length(g) + 0.0001);
      float depth = clamp(-d0 / 0.045, 0.0, 1.0);
      float3 N = normalize(float3(gn * (1.0 - depth * depth) * 0.95, 0.35 + 0.65 * depth));
      float3 Rf = reflect(float3(0.0, 0.0, -1.0), N);
      float sky = 0.5 + 0.5 * Rf.y;
      float3 env = mix(float3(0.01, 0.012, 0.02), float3(0.10, 0.13, 0.18), sky * sky);
      float box1 = smoothstep(0.80, 0.97, dot(Rf, normalize(float3(-0.55, -0.7, 0.6))));
      float box2 = smoothstep(0.88, 0.99, dot(Rf, normalize(float3(0.7, 0.3, 0.55))));
      env += float3(0.9, 0.95, 1.0) * box1 * 1.3 + float3(0.2, 0.9, 1.0) * box2;
      env += float3(0.0, 0.9, 1.0) * pow(clamp(0.5 - 0.5 * Rf.x, 0.0, 1.0), 6.0) * 0.5;
      env += float3(1.0, 0.0, 0.8) * pow(clamp(0.5 + 0.5 * Rf.x, 0.0, 1.0), 6.0) * 0.5;
      float fres = pow(1.0 - clamp(N.z, 0.0, 1.0), 2.5);
      float3 dropCol = float3(0.004, 0.005, 0.008) + env * (0.18 + 0.82 * fres);
      dropCol += float3(0.0, 0.8, 1.0) * pow(1.0 - depth, 4.0) * (0.25 + 0.25 * iLock);
      float m = 1.0 - smoothstep(-px, px, d0);
      col = mix(col, dropCol, m);
    }
  }

  float ang = atan(q.y, q.x);
  float ringR = 1.0 - smoothstep(0.0, 0.010, abs(r - RL * 1.004));
  float ringG = 1.0 - smoothstep(0.0, 0.010, abs(r - RL));
  float ringB = 1.0 - smoothstep(0.0, 0.010, abs(r - RL * 0.996));
  float spec = pow(max(cos(ang + 2.356), 0.0), 8.0) + 0.4 * pow(max(cos(ang - 0.785), 0.0), 10.0);
  float band = 1.0 - smoothstep(0.0, 0.07, abs(r - (RL - 0.01)));
  col += float3(ringR, ringG, ringB) * (0.25 + 0.9 * spec) * float3(0.6, 0.9, 1.0);
  col += float3(0.7, 0.9, 1.0) * spec * band * 0.35;
  col += float3(0.0, 0.25, 0.35) * (1.0 - smoothstep(0.0, 0.10, RL - r)) * lensMask * 0.18;

  if (iPulse < 1.0) {
    float pr = iPulse * 0.9;
    float dd = (r - pr) / 0.03;
    col += float3(0.3, 1.0, 0.9) * exp(-dd * dd) * (1.0 - iPulse) * 1.2;
  }

  col *= 1.0 - 0.4 * smoothstep(0.6, 1.3, r);
  return half4(half3(clamp(col, 0.0, 1.0)), half(1.0));
}
"""

/** Снимок датчиков: пишется из колбэка, читается в кадровом цикле. Без аллокаций. */
private class MagSnapshot {
    @Volatile var nx = 0f
    @Volatile var ny = -1f
    @Volatile var nLen = 0f
    @Volatile var hasRot = false
    @Volatile var bx = 0f
    @Volatile var by = 0f
    @Volatile var bz = 0f
    @Volatile var hasMag = false
    @Volatile var accuracy = 3
}

/** Значения юниформов шейдера: обычные поля + один счётчик кадров для перерисовки. */
private class FieldUniforms {
    val tick = mutableIntStateOf(0)
    var time = 0f
    var nAng = -PI_F / 2f
    var lagAng = -PI_F / 2f
    var mx = 0f
    var my = -1f
    var anom = 0f
    var field = 1f
    var lock = 0f
    var pulse = 1f
    var noise = 0f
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
private fun rememberMagSnapshot(): MagSnapshot {
    val context = LocalContext.current
    val snap = remember { MagSnapshot() }
    DisposableEffect(context) {
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val rot = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        val mag = sm.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
        val rm = FloatArray(9)
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent?) {
                val e = event ?: return
                when (e.sensor.type) {
                    Sensor.TYPE_ROTATION_VECTOR -> {
                        SensorManager.getRotationMatrixFromVector(rm, e.values)
                        // Север в системе координат устройства: строка 1 матрицы R.
                        // На экране (y вниз): (R[3], -R[4]).
                        val nx = rm[3]
                        val ny = -rm[4]
                        val len = hypot(nx, ny)
                        if (len > 0.2f) {
                            snap.nx = nx / len
                            snap.ny = ny / len
                        }
                        snap.nLen = len
                        snap.hasRot = true
                    }
                    Sensor.TYPE_MAGNETIC_FIELD -> {
                        if (!snap.hasMag) {
                            snap.bx = e.values[0]
                            snap.by = e.values[1]
                            snap.bz = e.values[2]
                            snap.hasMag = true
                        } else {
                            val a = 0.3f
                            snap.bx += (e.values[0] - snap.bx) * a
                            snap.by += (e.values[1] - snap.by) * a
                            snap.bz += (e.values[2] - snap.bz) * a
                        }
                    }
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
                if (sensor?.type == Sensor.TYPE_MAGNETIC_FIELD) snap.accuracy = accuracy
            }
        }
        rot?.let { sm.registerListener(listener, it, SensorManager.SENSOR_DELAY_GAME) }
        mag?.let { sm.registerListener(listener, it, SensorManager.SENSOR_DELAY_GAME) }
        onDispose { sm.unregisterListener(listener) }
    }
    return snap
}

@Composable
fun CompassMagneticField(modifier: Modifier = Modifier) {
    val snap = rememberMagSnapshot()
    val u = remember { FieldUniforms() }
    val shader = remember { RuntimeShader(MAGNETIC_FIELD_SHADER) }
    val brush = remember { ShaderBrush(shader) }
    val haptic = LocalHapticFeedback.current

    val degState = remember { mutableIntStateOf(-1) }
    val utState = remember { mutableIntStateOf(0) }
    val uncalState = remember { mutableStateOf(false) }
    val lockState = remember { mutableStateOf(false) }

    LaunchedEffect(snap) {
        var last = 0L
        var t0 = 0L
        var vNorth = 0f
        var vLag = 0f
        var locked = false
        var holdT = 0f
        var pulseStart = -10f
        var mxs = 0f
        var mys = -1f
        var lastUi = -1f
        while (true) {
            val now = withFrameNanosCompat()
            if (t0 == 0L) {
                t0 = now
                last = now
            }
            val dt = ((now - last) / 1e9f).coerceIn(0.001f, 0.033f)
            last = now
            val t = (now - t0) / 1e9f
            u.time = t

            // Целевое направление на север (экран, y вниз)
            var tx = 0f
            var ty = -1f
            var tlen = 0f
            if (snap.hasRot) {
                tx = snap.nx
                ty = snap.ny
                tlen = snap.nLen
            } else if (snap.hasMag) {
                val l = hypot(snap.bx, snap.by)
                if (l > 1f) {
                    tx = snap.bx / l
                    ty = -snap.by / l
                    tlen = 1f
                }
            }
            val tAng = atan2(ty, tx)

            // Пружины: основная (лёгкий перелёт) и «запаздывающая» для опилок
            val e1 = wrapPi(tAng - u.nAng)
            vNorth += (e1 * 70f - vNorth * 10.5f) * dt
            u.nAng = wrapPi(u.nAng + vNorth * dt)
            val e2 = wrapPi(tAng - u.lagAng)
            vLag += (e2 * 16f - vLag * 6.5f) * dt
            u.lagAng = wrapPi(u.lagAng + vLag * dt)

            // Реальное магнитное поле
            val bx = snap.bx
            val by = snap.by
            val bz = snap.bz
            val mag = if (snap.hasMag) sqrt(bx * bx + by * by + bz * bz) else 0f
            val aT = if (snap.hasMag) smooth01(75f, 160f, mag) else 0f
            u.anom += (aT - u.anom) * (1f - exp(-dt * 6f))
            val fT = if (snap.hasMag) (mag / 50f).coerceIn(0.5f, 1.4f) else 1f
            u.field += (fT - u.field) * (1f - exp(-dt * 4f))

            val ipl = hypot(bx, by)
            val k = 1f - exp(-dt * 8f)
            if (ipl > 4f) {
                mxs += (bx / ipl - mxs) * k
                mys += (-by / ipl - mys) * k
            }
            val ml = hypot(mxs, mys)
            if (ml > 0.05f) {
                u.mx = mxs / ml
                u.my = mys / ml
            } else {
                u.mx = 0f
                u.my = -1f
            }

            // Шум: низкая точность калибровки и сильные помехи
            val nT = when (snap.accuracy) {
                3 -> 0f
                2 -> 0.12f
                1 -> 0.5f
                else -> 0.9f
            }
            u.noise += (max(nT, u.anom * 0.5f) - u.noise) * (1f - exp(-dt * 3f))

            // Фиксация севера: север строго вверх, телефон лежит почти горизонтально
            val err = abs(wrapPi(tAng + PI_F / 2f))
            val flat = tlen > 0.6f
            val th = if (locked) 0.07f else 0.04f
            if (flat && err < th) {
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
            u.lock += ((if (locked) 1f else 0f) - u.lock) * (1f - exp(-dt * 5f))
            u.pulse = ((t - pulseStart) / 1.4f).coerceIn(0f, 1f)

            u.tick.intValue += 1

            // Редкое обновление текстов
            if (t - lastUi > 0.2f) {
                lastUi = t
                val deg = if (tlen > 0.35f) {
                    ((Math.toDegrees(atan2(-tx, -ty).toDouble()) + 360.0) % 360.0).roundToInt() % 360
                } else -1
                if (deg != degState.intValue) degState.intValue = deg
                val ut = mag.roundToInt()
                if (ut != utState.intValue) utState.intValue = ut
                val unc = u.noise > 0.4f
                if (unc != uncalState.value) uncalState.value = unc
                if (locked != lockState.value) lockState.value = locked
            }
        }
    }

    Box(modifier.fillMaxSize().background(Color.Black)) {
        Canvas(Modifier.fillMaxSize()) {
            @Suppress("UNUSED_VARIABLE")
            val subscribe = u.tick.intValue
            shader.setFloatUniform("iResolution", size.width, size.height)
            shader.setFloatUniform("iTime", u.time)
            shader.setFloatUniform("iNorth", cos(u.nAng), sin(u.nAng))
            shader.setFloatUniform("iNorthLag", cos(u.lagAng), sin(u.lagAng))
            shader.setFloatUniform("iMag", u.mx, u.my)
            shader.setFloatUniform("iAnom", u.anom)
            shader.setFloatUniform("iField", u.field)
            shader.setFloatUniform("iLock", u.lock)
            shader.setFloatUniform("iPulse", u.pulse)
            shader.setFloatUniform("iNoise", u.noise)
            drawRect(brush = brush)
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
                text = if (d >= 0) "$d° ${dirName(d)}" else "—",
                style = TextStyle(
                    color = if (lockState.value) Color(0xFF7DFFD6) else Color(0xFFBFF8FF),
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Light,
                    letterSpacing = 2.sp
                )
            )
            BasicText(
                text = "Поле ${utState.intValue} µT",
                style = TextStyle(color = Color(0x99BFF8FF), fontSize = 13.sp, letterSpacing = 1.sp)
            )
            if (uncalState.value) {
                BasicText(
                    text = "Поле шумит: покачайте телефон «восьмёркой»",
                    style = TextStyle(color = Color(0xCCFF7AD9), fontSize = 12.sp),
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
        }
    }
}

/** Готовый экран: режим на весь экран + системная кнопка «Назад». */
@Composable
fun MagneticCompassScreen(onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    CompassMagneticField(Modifier.fillMaxSize())
}

private suspend fun withFrameNanosCompat(): Long =
    androidx.compose.runtime.withFrameNanos { it }
