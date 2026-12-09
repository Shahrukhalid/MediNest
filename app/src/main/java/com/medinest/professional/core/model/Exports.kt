package com.medinest.professional.core.model

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** RFC 4180 CSV with protection against spreadsheet formula injection. */
object Csv {
    fun cell(v: String?): String {
        var s = v.orEmpty()
        if (s.isNotEmpty() && s[0] in "=+-@\t\r") s = "'$s" // stop spreadsheets from evaluating the cell
        return if (s.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + s.replace("\"", "\"\"") + "\"" else s
    }

    fun row(values: List<String?>) = values.joinToString(",") { cell(it) } + "\r\n"
}

data class HistoryConsultation(val at: Instant, val doctor: String?, val complaint: String, val assessment: String, val plan: String, val diagnoses: List<String>)
data class HistorySummary(val createdAt: Instant, val reviewedBy: String?, val content: String)

/**
 * Patient history document (printed or saved as PDF through the system print dialog). Recorded data only;
 * AI summaries appear only if a clinician approved them, and are labelled as AI-generated.
 */
object PatientHistoryDocument {
    private val TS = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm").withZone(ZoneId.systemDefault())

    fun lines(
        p: FhirExportInput,
        consultations: List<HistoryConsultation>,
        approvedAi: List<HistorySummary>,
        generatedAt: Instant,
        clinicName: String?,
    ): List<Pair<String, Int>> = buildList {
        add("Patient history" to 2)
        clinicName?.let { add(it to 0) }
        add("${p.fullName} · ${p.patientNumber.orEmpty()}" to 1)
        add("Date of birth ${p.dateOfBirth} (${PatientAge.describe(p.dateOfBirth, generatedAt.atZone(ZoneId.systemDefault()).toLocalDate())}) · ${p.sex.name.lowercase()}" to 0)
        add("Generated ${TS.format(generatedAt)}" to 0)

        fun section(title: String, items: List<String>) {
            add(title to 1)
            if (items.isEmpty()) add("None recorded." to 0) else items.forEach { add("• $it" to 0) }
        }
        section("Allergies", p.allergies.map { "${it.substance} (${it.severity.lowercase()})" + (it.reaction?.takeIf { r -> r.isNotBlank() }?.let { r -> ": $r" } ?: "") })
        section("Medical conditions", p.conditions.map { "${it.name} (${it.status.lowercase()})" })
        section("Current medicines", p.medications.filter { it.active }.map { listOf(it.name, it.dosageText).filter { s -> s.isNotBlank() }.joinToString(" — ") })
        section("Previous medicines", p.medications.filterNot { it.active }.map { it.name })
        section("Consultations (finalized)", consultations.map { c ->
            buildString {
                append(TS.format(c.at)); c.doctor?.let { append(" · $it") }
                append("\nComplaint: ${c.complaint}")
                if (c.assessment.isNotBlank()) append("\nAssessment: ${c.assessment}")
                if (c.diagnoses.isNotEmpty()) append("\nDiagnoses: ${c.diagnoses.joinToString("; ")}")
                if (c.plan.isNotBlank()) append("\nPlan: ${c.plan}")
            }
        })
        section("Vital signs (latest 20)", p.vitals.takeLast(20).map { v ->
            "${TS.format(v.at)} ${v.type.lowercase().replace('_', ' ')}: ${fmt(v.value)}${v.value2?.let { "/${fmt(it)}" } ?: ""}"
        })
        section("Verified laboratory results", p.labs.map { l ->
            "${l.date} ${l.testName}: ${l.valueText} ${l.unit}".trim() +
                if (l.refLow != null || l.refHigh != null) " (laboratory reference ${l.refLow?.let(::fmt) ?: ""}–${l.refHigh?.let(::fmt) ?: ""})" else ""
        })
        if (approvedAi.isNotEmpty()) section("AI-generated summaries approved by a clinician", approvedAi.map { a ->
            "${TS.format(a.createdAt)} · approved by ${a.reviewedBy ?: "—"} · AI-generated\n${a.content}"
        })
        add("This document contains confidential health information." to 0)
    }

    private fun fmt(v: Double) = if (v == Math.floor(v) && !v.isInfinite()) v.toLong().toString() else v.toString()
}

/**
 * One page to take to a doctor's appointment: what they need at a glance (allergies, conditions, current medicines,
 * how well they were taken, latest readings, recent lab values outside the range) and space for the family's questions.
 */
object VisitPrepDocument {
    private val DAY = java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy")

    fun lines(p: FhirExportInput, adherencePercent: Double?, today: LocalDate, questions: List<String> = emptyList()): List<Pair<String, Int>> = buildList {
        add("Visit summary" to 2)
        add(p.fullName to 1)
        add("Born ${DAY.format(p.dateOfBirth)} (${PatientAge.describe(p.dateOfBirth, today)}) · prepared ${DAY.format(today)}" to 0)
        fun section(title: String, items: List<String>, empty: String = "None recorded.") {
            add(title to 1)
            if (items.isEmpty()) add(empty to 0) else items.forEach { add("• $it" to 0) }
        }
        section("Allergies", p.allergies.map { "${it.substance} (${it.severity.lowercase()})" + (it.reaction?.takeIf { r -> r.isNotBlank() }?.let { r -> ": $r" } ?: "") }, "No known allergies.")
        section("Conditions", p.conditions.filter { it.status.equals("ACTIVE", true) }.map { it.name })
        section("Current medicines", p.medications.filter { it.active }.map { listOf(it.name, it.dosageText).filter { s -> s.isNotBlank() }.joinToString(", ") })
        adherencePercent?.let { add("Medicines taken on time over the last 30 days: ${Math.round(it)}%" to 0) }
        val latest = p.vitals.groupBy { it.type }.mapValues { (_, v) -> v.maxBy { it.at } }.values.sortedBy { it.type }
        section("Latest readings", latest.map { v ->
            val value = fmt(v.value) + (v.value2?.let { "/${fmt(it)}" } ?: "")
            "${v.type.lowercase().replace('_', ' ')}: $value (${DAY.format(v.at.atZone(ZoneId.systemDefault()))})"
        })
        val since = today.minusMonths(6)
        section("Lab values outside the range (last 6 months)", p.labs.filter { l ->
            !l.date.isBefore(since) && l.valueNum != null && ((l.refLow != null && l.valueNum < l.refLow) || (l.refHigh != null && l.valueNum > l.refHigh))
        }.sortedByDescending { it.date }.map { l ->
            "${l.testName}: ${l.valueText} ${l.unit}".trim() + " (range ${l.refLow?.let(::fmt) ?: ""}–${l.refHigh?.let(::fmt) ?: ""}, ${DAY.format(l.date)})"
        }, "None.")
        add("Questions for the doctor" to 1)
        val qs = questions.map { it.trim() }.filter { it.isNotEmpty() }
        qs.forEachIndexed { i, q -> add("${i + 1}. $q" to 0) }
        // Room for what comes up at the visit: always at least two blank lines, four when nothing was written.
        repeat(if (qs.isEmpty()) 4 else 2) { add("${qs.size + it + 1}. ________________________________________________" to 0) }
        add("Not a medical record. Prepared from information entered in MediNest." to 0)
    }

    private fun fmt(d: Double) = if (d == Math.floor(d)) d.toLong().toString() else "%.1f".format(java.util.Locale.ROOT, d)
}
