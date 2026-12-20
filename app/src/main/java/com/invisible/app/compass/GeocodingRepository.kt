package com.invisible.app.compass

import android.content.Context
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import okhttp3.OkHttpClient
import kotlinx.coroutines.CancellationException
import java.io.File
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Поиск городов и стран: Nominatim (OpenStreetMap) для произвольного поиска и Overpass API
 * для списка городов выбранной страны. Результаты кэшируются в памяти и на диске
 * (JSON-файл в filesDir) с LRU-лимитом.
 */
class GeocodingRepository(context: Context) {

    private val appContext = context.applicationContext
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .callTimeout(40, TimeUnit.SECONDS)
        .build()

    private val api: GeocodingApi = Retrofit.Builder()
        .baseUrl("https://nominatim.openstreetmap.org/")
        .client(client)
        .addConverterFactory(GsonConverterFactory.create())
        .build()
        .create(GeocodingApi::class.java)

    private val overpass: OverpassApi = Retrofit.Builder()
        .baseUrl("https://overpass-api.de/api/")
        .client(client)
        .addConverterFactory(GsonConverterFactory.create())
        .build()
        .create(OverpassApi::class.java)

    private val gson = Gson()
    private val cacheFile = File(appContext.filesDir, "geo_cache_v3.json")
    private val lock = Any()

    /** LRU-кэш: ключ запроса -> запись. Порядок в LinkedHashMap = порядок использования. */
    private val entries = LinkedHashMap<String, CacheEntry>()
    private var loaded = false

    suspend fun search(query: String): List<Place> = withContext(Dispatchers.IO) {
        val key = normalizeKey(query)
        if (key.isEmpty()) return@withContext emptyList()

        synchronized(lock) {
            ensureLoaded()
            val cached = entries.remove(key)
            if (cached != null && !cached.expired()) {
                entries[key] = cached // наверх (самый свежий)
                return@withContext cached.places.map { it.toPlace() }
            }
        }

        try {
            val raw = api.search(query)
            // Заливы, проливы и прочие водные объекты (например, «Донегал-Бэй») имеют центр в океане: отбрасываем их,
            // если среди результатов есть что-то на суше.
            val land = raw.filterNot { it.category in WATER_CLASSES }
            val places = (if (land.isNotEmpty()) land else raw).map { it.toPlace() }
            cacheLocked(key, places)
            places
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e.printStackTrace()
            emptyList()
        }
    }

    /**
     * Список крупнейших городов страны по её ISO-коду (например, "UA") через Overpass API.
     * Сортировка по населению (если тег population заполнен).
     */
    suspend fun citiesInCountry(countryCode: String, limit: Int = 60): List<Place> = withContext(Dispatchers.IO) {
        val code = countryCode.trim().uppercase(Locale.ROOT)
        if (code.length !in 2..3 || code.any { !it.isLetter() }) return@withContext emptyList()
        val key = "country:$code"

        synchronized(lock) {
            ensureLoaded()
            val cached = entries.remove(key)
            if (cached != null && !cached.expired()) {
                entries[key] = cached
                return@withContext cached.places.map { it.toPlace() }
            }
        }

        try {
            val query = "[out:json][timeout:25];" +
                "area[\"ISO3166-1\"=\"$code\"][admin_level=2]->.a;" +
                "node[\"place\"~\"city|town|village\"](area.a);" +
                "out body 600;"
            val elements = overpass.citiesInArea(query).elements
            val parsed = elements.mapNotNull { el ->
                val t = el.tags ?: return@mapNotNull null
                val lat = el.lat ?: return@mapNotNull null
                val lon = el.lon ?: return@mapNotNull null
                val ru = t["name:ru"]?.takeIf { it.isNotBlank() } ?: t["name"]?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val en = t["name:en"]?.takeIf { it.isNotBlank() } ?: t["name"]?.takeIf { it.isNotBlank() } ?: ru
                val population = t["population"]?.filter { it.isDigit() }?.toLongOrNull() ?: 0L
                val placeType = t["place"] ?: ""
                Triple(Place(ru, en, lat, lon, "", false, null, code), population, placeType)
            }
            // Сначала города, потом крупные по населению
            val places = parsed
                .sortedWith(
                    compareByDescending<Triple<Place, Long, String>> { it.second }
                        .thenByDescending { if (it.third == "city") 2 else if (it.third == "town") 1 else 0 }
                        .thenBy { it.first.ru }
                )
                .take(limit)
                .map { it.first }
            cacheLocked(key, places)
            places
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e.printStackTrace()
            emptyList()
        }
    }

    private fun cacheLocked(key: String, places: List<Place>) {
        synchronized(lock) {
            ensureLoaded()
            entries.remove(key)
            entries[key] = CacheEntry(key, System.currentTimeMillis(), places.map { CachedPlace.from(it) })
            trimAndPersistLocked()
        }
    }

    private fun normalizeKey(query: String): String = query.trim().lowercase(Locale.ROOT)

    private fun ensureLoaded() {
        if (loaded) return
        loaded = true
        if (!cacheFile.exists()) return
        try {
            val file = gson.fromJson(cacheFile.readText(), CacheFile::class.java) ?: return
            // другая версия формата: просто начинаем с чистого кэша, переименовывать файл не нужно
            if (file.version != CACHE_VERSION) {
                cacheFile.delete()
                return
            }
            for (e in file.entries) {
                if (!e.expired()) entries[e.key] = e
            }
            while (entries.size > MAX_ENTRIES) {
                val it = entries.entries.iterator()
                it.next()
                it.remove()
            }
        } catch (e: Exception) {
            entries.clear()
            cacheFile.delete()
        }
    }

    /**
     * Ограничивает число записей и размер файла (вытесняются самые старые) и пишет файл. Кэш сериализуется один раз:
     * если он больше лимита, по среднему размеру записи считаем, сколько убрать, и сериализуем ещё раз.
     */
    private fun trimAndPersistLocked() {
        try {
            while (entries.size > MAX_ENTRIES) dropOldest()
            var json = gson.toJson(CacheFile(CACHE_VERSION, entries.values.toList()))
            var bytes = json.toByteArray(Charsets.UTF_8).size
            if (bytes > MAX_BYTES && entries.size > 1) {
                val avg = bytes / entries.size
                val drop = ((bytes - MAX_BYTES) / avg + 1).coerceAtMost((entries.size - 1).toLong()).toInt()
                repeat(drop) { dropOldest() }
                json = gson.toJson(CacheFile(CACHE_VERSION, entries.values.toList()))
            }
            val tmp = File(cacheFile.parentFile, cacheFile.name + ".tmp")
            tmp.writeText(json)
            if (cacheFile.exists()) cacheFile.delete()
            tmp.renameTo(cacheFile)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun dropOldest() {
        val it = entries.entries.iterator()
        if (it.hasNext()) {
            it.next()
            it.remove()
        }
    }

    private fun NominatimPlace.toPlace(): Place {
        val parts = displayName.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        val name = parts.firstOrNull() ?: displayName
        val addr = address
        val isCountry = type == "country" || addresstype == "country"
        val country = addr?.country
        val tzId = if (isCountry) timeZoneForCountry(country) else ""
        return Place(
            ru = name,
            en = name,
            lat = lat.toDoubleOrNull() ?: 0.0,
            lon = lon.toDoubleOrNull() ?: 0.0,
            tzId = tzId,
            isCountry = isCountry,
            countryName = country,
            countryCode = addr?.countryCode
        )
    }

    private fun timeZoneForCountry(country: String?): String {
        return when (country?.lowercase(Locale.ROOT)) {
            "россия", "russia" -> "Europe/Moscow"
            "украина", "ukraine" -> "Europe/Kyiv"
            "беларусь", "belarus" -> "Europe/Minsk"
            "казахстан", "kazakhstan" -> "Asia/Almaty"
            "сша", "united states" -> "America/New_York"
            "канада", "canada" -> "America/Toronto"
            "китай", "china" -> "Asia/Shanghai"
            "япония", "japan" -> "Asia/Tokyo"
            "австралия", "australia" -> "Australia/Sydney"
            "бразилия", "brazil" -> "America/Sao_Paulo"
            "индия", "india" -> "Asia/Kolkata"
            else -> ""
        }
    }

    private data class CacheFile(val version: Int = CACHE_VERSION, val entries: List<CacheEntry> = emptyList())

    private data class CacheEntry(
        val key: String = "",
        val ts: Long = 0L,
        val places: List<CachedPlace> = emptyList()
    ) {
        /** Запись старше [TTL_MS] считается устаревшей: город мог переименоваться, а ошибочный ответ - исправиться. */
        fun expired(): Boolean = System.currentTimeMillis() - ts > TTL_MS
    }

    private data class CachedPlace(
        val ru: String = "",
        val en: String = "",
        val lat: Double = 0.0,
        val lon: Double = 0.0,
        val tzId: String = "",
        val isCountry: Boolean = false,
        val countryName: String? = null,
        val countryCode: String? = null
    ) {
        fun toPlace(): Place = Place(ru, en, lat, lon, tzId, isCountry, countryName, countryCode)

        companion object {
            fun from(p: Place): CachedPlace = CachedPlace(
                ru = p.ru, en = p.en, lat = p.lat, lon = p.lon,
                tzId = p.tzId, isCountry = p.isCountry,
                countryName = p.countryName, countryCode = p.countryCode
            )
        }
    }

    companion object {
        private const val MAX_ENTRIES = 300
        private const val CACHE_VERSION = 1
        private const val TTL_MS = 30L * 24L * 60L * 60L * 1000L
        private val WATER_CLASSES = setOf("natural", "waterway", "water", "seamark", "marine")
        private const val MAX_BYTES = 1_000_000L // ~1 МБ на диске
    }
}
