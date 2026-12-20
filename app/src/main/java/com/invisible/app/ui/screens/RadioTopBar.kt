package com.invisible.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Какой список листают плашка и кнопки: весь эфир или только избранное. */
enum class RadioListMode { AIR, FAV }

/** Строка выпадающего поиска: либо страна, либо станция (ровно одно из двух не null). */
class RadioSearchHit(val country: CountryInfo?, val station: RadioStation?)

/**
 * Верх экрана радио. Ряд 1: [← Назад] [поиск стран и станций] [♥]. Ряд 2: [🌍 Эфир | ♥ Избранное].
 * Под ними - выпадающий список результатов поиска.
 * Системные отступы сюда не добавляются: их один раз ставит родитель.
 */
@Composable
fun RadioTopBar(
    mode: RadioListMode,
    onModeChange: (RadioListMode) -> Unit,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    query: String,
    onQueryChange: (String) -> Unit,
    hits: List<RadioSearchHit>,
    searching: Boolean,
    searchFailed: Boolean,
    onPickHit: (RadioSearchHit) -> Unit,
    onSearchDone: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // ← Назад: в HOME при непустом поиске сначала очищает его (как системный Back)
            Box(
                Modifier
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(RadioGlass)
                    .border(1.dp, RadioGlassEdge, RoundedCornerShape(24.dp))
                    .semantics { contentDescription = "Назад" }
                    .clickable(role = Role.Button, onClick = onBack)
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center
            ) {
                Text("← Назад", color = RadioInk, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            }

            // поиск
            Row(
                Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(RadioGlass)
                    .border(1.dp, RadioGlassEdge, RoundedCornerShape(24.dp))
                    .padding(start = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("🔍", fontSize = 14.sp)
                Spacer(Modifier.width(8.dp))
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) {
                        Text("страна или станция", color = RadioDim, fontSize = 14.sp, maxLines = 1)
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        singleLine = true,
                        textStyle = TextStyle(color = RadioInk, fontSize = 15.sp),
                        cursorBrush = SolidColor(RadioCyan),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { onSearchDone() }),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (query.isNotEmpty()) {
                    Box(
                        Modifier
                            .size(48.dp)
                            .semantics { contentDescription = "Очистить поиск" }
                            .clickable(role = Role.Button) { onQueryChange("") },
                        contentAlignment = Alignment.Center
                    ) {
                        Text("✕", color = RadioDim, fontSize = 14.sp)
                    }
                } else {
                    Spacer(Modifier.width(12.dp))
                }
            }

            // ♥ текущая станция в избранное
            Box(
                Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(RadioGlass)
                    .border(1.dp, if (isFavorite) RadioPink.copy(alpha = 0.7f) else RadioGlassEdge, CircleShape)
                    .semantics { contentDescription = if (isFavorite) "Убрать из избранного" else "В избранное" }
                    .clickable(role = Role.Button, onClick = onToggleFavorite),
                contentAlignment = Alignment.Center
            ) {
                Text("♥", color = if (isFavorite) RadioPink else RadioDim, fontSize = 20.sp)
            }
        }

        Spacer(Modifier.size(8.dp))

        // 🌍 Эфир | ♥ Избранное
        Row(
            Modifier
                .align(Alignment.CenterHorizontally)
                .clip(RoundedCornerShape(24.dp))
                .background(RadioGlass)
                .border(1.dp, RadioGlassEdge, RoundedCornerShape(24.dp))
                .padding(3.dp)
        ) {
            ModeChip("🌍 Эфир", mode == RadioListMode.AIR) { onModeChange(RadioListMode.AIR) }
            ModeChip("♥ Избранное", mode == RadioListMode.FAV) { onModeChange(RadioListMode.FAV) }
        }

        // выпадающий список поиска
        val q = query.trim()
        if (q.length >= 2) {
            Spacer(Modifier.size(8.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color0A1224)
                    .border(1.dp, RadioGlassEdge, RoundedCornerShape(18.dp))
            ) {
                if (hits.isEmpty()) {
                    Text(
                        text = when {
                            searching -> "поиск…"
                            searchFailed -> "нет сети · не удалось выполнить поиск"
                            else -> "ничего не найдено"
                        },
                        color = if (!searching && searchFailed) RadioPink else RadioDim,
                        fontSize = 14.sp,
                        modifier = Modifier.padding(16.dp)
                    )
                } else {
                    LazyColumn {
                        items(hits) { hit -> HitRow(hit, onPickHit) }
                    }
                }
            }
        }
    }
}

private val Color0A1224 = androidx.compose.ui.graphics.Color(0xF20A1224)

@Composable
private fun ModeChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(21.dp))
            .background(if (selected) RadioCyan.copy(alpha = 0.18f) else androidx.compose.ui.graphics.Color.Transparent)
            .semantics {
                this.selected = selected
                role = Role.Tab
            }
            .clickable(role = Role.Tab, onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) RadioInk else RadioDim,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1
        )
    }
}

@Composable
private fun HitRow(hit: RadioSearchHit, onPick: (RadioSearchHit) -> Unit) {
    val c = hit.country
    val s = hit.station
    val title: String
    val sub: String
    if (c != null) {
        title = (radioFlag(c.code) + " " + RadioBrowserApi.countryName(c.code)).trim()
        sub = "страна · показать станции"
    } else if (s != null) {
        title = (radioFlag(s.countryCode) + " " + s.name).trim()
        sub = s.locationText.ifBlank { s.bitrateText }
    } else {
        return
    }
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button) { onPick(hit) }
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Text(title, color = RadioInk, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(sub, color = RadioDim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
