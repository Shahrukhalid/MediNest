package com.medinest.professional.core.model

import java.time.Instant
import java.time.LocalDate

enum class AdvanceDirective(val label: String) {
    NOT_RECORDED("Not recorded"),
    FULL_CODE("Full resuscitation"),
    DNR("Do not resuscitate (DNR)"),
    LIVING_WILL("Living will on file"),
    HEALTHCARE_PROXY("Healthcare proxy appointed"),
}

enum class SmokingStatus(val label: String) { UNKNOWN("Unknown"), NEVER("Never"), FORMER("Former"), CURRENT("Current") }
enum class AlcoholUse(val label: String) { UNKNOWN("Unknown"), NONE("None"), OCCASIONAL("Occasional"), REGULAR("Regular"), HEAVY("Heavy") }
enum class TagColor(val label: String) { BLUE("Blue"), GREEN("Green"), ORANGE("Orange"), RED("Red"), PURPLE("Purple") }

data class EmergencyInfo(
    val nationalId: String?,
    val passportNumber: String?,
    val preferredLanguage: String?,
    val organDonor: Boolean?,
    val advanceDirective: AdvanceDirective,
    val directiveNotes: String?,
    val criticalAlert: String?,
    val updatedAt: Instant,
)

data class PatientTag(val id: String, val label: String, val color: TagColor, val isAlert: Boolean)

data class SurgicalHistoryItem(
    val id: String,
    val procedure: String,
    val performedOn: LocalDate?,
    val facility: String?,
    val complications: String?,
    val notes: String?,
)

data class SocialHistory(
    val smoking: SmokingStatus,
    val packYears: Double?,
    val alcohol: AlcoholUse,
    val substanceUse: String?,
    val occupation: String?,
    val physicalActivity: String?,
    val diet: String?,
    val livingSituation: String?,
    val updatedAt: Instant,
)

data class IdentifiersInput(
    val nationalId: String = "",
    val passportNumber: String = "",
    val preferredLanguage: String = "",
    val organDonor: Boolean? = null,
)

data class DirectiveInput(
    val advanceDirective: AdvanceDirective = AdvanceDirective.NOT_RECORDED,
    val directiveNotes: String = "",
    val criticalAlert: String = "",
)

data class TagInput(val label: String = "", val color: TagColor = TagColor.BLUE, val isAlert: Boolean = false)

data class SurgicalInput(
    val procedure: String = "",
    val performedOn: LocalDate? = null,
    val facility: String = "",
    val complications: String = "",
    val notes: String = "",
)

data class SocialHistoryInput(
    val smoking: SmokingStatus = SmokingStatus.UNKNOWN,
    val packYears: String = "",
    val alcohol: AlcoholUse = AlcoholUse.UNKNOWN,
    val substanceUse: String = "",
    val occupation: String = "",
    val physicalActivity: String = "",
    val diet: String = "",
    val livingSituation: String = "",
)

object PatientIdentifiers {
    private val NATIONAL_ID = Regex("^[0-9A-Za-z-]{5,20}$")
    private val PASSPORT = Regex("^[0-9A-Za-z]{5,15}$")

    /** Returns the trimmed value, null when blank, or throws when it does not look like an identifier. */
    fun nationalId(raw: String): String? = raw.trim().takeIf { it.isNotEmpty() }?.also {
        if (!NATIONAL_ID.matches(it)) throw ValidationException("nationalId", "Use 5–20 letters, digits or dashes")
    }

    fun passport(raw: String): String? = raw.trim().uppercase().takeIf { it.isNotEmpty() }?.also {
        if (!PASSPORT.matches(it)) throw ValidationException("passportNumber", "Use 5–15 letters or digits")
    }

    /** Shows only the last 4 characters, e.g. "•••• 4567". */
    fun mask(value: String?): String? = value?.let { if (it.length <= 4) "••••" else "•••• " + it.takeLast(4) }
}
