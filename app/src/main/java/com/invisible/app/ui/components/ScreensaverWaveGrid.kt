package com.invisible.app.ui.components

import android.graphics.RuntimeShader
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.invisible.app.audio.AudioEngine
import com.invisible.app.audio.MusicPulse
import com.invisible.app.ui.screens.VolumeButton
import com.invisible.app.ui.theme.NeonCyan
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

private const val WG_TAU = (2.0 * PI).toFloat()
private const val WG_HIDE_MS = 3000L          // через сколько кнопка «Выход» скрывается
private const val WG_WAVE_SPEED = 1.5f        // скорость бега непрерывной ряби (рад/с)
private const val WG_RES = 0.72f              // доля разрешения экрана, в которой считается шейдер (дальше растягивается)
private const val WG_MOOD_S = 45f             // сколько секунд длится одно «настроение» (палитра)
private const val WG_BLEND_S = 7f             // за сколько секунд в конце настроение плавно перетекает в следующее
private const val WG_ZC = 3.39f               // центр воронки по глубине (должен совпадать с ZC в шейдере)
private const val WG_BAND_FLOOR = 0.5f        // нижняя граница «потолка» полосы: усиление тихих полос не больше 2x
private const val WG_BAND_UP = 12f            // скорость подъёма уровня полосы (1/с): быстро
private const val WG_BAND_DOWN = 3.0f         // скорость спада уровня полосы (1/с): медленнее
private const val WG_RING_MAX_AGE = 5.5f      // сколько секунд живёт кольцо от удара
private const val WG_RING_GAP_S = 0.20f       // минимальная пауза между кольцами

// палитры «настроений»: 4 цвета от центра воронки к краю (глубина → гребни); жёсткой маджент нет, вместо неё мягкая орхидея
private val WG_PALS = arrayOf(
    // 0 «Спектр»: циан, электрик, фиолет, орхидея
    floatArrayOf(0.08f, 0.85f, 1.00f, 0.14f, 0.34f, 1.00f, 0.60f, 0.22f, 1.00f, 0.85f, 0.46f, 0.98f),
    // 1 «Лёд»: циан, небесный, синий, индиго
    floatArrayOf(0.13f, 0.83f, 0.93f, 0.30f, 0.66f, 1.00f, 0.20f, 0.42f, 1.00f, 0.46f, 0.40f, 1.00f),
    // 2 «Аврора»: мята, циан, фиолет, орхидея
    floatArrayOf(0.18f, 0.95f, 0.60f, 0.13f, 0.83f, 0.93f, 0.55f, 0.45f, 1.00f, 0.85f, 0.46f, 0.98f),
    // 3 «Закат»: фиолет, орхидея, коралл-розовый, тёплый янтарь
    floatArrayOf(0.55f, 0.40f, 1.00f, 0.85f, 0.46f, 0.98f, 1.00f, 0.50f, 0.72f, 1.00f, 0.72f, 0.38f)
)
private val WG_SPD = floatArrayOf(0.85f, 1.30f, 1.00f, 0.80f)   // скорость непрерывной ряби по настроениям

/**
 * Шейдер «Волновая сетка» = сплошная «пластилиновая» 3D-масса (мягкий неоновый пластилин / глянцевый шёлк) с ОДНОЙ глубокой воронкой
 * строго по центру экрана. Ни точек, ни проволочной сетки: каждый пиксель поверхности считается на GPU, поэтому масса гладкая и цельная.
 *
 * 1. Луч из камеры (высота 2,8, наклон вниз ≈49°) ищет поверхность: шаги по запасу высоты с учётом наклона рельефа,
 *    затем 5 шагов бисекции уточняют точку (края складок без ступенек). Центр воронки (ZC) подобран так, что луч из центра экрана
 *    попадает ровно в её дно: воронка стоит посередине экрана. Камера медленно облетает воронку (поворот ±~20°) и дышит по высоте.
 * 2. Рельеф: гауссова воронка + мягкий вал по краю + непрерывная рябь + кольца от ударов музыки. Складки колец «заворачиваются»
 *    гармониками 2θ и 3θ (их фазы медленно плывут), поэтому кольца змеятся и перекатываются, но остаются концентрическими.
 * 3. Радиальный эквалайзер: размах непрерывной ряби на каждом расстоянии от центра задаёт своя из 8 полос [MusicPulse.bands]:
 *    бас у воронки, высокие на дальних кольцах. Каждый удар баса (находится на CPU) рождает кольцо, которое расходится от воронки и гаснет.
 * 4. Нормаль считается конечными разностями высоты; свет честно скользит по складкам.
 * 5. Материал: цвет по глубине и радиусу (палитра «настроения» из 4 цветов, меняется каждые ~45 с), глубина темнее, но не чёрная,
 *    с переливом; френель-кайма, глянцевые неоновые блики на гребнях. Вдали туман в фиолетовую дымку.
 *
 * Геометрия (лучи, фазы) считается во float; итоговый цвет отдаётся в half. Шейдер считается в пониженном разрешении ([WG_RES]).
 */
private const val WAVEGRID_AGSL = """
uniform float2 iR;    // размер буфера в пикселях
uniform float4 iA;    // x = фаза непрерывной ряби (0..2π), y = пульс музыки 0..1.2, z = дрейф палитры, w = фаза медленной зыби (0..2π)
uniform float4 iB;    // (cos φ1, sin φ1, cos φ2, sin φ2): фазы складок колец, считаются на CPU один раз за кадр
uniform float3 iC;    // камера: x и z её положения (облёт воронки), z = добавка к высоте камеры
uniform float2 iCS;   // cos и sin угла облёта: поворот взгляда вокруг вертикали, считается на CPU раз за кадр
uniform float4 iBa;   // уровни частотных полос 0..3 (бас -> низкая середина), уже сглаженные
uniform float4 iBb;   // уровни частотных полос 4..7 (середина -> верха)
uniform float4 iRa;   // возраст 4 колец от ударов в секундах (<0 — кольца нет)
uniform float4 iRs;   // сила 4 колец от ударов
uniform float3 iP0;   // палитра настроения: 4 цвета от глубины к гребням
uniform float3 iP1;
uniform float3 iP2;
uniform float3 iP3;

const float ZC = 3.39;      // центр воронки по глубине: луч из центра экрана попадает ровно в дно воронки
const float CAMY = 2.8;     // высота камеры
const float CA = 0.65998;   // cos наклона камеры (0,85 рад ≈ 48,7° вниз)
const float SA = 0.75128;   // sin наклона камеры

// уровень полосы по номеру
float bv(float i) {
    return i < 0.5 ? iBa.x : (i < 1.5 ? iBa.y : (i < 2.5 ? iBa.z : (i < 3.5 ? iBa.w :
          (i < 4.5 ? iBb.x : (i < 5.5 ? iBb.y : (i < 6.5 ? iBb.z : iBb.w))))));
}

// уровень между соседними полосами (f = 0..7)
float bandAt(float f) {
    float i0 = floor(f);
    return mix(bv(i0), bv(min(i0 + 1.0, 7.0)), f - i0);
}

// одно кольцо от удара: волна расходится от воронки, расширяется и гаснет (вейвлет «мексиканская шляпа»)
float ringH(float r, float age, float amp) {
    if (age < 0.0) {
        return 0.0;
    }
    float rad = 1.3 + 2.6 * age;
    float u = (r - rad) / (0.42 + 0.10 * age);
    if (abs(u) > 3.2) {
        return 0.0;
    }
    return 0.55 * amp * exp(-0.55 * age) * (1.0 - u * u) * exp(-0.5 * u * u);
}

// высота массы в точке (x, z): ОДНА воронка в (0, ZC) с мягким валом по краю, от неё расходятся рябь и кольца от ударов;
// складки колец заворачиваются гармониками 2θ и 3θ (без atan: sin/cos углов считаются из dx/r и dz/r)
float hf(float x, float z) {
    float dx = x;
    float dz = z - ZC;
    float r2 = dx * dx + dz * dz;
    float r = sqrt(r2) + 0.0001;
    float u = dx / r;
    float w = dz / r;
    float s2 = 2.0 * u * w;                      // sin 2θ
    float c2 = u * u - w * w;                    // cos 2θ
    float s3 = 3.0 * w - 4.0 * w * w * w;        // sin 3θ
    float c3 = 4.0 * u * u * u - 3.0 * u;        // cos 3θ
    float rd = 0.34 * (s2 * iB.x + c2 * iB.y) + 0.22 * (s3 * iB.z - c3 * iB.w);
    float grow = smoothstep(0.5, 2.6, r);
    float R = 1.85 + 0.5 * rd * grow;            // вал воронки слегка «дышит» по кругу
    float well = -(1.0 + 0.12 * iA.y) * exp(-r2 / 1.5);
    float lip = 0.42 * exp(-(r - R) * (r - R) / 0.9);
    // радиальный эквалайзер: у воронки бас (полоса 0), на дальних кольцах высокие (полоса 7)
    float bpos = clamp((r - 1.2) / 6.5 * 7.0, 0.0, 7.0);
    float rip = (0.16 + 0.34 * bandAt(bpos)) * sin(2.7 * r + 1.4 * rd * grow - iA.x) * exp(-0.10 * r) * smoothstep(0.9, 2.5, r);
    float swell = 0.06 * sin(0.55 * x + 0.40 * z - iA.w);
    float rings = ringH(r, iRa.x, iRs.x) + ringH(r, iRa.y, iRs.y) + ringH(r, iRa.z, iRs.z) + ringH(r, iRa.w, iRs.w);
    return well + lip + rip + swell + rings;
}

// палитра глубины: 4 цвета настроения от воронки к гребням
float3 pal4(float x) {
    float k = clamp(x, 0.0, 1.0) * 3.0;
    float3 c = mix(iP0, iP1, smoothstep(0.0, 1.0, k));
    c = mix(c, iP2, smoothstep(1.0, 2.0, k));
    c = mix(c, iP3, smoothstep(2.0, 3.0, k));
    return c;
}

half4 main(float2 fc) {
    float f = 0.85 * iR.x;
    float u = (fc.x - 0.5 * iR.x) / f;
    float v = (0.5 * iR.y - fc.y) / f;
    float3 d = normalize(float3(u, v * CA - SA, v * SA + CA));
    // облёт: поворачиваем луч вокруг вертикали; камера при этом стоит на дуге вокруг воронки (iC), и воронка остаётся в центре
    float3 dw = float3(d.x * iCS.x - d.z * iCS.y, d.y, d.x * iCS.y + d.z * iCS.x);
    float camy = CAMY + iC.z;
    float3 hazeC = float3(0.10, 0.030, 0.24);
    float hzv = exp(-max(-d.y, 0.0) * 7.0);
    float3 sky = hazeC * (hzv * hzv) + float3(0.012, 0.008, 0.045);
    if (d.y > -0.03) {
        return half4(half3(sky), 1.0);
    }
    float sy = -d.y;
    float sxz = sqrt(max(1.0 - sy * sy, 0.0));

    // поиск поверхности: шаги по запасу высоты с учётом наклона рельефа
    float t = 0.5;
    float tp = t;
    float hitT = -1.0;
    for (int i = 0; i < 46; i++) {
        float g = camy + d.y * t - hf(iC.x + dw.x * t, iC.y + dw.z * t);
        if (g < 0.003 * t) {
            hitT = t;
            break;
        }
        tp = t;
        t += max(0.015 * t, 0.6 * g / (sy + 1.3 * sxz));
        if (t > 26.0) {
            break;
        }
    }
    if (hitT < 0.0) {
        return half4(half3(sky), 1.0);
    }
    // бисекция между последним «над» и первым «под»
    float lo = tp;
    float hi = hitT;
    for (int k = 0; k < 5; k++) {
        float tm = 0.5 * (lo + hi);
        float g = camy + d.y * tm - hf(iC.x + dw.x * tm, iC.y + dw.z * tm);
        if (g > 0.0) {
            lo = tm;
        } else {
            hi = tm;
        }
    }
    float tt = 0.5 * (lo + hi);
    float x = iC.x + dw.x * tt;
    float z = iC.y + dw.z * tt;
    float h = hf(x, z);

    // нормаль по двум конечным разностям
    float e = 0.04;
    float gx = (hf(x + e, z) - h) / e;
    float gz = (hf(x, z + e) - h) / e;
    float3 n = normalize(float3(-gx, 1.0, -gz));
    float3 L = normalize(float3(-0.35, 0.80, -0.50));
    float3 Hv = normalize(L - dw);
    float diff = clamp(0.5 + 0.5 * dot(n, L), 0.0, 1.0);
    diff = diff * diff * diff;
    float ndv = clamp(dot(n, -dw), 0.0, 1.0);

    // 0 в глубине воронки, 1 на гребнях
    float crest = smoothstep(-0.95, 0.55, h);
    float rr = length(float2(x, z - ZC));
    float hp = clamp(0.60 * smoothstep(0.0, 5.0, rr) + 0.40 * crest + 0.10 * sin(iA.z) + 0.08 * n.x, 0.0, 1.0);
    float3 base = pal4(hp);

    // тело: в глубине плавное затемнение, но не чёрное
    float ao = smoothstep(-1.05, 0.15, h);
    float3 col = base * (0.035 + 1.10 * diff) * mix(0.16, 1.0, ao);
    // перелив в глубине воронки: цвет скользит по склону
    float3 irid = pal4(fract(hp * 1.4 + 0.45 * h + 0.25 * sin(iA.z * 1.3)));
    col += irid * (1.0 - ao) * 0.10;
    // холодная контровая подсветка с дальней стороны
    float3 L2 = normalize(float3(0.60, 0.35, 0.70));
    float rimL = clamp(dot(n, L2), 0.0, 1.0);
    col += pal4(hp + 0.35) * rimL * rimL * rimL * 0.14;

    // френель-кайма с отражением «неба»
    float3 rf = reflect(dw, n);
    float3 env = mix(float3(0.06, 0.02, 0.18), pal4(0.55 + 0.35 * rf.x) * 0.9, smoothstep(-0.2, 0.8, rf.y));
    float fres = pow(1.0 - ndv, 4.0);
    col += env * fres * (0.38 + 0.22 * iA.y);

    // глянцевые блики на гребнях: широкий мягкий и острый
    float nh = clamp(dot(n, Hv), 0.0, 1.0);
    float spec = pow(nh, 60.0) * 0.28 + pow(nh, 300.0) * 0.90;
    col += mix(float3(1.0, 0.90, 1.0), base, 0.30) * spec * (0.35 + 0.65 * crest) * (0.70 + 0.45 * iA.y);
    // неоновая подсветка самих гребней: вспыхивает в такт музыке
    col += base * crest * crest * crest * (0.14 + 0.22 * iA.y);

    float fog = exp(-tt * 0.07);
    col = mix(hazeC, col, fog);
    col = 1.0 - exp(-col * 1.3);

    // дизеринг ±0.5/255: убирает ступеньки градиента, зерном не выглядит
    float dn = fract(52.9829189 * fract(dot(fc, float2(0.06711056, 0.00583715)))) - 0.5;
    col = clamp(col + float3(dn * (1.0 / 255.0)), float3(0.0), float3(1.0));
    return half4(half3(col), 1.0);
}
"""

/** Всё состояние эффекта: числа и один шейдер на всё время жизни экрана. В кадре ничего не создаётся (Zero-GC). */
private class WaveGridState {
    var lastT = -1f
    var clock = 0f
    var ph1 = 0f
    var phA = 0f
    var phB = 0f
    var phC = 0f
    var hueT = 0f

    // музыка
    var peak = 0.3f
    var beat = 0f
    val bn = FloatArray(MusicPulse.BAND_COUNT)   // уровни 8 полос после лёгкой подгонки усиления
    val bs = FloatArray(MusicPulse.BAND_COUNT)   // те же уровни после сглаживания: быстрый подъём, медленный спад
    val bpk = FloatArray(MusicPulse.BAND_COUNT) { 1f }   // медленный «потолок» каждой полосы для подгонки усиления

    // удары баса -> кольца (4 штуки по кругу)
    var bassPk = 0.3f
    var bassAvg = 0f
    var sinceBeat = 1f
    val ringAge = FloatArray(4) { -1f }
    val ringAmp = FloatArray(4)

    val pal = FloatArray(12)

    /** Кнопка «Выход» была видна в момент касания: только такое касание может её нажать. */
    var armed = false

    var shader: RuntimeShader? = null
    var brush: ShaderBrush? = null
    var failed = false

    fun ensureShader() {
        if (shader == null && !failed) {
            try {
                val s = RuntimeShader(WAVEGRID_AGSL)
                shader = s
                brush = ShaderBrush(s)
            } catch (_: Throwable) {
                failed = true
            }
        }
    }

    /** Запускает новое кольцо: свободный слот или самое старое кольцо. */
    fun spawnRing(power: Float) {
        var k = 0
        for (i in 0 until 4) {
            if (ringAge[i] < 0f) {
                k = i
                break
            }
            if (ringAge[i] > ringAge[k]) k = i
        }
        ringAge[k] = 0f
        ringAmp[k] = (0.55f + 0.75f * power).coerceAtMost(1.3f)
    }
}

/**
 * Заставка «Волновая сетка»: сплошная текучая «пластилиновая» 3D-масса (без точек и сетки) с одной глубокой воронкой строго по центру
 * экрана. В такт музыке ([MusicPulse], если включено «движение в такт»): каждый удар баса рождает кольцо, расходящееся от воронки,
 * а рябь на разных расстояниях от центра отвечает за разные частотные полосы (радиальный эквалайзер: бас у воронки, высокие на краю).
 * Камера медленно облетает воронку, каждые ~45 с меняется «настроение» (палитра). Идёт бесконечно, пока пользователь сам
 * не выйдет: кнопкой «Выход» или жестом «Назад». Кнопка через 3 с плавно гаснет и возвращается на 3 с от любого касания; невидимая
 * кнопка не нажимается (первое касание её только показывает). Касания волны не вызывают.
 */
@Composable
fun WaveGridScreensaver(onExit: () -> Unit) {
    BackHandler { onExit() }
    // пульсом управляет MainActivity по настройке «Настройки → Заставка → движение в такт»: здесь его принудительно не включаем
    val time = frameSeconds()
    val st = remember { WaveGridState() }
    var touchTick by remember { mutableIntStateOf(0) }
    var shown by remember { mutableStateOf(true) }
    LaunchedEffect(touchTick) {
        shown = true
        delay(WG_HIDE_MS)
        shown = false
    }
    val btnAlpha = animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = tween(if (shown) 140 else 700),
        label = "waveGridExitAlpha"
    )

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(Unit) {
                awaitEachGesture {
                    // касание только показывает кнопку «Выход»; смотрим первыми и ничего не поглощаем, кнопка под пальцем остаётся рабочей
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    st.armed = btnAlpha.value > 0.6f
                    touchTick++
                }
            }
    ) {
        // сам слой рисуется в уменьшенном буфере (WG_RES) и растягивается на весь экран: GPU считает заметно меньше пикселей
        Box(
            Modifier
                .layout { measurable, constraints ->
                    val fw = constraints.maxWidth
                    val fh = constraints.maxHeight
                    val lw = max(1, (fw * WG_RES).toInt())
                    val lh = max(1, (fh * WG_RES).toInt())
                    val placeable = measurable.measure(Constraints.fixed(lw, lh))
                    val sx = fw.toFloat() / lw
                    val sy = fh.toFloat() / lh
                    layout(fw, fh) {
                        placeable.placeWithLayer(0, 0) {
                            transformOrigin = TransformOrigin(0f, 0f)
                            scaleX = sx
                            scaleY = sy
                            compositingStrategy = CompositingStrategy.Offscreen
                        }
                    }
                }
                .drawWithCache {
                    val w = size.width
                    val h = size.height
                    // запасной вариант, если шейдер не поддержан: простой градиент орхидея → синий
                    val fallback = Brush.linearGradient(
                        listOf(Color(0xFF8A3FD0), Color(0xFF5A1FB0), Color(0xFF1F2FA0)),
                        start = Offset(0f, h * 0.5f),
                        end = Offset(w, h * 0.5f)
                    )
                    st.ensureShader()
                    onDrawBehind {
                        drawWaveGrid(st, time.value, w, h, fallback)
                    }
                }
        )
        VolumeButton(
            text = "Выход",
            color = NeonCyan,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 36.dp)
                .graphicsLayer { alpha = btnAlpha.value },
            onClick = {
                if (st.armed) {
                    AudioEngine.back()
                    onExit()
                }
            }
        )
    }
}

private fun DrawScope.drawWaveGrid(st: WaveGridState, t: Float, w: Float, h: Float, fallback: Brush) {
    // ---- время кадра
    val dt = if (st.lastT < 0f) 0.008f else (t - st.lastT).coerceIn(0f, 0.05f)
    st.lastT = t
    st.clock += dt
    val ck = st.clock

    // ---- «настроение»: палитра плавно перетекает из одной в другую каждые WG_MOOD_S секунд
    val mf = ck / WG_MOOD_S
    val mi = mf.toInt()
    val bw = WG_BLEND_S / WG_MOOD_S
    val bx = ((mf - mi - (1f - bw)) / bw).coerceIn(0f, 1f)
    val kb = bx * bx * (3f - 2f * bx)
    val ia = mi % WG_PALS.size
    val ib = (mi + 1) % WG_PALS.size
    val pa = WG_PALS[ia]
    val pb = WG_PALS[ib]
    for (j in 0 until 12) {
        st.pal[j] = pa[j] + (pb[j] - pa[j]) * kb
    }
    val moodSpd = WG_SPD[ia] + (WG_SPD[ib] - WG_SPD[ia]) * kb

    // ---- музыка: нормируем и мягко сглаживаем; без звука остаётся спокойное «дыхание»
    val raw = MusicPulse.bass.floatValue * 0.7f + MusicPulse.mid.floatValue * 0.3f
    st.peak = max(0.25f, max(st.peak - dt * 0.05f, raw))
    val tgt = (raw / st.peak).coerceIn(0f, 1f)
    st.beat += (tgt - st.beat) * min(1f, dt * (if (tgt > st.beat) 3.0f else 1.4f))
    val breath = 0.5f + 0.5f * sin(ck * 1.1f)
    val pulse = (st.beat + 0.20f * breath + MusicPulse.treb.floatValue * 0.2f).coerceIn(0f, 1.2f)
    val speed = (1f + 0.22f * pulse) * moodSpd

    // ---- 8 полос: у каждой свой медленный «потолок» (усиление не больше 2x), затем сглаживание: быстро вверх, медленнее вниз
    val src = MusicPulse.bands
    for (i in 0 until MusicPulse.BAND_COUNT) {
        val v = src[i].coerceIn(0f, 1f)
        st.bpk[i] = max(WG_BAND_FLOOR, max(st.bpk[i] - dt * 0.04f, v))
        st.bn[i] = (v / st.bpk[i]).coerceIn(0f, 1f)
        val k = if (st.bn[i] > st.bs[i]) WG_BAND_UP else WG_BAND_DOWN
        st.bs[i] += (st.bn[i] - st.bs[i]) * min(1f, dt * k)
    }

    // ---- удары баса: резкий скачок нормированного баса над его медленным средним рождает кольцо
    for (i in 0 until 4) {
        if (st.ringAge[i] >= 0f) {
            st.ringAge[i] += dt
            if (st.ringAge[i] > WG_RING_MAX_AGE) st.ringAge[i] = -1f
        }
    }
    val bassRaw = MusicPulse.bass.floatValue
    st.bassPk = max(0.2f, max(st.bassPk - dt * 0.05f, bassRaw))
    val bnorm = (bassRaw / st.bassPk).coerceIn(0f, 1f)
    st.sinceBeat += dt
    if (bnorm > 0.35f && bnorm - st.bassAvg > 0.16f && st.sinceBeat > WG_RING_GAP_S) {
        st.spawnRing(bnorm)
        st.sinceBeat = 0f
    }
    st.bassAvg += (bnorm - st.bassAvg) * min(1f, dt * 2.5f)

    // фазы копятся, поэтому скорость меняется без скачков; по модулю 2π, чтобы float не терял точность
    st.ph1 = (st.ph1 + dt * WG_WAVE_SPEED * speed) % WG_TAU
    st.phA = (st.phA + dt * 0.50f) % WG_TAU
    st.phB = (st.phB + dt * 0.40f) % WG_TAU
    st.phC = (st.phC + dt * 0.30f) % WG_TAU        // очень медленная общая зыбь поверхности
    st.hueT += dt * 0.035f
    val hd = st.hueT * 8f                           // медленный дрейф цвета (в шейдере sin)

    // ---- камера: медленный облёт воронки по дуге (воронка остаётся в центре экрана) и лёгкое «дыхание» по высоте;
    // cos и sin угла считаются здесь один раз за кадр
    val psi = 0.30f * sin(ck * 0.10f) + 0.10f * sin(ck * 0.063f + 1f)
    val cps = cos(psi)
    val sps = sin(psi)
    val camX = WG_ZC * sps
    val camZ = WG_ZC * (1f - cps)
    val camDy = 0.18f * sin(ck * 0.08f)

    val sh = st.shader
    val br = st.brush
    if (sh != null && br != null && !st.failed) {
        try {
            val p = st.pal
            val bs = st.bs
            val ra = st.ringAge
            val rs = st.ringAmp
            sh.setFloatUniform("iR", w, h)
            sh.setFloatUniform("iA", st.ph1, pulse, hd, st.phC)
            sh.setFloatUniform("iB", cos(st.phA), sin(st.phA), cos(st.phB), sin(st.phB))
            sh.setFloatUniform("iC", camX, camZ, camDy)
            sh.setFloatUniform("iCS", cps, sps)
            sh.setFloatUniform("iBa", bs[0], bs[1], bs[2], bs[3])
            sh.setFloatUniform("iBb", bs[4], bs[5], bs[6], bs[7])
            sh.setFloatUniform("iRa", ra[0], ra[1], ra[2], ra[3])
            sh.setFloatUniform("iRs", rs[0], rs[1], rs[2], rs[3])
            sh.setFloatUniform("iP0", p[0], p[1], p[2])
            sh.setFloatUniform("iP1", p[3], p[4], p[5])
            sh.setFloatUniform("iP2", p[6], p[7], p[8])
            sh.setFloatUniform("iP3", p[9], p[10], p[11])
            drawRect(brush = br)
            return
        } catch (_: Throwable) {
            st.failed = true
        }
    }
    drawRect(fallback)
}
