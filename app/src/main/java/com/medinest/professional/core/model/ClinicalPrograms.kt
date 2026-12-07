package com.medinest.professional.core.model

import java.time.Instant
import java.time.LocalDate

enum class ChronicConditionType(val label: String) {
    DIABETES("Diabetes & glucose"),
    HYPERTENSION("Hypertension"),
    ASTHMA("Asthma"),
    CV_RISK("Cardiovascular risk"),
}

enum class ChronicMetricName(val label: String, val defaultUnit: String, val condition: ChronicConditionType) {
    FASTING_GLUCOSE("Fasting glucose", "mg/dL", ChronicConditionType.DIABETES),
    POSTPRANDIAL_GLUCOSE("Post-meal glucose", "mg/dL", ChronicConditionType.DIABETES),
    HBA1C("HbA1c", "%", ChronicConditionType.DIABETES),
    HOME_BP("Home BP (Sys/Dia)", "mmHg", ChronicConditionType.HYPERTENSION),
    PEAK_FLOW("Peak expiratory flow", "L/min", ChronicConditionType.ASTHMA),
    ACT_SCORE("Asthma Control Test (ACT)", "pts", ChronicConditionType.ASTHMA),
    LDL_CHOLESTEROL("LDL cholesterol", "mg/dL", ChronicConditionType.CV_RISK),
    CV_SYSTOLIC_BASELINE("Baseline systolic BP", "mmHg", ChronicConditionType.CV_RISK),
}

enum class EntryProvenance(val label: String) {
    CLINICIAN("Clinician-entered"),
    CAREGIVER("Caregiver-entered"),
    PATIENT("Patient-entered"),
    CALCULATED("Calculated cue"),
    OCR("OCR-extracted draft"),
    AI_DRAFT("AI-generated draft"),
}

data class ChronicCareTarget(
    val id: String,
    val patientId: String,
    val conditionType: ChronicConditionType,
    val targetLabel: String,
    val targetMin: Double?,
    val targetMax: Double?,
    val unit: String,
    val notes: String?,
    val approvedByDoctorId: String?,
    val approvedAt: Instant?,
    val active: Boolean,
    val createdAt: Instant,
) {
    val isApproved: Boolean get() = approvedByDoctorId != null
}

data class ChronicMetricLog(
    val id: String,
    val patientId: String,
    val targetId: String?,
    val conditionType: ChronicConditionType,
    val metricName: ChronicMetricName,
    val valueNum: Double,
    val value2Num: Double?,
    val unit: String,
    val recordedAt: Instant,
    val provenance: EntryProvenance,
    val notes: String?,
)

data class ChronicTargetInput(
    val conditionType: ChronicConditionType,
    val targetLabel: String,
    val targetMin: String,
    val targetMax: String,
    val unit: String,
    val notes: String,
)

data class ChronicMetricInput(
    val metricName: ChronicMetricName,
    val valueNum: String,
    val value2Num: String = "",
    val unit: String,
    val targetId: String? = null,
    val provenance: EntryProvenance = EntryProvenance.CLINICIAN,
    val notes: String = "",
)

/** Deterministic target-band & asthma/CV cue helper (never replaces clinician judgement). */
object ChronicEvaluator {
    fun targetCue(value: Double, target: ChronicCareTarget?): String? {
        if (target == null || !target.isApproved) return null
        val low = target.targetMin
        val high = target.targetMax
        return when {
            low != null && value < low -> "Below approved target ($low–${high ?: ""} ${target.unit})"
            high != null && value > high -> "Above approved target (${low ?: ""}–$high ${target.unit})"
            else -> "Within approved target"
        }
    }

    /** Heuristic office CV risk tier based on age, systolic BP, smoker/diabetes flags — calculated cue only. */
    fun cvRiskTier(ageYears: Int, systolicMmHg: Double?, hasDiabetes: Boolean, smoker: Boolean): String {
        var points = 0
        if (ageYears >= 55) points += 2 else if (ageYears >= 40) points += 1
        if ((systolicMmHg ?: 0.0) >= 140.0) points += 2 else if ((systolicMmHg ?: 0.0) >= 130.0) points += 1
        if (hasDiabetes) points += 2
        if (smoker) points += 2
        return when {
            points >= 5 -> "High calculated CV risk cue (score $points — clinician review)"
            points >= 3 -> "Moderate calculated CV risk cue (score $points)"
            else -> "Lower calculated CV risk cue (score $points)"
        }
    }
}

enum class PreventiveKind(val label: String) {
    SCREENING("Screening schedule"),
    CHECKUP("Preventive checkup"),
    IMMUNIZATION_REMINDER("Immunization reminder"),
    FAMILY_HISTORY("Family medical history"),
    RISK_ASSESSMENT("Risk-factor assessment"),
}

enum class PreventiveStatus(val label: String) {
    DUE("Due"),
    COMPLETED("Completed"),
    OVERDUE("Overdue"),
    DEFERRED("Deferred"),
    INFO("Recorded history"),
}

enum class RiskLevel(val label: String) { LOW("Low"), MODERATE("Moderate"), HIGH("High") }

data class PreventiveItem(
    val id: String,
    val patientId: String,
    val kind: PreventiveKind,
    val title: String,
    val detail: String,
    val dueOn: LocalDate?,
    val completedOn: LocalDate?,
    val status: PreventiveStatus,
    val riskLevel: RiskLevel?,
    val familyRelation: String?,
    val notes: String?,
    val createdAt: Instant,
)

data class PreventiveInput(
    val kind: PreventiveKind,
    val title: String,
    val detail: String,
    val dueOn: LocalDate? = null,
    val status: PreventiveStatus = PreventiveStatus.DUE,
    val riskLevel: RiskLevel? = null,
    val familyRelation: String = "",
    val notes: String = "",
)

enum class FamilyRelationRole(val label: String) {
    PARENT("Parent"),
    GUARDIAN("Legal guardian"),
    SPOUSE("Spouse / partner"),
    SIBLING("Sibling"),
    CAREGIVER("Authorized caregiver"),
}

data class FamilyCaregiverLink(
    val id: String,
    val patientId: String,
    val relatedPatientId: String?,
    val caregiverName: String,
    val relationship: FamilyRelationRole,
    val phone: String?,
    val consentGranted: Boolean,
    val consentRecordedAt: Instant?,
    val canLogCare: Boolean,
    val canReceiveReminders: Boolean,
    val canViewClinicalSummary: Boolean,
    val active: Boolean,
    val notes: String?,
)

data class CaregiverLinkInput(
    val relatedPatientId: String? = null,
    val caregiverName: String,
    val relationship: FamilyRelationRole,
    val phone: String = "",
    val consentGranted: Boolean,
    val canLogCare: Boolean,
    val canReceiveReminders: Boolean,
    val canViewClinicalSummary: Boolean,
    val notes: String = "",
)

enum class ReferralPriority(val label: String) { ROUTINE("Routine"), URGENT("Urgent"), EMERGENCY("Emergency") }
enum class ReferralStatus(val label: String) { DRAFT("Draft"), SENT("Sent"), SCHEDULED("Scheduled"), COMPLETED("Completed"), CANCELLED("Cancelled") }

data class SpecialistReferral(
    val id: String,
    val patientId: String,
    val encounterId: String?,
    val documentId: String?,
    val specialty: String,
    val referredToName: String,
    val referredToFacility: String?,
    val priority: ReferralPriority,
    val status: ReferralStatus,
    val reason: String,
    val clinicalSummary: String?,
    val outcomeNotes: String?,
    val outcomeAt: Instant?,
    val createdAt: Instant,
)

data class ReferralInput(
    val encounterId: String? = null,
    val documentId: String? = null,
    val specialty: String,
    val referredToName: String,
    val referredToFacility: String = "",
    val priority: ReferralPriority = ReferralPriority.ROUTINE,
    val reason: String,
    val clinicalSummary: String = "",
)

enum class TriageAcuity(val label: String, val level: Int) {
    RESUSCITATION("1 · Resuscitation", 1),
    EMERGENT("2 · Emergent", 2),
    URGENT("3 · Urgent", 3),
    LESS_URGENT("4 · Less urgent", 4),
    NON_URGENT("5 · Non-urgent", 5),
}

enum class ClinicVisitStage(val label: String) {
    CHECKED_IN("Checked in"),
    TRIAGED("Triaged / waiting"),
    IN_CONSULTATION("In consultation"),
    LAB_REVIEW_PENDING("Pending lab review"),
    READY_FOR_DISCHARGE("Ready for discharge"),
    DISCHARGED("Discharged"),
}

data class ClinicVisit(
    val id: String,
    val patientId: String,
    val patientName: String,
    val patientNumber: String,
    val appointmentId: String?,
    val encounterId: String?,
    val checkedInAt: Instant,
    val triageAcuity: TriageAcuity,
    val triageNotes: String?,
    val chiefComplaint: String?,
    val stage: ClinicVisitStage,
    val assignedDoctorId: String?,
    val assignedDoctorName: String?,
    val dischargeSummary: String?,
    val followUpInstructions: String?,
    val dischargedAt: Instant?,
)

data class PendingLabInboxItem(
    val reportId: String,
    val patientId: String,
    val patientName: String,
    val title: String,
    val reportDate: LocalDate,
    val status: LabReportStatus,
)

enum class RehabPlanStatus(val label: String) {
    DRAFT("Pending approval"),
    ACTIVE("Active"),
    COMPLETED("Completed"),
    PAUSED("Paused"),
}

data class RehabPlan(
    val id: String,
    val patientId: String,
    val title: String,
    val injuryOrCondition: String,
    val goals: String,
    val frequency: String,
    val approvedByDoctorId: String?,
    val approvedAt: Instant?,
    val status: RehabPlanStatus,
    val createdAt: Instant,
    val exercises: List<RehabExercise> = emptyList(),
)

data class RehabExercise(
    val id: String,
    val planId: String,
    val name: String,
    val sets: Int,
    val reps: Int,
    val durationMin: Int?,
    val instructions: String?,
    val sortOrder: Int,
)

data class RehabSession(
    val id: String,
    val planId: String,
    val patientId: String,
    val sessionAt: Instant,
    val mobilityScore: Int,
    val painScore: Int,
    val milestoneNote: String?,
    val completedExercises: Int,
)

data class RehabPlanInput(
    val title: String,
    val injuryOrCondition: String,
    val goals: String,
    val frequency: String,
)

data class RehabExerciseInput(
    val name: String,
    val sets: String,
    val reps: String,
    val durationMin: String = "",
    val instructions: String = "",
)

data class RehabSessionInput(
    val planId: String,
    val mobilityScore: Int,
    val painScore: Int,
    val milestoneNote: String = "",
    val completedExercises: String = "0",
)
