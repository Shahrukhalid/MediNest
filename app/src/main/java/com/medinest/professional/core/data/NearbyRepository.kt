package com.medinest.professional.core.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import com.medinest.professional.core.model.AccessDeniedException
import com.medinest.professional.core.model.Permission
import com.medinest.professional.core.model.ValidationException
import com.medinest.professional.core.network.NearbyPlace
import com.medinest.professional.core.network.PlaceKind
import com.medinest.professional.core.network.PlacesClient
import com.medinest.professional.core.network.PlacesException
import com.medinest.professional.core.security.CredentialRef
import com.medinest.professional.core.security.CredentialStore
import com.medinest.professional.core.security.Credentials
import com.medinest.professional.core.security.SessionManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.Executors
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/**
 * Nearby hospitals, pharmacies, doctors and labs through Google Places (Phase L). Uses the clinic's own Google Maps
 * API key, kept in the encrypted vault. Only the current location, radius and place type go to Google.
 */
@Singleton
class NearbyRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val vault: CredentialStore,
    private val sessions: SessionManager,
    private val audit: AuditLogger,
) {
    private val places = PlacesClient()
    private val locationExecutor = Executors.newSingleThreadExecutor()
    private fun ref(clinicId: String) = CredentialRef(clinicId, null, "google_maps")

    fun hasKey(): Boolean = sessions.current()?.let { vault.has(ref(it.clinicId)) } == true
    fun maskedKey(): String? = sessions.current()?.let { vault.get(ref(it.clinicId)) }?.let(Credentials::mask)
    fun canManage(): Boolean = sessions.current()?.has(Permission.MANAGE_CLINIC) == true

    /** Checks the key with a tiny search (one result) before storing it. */
    suspend fun saveKey(key: String) {
        val s = sessions.require(Permission.MANAGE_CLINIC)
        val k = key.trim()
        if (!Regex("^[A-Za-z0-9_-]{30,60}$").matches(k)) throw ValidationException("key", "That does not look like a Google Maps API key")
        try { places.nearby(k, 24.8607, 67.0011, 1000.0, PlaceKind.HOSPITAL, 1) }
        catch (e: PlacesException) { if (e.invalidKey) throw ValidationException("key", e.message ?: "Key rejected") }
        vault.put(ref(s.clinicId), k)
        audit.log(s.staffId, "GOOGLE_MAPS_KEY_SAVED", "clinic", s.clinicId)
    }

    suspend fun deleteKey() {
        val s = sessions.require(Permission.MANAGE_CLINIC)
        vault.delete(ref(s.clinicId))
        audit.log(s.staffId, "GOOGLE_MAPS_KEY_DELETED", "clinic", s.clinicId)
    }

    fun hasLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** A fresh fix (up to 15 s), else the newest last-known one. Never stored. */
    @SuppressLint("MissingPermission")
    suspend fun location(): Location? {
        if (!hasLocationPermission()) return null
        val lm = context.getSystemService(LocationManager::class.java)
        val provider = listOf(LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
            .firstOrNull { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) }
        val fresh = provider?.let { p ->
            withTimeoutOrNull(15_000) {
                suspendCancellableCoroutine<Location?> { cont ->
                    val signal = androidx.core.os.CancellationSignal()
                    cont.invokeOnCancellation { signal.cancel() }
                    LocationManagerCompat.getCurrentLocation(lm, p, signal, locationExecutor) { cont.resume(it) }
                }
            }
        }
        return fresh ?: lm.getProviders(true).mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull { it.time }
    }

    suspend fun search(lat: Double, lng: Double, radiusKm: Int, kind: PlaceKind): List<NearbyPlace> {
        val s = sessions.current() ?: throw AccessDeniedException(Permission.VIEW_PATIENT_DEMOGRAPHICS)
        val key = vault.get(ref(s.clinicId)) ?: throw ValidationException("key", "Add the clinic's Google Maps API key first")
        audit.log(s.staffId, "NEARBY_SEARCH_${kind.name}", "clinic", s.clinicId)
        return places.nearby(key, lat, lng, radiusKm * 1000.0, kind)
    }
}
