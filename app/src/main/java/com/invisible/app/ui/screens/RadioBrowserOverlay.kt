package com.invisible.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val Amber = Color(0xFFFFB347)
private val Coral = Color(0xFFFF6B4A)
private val Cream = Color(0xFFFFE9C9)
private val Dim = Color(0xFF8B949E)

private val POPULAR: List<Pair<String, String>> = listOf(
    "UA" to "🇺🇦 Украина", "PL" to "🇵🇱 Польша", "DE" to "🇩🇪 Германия",
    "GB" to "🇬🇧 Британия", "US" to "🇺🇸 США", "JP" to "🇯🇵 Япония",
    "FR" to "🇫🇷 Франция", "IT" to "🇮🇹 Италия", "ES" to "🇪🇸 Испания",
    "CA" to "🇨🇦 Канада", "BR" to "🇧🇷 Бразилия", "TR" to "🇹🇷 Турция",
    "KR" to "🇰🇷 Корея", "AU" to "🇦🇺 Австралия",
)

/** Флаг по ISO-коду страны (региональные индикаторы Unicode); 🌍 для неверного кода. */
fun flagFor(code: String): String {
    val c = code.uppercase()
    if (c.length != 2 || c.any { it !in 'A'..'Z' }) return "🌍"
    val sb = StringBuilder(4)
    for (ch in c) sb.appendCodePoint(0x1F1E6 + (ch - 'A'))
    return sb.toString()
}

/**
 * Браузер станций Radio Browser: «Топ мира» по умолчанию, быстрый поиск, лента популярных стран,
 * выбор любой страны из /json/countries, «📍 Рядом» (прицел глобуса), «♥ Свои», подгрузка по 200.
 * Найденные станции передаются в [onResults] — глобус рисует их маркерами.
 */
@Composable
fun RadioBrowserOverlay(
    onDismiss: () -> Unit,
    onPlay: (RadioStation) -> Unit,
    favorites: List<RadioStation>,
    onToggleFavorite: (RadioStation) -> Unit,
    reticleLat: Double,
    reticleLon: Double,
    onResults: (List<RadioStation>) -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var countryCode by remember { mutableStateOf<String?>(null) }
    var showFav by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<List<RadioStation>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var loadingMore by remember { mutableStateOf(false) }
    var canMore by remember { mutableStateOf(false) }
    var pageOffset by remember { mutableIntStateOf(0) }
    var message by remember { mutableStateOf<String?>(null) }
    var hint by remember { mutableStateOf<String?>(null) }
    // точка прицела для сортировки по расстоянию (режим «Рядом»)
    var nearPoint by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    var showCountries by remember { mutableStateOf(false) }
    var searchJob by remember { mutableStateOf<Job?>(null) }

    fun sortNear(list: List<RadioStation>): List<RadioStation> {
        val np = nearPoint ?: return list
        return list.sortedBy { st ->
            val p = st.mapLatLon()
            if (p == null) Double.MAX_VALUE
            else RadioBrowserApi.distanceKm(np.first, np.second, p.first.toDouble(), p.second.toDouble())
        }
    }

    fun load(q: String, code: String?) {
        searchJob?.cancel() // устаревший ответ не должен перезаписать свежий
        loading = true
        loadingMore = false
        message = null
        searchJob = scope.launch {
            val raw = RadioBrowserApi.searchStations(
                query = q.trim().ifBlank { null },
                countryCode = code,
                offset = 0,
            )
            // одинаковые ключи в LazyColumn роняют приложение — убираем дубли
            results = sortNear(raw.distinctBy { it.id })
            pageOffset = RadioBrowserApi.PAGE
            canMore = raw.isNotEmpty()
            loading = false
            if (raw.isEmpty()) message = "Ничего не найдено (или нет интернета)."
        }
    }

    fun loadMore() {
        if (loadingMore || loading || !canMore || showFav) return
        val q = query
        val code = countryCode
        loadingMore = true
        scope.launch {
            val raw = RadioBrowserApi.searchStations(
                query = q.trim().ifBlank { null },
                countryCode = code,
                offset = pageOffset,
            )
            if (q == query && code == countryCode && !showFav) {
                val merged = (results + raw).distinctBy { it.id }
                canMore = raw.isNotEmpty() && merged.size > results.size
                results = merged
                pageOffset += RadioBrowserApi.PAGE
            }
            loadingMore = false
        }
    }

    // Загрузка: при открытии — «Топ мира»; дальше дебаунс поиска/смены страны
    LaunchedEffect(query, countryCode, showFav) {
        if (showFav) {
            searchJob?.cancel()
            loading = false
            loadingMore = false
            canMore = false
            message = null
            results = favorites
            return@LaunchedEffect
        }
        if (query.isNotEmpty()) delay(350)
        load(query, countryCode)
    }

    // «♥ Свои» обновляются сразу после добавления/удаления
    LaunchedEffect(favorites) {
        if (showFav) results = favorites
    }

    // Глобус рисует найденные станции маркерами
    LaunchedEffect(results) {
        if (!showFav) onResults(results)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0B0A09))
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "STATION DIRECTORY • RADIO BROWSER",
                color = Amber, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onDismiss) { Text("ЗАКРЫТЬ", color = Cream) }
        }

        BasicTextField(
            value = query,
            onValueChange = {
                query = it
                if (showFav) showFav = false
                hint = null
                nearPoint = null
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp)
                .height(40.dp),
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { if (!showFav) load(query, countryCode) }),
            textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
            decorationBox = { inner ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                        .background(Color(0x33FFFFFF), RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (query.isEmpty()) Text("Введите страну, город или название станции…", color = Dim)
                    inner()
                }
            },
        )

        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Chip("🌍 Топ мира", selected = !showFav && countryCode == null && query.isBlank()) {
                showFav = false; countryCode = null; query = ""; hint = null; nearPoint = null
            }
            Chip("♥ Свои (${favorites.size})", selected = showFav) {
                showFav = true; hint = null; nearPoint = null
            }
            Chip("📍 Рядом") {
                val near = RadioBrowserApi.nearestCountry(reticleLat, reticleLon)
                if (near != null) {
                    showFav = false
                    nearPoint = reticleLat to reticleLon
                    hint = "Рядом с прицелом: ${flagFor(near.code)} ${near.name}"
                    countryCode = near.code
                    query = ""
                } else {
                    message = "Нет координат прицела — вращайте глобус."
                }
            }
            Chip("🗺 Страна…") { showCountries = true }
            for ((code, label) in POPULAR) {
                Chip(label, selected = !showFav && countryCode == code) {
                    showFav = false; countryCode = code; query = ""; hint = null; nearPoint = null
                }
            }
        }

        hint?.let {
            Text(it, color = Amber, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp))
        }

        Spacer(Modifier.height(6.dp))

        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                loading -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.TopCenter) {
                    Text("Ищем станции…", color = Dim)
                }
                results.isEmpty() -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.TopCenter) {
                    Text(
                        message ?: if (showFav) "В «♥ Свои» пока пусто — нажмите ♡ у станции." else "Нет станций.",
                        color = if (message != null) Coral else Dim, fontSize = 12.sp,
                    )
                }
                else -> LazyColumn(Modifier.fillMaxSize()) {
                    items(results, key = { it.id }) { st ->
                        val fav = favorites.any { it.id == st.id }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onPlay(st) }
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(st.name, color = Color.White, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    listOfNotNull(
                                        st.locationText.ifBlank { null },
                                        st.bitrateText,
                                        if (st.isHttps) null else "http",
                                    ).joinToString(" · "),
                                    color = Dim, fontSize = 11.sp,
                                )
                            }
                            Text(
                                text = if (fav) "♥" else "♡",
                                color = if (fav) Coral else Color.White.copy(alpha = 0.5f),
                                fontSize = 20.sp,
                                modifier = Modifier
                                    .clickable { onToggleFavorite(st) }
                                    .padding(8.dp),
                            )
                        }
                    }
                    if (canMore && !showFav) {
                        item(key = "more") {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { loadMore() }
                                    .padding(vertical = 14.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    if (loadingMore) "Загружаем…" else "Загрузить ещё (+${RadioBrowserApi.PAGE})",
                                    color = Amber, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCountries) {
        CountryPickerDialog(
            onDismiss = { showCountries = false },
            onPick = { code ->
                showFav = false; countryCode = code; query = ""; hint = null; nearPoint = null
                showCountries = false
            },
        )
    }
}

@Composable
private fun Chip(label: String, selected: Boolean = false, onClick: () -> Unit) {
    val bg = if (selected) Amber.copy(alpha = 0.22f) else Color(0x33FFFFFF)
    Box(
        modifier = Modifier
            .clickable(onClick = onClick)
            .background(bg, RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Text(label, color = if (selected) Cream else Color.White.copy(alpha = 0.85f), fontSize = 12.sp)
    }
}

@Composable
private fun CountryPickerDialog(onDismiss: () -> Unit, onPick: (String) -> Unit) {
    var countries by remember { mutableStateOf<List<CountryInfo>>(emptyList()) }
    var filter by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        countries = RadioBrowserApi.countries()
    }
    // (страна, название на языке системы) — считаем один раз, не на каждую рекомпозицию
    val named = remember(countries) {
        countries.map { it to RadioBrowserApi.countryName(it.code).let { n -> if (n == it.code) it.name else n } }
            .sortedBy { it.second }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF15120F),
        confirmButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
        title = { Text("Страна (${named.size})", color = Amber) },
        text = {
            Column {
                BasicTextField(
                    value = filter,
                    onValueChange = { filter = it },
                    singleLine = true,
                    textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                        .background(Color(0x33FFFFFF), RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    decorationBox = { inner ->
                        Box {
                            if (filter.isEmpty()) Text("Найти страну…", color = Dim, fontSize = 13.sp)
                            inner()
                        }
                    },
                )
                if (named.isEmpty()) Text("Загрузка списка стран…", color = Dim, fontSize = 12.sp)
                LazyColumn(Modifier.height(320.dp)) {
                    items(
                        named.filter { (c, n) ->
                            n.contains(filter, true) || c.name.contains(filter, true) || c.code.contains(filter, true)
                        },
                        key = { it.first.code },
                    ) { (c, n) ->
                        Text(
                            "${flagFor(c.code)} $n (${c.code})",
                            color = Color.White,
                            fontSize = 13.sp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onPick(c.code) }
                                .padding(vertical = 6.dp),
                        )
                    }
                }
            }
        },
    )
}
