package com.medinest.professional.core.model

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate

/** Plain inputs for the FHIR mapper, so the mapping can be tested without a database. */
data class FhirEncounter(val id: String, val at: Instant, val chiefComplaint: String, val clinicianName: String?)
data class FhirImmunization(val id: String, val vaccine: String, val date: LocalDate, val lotNumber: String?, val site: String?)
data class FhirCarePlan(val id: String, val title: String, val goals: String, val status: String, val startDate: LocalDate)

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
    val encounters: List<FhirEncounter> = emptyList(),
    val immunizations: List<FhirImmunization> = emptyList(),
    val carePlans: List<FhirCarePlan> = emptyList(),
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

        input.encounters.forEach { e ->
            add(JSONObject().put("resourceType", "Encounter").put("id", e.id).put("status", "finished")
                .put("class", coding("http://terminology.hl7.org/CodeSystem/v3-ActCode", "AMB", "ambulatory").getJSONArray("coding").getJSONObject(0))
                .put("subject", ref("Patient", pid))
                .put("period", JSONObject().put("start", e.at.toString()))
                .put("reasonCode", JSONArray().put(JSONObject().put("text", e.chiefComplaint))))
        }

        input.immunizations.forEach { im ->
            add(JSONObject().put("resourceType", "Immunization").put("id", im.id).put("status", "completed")
                .put("patient", ref("Patient", pid))
                .put("vaccineCode", JSONObject().put("text", im.vaccine))
                .put("occurrenceDateTime", im.date.toString())
                .apply {
                    im.lotNumber?.takeIf { it.isNotBlank() }?.let { put("lotNumber", it) }
                    im.site?.takeIf { it.isNotBlank() }?.let { put("site", JSONObject().put("text", it)) }
                })
        }

        input.carePlans.forEach { cp ->
            add(JSONObject().put("resourceType", "CarePlan").put("id", cp.id)
                .put("status", if (cp.status.equals("COMPLETED", true)) "completed" else "active")
                .put("intent", "plan").put("subject", ref("Patient", pid)).put("title", cp.title)
                .put("description", cp.goals).put("period", JSONObject().put("start", cp.startDate.toString())))
        }

        return JSONObject().put("resourceType", "Bundle").put("id", java.util.UUID.randomUUID().toString()).put("type", "collection")
            .put("timestamp", generatedAt.toString()).put("entry", entries)
    }

    data class ParsedPatient(val fullName: String, val dob: LocalDate?, val sex: Sex, val phone: String?, val email: String?)
    data class FhirImportPreview(
        val patient: ParsedPatient?,
        val allergies: List<FhirAllergy>,
        val conditions: List<FhirCondition>,
        val vitals: List<FhirVital>,
        val labs: List<FhirLab>,
        val medications: List<FhirMedication>,
        val warnings: List<String>,
    ) {
        val totalRecords get() = allergies.size + conditions.size + vitals.size + labs.size + medications.size
    }

    private val LOINC_TO_VITAL = VITALS.entries.associate { (k, v) -> v.loinc to k }

    /** Parses an HL7 FHIR R4 Bundle for clinician preview before importing. Unrecognized resource types are noted, never guessed. */
    fun parseImportBundle(rawJson: String): FhirImportPreview {
        val root = runCatching { JSONObject(rawJson) }.getOrElse { throw ValidationException("fhir", "Invalid JSON bundle") }
        if (root.optString("resourceType") != "Bundle") throw ValidationException("fhir", "Expected a FHIR Bundle resource")
        val entries = root.optJSONArray("entry") ?: JSONArray()
        var patient: ParsedPatient? = null
        val allergies = mutableListOf<FhirAllergy>()
        val conditions = mutableListOf<FhirCondition>()
        val vitals = mutableListOf<FhirVital>()
        val labs = mutableListOf<FhirLab>()
        val medications = mutableListOf<FhirMedication>()
        val warnings = mutableListOf<String>()

        for (i in 0 until entries.length()) {
            val r = entries.optJSONObject(i)?.optJSONObject("resource") ?: continue
            when (val type = r.optString("resourceType")) {
                "Patient" -> {
                    val n = r.optJSONArray("name")?.optJSONObject(0)?.let { o ->
                        o.optString("text").ifBlank {
                            listOfNotNull(
                                o.optJSONArray("given")?.optString(0)?.takeIf { it.isNotBlank() },
                                o.optString("family").takeIf { it.isNotBlank() },
                            ).joinToString(" ")
                        }
                    }.orEmpty().trim()
                    val dob = runCatching { r.optString("birthDate").takeIf { it.isNotBlank() }?.let(LocalDate::parse) }.getOrNull()
                    val sex = when (r.optString("gender").lowercase()) {
                        "male" -> Sex.MALE; "female" -> Sex.FEMALE; "other" -> Sex.INTERSEX; else -> Sex.UNKNOWN
                    }
                    val tel = r.optJSONArray("telecom")
                    var phone: String? = null
                    var email: String? = null
                    if (tel != null) for (j in 0 until tel.length()) {
                        val t = tel.optJSONObject(j) ?: continue
                        when (t.optString("system")) {
                            "phone" -> if (phone == null) phone = t.optString("value").takeIf { it.isNotBlank() }
                            "email" -> if (email == null) email = t.optString("value").takeIf { it.isNotBlank() }
                        }
                    }
                    if (n.isNotBlank()) patient = ParsedPatient(n, dob, sex, phone, email)
                }
                "AllergyIntolerance" -> {
                    val sub = r.optJSONObject("code")?.let { it.optString("text").ifBlank { it.optJSONArray("coding")?.optJSONObject(0)?.optString("display") } }.orEmpty().trim()
                    if (sub.isNotBlank()) {
                        val crit = when (r.optString("criticality").lowercase()) { "high" -> "SEVERE"; "low" -> "MILD"; else -> "UNKNOWN" }
                        val rxn = r.optJSONArray("reaction")?.optJSONObject(0)?.optJSONArray("manifestation")?.optJSONObject(0)?.optString("text")?.takeIf { it.isNotBlank() }
                        val at = runCatching { Instant.parse(r.optString("recordedDate")) }.getOrElse { Instant.now() }
                        allergies += FhirAllergy(r.optString("id").ifBlank { java.util.UUID.randomUUID().toString() }, sub, rxn, crit, at)
                    }
                }
                "Condition" -> {
                    val name = r.optJSONObject("code")?.let { it.optString("text").ifBlank { it.optJSONArray("coding")?.optJSONObject(0)?.optString("display") } }.orEmpty().trim()
                    if (name.isNotBlank()) {
                        val stCode = r.optJSONObject("clinicalStatus")?.optJSONArray("coding")?.optJSONObject(0)?.optString("code").orEmpty()
                        val st = if (stCode.equals("resolved", true)) "RESOLVED" else "ACTIVE"
                        val at = runCatching { Instant.parse(r.optString("recordedDate")) }.getOrElse { Instant.now() }
                        conditions += FhirCondition(r.optString("id").ifBlank { java.util.UUID.randomUUID().toString() }, name, st, at)
                    }
                }
                "Observation" -> {
                    val at = runCatching { Instant.parse(r.optString("effectiveDateTime")) }.getOrElse { Instant.now() }
                    val loincCode = r.optJSONObject("code")?.optJSONArray("coding")?.optJSONObject(0)?.optString("code").orEmpty()
                    val catCode = r.optJSONArray("category")?.optJSONObject(0)?.optJSONArray("coding")?.optJSONObject(0)?.optString("code").orEmpty()
                    if (loincCode == "85354-9") {
                        val comps = r.optJSONArray("component")
                        var sys: Double? = null
                        var dia: Double? = null
                        if (comps != null) for (j in 0 until comps.length()) {
                            val c = comps.optJSONObject(j) ?: continue
                            val cc = c.optJSONObject("code")?.optJSONArray("coding")?.optJSONObject(0)?.optString("code")
                            val valQ = c.optJSONObject("valueQuantity")?.optDouble("value", Double.NaN)?.takeIf { !it.isNaN() }
                            if (cc == "8480-6") sys = valQ else if (cc == "8462-4") dia = valQ
                        }
                        if (sys != null) vitals += FhirVital(r.optString("id").ifBlank { java.util.UUID.randomUUID().toString() }, "BLOOD_PRESSURE", sys, dia, at)
                    } else if (LOINC_TO_VITAL.containsKey(loincCode) && LOINC_TO_VITAL[loincCode] != "BMI") {
                        val v = r.optJSONObject("valueQuantity")?.optDouble("value", Double.NaN)?.takeIf { !it.isNaN() }
                        if (v != null) vitals += FhirVital(r.optString("id").ifBlank { java.util.UUID.randomUUID().toString() }, LOINC_TO_VITAL.getValue(loincCode), v, null, at)
                    } else if (catCode.equals("laboratory", true) || r.optJSONObject("code")?.optString("text")?.isNotBlank() == true) {
                        val tName = r.optJSONObject("code")?.optString("text").orEmpty().trim()
                        if (tName.isNotBlank()) {
                            val vq = r.optJSONObject("valueQuantity")
                            val num = vq?.optDouble("value", Double.NaN)?.takeIf { !it.isNaN() }
                            val unit = vq?.optString("unit").orEmpty()
                            val vText = num?.toString() ?: r.optString("valueString").trim()
                            val refRange = r.optJSONArray("referenceRange")?.optJSONObject(0)
                            val lo = refRange?.optJSONObject("low")?.optDouble("value", Double.NaN)?.takeIf { !it.isNaN() }
                            val hi = refRange?.optJSONObject("high")?.optDouble("value", Double.NaN)?.takeIf { !it.isNaN() }
                            val date = runCatching { LocalDate.parse(r.optString("effectiveDateTime").take(10)) }.getOrElse { LocalDate.now() }
                            if (vText.isNotBlank()) labs += FhirLab(r.optString("id").ifBlank { java.util.UUID.randomUUID().toString() }, tName, vText, num, unit, lo, hi, date)
                        }
                    }
                }
                "MedicationStatement" -> {
                    val mName = r.optJSONObject("medicationCodeableConcept")?.optString("text").orEmpty().trim()
                    if (mName.isNotBlank()) {
                        val active = r.optString("status").equals("active", true)
                        val dosage = r.optJSONArray("dosage")?.optJSONObject(0)?.optString("text").orEmpty()
                        val start = runCatching { r.optJSONObject("effectivePeriod")?.optString("start")?.takeIf { it.isNotBlank() }?.let(LocalDate::parse) }.getOrNull()
                        medications += FhirMedication(r.optString("id").ifBlank { java.util.UUID.randomUUID().toString() }, mName, mName, dosage, active, start)
                    }
                }
                else -> if (type.isNotBlank()) warnings += "Skipped unsupported resource type: $type"
            }
        }
        return FhirImportPreview(patient, allergies, conditions, vitals, labs, medications, warnings.distinct())
    }
}
