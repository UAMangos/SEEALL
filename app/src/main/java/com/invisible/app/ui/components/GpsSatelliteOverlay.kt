package com.invisible.app.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.os.SystemClock
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.net.HttpURLConnection
import java.net.URL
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
import kotlin.math.min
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

/** Верхний уровень тайлов: z = 18 это отдельные дома и крыши; выше глобус дозумливается масштабом меша. */
private const val MAX_Z = 18

/** Небольшой перекос к более детальному уровню: пиксель тайла чуть меньше пикселя экрана, картинка чётче. */
private const val LEVEL_BIAS = 0.15f

/** Сколько уровней грубее нужного показывать под ещё не загруженным тайлом. */
private const val FALLBACK_LEVELS = 8
private const val MAX_VISIBLE = 200
private const val MAX_PENDING = 24
private const val RETRY_MS = 30_000L
private const val FAILED_CAP = 128
private const val MESH = 8
private const val RAD_D = PI / 180.0

/** Предел широты Web Mercator. */
private const val MERCATOR_MAX_LAT = 85.0511

/** Бюджет памяти под декодированные тайлы. */
private const val CACHE_BYTES = 128L * 1024L * 1024L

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

/**
 * Загрузка тайлов в фоне и кэш в памяти. Любая ошибка сети проглатывается, повтор через [RETRY_MS].
 * Все структуры на примитивных массивах: чтение из draw-пути ([get], [request]) не создаёт объектов
 * (ни боксинга Long в стандартных кэше и множествах, ни итераторов).
 */
internal object TileStore {
    private val lock = Any()

    // кэш: отсортированные по ключу массивы, вытеснение по давности обращения
    private var keys = LongArray(256)
    private var vals = arrayOfNulls<Bitmap>(256)
    private var stamps = LongArray(256)
    private var count = 0
    private var bytes = 0L
    private var clock = 0L

    // загружаемые сейчас и недавно упавшие (кольцо); 0 = пустая ячейка, реальные ключи всегда > 0
    private val pendingKeys = LongArray(MAX_PENDING)
    private var pendingCount = 0
    private val failedKeys = LongArray(FAILED_CAP)
    private val failedAt = LongArray(FAILED_CAP)
    private var failedHead = 0

    @OptIn(ExperimentalCoroutinesApi::class)
    private val job = SupervisorJob()
    private val scope = CoroutineScope(job + Dispatchers.IO.limitedParallelism(8))

    fun key(z: Int, x: Int, y: Int): Long = (z.toLong() shl 48) or (x.toLong() shl 24) or y.toLong()

    fun get(key: Long): Bitmap? = synchronized(lock) {
        val i = java.util.Arrays.binarySearch(keys, 0, count, key)
        if (i < 0) {
            null
        } else {
            stamps[i] = ++clock
            vals[i]
        }
    }

    private fun put(key: Long, bmp: Bitmap) = synchronized(lock) {
        val i = java.util.Arrays.binarySearch(keys, 0, count, key)
        if (i >= 0) {
            bytes += bmp.allocationByteCount - (vals[i]?.allocationByteCount ?: 0)
            vals[i] = bmp
            stamps[i] = ++clock
        } else {
            val at = -i - 1
            if (count == keys.size) {
                keys = keys.copyOf(count * 2)
                vals = vals.copyOf(count * 2)
                stamps = stamps.copyOf(count * 2)
            }
            System.arraycopy(keys, at, keys, at + 1, count - at)
            System.arraycopy(vals, at, vals, at + 1, count - at)
            System.arraycopy(stamps, at, stamps, at + 1, count - at)
            keys[at] = key
            vals[at] = bmp
            stamps[at] = ++clock
            count++
            bytes += bmp.allocationByteCount
        }
        while (bytes > CACHE_BYTES && count > 1) {
            var old = 0
            for (j in 1 until count) if (stamps[j] < stamps[old]) old = j
            bytes -= vals[old]?.allocationByteCount ?: 0
            System.arraycopy(keys, old + 1, keys, old, count - old - 1)
            System.arraycopy(vals, old + 1, vals, old, count - old - 1)
            System.arraycopy(stamps, old + 1, stamps, old, count - old - 1)
            count--
            vals[count] = null
        }
    }

    /**
     * Ставит загрузку тайла в очередь. Возвращает false только если очередь заполнена
     * (вызывающему нет смысла просить остальные тайлы в этом кадре); true — принято, уже грузится или недавно упало.
     * Строка URL и корутина создаются только когда реально стартует новая загрузка.
     */
    fun request(z: Int, x: Int, y: Int): Boolean {
        val k = key(z, x, y)
        synchronized(lock) {
            if (pendingCount >= MAX_PENDING) return false
            for (i in 0 until pendingCount) if (pendingKeys[i] == k) return true
            val now = SystemClock.elapsedRealtime()
            for (i in 0 until FAILED_CAP) if (failedKeys[i] == k && now - failedAt[i] < RETRY_MS) return true
            pendingKeys[pendingCount++] = k
        }
        scope.launch {
            val bmp = runCatching { download("$TILE_URL/$z/$y/$x") }.getOrNull()
            synchronized(lock) {
                for (i in 0 until FAILED_CAP) if (failedKeys[i] == k) failedKeys[i] = 0L
            }
            if (bmp != null) {
                put(k, bmp)
            } else {
                synchronized(lock) {
                    failedKeys[failedHead] = k
                    failedAt[failedHead] = SystemClock.elapsedRealtime()
                    failedHead = (failedHead + 1) % FAILED_CAP
                }
            }
            synchronized(lock) {
                for (i in 0 until pendingCount) {
                    if (pendingKeys[i] == k) {
                        pendingKeys[i] = pendingKeys[pendingCount - 1]
                        pendingCount--
                        break
                    }
                }
            }
        }
        return true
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

    /** Отменяет все фоновые загрузки тайлов и очищает очередь. */
    fun shutdown() {
        job.cancel()
    }
}

/** Переиспользуемые объекты и буферы рисования (только главный поток). */
private object OverlayDraw {
    val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = tileColorFilter() }
    val credit = Paint(Paint.ANTI_ALIAS_FLAG)
    val verts = FloatArray((MESH + 1) * (MESH + 1) * 2)
    val clip = Path()

    // выборка тайлов кадра: прямоугольник [rx0..rx1] x [ry0..ry1] (rx может выходить за 0..n-1 у шва ±180°)
    var rx0 = 0
    var rx1 = 0
    var ry0 = 0
    var ry1 = 0

    /** Битмапы сетки выборки, индекс (tx - rx0) * высота + (ty - ry0); null = тайла в кэше нет. */
    val bmps = arrayOfNulls<Bitmap>(MAX_VISIBLE)

    /** Недостающие тайлы кадра, отсортированные по расстоянию до центра кадра. */
    val missX = IntArray(MAX_VISIBLE)
    val missY = IntArray(MAX_VISIBLE)
    val missD = FloatArray(MAX_VISIBLE)
}

/** Уровень тайлов под радиус шара: один пиксель тайла ≈ один пиксель глобуса в центре кадра. */
private fun tileLevel(radius: Float, lat: Double): Int =
    floor(
        log2(2.0 * PI * radius * cos(lat * RAD_D).coerceAtLeast(0.1) / 256.0) + 0.5 + LEVEL_BIAS
    ).toInt().coerceIn(MIN_Z, MAX_Z)

/**
 * Заранее грузит тайлы под финальный кадр подлёта: от грубых уровней к точному, вокруг точки пользователя,
 * внутри каждого уровня от центра кадра к краям. Когда камера дойдёт до финального радиуса, нужные тайлы
 * уже в кэше и проявляются сразу, без размытой базовой текстуры.
 */
private fun DrawScope.prefetchTiles(lat: Double, lon: Double, finalRadius: Float) {
    val latC = lat.coerceIn(-85.0, 85.0)
    val zF = tileLevel(finalRadius, latC)
    val tilePxF = (2.0 * PI * finalRadius * cos(latC * RAD_D).coerceAtLeast(0.1) / (1 shl zF)).coerceAtLeast(32.0).toFloat()
    for (z in MIN_Z..zF) {
        val n = 1 shl z
        val tileScreen = tilePxF * (1 shl (zF - z))
        val hx = ceil(0.55f * size.width / tileScreen).toInt().coerceAtLeast(1)
        val hy = ceil(0.80f * size.height / tileScreen).toInt().coerceAtLeast(1)
        val cx = ((lon + 180.0) / 360.0 * n).toInt()
        val cy = ((1.0 - asinh(tan(latC * RAD_D)) / PI) / 2.0 * n).toInt().coerceIn(0, n - 1)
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
 * Считается в Double: при радиусе шара в миллионы пикселей (уровень города) Float терял бы доли тайла.
 * Экран повёрнут относительно «север сверху» на rho = -[headingDeg] по часовой, поэтому точки сетки
 * сначала поворачиваются обратно (иначе у краёв экрана выпадут тайлы).
 * Результат кладёт в [OverlayDraw] (rx0..ry1) и возвращает число тайлов.
 */
private fun DrawScope.visibleTiles(z: Int, lat: Double, lon: Double, c: Offset, r: Float, headingDeg: Float): Int {
    val n = 1 shl z
    val latR = lat * RAD_D
    val ct = cos(latR)
    val st = sin(latR)
    val rr = r.toDouble()
    val rho = -headingDeg.toDouble() * RAD_D
    val sr = sin(rho)
    val cr = cos(rho)
    var minX = Double.MAX_VALUE
    var maxX = -Double.MAX_VALUE
    var minY = Double.MAX_VALUE
    var maxY = -Double.MAX_VALUE
    for (i in 0..8) for (j in 0..16) {
        val dx = (size.width * i / 8f - c.x).toDouble()
        val dy = (size.height * j / 16f - c.y).toDouble()
        // экран = R(rho) * (север сверху), значит север сверху = R(-rho) * экран
        var px = (dx * cr + dy * sr) / rr
        var py = (-dx * sr + dy * cr) / rr
        val d = hypot(px, py)
        if (d > 0.999) {
            px *= 0.999 / d
            py *= 0.999 / d
        }
        val pz = sqrt((1.0 - px * px - py * py).coerceAtLeast(0.0))
        // обратная проекция: точка (px, py, pz) в систему, где центр кадра лежит на широте lat
        val y0 = py * ct - pz * st
        val z0 = py * st + pz * ct
        val la = asin((-y0).coerceIn(-1.0, 1.0)).coerceIn(-1.4844, 1.4844) // предел Web Mercator ±85.05°
        val lo = lon + atan2(px, z0) / RAD_D
        val fx = (lo + 180.0) / 360.0 * n
        val fy = (1.0 - asinh(tan(la)) / PI) / 2.0 * n
        minX = min(minX, fx)
        maxX = max(maxX, fx)
        minY = min(minY, fy)
        maxY = max(maxY, fy)
    }
    val o = OverlayDraw
    val x0 = floor(minX).toInt()
    o.rx0 = x0
    o.rx1 = min(floor(maxX).toInt(), x0 + n - 1)
    o.ry0 = floor(minY).toInt().coerceIn(0, n - 1)
    o.ry1 = floor(maxY).toInt().coerceIn(0, n - 1)
    return (o.rx1 - o.rx0 + 1) * (o.ry1 - o.ry0 + 1)
}

/**
 * Натягивает тайл на шар сеткой MESH x MESH. Тайлы, заходящие за горизонт, пропускаются.
 * Web Mercator (x, y тайла) -> широта/долгота -> ортографическая проекция с центром кадра в (lat, lon), север сверху
 * (поворот на экране делает холст). [ct] и [st] — cos и sin широты центра кадра.
 * Вся тригонометрия в Double, во Float переводятся только готовые экранные координаты.
 */
private fun DrawScope.drawTile(
    bmp: Bitmap, z: Int, x: Int, y: Int, lon: Double, ct: Double, st: Double, c: Offset, r: Float
): Boolean {
    val n = (1 shl z).toDouble()
    val rr = r.toDouble()
    val v = OverlayDraw.verts
    var k = 0
    for (j in 0..MESH) {
        val la = atan(sinh(PI * (1.0 - 2.0 * (y + j.toDouble() / MESH) / n)))
        val cLa = cos(la)
        val y0 = -sin(la)
        for (i in 0..MESH) {
            val dl = ((x + i.toDouble() / MESH) / n * 360.0 - 180.0 - lon) * RAD_D
            val z0 = cLa * cos(dl)
            if (-y0 * st + z0 * ct <= 0.0) return false
            v[k++] = (c.x + cLa * sin(dl) * rr).toFloat()
            v[k++] = (c.y + (y0 * ct + z0 * st) * rr).toFloat()
        }
    }
    drawContext.canvas.nativeCanvas.drawBitmapMesh(bmp, MESH, MESH, v, 0, null, 0, OverlayDraw.paint)
    return true
}

/** Есть ли среди тайлов сетки выборки в прямоугольнике [cx0..cx1] x [cy0..cy1] хоть один без битмапа. */
private fun anyMissing(cx0: Int, cx1: Int, cy0: Int, cy1: Int, h: Int): Boolean {
    val o = OverlayDraw
    for (tx in cx0..cx1) {
        val base = (tx - o.rx0) * h - o.ry0
        for (ty in cy0..cy1) if (o.bmps[base + ty] == null) return true
    }
    return false
}

/** Рисует тайлы кадра (грубые подложки под недостающими, затем готовые точного уровня). Без аллокаций. */
private fun DrawScope.paintTiles(
    z: Int, n: Int, lon: Double, ct: Double, st: Double, c: Offset, r: Float, missCount: Int
): Boolean {
    val o = OverlayDraw
    val h = o.ry1 - o.ry0 + 1
    var drawn = false

    // пока точные тайлы грузятся, под ними остаются более грубые из кэша (от самых грубых к ближним)
    if (missCount > 0) {
        for (up in FALLBACK_LEVELS downTo 1) {
            val zp = z - up
            if (zp < 0) continue
            val np = 1 shl zp
            for (px in (o.rx0 shr up)..(o.rx1 shr up)) {
                val cx0 = max(o.rx0, px shl up)
                val cx1 = min(o.rx1, ((px + 1) shl up) - 1)
                for (py in (o.ry0 shr up)..(o.ry1 shr up)) {
                    val cy0 = max(o.ry0, py shl up)
                    val cy1 = min(o.ry1, ((py + 1) shl up) - 1)
                    if (!anyMissing(cx0, cx1, cy0, cy1, h)) continue
                    val xw = Math.floorMod(px, np)
                    val b = TileStore.get(TileStore.key(zp, xw, py)) ?: continue
                    if (drawTile(b, zp, xw, py, lon, ct, st, c, r)) drawn = true
                }
            }
        }
    }

    var idx = 0
    for (tx in o.rx0..o.rx1) for (ty in o.ry0..o.ry1) {
        val b = o.bmps[idx++] ?: continue
        if (drawTile(b, z, Math.floorMod(tx, n), ty, lon, ct, st, c, r)) drawn = true
    }
    return drawn
}

/**
 * Спутниковые тайлы поверх 3D-Земли. Камера та же, что у глобуса: в центре диска ([lat], [lon]) в градусах,
 * север повёрнут на экране по часовой на -[headingDeg] (как в EarthGlobe.stepBasis). Все координаты в Double:
 * на уровне z >= 18 Float терял 1–3 пикселя.
 * Вызывается из Canvas каждый кадр; пока тайла нет (или нет сети), на его месте виден сам глобус.
 * [warm] — начать предзагрузку тайлов под [finalRadius] ещё до начала приближения (камера уже стоит над точкой).
 * Предзагрузка не учитывает поворот: она нужна только GPS-экрану, где [headingDeg] = 0.
 */
fun DrawScope.GpsSatelliteOverlay(
    lat: Double, lon: Double, zoomT: Float, center: Offset, radius: Float,
    headingDeg: Float = 0f,
    finalRadius: Float = 0f,
    warm: Boolean = false
) {
    var lo = lon % 360.0
    if (lo > 180.0) lo -= 360.0
    if (lo < -180.0) lo += 360.0
    val la = lat.coerceIn(-MERCATOR_MAX_LAT, MERCATOR_MAX_LAT)
    // предзагрузка идёт до подлёта (warm) или с его начала, ещё до того как тайлы станут видны
    if (finalRadius > radius && (warm || zoomT > PREFETCH_FROM)) prefetchTiles(la, lo, finalRadius)

    val t = ((zoomT - SHOW_FROM) / (FULL_AT - SHOW_FROM)).coerceIn(0f, 1f)
    val alpha = t * t * t * (t * (t * 6f - 15f) + 10f) * MAX_ALPHA // smootherstep: нулевая скорость и в начале, и в конце
    if (alpha < 0.01f || radius < 1f) return

    // уровень под разрешение экрана: один пиксель тайла ≈ один пиксель глобуса в центре кадра
    var z = tileLevel(radius, la)
    var total = visibleTiles(z, la, lo, center, radius, headingDeg)
    while (total > MAX_VISIBLE && z > 3) {
        z--
        total = visibleTiles(z, la, lo, center, radius, headingDeg)
    }
    if (total > MAX_VISIBLE) return

    val o = OverlayDraw
    val n = 1 shl z

    // сетка выборки: битмап из кэша либо null, недостающие тайлы отдельным списком
    var missCount = 0
    var idx = 0
    for (tx in o.rx0..o.rx1) for (ty in o.ry0..o.ry1) {
        val b = TileStore.get(TileStore.key(z, Math.floorMod(tx, n), ty))
        o.bmps[idx++] = b
        if (b == null) {
            o.missX[missCount] = tx
            o.missY[missCount] = ty
            missCount++
        }
    }

    // при полном проявлении тайлы рисуются строго непрозрачно
    o.paint.alpha = if (alpha >= 0.999f) 255 else (alpha * 255f).toInt()

    val latR = la * RAD_D
    val ct = cos(latR)
    val st = sin(latR)
    val canvas = drawContext.canvas.nativeCanvas
    canvas.save()
    // экран = север-сверху, повёрнутый по часовой на -heading (android Canvas.rotate: плюс = по часовой)
    canvas.rotate(-headingDeg, center.x, center.y)
    // когда диск планеты целиком накрывает экран (уровень города), обрезка по кругу не нужна
    val reach = hypot(max(center.x, size.width - center.x), max(center.y, size.height - center.y))
    if (reach >= radius * 0.985f) {
        o.clip.reset()
        o.clip.addCircle(center.x, center.y, radius, Path.Direction.CW)
        canvas.clipPath(o.clip)
    }
    val drawn = paintTiles(z, n, lo, ct, st, center, radius, missCount)
    canvas.restore()

    // освобождаем ссылки на битмапы, чтобы вытесненные из кэша тайлы не висели в буфере кадра
    for (i in 0 until total) o.bmps[i] = null

    // сначала запрашиваем тайлы у центра кадра: сортировка вставками по расстоянию (до MAX_VISIBLE элементов)
    if (missCount > 0) {
        val cx = (lo + 180.0) / 360.0 * n
        val cy = (1.0 - asinh(tan(latR)) / PI) / 2.0 * n
        for (i in 0 until missCount) {
            o.missD[i] = hypot(o.missX[i] + 0.5 - cx, o.missY[i] + 0.5 - cy).toFloat()
        }
        for (i in 1 until missCount) {
            val d = o.missD[i]
            val mx = o.missX[i]
            val my = o.missY[i]
            var j = i - 1
            while (j >= 0 && o.missD[j] > d) {
                o.missD[j + 1] = o.missD[j]
                o.missX[j + 1] = o.missX[j]
                o.missY[j + 1] = o.missY[j]
                j--
            }
            o.missD[j + 1] = d
            o.missX[j + 1] = mx
            o.missY[j + 1] = my
        }
        for (i in 0 until missCount) {
            if (!TileStore.request(z, Math.floorMod(o.missX[i], n), o.missY[i])) break
        }
    }

    if (drawn) {
        val u = 1.dp.toPx()
        o.credit.color = android.graphics.Color.argb((alpha * 170f).toInt(), 255, 255, 255)
        o.credit.textSize = 9f * u
        canvas.drawText(CREDIT, 8f * u, size.height - 8f * u, o.credit)
    }
}

/**
 * Прежняя Float-версия для экрана GPS (север сверху, поведение не менять). Вызовы GpsSonarScreen.kt
 * остаются без изменений и попадают сюда, а не в Double-перегрузку.
 */
fun DrawScope.GpsSatelliteOverlay(
    lat: Float, lon: Float, zoomT: Float, center: Offset, radius: Float,
    finalRadius: Float = 0f,
    warm: Boolean = false
) {
    GpsSatelliteOverlay(lat.toDouble(), lon.toDouble(), zoomT, center, radius, 0f, finalRadius, warm)
}
