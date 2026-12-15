package com.invisible.app.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import kotlin.math.asin
import kotlin.math.asinh
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.log2
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sinh
import kotlin.math.sqrt
import kotlin.math.tan

private const val TILE_URL = "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile"
private const val CREDIT = "Esri, Maxar, Earthstar Geographics"
// плавное проявление: тайлы начинают появляться почти сразу, к FULL_AT стоят на 100% и базовая текстура не просвечивает
private const val SHOW_FROM = 0.08f
private const val FULL_AT = 0.48f
private const val MAX_ALPHA = 1.0f

/** С этого zoomT тайлы начинают грузиться заранее (ещё невидимые), чтобы к концу подлёта уже лежать в кэше. */
private const val PREFETCH_FROM = 0.02f
private const val MIN_Z = 5
private const val MAX_Z = 10

/** Сколько уровней грубее нужного показывать под ещё не загруженным тайлом. */
private const val FALLBACK_LEVELS = 4
private const val MAX_VISIBLE = 128
private const val MAX_PENDING = 16
private const val RETRY_MS = 30_000L
private const val MESH = 8
private const val RAD = (PI / 180.0).toFloat()

/** Загрузка тайлов в фоне и кэш в памяти. Любая ошибка сети проглатывается, повтор через [RETRY_MS]. */
private object TileStore {
    private val cache = object : LruCache<Long, Bitmap>(96 * 1024 * 1024) {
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
            c.connectTimeout = 5000
            c.readTimeout = 8000
            c.setRequestProperty("User-Agent", "SEEALL-Android")
            if (c.responseCode != 200) null else c.inputStream.use { BitmapFactory.decodeStream(it) }
        } finally {
            c.disconnect()
        }
    }
}

/** Переиспользуемые объекты рисования (только главный поток). */
private object OverlayDraw {
    val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    val credit = Paint(Paint.ANTI_ALIAS_FLAG)
    val verts = FloatArray((MESH + 1) * (MESH + 1) * 2)
    val clip = Path()
}

private class TileRange(val z: Int, val x0: Int, val x1: Int, val y0: Int, val y1: Int) {
    val count: Int get() = (x1 - x0 + 1) * (y1 - y0 + 1)
}

/** Уровень тайлов под радиус шара: один пиксель тайла ≈ один пиксель глобуса в центре кадра. */
private fun tileLevel(radius: Float, lat: Float): Int =
    log2(2f * PI.toFloat() * radius * cos(lat * RAD).coerceAtLeast(0.1f) / 256f).roundToInt().coerceIn(MIN_Z, MAX_Z)

/**
 * Заранее грузит тайлы под финальный кадр подлёта: от грубых уровней к точному, вокруг точки пользователя.
 * Когда камера дойдёт до финального радиуса, нужные тайлы уже в кэше и проявляются сразу, без размытой базовой текстуры.
 */
private fun DrawScope.prefetchTiles(lat: Float, lon: Float, finalRadius: Float) {
    val latC = lat.coerceIn(-85f, 85f)
    val zF = tileLevel(finalRadius, latC)
    val tilePxF = (2f * PI.toFloat() * finalRadius * cos(latC * RAD).coerceAtLeast(0.1f) / (1 shl zF)).coerceAtLeast(32f)
    for (z in maxOf(MIN_Z, zF - FALLBACK_LEVELS)..zF) {
        val n = 1 shl z
        val tileScreen = tilePxF * (1 shl (zF - z))
        val hx = kotlin.math.ceil(0.55f * size.width / tileScreen).toInt().coerceAtLeast(1)
        val hy = kotlin.math.ceil(0.80f * size.height / tileScreen).toInt().coerceAtLeast(1)
        val cx = ((lon + 180f) / 360f * n).toInt()
        val cy = ((1f - asinh(tan(latC * RAD)) / PI.toFloat()) / 2f * n).toInt().coerceIn(0, n - 1)
        for (dy in -hy..hy) {
            val ty = cy + dy
            if (ty < 0 || ty >= n) continue
            for (dx in -hx..hx) {
                val tx = Math.floorMod(cx + dx, n)
                if (TileStore.get(TileStore.key(z, tx, ty)) == null) TileStore.request(z, tx, ty)
            }
        }
    }
}

/** Какие тайлы уровня [z] попадают на экран: обратная ортографическая проекция сетки экранных точек. */
private fun DrawScope.visibleTiles(z: Int, lat: Float, lon: Float, c: Offset, r: Float): TileRange {
    val n = 1 shl z
    val ct = cos(lat * RAD)
    val st = sin(lat * RAD)
    var minX = Float.MAX_VALUE
    var maxX = -Float.MAX_VALUE
    var minY = Float.MAX_VALUE
    var maxY = -Float.MAX_VALUE
    for (i in 0..8) for (j in 0..16) {
        var px = (size.width * i / 8f - c.x) / r
        var py = (size.height * j / 16f - c.y) / r
        val d = hypot(px, py)
        if (d > 0.999f) {
            px *= 0.999f / d
            py *= 0.999f / d
        }
        val pz = sqrt((1f - px * px - py * py).coerceAtLeast(0f))
        val y0 = py * ct - pz * st
        val z0 = py * st + pz * ct
        val la = asin((-y0).coerceIn(-1f, 1f)).coerceIn(-1.4844f, 1.4844f) // предел Web Mercator ±85.05°
        val lo = lon + atan2(px, z0) / RAD
        val fx = (lo + 180f) / 360f * n
        val fy = (1f - asinh(tan(la)) / PI.toFloat()) / 2f * n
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

/** Натягивает тайл на шар сеткой MESH x MESH. Тайлы, заходящие за горизонт, пропускаются. */
private fun DrawScope.drawTile(bmp: Bitmap, z: Int, x: Int, y: Int, lat: Float, lon: Float, c: Offset, r: Float): Boolean {
    val n = (1 shl z).toFloat()
    val ct = cos(lat * RAD)
    val st = sin(lat * RAD)
    val v = OverlayDraw.verts
    var k = 0
    for (j in 0..MESH) {
        val la = atan(sinh(PI.toFloat() * (1f - 2f * (y + j.toFloat() / MESH) / n)))
        val cLa = cos(la)
        val y0 = -sin(la)
        for (i in 0..MESH) {
            val dl = ((x + i.toFloat() / MESH) / n * 360f - 180f - lon) * RAD
            val z0 = cLa * cos(dl)
            if (-y0 * st + z0 * ct <= 0f) return false
            v[k++] = c.x + cLa * sin(dl) * r
            v[k++] = c.y + (y0 * ct + z0 * st) * r
        }
    }
    drawContext.canvas.nativeCanvas.drawBitmapMesh(bmp, MESH, MESH, v, 0, null, 0, OverlayDraw.paint)
    return true
}

/**
 * Спутниковые тайлы поверх 3D-Земли. Камера та же, что у глобуса: в центре диска ([lat], [lon]), север сверху.
 * Вызывается из Canvas каждый кадр; пока тайла нет (или нет сети), на его месте виден сам глобус.
 */
fun DrawScope.GpsSatelliteOverlay(
    lat: Float, lon: Float, zoomT: Float, center: Offset, radius: Float,
    finalRadius: Float = 0f
) {
    var lo = lon % 360f
    if (lo > 180f) lo -= 360f
    if (lo < -180f) lo += 360f
    // предзагрузка идёт с начала подлёта, ещё до того как тайлы станут видны
    if (finalRadius > radius && zoomT > PREFETCH_FROM) prefetchTiles(lat, lo, finalRadius)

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

    val n = 1 shl z
    val ready = ArrayList<Pair<Int, Int>>()
    val missing = ArrayList<Pair<Int, Int>>()
    for (tx in range.x0..range.x1) for (ty in range.y0..range.y1) {
        val x = Math.floorMod(tx, n)
        if (TileStore.get(TileStore.key(z, x, ty)) != null) ready.add(x to ty) else missing.add(x to ty)
    }

    OverlayDraw.paint.alpha = (alpha * 255f).toInt()
    var drawn = false
    OverlayDraw.clip.rewind()
    OverlayDraw.clip.addOval(Rect(center, radius))
    clipPath(OverlayDraw.clip) {
        // пока точные тайлы грузятся, под ними остаются более грубые из кэша (от самых грубых к ближним)
        for (up in FALLBACK_LEVELS downTo 1) {
            if (z - up < 0) continue
            for ((x, y) in missing.map { (it.first shr up) to (it.second shr up) }.distinct()) {
                val b = TileStore.get(TileStore.key(z - up, x, y)) ?: continue
                if (drawTile(b, z - up, x, y, lat, lo, center, radius)) drawn = true
            }
        }
        for ((x, y) in ready) {
            val b = TileStore.get(TileStore.key(z, x, y)) ?: continue
            if (drawTile(b, z, x, y, lat, lo, center, radius)) drawn = true
        }
    }

    // сначала тайлы у центра кадра
    val cx = (lo + 180f) / 360f * n
    val cy = (1f - asinh(tan(lat.coerceIn(-85f, 85f) * RAD)) / PI.toFloat()) / 2f * n
    missing.sortBy { (x, y) ->
        var dx = kotlin.math.abs(x + 0.5f - cx)
        if (dx > n / 2f) dx = n - dx
        hypot(dx, y + 0.5f - cy)
    }
    for ((x, y) in missing) TileStore.request(z, x, y)

    if (drawn) {
        val u = 1.dp.toPx()
        OverlayDraw.credit.color = android.graphics.Color.argb((alpha * 170f).toInt(), 255, 255, 255)
        OverlayDraw.credit.textSize = 9f * u
        drawContext.canvas.nativeCanvas.drawText(CREDIT, 8f * u, size.height - 8f * u, OverlayDraw.credit)
    }
}
