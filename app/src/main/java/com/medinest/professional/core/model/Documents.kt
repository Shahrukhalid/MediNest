package com.medinest.professional.core.model

import java.time.Instant
import java.time.LocalDate

enum class DocumentCategory(val label: String) {
    LAB_BLOOD("Blood test"), LAB_CBC("CBC"), LAB_LFT("Liver function"), LAB_RFT("Kidney function"), LAB_URINE("Urine test"),
    PRESCRIPTION("Prescription"), ULTRASOUND("Ultrasound report"), RADIOLOGY("Radiology report"), CERTIFICATE("Medical certificate"),
    DOCTOR_NOTE("Doctor note"), IMAGE("Medical image"), OTHER("Other"),
}

enum class OcrStatus { NOT_APPLICABLE, PENDING, DONE, FAILED }
enum class LabReportStatus { DRAFT, VERIFIED }
enum class ResultSource { OCR, MANUAL }

data class MedicalDocument(
    val id: String,
    val patientId: String,
    val title: String,
    val category: DocumentCategory,
    val mimeType: String,
    val originalName: String?,
    val sizeBytes: Long,
    val sha256: String,
    val reportDate: LocalDate?,
    val uploadedAt: Instant,
    val uploadedByName: String?,
    val pageCount: Int?,
    val ocrStatus: OcrStatus,
    val notes: String?,
    val encounterId: String? = null,
) {
    val isPdf get() = mimeType == "application/pdf"
    val isImage get() = mimeType.startsWith("image/")
}

data class DocumentPageText(val page: Int, val text: String, val method: String)
data class DocumentAnnotation(val id: String, val page: Int?, val note: String, val at: Instant, val byName: String?)

data class LabReport(
    val id: String,
    val patientId: String,
    val documentId: String?,
    val reportDate: LocalDate,
    val labName: String?,
    val category: DocumentCategory,
    val status: LabReportStatus,
    val verifiedAt: Instant?,
    val verifiedByName: String?,
    val encounterId: String? = null,
)

/** One result line. [valueNum] is null for non-numeric results (e.g. "Negative"). Nothing is ever inferred or filled in. */
data class LabResult(
    val id: String? = null,
    val testName: String = "",
    val valueText: String = "",
    val valueNum: Double? = null,
    val unit: String = "",
    val refLow: Double? = null,
    val refHigh: Double? = null,
    val refText: String = "",
    val labFlag: String = "",
    val source: ResultSource = ResultSource.MANUAL,
    val sourcePage: Int? = null,
    val rawLine: String? = null,
)

enum class RefStatus { WITHIN, BELOW, ABOVE, UNKNOWN }

object LabMath {
    /**
     * Position (0..1) of [v] on a bar where the reference range [lo, hi] fills the middle third:
     * 1/3 = lower limit, 2/3 = upper limit; one range-width beyond either limit reaches the end.
     */
    fun rangePosition(v: Double, lo: Double, hi: Double): Double {
        val w = hi - lo
        if (w <= 0) return 0.5
        return ((v - lo) / w / 3.0 + 1.0 / 3.0).coerceIn(0.0, 1.0)
    }

    /** Compares only with the interval printed by the laboratory; without one the status is UNKNOWN. */
    fun refStatus(r: LabResult): RefStatus {
        val v = r.valueNum ?: return RefStatus.UNKNOWN
        if (r.refLow == null && r.refHigh == null) return RefStatus.UNKNOWN
        return when {
            r.refLow != null && v < r.refLow -> RefStatus.BELOW
            r.refHigh != null && v > r.refHigh -> RefStatus.ABOVE
            else -> RefStatus.WITHIN
        }
    }

    data class Change(val previous: Double, val previousDate: LocalDate, val delta: Double, val percent: Double?)

    /** Numerical change computed by application code, only when test name and unit match exactly (normalized). */
    fun change(current: LabResult, previous: LabResult?, previousDate: LocalDate?): Change? {
        val c = current.valueNum ?: return null
        val p = previous?.valueNum ?: return null
        if (previousDate == null) return null
        if (NameMatching.normalize(current.unit) != NameMatching.normalize(previous.unit)) return null
        val delta = Math.round((c - p) * 1000) / 1000.0
        val pct = if (p != 0.0) Math.round((c - p) / p * 1000) / 10.0 else null
        return Change(p, previousDate, delta, pct)
    }
}

/**
 * Deterministic extraction of candidate result rows from OCR/PDF text lines such as
 * "Haemoglobin 11.2 g/dL 13.0 - 17.0 L". Candidates are always shown to a person for verification and
 * correction before saving; unparseable lines are simply skipped (never guessed).
 */
object LabTextParser {
    /** A standalone number token, so digits inside names (e.g. "Vitamin B12", "HbA1c") are not taken as the value. */
    private val VALUE = Regex("""(?<=\s)[<>]?\d+(?:[.,]\d+)?(?=\s|$)""")
    private val RANGE = Regex("""(\d+(?:[.,]\d+)?)\s*[-–]\s*(\d+(?:[.,]\d+)?)""")
    private val LIMIT = Regex("""([<>]=?)\s*(\d+(?:[.,]\d+)?)""")
    private val FLAG = Regex("""(?i)(?:^|\s)\*?(H|L|HIGH|LOW)\*?(?=\s|$)""")
    private val SKIP = setOf("date", "page", "age", "sex", "patient", "name", "dr", "doctor", "tel", "phone", "mr no", "lab no", "ref", "collected", "reported", "printed")

    private fun num(s: String) = s.replace(',', '.').trimStart('<', '>').toDoubleOrNull()

    fun parse(text: String, page: Int?): List<LabResult> = text.lines().mapNotNull { parseLine(it, page) }

    fun parseLine(raw: String, page: Int?): LabResult? {
        val line = raw.trim().replace('\t', ' ')
        val value = VALUE.find(line) ?: return null
        val name = line.substring(0, value.range.first).trim().trimEnd(':', '-', '.').trim()
        if (name.count { it.isLetter() } < 2 || !name.first().isLetter()) return null
        val lower = name.lowercase()
        if (SKIP.any { lower == it || lower.startsWith("$it ") || lower.startsWith("$it:") }) return null
        if (name.length > 60) return null

        var rest = line.substring(value.range.last + 1)
        var flag = ""
        FLAG.find(rest)?.let { flag = it.groupValues[1].uppercase().take(1); rest = rest.removeRange(it.range) }
        var low: Double? = null
        var high: Double? = null
        var refText = ""
        val range = RANGE.find(rest)
        val limit = if (range == null) LIMIT.find(rest) else null
        val refMatch = range ?: limit
        if (range != null) {
            low = num(range.groupValues[1]); high = num(range.groupValues[2]); refText = range.value
        } else if (limit != null) {
            val v = num(limit.groupValues[2])
            if (limit.groupValues[1].startsWith("<")) high = v else low = v
            refText = limit.value
        }
        val unit = (if (refMatch != null) rest.substring(0, refMatch.range.first) else rest)
            .replace("(", " ").replace(")", " ").replace("[", " ").replace("]", " ").trim()
            .split(Regex("\\s+")).firstOrNull { it.isNotBlank() }.orEmpty()
        return LabResult(
            testName = name, valueText = value.value, valueNum = num(value.value), unit = unit,
            refLow = low, refHigh = high, refText = refText.trim(), labFlag = flag,
            source = ResultSource.OCR, sourcePage = page, rawLine = raw.trim(),
        )
    }
}
