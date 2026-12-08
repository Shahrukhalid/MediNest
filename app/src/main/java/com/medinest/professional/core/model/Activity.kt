package com.medinest.professional.core.model

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

enum class ActivityKind(val group: ActivityGroup) {
    CONSULT(ActivityGroup.VISITS), APPOINTMENT(ActivityGroup.VISITS), CARE_PLAN(ActivityGroup.VISITS),
    MEDICINE(ActivityGroup.MEDICINES), DOSE(ActivityGroup.MEDICINES),
    LAB(ActivityGroup.REPORTS), DOCUMENT(ActivityGroup.REPORTS),
    AI(ActivityGroup.AI),
    VITAL(ActivityGroup.CARE), FEED(ActivityGroup.CARE), SLEEP(ActivityGroup.CARE), DIGESTION(ActivityGroup.CARE),
    VACCINE(ActivityGroup.CARE), GROWTH(ActivityGroup.CARE),
    NUTRITION(ActivityGroup.CARE), HYDRATION(ActivityGroup.CARE), SYMPTOM(ActivityGroup.CARE),
    PHYSICAL_ACTIVITY(ActivityGroup.CARE), MATERNAL(ActivityGroup.CARE), WELLNESS(ActivityGroup.CARE),
}

enum class ActivityGroup { VISITS, MEDICINES, REPORTS, AI, CARE }

data class ActivityItem(val kind: ActivityKind, val refId: String, val patientId: String, val patientName: String?, val title: String, val detail: String?, val at: Instant)

enum class MedicationScheduleType(val label: String) {
    DAILY("Every day"),
    WEEKDAYS("Specific days"),
    INTERVAL_DAYS("Every N days"),
}

enum class MealRelation(val label: String) {
    NONE("Anytime"),
    BEFORE_MEALS("Before meals"),
    WITH_MEALS("With meals"),
    AFTER_MEALS("After meals"),
}

enum class MedForm(val label: String) {
    TABLET("Tablet"),
    PILL("Pill"),
    SYRINGE("Syringe"),
    LIQUID("Liquid"),
    INHALER("Inhaler"),
    DROPS("Drops"),
    TOPICAL("Topical"),
    OTHER("Other"),
}

enum class DoseOutcome {
    TAKEN,
    SKIPPED,
    SNOOZED;

    companion object {
        fun parse(raw: String?): DoseOutcome? = when (raw?.uppercase()) {
            "GIVEN", "TAKEN" -> TAKEN
            "SKIPPED" -> SKIPPED
            "SNOOZED" -> SNOOZED
            else -> null
        }
    }
}

/** One scheduled dose. [outcome] is TAKEN/GIVEN, SKIPPED, SNOOZED or null when not yet recorded. */
data class DoseSlot(
    val reminderId: String,
    val medicationId: String,
    val medicine: String,
    val at: Instant,
    val outcome: String?,
    val mealRelation: MealRelation = MealRelation.NONE,
    val medForm: MedForm = MedForm.PILL,
    val doseLabel: String? = null,
    val snoozedUntil: Instant? = null,
    val snoozeMinutes: Int = 15,
    val source: EntrySource = EntrySource.CLINICIAN,
) {
    val parsedOutcome: DoseOutcome? get() = DoseOutcome.parse(outcome)
    val effectiveAt: Instant get() = if (parsedOutcome == DoseOutcome.SNOOZED && snoozedUntil != null) snoozedUntil else at

    fun isDue(now: Instant): Boolean {
        val o = parsedOutcome
        return (o == null || o == DoseOutcome.SNOOZED) && !effectiveAt.isAfter(now)
    }

    fun isPendingAction(): Boolean = parsedOutcome == null || parsedOutcome == DoseOutcome.SNOOZED
}

data class MedicationReminder(
    val id: String,
    val medicationId: String,
    val medicine: String,
    val times: List<LocalTime>,
    val active: Boolean,
    val scheduleType: MedicationScheduleType = MedicationScheduleType.DAILY,
    val daysOfWeek: Set<DayOfWeek> = emptySet(),
    val intervalDays: Int? = null,
    val anchorDate: LocalDate? = null,
    val mealRelation: MealRelation = MealRelation.NONE,
    val medForm: MedForm = MedForm.PILL,
    val doseLabel: String? = null,
    val snoozeMinutes: Int = 15,
)

data class AlertPrefs(
    val muted: Boolean = false,
    val medications: Boolean = true,
    val reports: Boolean = true,
    val feedIntervalMin: Int? = null,
    val refillAlerts: Boolean = true,
    val feedingReminderTimes: List<LocalTime> = emptyList(),
)

/** Deterministic medication adherence summary calculated from scheduled slots and recorded dose logs. */
data class AdherenceSummary(
    val taken: Int,
    val skipped: Int,
    val snoozed: Int,
    val missed: Int,
    val totalDue: Int,
    val adherencePercent: Double?,
)

data class DailyAdherencePoint(val day: LocalDate, val taken: Int, val due: Int) {
    val percent: Double? get() = if (due == 0) null else (taken * 100.0) / due
}

object MedicationAdherence {
    fun summarize(slots: List<DoseSlot>, now: Instant): AdherenceSummary {
        var taken = 0
        var skipped = 0
        var snoozed = 0
        var missed = 0
        slots.forEach { slot ->
            when (slot.parsedOutcome) {
                DoseOutcome.TAKEN -> taken++
                DoseOutcome.SKIPPED -> skipped++
                DoseOutcome.SNOOZED -> {
                    snoozed++
                    if (!slot.effectiveAt.isAfter(now)) missed++
                }
                null -> if (slot.at.isBefore(now)) missed++
            }
        }
        val totalDue = slots.count { !it.at.isAfter(now) || it.parsedOutcome != null }
        val denom = taken + skipped + missed
        val pct = if (denom == 0) null else (taken * 100.0) / denom
        return AdherenceSummary(taken, skipped, snoozed, missed, totalDue, pct)
    }

    fun dailyBreakdown(
        reminders: List<MedicationReminder>,
        logsByReminderAndAt: Map<Pair<String, Long>, DoseOutcome>,
        fromDay: LocalDate,
        toDay: LocalDate,
        zone: ZoneId,
        now: Instant,
    ): List<DailyAdherencePoint> {
        val out = mutableListOf<DailyAdherencePoint>()
        var d = fromDay
        while (!d.isAfter(toDay)) {
            val daySlots = reminders.filter { it.active }.flatMap { r ->
                ReminderSchedule.slots(r, d, zone).map { at ->
                    at to logsByReminderAndAt[r.id to at.toEpochMilli()]
                }
            }
            val due = daySlots.count { (at, o) -> !at.isAfter(now) || o != null }
            val taken = daySlots.count { (_, o) -> o == DoseOutcome.TAKEN }
            out += DailyAdherencePoint(d, taken, due)
            d = d.plusDays(1)
        }
        return out
    }
}

/** Pure schedule rules, unit-tested on the JVM. */
object ReminderSchedule {
    fun parse(times: String): List<LocalTime> = times.split(',').mapNotNull { runCatching { LocalTime.parse(it.trim()) }.getOrNull() }.distinct().sorted()
    fun format(times: List<LocalTime>): String = times.distinct().sorted().joinToString(",") { "%02d:%02d".format(it.hour, it.minute) }

    /**
     * The scheduled time that has most recently come due within [windowMin] minutes before [now], as a key
     * ("2026-12-08T23:55") that identifies that one occurrence. Times just before midnight are found after midnight
     * too. The background check runs every 15 minutes, so a 20-minute window catches every slot; the caller fires
     * only when the key differs from the last one it fired, so each slot alerts exactly once.
     */
    fun dueOccurrence(times: List<LocalTime>, now: java.time.ZonedDateTime, windowMin: Long = 20): String? =
        times.flatMap { t -> listOf(now.toLocalDate(), now.toLocalDate().minusDays(1)).map { d -> java.time.ZonedDateTime.of(d, t, now.zone) } }
            .filter { !it.isAfter(now) && java.time.Duration.between(it, now).toMinutes() < windowMin }
            .maxOrNull()?.let { "${it.toLocalDate()}T%02d:%02d".format(it.hour, it.minute) }

    fun parseDays(raw: String?): Set<DayOfWeek> = raw.orEmpty().split(',')
        .mapNotNull { it.trim().toIntOrNull()?.let { n -> runCatching { DayOfWeek.of(n) }.getOrNull() } }
        .toSet()

    fun formatDays(days: Set<DayOfWeek>): String = days.sortedBy { it.value }.joinToString(",") { it.value.toString() }

    fun matchesDay(r: MedicationReminder, day: LocalDate): Boolean = when (r.scheduleType) {
        MedicationScheduleType.DAILY -> true
        MedicationScheduleType.WEEKDAYS -> r.daysOfWeek.isEmpty() || day.dayOfWeek in r.daysOfWeek
        MedicationScheduleType.INTERVAL_DAYS -> {
            val interval = (r.intervalDays ?: 1).coerceAtLeast(1)
            val anchor = r.anchorDate ?: day
            val diff = ChronoUnit.DAYS.between(anchor, day)
            diff >= 0 && diff % interval == 0L
        }
    }

    /** The next reminder time strictly after [now], in [zone]; null when there are no times. */
    fun next(times: List<LocalTime>, now: Instant, zone: ZoneId): Instant? {
        if (times.isEmpty()) return null
        val local = now.atZone(zone)
        val today = local.toLocalDate()
        return listOf(today, today.plusDays(1)).asSequence()
            .flatMap { d -> times.sorted().asSequence().map { t -> ZonedDateTime.of(d, t, zone).toInstant() } }
            .first { it.isAfter(now) }
    }

    /** Next reminder time strictly after [now] respecting recurring schedule rules (looks ahead up to 95 days). */
    fun next(r: MedicationReminder, now: Instant, zone: ZoneId): Instant? {
        if (!r.active || r.times.isEmpty()) return null
        val today = now.atZone(zone).toLocalDate()
        val sortedTimes = r.times.sorted()
        for (offset in 0L..95L) {
            val d = today.plusDays(offset)
            if (!matchesDay(r, d)) continue
            for (t in sortedTimes) {
                val inst = ZonedDateTime.of(d, t, zone).toInstant()
                if (inst.isAfter(now)) return inst
            }
        }
        return null
    }

    /** Today's slots for [times] in [zone]. */
    fun slots(times: List<LocalTime>, day: LocalDate, zone: ZoneId): List<Instant> = times.sorted().map { ZonedDateTime.of(day, it, zone).toInstant() }

    /** Slots on [day] for a recurring [MedicationReminder]. */
    fun slots(r: MedicationReminder, day: LocalDate, zone: ZoneId): List<Instant> =
        if (!matchesDay(r, day)) emptyList() else slots(r.times, day, zone)

    /** True when the last feed is older than the interval and this feed has not already been alerted. */
    fun feedOverdue(lastFeedId: String?, lastFeedAt: Instant?, intervalMin: Int?, alreadyAlertedFor: String?, now: Instant): Boolean =
        intervalMin != null && intervalMin > 0 && lastFeedId != null && lastFeedAt != null && lastFeedId != alreadyAlertedFor &&
            now.isAfter(lastFeedAt.plusSeconds(intervalMin * 60L))
}
