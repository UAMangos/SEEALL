package com.invisible.app.compass

import com.google.gson.annotations.SerializedName
import retrofit2.http.GET
import retrofit2.http.Headers
import retrofit2.http.Query
import retrofit2.http.Url

interface GeocodingApi {
    @Headers("User-Agent: SEEALL-App/1.0 (com.invisible.app)")
    @GET("search")
    suspend fun search(
        @Query("q") query: String,
        @Query("format") format: String = "json",
        @Query("addressdetails") addressDetails: Int = 1,
        @Query("limit") limit: Int = 10,
        @Query("accept-language") language: String = "ru,en"
    ): List<NominatimPlace>

    /** Обратный геокодинг до уровня области (zoom=5): нужен, чтобы подписать одноимённые города. */
    @Headers("User-Agent: SEEALL-App/1.0 (com.invisible.app)")
    @GET("reverse")
    suspend fun reverse(
        @Query("lat") lat: Double,
        @Query("lon") lon: Double,
        @Query("format") format: String = "jsonv2",
        @Query("zoom") zoom: Int = 5,
        @Query("addressdetails") addressDetails: Int = 1,
        @Query("accept-language") language: String = "ru"
    ): NominatimReverse
}

data class NominatimReverse(val address: NominatimAddress? = null)

interface OverpassApi {
    /** [url] - полный адрес интерпретатора (основной сервер или зеркало). */
    @Headers("User-Agent: SEEALL-App/1.0 (com.invisible.app)")
    @GET
    suspend fun query(@Url url: String, @Query("data") data: String): OverpassResponse
}

/** Open-Meteo Geocoding: бесплатный поиск мест без ключа, годится для подсказок при вводе. */
interface OpenMeteoGeoApi {
    @Headers("User-Agent: SEEALL-App/1.0 (com.invisible.app)")
    @GET("v1/search")
    suspend fun search(
        @Query("name") name: String,
        @Query("count") count: Int = 20,
        @Query("language") language: String = "ru",
        @Query("format") format: String = "json"
    ): OpenMeteoResponse
}

data class OpenMeteoResponse(val results: List<OpenMeteoPlace>? = null)

data class OpenMeteoPlace(
    val id: Long? = null,
    val name: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    @SerializedName("feature_code") val featureCode: String? = null,
    @SerializedName("country_code") val countryCode: String? = null,
    val country: String? = null,
    val admin1: String? = null,
    val timezone: String? = null,
    val population: Long? = null
)

data class NominatimPlace(
    @SerializedName("place_id") val id: Long,
    @SerializedName("display_name") val displayName: String,
    val lat: String,
    val lon: String,
    val type: String? = null,
    @SerializedName("class") val category: String? = null,
    val addresstype: String? = null,
    val address: NominatimAddress? = null
)

data class NominatimAddress(
    val state: String? = null,
    val region: String? = null,
    @SerializedName("state_district") val stateDistrict: String? = null,
    val county: String? = null,
    val city: String? = null,
    val town: String? = null,
    val village: String? = null,
    val country: String? = null,
    @SerializedName("country_code") val countryCode: String? = null
)

data class OverpassResponse(
    val elements: List<OverpassElement> = emptyList(),
    /** Сообщение сервера о сбое (например, превышено время): при пустом списке это ошибка, а не «городов нет». */
    val remark: String? = null
)

data class OverpassElement(
    val id: Long = 0,
    val lat: Double? = null,
    val lon: Double? = null,
    val tags: Map<String, String>? = null
)
