package com.medinest.professional.core.model

import org.json.JSONObject
import java.time.Instant

/**
 * External medical reference information (Part 16). Kept apart from patient records: it is cached in its own table,
 * never written into a patient's chart, and always shown with its source and retrieval date.
 */
enum class ReferenceSource(val label: String, val homepage: String, val country: String) {
    RXNORM("RxNorm, U.S. National Library of Medicine", "https://www.nlm.nih.gov/research/umls/rxnorm/", "US"),
    OPENFDA("openFDA drug labeling, U.S. Food and Drug Administration", "https://open.fda.gov/apis/drug/label/", "US"),
    CLINIC_FORMULARY("Clinic Regional Formulary (local essential medicines list)", "", ""),
}

/** Country/region layer. External lookups are off until an administrator enables them. */
data class RegionSettings(val countryCode: String = "", val referencesEnabled: Boolean = false) {
    /** True when the configured country is not the market a source describes. */
    fun isForeign(source: ReferenceSource) = countryCode.isNotBlank() && !countryCode.equals(source.country, ignoreCase = true)
}

data class DrugConcept(val rxcui: String, val name: String, val termType: String)
data class LabelSection(val title: String, val text: String)
data class DrugLabel(val title: String, val sections: List<LabelSection>, val effectiveDate: String?, val setId: String?)

/** A reference result with where and when it was obtained. [fromCache] is true when served offline from a saved copy. */
data class Retrieved<T>(val value: T, val source: ReferenceSource, val retrievedAt: Instant, val fromCache: Boolean)

sealed class ReferenceError(message: String) : Exception(message) {
    class Disabled : ReferenceError("Medical reference lookups are turned off. An administrator can enable them in Settings.")
    class Network(msg: String) : ReferenceError("Could not reach the reference service: $msg")
    class RateLimited : ReferenceError("The reference service is busy. Try again shortly.")
    class Upstream(val code: Int) : ReferenceError("The reference service returned an error ($code).")
}

object ReferenceText {
    const val ADVERSE_EVENT_NOTICE =
        "Adverse reactions listed in labeling, or reported to the FDA, do not prove that the medicine caused an event."
    const val NOT_PATIENT_RECORD = "General reference information. It is not part of any patient record and does not replace clinical judgment."

    fun foreignNotice(source: ReferenceSource, country: String) =
        "${source.label} describes products marketed in the United States. Names, strengths and availability in $country may differ."
}

/** Pure JSON parsers for the public RxNav and openFDA responses (unit-tested without network). */
object ReferenceParsers {
    /** RxNav `/REST/drugs.json?name=`: drugGroup.conceptGroup[].conceptProperties[]. Missing groups mean no match. */
    fun rxnormDrugs(json: String): List<DrugConcept> {
        val groups = JSONObject(json).optJSONObject("drugGroup")?.optJSONArray("conceptGroup") ?: return emptyList()
        val out = mutableListOf<DrugConcept>()
        for (i in 0 until groups.length()) {
            val props = groups.optJSONObject(i)?.optJSONArray("conceptProperties") ?: continue
            for (j in 0 until props.length()) {
                val p = props.optJSONObject(j) ?: continue
                val id = p.optString("rxcui"); val name = p.optString("name")
                if (id.isNotBlank() && name.isNotBlank()) out += DrugConcept(id, name, p.optString("tty"))
            }
        }
        return out.distinctBy { it.rxcui }
    }

    private val SECTIONS = listOf(
        "boxed_warning" to "Boxed warning",
        "indications_and_usage" to "Indications and usage",
        "dosage_and_administration" to "Dosage and administration",
        "contraindications" to "Contraindications",
        "warnings_and_cautions" to "Warnings and precautions",
        "warnings" to "Warnings",
        "drug_interactions" to "Drug interactions",
        "use_in_specific_populations" to "Use in specific populations",
        "pregnancy" to "Pregnancy",
        "pediatric_use" to "Pediatric use",
        "adverse_reactions" to "Adverse reactions",
    )

    /** openFDA `/drug/label.json`: first result; sections are arrays of strings. Returns null when there are no results. */
    fun openFdaLabel(json: String): DrugLabel? {
        val r = JSONObject(json).optJSONArray("results")?.optJSONObject(0) ?: return null
        fun first(o: JSONObject?, key: String) = o?.optJSONArray(key)?.optString(0)?.takeIf { it.isNotBlank() }
        val fda = r.optJSONObject("openfda")
        val title = listOfNotNull(first(fda, "brand_name"), first(fda, "generic_name")?.let { "($it)" }).joinToString(" ").ifBlank { "Drug label" }
        val sections = SECTIONS.mapNotNull { (key, label) ->
            r.optJSONArray(key)?.let { a -> (0 until a.length()).joinToString("\n\n") { a.optString(it) }.trim() }
                ?.takeIf { it.isNotEmpty() }?.let { LabelSection(label, it) }
        }
        return DrugLabel(title, sections, r.optString("effective_time").takeIf { it.isNotBlank() }, r.optString("set_id").takeIf { it.isNotBlank() })
    }
}
