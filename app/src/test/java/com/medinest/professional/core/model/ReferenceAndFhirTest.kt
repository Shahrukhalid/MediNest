package com.medinest.professional.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

class ReferenceAndFhirTest {
    @Test fun parsesRxNavDrugGroupAndIgnoresEmptyGroups() {
        val json = """{"drugGroup":{"name":"amoxicillin","conceptGroup":[{"tty":"BPCK"},
            {"tty":"SCD","conceptProperties":[{"rxcui":"308182","name":"amoxicillin 250 MG Oral Capsule","tty":"SCD"},
            {"rxcui":"308182","name":"duplicate","tty":"SCD"}]},
            {"tty":"SBD","conceptProperties":[{"rxcui":"","name":"no id"}]}]}}"""
        val r = ReferenceParsers.rxnormDrugs(json)
        assertEquals(listOf(DrugConcept("308182", "amoxicillin 250 MG Oral Capsule", "SCD")), r)
        assertTrue(ReferenceParsers.rxnormDrugs("""{"drugGroup":{"name":"zzz"}}""").isEmpty())
    }

    @Test fun parsesOpenFdaLabelSectionsInClinicalOrder() {
        val json = """{"meta":{},"results":[{"effective_time":"20240115","set_id":"abc",
            "openfda":{"brand_name":["Amoxil"],"generic_name":["AMOXICILLIN"]},
            "adverse_reactions":["Diarrhea, rash."],"boxed_warning":["None known"],"indications_and_usage":["Infections."]}]}"""
        val l = ReferenceParsers.openFdaLabel(json)!!
        assertEquals("Amoxil (AMOXICILLIN)", l.title)
        assertEquals(listOf("Boxed warning", "Indications and usage", "Adverse reactions"), l.sections.map { it.title })
        assertEquals("20240115", l.effectiveDate)
        assertNull(ReferenceParsers.openFdaLabel("""{"results":[]}"""))
    }

    @Test fun regionFlagsForeignSources() {
        assertTrue(RegionSettings("PK", true).isForeign(ReferenceSource.RXNORM))
        assertFalse(RegionSettings("us", true).isForeign(ReferenceSource.OPENFDA))
        assertFalse(RegionSettings("", true).isForeign(ReferenceSource.OPENFDA))
    }

    @Test fun fhirBundleUsesLoincUcumAndKeepsLabNamesAsPrinted() {
        val at = Instant.parse("2026-03-01T10:00:00Z")
        val input = FhirExportInput(
            "p1", "MN-000001", "Test Person", LocalDate.of(1980, 1, 2), Sex.FEMALE, "0300", null,
            listOf(FhirAllergy("a1", "Penicillin", "Rash", "SEVERE", at)),
            listOf(FhirCondition("c1", "Asthma", "RESOLVED", at)),
            listOf(FhirVital("v1", "BLOOD_PRESSURE", 120.0, 80.0, at), FhirVital("v2", "HEART_RATE", 72.0, null, at), FhirVital("v3", "UNKNOWN_TYPE", 1.0, null, at)),
            listOf(FhirLab("l1", "Haemoglobin", "11.2", 11.2, "g/dL", 12.0, 15.5, LocalDate.of(2026, 3, 1)), FhirLab("l2", "Urine nitrite", "Negative", null, "", null, null, LocalDate.of(2026, 3, 1))),
            listOf(FhirMedication("m1", "Amoxil", "amoxicillin", "500 mg, oral", true, LocalDate.of(2026, 3, 1))),
        )
        val b = FhirR4.bundle(input, at)
        assertEquals("Bundle", b.getString("resourceType")); assertEquals("collection", b.getString("type"))
        val res = (0 until b.getJSONArray("entry").length()).map { b.getJSONArray("entry").getJSONObject(it).getJSONObject("resource") }
        assertEquals(listOf("Patient", "AllergyIntolerance", "Condition", "Observation", "Observation", "Observation", "Observation", "MedicationStatement"), res.map { it.getString("resourceType") })
        assertEquals("female", res[0].getString("gender"))
        assertEquals("high", res[1].getString("criticality"))
        assertEquals("resolved", res[2].getJSONObject("clinicalStatus").getJSONArray("coding").getJSONObject(0).getString("code"))
        val bp = res[3]
        assertEquals("85354-9", bp.getJSONObject("code").getJSONArray("coding").getJSONObject(0).getString("code"))
        assertEquals("mm[Hg]", bp.getJSONArray("component").getJSONObject(1).getJSONObject("valueQuantity").getString("code"))
        assertEquals("8867-4", res[4].getJSONObject("code").getJSONArray("coding").getJSONObject(0).getString("code"))
        val hb = res[5]
        assertEquals("Haemoglobin", hb.getJSONObject("code").getString("text"))
        assertFalse("lab names are not mapped to LOINC", hb.getJSONObject("code").has("coding"))
        assertEquals(12.0, hb.getJSONArray("referenceRange").getJSONObject(0).getJSONObject("low").getDouble("value"), 0.0)
        assertEquals("Negative", res[6].getString("valueString"))
        assertEquals("Patient/p1", res[7].getJSONObject("subject").getString("reference"))
    }

    @Test fun labPromptContainsVerifiedFactsOnly() {
        val hb = LabResult(testName = "Haemoglobin", valueText = "11.2", valueNum = 11.2, unit = "g/dL", refLow = 12.0, refHigh = 15.5, labFlag = "L", sourcePage = 2)
        val crp = LabResult(testName = "CRP", valueText = "<5", unit = "mg/L")
        val change = LabMath.change(hb, hb.copy(valueText = "12.6", valueNum = 12.6), LocalDate.of(2025, 9, 1))
        val rows = listOf(LabExplainPrompt.Row(hb, LabMath.refStatus(hb), change), LabExplainPrompt.Row(crp, LabMath.refStatus(crp), null))
        val q = LabExplainPrompt.question(LocalDate.of(2026, 3, 1), "46 years", Sex.FEMALE, rows)
        assertTrue(q.contains("Haemoglobin: 11.2 g/dL; laboratory interval 12–15.5; compared with interval: below; laboratory flag: L; previous 12.6 on 2025-09-01, change -1.4"))
        assertTrue(q.contains("CRP: <5 mg/L; no reference interval printed; compared with interval: unknown"))
        val src = LabExplainPrompt.sources(LocalDate.of(2026, 3, 1), rows)
        assertEquals(listOf("Lab result", "Lab result", "Calculated change"), src.map { it.kind })
        assertEquals("Haemoglobin (page 2)", src.first().description)
    }

    @Test fun dateRangeIsInclusiveAndValidated() {
        val r = DateRange(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 31))
        assertTrue(LocalDate.of(2026, 1, 31) in r); assertFalse(LocalDate.of(2026, 2, 1) in r)
        assertTrue(runCatching { DateRange(LocalDate.of(2026, 2, 1), LocalDate.of(2026, 1, 1)) }.isFailure)
    }

    @Test fun fhirImportRoundTripsExportedBundleAndSkipsUnknownResources() {
        val at = Instant.parse("2026-03-01T10:00:00Z")
        val input = FhirExportInput(
            "p1", "MN-000001", "Amina Khan", LocalDate.of(1992, 4, 15), Sex.FEMALE, "+923001234567", "amina@example.com",
            listOf(FhirAllergy("a1", "Penicillin", "Hives", "SEVERE", at)),
            listOf(FhirCondition("c1", "Type 2 Diabetes", "ACTIVE", at)),
            listOf(FhirVital("v1", "BLOOD_PRESSURE", 128.0, 82.0, at), FhirVital("v2", "HEART_RATE", 76.0, null, at)),
            listOf(FhirLab("l1", "HbA1c", "6.8", 6.8, "%", 4.0, 5.6, LocalDate.of(2026, 3, 1))),
            listOf(FhirMedication("m1", "Metformin", "metformin", "500 mg BID", true, LocalDate.of(2026, 3, 1))),
            encounters = listOf(FhirEncounter("e1", at, "Follow-up", "Dr. Khan")),
            immunizations = listOf(FhirImmunization("im1", "Influenza", LocalDate.of(2026, 3, 1), "L123", "Left arm")),
        )
        val json = FhirR4.bundle(input, at).toString()
        val parsed = FhirR4.parseImportBundle(json)
        assertEquals("Amina Khan", parsed.patient?.fullName)
        assertEquals(Sex.FEMALE, parsed.patient?.sex)
        assertEquals(1, parsed.allergies.size)
        assertEquals(1, parsed.conditions.size)
        assertEquals(2, parsed.vitals.size)
        assertEquals(1, parsed.labs.size)
        assertEquals(1, parsed.medications.size)
        assertTrue(parsed.warnings.any { it.contains("Encounter") })
    }
}
