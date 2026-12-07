package com.medinest.professional.core.model

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

enum class ActivityKind(val group: ActivityGroup) {
    CONSULT(ActivityGroup.VISITS), APPOINTMENT(ActivityGroup.VISITS),
    MEDICINE(ActivityGroup.MEDICINES), DOSE(ActivityGroup.MEDICINES),
    LAB(ActivityGroup.REPORTS), DOCUMENT(ActivityGroup.REPORTS),
    AI(ActivityGroup.AI),
    VITAL(ActivityGroup.CARE), FEED(ActivityGroup.CARE), SLEEP(ActivityGroup.CARE), DIGESTION(ActivityGroup.CARE),
    VACCINE(ActivityGroup.CARE), GROWTH(ActivityGroup.CARE),
}

enum class ActivityGroup { VISITS, MEDICINES, REPORTS, AI, CARE }

data class ActivityItem(val kind: ActivityKind, val refId: String, val patientId: String, val patientName: String?, val title: String, val detail: String?, val at: Instant)

/** One scheduled dose today. [outcome] is GIVEN, SKIPPED or null when not yet recorded. */
data class DoseSlot(val reminderId: String, val medicationId: String, val medicine: String, val at: Instant, val outcome: String?) {
    fun isDue(now: Instant) = outcome == null && !at.isAfter(now)
}

data class MedicationReminder(val id: String, val medicationId: String, val medicine: String, val times: List<LocalTime>, val active: Boolean)

data class AlertPrefs(val muted: Boolean = false, val medications: Boolean = true, val reports: Boolean = true, val feedIntervalMin: Int? = null)

/** Pure schedule rules, unit-tested on the JVM. */
object ReminderSchedule {
    fun parse(times: String): List<LocalTime> = times.split(',').mapNotNull { runCatching { LocalTime.parse(it.trim()) }.getOrNull() }.distinct().sorted()
    fun format(times: List<LocalTime>): String = times.distinct().sorted().joinToString(",") { "%02d:%02d".format(it.hour, it.minute) }

    /** The next reminder time strictly after [now], in [zone]; null when there are no times. */
    fun next(times: List<LocalTime>, now: Instant, zone: ZoneId): Instant? {
        if (times.isEmpty()) return null
        val local = now.atZone(zone)
        val today = local.toLocalDate()
        return listOf(today, today.plusDays(1)).asSequence()
            .flatMap { d -> times.sorted().asSequence().map { t -> ZonedDateTime.of(d, t, zone).toInstant() } }
            .first { it.isAfter(now) }
    }

    /** Today's slots for [times] in [zone]. */
    fun slots(times: List<LocalTime>, day: LocalDate, zone: ZoneId): List<Instant> = times.sorted().map { ZonedDateTime.of(day, it, zone).toInstant() }

    /** True when the last feed is older than the interval and this feed has not already been alerted. */
    fun feedOverdue(lastFeedId: String?, lastFeedAt: Instant?, intervalMin: Int?, alreadyAlertedFor: String?, now: Instant): Boolean =
        intervalMin != null && intervalMin > 0 && lastFeedId != null && lastFeedAt != null && lastFeedId != alreadyAlertedFor &&
            now.isAfter(lastFeedAt.plusSeconds(intervalMin * 60L))
}
