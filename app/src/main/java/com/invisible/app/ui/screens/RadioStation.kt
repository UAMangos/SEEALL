package com.invisible.app.ui.screens

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * Станция интернет-радио из Radio Browser (или пользовательская).
 * url_resolved обязан начинаться с http:// или https:// (https показывается первым).
 */
data class RadioStation(
    val name: String,
    val url: String,
    val country: String = "",
    val countryCode: String = "",
    val state: String = "",
    val bitrate: Int = 0,
    val lat: Double? = null,
    val lon: Double? = null,
    val uuid: String = "",
) {
    /** Стабильный ключ для «♥ Своих»: uuid, иначе url. */
    val id: String get() = uuid.ifBlank { url }

    val isHttps: Boolean get() = url.startsWith("https://")

    /** Частота FM, только если она написана в названии станции (например "Europa Plus 106.2"); иначе null. */
    val frequencyText: String? get() = parseFrequency(name)

    /** Город/регион для отображения (state — регион/область). */
    val locationText: String
        get() = listOfNotNull(country.ifBlank { null }, state.ifBlank { null })
            .joinToString(", ")

    /** "128 kbps" или "—". */
    val bitrateText: String get() = if (bitrate > 0) "$bitrate kbps" else "—"

    companion object {
        private val FREQ_RE = Regex("(?<![\\d.,])((?:8[7-9]|9\\d|10[0-8])[.,]\\d{1,2})(?!\\d)")

        /** "106.2 МГц" из текста названия или null. */
        fun parseFrequency(name: String): String? {
            val m = FREQ_RE.find(name) ?: return null
            return m.groupValues[1].replace(',', '.') + " МГц"
        }

        /** http:// и https:// (http проигрывается через network_security_config). */
        fun isValid(url: String?): Boolean =
            !url.isNullOrBlank() && (url.startsWith("https://") || url.startsWith("http://"))

        /** Плейлист-файл (.m3u/.pls), который MediaPlayer не умеет играть напрямую; .m3u8 (HLS) поддерживается. */
        fun isPlaylistUrl(url: String): Boolean {
            val path = url.substringBefore('#').substringBefore('?').lowercase(Locale.ROOT)
            return path.endsWith(".m3u") || path.endsWith(".pls")
        }

        /** Разбор массива станций Radio Browser (поле url_resolved). */
        fun fromJsonArray(raw: String?): List<RadioStation> {
            if (raw.isNullOrBlank()) return emptyList()
            return try {
                val arr = JSONArray(raw)
                val out = ArrayList<RadioStation>(arr.length())
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val url = o.optString("url_resolved").ifBlank { o.optString("url") }.trim()
                    if (!isValid(url) || isPlaylistUrl(url)) continue
                    val lat = o.optDouble("geo_lat", Double.NaN)
                    val lon = o.optDouble("geo_long", Double.NaN)
                    out.add(
                        RadioStation(
                            name = o.optString("name").ifBlank { "Без названия" }.trim(),
                            url = url,
                            country = o.optString("country"),
                            countryCode = o.optString("countrycode").trim().uppercase(Locale.ROOT),
                            state = o.optString("state"),
                            bitrate = o.optInt("bitrate", 0),
                            lat = if (lat.isNaN()) null else lat,
                            lon = if (lon.isNaN()) null else lon,
                            uuid = o.optString("stationuuid"),
                        )
                    )
                }
                out
            } catch (_: Exception) {
                emptyList()
            }
        }

        /** Разбор одной станции из JSON-объекта (для избранного). */
        fun fromJson(raw: String?): RadioStation? {
            if (raw.isNullOrBlank()) return null
            return try {
                val o = JSONObject(raw)
                val url = o.optString("url").trim()
                if (!isValid(url) || isPlaylistUrl(url)) return null
                RadioStation(
                    name = o.optString("name").ifBlank { "Без названия" }.trim(),
                    url = url,
                    country = o.optString("country"),
                    countryCode = o.optString("countrycode").trim().uppercase(Locale.ROOT),
                    state = o.optString("state"),
                    bitrate = o.optInt("bitrate", 0),
                    lat = o.optDouble("lat", Double.NaN).takeIf { !it.isNaN() },
                    lon = o.optDouble("lon", Double.NaN).takeIf { !it.isNaN() },
                    uuid = o.optString("uuid"),
                )
            } catch (_: Exception) {
                null
            }
        }

        /** Сохранение одной станции в JSON (для избранного). */
        fun toJson(s: RadioStation): String = JSONObject()
            .put("name", s.name)
            .put("url", s.url)
            .put("country", s.country)
            .put("countrycode", s.countryCode)
            .put("state", s.state)
            .put("bitrate", s.bitrate)
            .put("uuid", s.uuid)
            .also { o ->
                val la = s.lat
                val lo = s.lon
                if (la != null && la.isFinite()) o.put("lat", la)
                if (lo != null && lo.isFinite()) o.put("lon", lo)
            }
            .toString()

        fun arrayToJson(list: List<RadioStation>): String {
            val arr = JSONArray()
            for (s in list) arr.put(JSONObject(toJson(s)))
            return arr.toString()
        }

        fun jsonToArray(raw: String?): List<RadioStation> {
            if (raw.isNullOrBlank()) return emptyList()
            return try {
                val arr = JSONArray(raw)
                val out = ArrayList<RadioStation>(arr.length())
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { fromJson(it.toString())?.let { s -> out.add(s) } }
                }
                out
            } catch (_: Exception) {
                emptyList()
            }
        }
    }
}