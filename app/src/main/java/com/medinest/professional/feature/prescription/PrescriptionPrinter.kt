package com.medinest.professional.feature.prescription

import android.content.Context
import com.medinest.professional.core.data.PrescriptionPrintData
import com.medinest.professional.core.model.PatientAge
import com.medinest.professional.core.print.TextDocumentPrinter
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Professional prescription layout: clinic header, patient block, numbered medicines, prescriber signature line. */
object PrescriptionPrinter {
    private val DATE = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm").withZone(ZoneId.systemDefault())

    fun print(context: Context, data: PrescriptionPrintData) =
        TextDocumentPrinter.print(context, "Prescription ${data.patient.displayId}", buildLines(data, LocalDate.now()))

    fun buildLines(d: PrescriptionPrintData, today: LocalDate): List<Pair<String, Int>> = buildList {
        val c = d.clinic
        add((c?.name ?: "Clinic") to 2)
        listOfNotNull(c?.address, listOfNotNull(c?.phone, c?.email).joinToString(" · ").ifBlank { null }).forEach { add(it to 0) }
        c?.practitionerInfo?.let { add(it to 3) }
        add("PRESCRIPTION" to 1)
        val p = d.patient
        add("Patient: ${p.fullName}   ID: ${p.displayId}" to 0)
        add("Age: ${PatientAge.describe(p.dateOfBirth, today)} (DOB ${p.dateOfBirth})   Sex: ${p.sex.name.lowercase()}" + (d.latestWeightKg?.let { "   Weight: $it kg" } ?: "") to 0)
        add("Date: ${d.prescription.issuedAt?.let { DATE.format(it) } ?: "—"}   Rx no.: ${d.prescription.id.take(8).uppercase()}" to 0)
        add("Medicines" to 1)
        d.items.forEachIndexed { i, item ->
            val m = item.input
            add("${i + 1}. ${m.medicineName}${m.strength.takeIf { it.isNotBlank() }?.let { " $it" } ?: ""} (${m.activeIngredient})" to 1)
            add("${m.dosage} · ${m.route} · ${m.frequency} · for ${m.duration} · Qty: ${m.quantity}" to 0)
            if (m.instructions.isNotBlank()) add("Instructions: ${m.instructions}" to 0)
        }
        d.prescription.pharmacyNotes?.let { add("Pharmacy notes" to 1); add(it to 0) }
        add(" " to 0)
        add("Prescriber: ${d.prescription.prescriberName ?: "—"}" to 1)
        add("Signature: ______________________________" to 0)
        add("Issued with MediNest Professional. Verify identity and allergies before dispensing." to 3)
    }
}
