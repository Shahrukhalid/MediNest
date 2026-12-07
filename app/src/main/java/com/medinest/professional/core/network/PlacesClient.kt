package com.medinest.professional.core.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Kinds of nearby places, mapped to Places API (New) types. */
enum class PlaceKind(val types: List<String>) {
    HOSPITAL(listOf("hospital")),
    PHARMACY(listOf("pharmacy", "drugstore")),
    DOCTOR(listOf("doctor")),
    LAB(listOf("medical_lab")),
}

/** A result as Google returns it. Held in memory only: never stored (Google Maps Platform terms). */
data class NearbyPlace(
    val id: String,
    val name: String,
    val address: String?,
    val lat: Double,
    val lng: Double,
    val distanceKm: Double,
    val openNow: Boolean?,
    val phone: String?,
    val mapsUri: String?,
    val type: String?,
)

class PlacesException(message: String, val invalidKey: Boolean = false) : IOException(message)

/**
 * Places API (New) Nearby Search. Sends only the search point, radius and place types: never patient data.
 * Field mask: Pro fields plus opening hours and phone (Enterprise SKU), so billing follows Google's Enterprise rate.
 */
class PlacesClient(
    private val client: OkHttpClient = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build(),
    private val endpoint: HttpUrl = "https://places.googleapis.com/v1/places:searchNearby".toHttpUrl(),
) {
    suspend fun nearby(key: String, lat: Double, lng: Double, radiusM: Double, kind: PlaceKind, max: Int = 20): List<NearbyPlace> = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("includedTypes", JSONArray(kind.types))
            .put("maxResultCount", max.coerceIn(1, 20))
            .put("rankPreference", "DISTANCE")
            .put("locationRestriction", JSONObject().put("circle", JSONObject()
                .put("center", JSONObject().put("latitude", lat).put("longitude", lng))
                .put("radius", radiusM.coerceIn(100.0, 50_000.0))))
        val req = Request.Builder().url(endpoint)
            .header("X-Goog-Api-Key", key)
            .header("X-Goog-FieldMask", FIELD_MASK)
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        val resp = try { client.newCall(req).execute() } catch (e: IOException) { throw PlacesException("Could not reach Google: ${e.message ?: "network error"}") }
        resp.use { r ->
            val text = r.body?.string().orEmpty()
            when {
                r.isSuccessful -> parse(text, lat, lng)
                r.code == 400 && text.contains("API key", ignoreCase = true) || r.code == 403 ->
                    throw PlacesException("Google rejected the API key. Check that Places API (New) is enabled and billing is on.", invalidKey = true)
                r.code == 429 -> throw PlacesException("Google's request limit was reached. Try again shortly.")
                else -> throw PlacesException("Google returned an error (${r.code}).")
            }
        }
    }

    companion object {
        const val FIELD_MASK = "places.id,places.displayName,places.formattedAddress,places.location,places.googleMapsUri,places.primaryType,places.currentOpeningHours.openNow,places.nationalPhoneNumber"

        fun parse(json: String, fromLat: Double, fromLng: Double): List<NearbyPlace> {
            val arr = JSONObject(json.ifBlank { "{}" }).optJSONArray("places") ?: return emptyList()
            return (0 until arr.length()).mapNotNull { i ->
                val p = arr.getJSONObject(i)
                val loc = p.optJSONObject("location") ?: return@mapNotNull null
                val lat = loc.optDouble("latitude"); val lng = loc.optDouble("longitude")
                NearbyPlace(
                    id = p.optString("id"),
                    name = p.optJSONObject("displayName")?.optString("text")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null,
                    address = p.optString("formattedAddress").takeIf { it.isNotBlank() },
                    lat = lat, lng = lng,
                    distanceKm = distanceKm(fromLat, fromLng, lat, lng),
                    openNow = p.optJSONObject("currentOpeningHours")?.takeIf { it.has("openNow") }?.optBoolean("openNow"),
                    phone = p.optString("nationalPhoneNumber").takeIf { it.isNotBlank() },
                    mapsUri = p.optString("googleMapsUri").takeIf { it.startsWith("https://") },
                    type = p.optString("primaryType").takeIf { it.isNotBlank() },
                )
            }.sortedBy { it.distanceKm }
        }

        /** Great-circle distance (haversine), in km. */
        fun distanceKm(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
            val r = 6371.0
            val dLat = Math.toRadians(lat2 - lat1); val dLng = Math.toRadians(lng2 - lng1)
            val a = sin(dLat / 2).pow(2) + cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLng / 2).pow(2)
            return 2 * r * asin(sqrt(a))
        }
    }
}
