package com.medinest.professional.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class LabParsingTest {
    private fun p(line: String) = LabTextParser.parseLine(line, 1)

    @Test fun parsesCommonLayouts() {
        val hb = p("Haemoglobin 11.2 g/dL 13.0 - 17.0 L")!!
        assertEquals("Haemoglobin", hb.testName)
        assertEquals(11.2, hb.valueNum!!, 1e-9)
        assertEquals("g/dL", hb.unit)
        assertEquals(13.0, hb.refLow!!, 1e-9)
        assertEquals(17.0, hb.refHigh!!, 1e-9)
        assertEquals("L", hb.labFlag)
        assertEquals(ResultSource.OCR, hb.source)

        val wbc = p("WBC 7.5 x10^9/L (4.0-11.0)")!!
        assertEquals("x10^9/L", wbc.unit)
        assertEquals(4.0, wbc.refLow!!, 1e-9)

        val b12 = p("Vitamin B12 450 pg/mL 200-900")!!
        assertEquals("Vitamin B12", b12.testName)
        assertEquals(450.0, b12.valueNum!!, 1e-9)

        val plt = p("Platelets: 250 10^3/uL 150 - 400")!!
        assertEquals("Platelets", plt.testName)
        assertEquals("10^3/uL", plt.unit)

        val cr = p("Creatinine 1,4 mg/dL 0,7-1,3 H")!!
        assertEquals(1.4, cr.valueNum!!, 1e-9)
        assertEquals(1.3, cr.refHigh!!, 1e-9)
        assertEquals("H", cr.labFlag)

        val ldl = p("LDL Cholesterol 130 mg/dL < 100")!!
        assertNull(ldl.refLow)
        assertEquals(100.0, ldl.refHigh!!, 1e-9)
    }

    @Test fun skipsNonResultLines() {
        listOf("Date: 12/03/2026", "Patient Name Ali 34", "Page 1 of 2", "Urine Protein Negative", "12345", "").forEach { assertNull(it, p(it)) }
    }

    @Test fun referenceStatusUsesOnlyLabInterval() {
        assertEquals(RefStatus.BELOW, LabMath.refStatus(LabResult(valueNum = 11.2, refLow = 13.0, refHigh = 17.0)))
        assertEquals(RefStatus.WITHIN, LabMath.refStatus(LabResult(valueNum = 14.0, refLow = 13.0, refHigh = 17.0)))
        assertEquals(RefStatus.ABOVE, LabMath.refStatus(LabResult(valueNum = 130.0, refHigh = 100.0)))
        assertEquals(RefStatus.UNKNOWN, LabMath.refStatus(LabResult(valueNum = 5.0)))
        assertEquals(RefStatus.UNKNOWN, LabMath.refStatus(LabResult(valueText = "Negative")))
    }

    @Test fun changeRequiresMatchingUnits() {
        val now = LabResult(testName = "Hb", valueNum = 12.0, unit = "g/dL")
        val before = LabResult(testName = "Hb", valueNum = 10.0, unit = "g/dL")
        val c = LabMath.change(now, before, LocalDate.of(2026, 1, 1))!!
        assertEquals(2.0, c.delta, 1e-9)
        assertEquals(20.0, c.percent!!, 1e-9)
        assertNull(LabMath.change(now, before.copy(unit = "g/L"), LocalDate.of(2026, 1, 1)))
    }
}
