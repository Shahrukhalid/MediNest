package com.medinest.professional.core.data

import com.medinest.professional.core.database.dao.ActivityDao
import com.medinest.professional.core.database.dao.PatientDao
import com.medinest.professional.core.database.dao.PatientQueries
import com.medinest.professional.core.model.AccessDeniedException
import com.medinest.professional.core.model.ActivityItem
import com.medinest.professional.core.model.ActivityKind
import com.medinest.professional.core.model.ClinicDailyReport
import com.medinest.professional.core.model.ConflictException
import com.medinest.professional.core.model.DailyReports
import com.medinest.professional.core.model.DoseSlot
import com.medinest.professional.core.model.DoseSummary
import com.medinest.professional.core.model.Permission
import com.medinest.professional.core.model.PatientDailyReport
import com.medinest.professional.core.model.ReminderSchedule
import com.medinest.professional.core.model.Series
import com.medinest.professional.core.model.Session
import com.medinest.professional.core.model.DayVital
import com.medinest.professional.core.security.SessionManager
import kotlinx.coroutines.flow.first
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/** Daily reports built from recorded data only (Phase K). Viewing and exporting are audited. */
@Singleton
class DailyReportRepository @Inject constructor(
    private val dao: ActivityDao,
    private val patients: PatientDao,
    private val sessions: SessionManager,
    private val audit: AuditLogger,
    private val clock: Clock,
) {
    private val zone: ZoneId get() = clock.zone
    private fun bounds(day: LocalDate) = day.atStartOfDay(zone).toInstant().toEpochMilli() to day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()

    private fun session(): Session {
        val s = sessions.current() ?: throw AccessDeniedException(Permission.VIEW_CLINICAL_NOTES)
        if (!s.has(Permission.VIEW_CLINICAL_NOTES) && !s.has(Permission.RECORD_VITALS)) throw AccessDeniedException(Permission.VIEW_CLINICAL_NOTES)
        return s
    }

    private fun visible(s: Session, k: ActivityKind) = when (k) {
        ActivityKind.LAB, ActivityKind.DOCUMENT -> s.has(Permission.VIEW_DOCUMENTS)
        ActivityKind.CONSULT, ActivityKind.AI -> s.has(Permission.VIEW_CLINICAL_NOTES)
        else -> true
    }

    private suspend fun items(s: Session, names: Map<String, String>, day: LocalDate): List<ActivityItem> {
        val (from, to) = bounds(day)
        // Chunked so the 18-branch UNION ALL IN lists (<= 40 * 18 + 2 = 722) stay under SQLite's 999 variable limit.
        return names.keys.chunked(40).flatMap { ids -> dao.feedBetween(ids, from, to) }.mapNotNull { r ->
            val k = ActivityKind.entries.firstOrNull { it.name == r.kind } ?: return@mapNotNull null
            if (!visible(s, k)) null else ActivityItem(k, r.refId, r.patientId, names[r.patientId], r.title, r.detail, Instant.ofEpochMilli(r.at))
        }
    }

    private suspend fun doseSlots(patientId: String, day: LocalDate): List<DoseSlot> {
        val (from, to) = bounds(day)
        val logs = dao.dosesBetween(patientId, from, to)
        return dao.activeRemindersFor(patientId).flatMap { r ->
            ReminderSchedule.slots(r.toModel(""), day, zone).map { at ->
                DoseSlot(r.id, r.patientMedicationId, "", at, logs.firstOrNull { it.reminderId == r.id && it.scheduledAt == at.toEpochMilli() }?.outcome)
            }
        }
    }

    suspend fun patient(patientId: String, day: LocalDate): PatientDailyReport {
        val s = session()
        val p = patients.getById(patientId) ?: throw ConflictException("Patient not found")
        if (!patients.canOpen(s, p)) throw AccessDeniedException(Permission.VIEW_CLINICAL_NOTES)
        val (from, to) = bounds(day)
        val vitals = dao.vitalsBetween(patientId, from, to).map { DayVital(it.type, it.value, it.value2, it.unit, Instant.ofEpochMilli(it.measuredAt)) }
        val r = DailyReports.patient(p.fullName, day, items(s, mapOf(p.id to p.fullName), day), vitals, DailyReports.doses(doseSlots(patientId, day), clock.instant()))
        audit.log(s.staffId, "DAILY_REPORT_VIEWED", "patient", patientId)
        return r
    }

    /** Last 7 days of each vital type with at least two readings, for the PDF charts. */
    suspend fun weekTrends(patientId: String, day: LocalDate): List<Series> {
        val (_, to) = bounds(day)
        val from = to - 7 * 86_400_000L
        return dao.vitalsBetween(patientId, from, to).groupBy { it.type }.filterValues { it.size >= 2 }.flatMap { (type, rows) ->
            val label = type.lowercase().replace('_', ' ')
            val unit = rows.first().unit
            val primary = Series(label, unit, rows.map { com.medinest.professional.core.model.DataPoint(Instant.ofEpochMilli(it.measuredAt), it.value) }, "Recorded vital signs")
            val secondaryPts = rows.mapNotNull { r -> r.value2?.let { com.medinest.professional.core.model.DataPoint(Instant.ofEpochMilli(r.measuredAt), it) } }
            if (type == "BLOOD_PRESSURE" && secondaryPts.size >= 2) {
                listOf(
                    primary.copy(name = "$label (systolic)"),
                    Series("$label (diastolic)", unit, secondaryPts, "Recorded vital signs"),
                )
            } else listOf(primary)
        }
    }

    suspend fun clinic(day: LocalDate): ClinicDailyReport {
        val s = session()
        val list = patients.observeList(PatientQueries.list(s.clinicId, restrictedStaffId(s), null, null, null, null, null, null, null, "NEWEST")).first()
        val names = list.associate { it.patient.id to it.patient.fullName }
        val (from, to) = bounds(day)
        val appts = if (s.has(Permission.MANAGE_APPOINTMENTS) || s.has(Permission.VIEW_CLINICAL_NOTES)) dao.appointmentsByStatus(s.clinicId, from, to).associate { it.status to it.n } else emptyMap()
        val slots = names.keys.flatMap { doseSlots(it, day) }
        val r = DailyReports.clinic(day, items(s, names, day), appts, dao.newPatients(s.clinicId, from, to), DailyReports.doses(slots, clock.instant()))
        audit.log(s.staffId, "DAILY_CLINIC_REPORT_VIEWED", "clinic", s.clinicId)
        return r
    }

    suspend fun exported(patientId: String?) {
        val s = session()
        audit.log(s.staffId, "DAILY_REPORT_EXPORTED", if (patientId != null) "patient" else "clinic", patientId ?: s.clinicId)
    }

    fun preparer(): String = sessions.current()?.displayName.orEmpty()
}
