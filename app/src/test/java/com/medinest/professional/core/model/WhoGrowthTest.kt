package com.medinest.professional.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.Duration
import java.time.Instant

/** Verifies the bundled WHO tables and the LMS engine against values computed independently from WHO's daily tables. */
class WhoGrowthTest {
    private val who = WhoGrowth.load { File("src/main/assets/$it").inputStream() }

    @Test fun tablesMatchPublishedWhoValues() {
        // Birth medians (WHO 2006): boys 3.3464 kg / 49.8842 cm / 34.4618 cm; girls 3.2322 kg.
        assertEquals(3.3464, who.lmsAt(GrowthIndicator.WEIGHT_FOR_AGE, Sex.MALE, 0)!!.m, 1e-9)
        assertEquals(3.2322, who.lmsAt(GrowthIndicator.WEIGHT_FOR_AGE, Sex.FEMALE, 0)!!.m, 1e-9)
        assertEquals(49.8842, who.lmsAt(GrowthIndicator.LENGTH_HEIGHT_FOR_AGE, Sex.MALE, 0)!!.m, 1e-9)
        assertEquals(34.4618, who.lmsAt(GrowthIndicator.HEAD_CIRCUMFERENCE_FOR_AGE, Sex.MALE, 0)!!.m, 1e-9)
        // Daily rows: boys wfa day 200 (L 0.1185, M 8.1475, S 0.1092); length switches to height after day 730.
        val r = who.lmsAt(GrowthIndicator.WEIGHT_FOR_AGE, Sex.MALE, 200)!!
        assertEquals(0.1185, r.l, 1e-9); assertEquals(8.1475, r.m, 1e-9); assertEquals(0.1092, r.s, 1e-9)
        assertEquals("L", who.lmsAt(GrowthIndicator.LENGTH_HEIGHT_FOR_AGE, Sex.MALE, 730)!!.kind)
        assertEquals("H", who.lmsAt(GrowthIndicator.LENGTH_HEIGHT_FOR_AGE, Sex.MALE, 731)!!.kind)
    }

    @Test fun zScoresMatchIndependentCalculation() {
        // Expected values computed in Python from WHO daily tables with z = ((y/M)^L − 1)/(L·S).
        assertEquals(-1.3777, who.assess(GrowthIndicator.WEIGHT_FOR_AGE, Sex.MALE, 200, 7.0)!!.zScore, 1e-3)
        assertEquals(-0.5252, who.assess(GrowthIndicator.LENGTH_HEIGHT_FOR_AGE, Sex.FEMALE, 400, 74.0, LengthMethod.RECUMBENT)!!.zScore, 1e-3)
        val median = who.assess(GrowthIndicator.WEIGHT_FOR_AGE, Sex.FEMALE, 0, 3.2322)!!
        assertEquals(0.0, median.zScore, 1e-9)
        assertEquals(50.0, median.percentile, 1e-4)
    }

    @Test fun percentilesFollowStandardNormal() {
        assertEquals(97.725, WhoGrowth.normalCdf(2.0) * 100, 1e-3)
        assertEquals(2.275, WhoGrowth.normalCdf(-2.0) * 100, 1e-3)
        assertEquals(84.134, WhoGrowth.normalCdf(1.0) * 100, 1e-3)
    }

    @Test fun restrictedZBeyondThreeForWeight() {
        val r = who.lmsAt(GrowthIndicator.WEIGHT_FOR_AGE, Sex.MALE, 365)!!
        val sd3 = WhoGrowth.lmsValue(r, 3.0)
        assertEquals(3.0, who.assess(GrowthIndicator.WEIGHT_FOR_AGE, Sex.MALE, 365, sd3)!!.zScore, 1e-6)
        val sd23 = sd3 - WhoGrowth.lmsValue(r, 2.0)
        assertEquals(4.0, who.assess(GrowthIndicator.WEIGHT_FOR_AGE, Sex.MALE, 365, sd3 + sd23)!!.zScore, 1e-6)
    }

    @Test fun lengthMethodAdjustment() {
        val a = who.assess(GrowthIndicator.LENGTH_HEIGHT_FOR_AGE, Sex.MALE, 300, 70.0, LengthMethod.STANDING)!!
        assertEquals(70.7, a.valueUsed, 1e-9)
        val b = who.assess(GrowthIndicator.LENGTH_HEIGHT_FOR_AGE, Sex.MALE, 1000, 90.0, LengthMethod.RECUMBENT)!!
        assertEquals(89.3, b.valueUsed, 1e-9)
    }

    @Test fun nothingIsInventedOutsideCoverage() {
        assertNull(who.assess(GrowthIndicator.WEIGHT_FOR_AGE, Sex.MALE, 1857, 20.0))
        assertNull(who.assess(GrowthIndicator.WEIGHT_FOR_AGE, Sex.UNKNOWN, 100, 6.0))
        assertNull(who.assess(GrowthIndicator.WEIGHT_FOR_AGE, Sex.INTERSEX, 100, 6.0))
    }

    @Test fun pediatricSummaries() {
        val now = Instant.parse("2026-12-05T12:00:00Z")
        val feeds = listOf(
            FeedingLog("1", now.minus(Duration.ofHours(1)), FeedType.FORMULA, null, null, 90.0, null),
            FeedingLog("2", now.minus(Duration.ofHours(30)), FeedType.FORMULA, null, null, 120.0, null),
            FeedingLog("3", now.minus(Duration.ofHours(3)), FeedType.BREAST, BreastSide.LEFT, 15, null, null),
        )
        val f = PediatricStats.feeding24h(feeds, now)
        assertEquals(2, f.count); assertEquals(90.0, f.totalMl, 1e-9); assertEquals(15, f.breastMinutes)
        val sleeps = listOf(SleepLog("a", now.minus(Duration.ofHours(26)), now.minus(Duration.ofHours(22)), SleepKind.NIGHT, null))
        assertEquals(120L, PediatricStats.sleepMinutes24h(sleeps, now))
        assertTrue(PediatricStats.digestion24h(emptyList(), now).counts.isEmpty())
    }
}
