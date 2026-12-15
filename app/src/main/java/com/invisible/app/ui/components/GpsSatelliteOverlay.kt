package com.invisible.app.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.os.SystemClock
import android.util.LruCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.asinh
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sinh
import kotlin.math.sqrt
import kotlin.math.tan

private const val TILE_URL = "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile"
private const val CREDIT = "Esri, Maxar, Earthstar Geographics"
private const val USER_AGENT =
    "Mozilla/5.0 (Linux; Android 14; SM-S921B) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36 SEEALL/1.0"

// плавное проявление: тайлы начинают появляться сразу, к FULL_AT стоят на 100% и базовая текстура не просвечивает
private const val SHOW_FROM = 0.04f
private const val FULL_AT = 0.30f
private const val MAX_ALPHA = 1.0f

/** С этого zoomT тайлы начинают грузиться заранее (ещё невидимые), чтобы к концу подлёта уже лежать в кэше. */
private const val PREFETCH_FROM = 0.02f
private const val MIN_Z = 5

/** Верхний уровень тайлов: z = 16 это микрорайон 1–2 км, отдельные дома, дороги, мосты и берег реки. */
private const val MAX_Z = 16

/** Небольшой перекос к более детальному уровню: пиксель тайла чуть меньше пикселя экрана, картинка чётче. */
private const val LEVEL_BIAS = 0.15f

/** Сколько уровней грубее нужного показывать под ещё не загруженным тайлом. */
private const val FALLBACK_LEVELS = 8
private const val MAX_VISIBLE = 200
private const val MAX_PENDING = 24
private const val RETRY_MS = 30_000L
private const val MESH = 8
private const val RAD = (PI / 180.0).toFloat()
private const val RAD_D = PI / 180.0

/** Контраст спутниковых тайлов (+18%) и яркость (+12%): здания, дороги и вода читаются чётко, не тонут в тёмно-зелёном. */
private const val TILE_CONTRAST = 1.18f
private const val TILE_BRIGHTNESS = 1.12f

/** Контраст вокруг середины серого, затем усиление яркости: out = ((c - 0.5) * contrast + 0.5) * brightness. */
private fun tileColorFilter(): ColorMatrixColorFilter {
    val s = TILE_CONTRAST * TILE_BRIGHTNESS
    val t = 255f * 0.5f * (1f - TILE_CONTRAST) * TILE_BRIGHTNESS
    return ColorMatrixColorFilter(
        ColorMatrix(
            floatArrayOf(
                s, 0f, 0f, 0f, t,
                0f, s, 0f, 0f, t,
                0f, 0f, s, 0f, t,
                0f, 0f, 0f, 1f, 0f
            )
        )
    )
}

/** Загрузка тайлов в фоне и кэш в памяти. Любая ошибка сети проглатывается, повтор через [RETRY_MS]. */
private object TileStore {
    private val cache = object : LruCache<Long, Bitmap>(128 * 1024 * 1024) {
        override fun sizeOf(key: Long, value: Bitmap): Int = value.allocationByteCount
    }
    private val pending: MutableSet<Long> = ConcurrentHashMap.newKeySet()
    private val failed = ConcurrentHashMap<Long, Long>()

    @OptIn(ExperimentalCoroutinesApi::class)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(8))

    fun key(z: Int, x: Int, y: Int): Long = (z.toLong() shl 48) or (x.toLong() shl 24) or y.toLong()

    fun get(key: Long): Bitmap? = cache.get(key)

    fun request(z: Int, x: Int, y: Int) {
        val k = key(z, x, y)
        if (pending.size >= MAX_PENDING || k in pending) return
        val bad = failed[k]
        if (bad != null && SystemClock.elapsedRealtime() - bad < RETRY_MS) return
        pending.add(k)
        scope.launch {
            val bmp = runCatching { download("$TILE_URL/$z/$y/$x") }.getOrNull()
            if (bmp != null) {
                cache.put(k, bmp)
                failed.remove(k)
            } else {
                failed[k] = SystemClock.elapsedRealtime()
            }
            pending.remove(k)
        }
    }

    private fun download(url: String): Bitmap? {
        val c = URL(url).openConnection() as HttpURLConnection
        return try {
            c.connectTimeout = 6000
            c.readTimeout = 10000
            c.instanceFollowRedirects = true
            c.setRequestProperty("User-Agent", USER_AGENT)
            c.setRequestProperty("Accept", "image/jpeg,image/png,image/*;q=0.8,*/*;q=0.5")
            if (c.responseCode != HttpURLConnection.HTTP_OK) null else c.inputStream.use { BitmapFactory.decodeStream(it) }
        } finally {
            c.disconnect()
        }
    }
}

/** Переиспользуемые объекты рисования (только главный поток). */
private object OverlayDraw {
    val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = tileColorFilter() }
    val credit = Paint(Paint.ANTI_ALIAS_FLAG)
    val verts = FloatArray((MESH + 1) * (MESH + 1) * 2)
    val clip = Path()
}

private class TileRange(val z: Int, val x0: Int, val x1: Int, val y0: Int, val y1: Int) {
    val count: Int get() = (x1 - x0 + 1) * (y1 - y0 + 1)
}

/** Уровень тайлов под радиус шара: один пиксель тайла ≈ один пиксель глобуса в центре кадра. */
private fun tileLevel(radius: Float, lat: Float): Int =
    floor(
        log2(2f * PI.toFloat() * radius * cos(lat * RAD).coerceAtLeast(0.1f) / 256f) + 0.5f + LEVEL_BIAS
    ).toInt().coerceIn(MIN_Z, MAX_Z)

/**
 * Заранее грузит тайлы под финальный кадр подлёта: от грубых уровней к точному, вокруг точки пользователя,
 * внутри каждого уровня от центра кадра к краям. Когда камера дойдёт до финального радиуса, нужные тайлы
 * уже в кэше и проявляются сразу, без размытой базовой текстуры.
 */
private fun DrawScope.prefetchTiles(lat: Float, lon: Float, finalRadius: Float) {
    val latC = lat.coerceIn(-85f, 85f)
    val zF = tileLevel(finalRadius, latC)
    val tilePxF = (2f * PI.toFloat() * finalRadius * cos(latC * RAD).coerceAtLeast(0.1f) / (1 shl zF)).coerceAtLeast(32f)
    for (z in MIN_Z..zF) {
        val n = 1 shl z
        val tileScreen = tilePxF * (1 shl (zF - z))
        val hx = ceil(0.55f * size.width / tileScreen).toInt().coerceAtLeast(1)
        val hy = ceil(0.80f * size.height / tileScreen).toInt().coerceAtLeast(1)
        val cx = ((lon + 180f) / 360f * n).toInt()
        val cy = ((1f - asinh(tan(latC * RAD)) / PI.toFloat()) / 2f * n).toInt().coerceIn(0, n - 1)
        val rMax = max(hx, hy)
        for (ring in 0..rMax) {
            for (dy in -ring..ring) {
                if (abs(dy) > hy) continue
                val ty = cy + dy
                if (ty < 0 || ty >= n) continue
                val edgeRow = abs(dy) == ring
                var dx = -ring
                while (dx <= ring) {
                    if (abs(dx) <= hx) {
                        val tx = Math.floorMod(cx + dx, n)
                        if (TileStore.get(TileStore.key(z, tx, ty)) == null) TileStore.request(z, tx, ty)
                    }
                    // внутри кольца идём по всем клеткам верхней и нижней строки, в остальных только по краям
                    dx += if (edgeRow) 1 else 2 * ring
                }
            }
        }
    }
}

/**
 * Какие тайлы уровня [z] попадают на экран: обратная ортографическая проекция сетки экранных точек.
 * Считается в Double: при радиусе шара в сотни тысяч пикселей (уровень города) Float терял бы доли тайла.
 */
private fun DrawScope.visibleTiles(z: Int, lat: Float, lon: Float, c: Offset, r: Float): TileRange {
    val n = 1 shl z
    val latR = lat.toDouble() * RAD_D
    val ct = cos(latR)
    val st = sin(latR)
    val rr = r.toDouble()
    var minX = Double.MAX_VALUE
    var maxX = -Double.MAX_VALUE
    var minY = Double.MAX_VALUE
    var maxY = -Double.MAX_VALUE
    for (i in 0..8) for (j in 0..16) {
        var px = (size.width * i / 8f - c.x) / rr
        var py = (size.height * j / 16f - c.y) / rr
        val d = hypot(px, py)
        if (d > 0.999) {
            px *= 0.999 / d
            py *= 0.999 / d
        }
        val pz = sqrt((1.0 - px * px - py * py).coerceAtLeast(0.0))
        // обратная проекция: экранная точка (px, py, pz) в систему, где центр кадра лежит на широте lat
        val y0 = py * ct - pz * st
        val z0 = py * st + pz * ct
        val la = asin((-y0).coerceIn(-1.0, 1.0)).coerceIn(-1.4844, 1.4844) // предел Web Mercator ±85.05°
        val lo = lon.toDouble() + atan2(px, z0) / RAD_D
        val fx = (lo + 180.0) / 360.0 * n
        val fy = (1.0 - asinh(tan(la)) / PI) / 2.0 * n
        minX = minOf(minX, fx)
        maxX = maxOf(maxX, fx)
        minY = minOf(minY, fy)
        maxY = maxOf(maxY, fy)
    }
    val x0 = floor(minX).toInt()
    return TileRange(
        z, x0, minOf(floor(maxX).toInt(), x0 + n - 1),
        floor(minY).toInt().coerceIn(0, n - 1), floor(maxY).toInt().coerceIn(0, n - 1)
    )
}

/**
 * Натягивает тайл на шар сеткой MESH x MESH. Тайлы, заходящие за горизонт, пропускаются.
 * Web Mercator (x, y тайла) -> широта/долгота -> ортографическая проекция с центром кадра в (lat, lon), север сверху.
 * Вся тригонометрия в Double, во Float переводятся только готовые экранные координаты.
 */
private fun DrawScope.drawTile(bmp: Bitmap, z: Int, x: Int, y: Int, lat: Float, lon: Float, c: Offset, r: Float): Boolean {
    val n = (1 shl z).toDouble()
    val latR = lat.toDouble() * RAD_D
    val ct = cos(latR)
    val st = sin(latR)
    val rr = r.toDouble()
    val lonD = lon.toDouble()
    val v = OverlayDraw.verts
    var k = 0
    for (j in 0..MESH) {
        val la = atan(sinh(PI * (1.0 - 2.0 * (y + j.toDouble() / MESH) / n)))
        val cLa = cos(la)
        val y0 = -sin(la)
        for (i in 0..MESH) {
            val dl = ((x + i.toDouble() / MESH) / n * 360.0 - 180.0 - lonD) * RAD_D
            val z0 = cLa * cos(dl)
            if (-y0 * st + z0 * ct <= 0.0) return false
            v[k++] = (c.x + cLa * sin(dl) * rr).toFloat()
            v[k++] = (c.y + (y0 * ct + z0 * st) * rr).toFloat()
        }
    }
    drawContext.canvas.nativeCanvas.drawBitmapMesh(bmp, MESH, MESH, v, 0, null, 0, OverlayDraw.paint)
    return true
}

/**
 * Спутниковые тайлы поверх 3D-Земли. Камера та же, что у глобуса: в центре диска ([lat], [lon]), север сверху.
 * Вызывается из Canvas каждый кадр; пока тайла нет (или нет сети), на его месте виден сам глобус.
 * [warm] — начать предзагрузку тайлов под [finalRadius] ещё до начала приближения (камера уже стоит над точкой).
 */
fun DrawScope.GpsSatelliteOverlay(
    lat: Float, lon: Float, zoomT: Float, center: Offset, radius: Float,
    finalRadius: Float = 0f,
    warm: Boolean = false
) {
    var lo = lon % 360f
    if (lo > 180f) lo -= 360f
    if (lo < -180f) lo += 360f
    // предзагрузка идёт до подлёта (warm) или с его начала, ещё до того как тайлы станут видны
    if (finalRadius > radius && (warm || zoomT > PREFETCH_FROM)) prefetchTiles(lat, lo, finalRadius)

    val t = ((zoomT - SHOW_FROM) / (FULL_AT - SHOW_FROM)).coerceIn(0f, 1f)
    val alpha = t * t * t * (t * (t * 6f - 15f) + 10f) * MAX_ALPHA // smootherstep: нулевая скорость и в начале, и в конце
    if (alpha < 0.01f || radius < 1f) return

    // уровень под разрешение экрана: один пиксель тайла ≈ один пиксель глобуса в центре кадра
    var z = tileLevel(radius, lat)
    var range = visibleTiles(z, lat, lo, center, radius)
    while (range.count > MAX_VISIBLE && z > 3) {
        z--
        range = visibleTiles(z, lat, lo, center, radius)
    }

    val zl = z
    val n = 1 shl zl
    val ready = ArrayList<Pair<Int, Int>>()
    val missing = ArrayList<Pair<Int, Int>>()
    for (tx in range.x0..range.x1) for (ty in range.y0..range.y1) {
        val x = Math.floorMod(tx, n)
        if (TileStore.get(TileStore.key(zl, x, ty)) != null) ready.add(x to ty) else missing.add(x to ty)
    }

    // при полном проявлении тайлы рисуются строго непрозрачно
    OverlayDraw.paint.alpha = if (alpha >= 0.999f) 255 else (alpha * 255f).toInt()
    var drawn = false

    fun paintTiles() {
        // пока точные тайлы грузятся, под ними остаются более грубые из кэша (от самых грубых к ближним)
        for (up in FALLBACK_LEVELS downTo 1) {
            if (zl - up < 0) continue
            for ((x, y) in missing.map { (it.first shr up) to (it.second shr up) }.distinct()) {
                val b = TileStore.get(TileStore.key(zl - up, x, y)) ?: continue
                if (drawTile(b, zl - up, x, y, lat, lo, center, radius)) drawn = true
            }
        }
        for ((x, y) in ready) {
            val b = TileStore.get(TileStore.key(zl, x, y)) ?: continue
            if (drawTile(b, zl, x, y, lat, lo, center, radius)) drawn = true
        }
    }

    // когда диск планеты целиком накрывает экран (уровень города), обрезка по кругу не нужна
    val reach = hypot(max(center.x, size.width - center.x), max(center.y, size.height - center.y))
    if (reach < radius * 0.985f) {
        paintTiles()
    } else {
        OverlayDraw.clip.rewind()
        OverlayDraw.clip.addOval(Rect(center, radius))
        clipPath(OverlayDraw.clip) { paintTiles() }
    }

    // сначала тайлы у центра кадра
    val cx = (lo + 180f) / 360f * n
    val cy = (1f - asinh(tan(lat.coerceIn(-85f, 85f) * RAD)) / PI.toFloat()) / 2f * n
    missing.sortBy { (x, y) ->
        var dx = abs(x + 0.5f - cx)
        if (dx > n / 2f) dx = n - dx
        hypot(dx, y + 0.5f - cy)
    }
    for ((x, y) in missing) TileStore.request(zl, x, y)

    if (drawn) {
        val u = 1.dp.toPx()
        OverlayDraw.credit.color = android.graphics.Color.argb((alpha * 170f).toInt(), 255, 255, 255)
        OverlayDraw.credit.textSize = 9f * u
        drawContext.canvas.nativeCanvas.drawText(CREDIT, 8f * u, size.height - 8f * u, OverlayDraw.credit)
    }
}
