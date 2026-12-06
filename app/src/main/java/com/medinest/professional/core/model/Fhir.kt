package com.medinest.professional.core.model

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate

/** Plain inputs for the FHIR mapper, so the mapping can be tested without a database. */
data class FhirExportInput(
    val patientId: String,
    val patientNumber: String?,
    val fullName: String,
    val dateOfBirth: LocalDate,
    val sex: Sex,
    val phone: String?,
    val email: String?,
    val allergies: List<FhirAllergy>,
    val conditions: List<FhirCondition>,
    val vitals: List<FhirVital>,
    val labs: List<FhirLab>,
    val medications: List<FhirMedication>,
)

data class FhirAllergy(val id: String, val substance: String, val reaction: String?, val severity: String, val recordedAt: Instant)
data class FhirCondition(val id: String, val name: String, val status: String, val recordedAt: Instant)
data class FhirVital(val id: String, val type: String, val value: Double, val value2: Double?, val at: Instant)
data class FhirLab(val id: String, val testName: String, val valueText: String, val valueNum: Double?, val unit: String, val refLow: Double?, val refHigh: Double?, val date: LocalDate)
data class FhirMedication(val id: String, val name: String, val ingredient: String, val dosageText: String, val active: Boolean, val startedOn: LocalDate?)

/**
 * HL7 FHIR R4 mapping (Part 16). Produces a `collection` Bundle with Patient, AllergyIntolerance, Condition,
 * Observation (vital signs with LOINC codes and UCUM units; lab results with their printed name only, because
 * laboratories' names are not reliably mappable to LOINC) and MedicationStatement.
 * Only verified laboratory values are passed in. Nothing is inferred.
 */
object FhirR4 {
    private data class VitalCode(val loinc: String, val display: String, val unit: String, val ucum: String)

    private val VITALS = mapOf(
        "HEART_RATE" to VitalCode("8867-4", "Heart rate", "beats/minute", "/min"),
        "RESPIRATORY_RATE" to VitalCode("9279-1", "Respiratory rate", "breaths/minute", "/min"),
        "TEMPERATURE" to VitalCode("8310-5", "Body temperature", "°C", "Cel"),
        "OXYGEN_SATURATION" to VitalCode("59408-5", "Oxygen saturation in Arterial blood by Pulse oximetry", "%", "%"),
        "WEIGHT" to VitalCode("29463-7", "Body weight", "kg", "kg"),
        "HEIGHT" to VitalCode("8302-2", "Body height", "cm", "cm"),
        "BMI" to VitalCode("39156-5", "Body mass index (BMI) [Ratio]", "kg/m2", "kg/m2"),
    )

    private fun coding(system: String, code: String, display: String) =
        JSONObject().put("coding", JSONArray().put(JSONObject().put("system", system).put("code", code).put("display", display)))

    private fun loinc(code: String, display: String) = coding("http://loinc.org", code, display).put("text", display)
    private fun category(code: String) = JSONArray().put(coding("http://terminology.hl7.org/CodeSystem/observation-category", code, code.replace('-', ' ')))
    private fun ref(type: String, id: String) = JSONObject().put("reference", "$type/$id")
    private fun qty(v: Double, unit: String, ucum: String?) = JSONObject().put("value", v).put("unit", unit).apply { if (ucum != null) put("system", "http://unitsofmeasure.org").put("code", ucum) }

    fun bundle(input: FhirExportInput, generatedAt: Instant): JSONObject {
        val pid = input.patientId
        val entries = JSONArray()
        fun add(r: JSONObject) = entries.put(JSONObject().put("fullUrl", "urn:uuid:${r.getString("id")}").put("resource", r))

        add(JSONObject().put("resourceType", "Patient").put("id", pid).apply {
            input.patientNumber?.let { put("identifier", JSONArray().put(JSONObject().put("system", "urn:medinest:patient-number").put("value", it))) }
            put("name", JSONArray().put(JSONObject().put("text", input.fullName)))
            put("gender", when (input.sex) { Sex.MALE -> "male"; Sex.FEMALE -> "female"; Sex.INTERSEX -> "other"; Sex.UNKNOWN -> "unknown" })
            put("birthDate", input.dateOfBirth.toString())
            val telecom = JSONArray()
            input.phone?.takeIf { it.isNotBlank() }?.let { telecom.put(JSONObject().put("system", "phone").put("value", it)) }
            input.email?.takeIf { it.isNotBlank() }?.let { telecom.put(JSONObject().put("system", "email").put("value", it)) }
            if (telecom.length() > 0) put("telecom", telecom)
        })

        input.allergies.forEach { a ->
            add(JSONObject().put("resourceType", "AllergyIntolerance").put("id", a.id).put("patient", ref("Patient", pid))
                .put("clinicalStatus", coding("http://terminology.hl7.org/CodeSystem/allergyintolerance-clinical", "active", "Active"))
                .put("code", JSONObject().put("text", a.substance))
                .put("recordedDate", a.recordedAt.toString())
                .put("criticality", when (a.severity.uppercase()) { "SEVERE" -> "high"; "MILD", "MODERATE" -> "low"; else -> "unable-to-assess" })
                .apply { a.reaction?.takeIf { it.isNotBlank() }?.let { put("reaction", JSONArray().put(JSONObject().put("manifestation", JSONArray().put(JSONObject().put("text", it))))) } })
        }

        input.conditions.forEach { c ->
            val status = if (c.status.equals("RESOLVED", true)) "resolved" else "active"
            add(JSONObject().put("resourceType", "Condition").put("id", c.id).put("subject", ref("Patient", pid))
                .put("clinicalStatus", coding("http://terminology.hl7.org/CodeSystem/condition-clinical", status, status))
                .put("code", JSONObject().put("text", c.name)).put("recordedDate", c.recordedAt.toString()))
        }

        input.vitals.forEach { v ->
            val obs = JSONObject().put("resourceType", "Observation").put("id", v.id).put("status", "final")
                .put("category", category("vital-signs")).put("subject", ref("Patient", pid)).put("effectiveDateTime", v.at.toString())
            if (v.type == "BLOOD_PRESSURE") {
                obs.put("code", loinc("85354-9", "Blood pressure panel with all children optional"))
                val comps = JSONArray().put(JSONObject().put("code", loinc("8480-6", "Systolic blood pressure")).put("valueQuantity", qty(v.value, "mmHg", "mm[Hg]")))
                v.value2?.let { comps.put(JSONObject().put("code", loinc("8462-4", "Diastolic blood pressure")).put("valueQuantity", qty(it, "mmHg", "mm[Hg]"))) }
                obs.put("component", comps)
            } else {
                val c = VITALS[v.type] ?: return@forEach
                obs.put("code", loinc(c.loinc, c.display)).put("valueQuantity", qty(v.value, c.unit, c.ucum))
            }
            add(obs)
        }

        input.labs.forEach { l ->
            add(JSONObject().put("resourceType", "Observation").put("id", l.id).put("status", "final")
                .put("category", category("laboratory")).put("subject", ref("Patient", pid))
                .put("code", JSONObject().put("text", l.testName)).put("effectiveDateTime", l.date.toString())
                .apply {
                    if (l.valueNum != null) put("valueQuantity", qty(l.valueNum, l.unit, null)) else put("valueString", l.valueText)
                    if (l.refLow != null || l.refHigh != null) put("referenceRange", JSONArray().put(JSONObject().apply {
                        l.refLow?.let { put("low", qty(it, l.unit, null)) }; l.refHigh?.let { put("high", qty(it, l.unit, null)) }
                    }))
                })
        }

        input.medications.forEach { m ->
            add(JSONObject().put("resourceType", "MedicationStatement").put("id", m.id).put("status", if (m.active) "active" else "stopped")
                .put("subject", ref("Patient", pid))
                .put("medicationCodeableConcept", JSONObject().put("text", listOf(m.name, m.ingredient.takeIf { it.isNotBlank() && !it.equals(m.name, true) }?.let { "($it)" }).filterNotNull().joinToString(" ")))
                .apply {
                    m.startedOn?.let { put("effectivePeriod", JSONObject().put("start", it.toString())) }
                    if (m.dosageText.isNotBlank()) put("dosage", JSONArray().put(JSONObject().put("text", m.dosageText)))
                })
        }

        return JSONObject().put("resourceType", "Bundle").put("id", java.util.UUID.randomUUID().toString()).put("type", "collection")
            .put("timestamp", generatedAt.toString()).put("entry", entries)
    }
}
