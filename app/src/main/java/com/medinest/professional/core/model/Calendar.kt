package com.medinest.professional.core.model

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters

enum class AppointmentType(val label: String, val needsPatient: Boolean) {
    APPOINTMENT("Appointment", true),
    FOLLOW_UP("Follow-up", true),
    MEDICAL_TEST("Medical test", true),
    VACCINATION("Vaccination", true),
    CONSULTATION_REMINDER("Consultation reminder", true),
    CUSTOM("Custom reminder", false),
}

enum class AppointmentStatus { SCHEDULED, COMPLETED, CANCELLED, NO_SHOW }
enum class AppointmentRecurrence(val label: String) {
    NONE("Does not repeat"),
    DAILY("Every day"),
    WEEKLY("Every week"),
    BIWEEKLY("Every 2 weeks"),
    MONTHLY("Every month"),
}
enum class CalendarView { DAY, WEEK, MONTH, AGENDA }

/**
 * Times are stored as absolute instants plus the clinic timezone in force when booked, so a device
 * timezone change never moves an appointment. Display uses the clinic timezone.
 */
data class Appointment(
    val id: String,
    val type: AppointmentType,
    val title: String,
    val patientId: String?,
    val patientName: String?,
    val practitionerId: String?,
    val practitionerName: String?,
    val start: Instant,
    val end: Instant,
    val zone: ZoneId,
    val status: AppointmentStatus,
    val reminderMinutes: Int?,
    val notes: String?,
    val cancelReason: String?,
    val seriesId: String? = null,
    val recurrenceRule: AppointmentRecurrence = AppointmentRecurrence.NONE,
    val recurrenceEndUtc: Instant? = null,
)

data class AppointmentDraft(
    val type: AppointmentType = AppointmentType.APPOINTMENT,
    val title: String = "",
    val patientId: String? = null,
    val practitionerId: String? = null,
    /** Local wall-clock start in the clinic timezone. */
    val date: LocalDate = LocalDate.now(),
    val startTime: String = "09:00",
    val durationMinutes: Int = 20,
    val reminderMinutes: Int? = 60,
    val notes: String = "",
    val recurrence: AppointmentRecurrence = AppointmentRecurrence.NONE,
    val recurrenceCount: Int = 1,
)

sealed interface BookingResult {
    data class Saved(val id: String) : BookingResult
    /** Nothing saved: the practitioner already has these appointments in the slot. */
    data class Conflicts(val overlapping: List<Appointment>) : BookingResult
}

object CalendarMath {
    /** Converts a clinic-local date + "HH:mm" to an instant; rejects malformed times instead of guessing. */
    fun toInstant(date: LocalDate, time: String, zone: ZoneId): Instant {
        val parts = time.trim().split(':')
        val h = parts.getOrNull(0)?.toIntOrNull()
        val m = parts.getOrNull(1)?.toIntOrNull()
        if (parts.size != 2 || h == null || m == null || h !in 0..23 || m !in 0..59) throw ValidationException("startTime", "Use 24-hour HH:MM")
        // ZonedDateTime.of resolves DST gaps forward and overlaps to the earlier offset (documented java.time behaviour).
        return ZonedDateTime.of(LocalDateTime.of(date, java.time.LocalTime.of(h, m)), zone).toInstant()
    }

    fun overlaps(aStart: Instant, aEnd: Instant, bStart: Instant, bEnd: Instant) = aStart.isBefore(bEnd) && bStart.isBefore(aEnd)

    /** [from, to) instants covering the visible range for a view, in the clinic timezone. */
    fun range(view: CalendarView, anchor: LocalDate, zone: ZoneId, weekStart: DayOfWeek = DayOfWeek.MONDAY): Pair<Instant, Instant> {
        val (a, b) = when (view) {
            CalendarView.DAY -> anchor to anchor.plusDays(1)
            CalendarView.WEEK -> anchor.with(TemporalAdjusters.previousOrSame(weekStart)).let { it to it.plusDays(7) }
            CalendarView.MONTH -> anchor.withDayOfMonth(1).let { it to it.plusMonths(1) }
            CalendarView.AGENDA -> anchor to anchor.plusDays(30)
        }
        return a.atStartOfDay(zone).toInstant() to b.atStartOfDay(zone).toInstant()
    }

    fun shift(view: CalendarView, anchor: LocalDate, forward: Boolean): LocalDate {
        val n = if (forward) 1L else -1L
        return when (view) {
            CalendarView.DAY -> anchor.plusDays(n)
            CalendarView.WEEK -> anchor.plusWeeks(n)
            CalendarView.MONTH -> anchor.plusMonths(n)
            CalendarView.AGENDA -> anchor.plusDays(30 * n)
        }
    }
}
