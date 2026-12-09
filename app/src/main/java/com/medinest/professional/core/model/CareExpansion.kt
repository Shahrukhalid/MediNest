package com.medinest.professional.core.model

import java.time.Duration
import java.time.Instant
import java.time.LocalDate

enum class MealType(val label: String) {
    BREAKFAST("Breakfast"),
    LUNCH("Lunch"),
    DINNER("Dinner"),
    SNACK("Snack"),
    SUPPLEMENT("Supplement"),
    OTHER("Other"),
}

data class NutritionLog(
    val id: String,
    val at: Instant,
    val mealType: MealType,
    val foodItems: String,
    val portion: String?,
    val caloriesKcal: Int?,
    val notes: String?,
    val source: EntrySource,
)

enum class DietaryCategory(val label: String) {
    ALLERGY_AVOIDANCE("Allergy avoidance"),
    INTOLERANCE("Intolerance"),
    MEDICAL_DIET("Medical diet"),
    RELIGIOUS_CULTURAL("Religious / cultural"),
    TEXTURE("Texture modification"),
    OTHER("Other"),
}

data class DietaryRestriction(
    val id: String,
    val restriction: String,
    val category: DietaryCategory,
    val notes: String?,
    val isActive: Boolean,
    val source: EntrySource,
    val recordedAt: Instant,
)

enum class FluidType(val label: String) {
    WATER("Water"),
    ORAL_REHYDRATION("Oral rehydration"),
    MILK("Milk"),
    JUICE("Juice"),
    BROTH("Broth / soup"),
    TEA("Tea / herbal"),
    IV_FLUID("IV fluid"),
    OTHER("Other"),
}

data class HydrationLog(
    val id: String,
    val at: Instant,
    val fluidType: FluidType,
    val amountMl: Double,
    val notes: String?,
    val source: EntrySource,
)

enum class SymptomSeverity(val label: String, val range: IntRange) {
    MILD("Mild", 1..3),
    MODERATE("Moderate", 4..6),
    SEVERE("Severe", 7..10);

    companion object {
        fun fromScore(score: Int): SymptomSeverity = when {
            score <= 3 -> MILD
            score <= 6 -> MODERATE
            else -> SEVERE
        }
    }
}

enum class SymptomStatus(val label: String) {
    ONGOING("Ongoing"),
    IMPROVING("Improving"),
    RESOLVED("Resolved"),
}

data class SymptomLog(
    val id: String,
    val at: Instant,
    val symptomType: String,
    val severity: Int,
    val severityLabel: SymptomSeverity,
    val durationMin: Int?,
    val status: SymptomStatus,
    val notes: String?,
    val source: EntrySource,
)

enum class ActivityCategory(val label: String) {
    MOBILITY("Mobility"),
    EXERCISE("Exercise"),
    REHABILITATION("Rehabilitation"),
    PHYSIOTHERAPY("Physiotherapy"),
    DAILY_LIVING("Daily living"),
}

enum class ActivityIntensity(val label: String) {
    ASSISTED("Assisted"),
    LIGHT("Light"),
    MODERATE("Moderate"),
    VIGOROUS("Vigorous"),
}

data class PhysicalActivityLog(
    val id: String,
    val at: Instant,
    val category: ActivityCategory,
    val activityName: String,
    val durationMin: Int,
    val intensity: ActivityIntensity,
    val mobilityAid: String?,
    val painDuring: Boolean?,
    val notes: String?,
    val source: EntrySource,
)

enum class MaternalPhase(val label: String) {
    PREGNANCY("Pregnancy"),
    POSTPARTUM("Postpartum"),
}

data class MaternalHealthRecord(
    val id: String,
    val recordedDate: LocalDate,
    val phase: MaternalPhase,
    val gestationalWeeks: Int?,
    val gestationalDays: Int?,
    val postpartumDays: Int?,
    val fundalHeightCm: Double?,
    val fetalHeartRateBpm: Int?,
    val fetalMovements: String?,
    val bleedingLevel: String?,
    val bloodPressureNote: String?,
    val lactationStatus: String?,
    val incisionStatus: String?,
    val notes: String?,
    val source: EntrySource,
)

enum class MoodLevel(val score: Int, val label: String) {
    VERY_LOW(1, "Very low"),
    LOW(2, "Low"),
    NEUTRAL(3, "Neutral"),
    GOOD(4, "Good"),
    GREAT(5, "Great");

    companion object {
        fun fromScore(s: Int): MoodLevel = entries.firstOrNull { it.score == s } ?: NEUTRAL
    }
}

data class MentalWellnessLog(
    val id: String,
    val at: Instant,
    val moodScore: Int,
    val moodLabel: MoodLevel,
    val stressLevel: Int,
    val sleepQualityRating: Int?,
    val triggers: String?,
    val copingNotes: String?,
    val journalNote: String?,
    val isPrivate: Boolean,
    val source: EntrySource,
)

enum class CarePlanCategory(val label: String) {
    GENERAL("General care"),
    CHRONIC_CARE("Chronic care"),
    POST_OP_REHAB("Post-op & rehab"),
    PEDIATRIC("Pediatric care"),
    MATERNAL("Maternal care"),
    NUTRITION("Nutrition"),
    MEDICATION("Medication"),
}

enum class CarePlanStatus(val label: String) {
    DRAFT("Draft — awaiting clinician approval"),
    APPROVED("Approved"),
    COMPLETED("Completed"),
    DISCONTINUED("Discontinued"),
}

enum class CarePlanTaskStatus(val label: String) {
    PENDING("Pending"),
    COMPLETED("Completed"),
    SKIPPED("Skipped"),
}

data class CarePlanTask(
    val id: String,
    val carePlanId: String,
    val title: String,
    val frequency: String?,
    val dueDate: LocalDate?,
    val status: CarePlanTaskStatus,
    val completedAt: Instant?,
    val completedBy: String?,
    val notes: String?,
)

data class CarePlan(
    val id: String,
    val patientId: String,
    val title: String,
    val category: CarePlanCategory,
    val goals: String,
    val instructions: String?,
    val status: CarePlanStatus,
    val authoredBy: String,
    val authorName: String?,
    val approvedBy: String?,
    val approverName: String?,
    val approvedAt: Instant?,
    val startDate: LocalDate,
    val targetEndDate: LocalDate?,
    val followUpDate: LocalDate?,
    val reviewNotes: String?,
    val tasks: List<CarePlanTask> = emptyList(),
) {
    val isApproved: Boolean get() = status == CarePlanStatus.APPROVED || status == CarePlanStatus.COMPLETED
}

enum class TimelineCategory(val label: String) {
    CLINICAL("Clinical"),
    MEDICINES("Medicines"),
    CARE("Care & Wellness"),
    RECORDS("Records & Visits"),
    AUDIT("Audit log"),
}

data class UnifiedTimelineItem(
    val id: String,
    val category: TimelineCategory,
    val kindLabel: String,
    val title: String,
    val detail: String?,
    val sourceLabel: String?,
    val at: Instant,
)

/** Deterministic summaries computed strictly from stored care records. */
object CareStats {
    data class HydrationSummary24h(val totalMl: Double, val count: Int, val byFluid: Map<FluidType, Double>)
    data class NutritionSummary24h(val mealCount: Int, val totalCaloriesKcal: Int)
    data class ActivitySummary7d(val totalMinutes: Int, val sessionCount: Int)

    fun hydration24h(logs: List<HydrationLog>, now: Instant): HydrationSummary24h {
        val from = now.minus(Duration.ofHours(24))
        val recent = logs.filter { !it.at.isBefore(from) && !it.at.isAfter(now) }
        return HydrationSummary24h(
            totalMl = recent.sumOf { it.amountMl },
            count = recent.size,
            byFluid = recent.groupBy { it.fluidType }.mapValues { (_, items) -> items.sumOf { it.amountMl } },
        )
    }

    fun nutrition24h(logs: List<NutritionLog>, now: Instant): NutritionSummary24h {
        val from = now.minus(Duration.ofHours(24))
        val recent = logs.filter { !it.at.isBefore(from) && !it.at.isAfter(now) }
        return NutritionSummary24h(recent.size, recent.sumOf { it.caloriesKcal ?: 0 })
    }

    fun activity7d(logs: List<PhysicalActivityLog>, now: Instant): ActivitySummary7d {
        val from = now.minus(Duration.ofDays(7))
        val recent = logs.filter { !it.at.isBefore(from) && !it.at.isAfter(now) }
        return ActivitySummary7d(recent.sumOf { it.durationMin }, recent.size)
    }

    fun carePlanProgress(tasks: List<CarePlanTask>): Pair<Int, Int> {
        val completed = tasks.count { it.status == CarePlanTaskStatus.COMPLETED }
        return completed to tasks.size
    }
}

/**
 * Pregnancy at a glance from the first day of the last period (LMP): due date by Naegele's rule (LMP + 280 days),
 * current week and trimester, and the antenatal contacts WHO recommends (2016: first by 12 weeks, then 20, 26, 30,
 * 34, 36, 38 and 40 weeks). Dates are estimates; an ultrasound date from the doctor takes precedence.
 */
object PregnancyGuide {
    val CONTACT_WEEKS = listOf(12, 20, 26, 30, 34, 36, 38, 40)

    data class Status(val dueDate: LocalDate, val weeks: Int, val days: Int, val trimester: Int, val daysToGo: Long, val nextContactWeek: Int?, val nextContactDate: LocalDate?)

    /** Null when [lmp] is in the future or more than 44 weeks ago (not a current pregnancy). */
    fun status(lmp: LocalDate, today: LocalDate): Status? {
        val elapsed = java.time.temporal.ChronoUnit.DAYS.between(lmp, today)
        if (elapsed < 0 || elapsed > 44 * 7) return null
        val weeks = (elapsed / 7).toInt()
        val due = lmp.plusDays(280)
        val next = CONTACT_WEEKS.firstOrNull { lmp.plusWeeks(it.toLong()) >= today }
        return Status(due, weeks, (elapsed % 7).toInt(), when { weeks < 13 -> 1; weeks < 28 -> 2; else -> 3 },
            java.time.temporal.ChronoUnit.DAYS.between(today, due), next, next?.let { lmp.plusWeeks(it.toLong()) })
    }
}
