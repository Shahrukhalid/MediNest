package com.medinest.professional.core.data

import com.medinest.professional.core.database.dao.AnalyticsDao
import com.medinest.professional.core.database.dao.ClinicDao
import com.medinest.professional.core.database.dao.PatientDao
import com.medinest.professional.core.model.AccessDeniedException
import com.medinest.professional.core.model.Analytics
import com.medinest.professional.core.model.ConsentType
import com.medinest.professional.core.model.CountBucket
import com.medinest.professional.core.model.DataPoint
import com.medinest.professional.core.model.Granularity
import com.medinest.professional.core.model.MedicationSpan
import com.medinest.professional.core.model.NameMatching
import com.medinest.professional.core.model.ConflictException
import com.medinest.professional.core.model.PatientAge
import com.medinest.professional.core.model.Permission
import com.medinest.professional.core.model.Series
import com.medinest.professional.core.model.Session
import com.medinest.professional.core.model.Sex
import com.medinest.professional.core.security.SessionManager
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

enum class TrendMetric(val label: String) {
    WEIGHT("Weight"), BLOOD_PRESSURE("Blood pressure"), HEART_RATE("Heart rate"), TEMPERATURE("Temperature"),
    OXYGEN_SATURATION("Oxygen saturation"), RESPIRATORY_RATE("Respiratory rate"), LAB("Laboratory test"),
    FEEDING("Feeding frequency"), SLEEP("Sleep duration"), VISITS("Consultations"),
    HYDRATION("Hydration"), SYMPTOMS("Symptom severity"), PHYSICAL_ACTIVITY("Physical activity"),
    WELLNESS("Mood & stress"), BLOOD_SUGAR("Blood sugar"),
}

/** Lab reference band taken from the most recent verified result that printed one; never synthesized. */
data class ReferenceBand(val low: Double?, val high: Double?, val note: String)

data class TrendResult(val series: List<Series>, val band: ReferenceBand? = null, val counts: List<CountBucket>? = null)

data class ClinicAnalytics(
    val zone: ZoneId,
    val consultations: List<CountBucket>,
    val registrations: List<CountBucket>,
    val prescriptions: List<CountBucket>,
    val appointmentsByStatus: Map<String, Int>,
    val topDiagnoses: List<Pair<String, Int>>,
    val ageBands: List<Pair<String, Int>>,
    val sexCounts: Map<Sex, Int>,
    val scopedToOwnPatients: Boolean,
    val includesClinical: Boolean,
)

/**
 * Collects raw records (permission-checked) and hands them to [Analytics]. All statistics are deterministic;
 * AI may later explain these numbers but never produces them.
 */
@Singleton
class AnalyticsRepository @Inject constructor(
    private val dao: AnalyticsDao,
    private val patients: PatientDao,
    private val clinics: ClinicDao,
    private val sessions: SessionManager,
    private val audit: AuditLogger,
    private val clock: Clock,
) {
    private suspend fun zone(s: Session): ZoneId =
        clinics.getById(s.clinicId)?.timezone?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: ZoneId.systemDefault()

    private suspend fun requirePatient(patientId: String, vararg anyOf: Permission): Session {
        val s = sessions.current() ?: throw AccessDeniedException(anyOf.first())
        if (anyOf.none { s.has(it) }) throw AccessDeniedException(anyOf.first())
        val p = patients.getById(patientId) ?: throw ConflictException("Patient not found")
        if (!patients.canOpen(s, p)) throw AccessDeniedException(anyOf.first())
        return s
    }

    suspend fun clinicZone(): ZoneId = zone(sessions.current() ?: throw AccessDeniedException(Permission.VIEW_PATIENT_DEMOGRAPHICS))

    suspend fun labTests(patientId: String): List<String> {
        requirePatient(patientId, Permission.VIEW_CLINICAL_NOTES)
        return dao.labTestNames(patientId)
    }

    suspend fun trend(patientId: String, metric: TrendMetric, labTest: String?, granularity: Granularity, from: Instant?, to: Instant?): TrendResult {
        val clinical = metric == TrendMetric.LAB || metric == TrendMetric.VISITS
        val s = if (clinical) requirePatient(patientId, Permission.VIEW_CLINICAL_NOTES)
        else requirePatient(patientId, Permission.VIEW_CLINICAL_NOTES, Permission.RECORD_VITALS)
        val z = zone(s)
        fun pts(rows: List<Pair<Long, Double>>) = rows.map { DataPoint(Instant.ofEpochMilli(it.first), it.second) }
        fun prep(p: List<DataPoint>) = Analytics.aggregate(Analytics.inRange(p, from, to), granularity, z)
        fun dayInstant(epochDay: Long) = LocalDate.ofEpochDay(epochDay).atTime(12, 0).atZone(z).toInstant()

        val result = when (metric) {
            TrendMetric.WEIGHT -> {
                val vit = pts(dao.vitals(patientId, "WEIGHT").map { it.t to it.v })
                val growth = dao.growthWeights(patientId).map { DataPoint(dayInstant(it.day), it.v) }
                TrendResult(listOf(Series("Weight", "kg", prep(vit + growth), "Vital signs and growth measurements")))
            }
            TrendMetric.BLOOD_PRESSURE -> {
                val rows = dao.vitals(patientId, "BLOOD_PRESSURE")
                TrendResult(
                    listOf(
                        Series("Systolic", "mmHg", prep(pts(rows.map { it.t to it.v })), "Vital signs"),
                        Series("Diastolic", "mmHg", prep(pts(rows.mapNotNull { r -> r.v2?.let { r.t to it } })), "Vital signs"),
                    ),
                )
            }
            TrendMetric.HEART_RATE, TrendMetric.TEMPERATURE, TrendMetric.OXYGEN_SATURATION, TrendMetric.RESPIRATORY_RATE -> {
                val (type, unit) = when (metric) {
                    TrendMetric.HEART_RATE -> "HEART_RATE" to "bpm"
                    TrendMetric.TEMPERATURE -> "TEMPERATURE" to "°C"
                    TrendMetric.OXYGEN_SATURATION -> "OXYGEN_SATURATION" to "%"
                    else -> "RESPIRATORY_RATE" to "breaths/min"
                }
                TrendResult(listOf(Series(metric.label, unit, prep(pts(dao.vitals(patientId, type).map { it.t to it.v })), "Vital signs")))
            }
            TrendMetric.LAB -> {
                val test = labTest ?: return TrendResult(emptyList())
                val rows = dao.labSeries(patientId, NameMatching.normalize(test))
                // Only one unit can be plotted; rows in a different unit are excluded and reported, never converted.
                val unit = rows.lastOrNull()?.unit.orEmpty()
                val same = rows.filter { NameMatching.normalize(it.unit) == NameMatching.normalize(unit) }
                val latestRef = same.lastOrNull { it.lo != null || it.hi != null }
                val excluded = rows.size - same.size
                TrendResult(
                    listOf(Series(test, unit, prep(same.map { DataPoint(dayInstant(it.day), it.v) }), "Verified lab reports" + if (excluded > 0) " ($excluded in other units not shown)" else "")),
                    latestRef?.let { ReferenceBand(it.lo, it.hi, "Reference interval printed on the latest report that included one") },
                )
            }
            TrendMetric.FEEDING -> {
                val times = dao.feedingTimes(patientId).map { Instant.ofEpochMilli(it) }.filter { (from == null || !it.isBefore(from)) && (to == null || it.isBefore(to)) }
                TrendResult(emptyList(), counts = countsFor(times, granularity, z, from, to))
            }
            TrendMetric.SLEEP -> {
                val perDay = Analytics.sleepMinutesPerDay(dao.sleepSpans(patientId).map { Instant.ofEpochMilli(it.start) to Instant.ofEpochMilli(it.end) }, z)
                val pts = perDay.map { (d, m) -> DataPoint(d.atTime(12, 0).atZone(z).toInstant(), m / 60.0) }
                TrendResult(listOf(Series("Sleep per day", "h", prep(pts), "Sleep logs (split at midnight)")))
            }
            TrendMetric.VISITS -> {
                val times = dao.patientVisitTimes(patientId).map { Instant.ofEpochMilli(it) }.filter { (from == null || !it.isBefore(from)) && (to == null || it.isBefore(to)) }
                TrendResult(emptyList(), counts = countsFor(times, granularity, z, from, to))
            }
            TrendMetric.BLOOD_SUGAR -> {
                val fasting = dao.chronicSeries(patientId, "FASTING_GLUCOSE")
                val meal = dao.chronicSeries(patientId, "POSTPRANDIAL_GLUCOSE")
                TrendResult(listOf(
                    Series("Fasting", "mg/dL", prep(pts(fasting.map { it.t to it.v })), "Blood sugar readings"),
                    Series("After meal", "mg/dL", prep(pts(meal.map { it.t to it.v })), "Blood sugar readings"),
                ).filter { it.points.isNotEmpty() }.ifEmpty { listOf(Series("Blood sugar", "mg/dL", emptyList(), "Blood sugar readings")) })
            }
            TrendMetric.HYDRATION -> {
                val rows = dao.hydrationSeries(patientId)
                TrendResult(listOf(Series("Hydration", "ml", prep(pts(rows.map { it.t to it.v })), "Hydration logs")))
            }
            TrendMetric.SYMPTOMS -> {
                val rows = dao.symptomSeveritySeries(patientId)
                TrendResult(listOf(Series("Symptom severity", "/10", prep(pts(rows.map { it.t to it.v })), "Symptom logs")))
            }
            TrendMetric.PHYSICAL_ACTIVITY -> {
                val rows = dao.physicalActivitySeries(patientId)
                TrendResult(listOf(Series("Activity duration", "min", prep(pts(rows.map { it.t to it.v })), "Physical activity logs")))
            }
            TrendMetric.WELLNESS -> {
                val consented = patients.latestConsent(patientId, ConsentType.MENTAL_WELLNESS_TRACKING.name) == true
                if (!consented) throw AccessDeniedException(Permission.VIEW_CLINICAL_NOTES)
                val rows = dao.wellnessSeries(patientId, includePrivate = s.has(Permission.VIEW_CLINICAL_NOTES))
                TrendResult(
                    listOf(
                        Series("Mood", "/5", prep(pts(rows.map { it.t to it.v })), "Mental wellness journal"),
                        Series("Stress", "/5", prep(pts(rows.mapNotNull { r -> r.v2?.let { r.t to it } })), "Mental wellness journal"),
                    ),
                )
            }
        }
        audit.log(s.staffId, "ANALYTICS_VIEWED", "patient", patientId)
        return result
    }

    private fun countsFor(times: List<Instant>, g: Granularity, z: ZoneId, from: Instant?, to: Instant?): List<CountBucket> {
        if (times.isEmpty() && from == null) return emptyList()
        val start = (from ?: times.min()).atZone(z).toLocalDate()
        val end = (to?.minusSeconds(1) ?: clock.instant()).atZone(z).toLocalDate()
        return Analytics.countBuckets(times, if (g == Granularity.RAW) Granularity.DAY else g, z, start, end)
    }

    suspend fun medicationHistory(patientId: String): List<MedicationSpan> {
        requirePatient(patientId, Permission.VIEW_CLINICAL_NOTES, Permission.RECORD_VITALS)
        return dao.medicationSpans(patientId).map {
            MedicationSpan(it.name, it.startedOn?.let(LocalDate::ofEpochDay) ?: LocalDate.ofEpochDay(it.recordedAt / 86_400_000), it.stoppedOn?.let(LocalDate::ofEpochDay), it.status == "ACTIVE")
        }
    }

    /** Clinic-wide monthly activity for the last [months] months, limited to patients the user may access. */
    suspend fun clinic(months: Int = 12): ClinicAnalytics {
        val s = sessions.require(Permission.VIEW_PATIENT_DEMOGRAPHICS)
        val z = zone(s)
        val restrict = restrictedStaffId(s)
        val today = clock.instant().atZone(z).toLocalDate()
        val fromDate = today.withDayOfMonth(1).minusMonths((months - 1).toLong())
        val from = fromDate.atStartOfDay(z).toInstant().toEpochMilli()
        val clinical = s.has(Permission.VIEW_CLINICAL_NOTES)
        fun buckets(ts: List<Long>) = Analytics.countBuckets(ts.map { Instant.ofEpochMilli(it) }, Granularity.MONTH, z, fromDate, today)

        val demo = dao.demographics(s.clinicId, restrict)
        val ages = demo.map { PatientAge.years(LocalDate.ofEpochDay(it.dob), today) }
        val bands = listOf("0–1" to (0..1), "2–5" to (2..5), "6–12" to (6..12), "13–17" to (13..17), "18–39" to (18..39), "40–64" to (40..64), "65+" to (65..200))
            .map { (label, r) -> label to ages.count { it in r } }
        val toMillis = today.plusDays(1).atStartOfDay(z).toInstant().toEpochMilli()

        val result = ClinicAnalytics(
            zone = z,
            consultations = if (clinical) buckets(dao.consultationTimes(s.clinicId, from, restrict)) else emptyList(),
            registrations = buckets(dao.registrationTimes(s.clinicId, from, restrict)),
            prescriptions = if (clinical) buckets(dao.prescriptionTimes(s.clinicId, from, restrict)) else emptyList(),
            appointmentsByStatus = dao.appointmentStatuses(s.clinicId, from, toMillis, restrict).groupingBy { it.status }.eachCount(),
            topDiagnoses = if (clinical) Analytics.topCounts(dao.diagnosisDescriptions(s.clinicId, from, restrict), 10) else emptyList(),
            ageBands = bands,
            sexCounts = demo.groupingBy { Sex.valueOf(it.sex) }.eachCount(),
            scopedToOwnPatients = restrict != null,
            includesClinical = clinical,
        )
        audit.log(s.staffId, "CLINIC_ANALYTICS_VIEWED", "clinic", s.clinicId)
        return result
    }
}
