package com.medinest.professional.core.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.medinest.professional.core.database.dao.ReferenceCacheDao
import com.medinest.professional.core.database.entity.ReferenceCacheEntity
import com.medinest.professional.core.model.DrugConcept
import com.medinest.professional.core.model.DrugLabel
import com.medinest.professional.core.model.NameMatching
import com.medinest.professional.core.model.Permission
import com.medinest.professional.core.model.ReferenceError
import com.medinest.professional.core.model.ReferenceSource
import com.medinest.professional.core.model.RegionSettings
import com.medinest.professional.core.model.Retrieved
import com.medinest.professional.core.model.ValidationException
import com.medinest.professional.core.network.DrugLabelService
import com.medinest.professional.core.network.DrugTerminologyService
import com.medinest.professional.core.security.SessionManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.time.Clock
import java.time.Instant
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

interface RegionSettingsSource {
    val settings: Flow<RegionSettings>
    suspend fun save(value: RegionSettings)
}

@Singleton
class DataStoreRegionSettings @Inject constructor(private val dataStore: DataStore<Preferences>) : RegionSettingsSource {
    override val settings: Flow<RegionSettings> = dataStore.data.map { RegionSettings(it[COUNTRY].orEmpty(), it[ENABLED] == true) }
    override suspend fun save(value: RegionSettings) {
        dataStore.edit { it[COUNTRY] = value.countryCode; it[ENABLED] = value.referencesEnabled }
    }

    private companion object {
        val COUNTRY = stringPreferencesKey("region_country")
        val ENABLED = booleanPreferencesKey("references_enabled")
    }
}

/**
 * Medical reference lookups. Rules:
 * - Off by default; an administrator enables them and sets the clinic's country.
 * - Only a medicine name or concept ID leaves the device.
 * - Results are cached in `reference_cache` (separate from patient tables) and always carry source and retrieval date;
 *   when offline a saved copy is shown and marked as such.
 */
@Singleton
class ReferenceRepository @Inject constructor(
    private val region: RegionSettingsSource,
    private val terminology: DrugTerminologyService,
    private val labels: DrugLabelService,
    private val cache: ReferenceCacheDao,
    private val sessions: SessionManager,
    private val audit: AuditLogger,
    private val clock: Clock,
) {
    val settings: Flow<RegionSettings> get() = region.settings

    /** Reference sources applicable to the clinic's country. */
    fun sourcesFor(settings: RegionSettings): List<ReferenceSource> = buildList {
        add(terminology.source)
        add(labels.source)
        if (settings.countryCode.isNotBlank() && !settings.countryCode.equals("US", ignoreCase = true)) {
            add(ReferenceSource.CLINIC_FORMULARY)
        }
    }

    suspend fun saveSettings(countryCode: String, enabled: Boolean) {
        val s = sessions.require(Permission.MANAGE_CLINIC)
        val cc = countryCode.trim().uppercase(Locale.ROOT)
        if (cc.isNotEmpty() && (cc.length != 2 || !cc.all { it in 'A'..'Z' } || cc !in Locale.getISOCountries())) {
            throw ValidationException("country", "Use a two-letter ISO country code, for example PK or US")
        }
        region.save(RegionSettings(cc, enabled))
        audit.log(s.staffId, if (enabled) "REFERENCES_ENABLED" else "REFERENCES_DISABLED", "clinic", s.clinicId)
    }

    private suspend fun requireEnabled() {
        sessions.requireAny(Permission.PRESCRIBE, Permission.VIEW_CLINICAL_NOTES)
        if (!region.settings.first().referencesEnabled) throw ReferenceError.Disabled()
    }

    private suspend fun <T> cached(key: String, source: ReferenceSource, fetch: suspend () -> String?, parse: (String) -> T): Retrieved<T>? {
        val now = clock.millis()
        val hit = cache.get(key)
        if (hit != null && now - hit.retrievedAt < MAX_AGE_MS) return Retrieved(parse(hit.payload), source, Instant.ofEpochMilli(hit.retrievedAt), true)
        val raw = try { fetch() } catch (e: ReferenceError) {
            if (hit != null) return Retrieved(parse(hit.payload), source, Instant.ofEpochMilli(hit.retrievedAt), true) // stale copy, marked as cached
            throw e
        } ?: return null
        val value = parse(raw) // parse before caching so malformed responses are never stored
        cache.put(ReferenceCacheEntity(key, source.name, raw, now))
        return Retrieved(value, source, Instant.ofEpochMilli(now), false)
    }

    suspend fun searchDrugs(name: String): Retrieved<List<DrugConcept>> {
        requireEnabled()
        val q = name.trim()
        if (q.length < 2) throw ValidationException("name", "Type at least 2 characters")
        if (q.length > 100) throw ValidationException("name", "Name is too long")
        return cached("rxnorm:drugs:" + NameMatching.normalize(q), terminology.source, { terminology.searchRaw(q) }, terminology::parse)
            ?: Retrieved(emptyList(), terminology.source, Instant.now(clock), false)
    }

    /** Null value means the source has no label for this concept (not an error). */
    suspend fun label(rxcui: String): Retrieved<DrugLabel?> {
        requireEnabled()
        if (rxcui.isEmpty() || !rxcui.all { it.isDigit() }) throw ValidationException("rxcui", "Invalid concept ID")
        return cached("openfda:label:$rxcui", labels.source, { labels.labelRaw(rxcui) }, labels::parse)
            ?: Retrieved(null, labels.source, Instant.now(clock), false)
    }

    suspend fun clearCache() {
        sessions.require(Permission.MANAGE_CLINIC)
        cache.clear()
    }

    companion object {
        const val MAX_AGE_MS = 30L * 24 * 60 * 60 * 1000
    }
}
