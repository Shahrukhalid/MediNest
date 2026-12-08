package com.medinest.professional.feature.consultation

import android.content.Context
import com.medinest.professional.core.model.Diagnosis
import com.medinest.professional.core.model.DiagnosisCertainty
import com.medinest.professional.core.model.Encounter
import com.medinest.professional.core.model.Patient
import com.medinest.professional.core.print.TextDocumentPrinter
import java.time.ZoneId
import java.time.format.DateTimeFormatter

enum class SummaryLanguage { ENGLISH, URDU }

/**
 * A plain-language visit summary to hand to the patient. It leaves out examination findings, the clinical
 * assessment, internal notes, diagnosis codes, unconfirmed diagnoses and amendments, which belong in the
 * clinician's record (see [ConsultationPrinter]). Headings can be printed in Urdu; recorded text stays as written.
 */
object VisitSummaryPrinter {
    private val DAY = DateTimeFormatter.ofPattern("d MMM yyyy").withZone(ZoneId.systemDefault())

    private class Labels(
        val title: String, val visitOn: String, val doctor: String, val reason: String, val diagnosis: String,
        val plan: String, val followUp: String, val followUpDate: String, val urgent: String, val urgentBody: String, val footer: String,
    )

    private val EN = Labels(
        "Your visit summary", "Visit date", "Doctor", "Reason for your visit", "What we found", "Your treatment plan",
        "What to do next", "Next appointment", "Get help urgently if",
        "your symptoms get much worse, you have trouble breathing, chest pain, fainting, or any sign that worries you. Call emergency services or go to the nearest emergency department.",
        "Bring this summary and your medicines to your next visit. Prescriptions are given separately.",
    )

    private val UR = Labels(
        "آپ کے معائنے کا خلاصہ", "تاریخِ معائنہ", "ڈاکٹر", "آنے کی وجہ", "تشخیص", "علاج کا منصوبہ",
        "آگے کیا کرنا ہے", "اگلی ملاقات", "فوری مدد لیں اگر",
        "علامات بہت بڑھ جائیں، سانس لینے میں دشواری ہو، سینے میں درد ہو، بے ہوشی ہو، یا کوئی بھی تشویشناک علامت ہو۔ ایمرجنسی سروس کو کال کریں یا قریبی ایمرجنسی میں جائیں۔",
        "اگلی ملاقات پر یہ خلاصہ اور اپنی دوائیں ساتھ لائیں۔ نسخہ الگ سے دیا جاتا ہے۔",
    )

    fun print(context: Context, patient: Patient, e: Encounter, dx: List<Diagnosis>, language: SummaryLanguage) {
        TextDocumentPrinter.print(context, "MediNest visit summary ${patient.displayId}", buildLines(patient, e, dx, language))
    }

    /** (text, style) pairs; style 0 = body, 1 = heading, 2 = title. Pure function, unit-testable. */
    fun buildLines(patient: Patient, e: Encounter, dx: List<Diagnosis>, language: SummaryLanguage): List<Pair<String, Int>> = buildList {
        val l = if (language == SummaryLanguage.URDU) UR else EN
        val f = e.content.fields()
        add(l.title to 2)
        add("${patient.fullName} · ${patient.displayId}" to 1)
        add("${l.visitOn}: ${DAY.format(e.at)} · ${l.doctor}: ${e.doctorName ?: "—"}" to 0)
        f["chiefComplaint"]?.takeIf { it.isNotBlank() }?.let { add(l.reason to 1); add(it to 0) }
        val shown = dx.filter { !it.enteredInError && it.certainty == DiagnosisCertainty.CONFIRMED }
        if (shown.isNotEmpty()) {
            add(l.diagnosis to 1)
            shown.sortedByDescending { it.isPrimary }.forEach { add("• ${it.description}" to 0) }
        }
        f["treatmentPlan"]?.takeIf { it.isNotBlank() }?.let { add(l.plan to 1); add(it to 0) }
        f["followUpInstructions"]?.takeIf { it.isNotBlank() }?.let { add(l.followUp to 1); add(it to 0) }
        e.content.followUpDate?.let { add(l.followUpDate to 1); add(it.toString() to 0) }
        add(l.urgent to 1)
        add(l.urgentBody to 0)
        add(l.footer to 0)
    }
}
