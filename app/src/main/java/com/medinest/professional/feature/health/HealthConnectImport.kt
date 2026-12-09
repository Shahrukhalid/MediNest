package com.medinest.professional.feature.health

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.BloodGlucoseRecord
import androidx.health.connect.client.records.BloodPressureRecord
import androidx.health.connect.client.records.BodyTemperatureRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.OxygenSaturationRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import com.medinest.professional.R
import com.medinest.professional.core.data.ClinicalProgramsRepository
import com.medinest.professional.core.data.ClinicalRepository
import com.medinest.professional.core.data.SecretStore
import com.medinest.professional.core.designsystem.theme.MediNestTheme
import com.medinest.professional.core.model.ChronicMetricInput
import com.medinest.professional.core.model.ChronicMetricName
import com.medinest.professional.core.model.EntryProvenance
import com.medinest.professional.core.model.MeasurementSource
import com.medinest.professional.core.model.VitalInput
import com.medinest.professional.core.model.VitalType
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Instant
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.reflect.KClass

/**
 * Imports readings from Health Connect (watches, BP cuffs, glucose meters, scales) into one family member, read only.
 * Each import continues from the previous one for that member (first time: last 30 days), so nothing is doubled.
 */
@Singleton
class HealthConnectImporter @Inject constructor(
    @ApplicationContext private val context: Context,
    private val clinical: ClinicalRepository,
    private val programs: ClinicalProgramsRepository,
    private val secrets: SecretStore,
) {
    val permissions: Set<String> = setOf(
        HealthPermission.getReadPermission(BloodPressureRecord::class),
        HealthPermission.getReadPermission(HeartRateRecord::class),
        HealthPermission.getReadPermission(WeightRecord::class),
        HealthPermission.getReadPermission(BloodGlucoseRecord::class),
        HealthPermission.getReadPermission(OxygenSaturationRecord::class),
        HealthPermission.getReadPermission(BodyTemperatureRecord::class),
    )

    enum class Availability { AVAILABLE, NEEDS_INSTALL, NOT_SUPPORTED }

    fun availability(): Availability = when (HealthConnectClient.getSdkStatus(context)) {
        HealthConnectClient.SDK_AVAILABLE -> Availability.AVAILABLE
        HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> Availability.NEEDS_INSTALL
        else -> Availability.NOT_SUPPORTED
    }

    suspend fun granted(): Set<String> = HealthConnectClient.getOrCreate(context).permissionController.getGrantedPermissions()

    /** Imports new readings into [patientId]; returns how many were added. Readings that fail validation are skipped. */
    suspend fun import(patientId: String): Int {
        val client = HealthConnectClient.getOrCreate(context)
        val granted = granted()
        val key = "hc_last_$patientId"
        val now = Instant.now()
        val from = runCatching { secrets.get(key)?.let(Instant::parse) }.getOrNull() ?: now.minus(30, ChronoUnit.DAYS)
        val range = TimeRangeFilter.between(from, now)
        var added = 0
        suspend fun <T : Record> read(type: KClass<T>): List<T> =
            if (HealthPermission.getReadPermission(type) !in granted) emptyList()
            else client.readRecords(ReadRecordsRequest(type, range, pageSize = MAX_PER_TYPE)).records
        suspend fun vital(type: VitalType, v: Double, v2: Double?, at: Instant) {
            if (runCatching { clinical.recordVitals(patientId, listOf(VitalInput(type, fmt(v), v2?.let(::fmt).orEmpty(), MeasurementSource.DEVICE)), at, null) }.isSuccess) added++
        }
        read(BloodPressureRecord::class).forEach { vital(VitalType.BLOOD_PRESSURE, it.systolic.inMillimetersOfMercury, it.diastolic.inMillimetersOfMercury, it.time) }
        read(HeartRateRecord::class).forEach { r -> r.samples.lastOrNull()?.let { vital(VitalType.HEART_RATE, it.beatsPerMinute.toDouble(), null, it.time) } }
        read(WeightRecord::class).forEach { vital(VitalType.WEIGHT, it.weight.inKilograms, null, it.time) }
        read(OxygenSaturationRecord::class).forEach { vital(VitalType.OXYGEN_SATURATION, it.percentage.value, null, it.time) }
        read(BodyTemperatureRecord::class).forEach { vital(VitalType.TEMPERATURE, it.temperature.inCelsius, null, it.time) }
        read(BloodGlucoseRecord::class).forEach { g ->
            val metric = if (g.relationToMeal == BloodGlucoseRecord.RELATION_TO_MEAL_FASTING) ChronicMetricName.FASTING_GLUCOSE else ChronicMetricName.POSTPRANDIAL_GLUCOSE
            if (runCatching {
                    programs.logChronicMetric(patientId, ChronicMetricInput(metric, fmt(g.level.inMilligramsPerDeciliter), unit = metric.defaultUnit,
                        provenance = EntryProvenance.PATIENT, notes = "Health Connect, " + g.time))
                }.isSuccess) added++
        }
        runCatching { secrets.put(key, now.toString()) }
        return added
    }

    private fun fmt(d: Double) = if (d == Math.floor(d)) d.toLong().toString() else "%.1f".format(java.util.Locale.ROOT, d)

    private companion object { const val MAX_PER_TYPE = 500 }
}

/** Why MediNest asks for Health Connect access: shown from Health Connect's own permission screens. */
class HealthConnectRationaleActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MediNestTheme {
                Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.hc_rationale_title), style = MediNestTheme.typography.headlineSmall)
                    Text(stringResource(R.string.hc_rationale_body))
                }
            }
        }
    }
}
