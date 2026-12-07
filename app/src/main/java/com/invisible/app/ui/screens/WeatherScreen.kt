package com.invisible.app.ui.screens

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.location.Address
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.CancellationSignal
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.drawBehind
import com.invisible.app.ui.components.frameSeconds
import androidx.compose.ui.unit.Density
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.State
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.Typeface
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.invisible.app.audio.AudioEngine
import com.invisible.app.data.system.SceneKind
import com.invisible.app.data.system.WeatherData
import com.invisible.app.data.system.WeatherJokes
import com.invisible.app.data.system.WeatherReport
import com.invisible.app.data.system.WeatherTools
import com.invisible.app.ui.components.HintText
import com.invisible.app.ui.components.NeonCard
import com.invisible.app.ui.components.PermissionGate
import com.invisible.app.ui.components.ScreenScaffold
import com.invisible.app.ui.components.SectionTitle
import com.invisible.app.ui.theme.NeonAmber
import com.invisible.app.ui.theme.neonColor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sin

private const val REFRESH_MS = 10 * 60 * 1000L
private const val RETRY_MS = 20 * 1000L

/** Общий множитель всех шрифтов экрана погоды (рукописный шрифт плохо читался мелким). */
private const val WX_FONT_SCALE = 1.36f

/**
 * Шрифт всего экрана погоды: Cormorant Garamond, файл res/font/weather_font.ttf
 * (имя строчными буквами, без пробелов). Пока файла нет, берётся системный шрифт с засечками.
 * У Cormorant цифры по умолчанию «старого стиля» (прыгают вверх-вниз), поэтому везде включены
 * ровные цифры (lnum).
 */
private var ScriptFont: FontFamily = FontFamily.Serif
private val DisplayFont: FontFamily get() = ScriptFont
private val LabelFont: FontFamily get() = ScriptFont
private val CondFont: FontFamily get() = ScriptFont
private val SerifFont: FontFamily get() = ScriptFont
private val ClearFont: FontFamily get() = ScriptFont

@Composable
private fun rememberScriptFont(): FontFamily {
    val ctx = LocalContext.current
    return remember {
        val id = ctx.resources.getIdentifier("weather_font", "font", ctx.packageName)
        if (id != 0) FontFamily(Font(id)) else FontFamily.Serif
    }
}

private sealed class WState {
    object Loading : WState()
    class Error(val message: String) : WState()
    class Ready(val report: WeatherReport) : WState()
}

@Composable
fun WeatherScreen(onBack: () -> Unit) {
    ScriptFont = rememberScriptFont()
    // музыка главного экрана на время погоды отключена, дальше играет только погодный звук
    DisposableEffect(Unit) {
        AudioEngine.enterWeatherMode()
        onDispose { AudioEngine.leaveWeatherMode() }
    }
    // заголовок внутри экрана убран: название «Погода» остаётся только на плитке главного экрана
    ScreenScaffold(title = "", onBack = onBack, accent = NeonAmber, sidePadding = 8.dp) {
        PermissionGate(
            permissions = listOf(Manifest.permission.ACCESS_COARSE_LOCATION),
            rationale = "Чтобы показать погоду там, где вы находитесь, нужен доступ к геолокации. " +
                "Координаты уходят только в сервис погоды.",
            accent = NeonAmber
        ) {
            WeatherContent()
        }
    }
}

private fun tempText(v: Double): String {
    val r = Math.round(v).toInt()
    return if (r < 0) "-${-r}°" else "$r°"
}

// =====================================================================================
//  Определение места: Geocoder (ru) -> BigDataCloud -> Nominatim
// =====================================================================================

private data class PlaceUi(
    val countryCode: String,
    val country: String,
    val city: String,
    val district: String
) {
    /** Есть всё, что нужно для экрана: код страны (флаг), страна и город. */
    fun isComplete(): Boolean = countryCode.length == 2 && country.isNotBlank() && city.isNotBlank()

    fun isUsable(): Boolean = countryCode.isNotBlank() || country.isNotBlank() || city.isNotBlank()

    /** Пустые поля берём из [other]. */
    fun filledFrom(other: PlaceUi?): PlaceUi = if (other == null) this else PlaceUi(
        countryCode = countryCode.ifBlank { other.countryCode },
        country = country.ifBlank { other.country },
        city = city.ifBlank { other.city },
        district = district.ifBlank { other.district }
    )
}

private val RU: Locale = Locale.forLanguageTag("ru")

private fun flagOf(code: String): String {
    val c = code.trim().uppercase()
    if (c.length != 2 || c.any { it !in 'A'..'Z' }) return "\uD83C\uDF0D"
    val base = 0x1F1E6
    return String(Character.toChars(base + (c[0] - 'A'))) + String(Character.toChars(base + (c[1] - 'A')))
}

private fun hasInternet(context: Context): Boolean = try {
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    val caps = cm.getNetworkCapabilities(cm.activeNetwork)
    caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
} catch (_: Exception) {
    true // не смогли проверить (например, нет разрешения): не блокируем попытку
}

private fun addressToPlace(a: Address): PlaceUi {
    val city = a.locality ?: a.subAdminArea ?: a.adminArea ?: ""
    val district = a.subLocality ?: a.subAdminArea?.takeIf { it != city } ?: ""
    return PlaceUi(
        countryCode = a.countryCode.orEmpty().uppercase(),
        country = a.countryName.orEmpty(),
        city = city,
        district = district
    )
}

/** Шаг 1: системный Geocoder на русском. */
private suspend fun geocoderLookup(context: Context, lat: Double, lon: Double): PlaceUi? {
    if (!Geocoder.isPresent()) return null
    val geocoder = Geocoder(context, RU)
    val list: List<Address>? = try {
        if (Build.VERSION.SDK_INT >= 33) {
            withTimeoutOrNull(8000L) {
                suspendCancellableCoroutine<List<Address>?> { cont ->
                    geocoder.getFromLocation(lat, lon, 1, object : Geocoder.GeocodeListener {
                        override fun onGeocode(addresses: MutableList<Address>) {
                            if (cont.isActive) cont.resume(addresses)
                        }

                        override fun onError(errorMessage: String?) {
                            if (cont.isActive) cont.resume(null)
                        }
                    })
                }
            }
        } else {
            withContext(Dispatchers.IO) {
                @Suppress("DEPRECATION")
                geocoder.getFromLocation(lat, lon, 1)
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
    val a = list?.firstOrNull() ?: return null
    return addressToPlace(a).takeIf { it.isUsable() }
}

private suspend fun httpGet(url: String): String? = withContext(Dispatchers.IO) {
    var conn: HttpURLConnection? = null
    try {
        conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 7000
            readTimeout = 7000
            requestMethod = "GET"
            setRequestProperty("User-Agent", "InvisibleApp/1.0 (Android)")
            setRequestProperty("Accept", "application/json")
        }
        if (conn.responseCode == 200) conn.inputStream.bufferedReader().use { it.readText() } else null
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    } finally {
        conn?.disconnect()
    }
}

private fun JSONObject.firstOf(vararg keys: String): String =
    keys.map { k -> optString(k, "").takeIf { it != "null" }.orEmpty() }.firstOrNull { it.isNotBlank() }.orEmpty()

/** Шаг 2а: BigDataCloud reverse-geocode-client (бесплатно, без ключа). */
private suspend fun bigDataCloudLookup(lat: Double, lon: Double): PlaceUi? {
    val url = "https://api.bigdatacloud.net/data/reverse-geocode-client" +
        "?latitude=${String.format(Locale.US, "%.5f", lat)}" +
        "&longitude=${String.format(Locale.US, "%.5f", lon)}&localityLanguage=ru"
    val body = httpGet(url) ?: return null
    return try {
        val o = JSONObject(body)
        val country = o.optString("countryName").replace(Regex("\\s*\\(the\\)$"), "").trim()
        val city = o.firstOf("city", "locality", "principalSubdivision")
        var district = o.optString("locality").takeIf { it != "null" }.orEmpty()
        if (district.isBlank() || district == city) {
            // самый «мелкий» административный уровень, не совпадающий с городом и страной
            val admin = o.optJSONObject("localityInfo")?.optJSONArray("administrative")
            var bestLevel = -1
            var bestName = ""
            if (admin != null) {
                for (i in 0 until admin.length()) {
                    val e = admin.optJSONObject(i) ?: continue
                    val name = e.optString("name")
                    val level = e.optInt("adminLevel", -1)
                    if (name.isNotBlank() && name != city && name != country && level > bestLevel) {
                        bestLevel = level
                        bestName = name
                    }
                }
            }
            district = if (bestLevel >= 8) bestName else ""
        }
        PlaceUi(o.optString("countryCode").uppercase(), country, city, district).takeIf { it.isUsable() }
    } catch (_: Exception) {
        null
    }
}

/** Шаг 2б: Nominatim (OpenStreetMap). */
private suspend fun nominatimLookup(lat: Double, lon: Double): PlaceUi? {
    val url = "https://nominatim.openstreetmap.org/reverse?format=jsonv2" +
        "&lat=${String.format(Locale.US, "%.5f", lat)}&lon=${String.format(Locale.US, "%.5f", lon)}" +
        "&zoom=14&addressdetails=1&accept-language=ru"
    val body = httpGet(url) ?: return null
    return try {
        val a = JSONObject(body).optJSONObject("address") ?: return null
        PlaceUi(
            countryCode = a.optString("country_code").uppercase(),
            country = a.optString("country"),
            city = a.firstOf("city", "town", "village", "municipality", "county"),
            district = a.firstOf("city_district", "suburb", "district", "borough", "quarter", "neighbourhood")
        ).takeIf { it.isUsable() }
    } catch (_: Exception) {
        null
    }
}

/**
 * Связный механизм: Geocoder (если есть интернет) -> если пусто/ошибка/неполно, то
 * BigDataCloud -> если всё ещё неполно, то Nominatim. Недостающие поля добираются из следующего источника.
 */
private suspend fun resolvePlace(context: Context, lat: Double, lon: Double): PlaceUi? {
    if (!hasInternet(context)) return null
    // шаг 1: системный Geocoder (ru); пустой результат или ошибка -> шаг 2
    var result: PlaceUi? = try {
        geocoderLookup(context, lat, lon)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
    // шаг 2а: BigDataCloud, если не хватает страны/кода/города или района
    if (result == null || !result.isComplete() || result.district.isBlank()) {
        val bdc = bigDataCloudLookup(lat, lon)
        result = result?.filledFrom(bdc) ?: bdc
    }
    // шаг 2б: Nominatim, если всё ещё нет страны/кода/города
    if (result == null || !result.isComplete()) {
        val osm = nominatimLookup(lat, lon)
        result = result?.filledFrom(osm) ?: osm
    }
    // код страны для флага можно восстановить по названию страны
    val r = result ?: return null
    val fixed = if (r.countryCode.length != 2 && r.country.isNotBlank()) {
        val code = Locale.getISOCountries().firstOrNull { iso ->
            Locale("", iso).getDisplayCountry(RU).equals(r.country, ignoreCase = true)
        }
        if (code != null) r.copy(countryCode = code) else r
    } else r
    return fixed.takeIf { it.isUsable() }
}

// =====================================================================================
//  Экран
// =====================================================================================

@Composable
private fun WeatherContent() {
    val context = LocalContext.current
    var state by remember { mutableStateOf<WState>(WState.Loading) }
    var place by remember { mutableStateOf<PlaceUi?>(null) }
    var joke by remember { mutableStateOf("") }

    // точное разрешение запрашиваем отдельно: при одном «приблизительном» погода брала грубую (часто чужую) позицию.
    // Пока окно разрешения открыто, загрузка ждёт, потом идёт уже с лучшим доступом.
    var fineSettled by remember {
        mutableStateOf(
            androidx.core.content.ContextCompat.checkSelfPermission(
                context, Manifest.permission.ACCESS_FINE_LOCATION
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        )
    }
    val fineLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { fineSettled = true }
    LaunchedEffect(Unit) {
        if (!fineSettled) fineLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
    }

    val cycle = rememberInfiniteTransition(label = "weatherCycle")
    val phase = cycle.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(9000, easing = LinearEasing), RepeatMode.Restart),
        label = "weatherPhase"
    )

    // автообновление: сразу при открытии экрана, затем каждые 10 минут.
    // Если не вышло, тихо пробуем снова через 20 секунд (прежние данные остаются на экране).
    LaunchedEffect(fineSettled) {
        if (!fineSettled) return@LaunchedEffect
        while (true) {
            val hadData = state is WState.Ready
            if (!hadData) state = WState.Loading
            try {
                val r = WeatherTools.load(context)
                joke = WeatherJokes.pick(
                    context,
                    r.weather.tempC,
                    WeatherTools.sceneOf(r.weather.code),
                    r.weather.windKmh,
                    joke
                )
                val fallback = r.place?.let { PlaceUi(it.countryCode, it.country, it.city, it.district) }
                place = fallback ?: place
                state = WState.Ready(r)

                // уточняем место отдельно, чтобы погода появлялась без задержки
                val resolved = try {
                    // то же место, для которого получена погода (GPS-навигация в приоритете)
                    resolvePlace(context, r.lat, r.lon)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                if (resolved != null) {
                    // то, чего не вернули API, добираем из данных WeatherTools
                    place = resolved.filledFrom(fallback)
                } else if (place == null) {
                    place = fallback
                }
                delay(REFRESH_MS)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!hadData) state = WState.Error(e.message ?: "Не удалось получить погоду.")
                delay(RETRY_MS)
            }
        }
    }

    when (val s = state) {
        is WState.Loading -> {
            NeonCard(NeonAmber) {
                SectionTitle("Определяю местоположение…", NeonAmber)
                HintText("Ищу, где вы находитесь, и спрашиваю у неба, что там сегодня.")
            }
        }

        is WState.Error -> {
            NeonCard(NeonAmber) {
                SectionTitle("Не получилось", NeonAmber)
                HintText(s.message)
                HintText("Попробую снова автоматически через несколько секунд.")
            }
        }

        is WState.Ready -> {
            val report = s.report
            val w = report.weather
            val kind = WeatherTools.sceneOf(w.code)

            // фоновый звук погоды; при выходе с экрана плавно гаснет
            WeatherSound(kind, w.tempC, w.windKmh)

            // окно «совет синоптика» и круглая кнопка стоят в самом низу экрана
            val density = LocalDensity.current
            val screenH = LocalConfiguration.current.screenHeightDp.dp
            val barsDp = with(density) {
                (WindowInsets.statusBars.getTop(this) + WindowInsets.navigationBars.getBottom(this)).toDp()
            }
            val minH = (screenH - barsDp - 100.dp).coerceAtLeast(480.dp)

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = minH),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    WeatherHero(w = w, kind = kind)

                    // дата и время: отдельный прозрачный виджет под погодой
                    DateTimeWidget()

                    // локация без рамки: флаг, страна, город, район (порядок: страна, город, район)
                    val p = place
                    if (p != null && p.isUsable()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 32.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = flagOf(p.countryCode),
                                style = TextStyle(
                                    fontSize = 44.sp,
                                    shadow = Shadow(Color.Black.copy(alpha = 0.45f), Offset(0f, 4f), 10f)
                                )
                            )
                            Spacer(Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                if (p.country.isNotBlank()) {
                                    FitText(
                                        text = p.country,
                                        style = clearStyle(20, FontWeight.Normal, Color.White.copy(alpha = 0.92f), SerifFont),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                                if (p.city.isNotBlank()) {
                                    FitText(
                                        text = p.city,
                                        style = clearStyle(22, FontWeight.Medium, Color.White, LabelFont),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                                if (p.district.isNotBlank()) {
                                    FitText(
                                        text = p.district,
                                        style = clearStyle(18, FontWeight.Normal, Color.White.copy(alpha = 0.80f), CondFont),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }
                    }
                }

                // окно совета на всю ширину; маленькая кнопка стоит в шапке окна, справа
                AdviceFrame(
                    text = joke,
                    phase = phase,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 16.dp, bottom = 4.dp)
                ) {
                    RoundTipButton(text = "нажми") {
                        AudioEngine.playJokeButton()
                        joke = WeatherJokes.pick(context, w.tempC, kind, w.windKmh, joke)
                    }
                }
            }
        }
    }
}

private fun clearStyle(
    size: Int,
    weight: FontWeight,
    color: Color,
    font: FontFamily = ClearFont
) = TextStyle(
    fontFamily = font,
    color = color,
    fontSize = (size * WX_FONT_SCALE).sp,
    fontWeight = FontWeight.Normal,
    letterSpacing = 0.3.sp,
    lineHeight = (size * WX_FONT_SCALE * 1.22f).sp,
    fontFeatureSettings = "lnum",
    shadow = Shadow(Color.Black.copy(alpha = 0.85f), Offset(0f, 2f), 8f)
)

/**
 * Однострочный текст с автоуменьшением: если строка не помещается (длинный район, крупный системный
 * шрифт), размер плавно уменьшается до [minScale]; если и так не влезает, ставится многоточие.
 */
@Composable
private fun FitText(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    minScale: Float = 0.62f
) {
    var scale by remember(text, style.fontSize) { mutableFloatStateOf(1f) }
    Text(
        text = text,
        style = style.copy(
            fontSize = style.fontSize * scale,
            lineHeight = style.lineHeight * scale
        ),
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
        onTextLayout = { r ->
            if (r.hasVisualOverflow && scale > minScale) scale = (scale - 0.06f).coerceAtLeast(minScale)
        }
    )
}

/**
 * Строка ровно в одну линию с точным автоподбором размера: текст один раз измеряется базовым шрифтом
 * ([TextMeasurer], без рекомпозиций по шагам), и если он шире доступной ширины, шрифт уменьшается
 * ровно во столько раз, чтобы строка поместилась. maxLines = 1, softWrap = false, без переноса.
 */
@Composable
private fun AutoFitLine(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    minScale: Float = 0.35f
) {
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier) {
        val maxPx = constraints.maxWidth
        val scale = remember(text, style, maxPx) {
            if (maxPx <= 0 || maxPx == Constraints.Infinity) {
                1f
            } else {
                val natural = measurer.measure(
                    text = text,
                    style = style,
                    overflow = TextOverflow.Clip,
                    softWrap = false,
                    maxLines = 1,
                    constraints = Constraints()
                ).size.width
                if (natural <= maxPx || natural <= 0) 1f
                else (maxPx * 0.99f / natural).coerceIn(minScale, 1f)
            }
        }
        Text(
            text = text,
            style = style.copy(
                fontSize = style.fontSize * scale,
                lineHeight = style.lineHeight * scale
            ),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

/**
 * Капсула «нажми» в стиле кнопки «Назад»: тёмная внутренняя подложка, яркая жёлто-оранжевая объёмная рамка,
 * тёмно-оранжевая нижняя ступенька (толщина кнопки), тонкий блик сверху и чёткий светлый текст.
 * При нажатии верхняя грань пружинно уходит вниз на толщину ступеньки.
 */
@Composable
private fun RoundTipButton(
    text: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val depth = 4.dp
    val pressShift by animateDpAsState(
        targetValue = if (pressed) depth else 0.dp,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "tipPress"
    )
    val faceW = 80.dp
    val faceH = 38.dp + 6.dp   // +6.dp высоты по общему правилу для кнопок (ButtonExtraHeight)
    val capsule = RoundedCornerShape(percent = 50)
    Box(
        modifier = modifier
            .size(width = faceW, height = faceH + depth)
            .clickable(interactionSource = src, indication = null, onClick = onClick)
    ) {
        // нижняя ступенька (толщина кнопки): тёмно-оранжевая, с яркой кромкой снизу
        Box(
            Modifier
                .offset(y = depth)
                .size(width = faceW, height = faceH)
                .clip(capsule)
                .background(Brush.verticalGradient(listOf(Color(0xFFB85D00), Color(0xFF8A4300))))
        )
        // верхняя грань: тёмная подложка и яркая объёмная жёлто-оранжевая рамка
        Box(
            modifier = Modifier
                .offset(y = pressShift)
                .size(width = faceW, height = faceH)
                .clip(capsule)
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xFF4B3209), Color(0xFF2C1D07), Color(0xFF1B1204))
                    )
                )
                .border(
                    3.dp,
                    Brush.verticalGradient(listOf(Color(0xFFFFE066), Color(0xFFFFB02E), Color(0xFFFF8A1A))),
                    capsule
                )
                .drawBehind {
                    // тонкий светлый блик в верхней части (как на «Назад»)
                    drawRoundRect(
                        Brush.verticalGradient(
                            listOf(Color(0xFFFFF0C2).copy(alpha = 0.55f), Color.Transparent),
                            startY = 0f,
                            endY = size.height * 0.40f
                        ),
                        topLeft = Offset(size.width * 0.14f, size.height * 0.08f),
                        size = Size(size.width * 0.72f, size.height * 0.26f),
                        cornerRadius = CornerRadius(size.height * 0.13f)
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            Text(
                text,
                maxLines = 1,
                softWrap = false,
                style = clearStyle(12, FontWeight.Bold, Color(0xFFFFF4D6), LabelFont)
                    .copy(fontWeight = FontWeight.Bold, letterSpacing = 0.4.sp)
            )
        }
    }
}

/**
 * Окно «совет синоптика»: без рамки, только мягкая стеклянная подложка с градиентом цвета.
 * Слева цветная планка, сверху «значок» с пульсирующей точкой, огромная кавычка-водяной знак,
 * текст курсивом, снизу тонкая линия-акцент; кнопка стоит в шапке окна справа (не уезжает вниз при длинном тексте).
 */
@Composable
private fun AdviceFrame(
    text: String,
    phase: State<Float>,
    modifier: Modifier = Modifier,
    action: @Composable () -> Unit = {}
) {
    val shape = RoundedCornerShape(26.dp)
    // Цвета фона, планки, точки и линии читают фазу только при рисовании: рекомпозиции нет.
    // Цвет подписи меняется ступенями (24 на цикл), поэтому перекомпонуется лишь этот блок, а не весь экран.
    val labelColor by remember(phase) { derivedStateOf { neonColor((phase.value * 24f).toInt() / 24f) } }
    Box(
        modifier = modifier
            .clip(shape)
            .drawBehind {
                val p = phase.value
                val c1 = neonColor(p)
                val c2 = neonColor(p + 0.45f)
                drawRect(
                    Brush.linearGradient(
                        listOf(
                            c1.copy(alpha = 0.26f),
                            Color.Black.copy(alpha = 0.46f),
                            c2.copy(alpha = 0.24f)
                        )
                    )
                )
                // цветная планка слева
                drawRoundRect(
                    brush = Brush.verticalGradient(listOf(c1, c2)),
                    topLeft = Offset(0f, 18.dp.toPx()),
                    size = androidx.compose.ui.geometry.Size(4.dp.toPx(), size.height - 36.dp.toPx()),
                    cornerRadius = CornerRadius(2.dp.toPx())
                )
            }
    ) {
        // водяной знак: огромная кавычка
        Text(
            text = "\u201C",
            style = clearStyle(96, FontWeight.Bold, Color.White.copy(alpha = 0.10f), SerifFont),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(end = 14.dp, top = 0.dp)
        )
        Column(
            modifier = Modifier.padding(start = 22.dp, end = 14.dp, top = 14.dp, bottom = 8.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(9.dp)
                        .drawBehind {
                            val p = phase.value
                            val c1 = neonColor(p)
                            val pulse = 0.55f + 0.45f * sin(p * 2f * PI.toFloat() * 4f)
                            drawCircle(c1.copy(alpha = 0.35f * pulse), radius = size.minDimension * 1.3f)
                            drawCircle(c1.copy(alpha = pulse))
                        }
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "СОВЕТ СИНОПТИКА",
                    style = clearStyle(12, FontWeight.Bold, labelColor, LabelFont)
                )
                Spacer(Modifier.weight(1f))
                action()
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = text,
                style = clearStyle(15, FontWeight.Normal, Color.White, SerifFont)
                    .copy(lineHeight = 26.sp, letterSpacing = 0.3.sp)
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Box(
                    Modifier
                        .padding(bottom = 6.dp)
                        .width(72.dp)
                        .height(2.dp)
                        .drawBehind {
                            val p = phase.value
                            drawRoundRect(
                                brush = Brush.horizontalGradient(
                                    listOf(neonColor(p), neonColor(p + 0.45f), Color.Transparent)
                                ),
                                cornerRadius = CornerRadius(1.dp.toPx())
                            )
                        }
                )
            }
        }
    }
}

/** Дата и время: отдельный прозрачный виджет под погодой, свои часы. */
@Composable
private fun DateTimeWidget() {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val dateFmt = remember { SimpleDateFormat("dd/MM/yyyy", RU) }
    val timeFmt = remember { SimpleDateFormat("HH:mm:ss", RU) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }
    val date = Date(now)
    val shape = RoundedCornerShape(20.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp)
            .clip(shape)
            .border(1.dp, Color.White.copy(alpha = 0.12f), shape)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = timeFmt.format(date),
            maxLines = 1,
            softWrap = false,
            style = clearStyle(26, FontWeight.Light, Color.White, CondFont)
                .copy(fontFeatureSettings = "lnum, tnum")
        )
        FitText(
            text = dateFmt.format(date),
            modifier = Modifier.weight(1f).padding(start = 12.dp),
            style = clearStyle(20, FontWeight.Medium, Color(0xFF4FA8FF), LabelFont)
                .copy(textAlign = TextAlign.End, fontFeatureSettings = "lnum, tnum")
        )
    }
}

/** Мягкий фон из AudioEngine под текущую погоду; остановка при уходе с экрана. */
@Composable
private fun WeatherSound(kind: SceneKind, tempC: Double, windKmh: Double) {
    val type = when {
        kind == SceneKind.Thunder || kind == SceneKind.Rain -> "rain"
        kind == SceneKind.Snow -> "snow"
        tempC <= -10.0 -> "frost"
        windKmh >= 28.0 -> "wind"
        kind == SceneKind.Cloudy || kind == SceneKind.Fog -> "wind"
        tempC >= 20.0 -> "sea"
        else -> "sun"
    }
    // повтор с тем же типом AudioEngine игнорирует, смена типа даёт плавный переход
    LaunchedEffect(type) { AudioEngine.playWeatherSound(type) }
    DisposableEffect(Unit) {
        onDispose { AudioEngine.stopWeatherSound() }
    }
}

@Composable
private fun WeatherHero(
    w: WeatherData,
    kind: SceneKind
) {
    // белый текст с тёмной тенью: читается и на ярком, и на тёмном небе
    fun shadowed(
        size: Int,
        weight: FontWeight,
        tabular: Boolean = false,
        font: FontFamily = LabelFont
    ) = TextStyle(
        fontFamily = font,
        color = Color.White,
        fontSize = (size * WX_FONT_SCALE).sp,
        fontWeight = FontWeight.Normal,
        letterSpacing = 0.3.sp,
        lineHeight = (size * WX_FONT_SCALE * 1.22f).sp,
        fontFeatureSettings = if (tabular) "lnum, tnum" else "lnum",
        shadow = Shadow(Color.Black.copy(alpha = 0.90f), Offset(0f, 2f), 9f)
    )

    // без рамки и без скруглённого края: сцена мягко растворяется в фоне экрана
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(230.dp)
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    compositingStrategy = CompositingStrategy.Offscreen
                    alpha = 0.55f   // подложка погоды прозрачная
                }
                .drawWithContent {
                    drawContent()
                    drawRect(
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.14f to Color.Black,
                            0.86f to Color.Black,
                            1f to Color.Transparent
                        ),
                        blendMode = BlendMode.DstIn
                    )
                    drawRect(
                        Brush.horizontalGradient(
                            0f to Color.Transparent,
                            0.07f to Color.Black,
                            0.93f to Color.Black,
                            1f to Color.Transparent
                        ),
                        blendMode = BlendMode.DstIn
                    )
                }
        ) {
            WeatherScene(kind, WeatherTools.isHeavy(w.code), w.isDay, Modifier.fillMaxSize())
            // лёгкое затемнение сверху и снизу, чтобы текст не терялся на фоне неба
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color.Black.copy(alpha = 0.18f),
                                Color.Black.copy(alpha = 0.00f),
                                Color.Black.copy(alpha = 0.26f)
                            )
                        )
                    )
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 32.dp, vertical = 14.dp)
        ) {
            Spacer(Modifier.weight(0.7f))   // данные выше середины блока
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                Text(tempText(w.tempC), style = shadowed(68, FontWeight.Light, font = DisplayFont))
                Column(
                    horizontalAlignment = Alignment.End,
                    modifier = Modifier.weight(1f).padding(start = 12.dp, bottom = 6.dp)
                ) {
                    // ровно 3 строки, у всех один базовый размер; если строка шире доступного места,
                    // уменьшается только её шрифт (точный подбор по ширине), переноса и многоточия нет
                    val lineStyle = shadowed(20, FontWeight.Normal, font = CondFont)
                        .copy(textAlign = TextAlign.End)
                    AutoFitLine(
                        WeatherTools.describe(w.code).lowercase(RU),
                        lineStyle,
                        Modifier.fillMaxWidth()
                    )
                    AutoFitLine(
                        "ощущается как ${tempText(w.feelsC)}",
                        lineStyle,
                        Modifier.fillMaxWidth()
                    )
                    AutoFitLine(
                        "ветер ${Math.round(w.windKmh)} км/ч",
                        lineStyle,
                        Modifier.fillMaxWidth()
                    )
                }
            }
            Spacer(Modifier.weight(1f))
        }
    }
}

// =====================================================================================
//  Анимированная сцена
//  Все кисти, пути, штрихи и «случайные» числа считаются один раз на размер и тип погоды
//  (drawWithCache), в кадре остаются только вычисление позиций и вызовы рисования.
// =====================================================================================

@Composable
private fun WeatherScene(kind: SceneKind, heavy: Boolean, isDay: Boolean, modifier: Modifier) {
    val clock = frameSeconds()
    Spacer(
        modifier.drawWithCache {
            val scene = SceneCache(this, size.width, size.height, kind, heavy, isDay)
            // время читается только здесь, поэтому каждый кадр перерисовывается лишь слой, без рекомпозиции
            onDrawBehind { scene.draw(this, clock.value) }
        }
    )
}

/** Псевдослучайное число 0..1 из двух целых, одно и то же при каждом кадре. */
private fun rnd(i: Int, s: Int): Float {
    val v = sin(i * 12.9898 + s * 78.233) * 43758.5453
    return (v - floor(v)).toFloat()
}

/** Сдвигает цвет к [target], не меняя прозрачность исходного цвета. */
private fun tint(c: Color, target: Color, f: Float): Color =
    lerp(c, target.copy(alpha = c.alpha), f.coerceIn(0f, 1f))

private fun skyColors(kind: SceneKind, day: Boolean): Pair<Color, Color> = when (kind) {
    SceneKind.Thunder -> Pair(Color(0xFF14102B), Color(0xFF3A2A5C))
    SceneKind.Snow ->
        if (day) Pair(Color(0xFF5B7794), Color(0xFFB8CBDD)) else Pair(Color(0xFF1A2438), Color(0xFF4A5B78))
    SceneKind.Rain ->
        if (day) Pair(Color(0xFF2E3F57), Color(0xFF6A8099)) else Pair(Color(0xFF0F1625), Color(0xFF2A3850))
    SceneKind.Fog ->
        if (day) Pair(Color(0xFF8A97A5), Color(0xFFC9D2DA)) else Pair(Color(0xFF2A3038), Color(0xFF5A6570))
    SceneKind.Cloudy ->
        if (day) Pair(Color(0xFF4F6D90), Color(0xFF9DB4CC)) else Pair(Color(0xFF141C2E), Color(0xFF34435E))
    else ->
        if (day) Pair(Color(0xFF1565D8), Color(0xFF7FD3FF)) else Pair(Color(0xFF070B24), Color(0xFF2B1B5E))
}

private fun cloudColor(kind: SceneKind, day: Boolean): Color = when (kind) {
    SceneKind.Clear, SceneKind.PartlyCloudy ->
        if (day) Color.White.copy(alpha = 0.95f) else Color(0xFFB8C4E0).copy(alpha = 0.40f)
    SceneKind.Cloudy ->
        if (day) Color(0xFFE3EAF2).copy(alpha = 0.92f) else Color(0xFF5B6B8C).copy(alpha = 0.85f)
    SceneKind.Rain, SceneKind.Thunder ->
        if (day) Color(0xFF55657A).copy(alpha = 0.96f) else Color(0xFF28344A).copy(alpha = 0.96f)
    SceneKind.Snow ->
        if (day) Color(0xFFDCE6F0).copy(alpha = 0.92f) else Color(0xFF7686A3).copy(alpha = 0.88f)
    SceneKind.Fog -> Color.White.copy(alpha = 0.40f)
}

/** Шапки облака: dx, dy, радиус (в долях масштаба), по три числа на шапку. */
private val CLOUD_PUFFS = floatArrayOf(
    -1.00f, 0.22f, 0.50f,
    -0.52f, -0.04f, 0.70f,
    0.12f, -0.26f, 0.86f,
    0.80f, -0.04f, 0.64f,
    1.24f, 0.22f, 0.46f
)

private const val RAIN_SLANT = 0.22f
private val FLASH_LEVELS = floatArrayOf(0f, 0.5f, 0.9f)
private val SPIKE_COLOR = Color(0xFFFFE680).copy(alpha = 0.92f)

private class CloudBrushes(
    val body: Brush,
    val puffs: Array<Brush>,
    val belly: Brush,
    val top: Brush
)

private class SceneCache(
    d: Density,
    private val w: Float,
    private val h: Float,
    private val kind: SceneKind,
    private val heavy: Boolean,
    private val isDay: Boolean
) {
    private val dens = d.density
    private fun dp(v: Float): Float = v * dens
    private val m = min(w, h)
    private val clearish = kind == SceneKind.Clear || kind == SceneKind.PartlyCloudy
    private val sky = skyColors(kind, isDay)

    // ---------- небо и пелена ----------
    private val skyBrush = Brush.verticalGradient(listOf(sky.first, sky.second))
    private val hasVeil = kind == SceneKind.Rain || kind == SceneKind.Thunder || kind == SceneKind.Cloudy
    private val veilBrush = Brush.verticalGradient(
        listOf(Color.Black.copy(alpha = 0.28f), Color.Transparent),
        startY = 0f,
        endY = h * 0.55f
    )

    // ---------- звёзды ----------
    private val starCount = if (clearish && !isDay) 55 else 0
    private val starPos = FloatArray(starCount * 2)
    private val starR = FloatArray(starCount)
    private val starSpeed = FloatArray(starCount)
    private val starPhase = FloatArray(starCount)
    private val starBig = BooleanArray(starCount)

    // ---------- солнце ----------
    private val sunC = Offset(w * 0.74f, h * 0.27f)
    private val sunR = m * 0.11f
    private val sunGlow = Brush.radialGradient(
        0f to Color(0xFFFFF2B0).copy(alpha = 0.60f),
        0.35f to Color(0xFFFFC940).copy(alpha = 0.26f),
        1f to Color.Transparent,
        center = sunC,
        radius = sunR * 5.6f
    )
    private val beamBrush = Brush.radialGradient(
        listOf(Color(0xFFFFF0A0).copy(alpha = 0.34f), Color.Transparent),
        center = sunC,
        radius = sunR * 6.5f
    )
    private val beamPath = Path().apply {
        val len = sunR * 6.5f
        for (i in 0 until 12) {
            val a1 = (i * 30.0 - 3.0) * PI / 180.0
            val a2 = (i * 30.0 + 3.0) * PI / 180.0
            moveTo(sunC.x, sunC.y)
            lineTo(sunC.x + cos(a1).toFloat() * len, sunC.y + sin(a1).toFloat() * len)
            lineTo(sunC.x + cos(a2).toFloat() * len, sunC.y + sin(a2).toFloat() * len)
            close()
        }
    }
    private val spikePath = Path()
    private val spikeTrig = FloatArray(16 * 6).also { arr ->
        for (i in 0 until 16) {
            val a = i * (2.0 * PI / 16.0)
            val half = 0.085
            arr[i * 6] = cos(a - half).toFloat()
            arr[i * 6 + 1] = sin(a - half).toFloat()
            arr[i * 6 + 2] = cos(a).toFloat()
            arr[i * 6 + 3] = sin(a).toFloat()
            arr[i * 6 + 4] = cos(a + half).toFloat()
            arr[i * 6 + 5] = sin(a + half).toFloat()
        }
    }
    private val sunDisc = Brush.radialGradient(
        0f to Color.White,
        0.45f to Color(0xFFFFF3A0),
        0.85f to Color(0xFFFFC400),
        1f to Color(0xFFFF9E00),
        center = Offset(sunC.x - sunR * 0.18f, sunC.y - sunR * 0.22f),
        radius = sunR * 1.25f
    )
    private val sunRim = Brush.radialGradient(
        0.62f to Color.Transparent,
        1f to Color(0xFFFF7A00).copy(alpha = 0.45f),
        center = sunC,
        radius = sunR
    )
    private val sunRimStroke = Stroke(dp(1.6f))
    private val corona1Stroke = Stroke(sunR * 0.30f)
    private val corona2Stroke = Stroke(sunR * 0.42f)
    private val flareStroke = Stroke(dp(1f))

    // ---------- луна ----------
    private val moonC = Offset(w * 0.74f, h * 0.25f)
    private val moonR = m * 0.09f
    private val moonGlow = Brush.radialGradient(
        listOf(Color(0xFFDCE6FF).copy(alpha = 0.55f), Color.Transparent),
        center = moonC,
        radius = moonR * 3.6f
    )
    private val moonDisc = Brush.radialGradient(
        listOf(Color(0xFFFFFFF0), Color(0xFFF5F3CE), Color(0xFFD8D3A0)),
        center = Offset(moonC.x - moonR * 0.25f, moonC.y - moonR * 0.25f),
        radius = moonR * 1.3f
    )
    private val moonCover = lerp(sky.first, sky.second, (moonC.y / h).coerceIn(0f, 1f))

    // ---------- облака ----------
    private val cloudCount = when (kind) {
        SceneKind.Clear -> 1
        SceneKind.PartlyCloudy -> 4
        SceneKind.Cloudy -> 8
        SceneKind.Rain, SceneKind.Thunder -> 8
        SceneKind.Snow -> 6
        SceneKind.Fog -> 3
    }
    private val cloudBase = cloudColor(kind, isDay)
    private val cloudOrder: IntArray = run {
        val l = ArrayList<Int>()
        for (pass in 0..1) {
            for (i in 0 until cloudCount) {
                val depth = rnd(i, 13)
                if ((depth >= 0.5f) == (pass == 1)) l.add(i)
            }
        }
        l.toIntArray()
    }
    private val cloudS = FloatArray(cloudCount) { m * (0.10f + rnd(it, 13) * 0.13f) }
    private val cloudSpeed = FloatArray(cloudCount) { 0.006f + rnd(it, 13) * 0.018f }
    private val cloudX0 = FloatArray(cloudCount) { rnd(it, 10) }
    private val cloudY0 = FloatArray(cloudCount) { h * (0.07f + rnd(it, 12) * 0.32f) }
    private val cloudShade = FloatArray(cloudCount) { 0.82f + 0.18f * rnd(it, 13) }
    private val cloudBounds = Array(cloudCount) {
        val s = cloudS[it]
        Rect(-s * 1.9f, -s * 1.3f, s * 2.2f, s * 1.0f)
    }
    private val cloudStrokes = Array(cloudCount) { i ->
        Array(CLOUD_PUFFS.size / 3) { j ->
            Stroke(cloudS[i] * CLOUD_PUFFS[j * 3 + 2] * 0.09f, cap = StrokeCap.Round)
        }
    }
    private val cloudSets = arrayOfNulls<CloudBrushes>(cloudCount * 3)
    private val layerPaint = Paint()

    // ---------- туман ----------
    private val fogBrush = Brush.horizontalGradient(
        listOf(Color.Transparent, Color.White.copy(alpha = 0.26f), Color.Transparent),
        startX = 0f,
        endX = w * 1.5f
    )

    // ---------- дождь ----------
    private val isRain = kind == SceneKind.Rain || kind == SceneKind.Thunder
    private val rainPerLayer = when {
        !isRain -> intArrayOf(0, 0, 0)
        heavy -> intArrayOf(70, 55, 40)
        else -> intArrayOf(36, 28, 20)
    }
    private val rainCount = rainPerLayer.sum()
    private val rainX = FloatArray(rainCount)
    private val rainP = FloatArray(rainCount)
    private val rainSpeed = FloatArray(rainCount)
    private val rainLen = FloatArray(rainCount)
    private val rainA = FloatArray(rainCount)
    private val rainStroke = FloatArray(rainCount)
    private val rainHeadR = FloatArray(rainCount)
    private val rainBrush = arrayOfNulls<Brush>(rainCount)
    private val wetBrush = Brush.verticalGradient(
        listOf(Color.Transparent, Color(0xFF9FD0FF).copy(alpha = 0.18f)),
        startY = h * 0.84f,
        endY = h
    )
    private val splashCount = if (!isRain) 0 else if (heavy) 22 else 14
    private val splashQ0 = FloatArray(splashCount)
    private val splashX = FloatArray(splashCount)
    private val splashStroke = Stroke(dp(1.2f))

    // ---------- снег ----------
    private val snowPerLayer = if (kind == SceneKind.Snow) intArrayOf(34, 26, 16) else intArrayOf(0, 0, 0)
    private val snowCount = snowPerLayer.sum()
    private val snowLayer = IntArray(snowCount)
    private val snowSp = FloatArray(snowCount)
    private val snowY0 = FloatArray(snowCount)
    private val snowX0 = FloatArray(snowCount)
    private val snowSwayF = FloatArray(snowCount)
    private val snowSwayP = FloatArray(snowCount)
    private val snowSwayAmp = FloatArray(snowCount)
    private val snowDrift = FloatArray(snowCount)
    private val snowR = FloatArray(snowCount)
    private val snowA = FloatArray(snowCount)
    private val snowRot = FloatArray(snowCount)
    private val snowArms = BooleanArray(snowCount)
    private val armCos = FloatArray(3) { cos(it * PI.toFloat() / 3f) }
    private val armSin = FloatArray(3) { sin(it * PI.toFloat() / 3f) }
    private val sparkCount = if (kind == SceneKind.Snow) 8 else 0
    private val sparkX = FloatArray(sparkCount)
    private val sparkY = FloatArray(sparkCount)
    private val sparkF = FloatArray(sparkCount)
    private val sparkP = FloatArray(sparkCount)
    private val snowFar = Brush.verticalGradient(
        listOf(Color(0xFFD7E4F2).copy(alpha = 0.90f), Color(0xFFB4C8DC).copy(alpha = 0.90f)),
        startY = h * 0.88f,
        endY = h * 1.15f
    )
    private val snowNear = Brush.verticalGradient(
        listOf(Color.White.copy(alpha = 0.96f), Color(0xFFDCE8F4).copy(alpha = 0.96f)),
        startY = h * 0.93f,
        endY = h * 1.20f
    )
    private val snowRimStroke = Stroke(dp(1.4f))
    private val armStroke = dp(1f)

    init {
        for (i in 0 until starCount) {
            starPos[i * 2] = rnd(i, 1) * w
            starPos[i * 2 + 1] = rnd(i, 2) * h * 0.65f
            starR[i] = dp(0.6f + rnd(i, 5) * 1.4f)
            starSpeed[i] = 1f + rnd(i, 3) * 2f
            starPhase[i] = rnd(i, 4) * 6.28f
            starBig[i] = rnd(i, 6) > 0.86f
        }

        var idx = 0
        for (layer in 0..2) {
            val depth = (layer + 1) / 3f
            for (i in 0 until rainPerLayer[layer]) {
                val id = i + layer * 300
                val len = h * (0.04f + 0.06f * depth) * (0.8f + rnd(id, 23) * 0.4f)
                val a = 0.12f + 0.38f * depth * (0.7f + 0.3f * rnd(id, 24))
                rainSpeed[idx] = (0.70f + depth * 0.90f) * (0.90f + rnd(id, 21) * 0.30f)
                rainP[idx] = rnd(id, 22)
                rainX[idx] = rnd(id, 20) * w * 1.4f
                rainLen[idx] = len
                rainA[idx] = a
                rainStroke[idx] = dp(0.6f + depth * 1.3f)
                rainHeadR[idx] = dp(0.5f + depth * 0.9f)
                // кисть в локальных координатах: хвост в нуле, голова на (-len*slant, len); двигается через translate
                rainBrush[idx] = Brush.linearGradient(
                    listOf(Color.Transparent, Color(0xFFBFE2FF).copy(alpha = a)),
                    start = Offset.Zero,
                    end = Offset(-len * RAIN_SLANT, len)
                )
                idx++
            }
        }
        for (j in 0 until splashCount) {
            splashQ0[j] = rnd(j, 25)
            splashX[j] = rnd(j, 26) * w
        }

        idx = 0
        for (layer in 0..2) {
            val depth = (layer + 1) / 3f
            for (i in 0 until snowPerLayer[layer]) {
                val id = i + layer * 300
                val r = dp(0.7f + depth * 2.4f * (0.6f + 0.4f * rnd(id, 36)))
                snowLayer[idx] = layer
                snowSp[idx] = 0.035f + depth * 0.095f + rnd(id, 31) * 0.035f
                snowY0[idx] = rnd(id, 32)
                snowX0[idx] = rnd(id, 30) * w
                snowSwayF[idx] = 0.5f + rnd(id, 33) * 0.8f
                snowSwayP[idx] = rnd(id, 34) * 6.28f
                snowSwayAmp[idx] = dp(8f + 20f * depth)
                snowDrift[idx] = w * 0.010f * depth
                snowR[idx] = r
                snowA[idx] = 0.45f + 0.5f * rnd(id, 35)
                snowRot[idx] = 30f * (rnd(id, 37) - 0.5f)
                snowArms[idx] = layer >= 1 && r > dp(1.7f)
                idx++
            }
        }
        for (i in 0 until sparkCount) {
            sparkX[i] = rnd(i, 40) * w
            sparkY[i] = h * (0.95f + rnd(i, 41) * 0.04f)
            sparkF[i] = 1.5f + rnd(i, 38)
            sparkP[i] = rnd(i, 39) * 6.28f
        }
    }

    // =================================================================================
    fun draw(s: DrawScope, time: Float) {
        with(s) {
            // вспышка молнии нужна заранее: она подсвечивает и небо, и облака
            val thunderCycle = time % 6f
            val thunderIdx = (time / 6f).toInt()
            val flash = if (kind == SceneKind.Thunder) when {
                thunderCycle < 0.10f -> 0.9f
                thunderCycle in 0.22f..0.32f -> 0.5f
                else -> 0f
            } else 0f

            drawRect(skyBrush, size = size)
            if (clearish && !isDay) drawStars(time)
            if (clearish && isDay) drawSun(time)
            if (clearish && !isDay) drawMoon(time)
            if (hasVeil) drawRect(veilBrush, size = Size(w, h * 0.55f))
            drawClouds(time, flash)
            if (kind == SceneKind.Fog) drawFog(time)
            if (isRain) drawRain(time)
            if (kind == SceneKind.Snow) drawSnow(time)
            if (kind == SceneKind.Thunder && flash > 0f) drawLightning(flash, thunderIdx)
        }
    }

    private fun DrawScope.drawStars(time: Float) {
        for (i in 0 until starCount) {
            val tw = 0.5f + 0.5f * sin(time * starSpeed[i] + starPhase[i])
            val p = Offset(starPos[i * 2], starPos[i * 2 + 1])
            val r = starR[i]
            drawCircle(Color.White.copy(alpha = 0.25f + 0.65f * tw), r, p)
            if (starBig[i]) {
                val l = r * 3.2f * (0.6f + tw)
                val col = Color.White.copy(alpha = 0.35f * tw)
                drawLine(col, Offset(p.x - l, p.y), Offset(p.x + l, p.y), dp(0.8f), cap = StrokeCap.Round)
                drawLine(col, Offset(p.x, p.y - l), Offset(p.x, p.y + l), dp(0.8f), cap = StrokeCap.Round)
            }
        }
    }

    private fun DrawScope.drawSun(time: Float) {
        val c = sunC
        val r = sunR
        val pulse = 1f + 0.04f * sin(time * 1.3f)

        // широкое тёплое свечение (пульсация масштабом, кисть не пересоздаётся)
        scale(pulse, c) { drawCircle(sunGlow, r * 5.6f, c) }

        // длинные мягкие лучи-клинья, медленно вращаются: один готовый путь
        rotate(time * 5f, c) { drawPath(beamPath, beamBrush) }

        // короткие заострённые лучи в обратную сторону: один путь, перестраивается без новых объектов
        rotate(-time * 12f, c) {
            spikePath.rewind()
            val inner = r * 1.22f
            for (i in 0 until 16) {
                val outer = inner + r * (if (i % 2 == 0) 0.95f else 0.55f) * (1f + 0.15f * sin(time * 2f + i))
                val t = i * 6
                spikePath.moveTo(c.x + spikeTrig[t] * inner, c.y + spikeTrig[t + 1] * inner)
                spikePath.lineTo(c.x + spikeTrig[t + 2] * outer, c.y + spikeTrig[t + 3] * outer)
                spikePath.lineTo(c.x + spikeTrig[t + 4] * inner, c.y + spikeTrig[t + 5] * inner)
                spikePath.close()
            }
            drawPath(spikePath, SPIKE_COLOR)
        }

        // диск: яркое ядро и затемнение к краю, лёгкий ободок
        drawCircle(sunDisc, r, c)
        drawCircle(sunRim, r, c)
        drawCircle(Color(0xFFFFE9A0).copy(alpha = 0.55f), r * 1.04f, c, style = sunRimStroke)
        // корона: два пульсирующих мягких кольца вокруг диска
        drawCircle(Color(0xFFFFE9A0).copy(alpha = 0.16f), r * 1.55f * pulse, c, style = corona1Stroke)
        drawCircle(Color(0xFFFFD36B).copy(alpha = 0.10f), r * 2.05f * pulse, c, style = corona2Stroke)

        // блики объектива вдоль линии к центру кадра
        val tx = w * 0.35f
        val ty = h * 0.78f
        for (k in 1..3) {
            val f = k * 0.30f
            val p = Offset(c.x + (tx - c.x) * f, c.y + (ty - c.y) * f)
            val fr = m * (0.018f + 0.016f * k)
            drawCircle(Color(0xFFFFF0B0).copy(alpha = 0.10f), fr, p)
            drawCircle(Color(0xFFFFFFFF).copy(alpha = 0.16f), fr, p, style = flareStroke)
        }
    }

    private fun DrawScope.drawMoon(time: Float) {
        val pulse = 1f + 0.03f * sin(time * 0.9f)
        scale(pulse, moonC) { drawCircle(moonGlow, moonR * 3.6f, moonC) }
        drawCircle(moonDisc, moonR, moonC)
        drawCircle(moonCover, moonR * 0.86f, Offset(moonC.x + moonR * 0.50f, moonC.y - moonR * 0.12f))
    }

    // ---------- облака ----------
    private fun buildCloudBrushes(s: Float, mid: Color): CloudBrushes {
        val dark = Color(0xFF16202F)
        val light = tint(mid, Color.White, 0.60f)
        val shade = tint(mid, dark, 0.42f)
        val bodyTop = s * 0.08f
        val bodyH = s * 0.64f
        val body = Brush.verticalGradient(
            listOf(tint(mid, dark, 0.12f), shade),
            startY = bodyTop,
            endY = bodyTop + bodyH
        )
        val puffs = Array<Brush>(CLOUD_PUFFS.size / 3) { j ->
            val k = j * 3
            val px = CLOUD_PUFFS[k] * s
            val py = CLOUD_PUFFS[k + 1] * s
            val r = CLOUD_PUFFS[k + 2] * s
            Brush.radialGradient(
                listOf(light, mid, shade),
                center = Offset(px - r * 0.30f, py - r * 0.42f),
                radius = r * 1.60f
            )
        }
        val belly = Brush.verticalGradient(
            listOf(Color.Transparent, tint(mid, Color.White, 0.18f).copy(alpha = 0.35f)),
            startY = bodyTop + bodyH * 0.4f,
            endY = bodyTop + bodyH
        )
        val top = Brush.radialGradient(
            listOf(Color.White.copy(alpha = 0.30f), Color.Transparent),
            center = Offset(-s * 0.10f, -s * 0.50f),
            radius = s * 0.80f
        )
        return CloudBrushes(body, puffs, belly, top)
    }

    private fun cloudSet(i: Int, level: Int): CloudBrushes {
        val key = i * 3 + level
        val cur = cloudSets[key]
        if (cur != null) return cur
        val mid = tint(cloudBase, Color.White, FLASH_LEVELS[level] * 0.55f).copy(alpha = 1f)
        val nb = buildCloudBrushes(cloudS[i], mid)
        cloudSets[key] = nb
        return nb
    }

    private fun DrawScope.drawClouds(time: Float, flash: Float) {
        // вспышка молнии принимает всего три значения, для каждого кисти кэшируются отдельно
        val level = if (flash >= 0.8f) 2 else if (flash > 0f) 1 else 0
        for (n in cloudOrder.indices) {
            val i = cloudOrder[n]
            val x = ((cloudX0[i] + time * cloudSpeed[i]) % 1.4f - 0.2f) * w
            val y = cloudY0[i] + sin(time * 0.35f + i * 1.7f) * m * 0.012f
            drawCloudAt(i, x, y, cloudSet(i, level), cloudBase.alpha * cloudShade[i])
        }
    }

    /**
     * Объёмное облако: непрозрачно рисуется в отдельном слое и целиком смешивается с общей
     * прозрачностью, поэтому шапки не просвечивают друг через друга. Кисти заданы в локальных
     * координатах облака, само облако переносится через translate.
     */
    private fun DrawScope.drawCloudAt(i: Int, cx: Float, cy: Float, b: CloudBrushes, alpha: Float) {
        val s = cloudS[i]
        layerPaint.alpha = alpha
        translate(cx, cy) {
            drawContext.canvas.saveLayer(cloudBounds[i], layerPaint)

            val bodyTop = s * 0.08f
            val bodyH = s * 0.64f
            // подбрюшье
            drawRoundRect(b.body, Offset(-s * 1.38f, bodyTop), Size(s * 3.06f, bodyH), CornerRadius(s * 0.32f))
            // шапки
            var k = 0
            var j = 0
            while (k < CLOUD_PUFFS.size) {
                val px = CLOUD_PUFFS[k] * s
                val py = CLOUD_PUFFS[k + 1] * s
                val r = CLOUD_PUFFS[k + 2] * s
                drawCircle(b.puffs[j], r, Offset(px, py))
                // контровой свет по верхней кромке шапки
                drawArc(
                    Color.White.copy(alpha = 0.26f), 205f, 105f, false,
                    Offset(px - r * 0.96f, py - r * 0.96f), Size(r * 1.92f, r * 1.92f),
                    style = cloudStrokes[i][j]
                )
                k += 3
                j++
            }
            // отражённый свет снизу
            drawRoundRect(
                b.belly,
                Offset(-s * 1.38f + s * 0.2f, bodyTop + bodyH * 0.4f),
                Size(s * 3.06f - s * 0.4f, bodyH * 0.6f),
                CornerRadius(s * 0.25f)
            )
            // мягкий светлый «верх»
            drawCircle(b.top, s * 0.80f, Offset(-s * 0.10f, -s * 0.50f))

            drawContext.canvas.restore()
        }
    }

    // ---------- туман ----------
    private fun DrawScope.drawFog(time: Float) {
        for (i in 0 until 6) {
            val off = sin(time * (0.15f + i * 0.03f) + i) * w * 0.12f
            translate(-w * 0.25f + off, 0f) {
                drawRoundRect(
                    fogBrush,
                    Offset(0f, h * (0.22f + i * 0.12f)),
                    Size(w * 1.5f, h * 0.11f),
                    CornerRadius(h * 0.055f)
                )
            }
        }
    }

    // ---------- дождь и гроза ----------
    private fun DrawScope.drawRain(time: Float) {
        val groundY = h * 0.95f
        for (idx in 0 until rainCount) {
            val yy = ((rainP[idx] + time * rainSpeed[idx]) % 1f) * (h * 1.1f) - h * 0.05f
            val x = rainX[idx] - yy * RAIN_SLANT
            val len = rainLen[idx]
            val hx = -len * RAIN_SLANT
            // капля: полупрозрачный хвост (готовая кисть) и яркая «головка»
            translate(x, yy) {
                drawLine(rainBrush[idx]!!, Offset.Zero, Offset(hx, len), rainStroke[idx], cap = StrokeCap.Round)
            }
            drawCircle(
                Color(0xFFEAF6FF).copy(alpha = (rainA[idx] * 1.4f).coerceAtMost(0.9f)),
                rainHeadR[idx],
                Offset(x + hx, yy + len)
            )
        }
        // влажная земля
        drawRect(wetBrush, Offset(0f, h * 0.84f), Size(w, h * 0.16f))
        // круги от капель и разлетающиеся брызги
        for (j in 0 until splashCount) {
            val q = (time * 1.1f + splashQ0[j]) % 1f
            val sx = splashX[j]
            val rw = q * dp(22f)
            drawOval(
                Color(0xFFBFE2FF).copy(alpha = (1f - q) * 0.50f),
                Offset(sx - rw, groundY - rw * 0.3f),
                Size(rw * 2f, rw * 0.6f),
                style = splashStroke
            )
            if (q < 0.4f) {
                val u = q / 0.4f
                for (k in -1..1) {
                    val px = sx + k * u * dp(14f)
                    val py = groundY - sin(u * PI.toFloat()) * dp(9f) * (1f - 0.2f * (k * k))
                    drawCircle(Color(0xFFDFF1FF).copy(alpha = (1f - u) * 0.65f), dp(1.1f), Offset(px, py))
                }
            }
        }
        // низкая дымка у земли
        for (i in 0 until 3) {
            val off = sin(time * 0.2f + i * 2f) * w * 0.1f
            drawOval(
                Color.White.copy(alpha = 0.05f),
                Offset(-w * 0.1f + off + i * w * 0.3f, h * 0.88f),
                Size(w * 0.6f, h * 0.18f)
            )
        }
    }

    // ---------- снег ----------
    private fun DrawScope.drawSnow(time: Float) {
        for (i in 0 until snowCount) {
            val yy = ((snowY0[i] + time * snowSp[i]) % 1f) * (h * 1.05f) - h * 0.025f
            val sway = sin(time * snowSwayF[i] + snowSwayP[i]) * snowSwayAmp[i]
            val x = ((snowX0[i] + time * snowDrift[i]) % w) + sway
            val r = snowR[i]
            val a = snowA[i]
            val pos = Offset(x, yy)
            drawCircle(Color.White.copy(alpha = 0.10f * a), r * 2.4f, pos)
            drawCircle(Color.White.copy(alpha = a), r, pos)
            drawCircle(Color.White.copy(alpha = 0.55f * a), r * 0.45f, Offset(pos.x - r * 0.25f, pos.y - r * 0.25f))
            if (snowArms[i]) {
                rotate(time * snowRot[i], pos) {
                    val l = r * 2.1f
                    for (k in 0 until 3) {
                        drawLine(
                            Color.White.copy(alpha = 0.75f),
                            Offset(pos.x - armCos[k] * l, pos.y - armSin[k] * l),
                            Offset(pos.x + armCos[k] * l, pos.y + armSin[k] * l),
                            armStroke,
                            cap = StrokeCap.Round
                        )
                    }
                }
            }
        }
        // сугробы: дальний голубоватый и ближний белый
        drawOval(snowFar, Offset(-w * 0.2f, h * 0.88f), Size(w * 0.9f, h * 0.34f))
        drawOval(snowNear, Offset(w * 0.15f, h * 0.93f), Size(w * 1.1f, h * 0.30f))
        drawOval(
            Color.White.copy(alpha = 0.55f),
            Offset(w * 0.15f, h * 0.93f),
            Size(w * 1.1f, h * 0.30f),
            style = snowRimStroke
        )
        for (i in 0 until sparkCount) {
            val tw = 0.5f + 0.5f * sin(time * sparkF[i] + sparkP[i])
            drawCircle(Color.White.copy(alpha = 0.7f * tw), dp(1.1f), Offset(sparkX[i], sparkY[i]))
        }
    }

    // ---------- молния (кадры со вспышкой редкие, объекты здесь не кэшируются) ----------
    private fun DrawScope.drawLightning(flash: Float, thunderIdx: Int) {
        drawRect(Color.White.copy(alpha = flash * 0.35f), size = size)
        val pts = ArrayList<Offset>()
        var bx = w * (0.2f + 0.6f * rnd(thunderIdx, 40))
        var by = h * 0.16f
        pts.add(Offset(bx, by))
        for (k in 0 until 8) {
            bx += (rnd(thunderIdx * 10 + k, 41) - 0.5f) * w * 0.13f
            by += h * 0.10f
            pts.add(Offset(bx, by))
        }
        val bolt = Path().apply {
            moveTo(pts[0].x, pts[0].y)
            for (k in 1 until pts.size) lineTo(pts[k].x, pts[k].y)
        }
        val branch = Path().apply {
            var x = pts[3].x
            var y = pts[3].y
            moveTo(x, y)
            for (k in 0 until 4) {
                x += (0.03f + rnd(thunderIdx * 7 + k, 42) * 0.05f) * w
                y += h * 0.075f
                lineTo(x, y)
            }
        }
        val round = { sw: Float -> Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round) }
        drawPath(bolt, Color(0xFFB9A8FF).copy(alpha = 0.35f), style = round(dp(16f)))
        drawPath(bolt, Color(0xFFFFF3B0).copy(alpha = 0.60f), style = round(dp(8f)))
        drawPath(bolt, Color.White, style = round(dp(3f)))
        drawPath(branch, Color(0xFFFFF3B0).copy(alpha = 0.55f), style = round(dp(5f)))
        drawPath(branch, Color.White, style = round(dp(1.8f)))
    }
}
