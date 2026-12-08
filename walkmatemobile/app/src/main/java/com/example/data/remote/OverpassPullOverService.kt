package com.example.data.remote

import com.example.domain.model.PullOverSpot
import com.example.domain.model.PullOverTier
import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.Field
import retrofit2.http.FormUrlEncoded
import retrofit2.http.POST
import retrofit2.http.Url
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

@JsonClass(generateAdapter = true)
data class OverpassResponse(
    @Json(name = "elements") val elements: List<OverpassElement> = emptyList()
)

@JsonClass(generateAdapter = true)
data class OverpassElement(
    @Json(name = "type") val type: String = "",
    @Json(name = "id") val id: Long = 0L,
    @Json(name = "lat") val lat: Double? = null,
    @Json(name = "lon") val lon: Double? = null,
    @Json(name = "center") val center: OverpassCenter? = null,
    @Json(name = "tags") val tags: Map<String, String>? = null
)

@JsonClass(generateAdapter = true)
data class OverpassCenter(
    @Json(name = "lat") val lat: Double,
    @Json(name = "lon") val lon: Double
)

interface OverpassApi {
    @FormUrlEncoded
    @POST
    suspend fun queryOverpass(
        @Url url: String,
        @Field("data") query: String
    ): OverpassResponse
}

class OverpassPullOverService {

    companion object {
        private val ENDPOINTS = listOf(
            "https://overpass-api.de/api/interpreter",
            "https://lz4.overpass-api.de/api/interpreter",
            "https://overpass.kumi.systems/api/interpreter"
        )
        const val MAX_RADIUS_METERS = 1000
    }

    private val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            val request = chain.request().newBuilder()
                .header("User-Agent", "WakeMateAndroid/1.0 (+https://wakemate.app)")
                .header("Accept", "application/json")
                .build()
            chain.proceed(request)
        }
        .build()

    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val api: OverpassApi = Retrofit.Builder()
        .baseUrl("https://overpass-api.de/")
        .client(okHttpClient)
        .addConverterFactory(MoshiConverterFactory.create(moshi))
        .build()
        .create(OverpassApi::class.java)

    /**
     * Queries Overpass API within 1 km max for safe pull-over locations:
     * highway=rest_area, highway=services, highway=layby, amenity=fuel, amenity=parking, leisure=park.
     * Classifies up to 3 color-coded tier spots (Green Near, Amber Medium, Blue Up to 1 km).
     */
    suspend fun fetchPullOverSpots(lat: Double, lng: Double): Result<List<PullOverSpot>> =
        withContext(Dispatchers.IO) {
            var lastError: Throwable? = null
            var response: OverpassResponse? = null
            for (radius in listOf(MAX_RADIUS_METERS, 3000)) {
                val query = buildOverpassQuery(lat, lng, radius)
                for (endpoint in ENDPOINTS) {
                    val attempt = runCatching { api.queryOverpass(endpoint, query) }
                    if (attempt.isSuccess) {
                        val candidate = attempt.getOrNull()
                        if (candidate != null && candidate.elements.isNotEmpty()) {
                            response = candidate
                            break
                        }
                    } else {
                        lastError = attempt.exceptionOrNull()
                    }
                }
                if (response != null) break
            }

            if (response == null) {
                return@withContext Result.success(emptyList())
            }

            val rawSpots = response.elements.mapNotNull { el ->
                val sLat = el.lat ?: el.center?.lat ?: return@mapNotNull null
                val sLng = el.lon ?: el.center?.lon ?: return@mapNotNull null
                val dist = haversineMeters(lat, lng, sLat, sLng)
                if (dist > 3000) return@mapNotNull null

                val tags = el.tags.orEmpty()
                val category = resolveCategory(tags)
                val displayName = tags["name"]
                    ?: tags["brand"]
                    ?: tags["operator"]
                    ?: category

                Triple(
                    "${el.type}_${el.id}",
                    Pair(displayName, category),
                    Triple(sLat, sLng, dist)
                )
            }.sortedBy { it.third.third }

            // Deduplicate spots within 35 meters of an already accepted closer spot
            val deduped = mutableListOf<Triple<String, Pair<String, String>, Triple<Double, Double, Int>>>()
            for (candidate in rawSpots) {
                val tooClose = deduped.any { existing ->
                    haversineMeters(
                        existing.third.first,
                        existing.third.second,
                        candidate.third.first,
                        candidate.third.second
                    ) < 35
                }
                if (!tooClose) deduped.add(candidate)
            }

            Result.success(assignThreeTiers(deduped))
        }

    private fun assignThreeTiers(
        sorted: List<Triple<String, Pair<String, String>, Triple<Double, Double, Int>>>
    ): List<PullOverSpot> {
        if (sorted.isEmpty()) return emptyList()

        val picked: List<Pair<Triple<String, Pair<String, String>, Triple<Double, Double, Int>>, PullOverTier>> =
            when (sorted.size) {
                1 -> listOf(sorted[0] to PullOverTier.NEAR)
                2 -> listOf(sorted[0] to PullOverTier.NEAR, sorted[1] to PullOverTier.MEDIUM)
                else -> listOf(
                    sorted.first() to PullOverTier.NEAR,
                    sorted[sorted.size / 2] to PullOverTier.MEDIUM,
                    sorted.last() to PullOverTier.FAR
                )
            }

        return picked.map { (item, tier) ->
            PullOverSpot(
                id = item.first,
                name = item.second.first,
                category = item.second.second,
                lat = item.third.first,
                lng = item.third.second,
                distanceMeters = item.third.third,
                tier = tier
            )
        }
    }

    private fun buildOverpassQuery(lat: Double, lng: Double, radiusMeters: Int): String {
        val around = String.format(Locale.US, "around:%d,%.6f,%.6f", radiusMeters, lat, lng)
        return """
            [out:json][timeout:10];
            (
              nwr["highway"~"^(rest_area|services|layby)$"]($around);
              nwr["amenity"~"^(fuel|parking)$"]($around);
              nwr["leisure"="park"]($around);
            );
            out center 40;
        """.trimIndent()
    }

    private fun resolveCategory(tags: Map<String, String>): String {
        return when {
            tags["highway"] == "rest_area" -> "Rest Area"
            tags["highway"] == "services" -> "Highway Services"
            tags["highway"] == "layby" -> "Roadside Lay-by"
            tags["amenity"] == "fuel" -> "Fuel Station"
            tags["amenity"] == "parking" -> "Safe Parking"
            tags["leisure"] == "park" -> "Park & Pull-Over"
            else -> "Pull-Over Spot"
        }
    }

    fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Int {
        val r = 6371000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLon / 2) * sin(dLon / 2)
        val c = 2 * atan2(sqrt(a), sqrt(1 - a))
        return (r * c).roundToInt()
    }
}
