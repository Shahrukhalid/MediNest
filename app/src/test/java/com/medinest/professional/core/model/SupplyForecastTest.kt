package com.medinest.professional.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SupplyForecastTest {
    @Test fun dosesPerDayFollowsTheSchedule() {
        assertEquals(2.0, SupplyForecast.dosesPerDay(2, "DAILY", 0, null), 1e-9)
        assertEquals(3 / 7.0, SupplyForecast.dosesPerDay(1, "WEEKDAYS", 3, null), 1e-9)
        assertEquals(0.5, SupplyForecast.dosesPerDay(1, "INTERVAL_DAYS", 0, 2), 1e-9)
    }

    @Test fun daysLeftRoundsDown() {
        assertEquals(6, SupplyForecast.daysLeft(13, 2.0))
        assertNull(SupplyForecast.daysLeft(10, 0.0))
    }

    @Test fun eachCountdownPointIsAnnouncedOnce() {
        assertNull(SupplyForecast.alertDue(9, null))
        assertEquals(7, SupplyForecast.alertDue(7, null))
        assertNull(SupplyForecast.alertDue(5, 7))
        assertEquals(3, SupplyForecast.alertDue(2, 7))
        assertEquals(1, SupplyForecast.alertDue(0, 3))
        assertNull(SupplyForecast.alertDue(0, 1))
    }

    @Test fun labRangeBarPlacesTheValue() {
        assertEquals(1 / 3.0, LabMath.rangePosition(4.0, 4.0, 10.0), 1e-9)
        assertEquals(2 / 3.0, LabMath.rangePosition(10.0, 4.0, 10.0), 1e-9)
        assertEquals(0.5, LabMath.rangePosition(7.0, 4.0, 10.0), 1e-9)
        assertEquals(1.0, LabMath.rangePosition(100.0, 4.0, 10.0), 1e-9)
        assertEquals(0.0, LabMath.rangePosition(-5.0, 4.0, 10.0), 1e-9)
    }
}
