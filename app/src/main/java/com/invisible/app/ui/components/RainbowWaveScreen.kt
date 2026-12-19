package com.invisible.app.ui.components

import android.graphics.RuntimeShader
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import kotlin.math.max
import kotlin.math.min

/**
 * Шейдер «Радужная волна»: мягкая шёлковая лента с шлейфом, как в wave_widget.py (режим "idle").
 *
 * В оригинале шлейф делает «обратная связь»: прошлый кадр чуть расширяется от центра, тускнеет и размывается.
 * Здесь тот же результат считается без буфера: для каждого пикселя складываются [N] прошлых положений волны
 * (каждое: сдвинутая фаза, чуть большая высота, мягче и слабее предыдущего). Две волны с разными фазами
 * образуют «ленту». Шагов 12: на большой волне этого хватает, а считать легче. Считается только в полосе вокруг волны, поэтому лёгкий для GPU.
 */
private const val RAINBOW_AGSL = """
uniform float2 iR;    // x = ширина, y = высота полосы (px)
uniform float4 iA;    // x = фаза, y = сдвиг оттенка 0..1, z = всплеск яркости всей ленты на сильный удар (beatFlash) 0..1, w = опорная высота волны (px)
uniform float4 iB;    // x = уровень музыки 0..1, y = «выброс» шлейфа на сильный удар 0..1, z = высокие частоты 0..1, w = «удар» (всплеск над средним) 0..1
uniform float iOY;    // смещение полосы по вертикали (px), чтобы координаты волны были локальными

const float TAU = 6.2831853;
const int N = 12;

float3 hsv(float h, float s, float v) {
    float3 k = fract(float3(h) + float3(1.0, 0.6666667, 0.3333333));
    float3 p = abs(k * 6.0 - 3.0);
    float3 rgb = clamp(p - 1.0, 0.0, 1.0);
    return v * mix(float3(1.0), rgb, s);
}

half4 main(float2 fc) {
    float2 q = float2(fc.x, fc.y - iOY);
    float W = iR.x;
    float H = iA.w;
    float cy = iR.y * 0.5;
    float t = q.x / W;
    float env = pow(max(sin(3.1415927 * t), 0.0), 0.6);
    float sk = 0.5 * (H / 340.0 + W / 1000.0);   // масштаб профиля: среднее по высоте и ширине (эталон: окно 1000x340)

    // цвет зависит только от положения по x: считаем один раз (сдвиг оттенка шлейфа за 1,3 с ничтожен)
    float3 col1 = hsv(iA.y + t * 0.98, mix(0.90, 1.0, iB.z), 0.75 * (1.0 + 0.25 * iB.z));
    float3 col2 = hsv(iA.y + 0.5 + t * 0.95, mix(0.75, 1.0, iB.z), 0.55 * (1.0 + 0.25 * iB.z));

    float3 acc1 = float3(0.0);
    float3 acc2 = float3(0.0);
    for (int n = 0; n < N; n++) {
        float fn = float(n);
        float pn = iA.x - fn * 0.092 * (1.0 + 0.5 * iB.y);   // на удар шлейф вытягивается
        float c = 1.45 + 0.3 * sin(pn * 0.06);          // меньше волн на экране = плавные округлые дуги
        float br = (1.0 + 0.08 * sin(pn * 0.18)) * (1.0 + 0.10 * iB.x + 0.22 * iB.w);   // волна «дышит» в такт
        float sc = exp((0.026 + 0.030 * iB.y) * fn);              // шлейф «расходится» от центра, как в оригинале
        float wgt = 1.33 * exp(-(0.140 - 0.035 * iB.y) * fn) / (1.0 + 0.133 * fn);
        float glow = 1.0 + 0.15 * iB.x + 0.35 * iB.w + 0.45 * iA.z;    // на бас и на удар ореол шире
        float sgC = 7.3 * sk * glow * (1.0 + 0.133 * fn);
        float sgG = 22.0 * sk * glow * (1.0 + 0.133 * fn);

        float y1 = (sin(TAU * c * t + pn) + 0.12 * sin(TAU * c * 2.3 * t - pn * 1.4)) / 1.15 * 0.20;
        float y2 = sin(TAU * c * t - pn * 0.5 + 1.2) * 0.13;
        float d1 = abs(q.y - (cy + y1 * env * H * br * sc));
        float d2 = abs(q.y - (cy + y2 * env * H * br * sc));
        float a1 = 0.7 * exp(-(d1 / sgC) * (d1 / sgC)) + 0.55 * exp(-(d1 / sgG) * (d1 / sgG));
        float a2 = 0.7 * exp(-(d2 / sgC) * (d2 / sgC)) + 0.55 * exp(-(d2 / sgG) * (d2 / sgG));
        acc1 += (wgt * 0.7 * a1) * col1;
        acc2 += (wgt * 0.56 * a2) * col2;
    }

    // на пересечении волн вторая мягко прячется за первой: цвета не складываются в белый узел
    float m1 = max(acc1.r, max(acc1.g, acc1.b));
    float3 acc = acc1 + acc2 * exp(-1.6 * m1);

    acc *= (1.0 + 0.15 * iB.x + 0.50 * iB.w) * (1.0 + 1.6 * iA.z);   // на удар ярче, а на сильный (beatFlash) вся лента коротко вспыхивает

    // тональная компрессия, оттенок сохраняется
    float m = max(acc.r, max(acc.g, acc.b)) + 1e-4;
    float3 col = acc * ((1.0 - exp(-1.5 * m)) / m);

    // растворение у краёв (скруглённый прямоугольник)
    float u = t * 2.0 - 1.0;
    float v = (q.y - cy) / (0.5 * H);
    float dd = pow(pow(abs(u), 4.0) + pow(abs(v), 4.0), 0.25);
    float tt = clamp((1.0 - dd) / 0.4, 0.0, 1.0);
    col *= tt * tt * (3.0 - 2.0 * tt);
    // на пике вспышки цвет чуть уходит к белому (оттенок сохраняется): выразительный, но короткий всплеск
    col += col * (0.35 * iA.z);

    // дизеринг: убирает ступеньки в мягких градиентах
    float dn = fract(52.9829189 * fract(dot(fc, float2(0.06711056, 0.00583715)))) - 0.5;
    col = clamp(col + float3(dn * (1.0 / 255.0)), float3(0.0), float3(1.0));

    // на чёрном фоне: альфа = яркость (premultiplied)
    float a = max(col.r, max(col.g, col.b));
    return half4(half3(col), half(a));
}
"""

// 2π * 50: все множители фазы в шейдере целые кратные, поэтому на стыке нет скачка
private val PHASE_WRAP = (2.0 * Math.PI * 50.0).toFloat()

private class RainbowShaderHolder {
    var shader: RuntimeShader? = null
    var brush: ShaderBrush? = null
    var failed = false

    // состояние времени и музыки (меняется только в draw, без рекомпозиции)
    var lastT = -1f
    var phase = 0f
    var hueT = 0f
    var level = 0f      // быстро растёт, медленно спадает: свечение, яркость, скорость течения
    var slow = 0f       // медленное среднее: на его фоне ищем удары
    var kick = 0f       // «выброс» шлейфа на сильный удар
    var treb = 0f       // высокие частоты: ускорение радуги и вспышка насыщенности
    var punch = 0f      // всплеск над средним уровнем: волна «дышит» в такт, ореол и яркость
    var prev = 0f       // прошлое значение уровня: по резкому росту реагируем сразу, не дожидаясь накопления
    var pPeak = 0.25f   // недавний пик уровня (для нормировки по dt, когда autoNormalize = true)
    var tPeak = 0.15f   // недавний пик высоких (то же)
    var flash = 0f      // всплеск яркости ленты на удар (beatFlash), 0..1

    fun ensure() {
        if (shader == null && !failed) {
            try {
                val s = RuntimeShader(RAINBOW_AGSL)
                shader = s
                brush = ShaderBrush(s)
            } catch (_: Throwable) {
                failed = true
            }
        }
    }
}

/**
 * Радужная волна. Время берётся из общего frameSeconds() (GraphicsKit.kt) и читается только в draw,
 * поэтому рекомпозиции на каждом кадре нет. Частота кадров = частота экрана.
 *
 * [heightScale] - во сколько раз увеличить высоту волны относительно оригинала (на телефоне в портрете ~2).
 * [pulse] - необязательный уровень музыки 0..1; 0 = спокойная волна. На него волна отвечает тремя способами:
 *  1) на каждый всплеск уровня волна «дышит» (чуть выше), ореол шире и ярче,
 *  2) от громкости течёт быстрее до ~55% (фаза копится, без рывков),
 *  3) на сильный удар шлейф заметно вытягивается и расходится от центра.
 * [treble] - уровень высоких частот 0..1: радуга чуть быстрее сдвигается, а насыщенность на миг вспыхивает
 * (форму волны не трогает).
 * [autoNormalize] - true: [pulse] и [treble] отдают СЫРОЙ уровень, а нормировку по недавнему пику экран делает сам, по dt кадра
 * (пик спадает на 0,03 в секунду, одинаково на 60 и 120 Гц). false: лямбды уже нормированы (прежнее поведение).
 * [beat] - необязательная вспышка удара 0..1 ([com.invisible.app.audio.MusicPulse.beatFlash]): на каждый реальный удар
 * шлейф вытягивается, а вся лента коротко вспыхивает. Если [beat] = null, удар ищется по скачку уровня, как раньше.
 * Рассчитано на тёмный фон.
 */
@Composable
fun RainbowWaveScreen(
    modifier: Modifier = Modifier,
    heightScale: Float = 1f,
    pulse: () -> Float = { 0f },
    treble: () -> Float = { 0f },
    autoNormalize: Boolean = false,
    beat: (() -> Float)? = null,
) {
    val clock = frameSeconds()          // общий кадровый таймер из GraphicsKit.kt
    val holder = remember { RainbowShaderHolder() }
    holder.ensure()
    val fallback = remember {
        Brush.horizontalGradient(listOf(Color(0xFFFF2D95), Color(0xFF7B3CFF), Color(0xFF18D6FF)))
    }

    Canvas(modifier) {
        val tNow = clock.value          // читается только в draw: без рекомпозиции
        val w = size.width
        val h = size.height
        val ref = min(h, w * 0.34f * heightScale)           // опорная высота: форма как в оригинале (1000x340)
        val band = min(h, ref)                       // рисуем только полосу вокруг волны
        val top = (h - band) / 2f

        // ---- музыка. Форма волны течёт сама; музыка только мягко меняет параметры вокруг неё
        val dt = if (holder.lastT < 0f) 0.008f else (tNow - holder.lastT).coerceIn(0f, 0.05f)
        holder.lastT = tNow
        val target: Float
        val trTarget: Float
        if (autoNormalize) {
            // пик спадает за секунду на 0,03: раньше было -0,0005 за кадр, и на 120 Гц нормировка «забывала» пик вдвое быстрее
            val raw = pulse().coerceIn(0f, 1f)
            holder.pPeak = max(0.25f, max(holder.pPeak - dt * 0.03f, raw))
            target = raw / holder.pPeak
            val rawT = treble().coerceIn(0f, 1f)
            holder.tPeak = max(0.15f, max(holder.tPeak - dt * 0.03f, rawT))
            trTarget = rawT / holder.tPeak
        } else {
            target = pulse().coerceIn(0f, 1f)
            trTarget = treble().coerceIn(0f, 1f)
        }
        // почти мгновенный рост (~15 мс), плавный спад (~250 мс): без опоздания и без дёрганья
        val rise = (target - holder.prev).coerceAtLeast(0f)
        holder.prev = target
        holder.level += (target - holder.level) * min(1f, dt * (if (target > holder.level) 70f else 4f))
        holder.slow += (target - holder.slow) * min(1f, dt * 1.5f)
        // высокие: быстрый подъём (~40 мс), спад ~200 мс
        holder.treb += (trTarget - holder.treb) * min(1f, dt * (if (trTarget > holder.treb) 80f else 5f))
        // всплеск над средним: виден даже когда музыка играет ровно громко (иначе реакции не было бы заметно)
        val punchTarget = ((target - holder.slow * 0.9f) * 2.2f + rise * 3f).coerceIn(0f, 1f)
        holder.punch += (punchTarget - holder.punch) * min(1f, dt * (if (punchTarget > holder.punch) 90f else 6f))
        // сильный удар = резкий подъём над медленным средним, с порогом против шума
        // с единым детектором ударов MusicPulse удар приходит готовым (beat), иначе ищем его по скачку уровня
        val bf = beat?.invoke()?.coerceIn(0f, 1f) ?: 0f
        val kickTarget = if (beat != null) bf
            else ((target - holder.slow - 0.06f).coerceAtLeast(0f) * 5f).coerceAtMost(1f)
        holder.flash = bf
        if (kickTarget > holder.kick) holder.kick += (kickTarget - holder.kick) * min(1f, dt * 60f)
        else holder.kick = max(0f, holder.kick - dt * 2.5f)

        // фаза копится по кадрам (а не считается от времени), поэтому скорость меняется без рывков
        val speed = 1f + 0.55f * holder.level + 0.35f * holder.punch
        holder.phase = (holder.phase + dt * 0.70f * speed) % PHASE_WRAP
        holder.hueT = (holder.hueT + dt * 0.024f * (1f + 0.5f * holder.level + 1.2f * holder.treb)) % 1f
        val phase = holder.phase
        val hue = (0.52f + holder.hueT) % 1f

        val sh = holder.shader
        val br = holder.brush
        if (sh != null && br != null && !holder.failed) {
            try {
                sh.setFloatUniform("iR", w, band)
                sh.setFloatUniform("iA", phase, hue, holder.flash, ref)
                sh.setFloatUniform("iB", holder.level, holder.kick, holder.treb, holder.punch)
                sh.setFloatUniform("iOY", top)
                drawRect(brush = br, topLeft = Offset(0f, top), size = Size(w, band))
                return@Canvas
            } catch (_: Throwable) {
                holder.failed = true
            }
        }
        drawRect(brush = fallback, topLeft = Offset(0f, top + band * 0.45f), size = Size(w, band * 0.1f), alpha = 0.6f)
    }
}
