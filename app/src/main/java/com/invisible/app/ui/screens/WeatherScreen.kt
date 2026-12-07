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
    ScreenScaffold(title = "", onBack = onBack, accent = NeonAmber) {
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
    val phase by cycle.animateFloat(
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

                    // локация без рамки: флаг, страна, город, район
                    val p = place
                    if (p != null && p.isUsable()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp),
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
                                if (p.city.isNotBlank()) {
                                    FitText(
                                        text = p.city,
                                        style = clearStyle(26, FontWeight.Medium, Color.White, LabelFont),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                                if (p.country.isNotBlank()) {
                                    FitText(
                                        text = p.country,
                                        style = clearStyle(20, FontWeight.Normal, Color.White.copy(alpha = 0.92f), SerifFont),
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

                // окно совета на всю ширину; маленькая кнопка стоит внутри окна, справа внизу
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
 * Маленькая объёмная кнопка: приглушённый оранжевый, тёмно-синий текст.
 * Видна «толщина» (нижний слой и тень), сверху блик; при нажатии верх вдавливается вниз.
 */
@Composable
private fun RoundTipButton(
    text: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val lift = if (pressed) 1.dp else 5.dp          // высота «подъёма» верхней грани
    val face = 52.dp
    Box(
        modifier = modifier
            .size(width = face, height = face + 6.dp)
            .clickable(interactionSource = src, indication = null, onClick = onClick)
    ) {
        // мягкая тень на «земле»
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .size(width = face - 4.dp, height = 8.dp)
                .drawBehind {
                    drawOval(
                        Brush.radialGradient(
                            listOf(Color.Black.copy(alpha = if (pressed) 0.30f else 0.45f), Color.Transparent),
                            radius = size.width * 0.55f
                        )
                    )
                }
        )
        // боковая стенка (толщина кнопки)
        Box(
            Modifier
                .offset(y = 6.dp)
                .size(face)
                .clip(CircleShape)
                .background(Color(0xFF8F5520))
        )
        // верхняя грань
        Box(
            modifier = Modifier
                .offset(y = 6.dp - lift)
                .size(face)
                .clip(CircleShape)
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xFFF0B574), Color(0xFFE39A4A), Color(0xFFC9803A))
                    )
                )
                .border(
                    1.dp,
                    Brush.verticalGradient(listOf(Color(0xFFFFD9AA), Color(0xFFA8662A))),
                    CircleShape
                )
                .drawBehind {
                    // блик в верхней части
                    drawOval(
                        Brush.verticalGradient(
                            listOf(Color(0xFFFFE6C4).copy(alpha = 0.55f), Color.Transparent),
                            startY = 0f,
                            endY = size.height * 0.5f
                        ),
                        topLeft = Offset(size.width * 0.14f, size.height * 0.06f),
                        size = androidx.compose.ui.geometry.Size(size.width * 0.72f, size.height * 0.40f)
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            Text(
                text,
                maxLines = 1,
                softWrap = false,
                style = clearStyle(11, FontWeight.SemiBold, Color(0xFF0D2A5C), LabelFont).copy(shadow = null)
            )
        }
    }
}

/**
 * Окно «совет синоптика»: без рамки, только мягкая стеклянная подложка с градиентом цвета.
 * Слева цветная планка, сверху «значок» с пульсирующей точкой, огромная кавычка-водяной знак,
 * текст курсивом, снизу тонкая линия-акцент; кнопка стоит внутри окна справа внизу.
 */
@Composable
private fun AdviceFrame(
    text: String,
    phase: Float,
    modifier: Modifier = Modifier,
    action: @Composable () -> Unit = {}
) {
    val shape = RoundedCornerShape(26.dp)
    val c1 = neonColor(phase)
    val c2 = neonColor(phase + 0.45f)
    val pulse = 0.55f + 0.45f * kotlin.math.sin(phase * 2f * Math.PI.toFloat() * 4f)
    Box(
        modifier = modifier
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(
                        c1.copy(alpha = 0.26f),
                        Color.Black.copy(alpha = 0.46f),
                        c2.copy(alpha = 0.24f)
                    )
                )
            )
            .drawBehind {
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
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(9.dp)
                        .drawBehind {
                            drawCircle(c1.copy(alpha = 0.35f * pulse), radius = size.minDimension * 1.3f)
                            drawCircle(c1.copy(alpha = pulse))
                        }
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "СОВЕТ СИНОПТИКА",
                    style = clearStyle(12, FontWeight.Bold, c1, LabelFont)
                )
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
                        .background(
                            Brush.horizontalGradient(listOf(c1, c2, Color.Transparent)),
                            RoundedCornerShape(1.dp)
                        )
                )
                action()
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
            .padding(horizontal = 16.dp)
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
                .padding(horizontal = 24.dp, vertical = 14.dp)
        ) {
            Spacer(Modifier.weight(0.7f))   // данные выше середины блока
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                Text(tempText(w.tempC), style = shadowed(68, FontWeight.Light, font = DisplayFont))
                Column(
                    horizontalAlignment = Alignment.End,
                    modifier = Modifier.weight(1f).padding(start = 12.dp, bottom = 6.dp)
                ) {
                    FitText(
                        WeatherTools.describe(w.code).lowercase(RU),
                        shadowed(24, FontWeight.Medium).copy(textAlign = TextAlign.End),
                        Modifier.fillMaxWidth()
                    )
                    FitText(
                        "ощущается как ${tempText(w.feelsC)}",
                        shadowed(18, FontWeight.Normal, font = CondFont).copy(textAlign = TextAlign.End),
                        Modifier.fillMaxWidth()
                    )
                    FitText(
                        "ветер ${Math.round(w.windKmh)} км/ч",
                        shadowed(18, FontWeight.Normal, font = CondFont).copy(textAlign = TextAlign.End),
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
// =====================================================================================

@Composable
private fun WeatherScene(kind: SceneKind, heavy: Boolean, isDay: Boolean, modifier: Modifier) {
    var time by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        var start = 0L
        while (true) {
            withFrameNanos { n ->
                if (start == 0L) start = n
                time = (n - start) / 1_000_000_000f
            }
        }
    }
    Canvas(modifier) {
        drawWeather(kind, heavy, isDay, time)
    }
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

/**
 * Объёмное облако: тёмное «подбрюшье», набор круглых шапок с радиальным освещением
 * (свет сверху-слева, тень снизу). Всё рисуется непрозрачно в отдельном слое и затем
 * целиком смешивается с общей прозрачностью, поэтому шапки не просвечивают друг через друга.
 */
private fun DrawScope.drawCloud(cx: Float, cy: Float, s: Float, base: Color) {
    val a = base.alpha
    val mid = base.copy(alpha = 1f)
    val light = tint(mid, Color.White, 0.60f)
    val shade = tint(mid, Color(0xFF16202F), 0.42f)

    val bounds = Rect(cx - s * 1.9f, cy - s * 1.3f, cx + s * 2.2f, cy + s * 1.0f)
    val paint = Paint().apply { alpha = a }
    drawContext.canvas.saveLayer(bounds, paint)

    // подбрюшье
    val bodyTL = Offset(cx - s * 1.38f, cy + s * 0.08f)
    val bodySz = Size(s * 3.06f, s * 0.64f)
    drawRoundRect(
        Brush.verticalGradient(
            listOf(tint(mid, Color(0xFF16202F), 0.12f), shade),
            startY = bodyTL.y,
            endY = bodyTL.y + bodySz.height
        ),
        bodyTL, bodySz, CornerRadius(s * 0.32f)
    )
    // шапки
    var k = 0
    while (k < CLOUD_PUFFS.size) {
        val px = cx + CLOUD_PUFFS[k] * s
        val py = cy + CLOUD_PUFFS[k + 1] * s
        val r = CLOUD_PUFFS[k + 2] * s
        drawCircle(
            Brush.radialGradient(
                listOf(light, mid, shade),
                center = Offset(px - r * 0.30f, py - r * 0.42f),
                radius = r * 1.60f
            ),
            r, Offset(px, py)
        )
        // контровой свет по верхней кромке шапки: облако выглядит «пухлым»
        drawArc(
            Color.White.copy(alpha = 0.26f), 205f, 105f, false,
            Offset(px - r * 0.96f, py - r * 0.96f), Size(r * 1.92f, r * 1.92f),
            style = Stroke(r * 0.09f, cap = StrokeCap.Round)
        )
        k += 3
    }
    // отражённый свет снизу: подбрюшье чуть теплеет у кромки
    drawRoundRect(
        Brush.verticalGradient(
            listOf(Color.Transparent, tint(mid, Color.White, 0.18f).copy(alpha = 0.35f)),
            startY = bodyTL.y + bodySz.height * 0.4f,
            endY = bodyTL.y + bodySz.height
        ),
        Offset(bodyTL.x + s * 0.2f, bodyTL.y + bodySz.height * 0.4f),
        Size(bodySz.width - s * 0.4f, bodySz.height * 0.6f),
        CornerRadius(s * 0.25f)
    )
    // мягкий светлый «верх» поверх всех шапок
    drawCircle(
        Brush.radialGradient(
            listOf(Color.White.copy(alpha = 0.30f), Color.Transparent),
            center = Offset(cx - s * 0.10f, cy - s * 0.50f),
            radius = s * 0.80f
        ),
        s * 0.80f, Offset(cx - s * 0.10f, cy - s * 0.50f)
    )
    drawContext.canvas.restore()
}

private fun DrawScope.drawSun(w: Float, h: Float, m: Float, time: Float) {
    val c = Offset(w * 0.74f, h * 0.27f)
    val r = m * 0.11f
    val pulse = 1f + 0.04f * sin(time * 1.3f)

    // широкое тёплое свечение
    drawCircle(
        Brush.radialGradient(
            0f to Color(0xFFFFF2B0).copy(alpha = 0.60f),
            0.35f to Color(0xFFFFC940).copy(alpha = 0.26f),
            1f to Color.Transparent,
            center = c,
            radius = r * 5.6f * pulse
        ),
        r * 5.6f * pulse, c
    )

    // длинные мягкие лучи-клинья, медленно вращаются
    val beam = Brush.radialGradient(
        listOf(Color(0xFFFFF0A0).copy(alpha = 0.34f), Color.Transparent),
        center = c,
        radius = r * 6.5f
    )
    rotate(time * 5f, c) {
        for (i in 0 until 12) {
            val a1 = (i * 30.0 - 3.0) * PI / 180.0
            val a2 = (i * 30.0 + 3.0) * PI / 180.0
            val len = r * 6.5f
            val p = Path().apply {
                moveTo(c.x, c.y)
                lineTo(c.x + cos(a1).toFloat() * len, c.y + sin(a1).toFloat() * len)
                lineTo(c.x + cos(a2).toFloat() * len, c.y + sin(a2).toFloat() * len)
                close()
            }
            drawPath(p, beam)
        }
    }

    // короткие заострённые лучи вращаются в обратную сторону
    rotate(-time * 12f, c) {
        for (i in 0 until 16) {
            val a = (i * (2.0 * PI / 16.0))
            val half = 0.085
            val inner = r * 1.22f
            val outer = inner + r * (if (i % 2 == 0) 0.95f else 0.55f) * (1f + 0.15f * sin(time * 2f + i))
            val p = Path().apply {
                moveTo(c.x + cos(a - half).toFloat() * inner, c.y + sin(a - half).toFloat() * inner)
                lineTo(c.x + cos(a).toFloat() * outer, c.y + sin(a).toFloat() * outer)
                lineTo(c.x + cos(a + half).toFloat() * inner, c.y + sin(a + half).toFloat() * inner)
                close()
            }
            drawPath(p, Color(0xFFFFE680).copy(alpha = 0.92f))
        }
    }

    // диск: яркое ядро и затемнение к краю, лёгкий ободок
    drawCircle(
        Brush.radialGradient(
            0f to Color.White,
            0.45f to Color(0xFFFFF3A0),
            0.85f to Color(0xFFFFC400),
            1f to Color(0xFFFF9E00),
            center = Offset(c.x - r * 0.18f, c.y - r * 0.22f),
            radius = r * 1.25f
        ),
        r, c
    )
    drawCircle(
        Brush.radialGradient(
            0.62f to Color.Transparent,
            1f to Color(0xFFFF7A00).copy(alpha = 0.45f),
            center = c,
            radius = r
        ),
        r, c
    )
    drawCircle(Color(0xFFFFE9A0).copy(alpha = 0.55f), r * 1.04f, c, style = Stroke(1.6.dp.toPx()))
    // корона: два пульсирующих мягких кольца вокруг диска
    drawCircle(Color(0xFFFFE9A0).copy(alpha = 0.16f), r * 1.55f * pulse, c, style = Stroke(r * 0.30f))
    drawCircle(Color(0xFFFFD36B).copy(alpha = 0.10f), r * 2.05f * pulse, c, style = Stroke(r * 0.42f))

    // блики объектива вдоль линии к центру кадра
    val target = Offset(w * 0.35f, h * 0.78f)
    for (k in 1..3) {
        val f = k * 0.30f
        val p = Offset(c.x + (target.x - c.x) * f, c.y + (target.y - c.y) * f)
        val fr = m * (0.018f + 0.016f * k)
        drawCircle(Color(0xFFFFF0B0).copy(alpha = 0.10f), fr, p)
        drawCircle(Color(0xFFFFFFFF).copy(alpha = 0.16f), fr, p, style = Stroke(1.dp.toPx()))
    }
}

private fun DrawScope.drawWeather(kind: SceneKind, heavy: Boolean, isDay: Boolean, time: Float) {
    val w = size.width
    val h = size.height
    val m = min(w, h)

    // вспышка молнии нужна заранее: она подсвечивает и небо, и облака
    val thunderCycle = time % 6f
    val thunderIdx = (time / 6f).toInt()
    val flash = if (kind == SceneKind.Thunder) when {
        thunderCycle < 0.10f -> 0.9f
        thunderCycle in 0.22f..0.32f -> 0.5f
        else -> 0f
    } else 0f

    // небо
    val sky = skyColors(kind, isDay)
    drawRect(Brush.verticalGradient(listOf(sky.first, sky.second)), size = size)

    val clearish = kind == SceneKind.Clear || kind == SceneKind.PartlyCloudy

    // звёзды: мерцание, у самых крупных лучики
    if (clearish && !isDay) {
        for (i in 0 until 55) {
            val tw = 0.5f + 0.5f * sin(time * (1f + rnd(i, 3) * 2f) + rnd(i, 4) * 6.28f)
            val p = Offset(rnd(i, 1) * w, rnd(i, 2) * h * 0.65f)
            val r = (0.6f + rnd(i, 5) * 1.4f).dp.toPx()
            drawCircle(Color.White.copy(alpha = 0.25f + 0.65f * tw), r, p)
            if (rnd(i, 6) > 0.86f) {
                val l = r * 3.2f * (0.6f + tw)
                val col = Color.White.copy(alpha = 0.35f * tw)
                drawLine(col, Offset(p.x - l, p.y), Offset(p.x + l, p.y), 0.8.dp.toPx(), cap = StrokeCap.Round)
                drawLine(col, Offset(p.x, p.y - l), Offset(p.x, p.y + l), 0.8.dp.toPx(), cap = StrokeCap.Round)
            }
        }
    }

    // солнце
    if (clearish && isDay) drawSun(w, h, m, time)

    // луна
    if (clearish && !isDay) {
        val c = Offset(w * 0.74f, h * 0.25f)
        val r = m * 0.09f
        val pulse = 1f + 0.03f * sin(time * 0.9f)
        drawCircle(
            Brush.radialGradient(
                listOf(Color(0xFFDCE6FF).copy(alpha = 0.55f), Color.Transparent),
                center = c,
                radius = r * 3.6f * pulse
            ),
            radius = r * 3.6f * pulse,
            center = c
        )
        drawCircle(
            Brush.radialGradient(
                listOf(Color(0xFFFFFFF0), Color(0xFFF5F3CE), Color(0xFFD8D3A0)),
                center = Offset(c.x - r * 0.25f, c.y - r * 0.25f),
                radius = r * 1.3f
            ),
            r, c
        )
        val cover = lerp(sky.first, sky.second, (c.y / h).coerceIn(0f, 1f))
        drawCircle(cover, r * 0.86f, Offset(c.x + r * 0.50f, c.y - r * 0.12f))
    }

    // тёмная пелена под низкой облачностью
    if (kind == SceneKind.Rain || kind == SceneKind.Thunder || kind == SceneKind.Cloudy) {
        drawRect(
            Brush.verticalGradient(
                listOf(Color.Black.copy(alpha = 0.28f), Color.Transparent),
                startY = 0f,
                endY = h * 0.55f
            ),
            size = Size(w, h * 0.55f)
        )
    }

    // облака: два прохода (дальние, затем ближние), разная скорость и размер создают глубину
    val cloudCount = when (kind) {
        SceneKind.Clear -> 1
        SceneKind.PartlyCloudy -> 4
        SceneKind.Cloudy -> 8
        SceneKind.Rain, SceneKind.Thunder -> 8
        SceneKind.Snow -> 6
        SceneKind.Fog -> 3
    }
    val cc = tint(cloudColor(kind, isDay), Color.White, flash * 0.55f)
    for (pass in 0..1) {
        for (i in 0 until cloudCount) {
            val depth = rnd(i, 13)
            if ((depth >= 0.5f) != (pass == 1)) continue
            val speed = 0.006f + depth * 0.018f
            val x = ((rnd(i, 10) + time * speed) % 1.4f - 0.2f) * w
            val bob = sin(time * 0.35f + i * 1.7f) * m * 0.012f
            val y = h * (0.07f + rnd(i, 12) * 0.32f) + bob
            val s = m * (0.10f + depth * 0.13f)
            val shade = 0.82f + 0.18f * depth
            drawCloud(x, y, s, cc.copy(alpha = cc.alpha * shade))
        }
    }

    // туман: слои полос с мягкими краями
    if (kind == SceneKind.Fog) {
        for (i in 0 until 6) {
            val off = sin(time * (0.15f + i * 0.03f) + i) * w * 0.12f
            val x = -w * 0.25f + off
            val bw = w * 1.5f
            drawRoundRect(
                Brush.horizontalGradient(
                    listOf(Color.Transparent, Color.White.copy(alpha = 0.26f), Color.Transparent),
                    startX = x,
                    endX = x + bw
                ),
                Offset(x, h * (0.22f + i * 0.12f)),
                Size(bw, h * 0.11f),
                CornerRadius(h * 0.055f)
            )
        }
    }

    // дождь и гроза: три слоя глубины, косой ветер, брызги и круги на земле
    if (kind == SceneKind.Rain || kind == SceneKind.Thunder) {
        val groundY = h * 0.95f
        val slant = 0.22f
        val perLayer = if (heavy) intArrayOf(70, 55, 40) else intArrayOf(36, 28, 20)
        for (layer in 0..2) {
            val depth = (layer + 1) / 3f
            for (i in 0 until perLayer[layer]) {
                val id = i + layer * 300
                val speed = (0.70f + depth * 0.90f) * (0.90f + rnd(id, 21) * 0.30f)
                val p = (rnd(id, 22) + time * speed) % 1f
                val yy = p * (h * 1.1f) - h * 0.05f
                val x = rnd(id, 20) * w * 1.4f - yy * slant
                val len = h * (0.04f + 0.06f * depth) * (0.8f + rnd(id, 23) * 0.4f)
                val dropA = 0.12f + 0.38f * depth * (0.7f + 0.3f * rnd(id, 24))
                val tail = Offset(x, yy)
                val head = Offset(x - len * slant, yy + len)
                // капля: полупрозрачный хвост, яркая «головка» с бликом
                drawLine(
                    Brush.linearGradient(
                        listOf(Color.Transparent, Color(0xFFBFE2FF).copy(alpha = dropA)),
                        start = tail,
                        end = head
                    ),
                    tail,
                    head,
                    (0.6f + depth * 1.3f).dp.toPx(),
                    cap = StrokeCap.Round
                )
                drawCircle(
                    Color(0xFFEAF6FF).copy(alpha = (dropA * 1.4f).coerceAtMost(0.9f)),
                    (0.5f + depth * 0.9f).dp.toPx(),
                    head
                )
            }
        }
        // влажная земля
        drawRect(
            Brush.verticalGradient(
                listOf(Color.Transparent, Color(0xFF9FD0FF).copy(alpha = 0.18f)),
                startY = h * 0.84f,
                endY = h
            ),
            Offset(0f, h * 0.84f),
            Size(w, h * 0.16f)
        )
        // круги от капель и разлетающиеся брызги
        val splashes = if (heavy) 22 else 14
        for (j in 0 until splashes) {
            val q = (time * 1.1f + rnd(j, 25)) % 1f
            val sx = rnd(j, 26) * w
            val rw = q * 22.dp.toPx()
            drawOval(
                Color(0xFFBFE2FF).copy(alpha = (1f - q) * 0.50f),
                Offset(sx - rw, groundY - rw * 0.3f),
                Size(rw * 2f, rw * 0.6f),
                style = Stroke(1.2.dp.toPx())
            )
            if (q < 0.4f) {
                val u = q / 0.4f
                for (k in -1..1) {
                    val px = sx + k * u * 14.dp.toPx()
                    val py = groundY - sin(u * PI.toFloat()) * 9.dp.toPx() * (1f - 0.2f * (k * k))
                    drawCircle(Color(0xFFDFF1FF).copy(alpha = (1f - u) * 0.65f), 1.1.dp.toPx(), Offset(px, py))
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

    // снег: три слоя глубины, ветер, мягкое свечение и узорчатые крупные снежинки, сугробы
    if (kind == SceneKind.Snow) {
        val perLayer = intArrayOf(34, 26, 16)
        for (layer in 0..2) {
            val depth = (layer + 1) / 3f
            for (i in 0 until perLayer[layer]) {
                val id = i + layer * 300
                val sp = 0.035f + depth * 0.095f + rnd(id, 31) * 0.035f
                val yy = ((rnd(id, 32) + time * sp) % 1f) * (h * 1.05f) - h * 0.025f
                val sway = sin(time * (0.5f + rnd(id, 33) * 0.8f) + rnd(id, 34) * 6.28f) * (8f + 20f * depth).dp.toPx()
                val drift = time * w * 0.010f * depth
                val x = ((rnd(id, 30) * w + drift) % w) + sway
                val r = (0.7f + depth * 2.4f * (0.6f + 0.4f * rnd(id, 36))).dp.toPx()
                val a = 0.45f + 0.5f * rnd(id, 35)
                val pos = Offset(x, yy)
                drawCircle(Color.White.copy(alpha = 0.10f * a), r * 2.4f, pos)
                drawCircle(Color.White.copy(alpha = a), r, pos)
                drawCircle(Color.White.copy(alpha = 0.55f * a), r * 0.45f, Offset(pos.x - r * 0.25f, pos.y - r * 0.25f))
                if (layer >= 1 && r > 1.7.dp.toPx()) {
                    val rot = time * 30f * (rnd(id, 37) - 0.5f)
                    rotate(rot, pos) {
                        val l = r * 2.1f
                        for (k in 0 until 3) {
                            val ang = k * PI.toFloat() / 3f
                            drawLine(
                                Color.White.copy(alpha = 0.75f),
                                Offset(pos.x - cos(ang) * l, pos.y - sin(ang) * l),
                                Offset(pos.x + cos(ang) * l, pos.y + sin(ang) * l),
                                1.dp.toPx(),
                                cap = StrokeCap.Round
                            )
                        }
                    }
                }
            }
        }
        // сугробы: дальний голубоватый и ближний белый
        drawOval(
            Brush.verticalGradient(
                listOf(Color(0xFFD7E4F2).copy(alpha = 0.90f), Color(0xFFB4C8DC).copy(alpha = 0.90f)),
                startY = h * 0.88f,
                endY = h * 1.15f
            ),
            Offset(-w * 0.2f, h * 0.88f),
            Size(w * 0.9f, h * 0.34f)
        )
        drawOval(
            Brush.verticalGradient(
                listOf(Color.White.copy(alpha = 0.96f), Color(0xFFDCE8F4).copy(alpha = 0.96f)),
                startY = h * 0.93f,
                endY = h * 1.20f
            ),
            Offset(w * 0.15f, h * 0.93f),
            Size(w * 1.1f, h * 0.30f)
        )
        drawOval(
            Color.White.copy(alpha = 0.55f),
            Offset(w * 0.15f, h * 0.93f),
            Size(w * 1.1f, h * 0.30f),
            style = Stroke(1.4.dp.toPx())
        )
        for (i in 0 until 8) {
            val tw = 0.5f + 0.5f * sin(time * (1.5f + rnd(i, 38)) + rnd(i, 39) * 6.28f)
            drawCircle(
                Color.White.copy(alpha = 0.7f * tw),
                1.1.dp.toPx(),
                Offset(rnd(i, 40) * w, h * (0.95f + rnd(i, 41) * 0.04f))
            )
        }
    }

    // молния: свечение, основной разряд и боковая ветка
    if (kind == SceneKind.Thunder && flash > 0f) {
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
        drawPath(bolt, Color(0xFFB9A8FF).copy(alpha = 0.35f), style = round(16.dp.toPx()))
        drawPath(bolt, Color(0xFFFFF3B0).copy(alpha = 0.60f), style = round(8.dp.toPx()))
        drawPath(bolt, Color.White, style = round(3.dp.toPx()))
        drawPath(branch, Color(0xFFFFF3B0).copy(alpha = 0.55f), style = round(5.dp.toPx()))
        drawPath(branch, Color.White, style = round(1.8.dp.toPx()))
    }
}
