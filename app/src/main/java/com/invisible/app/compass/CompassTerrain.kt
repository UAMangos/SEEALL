package com.invisible.app.compass

import android.content.Context
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.tan

/** Шагов по азимуту в профиле горизонта (0.5°) и число полос дальности. */
const val HZ_AZ_STEPS = 720
const val HZ_BANDS = 3

/**
 * Настоящий профиль горизонта. Для каждой полосы дальности и каждого азимута (0.5°, от севера по часовой)
 * хранится максимальный угол места рельефа, радианы. Полосы: 0 — далёкая (25–150 км), 1 — средняя (5–25 км),
 * 2 — ближняя (до 5 км). Раскладка: angles[полоса * HZ_AZ_STEPS + азимут].
 */
class HorizonProfile(
    val angles: FloatArray,
    val groundElevM: Float,
    val maxAngleRad: Float
)

/**
 * Рельеф по открытым данным высот Terrain Tiles (Mapzen, формат Terrarium, AWS S3).
 * Тайлы скачиваются один раз и лежат в cacheDir; без сети работают уже скачанные.
 * Кривизна Земли и рефракция учтены. Здания и деревья в данных отсутствуют.
 */
object CompassTerrain {

    private const val TILE_URL = "https://s3.amazonaws.com/elevation-tiles-prod/terrarium"
    private const val Z_NEAR = 10
    private const val Z_FAR = 8
    private const val GRID_N = 3
    private const val EYE_M = 1.7f
    private const val EARTH_R_EFF = 6_371_000.0 / (1.0 - 0.13)
    private const val MIN_ANGLE = -0.30f
    private const val D_START = 150.0
    private const val D_END = 150_000.0
    private const val D_STEP = 1.03
    private const val BAND_NEAR_M = 5_000.0
    private const val BAND_MID_M = 25_000.0

    /** Сетка 3×3 тайлов одного масштаба вокруг наблюдателя. */
    private class Grid(val z: Int, val tx0: Int, val ty0: Int) {
        val tiles = arrayOfNulls<FloatArray>(GRID_N * GRID_N)
        private val scale = 256.0 * (1 shl z)

        private fun gx(lon: Double): Double = (lon + 180.0) / 360.0 * scale

        private fun gy(lat: Double): Double {
            val r = Math.toRadians(lat)
            return (1.0 - ln(tan(r) + 1.0 / cos(r)) / PI) / 2.0 * scale
        }

        private fun px(ix: Int, iy: Int): Float {
            val tx = Math.floorDiv(ix, 256) - tx0
            val ty = Math.floorDiv(iy, 256) - ty0
            if (tx < 0 || tx >= GRID_N || ty < 0 || ty >= GRID_N) return Float.NaN
            val t = tiles[ty * GRID_N + tx] ?: return Float.NaN
            return t[Math.floorMod(iy, 256) * 256 + Math.floorMod(ix, 256)]
        }

        /** Высота в метрах с билинейной интерполяцией; NaN, если точка вне скачанных тайлов. */
        fun height(lat: Double, lon: Double): Float {
            val x = gx(lon) - 0.5
            val y = gy(lat) - 0.5
            val x0 = floor(x).toInt()
            val y0 = floor(y).toInt()
            val fx = (x - x0).toFloat()
            val fy = (y - y0).toFloat()
            val h00 = px(x0, y0)
            val h10 = px(x0 + 1, y0)
            val h01 = px(x0, y0 + 1)
            val h11 = px(x0 + 1, y0 + 1)
            if (h00.isNaN() || h10.isNaN() || h01.isNaN() || h11.isNaN()) return Float.NaN
            val a = h00 + (h10 - h00) * fx
            val b = h01 + (h11 - h01) * fx
            return a + (b - a) * fy
        }
    }

    /**
     * Скачивает тайлы вокруг точки и считает профиль горизонта. null — нет данных (нет сети и нет кэша).
     * Вызывать из корутины; тяжёлые части сами уходят в Dispatchers.IO / Default.
     */
    suspend fun loadHorizon(context: Context, lat: Double, lon: Double): HorizonProfile? {
        val clat = lat.coerceIn(-80.0, 80.0)
        val app = context.applicationContext
        val near = buildGrid(app, Z_NEAR, clat, lon) ?: return null
        val far = buildGrid(app, Z_FAR, clat, lon)
        return withContext(Dispatchers.Default) { compute(near, far, clat, lon) }
    }

    private suspend fun buildGrid(ctx: Context, z: Int, lat: Double, lon: Double): Grid? {
        val n = (1 shl z).toDouble()
        val latR = Math.toRadians(lat)
        val mx = (lon + 180.0) / 360.0 * n
        val my = (1.0 - ln(tan(latR) + 1.0 / cos(latR)) / PI) / 2.0 * n
        val half = GRID_N / 2
        val grid = Grid(z, floor(mx).toInt() - half, floor(my).toInt() - half)
        coroutineScope {
            (0 until GRID_N * GRID_N).map { i ->
                async(Dispatchers.IO) {
                    grid.tiles[i] = fetchTile(ctx, z, grid.tx0 + i % GRID_N, grid.ty0 + i / GRID_N)
                }
            }.awaitAll()
        }
        return if (grid.tiles[GRID_N * GRID_N / 2] != null) grid else null
    }

    private fun fetchTile(ctx: Context, z: Int, x: Int, y: Int): FloatArray? {
        val n = 1 shl z
        if (y < 0 || y >= n) return null
        val xx = Math.floorMod(x, n)
        val dir = File(ctx.cacheDir, "compass_terrain")
        dir.mkdirs()
        val file = File(dir, "${z}_${xx}_$y.png")
        var bytes: ByteArray? = if (file.exists() && file.length() > 0L) {
            try {
                file.readBytes()
            } catch (_: Exception) {
                null
            }
        } else null
        if (bytes == null) {
            bytes = download("$TILE_URL/$z/$xx/$y.png") ?: return null
            try {
                file.writeBytes(bytes)
            } catch (_: Exception) {
                // кэш недоступен: работаем без него
            }
        }
        return decode(bytes)
    }

    private fun download(url: String): ByteArray? {
        return try {
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 8000
            c.readTimeout = 12000
            c.requestMethod = "GET"
            try {
                if (c.responseCode != 200) null else c.inputStream.use { it.readBytes() }
            } finally {
                c.disconnect()
            }
        } catch (_: Exception) {
            null
        }
    }

    /** Terrarium: высота в метрах = R·256 + G + B/256 − 32768. */
    private fun decode(bytes: ByteArray): FloatArray? {
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        try {
            if (bmp.width != 256 || bmp.height != 256) return null
            val px = IntArray(256 * 256)
            bmp.getPixels(px, 0, 256, 0, 0, 256, 256)
            val out = FloatArray(256 * 256)
            for (i in px.indices) {
                val c = px[i]
                val r = (c shr 16) and 255
                val g = (c shr 8) and 255
                val b = c and 255
                out[i] = r * 256f + g + b / 256f - 32768f
            }
            return out
        } finally {
            bmp.recycle()
        }
    }

    private fun compute(near: Grid, far: Grid?, lat: Double, lon: Double): HorizonProfile? {
        val ground = near.height(lat, lon)
        if (ground.isNaN()) return null
        val h0 = ground + EYE_M
        val mLat = 111_320.0
        val mLon = 111_320.0 * cos(Math.toRadians(lat))

        val angles = FloatArray(HZ_BANDS * HZ_AZ_STEPS) { MIN_ANGLE }
        var maxA = MIN_ANGLE
        for (a in 0 until HZ_AZ_STEPS) {
            val bearing = a * (2.0 * PI / HZ_AZ_STEPS)
            val east = sin(bearing)
            val north = cos(bearing)
            var d = D_START
            while (d <= D_END) {
                val la = lat + north * d / mLat
                val lo = lon + east * d / mLon
                var h = near.height(la, lo)
                if (h.isNaN() && far != null) h = far.height(la, lo)
                if (!h.isNaN()) {
                    val ang = atan2(h - h0 - d * d / (2.0 * EARTH_R_EFF), d).toFloat()
                    val band = if (d < BAND_NEAR_M) 2 else if (d < BAND_MID_M) 1 else 0
                    val idx = band * HZ_AZ_STEPS + a
                    if (ang > angles[idx]) angles[idx] = ang
                    if (ang > maxA) maxA = ang
                }
                d *= D_STEP
            }
        }
        return HorizonProfile(angles, ground, maxA)
    }
}
