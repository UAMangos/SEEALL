package com.invisible.app.ui.screens

import android.content.Context
import android.graphics.Paint
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import com.invisible.app.compass.EarthGlobe
import kotlin.math.cos
import kotlin.math.sin

/** Контуры стран (assets/planet_borders.tsv, Natural Earth, версия UKR). Рисуется только выбранная страна. */
internal class PlanetBorders private constructor(private val list: List<Country>) {
    private class Country(val lat: Double, val lon: Double, val rings: List<FloatArray>, val geo: List<FloatArray>)

    private val out = FloatArray(5)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0xFFFFC857.toInt() }
    private var keyLat = Double.NaN
    private var keyLon = Double.NaN
    private var found: Country? = null

    private fun contains(g: FloatArray, lat: Double, lon: Double): Boolean {
        var c = false
        var j = g.size - 2
        var i = 0
        while (i < g.size) {
            if ((g[i] > lat) != (g[j] > lat) &&
                lon < (g[j + 1] - g[i + 1]) * (lat - g[i]) / (g[j] - g[i]) + g[i + 1]) c = !c
            j = i
            i += 2
        }
        return c
    }

    fun draw(ds: DrawScope, earth: EarthGlobe, cx: Float, cy: Float, u: Float, lat: Double, lon: Double) {
        if (lat != keyLat || lon != keyLon) {
            keyLat = lat
            keyLon = lon
            found = list.firstOrNull { c -> c.geo.any { contains(it, lat, lon) } }
                ?: list.minByOrNull { (it.lat - lat) * (it.lat - lat) + (it.lon - lon) * (it.lon - lon) }
        }
        val country = found ?: return
        val canvas = ds.drawContext.canvas.nativeCanvas
        paint.strokeWidth = 1.8f * u
        for (r in country.rings) {
            var px = 0f
            var py = 0f
            var visible = false
            var i = 0
            while (i < r.size) {
                earth.project(r[i], r[i + 1], r[i + 2], cx, cy, out)
                val front = out[2] > 0.02f
                if (front && visible) canvas.drawLine(px, py, out[0], out[1], paint)
                px = out[0]
                py = out[1]
                visible = front
                i += 3
            }
        }
    }

    private val thin = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x88FFC857.toInt() }

    /** Границы всех стран. */
    fun drawAll(ds: DrawScope, earth: EarthGlobe, cx: Float, cy: Float, u: Float) {
        val canvas = ds.drawContext.canvas.nativeCanvas
        thin.strokeWidth = 0.8f * u
        for (country in list) for (r in country.rings) {
            var px = 0f
            var py = 0f
            var visible = false
            var i = 0
            while (i < r.size) {
                earth.project(r[i], r[i + 1], r[i + 2], cx, cy, out)
                val front = out[2] > 0.02f
                if (front && visible) canvas.drawLine(px, py, out[0], out[1], thin)
                px = out[0]
                py = out[1]
                visible = front
                i += 3
            }
        }
    }

    companion object {
        fun load(context: Context): PlanetBorders? = runCatching {
            val list = context.assets.open("planet_borders.tsv").bufferedReader().useLines { lines ->
                lines.map { line ->
                    val p = line.split('\t')
                    val geo = p[2].split(';').map { ring ->
                        ring.split(' ', ',').map { it.toFloat() }.toFloatArray()
                    }
                    val rings = geo.map { g ->
                        val v = FloatArray(g.size / 2 * 3)
                        for (k in 0 until g.size / 2) {
                            val la = Math.toRadians(g[k * 2].toDouble())
                            val lo = Math.toRadians(g[k * 2 + 1].toDouble())
                            v[k * 3] = (cos(la) * cos(lo)).toFloat()
                            v[k * 3 + 1] = (cos(la) * sin(lo)).toFloat()
                            v[k * 3 + 2] = sin(la).toFloat()
                        }
                        v
                    }
                    Country(p[0].toDouble(), p[1].toDouble(), rings, geo)
                }.toList()
            }
            PlanetBorders(list)
        }.getOrNull()
    }
}
