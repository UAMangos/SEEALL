package com.invisible.app.compass

import androidx.compose.ui.graphics.StrokeCap

import android.content.Context
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RuntimeShader
import android.graphics.Shader
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import com.invisible.app.ui.components.GpsSatelliteOverlay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

private const val PI_F = 3.1415927f

/** Скорость вращения Земли, пока координат нет, °/с, и широта «обзора» в этом режиме. */
private const val SPIN_DPS = 4f
private const val REST_LAT = 18f

/** Насколько сильно наклон телефона поворачивает глобус (радианы на единицу parX/parY). */
private const val PARALLAX_K = 0.30f

/** Ручное управление развёрнутым глобусом: максимум зума, зум двойного тапа, предел широты (полюса), затухание инерции, с. */
/** Предел зума в Mercator-уровнях: z = log2(2 pi R cos(lat) / 256); тайлы MAX_Z = 18 плюс дозум x1.4 (2^0.5) дают z = 18.5. */
private const val GLOBE_MAX_Z = 18.5f

/**
 * Спутниковые тайлы поверх глобуса (этап 2c). Проявление по Mercator-уровню вида: с OVERLAY_Z_FROM, полностью к OVERLAY_Z_FULL.
 * Подкручивать по ощущениям: меньше значения - тайлы появляются при меньшем зуме.
 */
private const val OVERLAY_Z_FROM = 6.5f
private const val OVERLAY_Z_FULL = 9f

/** zoomT оверлея: тайлы начинают проявляться с 0.04 и полностью непрозрачны к 0.30 (SHOW_FROM и FULL_AT в GpsSatelliteOverlay.kt). */
private const val OVERLAY_ZT_FROM = 0.04f
private const val OVERLAY_ZT_FULL = 0.30f

/** С этого уровня при полном перекрытии экрана тайлами шейдер Земли, звёзды и атмосфера не рисуются (круг радиусом в сотни тысяч px и Float давали артефакты). */
private const val SHADER_OFF_Z = 12f

/** С этого уровня метка «моя точка» считается в Double теми же формулами, что тайлы (Float-базис дрожит при радиусе в миллионы px). */
private const val PIN_DOUBLE_Z = 10f

/** Фон вместо шейдера при сверхбольшом зуме: виден только там, где тайлов ещё нет. */
private val OverlayBackdrop = Color(0xFF0A1626)
private const val GLOBE_DBL_ZOOM = 2.6f
private const val GLOBE_MAX_LAT = 85.05
private const val D2R_D = 0.017453292519943295
private const val R2D_D = 57.29577951308232
private const val GLOBE_INERTIA_TAU = 0.55f
private const val GLOBE_R2D = 57.29578f

/** Число звёзд на небесной сфере (видна примерно половина). */
private const val STAR_COUNT = 700

/** Сколько крайних столбцов с каждой стороны шва ±180° заменяется градиентом между «здоровыми» соседями. */
private const val SEAM_PX = 4

/** Общая ширина зоны сглаживания шва по U (доля ширины карты): по половине с каждой стороны шва. */
private const val SEAM_BLEND = 0.015f

/**
 * Запас столбцов по бокам битмапа: слева копия последних, справа копия первых столбцов карты.
 * Тайлинг по X больше не нужен (CLAMP), линейная фильтрация и bump-выборка на шве читают настоящих «соседей через шов».
 */
private const val TEX_PAD = 4

/**
 * AGSL: орфографическая проекция шара. Всё считается в системе координат Земли:
 * uBx/uBy/uBz — векторы Земли для экранных осей x (вправо), y (вниз) и «на зрителя»,
 * uSun — направление на Солнце. Граница дня и ночи — dot(нормаль, Солнце) = 0.
 * Выход — премультиплицированный цвет (шар + тонкое свечение атмосферы вокруг). Объём: limb darkening, Fresnel-свечение
 * с тёплым оттенком на терминаторе, bump-рельеф суши по яркости карты, блик Солнца на океане.
 */
private const val EARTH_AGSL = """
uniform shader dayTex;
uniform shader nightTex;
uniform float4 uGeo;
uniform float4 uBx;
uniform float4 uBy;
uniform float4 uBz;
uniform float4 uSun;
uniform float4 uTex;
uniform float uAtm;
uniform float uClouds;

const float PI = 3.14159265;
// запас столбцов по бокам битмапа (копия противоположного края карты), см. TEX_PAD в Kotlin
const float PAD = ${TEX_PAD}.0;

// координаты в текстеле: u заворачивается вручную через fract, по Y — зажим; шов ±180° читает соседей из запаса PAD
float2 texPos(float2 uv, float W, float H) {
    return float2(fract(uv.x) * W + PAD, clamp(uv.y, 0.0, 1.0) * H);
}

float lum(float3 c) {
    return dot(c, float3(0.299, 0.587, 0.114));
}

// smootherstep: нулевая первая и вторая производные на концах, переход без видимого «излома» (бархат)
float soft(float a, float b, float x) {
    float t = clamp((x - a) / (b - a), 0.0, 1.0);
    return t * t * t * (t * (t * 6.0 - 15.0) + 10.0);
}

// высота рельефа по яркости дневной карты (tp — координаты в текстеле)
float hgt(float2 tp) {
    return lum(float3(dayTex.eval(tp).rgb));
}

// свечение атмосферы вокруг шара: голубое на дневной стороне, глубокий синий на ночной (без оранжевого на терминаторе)
float4 halo(float2 q, float r) {
    float h = max(r - 1.0, 0.0);
    float g = exp(-h * 60.0) * 0.50 + exp(-h * 14.0) * 0.12;
    float fade = 1.0 - smoothstep(0.08, 0.15, h);
    float a = g * 0.85 * fade;
    float3 c = float3(0.36, 0.66, 1.0);
    return float4(c * a, a);
}

float hash31(float3 p) {
    p = fract(p * 0.1031);
    p += dot(p, p.yzx + 33.33);
    return fract((p.x + p.y) * p.z);
}
float noise3(float3 p) {
    float3 i = floor(p);
    float3 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    float n000 = hash31(i);
    float n100 = hash31(i + float3(1.0, 0.0, 0.0));
    float n010 = hash31(i + float3(0.0, 1.0, 0.0));
    float n110 = hash31(i + float3(1.0, 1.0, 0.0));
    float n001 = hash31(i + float3(0.0, 0.0, 1.0));
    float n101 = hash31(i + float3(1.0, 0.0, 1.0));
    float n011 = hash31(i + float3(0.0, 1.0, 1.0));
    float n111 = hash31(i + float3(1.0, 1.0, 1.0));
    float x00 = mix(n000, n100, f.x);
    float x10 = mix(n010, n110, f.x);
    float x01 = mix(n001, n101, f.x);
    float x11 = mix(n011, n111, f.x);
    return mix(mix(x00, x10, f.y), mix(x01, x11, f.y), f.z);
}
float cloudFbm3(float3 p) {
    float v = 0.0;
    float a = 0.54;
    for (int i = 0; i < 3; i++) {
        v += a * noise3(p);
        p = p * 2.12 + float3(1.7, -1.3, 0.9);
        a *= 0.48;
    }
    return v;
}
half4 main(float2 fc) {
    float R = uGeo.z;
    float2 q = (fc - uGeo.xy) / R;
    float r = length(q);
    float aa = 1.5 / R;
    float4 hl = halo(q, r) * uAtm;
    if (r > 1.0 + aa) {
        return half4(hl * uBx.w);
    }

    float z = sqrt(max(0.0, 1.0 - r * r));
    float3 e = q.x * uBx.xyz + q.y * uBy.xyz + z * uBz.xyz;
    float lat = asin(clamp(e.z, -1.0, 1.0));
    float lon = atan(e.y, e.x);
    // долгота: восток вправо, левый край карты = -180°; по X u заворачивается через fract в texPos, битмап с запасом PAD (CLAMP), по Y — CLAMP
    // долгота без скачка: u считается относительно центра вида (uC), поэтому разрыв 1.0 -> 0.0 уходит на обратную сторону шара,
    // а на видимой стороне соседние пиксели всегда дают соседние координаты (аналог uA / uB = fract(u + 0.5) - 0.5 без fwidth)
    float2 uv = float2(lon / (2.0 * PI) + 0.5, 0.5 - lat / PI);

    float2 tp = texPos(uv, uTex.x, uTex.y);
    float3 dayC = float3(dayTex.eval(tp).rgb);
    float3 nightC = float3(nightTex.eval(texPos(uv, uTex.z, uTex.w)).rgb);

    // 3D spherical clouds, fade out when zoomed in
    float3 cp = e * 3.1 + float3(uGeo.w * 0.004, -uGeo.w * 0.002, 0.5);
    float warp = cloudFbm3(cp * 1.35);
    float cl = smoothstep(0.49, 0.78, cloudFbm3(cp + float3(warp * 0.55, -warp * 0.45, warp * 0.30)));
    float clMask = cl * uAtm * uClouds;
    dayC = dayC * (1.0 - clMask * 0.16);
    dayC = mix(dayC, float3(0.95, 0.97, 1.0), clMask * 0.68);

    float3 sunD = uSun.xyz;
    // ndl = sin(высоты Солнца в этой точке). Граница восхода и заката — центр Солнца на -0.833° (sin = -0.0145),
    // гражданские сумерки кончаются на -6° (sin = -0.1045)
    float ndl = dot(e, sunD);
    float sr = -0.0145;

    // суша и океан по цвету карты
    float oceanM = smoothstep(0.06, 0.22, dayC.b - dayC.r);
    float landM = 1.0 - oceanM;

    // микрорельеф: градиент яркости карты превращается в наклон нормали (восток = +u, север = -v)
    float hx = hgt(tp + float2(1.0, 0.0)) - hgt(tp - float2(1.0, 0.0));
    float hy = hgt(tp + float2(0.0, 1.0)) - hgt(tp - float2(0.0, 1.0));
    float3 tE = float3(-e.y, e.x, 0.0);
    float tl = length(tE);
    tE = tE / max(tl, 0.0001);
    float3 tN = cross(e, tE);
    float bumpK = landM * smoothstep(0.15, 0.40, tl);
    float3 nb = normalize(e - 2.6 * bumpK * (hx * tE - hy * tN));
    float ndlB = dot(nb, sunD);
    // Always-day v2 (Google Earth orbital lighting, no dark night band)
    float relief = (ndlB - ndl) * bumpK;
    float shade = clamp(0.88 + 0.14 * (ndl * 0.5 + 0.5) + relief * 1.35, 0.72, 1.15);
    float3 col = dayC * shade;

    // Subtle ocean specular highlight facing viewer
    float eh = max(dot(e, uBz.xyz), 0.0);
    float sp = pow(eh, 18.0) * 0.08 + pow(eh, 4.0) * 0.04;
    col += float3(0.95, 0.98, 1.0) * sp * oceanM;

    // Gentle limb darkening for 3D sphere volume
    float limb = 0.68 + 0.32 * pow(z, 0.42);
    col *= limb;

    // Uniform blue atmospheric Fresnel glow around the limb
    float fres = pow(1.0 - z, 3.6);
    float3 atm = float3(0.32, 0.64, 1.0);
    float breathe = 0.95 + 0.05 * sin(uGeo.w * 1.3);
    col += atm * fres * 0.58 * breathe * uAtm;

    col = clamp(col, 0.0, 1.0);
    float sa = 1.0 - smoothstep(1.0 - aa, 1.0 + aa, r);
    float3 outC = col * sa + hl.rgb * (1.0 - sa);
    float outA = sa + hl.a * (1.0 - sa);
    return half4(float4(outC, outA) * uBx.w);
}
"""

private val PinColor = Color(0xFFFF4FD8)

/** Маячок найденного места на «Планете». */
private val MarkerColor = Color(0xFF39F0FF)

/**
 * 3D-Земля для режима «Стрелка». Шейдер, BitmapShader, кисть, Path и Stroke создаются один раз;
 * в кадре только float-вычисления и setFloatUniform. Если картинок в res/drawable-nodpi нет, текстуры
 * генерируются на месте; если AGSL не собрался, рисуется простой запасной шар.
 */
class EarthGlobe {
    private var shader: RuntimeShader? = null
    private var brush: ShaderBrush? = null
    private var installed = false
    private var loading = false
    private var broken = false

    // ---- ориентация и время ----
    private var viewLat = REST_LAT.toDouble()
    private var viewLon = 0.0
    private var hasTarget = false
    private var tLat = 0.0
    private var tLon = 0.0
    private var pinEx = 0f
    private var pinEy = 0f
    private var pinEz = 1f
    private var pinFade = 0f
    private var lastNs = 0L
    private var dt = 0.016f
    private var time = 0f

    /** Atmosphere strength 0..1 (halo around the disc and the bright rim); the GPS screen fades it out while zooming. */
    var atmosphere = 1f

    // ---- ручное управление развёрнутым глобусом ----

    /** true: развёрнутый глобус слушает жесты; false: ручные поворот и зум плавно возвращаются к виду по курсу телефона. */
    var manualEnabled = false
    private var offLat = 0.0
    private var offLon = 0.0
    private var velLat = 0f
    private var velLon = 0f
    private var dragging = false
    private var lastDragNs = 0L
    private var lastRad = 0f

    /** Радиус шара при зуме 1x (px), последний кадр. */
    private var baseRad = 0f

    /** Центр вида в Double, градусы: широта в пределах Web Mercator, долгота в -180..180 (для оверлея тайлов и пина). */
    val centerLat: Double get() = (viewLat + offLat).coerceIn(-GLOBE_MAX_LAT, GLOBE_MAX_LAT)
    val centerLon: Double get() = wrapLonD(viewLon + offLon)

    /** Mercator-уровень текущего радиуса шара на широте центра: z = log2(2 pi R cos(lat) / 256). */
    val mercatorZ: Float
        get() = if (lastRad < 1f) 0f else
            (Math.log(2.0 * Math.PI * lastRad * cos(centerLat * D2R_D).coerceAtLeast(0.1) / 256.0) / Math.log(2.0)).toFloat()
    private var lastHeading = 0f
    private var zoomGoal = 1f
    private var frozenHeading = 0f
    private var lockK = 0f
    private var wasManual = false

    /** true, пока идёт плавный возврат вида к точке пользователя (кнопка "К моей точке"). */
    private var recentering = false

    // ---- Атлас мира: перелёт к найденному месту и маячок ----
    private var flying = false
    private var flyLat = 0.0
    private var flyLon = 0.0
    private var hasMarker = false
    private var mLat = 0.0
    private var mLon = 0.0
    private var mEx = 0f
    private var mEy = 0f
    private var mEz = 1f
    private var markFade = 0f

    /** Эффективный курс глобуса: по нему стоит север глобуса на экране (в ручном режиме это замороженный курс). */
    val effectiveHeading: Float get() = lastHeading

    /** Текущий масштаб глобуса от 1x до потолка [maxZoom] (щипок и двойной тап). */
    var userZoom = 1f
        private set

    // ---- процедурное звёздное небо ----
    private val starDir = FloatArray(STAR_COUNT * 3)
    private val starBri = FloatArray(STAR_COUNT)
    private val starTint = IntArray(STAR_COUNT)
    private val starPhase = FloatArray(STAR_COUNT)
    private val starColors = arrayOf(Color(0xFFFFFFFF), Color(0xFFB4CCFF), Color(0xFFFFE6B8), Color(0xFFFFB9A0))

    init {
        val rnd = Random(20260)
        for (i in 0 until STAR_COUNT) {
            val z = rnd.nextFloat() * 2f - 1f
            val a = rnd.nextFloat() * 2f * PI_F
            val s = kotlin.math.sqrt(1f - z * z)
            starDir[i * 3] = s * cos(a)
            starDir[i * 3 + 1] = s * sin(a)
            starDir[i * 3 + 2] = z
            val r = rnd.nextFloat()
            starBri[i] = 0.25f + 0.75f * r * r * r
            val t = rnd.nextFloat()
            starTint[i] = if (t < 0.55f) 0 else if (t < 0.78f) 1 else if (t < 0.92f) 2 else 3
            starPhase[i] = rnd.nextFloat() * 2f * PI_F
        }
    }

    // ---- Солнце в системе Земли ----
    private var sunX = 1f
    private var sunY = 0f
    private var sunZ = 0f

    /** Базис: bx (0..2), by (3..5), bz (6..8) — векторы Земли для экранных осей. */
    private val basis = FloatArray(9)

    private val nightPath = Path()
    private var strokeU = 0f
    private var ringStroke = Stroke(1f)
    private var rimStroke = Stroke(1f)

    /** Положение Солнца над Землёй: широта и долгота подсолнечной точки, градусы. */
    fun setSun(latDeg: Float, lonDeg: Float) {
        val la = latDeg * DEG2RAD
        val lo = lonDeg * DEG2RAD
        sunX = cos(la) * cos(lo)
        sunY = cos(la) * sin(lo)
        sunZ = sin(la)
    }

    /** Внешняя камера (экран GPS): центр вида задаётся снаружи каждый кадр, собственное вращение и плавный довод отключены. */
    private var externalView = false

    /** Центр вида в градусах (широта, долгота). null — вернуть собственное вращение и довод к точке. */
    fun setExternalView(latDeg: Float?, lonDeg: Float?) {
        if (latDeg == null || lonDeg == null) {
            externalView = false
            return
        }
        // NaN и бесконечность пропускаем: остаётся предыдущий вид
        if (!latDeg.isFinite() || !lonDeg.isFinite()) return
        externalView = true
        viewLat = latDeg.toDouble().coerceIn(-89.9, 89.9)
        viewLon = wrapLonD(lonDeg.toDouble())
    }

    /** Проверенная точка пользователя; null — координат нет, Земля вращается сама. */
    fun setTarget(lat: Double?, lon: Double?) {
        if (lat == null || lon == null) {
            hasTarget = false
            return
        }
        tLat = lat.coerceIn(-89.0, 89.0)
        tLon = wrapLonD(lon)
        val la = (tLat * D2R_D).toFloat()
        val lo = (tLon * D2R_D).toFloat()
        pinEx = cos(la) * cos(lo)
        pinEy = cos(la) * sin(lo)
        pinEz = sin(la)
        hasTarget = true
    }

    /** Загружает текстуры (или строит запасные) вне главного потока и собирает шейдер. */
    suspend fun loadTextures(context: Context) {
        if (installed || loading) return
        loading = true
        val app = context.applicationContext
        val pair = withContext(Dispatchers.Default) { runCatching { buildTextures(app) }.getOrNull() }
        install(pair?.first, pair?.second)
        loading = false
    }

    private fun install(day: Bitmap?, night: Bitmap?) {
        try {
            if (day == null || night == null) throw IllegalStateException("no textures")
            val sh = RuntimeShader(EARTH_AGSL)
            sh.setInputShader("dayTex", makeShader(day))
            sh.setInputShader("nightTex", makeShader(night))
            // ширина карты без запаса по бокам: в шейдере u * ширина + PAD
            val pad2 = 2 * TEX_PAD
            sh.setFloatUniform("uTex", (day.width - pad2).toFloat(), day.height.toFloat(), (night.width - pad2).toFloat(), night.height.toFloat())
            shader = sh
            brush = ShaderBrush(sh)
        } catch (t: Throwable) {
            broken = true
        }
        installed = true
    }

    private fun makeShader(b: Bitmap): BitmapShader {
        // без мипмапов: GPU не выбирает грубый уровень текстуры по скачку координат;
        // CLAMP по обеим осям: заворот по долготе делает шейдер (fract) и запас TEX_PAD в самом битмапе
        b.setHasMipMap(false)
        val s = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        s.setFilterMode(BitmapShader.FILTER_MODE_LINEAR)
        return s
    }

    // ------------------------------------------------------------------------------------
    // Рисование
    // ------------------------------------------------------------------------------------

    /** Шар с атмосферой. [rad] — радиус шара, px; [headingDeg] — курс, чтобы север глобуса смотрел на север. */
    fun drawGlobe(
        ds: DrawScope, cx: Float, cy: Float, rad: Float,
        headingDeg: Float, parX: Float, parY: Float, alpha: Float, u: Float, starAlpha: Float = 0f
    ) {
        if (rad < 3f) return
        val now = System.nanoTime()
        dt = if (lastNs == 0L) 0.016f else ((now - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.1f)
        lastNs = now
        time += dt
        if (time > 100_000f) time -= 100_000f
        stepView()
        stepManual(dt, headingDeg)
        val effHeading = headingDeg + lockK * angleDiff(frozenHeading, headingDeg)
        lastHeading = effHeading
        stepBasis(effHeading, parX * (1f - lockK), parY * (1f - lockK))
        pinFade += ((if (hasTarget) 1f else 0f) - pinFade) * (1f - exp(-dt / 0.5f))
        markFade += ((if (hasMarker) 1f else 0f) - markFade) * (1f - exp(-dt / 0.3f))

        // ручной зум увеличивает шар вокруг его центра; со звёздами или зумом всё рисуется строго внутри Canvas
        val rz = rad * userZoom
        lastRad = rz
        baseRad = rad
        if (starAlpha > 0.01f || userZoom > 1.001f) {
            ds.clipRect(0f, 0f, ds.size.width, ds.size.height) { renderGlobe(ds, cx, cy, rz, alpha, u, starAlpha) }
        } else {
            renderGlobe(ds, cx, cy, rz, alpha, u, 0f)
        }
    }

    private fun renderGlobe(ds: DrawScope, cx: Float, cy: Float, rad: Float, alpha: Float, u: Float, starAlpha: Float) {
        val z = mercatorZ
        val ovT = overlayT(alpha, z)
        // сверхбольшой зум: тайлы полностью закрывают экран, шейдер, звёзды и атмосфера не нужны
        val reach = hypot(maxOf(cx, ds.size.width - cx), maxOf(cy, ds.size.height - cy))
        if (ovT >= 0.999f && z >= SHADER_OFF_Z && reach < rad * 0.985f) {
            ds.drawRect(OverlayBackdrop.copy(alpha = alpha.coerceIn(0f, 1f)))
        } else {
            if (starAlpha > 0.01f) drawStars(ds, cx, cy, starAlpha, u)
            drawEarthBase(ds, cx, cy, rad, alpha, u)
        }
        // спутниковые тайлы: поверх шейдера, под меткой (drawPin вызывается позже); север тайлов = север глобуса (lastHeading)
        if (ovT > 0f) {
            val zt = OVERLAY_ZT_FROM + (OVERLAY_ZT_FULL - OVERLAY_ZT_FROM) * ovT
            with(ds) {
                GpsSatelliteOverlay(
                    lat = centerLat, lon = centerLon, zoomT = zt,
                    center = Offset(cx, cy), radius = rad, headingDeg = lastHeading
                )
            }
        }
    }

    /** Видимость тайлов 0..1: по Mercator-уровню [z], с учётом прозрачности глобуса; только при ручном зуме (на GPS-экране userZoom = 1, там свой оверлей). */
    private fun overlayT(alpha: Float, z: Float): Float {
        if (userZoom <= 1.001f) return 0f
        return ((z - OVERLAY_Z_FROM) / (OVERLAY_Z_FULL - OVERLAY_Z_FROM)).coerceIn(0f, 1f) * alpha.coerceIn(0f, 1f)
    }

    /** Базовая Земля: AGSL-шейдер, а если его нет или он сломался, запасной вариант. */
    private fun drawEarthBase(ds: DrawScope, cx: Float, cy: Float, rad: Float, alpha: Float, u: Float) {
        val sh = shader
        val br = brush
        if (!broken && sh != null && br != null) {
            try {
                sh.setFloatUniform("uGeo", cx, cy, rad, time)
                sh.setFloatUniform("uBx", basis[0], basis[1], basis[2], alpha)
                sh.setFloatUniform("uBy", basis[3], basis[4], basis[5], 0f)
                sh.setFloatUniform("uBz", basis[6], basis[7], basis[8], 0f)
                sh.setFloatUniform("uSun", sunX, sunY, sunZ, 0f)
                sh.setFloatUniform("uAtm", atmosphere.coerceIn(0f, 1f))
                sh.setFloatUniform("uClouds", cloudFade())
                ds.drawCircle(br, rad * 1.14f, Offset(cx, cy))
                return
            } catch (t: Throwable) {
                broken = true
            }
        }
        if (installed) drawFallback(ds, cx, cy, rad, alpha, u) else drawPlaceholder(ds, cx, cy, rad, alpha)
    }

    /** Моя точка: пульсирует на глобусе, виден только когда она обращена к зрителю. Рисовать после стрелки. */
    fun drawPin(ds: DrawScope, cx: Float, cy: Float, rad: Float, alpha: Float, u: Float) {
        if (userZoom > 1.001f) {
            ds.clipRect(0f, 0f, ds.size.width, ds.size.height) { pinBody(ds, cx, cy, rad * userZoom, alpha, u) }
        } else {
            pinBody(ds, cx, cy, rad, alpha, u)
        }
    }

    private fun pinBody(ds: DrawScope, cx: Float, cy: Float, rad: Float, alpha: Float, u: Float) {
        if (rad < 3f || pinFade < 0.01f) return
        val nz: Float
        val pX: Float
        val pY: Float
        if (userZoom > 1.001f && mercatorZ >= PIN_DOUBLE_Z) {
            // большой зум: те же формулы, что drawTile в оверлее (центр centerLat/centerLon, радиус, поворот на lastHeading), всё в Double
            val rr = rad.toDouble()
            val cLat = centerLat * D2R_D
            val ct = cos(cLat)
            val st = sin(cLat)
            val pla = tLat * D2R_D
            val cPla = cos(pla)
            val y0 = -sin(pla)
            val dl = wrapLonD(tLon - centerLon) * D2R_D
            val z0 = cPla * cos(dl)
            val sx = cPla * sin(dl) * rr
            val sy = (y0 * ct + z0 * st) * rr
            val rho = -lastHeading.toDouble() * D2R_D
            val sr = sin(rho)
            val cr = cos(rho)
            nz = (-y0 * st + z0 * ct).toFloat()
            pX = (cx + sx * cr - sy * sr).toFloat()
            pY = (cy + sx * sr + sy * cr).toFloat()
        } else {
            val nx = pinEx * basis[0] + pinEy * basis[1] + pinEz * basis[2]
            val ny = pinEx * basis[3] + pinEy * basis[4] + pinEz * basis[5]
            nz = pinEx * basis[6] + pinEy * basis[7] + pinEz * basis[8]
            pX = cx + rad * nx
            pY = cy + rad * ny
        }
        val t = ((nz - 0.03f) / 0.19f).coerceIn(0f, 1f)
        val vis = pinFade * t * t * (3f - 2f * t) * alpha
        if (vis < 0.01f) return
        ensureStrokes(u)
        val p = Offset(pX, pY)
        val p1 = (time * 0.9f) % 1f
        val p2 = (p1 + 0.5f) % 1f
        val k1 = 1f - p1
        val k2 = 1f - p2
        ds.drawCircle(PinColor.copy(alpha = 0.85f * k1 * k1 * vis), (3f + 20f * p1) * u, p, style = ringStroke)
        ds.drawCircle(PinColor.copy(alpha = 0.85f * k2 * k2 * vis), (3f + 20f * p2) * u, p, style = ringStroke)
        ds.drawCircle(PinColor.copy(alpha = 0.22f * vis), 9f * u, p)
        ds.drawCircle(PinColor.copy(alpha = vis), 4.2f * u, p)
        ds.drawCircle(Color.White.copy(alpha = 0.95f * vis), 1.9f * u, p)
    }

    /**
     * Атлас: плавно довернуть вид к точке ([lat], [lon]) и приблизить до [zoom] (1x..потолок); ставит маячок.
     * Работает при manualEnabled. Касание пальцем прерывает перелёт.
     */
    fun flyTo(lat: Double, lon: Double, zoom: Float) {
        if (!lat.isFinite() || !lon.isFinite()) return
        flyLat = lat.coerceIn(-GLOBE_MAX_LAT, GLOBE_MAX_LAT)
        flyLon = wrapLonD(lon)
        flying = true
        recentering = false
        velLat = 0f
        velLon = 0f
        zoomGoal = zoom.coerceIn(1f, maxZoom())
        setMarker(lat, lon)
    }

    /**
     * Радио: забрать ручное смещение пальцами в вид, снаружи заданный через [setExternalView]. Центр вида при этом не меняется
     * (его нужно сначала прочитать через [centerLat] и [centerLon]). Перелёт и инерция останавливаются.
     */
    fun absorbOffsets() {
        offLat = 0.0
        offLon = 0.0
        velLat = 0f
        velLon = 0f
        flying = false
        recentering = false
    }

    /** Радио: плавная цель масштаба (1x..потолок) без маячка; щипок пальцем её перебивает. Работает при manualEnabled. */
    fun setZoomGoal(zoom: Float) {
        if (!manualEnabled || !zoom.isFinite()) return
        recentering = false
        zoomGoal = zoom.coerceIn(1f, maxZoom())
    }

    /** Светящийся маячок в точке; null — убрать. */
    fun setMarker(lat: Double?, lon: Double?) {
        if (lat == null || lon == null || !lat.isFinite() || !lon.isFinite()) {
            hasMarker = false
            return
        }
        mLat = lat.coerceIn(-89.0, 89.0)
        mLon = wrapLonD(lon)
        val la = (mLat * D2R_D).toFloat()
        val lo = (mLon * D2R_D).toFloat()
        mEx = cos(la) * cos(lo)
        mEy = cos(la) * sin(lo)
        mEz = sin(la)
        hasMarker = true
    }

    fun clearMarker() {
        hasMarker = false
    }

    /** Радиус шара на экране в последнем кадре (с учётом зума), px. 0 — глобус ещё не рисовался. */
    val projectedRadius: Float get() = lastRad

    /**
     * Проекция точки Земли (единичный вектор ex, ey, ez: x = cos(lat) cos(lon), y = cos(lat) sin(lon), z = sin(lat))
     * на экран по базису последнего кадра. Ничего не создаёт в куче.
     * out[0], out[1] - экранные x и y; out[2] - глубина (больше 0: точка обращена к зрителю);
     * out[3], out[4] - направление "наружу" от центра шара (в долях радиуса: x вправо, y вверх).
     * Вызывать после [drawGlobe] в том же кадре; [out] длиной не меньше 5.
     */
    fun project(ex: Float, ey: Float, ez: Float, cx: Float, cy: Float, out: FloatArray) {
        val vx = ex * basis[0] + ey * basis[1] + ez * basis[2]
        val vy = ex * basis[3] + ey * basis[4] + ez * basis[5]
        val vz = ex * basis[6] + ey * basis[7] + ez * basis[8]
        out[0] = cx + vx * lastRad
        out[1] = cy - vy * lastRad
        out[2] = vz
        out[3] = vx
        out[4] = vy
    }

    /**
     * Обратная проекция: точка экрана (sx, sy) -> широта и долгота (градусы) под ней.
     * out[0] = широта, out[1] = долгота. false, если точка вне диска глобуса. Ничего не создаёт в куче.
     */
    fun unproject(sx: Float, sy: Float, cx: Float, cy: Float, out: DoubleArray): Boolean {
        if (lastRad < 8f) return false
        val vx = (sx - cx) / lastRad
        val vy = (cy - sy) / lastRad
        val r2 = vx * vx + vy * vy
        if (r2 > 1f) return false
        val vz = kotlin.math.sqrt(1f - r2)
        val px = vx * basis[0] + vy * basis[3] + vz * basis[6]
        val py = vx * basis[1] + vy * basis[4] + vz * basis[7]
        val pz = vx * basis[2] + vy * basis[5] + vz * basis[8]
        out[0] = Math.toDegrees(Math.asin(pz.toDouble().coerceIn(-1.0, 1.0)))
        out[1] = Math.toDegrees(Math.atan2(py.toDouble(), px.toDouble()))
        return true
    }

    /** Маячок поиска: расходящиеся кольца, ядро и луч вверх. Рисовать после [drawGlobe]. */
    fun drawMarker(ds: DrawScope, cx: Float, cy: Float, rad: Float, alpha: Float, u: Float) {
        if (userZoom > 1.001f) {
            ds.clipRect(0f, 0f, ds.size.width, ds.size.height) { markerBody(ds, cx, cy, rad * userZoom, alpha, u) }
        } else {
            markerBody(ds, cx, cy, rad, alpha, u)
        }
    }

    private fun markerBody(ds: DrawScope, cx: Float, cy: Float, rad: Float, alpha: Float, u: Float) {
        if (rad < 3f || markFade < 0.01f) return
        val nz: Float
        val pX: Float
        val pY: Float
        if (userZoom > 1.001f && mercatorZ >= PIN_DOUBLE_Z) {
            // большой зум: те же формулы в Double, что у тайлов и метки «моя точка»
            val rr = rad.toDouble()
            val cLat = centerLat * D2R_D
            val ct = cos(cLat)
            val st = sin(cLat)
            val pla = mLat * D2R_D
            val cPla = cos(pla)
            val y0 = -sin(pla)
            val dl = wrapLonD(mLon - centerLon) * D2R_D
            val z0 = cPla * cos(dl)
            val sx = cPla * sin(dl) * rr
            val sy = (y0 * ct + z0 * st) * rr
            val rho = -lastHeading.toDouble() * D2R_D
            val sr = sin(rho)
            val cr = cos(rho)
            nz = (-y0 * st + z0 * ct).toFloat()
            pX = (cx + sx * cr - sy * sr).toFloat()
            pY = (cy + sx * sr + sy * cr).toFloat()
        } else {
            val nx = mEx * basis[0] + mEy * basis[1] + mEz * basis[2]
            val ny = mEx * basis[3] + mEy * basis[4] + mEz * basis[5]
            nz = mEx * basis[6] + mEy * basis[7] + mEz * basis[8]
            pX = cx + rad * nx
            pY = cy + rad * ny
        }
        val t = ((nz - 0.03f) / 0.19f).coerceIn(0f, 1f)
        val vis = markFade * t * t * (3f - 2f * t) * alpha
        if (vis < 0.01f) return
        ensureStrokes(u)
        val p = Offset(pX, pY)
        val top = Offset(pX, pY - 26f * u)
        for (i in 0..2) {
            val ph = (time * 0.7f + i / 3f) % 1f
            val k = 1f - ph
            ds.drawCircle(MarkerColor.copy(alpha = 0.8f * k * k * vis), (4f + 30f * ph) * u, p, style = ringStroke)
        }
        ds.drawLine(MarkerColor.copy(alpha = 0.9f * vis), p, top, strokeWidth = 2f * u)
        ds.drawCircle(MarkerColor.copy(alpha = 0.25f * vis), 11f * u, p)
        ds.drawCircle(MarkerColor.copy(alpha = vis), 5f * u, p)
        ds.drawCircle(Color.White.copy(alpha = 0.95f * vis), 2.2f * u, p)
        ds.drawCircle(MarkerColor.copy(alpha = 0.35f * vis), 8f * u, top)
        ds.drawCircle(Color.White.copy(alpha = vis), 3.2f * u, top)
    }

    /** К моей точке: плавно offLat/offLon -> 0, зум -> 1x, север сверху; инерция гасится, глобус остаётся развёрнутым. Без звука. */
    fun recenter() {
        if (!manualEnabled || !hasTarget) return
        flying = false
        recentering = true
        velLat = 0f
        velLon = 0f
        zoomGoal = 1f
    }

    /** Потолок зума: Mercator-уровень [GLOBE_MAX_Z] на широте центра вида (R = 256 * 2^z / (2 pi cos lat)). */
    private fun maxZoom(): Float {
        val br = if (baseRad > 8f) baseRad else 400f
        val cl = cos(centerLat * D2R_D).coerceAtLeast(0.1)
        val rMax = 256.0 * Math.pow(2.0, GLOBE_MAX_Z.toDouble()) / (2.0 * Math.PI * cl)
        return (rMax / br).toFloat().coerceAtLeast(1f)
    }

    private fun lnF(x: Float): Float = kotlin.math.ln(x)

    /** Множитель шейдерных облаков: 1 до зума 2.5x, плавно до 0 к зуму 6x. */
    private fun cloudFade(): Float {
        val t = ((userZoom - 2.5f) / 3.5f).coerceIn(0f, 1f)
        return 1f - t * t * (3f - 2f * t)
    }

    /** Начало жеста: прежняя инерция гасится. */
    fun beginDrag() {
        dragging = true
        flying = false
        recentering = false
        velLat = 0f
        velLon = 0f
        lastDragNs = 0L
    }

    /** Конец жеста: если палец двигался прямо перед отпусканием, глобус доезжает по инерции. */
    fun endDrag() {
        dragging = false
        val stale = lastDragNs == 0L || System.nanoTime() - lastDragNs > 90_000_000L
        if (stale) {
            velLat = 0f
            velLon = 0f
        }
    }

    /** Сдвиг пальцем на (dxPx, dyPx): поверхность идёт за пальцем, экранный сдвиг переводится в север/восток с учётом курса. */
    fun dragBy(dxPx: Float, dyPx: Float) {
        if (!manualEnabled || lastRad < 8f) return
        val k = 1f / lastRad
        val rho = -lastHeading * DEG2RAD
        val sr = sin(rho)
        val cr = cos(rho)
        val vx = -dxPx * k
        val vy = -dyPx * k
        val dN = vx * sr - vy * cr
        val dE = vx * cr + vy * sr
        val cLat = centerLat
        val cosLat = cos(cLat * D2R_D).coerceAtLeast(0.2)
        val dLat = dN.toDouble() * R2D_D
        val dLon = dE / cosLat * R2D_D
        applyOffset(dLat, dLon)
        val now = System.nanoTime()
        if (lastDragNs != 0L) {
            val dtd = ((now - lastDragNs) / 1_000_000_000f).coerceIn(0.004f, 0.1f)
            velLat = mixF(velLat, (dLat / dtd).toFloat(), 0.5f).coerceIn(-400f, 400f)
            velLon = mixF(velLon, (dLon / dtd).toFloat(), 0.5f).coerceIn(-400f, 400f)
        }
        lastDragNs = now
    }

    /**
     * Радио: вращение "схватил и тащишь". Новый центр вида - точка, которая до сдвига была под экранной точкой
     * (центр - сдвиг), поэтому поверхность идёт ровно за пальцем и по широте, и по долготе, на любом зуме и широте.
     */
    fun dragGrab(dxPx: Float, dyPx: Float) {
        if (!manualEnabled || lastRad < 8f) return
        val k = 1f / lastRad
        var vx = -dxPx * k
        var vy = dyPx * k
        val r2 = vx * vx + vy * vy
        if (r2 > 0.9f) {
            val sc = kotlin.math.sqrt(0.9f / r2)
            vx *= sc
            vy *= sc
        }
        val vz = kotlin.math.sqrt(1f - vx * vx - vy * vy)
        val px = vx * basis[0] + vy * basis[3] + vz * basis[6]
        val py = vx * basis[1] + vy * basis[4] + vz * basis[7]
        val pz = vx * basis[2] + vy * basis[5] + vz * basis[8]
        val newLat = Math.toDegrees(Math.asin(pz.toDouble().coerceIn(-1.0, 1.0)))
        val newLon = Math.toDegrees(Math.atan2(py.toDouble(), px.toDouble()))
        val dLat = newLat - centerLat
        val dLon = wrapLonD(newLon - centerLon)
        applyOffset(dLat, dLon)
        val now = System.nanoTime()
        if (lastDragNs != 0L) {
            val dtd = ((now - lastDragNs) / 1_000_000_000f).coerceIn(0.004f, 0.1f)
            velLat = mixF(velLat, (dLat / dtd).toFloat(), 0.5f).coerceIn(-400f, 400f)
            velLon = mixF(velLon, (dLon / dtd).toFloat(), 0.5f).coerceIn(-400f, 400f)
        }
        lastDragNs = now
    }

    /** Щипок: [factor] > 1 приближает. Масштаб ограничен от 1x до потолка [maxZoom]. */
    fun zoomBy(factor: Float) {
        if (!manualEnabled || !factor.isFinite() || factor <= 0f) return
        recentering = false
        userZoom = (userZoom * factor).coerceIn(1f, maxZoom())
        zoomGoal = userZoom
    }

    /** Двойной тап: из общего вида приближает до 2.6x, дальше каждый тап даёт +1 уровень (x2) до потолка. Назад: кнопка «К моей точке» или «Назад». */
    fun toggleZoom() {
        if (!manualEnabled) return
        recentering = false
        zoomGoal = if (zoomGoal < 1.5f) GLOBE_DBL_ZOOM else (zoomGoal * 2f).coerceAtMost(maxZoom())
    }

    /** Поворот двумя пальцами: [deg] по часовой стрелке. Гироскоп и курс телефона в развёрнутом режиме глобус не поворачивают. */
    fun rotateBy(deg: Float) {
        if (!manualEnabled || !deg.isFinite()) return
        recentering = false
        frozenHeading = wrapLon(frozenHeading - deg)
    }

    private fun applyOffset(dLat: Double, dLon: Double) {
        offLat = (offLat + dLat).coerceIn(-GLOBE_MAX_LAT - viewLat, GLOBE_MAX_LAT - viewLat)
        offLon = wrapLonD(offLon + dLon)
    }

    private fun stepManual(dt: Float, headingDeg: Float) {
        // развёрнутый глобус не зависит от курса и наклона телефона: курс замораживается на входе, дальше глобус крутят только пальцы
        if (manualEnabled && !wasManual) frozenHeading = headingDeg
        wasManual = manualEnabled
        lockK += ((if (manualEnabled) 1f else 0f) - lockK) * (1f - exp(-dt / 0.25f))
        if (manualEnabled) {
            if (!dragging && (velLat != 0f || velLon != 0f)) {
                applyOffset((velLat * dt).toDouble(), (velLon * dt).toDouble())
                val d = exp(-dt / GLOBE_INERTIA_TAU)
                velLat *= d
                velLon *= d
                val vEps = 5f / lastRad.coerceAtLeast(8f) * GLOBE_R2D
                if (abs(velLat) < vEps && abs(velLon) < vEps) {
                    velLat = 0f
                    velLon = 0f
                }
            }
            val zCap = maxZoom()
            if (zoomGoal > zCap) zoomGoal = zCap
            userZoom = exp(lnF(userZoom) + (lnF(zoomGoal.coerceAtLeast(1f)) - lnF(userZoom)) * (1f - exp(-dt / 0.14f)))
            if (userZoom > zCap) userZoom = zCap
            if (flying && !dragging) {
                // перелёт к найденному месту: смещение довода экспоненциально стремится к цели (по кратчайшей дуге долготы)
                val kf = 1f - exp(-dt / 0.32f)
                val goalLat = (flyLat - viewLat).coerceIn(-GLOBE_MAX_LAT - viewLat, GLOBE_MAX_LAT - viewLat)
                val goalLon = wrapLonD(flyLon - viewLon)
                offLat += (goalLat - offLat) * kf
                offLon = wrapLonD(offLon + wrapLonD(goalLon - offLon) * kf)
                velLat = 0f
                velLon = 0f
                if (abs(goalLat - offLat) < 0.03 && abs(wrapLonD(goalLon - offLon)) < 0.03) flying = false
            }
            if (recentering && !dragging) {
                val kr = 1f - exp(-dt / 0.28f)
                offLat -= offLat * kr
                offLon -= offLon * kr
                frozenHeading = wrapLon(frozenHeading + angleDiff(0f, frozenHeading) * kr)
                velLat = 0f
                velLon = 0f
                val epsD = 0.5f / lastRad.coerceAtLeast(8f) * GLOBE_R2D
                if (abs(offLat) < epsD && abs(offLon) < epsD && abs(frozenHeading) < 0.1f) {
                    offLat = 0.0
                    offLon = 0.0
                    frozenHeading = 0f
                    recentering = false
                }
            }
        } else {
            // глобус свёрнут: ручной поворот и зум плавно возвращаются к ориентации по курсу телефона
            val k = 1f - exp(-dt / 0.22f)
            offLat -= offLat * k
            offLon -= offLon * k
            if (abs(offLat) < 0.1f / lastRad.coerceAtLeast(8f) * GLOBE_R2D) offLat = 0.0
            if (abs(offLon) < 0.1f / lastRad.coerceAtLeast(8f) * GLOBE_R2D) offLon = 0.0
            velLat = 0f
            velLon = 0f
            dragging = false
            flying = false
            zoomGoal = 1f
            userZoom = exp(lnF(userZoom) * (1f - k))
            if (abs(userZoom - 1f) < 0.002f) userZoom = 1f
            recentering = false
        }
    }

    /** Звёзды на бесконечно далёкой сфере: неподвижны относительно экрана (не вращаются); видна передняя полусфера, горизонт за краями Canvas. */
    private fun drawStars(ds: DrawScope, cx: Float, cy: Float, alpha: Float, u: Float) {
        val w = ds.size.width
        val h = ds.size.height
        val s = hypot(w * 0.5f, h * 0.5f) * 1.02f
        for (i in 0 until STAR_COUNT) {
            val dx = starDir[i * 3]
            val dy = starDir[i * 3 + 1]
            val dz = starDir[i * 3 + 2]
            val sz = dz
            if (sz <= 0.02f) continue
            val px = w * 0.5f + dx * s
            val py = h * 0.5f + dy * s
            if (px < -4f || px > w + 4f || py < -4f || py > h + 4f) continue
            val bri = starBri[i]
            val tw = 0.82f + 0.18f * sin(time * (0.8f + 1.7f * bri) + starPhase[i])
            val b = (bri * tw * alpha).coerceIn(0f, 1f)
            val col = starColors[starTint[i]]
            val r = (0.5f + 1.3f * bri) * u
            if (bri > 0.7f) ds.drawCircle(col.copy(alpha = 0.16f * b), r * 3.2f, Offset(px, py))
            ds.drawCircle(col.copy(alpha = b), r, Offset(px, py))
        }
    }

    private fun ensureStrokes(u: Float) {
        if (strokeU == u) return
        strokeU = u
        ringStroke = Stroke(1.5f * u)
        rimStroke = Stroke(1.6f * u)
    }

    private fun stepView() {
        if (externalView) return
        if (hasTarget) {
            val k = 1f - exp(-dt / 0.55f)
            viewLat += (tLat - viewLat) * k
            viewLon = wrapLonD(viewLon + wrapLonD(tLon - viewLon) * k)
        } else {
            if (!manualEnabled) viewLon = wrapLonD(viewLon + SPIN_DPS * dt)
            viewLat += (REST_LAT - viewLat) * (1f - exp(-dt / 0.8f))
        }
    }

    private fun wrapLonD(x: Double): Double {
        var v = x % 360.0
        if (v > 180.0) v -= 360.0
        if (v < -180.0) v += 360.0
        return v
    }

    private fun wrapLon(x: Float): Float {
        var v = x % 360f
        if (v > 180f) v -= 360f
        if (v < -180f) v += 360f
        return v
    }

    /**
     * Базис вида: центр — (viewLat, viewLon), север Земли повёрнут на экране на угол -heading
     * (по часовой от верха), поэтому при повороте телефона север глобуса смотрит на настоящий север.
     * Наклон телефона слегка поворачивает шар (параллакс).
     */
    private fun stepBasis(headingDeg: Float, parX: Float, parY: Float) {
        val la = centerLat * D2R_D
        val lo = (viewLon + offLon) * D2R_D
        val sLa = sin(la).toFloat()
        val cLa = cos(la).toFloat()
        val sLo = sin(lo).toFloat()
        val cLo = cos(lo).toFloat()
        // P — на зрителя, N — север, E — восток в точке обзора
        val pX = cLa * cLo
        val pY = cLa * sLo
        val pZ = sLa
        val nX = -sLa * cLo
        val nY = -sLa * sLo
        val nZ = cLa
        val eX = -sLo
        val eY = cLo
        val rho = -headingDeg * DEG2RAD
        val sr = sin(rho)
        val cr = cos(rho)
        // экранный x (вправо) и y (вниз) в системе Земли
        val xX = nX * sr + eX * cr
        val xY = nY * sr + eY * cr
        val xZ = nZ * sr
        val yX = -nX * cr + eX * sr
        val yY = -nY * cr + eY * sr
        val yZ = -nZ * cr

        val a = parX * PARALLAX_K
        val b = -parY * PARALLAX_K
        val ca = cos(a)
        val sa = sin(a)
        val cb = cos(b)
        val sb = sin(b)
        val m00 = ca
        val m01 = sa * sb
        val m02 = -sa * cb
        val m11 = cb
        val m12 = sb
        val m20 = sa
        val m21 = -ca * sb
        val m22 = ca * cb

        basis[0] = m00 * xX + m01 * yX + m02 * pX
        basis[1] = m00 * xY + m01 * yY + m02 * pY
        basis[2] = m00 * xZ + m01 * yZ + m02 * pZ
        basis[3] = m11 * yX + m12 * pX
        basis[4] = m11 * yY + m12 * pY
        basis[5] = m11 * yZ + m12 * pZ
        basis[6] = m20 * xX + m21 * yX + m22 * pX
        basis[7] = m20 * xY + m21 * yY + m22 * pY
        basis[8] = m20 * xZ + m21 * yZ + m22 * pZ
    }

    // ------------------------------------------------------------------------------------
    // Запасные варианты рисования
    // ------------------------------------------------------------------------------------

    private fun drawPlaceholder(ds: DrawScope, cx: Float, cy: Float, rad: Float, alpha: Float) {
        ds.drawCircle(Color(0xFF07121F).copy(alpha = 0.9f * alpha), rad, Offset(cx, cy))
    }

    /** Если AGSL недоступен: плоский шар с настоящей границей дня и ночи (эллипс терминатора). */
    private fun drawFallback(ds: DrawScope, cx: Float, cy: Float, rad: Float, alpha: Float, u: Float) {
        ensureStrokes(u)
        val c = Offset(cx, cy)
        ds.drawCircle(Color(0xFF2A78C2).copy(alpha = alpha), rad, c)
        val sx = sunX * basis[0] + sunY * basis[1] + sunZ * basis[2]
        val sy = sunX * basis[3] + sunY * basis[4] + sunZ * basis[5]
        val sz = sunX * basis[6] + sunY * basis[7] + sunZ * basis[8]
        val len = hypot(sx, sy)
        val ux = if (len > 1e-4f) sx / len else 1f
        val uy = if (len > 1e-4f) sy / len else 0f
        val wx = -uy
        val wy = ux
        nightPath.reset()
        val n = 24
        for (i in 0..n) {
            val t = PI_F * i / n
            val x = cx + rad * (cos(t) * wx - sin(t) * ux)
            val y = cy + rad * (cos(t) * wy - sin(t) * uy)
            if (i == 0) nightPath.moveTo(x, y) else nightPath.lineTo(x, y)
        }
        for (i in 0..n) {
            val t = PI_F - PI_F * i / n
            val x = cx + rad * (cos(t) * wx - sz * sin(t) * ux)
            val y = cy + rad * (cos(t) * wy - sz * sin(t) * uy)
            nightPath.lineTo(x, y)
        }
        nightPath.close()
        ds.drawPath(nightPath, Color(0xFF030814).copy(alpha = 0.82f * alpha))
        ds.drawCircle(Color(0xFF64A8FF).copy(alpha = 0.55f * alpha), rad, c, style = rimStroke)
    }

    // ------------------------------------------------------------------------------------
    // Текстуры: файлы из res/drawable-nodpi (earth_day, earth_night) или запасные
    // ------------------------------------------------------------------------------------

    private fun buildTextures(ctx: Context): Pair<Bitmap, Bitmap> {
        val res = ctx.resources
        val pkg = ctx.packageName
        val day = decode(res, res.getIdentifier("earth_day", "drawable", pkg))
        val night = if (day != null) decode(res, res.getIdentifier("earth_night", "drawable", pkg)) else null
        val dayBmp = healSeam(day ?: proceduralDay())
        val nightBmp = healSeam(night ?: nightFromDay(dayBmp))
        // запас по бокам делается в последнюю очередь: ночная карта из дневной строится по чистому битмапу
        return Pair(padWrap(dayBmp), padWrap(nightBmp))
    }

    private fun decode(res: Resources, id: Int): Bitmap? {
        if (id == 0) return null
        return runCatching {
            val o = BitmapFactory.Options()
            o.inScaled = false
            o.inPreferredConfig = Bitmap.Config.ARGB_8888
            o.inMutable = true
            BitmapFactory.decodeResource(res, id, o)
        }.getOrNull()
    }

    /**
     * Убирает шов ±180° в два шага. 1) По SEAM_PX крайних столбцов у левого и правого краёв заменяются плавным
     * переходом между соседними «здоровыми» столбцами: тёмная или полупрозрачная кромка картинки пропадает.
     * 2) На ширине SEAM_BLEND по U (по половине с каждой стороны) оба края сводятся к общему значению у самого шва
     * (зеркальный crossfade, вдали от шва картинка не меняется): скачка цвета и градиента на линии шва нет.
     */
    private fun healSeam(src: Bitmap): Bitmap {
        val bmp = if (src.isMutable) src else src.copy(Bitmap.Config.ARGB_8888, true) ?: return src
        val w = bmp.width
        val h = bmp.height
        val n = SEAM_PX
        if (w < 4 * n) return bmp
        val s = n + 1
        val east = IntArray(s * h) // столбцы w-n-1 .. w-1
        val west = IntArray(s * h) // столбцы 0 .. n
        bmp.getPixels(east, 0, s, w - s, 0, s, h)
        bmp.getPixels(west, 0, s, 0, 0, s, h)
        for (y in 0 until h) {
            val row = y * s
            val from = east[row]
            val to = west[row + n]
            for (i in 0 until 2 * n) {
                val c = lerpRgb(from, to, (i + 1f) / (2 * n + 1))
                if (i < n) east[row + 1 + i] = c else west[row + i - n] = c
            }
        }
        bmp.setPixels(east, 0, s, w - s, 0, s, h)
        bmp.setPixels(west, 0, s, 0, 0, s, h)
        blendSeam(bmp)
        return bmp
    }

    /**
     * Зеркальный crossfade краёв: столбец на расстоянии d от шва смешивается с зеркальным столбцом другой стороны
     * с весом 0.5 * (1 - smoothstep(d / B)). У самого шва обе стороны равны среднему, дальше плавно возвращаются к оригиналу.
     */
    private fun blendSeam(bmp: Bitmap) {
        val w = bmp.width
        val h = bmp.height
        if (w < 128) return
        val b = (w * SEAM_BLEND * 0.5f).roundToInt().coerceIn(8, w / 16)
        val east = IntArray(b * h) // столбцы w-b .. w-1
        val west = IntArray(b * h) // столбцы 0 .. b-1
        bmp.getPixels(east, 0, b, w - b, 0, b, h)
        bmp.getPixels(west, 0, b, 0, 0, b, h)
        for (y in 0 until h) {
            val row = y * b
            for (i in 0 until b) {
                val d = (i + 0.5f) / b
                val k = 0.5f * (1f - d * d * (3f - 2f * d))
                val ei = row + (b - 1 - i) // столбец w-1-i
                val wi = row + i // столбец i
                val e = east[ei]
                val v = west[wi]
                east[ei] = lerpRgb(e, v, k)
                west[wi] = lerpRgb(v, e, k)
            }
        }
        bmp.setPixels(east, 0, b, w - b, 0, b, h)
        bmp.setPixels(west, 0, b, 0, 0, b, h)
    }

    /**
     * Битмап с запасом по бокам: слева копия последних TEX_PAD столбцов карты, справа копия первых.
     * Тогда на шве линейная фильтрация и bump-выборка получают настоящих соседей через ±180°, а не зажатый край.
     * Копирование 1:1 без фильтрации, альфа отключена: полупрозрачность кромки не может затемнить шов.
     */
    private fun padWrap(src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height
        val out = Bitmap.createBitmap(w + 2 * TEX_PAD, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val p = Paint()
        p.isFilterBitmap = false
        p.isAntiAlias = false
        c.drawBitmap(src, TEX_PAD.toFloat(), 0f, p)
        c.drawBitmap(src, Rect(w - TEX_PAD, 0, w, h), Rect(0, 0, TEX_PAD, h), p)
        c.drawBitmap(src, Rect(0, 0, TEX_PAD, h), Rect(w + TEX_PAD, 0, w + 2 * TEX_PAD, h), p)
        out.setHasAlpha(false)
        src.recycle()
        return out
    }

    private fun lerpRgb(a: Int, b: Int, t: Float): Int {
        fun ch(shift: Int): Int {
            val x = (a shr shift) and 255
            val y = (b shr shift) and 255
            return (x + (y - x) * t + 0.5f).toInt()
        }
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    private fun hash3(x: Int, y: Int, z: Int): Float {
        var h = x * 374761393 + y * 668265263 + z * 1274126177
        h = (h xor (h ushr 13)) * 1103515245
        h = h xor (h ushr 16)
        return (h and 0xFFFF) / 65535f
    }

    private fun mixF(a: Float, b: Float, t: Float) = a + (b - a) * t

    private fun noise3(x: Float, y: Float, z: Float): Float {
        val xi = floor(x).toInt()
        val yi = floor(y).toInt()
        val zi = floor(z).toInt()
        var fx = x - xi
        var fy = y - yi
        var fz = z - zi
        fx = fx * fx * (3f - 2f * fx)
        fy = fy * fy * (3f - 2f * fy)
        fz = fz * fz * (3f - 2f * fz)
        val x00 = mixF(hash3(xi, yi, zi), hash3(xi + 1, yi, zi), fx)
        val x10 = mixF(hash3(xi, yi + 1, zi), hash3(xi + 1, yi + 1, zi), fx)
        val x01 = mixF(hash3(xi, yi, zi + 1), hash3(xi + 1, yi, zi + 1), fx)
        val x11 = mixF(hash3(xi, yi + 1, zi + 1), hash3(xi + 1, yi + 1, zi + 1), fx)
        return mixF(mixF(x00, x10, fy), mixF(x01, x11, fy), fz)
    }

    private fun rgb(r: Float, g: Float, b: Float): Int =
        (0xFF shl 24) or ((r * 255f).toInt().coerceIn(0, 255) shl 16) or
            ((g * 255f).toInt().coerceIn(0, 255) shl 8) or (b * 255f).toInt().coerceIn(0, 255)

    /** Запасная дневная карта: океан, материки из шума, полярные шапки (без шва по долготе). */
    private fun proceduralDay(): Bitmap {
        val w = 512
        val h = 256
        val px = IntArray(w * h)
        for (y in 0 until h) {
            val lat = (0.5f - (y + 0.5f) / h) * PI_F
            val cl = cos(lat)
            val sl = sin(lat)
            for (x in 0 until w) {
                val lon = ((x + 0.5f) / w - 0.5f) * 2f * PI_F
                val ex = cl * cos(lon) * 2.1f
                val ey = cl * sin(lon) * 2.1f
                val ez = sl * 2.1f
                val n = noise3(ex, ey, ez) * 0.55f + noise3(ex * 2.1f, ey * 2.1f, ez * 2.1f) * 0.30f +
                    noise3(ex * 4.4f, ey * 4.4f, ez * 4.4f) * 0.15f
                px[y * w + x] = when {
                    abs(lat) > 1.25f -> rgb(0.93f, 0.96f, 0.98f)
                    n > 0.52f -> {
                        val t = ((n - 0.52f) * 5f).coerceIn(0f, 1f)
                        rgb(mixF(0.29f, 0.55f, t), mixF(0.54f, 0.48f, t), mixF(0.24f, 0.33f, t))
                    }
                    else -> {
                        val d = (n / 0.52f).coerceIn(0f, 1f)
                        val k = d * d
                        rgb(mixF(0.04f, 0.10f, k), mixF(0.16f, 0.36f, k), mixF(0.33f, 0.62f, k))
                    }
                }
            }
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }

    /** Запасная ночная карта: огни кучками на суше (суша — где не «океанский» синий). */
    private fun nightFromDay(day: Bitmap): Bitmap {
        val w = 512
        val h = 256
        val small = Bitmap.createScaledBitmap(day, w, h, true)
        val src = IntArray(w * h)
        small.getPixels(src, 0, w, 0, 0, w, h)
        val out = IntArray(w * h)
        for (y in 0 until h) {
            val polar = abs(0.5f - (y + 0.5f) / h) > 0.36f
            for (x in 0 until w) {
                val c = src[y * w + x]
                val r = (c shr 16) and 255
                val b = c and 255
                val land = (b - r) < 20 && !polar
                val lat = (0.5f - (y + 0.5f) / h) * PI_F
                val lon = ((x + 0.5f) / w - 0.5f) * 2f * PI_F
                val cl = cos(lat)
                // шум по точке на сфере, а не по пикселям: кучки огней не рвутся на шве ±180°
                val cluster = noise3(cl * cos(lon) * 7.3f, cl * sin(lon) * 7.3f, sin(lat) * 7.3f + 3f)
                val v = hash3(x * 7, y * 13, 5)
                out[y * w + x] = if (land && cluster > 0.52f && v > 0.90f) {
                    val k = 0.5f + 0.5f * v
                    rgb(1.0f * k, 0.78f * k, 0.40f * k)
                } else {
                    rgb(0.008f, 0.012f, 0.030f)
                }
            }
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    fun drawOrthodrome(
        ds: DrawScope,
        cx: Float,
        cy: Float,
        rad: Float,
        lat1Deg: Double,
        lon1Deg: Double,
        lat2Deg: Double,
        lon2Deg: Double,
        u: Float
    ) {
        val rz = if (lastRad > 3f) lastRad else rad * userZoom
        if (rz < 3f) return
        val la1 = Math.toRadians(lat1Deg)
        val lo1 = Math.toRadians(lon1Deg)
        val la2 = Math.toRadians(lat2Deg)
        val lo2 = Math.toRadians(lon2Deg)

        val x1 = cos(la1) * cos(lo1)
        val y1 = cos(la1) * sin(lo1)
        val z1 = sin(la1)

        val x2 = cos(la2) * cos(lo2)
        val y2 = cos(la2) * sin(lo2)
        val z2 = sin(la2)

        val dot = (x1 * x2 + y1 * y2 + z1 * z2).coerceIn(-1.0, 1.0)
        val omega = kotlin.math.acos(dot)
        if (omega < 1e-4) return
        val sinOmega = sin(omega)

        val bx0 = basis[0].toDouble(); val bx1 = basis[1].toDouble(); val bx2 = basis[2].toDouble()
        val by0 = basis[3].toDouble(); val by1 = basis[4].toDouble(); val by2 = basis[5].toDouble()
        val bz0 = basis[6].toDouble(); val bz1 = basis[7].toDouble(); val bz2 = basis[8].toDouble()

        val path = android.graphics.Path()
        var penDown = false
        val steps = 80
        var p1x = Float.NaN; var p1y = Float.NaN
        var p2x = Float.NaN; var p2y = Float.NaN

        for (i in 0..steps) {
            val t = i.toDouble() / steps
            val k1 = sin((1.0 - t) * omega) / sinOmega
            val k2 = sin(t * omega) / sinOmega
            val px = k1 * x1 + k2 * x2
            val py = k1 * y1 + k2 * y2
            val pz = k1 * z1 + k2 * z2

            val vx = px * bx0 + py * bx1 + pz * bx2
            val vy = px * by0 + py * by1 + pz * by2
            val vz = px * bz0 + py * bz1 + pz * bz2

            val sx = (cx + vx * rz).toFloat()
            val sy = (cy - vy * rz).toFloat()

            if (i == 0 && vz > -0.02) { p1x = sx; p1y = sy }
            if (i == steps && vz > -0.02) { p2x = sx; p2y = sy }

            if (vz >= -0.01) {
                if (!penDown) {
                    path.moveTo(sx, sy)
                    penDown = true
                } else {
                    path.lineTo(sx, sy)
                }
            } else {
                penDown = false
            }
        }

        val cPath = path.asComposePath()
        ds.drawPath(
            path = cPath,
            color = Color(0xFF00F5D4).copy(alpha = 0.28f),
            style = Stroke(width = 5.5f * u, cap = StrokeCap.Round)
        )
        ds.drawPath(
            path = cPath,
            color = Color(0xFF38F9D7),
            style = Stroke(width = 1.7f * u, cap = StrokeCap.Round)
        )
        if (!p1x.isNaN()) {
            ds.drawCircle(color = Color(0xFF38F9D7), radius = 4.2f * u, center = Offset(p1x, p1y))
        }
        if (!p2x.isNaN()) {
            ds.drawCircle(color = Color(0xFFFF6B4A), radius = 4.8f * u, center = Offset(p2x, p2y))
        }
    }
}