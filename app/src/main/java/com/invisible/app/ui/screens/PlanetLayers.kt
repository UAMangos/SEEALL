package com.invisible.app.ui.screens

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.invisible.app.compass.EarthGlobe
import com.invisible.app.ui.theme.BodyStyle
import com.invisible.app.ui.theme.NeonCyan
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** Объект слоя. Метка стоит в одной характерной точке, контуры не рисуются. */
internal class GeoItem(val name: String, val lat: Double, val lon: Double, val fact: String, val zoom: Float = 2.2f, val isCountry: Boolean = false) {
    val ex = (cos(lat * PI / 180) * cos(lon * PI / 180)).toFloat()
    val ey = (cos(lat * PI / 180) * sin(lon * PI / 180)).toFloat()
    val ez = sin(lat * PI / 180).toFloat()
}

internal class GeoLayer(val title: String, val color: Long, val items: List<GeoItem>)

private fun g(name: String, lat: Double, lon: Double, fact: String, zoom: Float = 2.2f) = GeoItem(name, lat, lon, fact, zoom)

/** Номер слоя в настройках = индекс + 1; 0 = слои выключены. Цифры округлённые. */
internal val GEO_LAYERS = listOf(
    GeoLayer("океаны", 0xFF6FD8FF, listOf(
        g("Тихий океан", 0.0, -160.0, "площадь около 165 млн км², самый большой", 1.0f),
        g("Атлантический океан", 14.0, -38.0, "площадь около 106 млн км²", 1.0f),
        g("Индийский океан", -22.0, 80.0, "площадь около 70 млн км²", 1.0f),
        g("Южный океан", -66.0, 20.0, "площадь около 20 млн км², вокруг Антарктиды", 1.0f),
        g("Северный Ледовитый океан", 83.0, 0.0, "площадь около 14 млн км², самый маленький", 1.2f)
    )),
    GeoLayer("моря", 0xFF7CFFE0, listOf(
        g("Филиппинское море", 18.0, 133.0, "около 5,7 млн км²", 1.8f),
        g("Коралловое море", -17.0, 155.0, "здесь Большой Барьерный риф", 1.8f),
        g("Аравийское море", 15.0, 64.0, "около 3,8 млн км²", 1.8f),
        g("Саргассово море", 28.0, -60.0, "единственное море без берегов", 1.8f),
        g("Южно-Китайское море", 13.0, 114.0, "около 3,5 млн км²"),
        g("Карибское море", 15.0, -75.0, "около 2,7 млн км²"),
        g("Средиземное море", 35.0, 18.0, "около 2,5 млн км²"),
        g("Берингово море", 58.0, -178.0, "около 2,3 млн км²"),
        g("Тасманово море", -38.0, 160.0, "между Австралией и Новой Зеландией"),
        g("Охотское море", 54.0, 149.0, "около 1,6 млн км²"),
        g("Баренцево море", 74.0, 40.0, "около 1,4 млн км²"),
        g("Норвежское море", 68.0, 2.0, "тёплое благодаря Гольфстриму"),
        g("Японское море", 40.0, 135.0, "около 1 млн км²", 2.8f),
        g("Красное море", 21.0, 38.0, "одно из самых солёных", 2.8f),
        g("Чёрное море", 43.3, 34.3, "около 420 тыс. км², глубина до 2 200 м", 3.4f),
        g("Балтийское море", 58.0, 20.0, "очень слабосолёное", 3.0f),
        g("Северное море", 56.0, 3.0, "около 570 тыс. км²", 3.0f),
        g("Азовское море", 46.0, 36.8, "самое мелкое в мире, до 14 м", 4.5f)
    ))
)

/** Метки и названия слоя; занятые места пропускаются, при приближении появляются остальные. */
internal class GeoPainter {
    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = android.graphics.Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val out = FloatArray(5)
    private val rects = FloatArray(4 * 64)

    fun draw(ds: DrawScope, earth: EarthGlobe, cx: Float, cy: Float, u: Float, layer: GeoLayer) {
        paint.textSize = 11f * u
        var n = 0
        for (item in layer.items) {
            earth.project(item.ex, item.ey, item.ez, cx, cy, out)
            if (out[2] < 0.2f) continue
            val x = out[0]
            val y = out[1]
            ds.drawCircle(Color(layer.color).copy(alpha = 0.3f), 7f * u, Offset(x, y))
            ds.drawCircle(Color(layer.color), 3f * u, Offset(x, y))
            val half = paint.measureText(item.name) / 2f
            val top = y - 20f * u
            var busy = false
            for (i in 0 until n) {
                if (x - half < rects[i * 4 + 2] && x + half > rects[i * 4] && top < rects[i * 4 + 3] && y - 6f * u > rects[i * 4 + 1]) busy = true
            }
            if (busy || n >= 64) continue
            rects[n * 4] = x - half
            rects[n * 4 + 1] = top
            rects[n * 4 + 2] = x + half
            rects[n * 4 + 3] = y - 6f * u
            n++
            paint.color = layer.color.toInt()
            paint.setShadowLayer(4f * u, 0f, 0f, 0xFF000000.toInt())
            ds.drawContext.canvas.nativeCanvas.drawText(item.name, x, y - 9f * u, paint)
        }
    }

    /** Объект под пальцем или null. */
    fun itemAt(earth: EarthGlobe, cx: Float, cy: Float, u: Float, pos: Offset, layer: GeoLayer): GeoItem? {
        var best: GeoItem? = null
        var bestD = 28f * u
        for (item in layer.items) {
            earth.project(item.ex, item.ey, item.ez, cx, cy, out)
            if (out[2] < 0.2f) continue
            val d = hypot(out[0] - pos.x, out[1] - pos.y)
            if (d < bestD) {
                bestD = d
                best = item
            }
        }
        return best
    }
}

/** Список слоя: после выбора сворачивается в маленькую кнопку, чтобы не закрывать глобус. */
@Composable
internal fun GeoListPanel(layer: GeoLayer, picked: String?, modifier: Modifier, onPick: (GeoItem) -> Unit, onClose: () -> Unit) {
    var open by remember(layer.title) { mutableStateOf(picked == null) }
    LaunchedEffect(picked) { if (picked != null) open = false }
    val shape = RoundedCornerShape(16.dp)
    val color = Color(layer.color)
    val frame = modifier.clip(shape).background(Color(0xCC0A1122)).border(1.dp, color.copy(alpha = 0.6f), shape)
    val head = BodyStyle.copy(color = color, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    val cross = BodyStyle.copy(color = Color.White.copy(alpha = 0.7f), fontSize = 16.sp)
    if (!open) {
        Row(frame, verticalAlignment = Alignment.CenterVertically) {
            Text("☰", style = head, modifier = Modifier.clickable { open = true }.padding(12.dp))
            Text("✕", style = cross, modifier = Modifier.clickable(onClick = onClose).padding(12.dp))
        }
        return
    }
    Column(frame.width(150.dp).padding(vertical = 4.dp)) {
        Row(Modifier.padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(layer.title, style = head, modifier = Modifier.weight(1f))
            Text("—", style = cross, modifier = Modifier.clickable { open = false }.padding(8.dp))
            Text("✕", style = cross, modifier = Modifier.clickable(onClick = onClose).padding(8.dp))
        }
        Column(Modifier.heightIn(max = 190.dp).verticalScroll(rememberScrollState())) {
            layer.items.forEach { item ->
                Text(
                    item.name,
                    style = BodyStyle.copy(color = if (item.name == picked) NeonCyan else Color.White.copy(alpha = 0.85f), fontSize = 12.sp),
                    modifier = Modifier.fillMaxWidth().clickable { open = false; onPick(item) }.padding(horizontal = 10.dp, vertical = 7.dp)
                )
            }
        }
    }
}

/** Город не дальше ~40 км от точки касания (из встроенного списка) или null. */
internal class CityPoint(val name: String, val country: String, val lat: Double, val lon: Double)

internal fun loadCityPoints(context: Context): List<CityPoint> = runCatching {
    context.assets.open("planet_places.tsv").bufferedReader().useLines { lines ->
        lines.mapNotNull { line ->
            val f = line.split('\t')
            if (f.size < 5 || f[0] != "P") return@mapNotNull null
            val lat = f[3].toDoubleOrNull() ?: return@mapNotNull null
            val lon = f[4].toDoubleOrNull() ?: return@mapNotNull null
            CityPoint(f[1], f[2], lat, lon)
        }.toList()
    }
}.getOrDefault(emptyList())

internal fun nearestCity(cities: List<CityPoint>, lat: Double, lon: Double): CityPoint? {
    val k = cos(lat * PI / 180)
    fun dist(c: CityPoint): Double {
        var dl = c.lon - lon
        if (dl > 180) dl -= 360
        if (dl < -180) dl += 360
        return hypot(c.lat - lat, dl * k)
    }
    return cities.minByOrNull { dist(it) }?.takeIf { dist(it) < 0.36 }
}
