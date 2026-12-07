package com.medinest.professional.core.model

import java.time.Instant
import java.time.LocalDate

data class DayVital(val type: String, val value: Double, val value2: Double?, val unit: String, val at: Instant)

data class DoseSummary(val given: Int, val skipped: Int, val missed: Int, val pending: Int)

/** One patient's day, built only from what was recorded. Nothing is estimated or generated. */
data class PatientDailyReport(
    val patientName: String,
    val day: LocalDate,
    val counts: Map<ActivityGroup, Int>,
    val vitals: List<DayVital>,
    val doses: DoseSummary,
    val feeds: Int,
    val feedMl: Double,
    val sleepMinutes: Long,
    val nappies: Int,
    val visits: List<ActivityItem>,
    val reports: List<ActivityItem>,
    val items: List<ActivityItem>,
) {
    val isEmpty get() = items.isEmpty() && doses == DoseSummary(0, 0, 0, 0)
}

data class ClinicDailyReport(
    val day: LocalDate,
    val appointments: Map<String, Int>,
    val newPatients: Int,
    val consultations: Int,
    val labReports: Int,
    val documents: Int,
    val aiDrafts: Int,
    val doses: DoseSummary,
    val busiest: List<Pair<String, Int>>,
) {
    val appointmentTotal get() = appointments.values.sum()
}

/** Pure builders and the PDF layout, unit-tested on the JVM. */
object DailyReports {
    fun doses(slots: List<DoseSlot>, now: Instant): DoseSummary = DoseSummary(
        given = slots.count { it.parsedOutcome == DoseOutcome.TAKEN },
        skipped = slots.count { it.parsedOutcome == DoseOutcome.SKIPPED },
        missed = slots.count { it.isPendingAction() && it.effectiveAt.isBefore(now) },
        pending = slots.count { it.isPendingAction() && !it.effectiveAt.isBefore(now) },
    )

    fun patient(name: String, day: LocalDate, items: List<ActivityItem>, vitals: List<DayVital>, doses: DoseSummary): PatientDailyReport {
        val feeds = items.filter { it.kind == ActivityKind.FEED }
        return PatientDailyReport(
            patientName = name, day = day,
            counts = items.groupingBy { it.kind.group }.eachCount(),
            vitals = vitals, doses = doses,
            feeds = feeds.size, feedMl = feeds.filter { it.title != "SOLIDS" }.sumOf { it.detail?.toDoubleOrNull() ?: 0.0 },
            sleepMinutes = items.filter { it.kind == ActivityKind.SLEEP }.sumOf { it.detail?.toLongOrNull() ?: 0L },
            nappies = items.count { it.kind == ActivityKind.DIGESTION },
            visits = items.filter { it.kind == ActivityKind.CONSULT || it.kind == ActivityKind.APPOINTMENT },
            reports = items.filter { it.kind == ActivityKind.LAB || it.kind == ActivityKind.DOCUMENT || it.kind == ActivityKind.AI },
            items = items,
        )
    }

    fun clinic(day: LocalDate, items: List<ActivityItem>, appointments: Map<String, Int>, newPatients: Int, doses: DoseSummary): ClinicDailyReport =
        ClinicDailyReport(
            day = day, appointments = appointments, newPatients = newPatients,
            consultations = items.count { it.kind == ActivityKind.CONSULT },
            labReports = items.count { it.kind == ActivityKind.LAB },
            documents = items.count { it.kind == ActivityKind.DOCUMENT },
            aiDrafts = items.count { it.kind == ActivityKind.AI },
            doses = doses,
            busiest = items.groupBy { it.patientName ?: "—" }.map { it.key to it.value.size }.sortedByDescending { it.second }.take(10),
        )

    fun vitalText(v: DayVital): String {
        fun n(x: Double) = if (x % 1.0 == 0.0) x.toLong().toString() else "%.1f".format(java.util.Locale.ROOT, x)
        return n(v.value) + (v.value2?.let { "/" + n(it) } ?: "") + " " + v.unit
    }

    /** Print lines: (text, style) with 2 title, 1 heading, 0 body, 3 small print. */
    fun lines(r: PatientDailyReport, generatedBy: String): List<Pair<String, Int>> = buildList {
        add("Daily patient report: ${r.patientName}" to 2)
        add("${r.day} · prepared by $generatedBy from recorded data only" to 3)
        add("Summary" to 1)
        add(ActivityGroup.entries.joinToString(" · ") { "${it.name.lowercase().replaceFirstChar(Char::uppercase)} ${r.counts[it] ?: 0}" } to 0)
        if (r.doses != DoseSummary(0, 0, 0, 0)) {
            add("Medicines" to 1)
            add("Given ${r.doses.given} · skipped ${r.doses.skipped} · missed ${r.doses.missed} · still due ${r.doses.pending}" to 0)
        }
        if (r.feeds + r.nappies > 0 || r.sleepMinutes > 0) {
            add("Care" to 1)
            add("Feeds ${r.feeds} (${"%.0f".format(java.util.Locale.ROOT, r.feedMl)} ml recorded) · sleep ${r.sleepMinutes / 60} h ${r.sleepMinutes % 60} min · nappies ${r.nappies}" to 0)
        }
        if (r.vitals.isNotEmpty()) {
            add("Vital signs" to 1)
            r.vitals.forEach { add("${it.type.lowercase().replace('_', ' ')}: ${vitalText(it)}" to 0) }
        }
        if (r.visits.isNotEmpty()) { add("Visits" to 1); r.visits.forEach { add("${it.kind.name.lowercase()}: ${it.title}" to 0) } }
        if (r.reports.isNotEmpty()) { add("Reports and AI drafts" to 1); r.reports.forEach { add("${it.kind.name.lowercase()}: ${it.title} (${it.detail?.lowercase() ?: "—"})" to 0) } }
        if (r.isEmpty) add("Nothing was recorded for this patient on this day." to 0)
        add("This report lists recorded data only. It contains no diagnosis and needs clinical review." to 3)
    }

    fun lines(r: ClinicDailyReport, generatedBy: String): List<Pair<String, Int>> = buildList {
        add("Daily clinic report" to 2)
        add("${r.day} · prepared by $generatedBy from recorded data only" to 3)
        add("Appointments" to 1)
        add("Total ${r.appointmentTotal}" + r.appointments.entries.sortedBy { it.key }.joinToString("") { " · ${it.key.lowercase()} ${it.value}" } to 0)
        add("Activity" to 1)
        add("New patients ${r.newPatients} · consultations ${r.consultations} · lab reports ${r.labReports} · documents ${r.documents} · AI drafts ${r.aiDrafts}" to 0)
        add("Medicines (patients with reminders)" to 1)
        add("Given ${r.doses.given} · skipped ${r.doses.skipped} · missed ${r.doses.missed} · still due ${r.doses.pending}" to 0)
        if (r.busiest.isNotEmpty()) { add("Most activity" to 1); r.busiest.forEach { add("${it.first}: ${it.second} entries" to 0) } }
        add("Counts cover the patients this user may open." to 3)
    }
}
