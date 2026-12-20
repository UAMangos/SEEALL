package com.invisible.app.compass

import android.content.Context
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import okhttp3.OkHttpClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.io.File
import java.util.Locale
import java.util.concurrent.TimeUnit

/** Список городов страны; [remoteFailed] - не удалось связаться с сервером (список может быть неполным). */
class CityList(val places: List<Place>, val remoteFailed: Boolean)

/**
 * Поиск мест для экрана «Планета»:
 *  - встроенный список (assets/planet_places.tsv): мгновенные подсказки без интернета;
 *  - Open-Meteo Geocoding: подсказки по мере набора на русском, украинском и английском;
 *  - Overpass API (с зеркалами): города выбранной страны;
 *  - Nominatim: запасной вариант, когда остальное не дало результата.
 * Удачные ответы кэшируются на диске (JSON-файл в filesDir) с LRU-лимитом; пустые ответы и ошибки не кэшируются.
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
        .client(
            client.newBuilder()
                .readTimeout(28, TimeUnit.SECONDS)
                .callTimeout(30, TimeUnit.SECONDS)
                .build()
        )
        .addConverterFactory(GsonConverterFactory.create())
        .build()
        .create(OverpassApi::class.java)

    private val openMeteo: OpenMeteoGeoApi = Retrofit.Builder()
        .baseUrl("https://geocoding-api.open-meteo.com/")
        .client(client)
        .addConverterFactory(GsonConverterFactory.create())
        .build()
        .create(OpenMeteoGeoApi::class.java)

    @Volatile private var index: PlaceIndex? = null
    private val omCache = object : LinkedHashMap<String, List<Place>>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<Place>>?): Boolean = size > 60
    }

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
            if (cached != null && !cached.expired() && cached.places.isNotEmpty()) {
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
            if (places.isNotEmpty()) cacheLocked(key, places)
            places
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e.printStackTrace()
            emptyList()
        }
    }

    // ---------- подсказки при вводе ----------

    private suspend fun ensureIndex(): PlaceIndex? {
        index?.let { return it }
        return withContext(Dispatchers.IO) {
            val loaded = runCatching {
                appContext.assets.open("planet_places.tsv").bufferedReader(Charsets.UTF_8).useLines { PlaceIndex.parse(it) }
            }.getOrNull()
            index = loaded
            loaded
        }
    }

    /** Мгновенные подсказки из встроенного списка. Если запрос - страна, ниже идут её города по алфавиту. */
    suspend fun suggestLocal(query: String): SuggestResult = withContext(Dispatchers.Default) {
        ensureIndex()?.suggest(query) ?: SuggestResult.EMPTY
    }

    /** Города страны из встроенного списка (без интернета), строго по алфавиту. */
    suspend fun localCitiesOf(country: Place): List<Place> = withContext(Dispatchers.Default) {
        ensureIndex()?.citiesOf(country) ?: emptyList()
    }

    /** Подсказки: встроенный список + интернет (Open-Meteo), без дублей. Для страны - её города по алфавиту. */
    suspend fun suggestRemote(query: String, local: SuggestResult): List<Place> = withContext(Dispatchers.IO) {
        val q = query.trim()
        val expanded = local.expanded
        if (expanded != null) {
            return@withContext listOf(expanded) + citiesOf(expanded).places
        }
        val remote: List<Place>? = try {
            openMeteoSearch(q, PlaceNames.detectLang(q))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        var merged = if (remote != null) PlaceNames.dedupe(local.places + remote) else local.places
        if (remote == null && merged.isEmpty()) merged = search(q) // запасной путь, только при сбое Open-Meteo
        merged.take(30)
    }

    private suspend fun openMeteoSearch(q: String, lang: String): List<Place> {
        val key = lang + "|" + PlaceNames.fold(q)
        synchronized(omCache) { omCache[key] }?.let { return it }
        val found = openMeteo.search(q, 20, lang).results.orEmpty().mapNotNull { it.toPlace() }
        if (found.isNotEmpty()) synchronized(omCache) { omCache[key] = found }
        return found
    }

    private fun OpenMeteoPlace.toPlace(): Place? {
        val fc = featureCode.orEmpty()
        val isCountry = fc == "PCLI"
        if (!isCountry && fc !in CITY_FEATURES) return null
        val n = name?.takeIf { it.isNotBlank() } ?: return null
        return Place(
            ru = n,
            en = n,
            lat = latitude ?: return null,
            lon = longitude ?: return null,
            tzId = timezone.orEmpty(),
            isCountry = isCountry,
            countryName = country,
            countryCode = countryCode,
            region = if (isCountry) null else cleanRegion(admin1, n)
        )
    }

    /** Область для подсказки: пусто, если совпадает с названием города (Москва, Киев и т.п.). */
    private fun cleanRegion(region: String?, cityName: String): String? {
        val r = region?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return if (PlaceNames.key(r) == PlaceNames.key(cityName)) null else r
    }

    /**
     * Все города страны по алфавиту: встроенный список + Overpass (с зеркалами), без дублей.
     * Если интернета нет, возвращается встроенная часть, а [CityList.remoteFailed] = true.
     */
    suspend fun citiesOf(country: Place): CityList = withContext(Dispatchers.IO) {
        val idx = ensureIndex()
        val local = idx?.citiesOf(country) ?: emptyList()
        val code = (country.countryCode?.takeIf { it.isNotBlank() } ?: idx?.codeOf(country))?.uppercase(Locale.ROOT)
        var remote: List<Place> = emptyList()
        var failed = false
        if (code != null) {
            val r = overpassCities(code, country.ru)
            remote = r.first
            failed = r.second
        } else {
            failed = local.isEmpty()
        }
        CityList(PlaceNames.alphabetical(PlaceNames.dedupe(local + remote)), failed)
    }

    /** Города и крупные посёлки (от 10 000 жителей) страны по её ISO-коду. Пара: список и признак сбоя. */
    private suspend fun overpassCities(countryCode: String, countryName: String): Pair<List<Place>, Boolean> {
        val code = countryCode.trim().uppercase(Locale.ROOT)
        if (code.length !in 2..3 || code.any { !it.isLetter() }) return Pair(emptyList(), false)
        val key = "country:$code"

        synchronized(lock) {
            ensureLoaded()
            val cached = entries.remove(key)
            if (cached != null && !cached.expired() && cached.places.isNotEmpty()) {
                entries[key] = cached
                return Pair(cached.places.map { it.toPlace() }, false)
            }
        }

        val query = "[out:json][timeout:25];" +
            "area[\"ISO3166-1\"=\"$code\"][admin_level=2]->.a;" +
            "(node[\"place\"=\"city\"](area.a);" +
            "node[\"place\"=\"town\"][\"population\"~\"^[0-9]{5,}$\"](area.a););" +
            "out body 900;"

        for (url in OVERPASS_URLS) {
            try {
                val resp = overpass.query(url, query)
                if (resp.elements.isEmpty() && !resp.remark.isNullOrBlank()) continue // сервер не успел: пробуем зеркало
                val places = resp.elements.mapNotNull { el ->
                    val t = el.tags ?: return@mapNotNull null
                    val lat = el.lat ?: return@mapNotNull null
                    val lon = el.lon ?: return@mapNotNull null
                    val ru = t["name:ru"]?.takeIf { it.isNotBlank() } ?: t["name"]?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    val en = t["name:en"]?.takeIf { it.isNotBlank() } ?: t["name"]?.takeIf { it.isNotBlank() } ?: ru
                    Place(ru, en, lat, lon, "", false, countryName, code)
                }
                if (places.isNotEmpty()) cacheLocked(key, places)
                return Pair(places, false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // следующее зеркало
            }
        }
        return Pair(emptyList(), true)
    }

    private val regionPrefs by lazy { appContext.getSharedPreferences("geo_regions", Context.MODE_PRIVATE) }

    /**
     * Дописывает область одноимённым городам списка (например, два «Новоселовка» в одной стране).
     * Запросы идут по одному, не чаще раза в секунду (правило Nominatim), не больше [MAX_REGION_LOOKUPS] за раз;
     * найденное запоминается на устройстве. После каждой найденной области вызывается [onUpdate] с новым списком.
     */
    suspend fun fillRegions(places: List<Place>, onUpdate: (List<Place>) -> Unit) = withContext(Dispatchers.IO) {
        val counts = places.filter { !it.isCountry }.groupingBy { PlaceNames.key(it.ru) }.eachCount()
        val need = places
            .filter { !it.isCountry && it.region.isNullOrBlank() && (counts[PlaceNames.key(it.ru)] ?: 0) > 1 }
            .take(MAX_REGION_LOOKUPS)
        if (need.isEmpty()) return@withContext
        var current = places
        var networkCalls = 0
        for (p in need) {
            val rk = String.format(Locale.US, "%.2f,%.2f", p.lat, p.lon)
            var region: String? = regionPrefs.getString(rk, null)
            if (region.isNullOrBlank()) {
                if (networkCalls > 0) delay(1100)
                networkCalls++
                region = try {
                    val a = api.reverse(p.lat, p.lon).address
                    cleanRegion(a?.state ?: a?.region ?: a?.stateDistrict ?: a?.county, p.ru)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    null
                }
                if (!region.isNullOrBlank()) regionPrefs.edit().putString(rk, region).apply()
            }
            if (!region.isNullOrBlank()) {
                val found = region
                current = current.map { if (it === p) it.withRegion(found) else it }
                onUpdate(current)
            }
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
            countryCode = addr?.countryCode,
            region = if (isCountry) null else cleanRegion(addr?.state ?: addr?.region ?: addr?.stateDistrict ?: addr?.county, name)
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
        val countryCode: String? = null,
        val region: String? = null
    ) {
        fun toPlace(): Place = Place(ru, en, lat, lon, tzId, isCountry, countryName, countryCode, region)

        companion object {
            fun from(p: Place): CachedPlace = CachedPlace(
                ru = p.ru, en = p.en, lat = p.lat, lon = p.lon,
                tzId = p.tzId, isCountry = p.isCountry,
                countryName = p.countryName, countryCode = p.countryCode, region = p.region
            )
        }
    }

    companion object {
        private const val MAX_ENTRIES = 300
        private const val MAX_REGION_LOOKUPS = 24
        private const val CACHE_VERSION = 3
        private const val TTL_MS = 30L * 24L * 60L * 60L * 1000L
        private val WATER_CLASSES = setOf("natural", "waterway", "water", "seamark", "marine")
        private val CITY_FEATURES = setOf("PPLC", "PPLA", "PPLA2", "PPLA3", "PPLA4", "PPLA5", "PPL", "PPLG", "PPLS", "PPLL")
        private val OVERPASS_URLS = listOf(
            "https://overpass-api.de/api/interpreter",
            "https://overpass.kumi.systems/api/interpreter",
            "https://overpass.private.coffee/api/interpreter"
        )
        private const val MAX_BYTES = 1_000_000L // ~1 МБ на диске
    }
}
