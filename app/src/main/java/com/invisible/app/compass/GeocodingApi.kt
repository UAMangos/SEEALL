package com.invisible.app.compass

import com.google.gson.annotations.SerializedName
import retrofit2.http.GET
import retrofit2.http.Headers
import retrofit2.http.Query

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
}

interface OverpassApi {
    @Headers("User-Agent: SEEALL-App/1.0 (com.invisible.app)")
    @GET("interpreter")
    suspend fun citiesInArea(@Query("data") data: String): OverpassResponse
}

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
    val city: String? = null,
    val town: String? = null,
    val village: String? = null,
    val country: String? = null,
    @SerializedName("country_code") val countryCode: String? = null
)

data class OverpassResponse(
    val elements: List<OverpassElement> = emptyList()
)

data class OverpassElement(
    val id: Long = 0,
    val lat: Double? = null,
    val lon: Double? = null,
    val tags: Map<String, String>? = null
)
