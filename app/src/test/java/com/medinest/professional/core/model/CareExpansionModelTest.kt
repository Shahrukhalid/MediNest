package com.medinest.professional.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class CareExpansionModelTest {
    private val now = Instant.parse("2026-12-07T12:00:00Z")

    @Test fun medicationRefillAlertTriggersAtThreshold() {
        val low = PatientMedication(
            id = "1", medicineName = "Amlodipine", activeIngredient = "Amlodipine",
            strength = "5mg", dosage = "1 tablet", route = "Oral", frequency = "Once daily",
            status = MedicationStatus.ACTIVE, source = MedicationSource.PRESCRIBED_HERE,
            startedOn = null, stoppedOn = null, stopReason = null, lastReviewedAt = null,
            remainingDoses = 4, refillThreshold = 5, refillAlertEnabled = true,
        )
        assertTrue(low.needsRefill)
        assertFalse(low.copy(remainingDoses = 10).needsRefill)
        assertFalse(low.copy(refillAlertEnabled = false).needsRefill)
        assertFalse(low.copy(status = MedicationStatus.STOPPED).needsRefill)
    }

    @Test fun pediatricFeedingAndSleepStatsIncludeSolidsDayNightAndWakes() {
        val feeds = listOf(
            FeedingLog("f1", now.minusSeconds(3600), FeedType.BREAST, BreastSide.LEFT, 15, null, null, source = EntrySource.CAREGIVER),
            FeedingLog("f2", now.minusSeconds(7200), FeedType.FORMULA, null, null, 120.0, null, source = EntrySource.CAREGIVER),
            FeedingLog("f3", now.minusSeconds(10800), FeedType.SOLIDS, null, null, 60.0, null, foodItem = "Oatmeal", quantityUnit = "g", source = EntrySource.CAREGIVER),
        )
        val f24 = PediatricStats.feeding24h(feeds, now)
        assertEquals(3, f24.count)
        assertEquals(180.0, f24.totalMl, 0.01)
        assertEquals(15, f24.breastMinutes)
        assertEquals(1, f24.solidsCount)

        val sleeps = listOf(
            SleepLog("s1", now.minusSeconds(3600 * 10), now.minusSeconds(3600 * 4), SleepKind.NIGHT, null, wakeCount = 2),
            SleepLog("s2", now.minusSeconds(3600 * 2), now.minusSeconds(3600 * 1), SleepKind.NAP, null),
            SleepLog("s3", now.minusSeconds(3600 * 6), now.minusSeconds(3600 * 6), SleepKind.WAKE_PERIOD, null),
        )
        val s24 = PediatricStats.sleepSummary24h(sleeps, now)
        assertEquals(360L, s24.nightMinutes)
        assertEquals(60L, s24.dayMinutes)
        assertEquals(420L, s24.totalMinutes)
        assertEquals(3, s24.wakeEvents)
    }

    @Test fun careStatsComputeHydrationNutritionActivityAndCarePlanProgress() {
        val hyd = listOf(
            HydrationLog("h1", now.minusSeconds(3600), FluidType.WATER, 250.0, null, EntrySource.CAREGIVER),
            HydrationLog("h2", now.minusSeconds(7200), FluidType.ORAL_REHYDRATION, 200.0, null, EntrySource.CAREGIVER),
            HydrationLog("h3", now.minusSeconds(90_000), FluidType.WATER, 500.0, null, EntrySource.CAREGIVER),
        )
        val h24 = CareStats.hydration24h(hyd, now)
        assertEquals(450.0, h24.totalMl, 0.01)
        assertEquals(2, h24.count)

        val meals = listOf(
            NutritionLog("n1", now.minusSeconds(1000), MealType.BREAKFAST, "Eggs", "2", 320, null, EntrySource.CAREGIVER),
            NutritionLog("n2", now.minusSeconds(2000), MealType.LUNCH, "Soup", "1 bowl", 250, null, EntrySource.CAREGIVER),
        )
        val n24 = CareStats.nutrition24h(meals, now)
        assertEquals(2, n24.mealCount)
        assertEquals(570, n24.totalCaloriesKcal)

        val act = listOf(
            PhysicalActivityLog("p1", now.minusSeconds(3600), ActivityCategory.REHABILITATION, "Walking", 25, ActivityIntensity.LIGHT, "Walker", false, null, EntrySource.CLINICIAN),
            PhysicalActivityLog("p2", now.minusSeconds(86_400 * 10L), ActivityCategory.EXERCISE, "Cycling", 40, ActivityIntensity.MODERATE, null, false, null, EntrySource.PATIENT_REPORTED),
        )
        val a7 = CareStats.activity7d(act, now)
        assertEquals(25, a7.totalMinutes)
        assertEquals(1, a7.sessionCount)

        assertEquals(SymptomSeverity.MILD, SymptomSeverity.fromScore(2))
        assertEquals(SymptomSeverity.MODERATE, SymptomSeverity.fromScore(5))
        assertEquals(SymptomSeverity.SEVERE, SymptomSeverity.fromScore(9))
        assertEquals(MoodLevel.GREAT, MoodLevel.fromScore(5))

        val tasks = listOf(
            CarePlanTask("t1", "cp1", "Check BP", null, null, CarePlanTaskStatus.COMPLETED, now, "doc", null),
            CarePlanTask("t2", "cp1", "Walk 15 min", null, null, CarePlanTaskStatus.PENDING, null, null, null),
        )
        assertEquals(1 to 2, CareStats.carePlanProgress(tasks))
    }
}
