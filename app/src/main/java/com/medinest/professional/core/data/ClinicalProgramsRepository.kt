package com.medinest.professional.core.data

import com.medinest.professional.core.database.dao.ClinicalProgramsDao
import com.medinest.professional.core.database.dao.PatientDao
import com.medinest.professional.core.database.entity.ChronicCareTargetEntity
import com.medinest.professional.core.database.entity.ChronicMetricLogEntity
import com.medinest.professional.core.database.entity.ClinicVisitEntity
import com.medinest.professional.core.database.entity.FamilyCaregiverLinkEntity
import com.medinest.professional.core.database.entity.PatientEntity
import com.medinest.professional.core.database.entity.PreventiveItemEntity
import com.medinest.professional.core.database.entity.ReferralEntity
import com.medinest.professional.core.database.entity.RehabExerciseEntity
import com.medinest.professional.core.database.entity.RehabPlanEntity
import com.medinest.professional.core.database.entity.RehabSessionEntity
import com.medinest.professional.core.model.AccessDeniedException
import com.medinest.professional.core.model.CaregiverLinkInput
import com.medinest.professional.core.model.ChronicCareTarget
import com.medinest.professional.core.model.ChronicConditionType
import com.medinest.professional.core.model.ChronicMetricInput
import com.medinest.professional.core.model.ChronicMetricLog
import com.medinest.professional.core.model.ChronicMetricName
import com.medinest.professional.core.model.ChronicTargetInput
import com.medinest.professional.core.model.ClinicVisit
import com.medinest.professional.core.model.ClinicVisitStage
import com.medinest.professional.core.model.ConflictException
import com.medinest.professional.core.model.EntryProvenance
import com.medinest.professional.core.model.FamilyCaregiverLink
import com.medinest.professional.core.model.FamilyRelationRole
import com.medinest.professional.core.model.LabReportStatus
import com.medinest.professional.core.model.PendingLabInboxItem
import com.medinest.professional.core.model.Permission
import com.medinest.professional.core.model.PreventiveInput
import com.medinest.professional.core.model.PreventiveItem
import com.medinest.professional.core.model.PreventiveKind
import com.medinest.professional.core.model.PreventiveStatus
import com.medinest.professional.core.model.ReferralInput
import com.medinest.professional.core.model.ReferralPriority
import com.medinest.professional.core.model.ReferralStatus
import com.medinest.professional.core.model.RehabExercise
import com.medinest.professional.core.model.RehabExerciseInput
import com.medinest.professional.core.model.RehabPlan
import com.medinest.professional.core.model.RehabPlanInput
import com.medinest.professional.core.model.RehabPlanStatus
import com.medinest.professional.core.model.RehabSession
import com.medinest.professional.core.model.RehabSessionInput
import com.medinest.professional.core.model.RiskLevel
import com.medinest.professional.core.model.Session
import com.medinest.professional.core.model.SpecialistReferral
import com.medinest.professional.core.model.TriageAcuity
import com.medinest.professional.core.model.ValidationException
import com.medinest.professional.core.model.Validators
import com.medinest.professional.core.model.formatPatientNumber
import com.medinest.professional.core.security.SessionManager
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Offline-first repository for Phase 3 clinical modules: Chronic Disease Management, Preventive Healthcare,
 * Family & Caregiver Delegation, Specialist Referrals, Clinic Queue/Triage Workflow, and Physiotherapy Rehabilitation.
 * All reads and writes enforce RBAC and patient-level access via [patients.canOpen].
 */
@Singleton
class ClinicalProgramsRepository @Inject constructor(
    private val dao: ClinicalProgramsDao,
    private val patients: PatientDao,
    private val sessions: SessionManager,
    private val audit: AuditLogger,
    private val tx: TransactionRunner,
    private val clock: Clock,
) {
    private suspend fun requirePatient(patientId: String, vararg anyOf: Permission): Pair<Session, PatientEntity> {
        val s = sessions.current() ?: throw AccessDeniedException(anyOf.first())
        if (anyOf.none { s.has(it) }) throw AccessDeniedException(anyOf.first())
        val p = patients.getById(patientId) ?: throw ConflictException("Patient not found")
        if (!patients.canOpen(s, p)) throw AccessDeniedException(anyOf.first())
        return s to p
    }

    private fun checkActive(p: PatientEntity) {
        if (p.isArchived) throw ConflictException("Archived patient record is read-only")
    }

    private fun requiredText(raw: String, field: String, max: Int): String {
        val v = raw.trim()
        if (v.isEmpty()) throw ValidationException(field, "Required")
        if (v.length > max) throw ValidationException(field, "Must be $max characters or fewer")
        return v
    }

    // ---------- Chronic Disease Management ----------

    fun observeTargets(patientId: String): Flow<List<ChronicCareTarget>> = flow {
        requirePatient(patientId, Permission.VIEW_CLINICAL_NOTES, Permission.RECORD_VITALS)
        emitAll(
            dao.observeTargets(patientId).map { list ->
                list.map { e ->
                    ChronicCareTarget(
                        id = e.id, patientId = e.patientId,
                        conditionType = ChronicConditionType.valueOf(e.conditionType),
                        targetLabel = e.targetLabel, targetMin = e.targetMin, targetMax = e.targetMax,
                        unit = e.unit, notes = e.notes,
                        approvedByDoctorId = e.approvedByDoctorId,
                        approvedAt = e.approvedAt?.let(Instant::ofEpochMilli),
                        active = e.active, createdAt = Instant.ofEpochMilli(e.createdAt),
                    )
                }
            },
        )
    }

    suspend fun addChronicTarget(patientId: String, input: ChronicTargetInput): String {
        val (s, p) = requirePatient(patientId, Permission.RECORD_VITALS, Permission.WRITE_CLINICAL_NOTES)
        checkActive(p)
        val label = requiredText(input.targetLabel, "targetLabel", 120)
        val minVal = input.targetMin.trim().takeIf { it.isNotEmpty() }?.toDoubleOrNull()
        if (input.targetMin.trim().isNotEmpty() && minVal == null) throw ValidationException("targetMin", "Enter a valid number")
        val maxVal = input.targetMax.trim().takeIf { it.isNotEmpty() }?.toDoubleOrNull()
        if (input.targetMax.trim().isNotEmpty() && maxVal == null) throw ValidationException("targetMax", "Enter a valid number")
        if (minVal == null && maxVal == null) throw ValidationException("targetMax", "Enter at least a minimum or maximum target")
        if (minVal != null && maxVal != null && minVal > maxVal) throw ValidationException("targetMax", "Max must be >= min")
        val now = clock.millis()
        val isDoctor = s.has(Permission.WRITE_CLINICAL_NOTES)
        val id = UUID.randomUUID().toString()
        tx.run {
            dao.insertTarget(
                ChronicCareTargetEntity(
                    id = id, patientId = patientId, conditionType = input.conditionType.name,
                    targetLabel = label, targetMin = minVal, targetMax = maxVal,
                    unit = requiredText(input.unit, "unit", 40),
                    notes = Validators.optionalText(input.notes, 400),
                    approvedByDoctorId = if (isDoctor) s.staffId else null,
                    approvedAt = if (isDoctor) now else null,
                    active = true, createdAt = now, createdBy = s.staffId,
                ),
            )
            audit.log(s.staffId, "CHRONIC_TARGET_ADDED", "patient", patientId)
        }
        return id
    }

    suspend fun approveChronicTarget(targetId: String) {
        val s = sessions.require(Permission.WRITE_CLINICAL_NOTES)
        val existing = dao.getTarget(targetId) ?: throw ConflictException("Target not found")
        val p = patients.getById(existing.patientId) ?: throw ConflictException("Patient not found")
        if (!patients.canOpen(s, p)) throw AccessDeniedException(Permission.WRITE_CLINICAL_NOTES)
        checkActive(p)
        if (existing.approvedByDoctorId != null) throw ConflictException("Target is already approved")
        tx.run {
            dao.updateTarget(existing.copy(approvedByDoctorId = s.staffId, approvedAt = clock.millis()))
            audit.log(s.staffId, "CHRONIC_TARGET_APPROVED", "patient", existing.patientId)
        }
    }

    fun observeChronicMetrics(patientId: String): Flow<List<ChronicMetricLog>> = flow {
        requirePatient(patientId, Permission.VIEW_CLINICAL_NOTES, Permission.RECORD_VITALS)
        emitAll(
            dao.observeMetrics(patientId).map { list ->
                list.map { e ->
                    ChronicMetricLog(
                        id = e.id, patientId = e.patientId, targetId = e.targetId,
                        conditionType = ChronicConditionType.valueOf(e.conditionType),
                        metricName = ChronicMetricName.valueOf(e.metricName),
                        valueNum = e.valueNum, value2Num = e.value2Num, unit = e.unit,
                        recordedAt = Instant.ofEpochMilli(e.recordedAt),
                        provenance = runCatching { EntryProvenance.valueOf(e.entrySource) }.getOrDefault(EntryProvenance.CLINICIAN),
                        notes = e.notes,
                    )
                }
            },
        )
    }

    suspend fun logChronicMetric(patientId: String, input: ChronicMetricInput): String {
        val (s, p) = requirePatient(patientId, Permission.RECORD_VITALS, Permission.WRITE_CLINICAL_NOTES)
        checkActive(p)
        input.targetId?.let { tid ->
            val t = dao.getTarget(tid)
            if (t == null || t.patientId != patientId || !t.active) throw ValidationException("targetId", "Target does not belong to this patient")
        }
        val v1 = input.valueNum.trim().replace(',', '.').toDoubleOrNull()
            ?: throw ValidationException("valueNum", "Enter a valid number")
        if (v1 <= 0.0 || v1 > 2000.0) throw ValidationException("valueNum", "Value outside plausible clinical bounds")
        val v2 = input.value2Num.trim().takeIf { it.isNotEmpty() }?.let { raw ->
            raw.replace(',', '.').toDoubleOrNull()?.takeIf { it in 10.0..300.0 }
                ?: throw ValidationException("value2Num", "Secondary value out of range")
        }
        val now = clock.millis()
        val id = UUID.randomUUID().toString()
        tx.run {
            dao.insertMetric(
                ChronicMetricLogEntity(
                    id = id, patientId = patientId, targetId = input.targetId,
                    conditionType = input.metricName.condition.name, metricName = input.metricName.name,
                    valueNum = v1, value2Num = v2,
                    unit = input.unit.ifBlank { input.metricName.defaultUnit }.take(40),
                    recordedAt = now, entrySource = input.provenance.name,
                    notes = Validators.optionalText(input.notes, 400),
                    enteredInError = false, createdAt = now, createdBy = s.staffId,
                ),
            )
            audit.log(s.staffId, "CHRONIC_METRIC_LOGGED", "patient", patientId)
        }
        return id
    }

    // ---------- Preventive Healthcare ----------

    fun observePreventive(patientId: String): Flow<List<PreventiveItem>> = flow {
        requirePatient(patientId, Permission.VIEW_CLINICAL_NOTES, Permission.RECORD_VITALS)
        emitAll(
            dao.observePreventive(patientId).map { list ->
                list.map { e ->
                    PreventiveItem(
                        id = e.id, patientId = e.patientId, kind = PreventiveKind.valueOf(e.kind),
                        title = e.title, detail = e.detail,
                        dueOn = e.dueOnEpochDay?.let(LocalDate::ofEpochDay),
                        completedOn = e.completedOnEpochDay?.let(LocalDate::ofEpochDay),
                        status = PreventiveStatus.valueOf(e.status),
                        riskLevel = e.riskLevel?.let { RiskLevel.valueOf(it) },
                        familyRelation = e.familyRelation, notes = e.notes,
                        createdAt = Instant.ofEpochMilli(e.createdAt),
                    )
                }
            },
        )
    }

    suspend fun addPreventiveItem(patientId: String, input: PreventiveInput): String {
        val (s, p) = requirePatient(patientId, Permission.RECORD_VITALS, Permission.WRITE_CLINICAL_NOTES)
        checkActive(p)
        val id = UUID.randomUUID().toString()
        val now = clock.millis()
        tx.run {
            dao.insertPreventive(
                PreventiveItemEntity(
                    id = id, patientId = patientId, kind = input.kind.name,
                    title = requiredText(input.title, "title", 120),
                    detail = requiredText(input.detail, "detail", 400),
                    dueOnEpochDay = input.dueOn?.toEpochDay(),
                    completedOnEpochDay = if (input.status == PreventiveStatus.COMPLETED) LocalDate.now(clock).toEpochDay() else null,
                    status = input.status.name, riskLevel = input.riskLevel?.name,
                    familyRelation = Validators.optionalText(input.familyRelation, 80),
                    notes = Validators.optionalText(input.notes, 400),
                    enteredInError = false, createdAt = now, createdBy = s.staffId,
                ),
            )
            audit.log(s.staffId, "PREVENTIVE_ITEM_ADDED", "patient", patientId)
        }
        return id
    }

    suspend fun completePreventiveItem(itemId: String) {
        val s = sessions.require(Permission.RECORD_VITALS)
        val e = dao.getPreventive(itemId) ?: throw ConflictException("Item not found")
        val p = patients.getById(e.patientId) ?: throw ConflictException("Patient not found")
        if (!patients.canOpen(s, p)) throw AccessDeniedException(Permission.RECORD_VITALS)
        checkActive(p)
        tx.run {
            dao.updatePreventive(e.copy(status = PreventiveStatus.COMPLETED.name, completedOnEpochDay = LocalDate.now(clock).toEpochDay()))
            audit.log(s.staffId, "PREVENTIVE_ITEM_COMPLETED", "patient", e.patientId)
        }
    }

    // ---------- Family & Caregivers ----------

    fun observeCaregivers(patientId: String): Flow<List<FamilyCaregiverLink>> = flow {
        requirePatient(patientId, Permission.VIEW_PATIENT_DEMOGRAPHICS, Permission.VIEW_CLINICAL_NOTES)
        emitAll(
            dao.observeCaregivers(patientId).map { list ->
                list.map { e ->
                    FamilyCaregiverLink(
                        id = e.id, patientId = e.patientId, relatedPatientId = e.relatedPatientId,
                        caregiverName = e.caregiverName,
                        relationship = FamilyRelationRole.valueOf(e.relationship),
                        phone = e.phone, consentGranted = e.consentGranted,
                        consentRecordedAt = e.consentRecordedAt?.let(Instant::ofEpochMilli),
                        canLogCare = e.canLogCare, canReceiveReminders = e.canReceiveReminders,
                        canViewClinicalSummary = e.canViewClinicalSummary, active = e.active, notes = e.notes,
                    )
                }
            },
        )
    }

    suspend fun addCaregiverLink(patientId: String, input: CaregiverLinkInput): String {
        val (s, p) = requirePatient(patientId, Permission.EDIT_PATIENT_DEMOGRAPHICS, Permission.WRITE_CLINICAL_NOTES)
        checkActive(p)
        if (!input.consentGranted) throw ValidationException("consent", "Patient or legal guardian consent is required before adding caregiver access")
        val now = clock.millis()
        val id = UUID.randomUUID().toString()
        tx.run {
            dao.insertCaregiver(
                FamilyCaregiverLinkEntity(
                    id = id, patientId = patientId, relatedPatientId = input.relatedPatientId,
                    caregiverName = requiredText(input.caregiverName, "caregiverName", 120),
                    relationship = input.relationship.name,
                    phone = Validators.optionalText(input.phone, 40),
                    consentGranted = true, consentRecordedAt = now,
                    canLogCare = input.canLogCare, canReceiveReminders = input.canReceiveReminders,
                    canViewClinicalSummary = input.canViewClinicalSummary,
                    active = true, notes = Validators.optionalText(input.notes, 300),
                    createdAt = now, createdBy = s.staffId,
                ),
            )
            audit.log(s.staffId, "CAREGIVER_LINK_SAVED", "patient", patientId)
        }
        return id
    }

    suspend fun revokeCaregiverLink(linkId: String) {
        val s = sessions.require(Permission.EDIT_PATIENT_DEMOGRAPHICS)
        val e = dao.getCaregiver(linkId) ?: throw ConflictException("Caregiver link not found")
        val p = patients.getById(e.patientId) ?: throw ConflictException("Patient not found")
        if (!patients.canOpen(s, p)) throw AccessDeniedException(Permission.EDIT_PATIENT_DEMOGRAPHICS)
        tx.run {
            dao.updateCaregiver(e.copy(consentGranted = false, active = false))
            audit.log(s.staffId, "CAREGIVER_CONSENT_REVOKED", "patient", e.patientId)
        }
    }

    // ---------- Specialist Referrals ----------

    fun observeReferrals(patientId: String): Flow<List<SpecialistReferral>> = flow {
        requirePatient(patientId, Permission.VIEW_CLINICAL_NOTES, Permission.MANAGE_APPOINTMENTS)
        emitAll(
            dao.observeReferrals(patientId).map { list ->
                list.map { e ->
                    SpecialistReferral(
                        id = e.id, patientId = e.patientId, encounterId = e.encounterId, documentId = e.documentId,
                        specialty = e.specialty, referredToName = e.referredToName, referredToFacility = e.referredToFacility,
                        priority = ReferralPriority.valueOf(e.priority), status = ReferralStatus.valueOf(e.status),
                        reason = e.reason, clinicalSummary = e.clinicalSummary, outcomeNotes = e.outcomeNotes,
                        outcomeAt = e.outcomeAt?.let(Instant::ofEpochMilli), createdAt = Instant.ofEpochMilli(e.createdAt),
                    )
                }
            },
        )
    }

    suspend fun createReferral(patientId: String, input: ReferralInput): String {
        val (s, p) = requirePatient(patientId, Permission.WRITE_CLINICAL_NOTES)
        checkActive(p)
        val id = UUID.randomUUID().toString()
        val now = clock.millis()
        tx.run {
            dao.insertReferral(
                ReferralEntity(
                    id = id, patientId = patientId, encounterId = input.encounterId, documentId = input.documentId,
                    specialty = requiredText(input.specialty, "specialty", 100),
                    referredToName = requiredText(input.referredToName, "referredToName", 120),
                    referredToFacility = Validators.optionalText(input.referredToFacility, 160),
                    priority = input.priority.name, status = ReferralStatus.SENT.name,
                    reason = requiredText(input.reason, "reason", 500),
                    clinicalSummary = Validators.optionalText(input.clinicalSummary, 1000),
                    outcomeNotes = null, outcomeAt = null, createdAt = now, createdBy = s.staffId,
                ),
            )
            audit.log(s.staffId, "REFERRAL_CREATED", "patient", patientId)
        }
        return id
    }

    suspend fun updateReferralStatus(referralId: String, status: ReferralStatus, outcomeNotes: String) {
        val s = sessions.require(Permission.WRITE_CLINICAL_NOTES)
        val e = dao.getReferral(referralId) ?: throw ConflictException("Referral not found")
        val p = patients.getById(e.patientId) ?: throw ConflictException("Patient not found")
        if (!patients.canOpen(s, p)) throw AccessDeniedException(Permission.WRITE_CLINICAL_NOTES)
        checkActive(p)
        if (e.status == ReferralStatus.COMPLETED.name || e.status == ReferralStatus.CANCELLED.name) {
            throw ConflictException("A completed or cancelled referral can't change status")
        }
        tx.run {
            dao.updateReferral(
                e.copy(
                    status = status.name,
                    outcomeNotes = Validators.optionalText(outcomeNotes, 800) ?: e.outcomeNotes,
                    outcomeAt = if (status == ReferralStatus.COMPLETED) clock.millis() else e.outcomeAt,
                ),
            )
            audit.log(s.staffId, "REFERRAL_UPDATED", "patient", e.patientId)
        }
    }

    // ---------- Clinic Workflow (Check-in, Waiting Queue, Triage, Lab Review Inbox, Discharge) ----------

    fun observeActiveQueue(): Flow<List<ClinicVisit>> = flow {
        val s = sessions.require(Permission.MANAGE_APPOINTMENTS)
        emitAll(
            dao.observeActiveQueue().map { rows ->
                rows.filter { patients.canOpen(s, it.v.patientId) }.map { r -> r.toVisit() }
            },
        )
    }

    fun observeVisitsForPatient(patientId: String): Flow<List<ClinicVisit>> = flow {
        requirePatient(patientId, Permission.MANAGE_APPOINTMENTS, Permission.VIEW_CLINICAL_NOTES)
        emitAll(dao.observeVisitsForPatient(patientId).map { rows -> rows.map { it.toVisit() } })
    }

    fun observePendingLabReviews(): Flow<List<PendingLabInboxItem>> = flow {
        val s = sessions.require(Permission.VIEW_CLINICAL_NOTES)
        emitAll(
            dao.observePendingLabReviews().map { list ->
                list.filter { patients.canOpen(s, it.patientId) }.map {
                    PendingLabInboxItem(
                        reportId = it.reportId, patientId = it.patientId, patientName = it.patientName,
                        title = it.title, reportDate = LocalDate.ofEpochDay(it.reportDate),
                        status = LabReportStatus.valueOf(it.status),
                    )
                }
            },
        )
    }

    private suspend fun PatientDao.canOpen(s: Session, patientId: String): Boolean {
        val p = getById(patientId) ?: return false
        return canOpen(s, p)
    }

    private fun com.medinest.professional.core.database.dao.ClinicVisitRow.toVisit() = ClinicVisit(
        id = v.id, patientId = v.patientId, patientName = patientName,
        patientNumber = formatPatientNumber(patientNumber),
        appointmentId = v.appointmentId, encounterId = v.encounterId,
        checkedInAt = Instant.ofEpochMilli(v.checkedInAt),
        triageAcuity = TriageAcuity.valueOf(v.triageAcuity),
        triageNotes = v.triageNotes, chiefComplaint = v.chiefComplaint,
        stage = ClinicVisitStage.valueOf(v.stage),
        assignedDoctorId = v.assignedDoctorId, assignedDoctorName = doctorName,
        dischargeSummary = v.dischargeSummary, followUpInstructions = v.followUpInstructions,
        dischargedAt = v.dischargedAt?.let(Instant::ofEpochMilli),
    )

    suspend fun checkInPatient(
        patientId: String,
        acuity: TriageAcuity,
        chiefComplaint: String,
        triageNotes: String,
        appointmentId: String? = null,
    ): String {
        val (s, p) = requirePatient(patientId, Permission.MANAGE_APPOINTMENTS, Permission.RECORD_VITALS)
        checkActive(p)
        val now = clock.millis()
        val id = UUID.randomUUID().toString()
        val triaged = s.has(Permission.RECORD_VITALS) || s.has(Permission.WRITE_CLINICAL_NOTES)
        tx.run {
            dao.insertVisit(
                ClinicVisitEntity(
                    id = id, patientId = patientId, appointmentId = appointmentId, encounterId = null,
                    checkedInAt = now, triageAcuity = acuity.name,
                    // Front-desk staff can record the complaint but not clinical triage notes.
                    triageNotes = if (triaged) Validators.optionalText(triageNotes, 500) else null,
                    chiefComplaint = Validators.optionalText(chiefComplaint, 300),
                    stage = if (triaged && triageNotes.isNotBlank()) ClinicVisitStage.TRIAGED.name else ClinicVisitStage.CHECKED_IN.name,
                    assignedDoctorId = p.responsibleStaffId,
                    dischargeSummary = null, followUpInstructions = null, dischargedAt = null,
                    createdAt = now, createdBy = s.staffId,
                ),
            )
            audit.log(s.staffId, "PATIENT_CHECKED_IN", "patient", patientId)
        }
        return id
    }

    suspend fun advanceVisitStage(visitId: String, stage: ClinicVisitStage, triageAcuity: TriageAcuity? = null, triageNotes: String? = null) {
        // Discharge needs a summary, so it only goes through dischargeVisit().
        if (stage == ClinicVisitStage.DISCHARGED) throw ValidationException("stage", "Use discharge to close a visit")
        val minPerm = Permission.RECORD_VITALS
        val s = sessions.require(minPerm)
        val v = dao.getVisit(visitId) ?: throw ConflictException("Visit not found")
        val p = patients.getById(v.patientId) ?: throw ConflictException("Patient not found")
        if (!patients.canOpen(s, p)) throw AccessDeniedException(minPerm)
        if (v.stage == ClinicVisitStage.DISCHARGED.name) throw ConflictException("Visit is already discharged")
        tx.run {
            dao.updateVisit(
                v.copy(
                    stage = stage.name,
                    triageAcuity = triageAcuity?.name ?: v.triageAcuity,
                    triageNotes = triageNotes?.let { Validators.optionalText(it, 500) } ?: v.triageNotes,
                ),
            )
            audit.log(s.staffId, "CLINIC_VISIT_${stage.name}", "patient", v.patientId)
        }
    }

    suspend fun dischargeVisit(visitId: String, summary: String, followUp: String) {
        val s = sessions.require(Permission.WRITE_CLINICAL_NOTES)
        val v = dao.getVisit(visitId) ?: throw ConflictException("Visit not found")
        val p = patients.getById(v.patientId) ?: throw ConflictException("Patient not found")
        if (!patients.canOpen(s, p)) throw AccessDeniedException(Permission.WRITE_CLINICAL_NOTES)
        if (v.stage == ClinicVisitStage.DISCHARGED.name) throw ConflictException("Visit is already discharged")
        tx.run {
            dao.updateVisit(
                v.copy(
                    stage = ClinicVisitStage.DISCHARGED.name,
                    dischargeSummary = requiredText(summary, "summary", 1000),
                    followUpInstructions = Validators.optionalText(followUp, 800),
                    dischargedAt = clock.millis(),
                ),
            )
            audit.log(s.staffId, "CLINIC_VISIT_DISCHARGED", "patient", v.patientId)
        }
    }

    // ---------- Rehabilitation & Physiotherapy ----------

    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeRehabPlans(patientId: String): Flow<List<RehabPlan>> = flow {
        requirePatient(patientId, Permission.VIEW_CLINICAL_NOTES, Permission.RECORD_VITALS)
        emitAll(
            dao.observeRehabPlans(patientId).flatMapLatest { plans ->
                if (plans.isEmpty()) flowOf(emptyList())
                else combine(plans.map { pl ->
                    dao.observeExercises(pl.id).map { ex ->
                        RehabPlan(
                            id = pl.id, patientId = pl.patientId, title = pl.title,
                            injuryOrCondition = pl.injuryOrCondition, goals = pl.goals, frequency = pl.frequency,
                            approvedByDoctorId = pl.approvedByDoctorId,
                            approvedAt = pl.approvedAt?.let(Instant::ofEpochMilli),
                            status = RehabPlanStatus.valueOf(pl.status),
                            createdAt = Instant.ofEpochMilli(pl.createdAt),
                            exercises = ex.map {
                                RehabExercise(it.id, it.planId, it.name, it.sets, it.reps, it.durationMin, it.instructions, it.sortOrder)
                            },
                        )
                    }
                }) { it.toList() }
            },
        )
    }

    suspend fun createRehabPlan(patientId: String, input: RehabPlanInput): String {
        val (s, p) = requirePatient(patientId, Permission.RECORD_VITALS, Permission.WRITE_CLINICAL_NOTES)
        checkActive(p)
        val isDoctor = s.has(Permission.WRITE_CLINICAL_NOTES)
        val now = clock.millis()
        val id = UUID.randomUUID().toString()
        tx.run {
            dao.insertRehabPlan(
                RehabPlanEntity(
                    id = id, patientId = patientId,
                    title = requiredText(input.title, "title", 120),
                    injuryOrCondition = requiredText(input.injuryOrCondition, "injuryOrCondition", 200),
                    goals = requiredText(input.goals, "goals", 500),
                    frequency = requiredText(input.frequency, "frequency", 80),
                    approvedByDoctorId = if (isDoctor) s.staffId else null,
                    approvedAt = if (isDoctor) now else null,
                    status = if (isDoctor) RehabPlanStatus.ACTIVE.name else RehabPlanStatus.DRAFT.name,
                    createdAt = now, createdBy = s.staffId,
                ),
            )
            audit.log(s.staffId, "REHAB_PLAN_CREATED", "patient", patientId)
        }
        return id
    }

    suspend fun approveRehabPlan(planId: String) {
        val s = sessions.require(Permission.WRITE_CLINICAL_NOTES)
        val pl = dao.getRehabPlan(planId) ?: throw ConflictException("Rehab plan not found")
        val p = patients.getById(pl.patientId) ?: throw ConflictException("Patient not found")
        if (!patients.canOpen(s, p)) throw AccessDeniedException(Permission.WRITE_CLINICAL_NOTES)
        checkActive(p)
        if (pl.approvedByDoctorId != null || pl.status != RehabPlanStatus.DRAFT.name) throw ConflictException("Rehab plan is not awaiting approval")
        tx.run {
            dao.updateRehabPlan(pl.copy(approvedByDoctorId = s.staffId, approvedAt = clock.millis(), status = RehabPlanStatus.ACTIVE.name))
            audit.log(s.staffId, "REHAB_PLAN_APPROVED", "patient", pl.patientId)
        }
    }

    suspend fun addRehabExercise(planId: String, input: RehabExerciseInput, sortOrder: Int = 0): String {
        val s = sessions.require(Permission.WRITE_CLINICAL_NOTES)
        val pl = dao.getRehabPlan(planId) ?: throw ConflictException("Rehab plan not found")
        val p = patients.getById(pl.patientId) ?: throw ConflictException("Patient not found")
        if (!patients.canOpen(s, p)) throw AccessDeniedException(Permission.WRITE_CLINICAL_NOTES)
        checkActive(p)
        val sets = input.sets.trim().toIntOrNull()?.takeIf { it in 1..20 } ?: throw ValidationException("sets", "Enter 1–20 sets")
        val reps = input.reps.trim().toIntOrNull()?.takeIf { it in 1..200 } ?: throw ValidationException("reps", "Enter 1–200 reps")
        val dur = input.durationMin.trim().takeIf { it.isNotEmpty() }?.let { d ->
            d.toIntOrNull()?.takeIf { it in 1..180 } ?: throw ValidationException("durationMin", "Enter 1–180 min")
        }
        val id = UUID.randomUUID().toString()
        tx.run {
            dao.insertExercise(
                RehabExerciseEntity(
                    id = id, planId = planId, name = requiredText(input.name, "name", 120),
                    sets = sets, reps = reps, durationMin = dur,
                    instructions = Validators.optionalText(input.instructions, 300),
                    sortOrder = sortOrder,
                ),
            )
            audit.log(s.staffId, "REHAB_EXERCISE_ADDED", "patient", pl.patientId)
        }
        return id
    }

    fun observeRehabSessions(patientId: String): Flow<List<RehabSession>> = flow {
        requirePatient(patientId, Permission.VIEW_CLINICAL_NOTES, Permission.RECORD_VITALS)
        emitAll(
            dao.observeRehabSessions(patientId).map { list ->
                list.map {
                    RehabSession(
                        id = it.id, planId = it.planId, patientId = it.patientId,
                        sessionAt = Instant.ofEpochMilli(it.sessionAt),
                        mobilityScore = it.mobilityScore, painScore = it.painScore,
                        milestoneNote = it.milestoneNote, completedExercises = it.completedExercises,
                    )
                }
            },
        )
    }

    suspend fun logRehabSession(patientId: String, input: RehabSessionInput): String {
        val (s, p) = requirePatient(patientId, Permission.RECORD_VITALS, Permission.WRITE_CLINICAL_NOTES)
        checkActive(p)
        val pl = dao.getRehabPlan(input.planId) ?: throw ConflictException("Rehab plan not found")
        if (pl.patientId != patientId) throw ValidationException("planId", "Rehab plan does not belong to this patient")
        if (pl.status != RehabPlanStatus.ACTIVE.name && pl.approvedByDoctorId != null) throw ValidationException("planId", "Rehab plan is not active")
        if (pl.approvedByDoctorId == null) throw ValidationException("planId", "Clinician approval is required before logging sessions against this rehab plan")
        if (input.mobilityScore !in 0..10 || input.painScore !in 0..10) throw ValidationException("score", "Scores must be 0–10")
        val completed = input.completedExercises.trim().toIntOrNull()?.coerceAtLeast(0) ?: 0
        val now = clock.millis()
        val id = UUID.randomUUID().toString()
        tx.run {
            dao.insertRehabSession(
                RehabSessionEntity(
                    id = id, planId = input.planId, patientId = patientId,
                    sessionAt = now, mobilityScore = input.mobilityScore, painScore = input.painScore,
                    milestoneNote = Validators.optionalText(input.milestoneNote, 400),
                    completedExercises = completed, enteredInError = false,
                    createdAt = now, createdBy = s.staffId,
                ),
            )
            audit.log(s.staffId, "REHAB_SESSION_LOGGED", "patient", patientId)
        }
        return id
    }
}
