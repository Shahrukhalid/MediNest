package com.medinest.professional.core.data

import com.medinest.professional.core.database.dao.ClinicalDao
import com.medinest.professional.core.database.dao.PatientDao
import com.medinest.professional.core.database.entity.DiagnosisEntity
import com.medinest.professional.core.database.entity.EncounterAmendmentEntity
import com.medinest.professional.core.database.entity.EncounterEntity
import com.medinest.professional.core.database.entity.EncounterRow
import com.medinest.professional.core.database.entity.PatientEntity
import com.medinest.professional.core.database.entity.VitalSignEntity
import com.medinest.professional.core.model.AccessDeniedException
import com.medinest.professional.core.model.Amendment
import com.medinest.professional.core.model.ConflictException
import com.medinest.professional.core.model.Diagnosis
import com.medinest.professional.core.model.DiagnosisCertainty
import com.medinest.professional.core.model.Encounter
import com.medinest.professional.core.model.EncounterContent
import com.medinest.professional.core.model.EncounterStatus
import com.medinest.professional.core.model.MeasurementSource
import com.medinest.professional.core.model.Permission
import com.medinest.professional.core.model.Session
import com.medinest.professional.core.model.ValidationException
import com.medinest.professional.core.model.Validators
import com.medinest.professional.core.model.VitalInput
import com.medinest.professional.core.model.VitalReading
import com.medinest.professional.core.model.VitalType
import com.medinest.professional.core.model.VitalValidation
import com.medinest.professional.core.security.SessionManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Consultations, diagnoses and vital signs.
 * - Drafts: editable by their author only.
 * - Finalized: immutable except through [amend], which stores each changed field's old and new value with a reason.
 * - Every write is audited against the patient.
 */
@Singleton
class ClinicalRepository @Inject constructor(
    private val dao: ClinicalDao,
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

    private suspend fun requireEncounter(id: String, vararg anyOf: Permission): Triple<Session, PatientEntity, EncounterEntity> {
        val e = dao.getEncounter(id) ?: throw ConflictException("Consultation not found")
        val (s, p) = requirePatient(e.patientId, *anyOf)
        return Triple(s, p, e)
    }

    // ---------- Consultations ----------

    fun observeEncounters(patientId: String): Flow<List<Encounter>> = flow {
        requirePatient(patientId, Permission.VIEW_CLINICAL_NOTES)
        emitAll(dao.observeEncountersForPatient(patientId).map { l -> l.map { it.toModel() } })
    }

    fun observeEncounter(id: String): Flow<Encounter?> = flow {
        requireEncounter(id, Permission.VIEW_CLINICAL_NOTES)
        emitAll(dao.observeEncounter(id).map { it?.toModel() })
    }

    suspend fun startEncounter(patientId: String): String {
        val (s, p) = requirePatient(patientId, Permission.WRITE_CLINICAL_NOTES)
        val now = clock.millis()
        val id = UUID.randomUUID().toString()
        tx.run {
            dao.insertEncounter(
                EncounterEntity(
                    id, p.clinicId, p.id, s.staffId, now, EncounterStatus.DRAFT.name, "", "", "", "", "", "", "", "",
                    null, "", 1, null, null, now, s.staffId, now, s.staffId,
                ),
            )
            audit.log(s.staffId, "ENCOUNTER_STARTED", "patient", p.id)
        }
        return id
    }

    suspend fun saveDraft(encounterId: String, content: EncounterContent) {
        val (s, _, e) = requireEncounter(encounterId, Permission.WRITE_CLINICAL_NOTES)
        if (e.status != EncounterStatus.DRAFT.name) throw ConflictException("Finalized consultations can only be amended")
        if (e.doctorStaffId != s.staffId) throw ConflictException("Only the author can edit this draft")
        val c = clean(content)
        tx.run {
            dao.updateEncounter(e.withContent(c).copy(updatedAt = clock.millis(), updatedBy = s.staffId))
            audit.log(s.staffId, "ENCOUNTER_DRAFT_SAVED", "patient", e.patientId)
        }
    }

    suspend fun finalize(encounterId: String, content: EncounterContent) {
        val (s, _, e) = requireEncounter(encounterId, Permission.FINALIZE_ENCOUNTER)
        if (e.status != EncounterStatus.DRAFT.name) throw ConflictException("Already finalized")
        if (e.doctorStaffId != s.staffId) throw ConflictException("Only the author can finalize this consultation")
        val c = clean(content)
        if (c.chiefComplaint.isBlank()) throw ValidationException("chiefComplaint", "Required before finalizing")
        val now = clock.millis()
        tx.run {
            dao.updateEncounter(
                e.withContent(c).copy(
                    status = EncounterStatus.FINALIZED.name, finalizedAt = now, finalizedBy = s.staffId, updatedAt = now, updatedBy = s.staffId,
                ),
            )
            audit.log(s.staffId, "ENCOUNTER_FINALIZED", "patient", e.patientId)
        }
    }

    /** Changes a finalized consultation. Each changed field is stored with its previous value, the reason and the author. */
    suspend fun amend(encounterId: String, updated: EncounterContent, reason: String) {
        val (s, _, e) = requireEncounter(encounterId, Permission.WRITE_CLINICAL_NOTES)
        if (e.status != EncounterStatus.FINALIZED.name) throw ConflictException("Drafts are edited directly")
        val why = Validators.requireName("reason", reason)
        val c = clean(updated)
        if (c.chiefComplaint.isBlank()) throw ValidationException("chiefComplaint", "Required")
        val changes = e.content().diff(c)
        if (changes.isEmpty()) throw ValidationException("reason", "Nothing was changed")
        val now = clock.millis()
        tx.run {
            changes.forEach { (field, old, new) ->
                dao.insertAmendment(EncounterAmendmentEntity(UUID.randomUUID().toString(), e.id, field, old, new, why, now, s.staffId))
            }
            dao.updateEncounter(e.withContent(c).copy(version = e.version + 1, updatedAt = now, updatedBy = s.staffId))
            audit.log(s.staffId, "ENCOUNTER_AMENDED", "patient", e.patientId)
        }
    }

    fun observeAmendments(encounterId: String): Flow<List<Amendment>> = flow {
        requireEncounter(encounterId, Permission.VIEW_CLINICAL_NOTES)
        emitAll(
            dao.observeAmendments(encounterId).map { l ->
                l.map { Amendment(it.a.field, it.a.oldValue, it.a.newValue, it.a.reason, Instant.ofEpochMilli(it.a.amendedAt), it.byName) }
            },
        )
    }

    fun observePendingFollowUps(today: LocalDate): Flow<Int> {
        val s = sessions.require(Permission.VIEW_PATIENT_DEMOGRAPHICS)
        return dao.observePendingFollowUps(s.clinicId, today.toEpochDay(), restrictedStaffId(s))
    }

    private fun clean(c: EncounterContent): EncounterContent {
        fun t(v: String, max: Int = 4000) = v.trim().also { if (it.length > max) throw ValidationException("text", "Text is too long ($max characters max)") }
        return c.copy(
            chiefComplaint = t(c.chiefComplaint, 500), symptoms = t(c.symptoms), symptomDuration = t(c.symptomDuration, 200),
            relevantHistory = t(c.relevantHistory), examinationFindings = t(c.examinationFindings), assessment = t(c.assessment),
            treatmentPlan = t(c.treatmentPlan), followUpInstructions = t(c.followUpInstructions), notes = t(c.notes, 8000),
        )
    }

    // ---------- Diagnoses ----------

    fun observeDiagnoses(encounterId: String): Flow<List<Diagnosis>> = flow {
        requireEncounter(encounterId, Permission.VIEW_CLINICAL_NOTES)
        emitAll(
            dao.observeDiagnoses(encounterId).map { l ->
                l.map { Diagnosis(it.id, it.description, it.code, DiagnosisCertainty.valueOf(it.certainty), it.isPrimary, it.enteredInError) }
            },
        )
    }

    /** On a finalized consultation a [reason] is required and the addition is recorded as an amendment. */
    suspend fun addDiagnosis(encounterId: String, description: String, code: String?, certainty: DiagnosisCertainty, primary: Boolean, reason: String?) {
        val (s, _, e) = requireEncounter(encounterId, Permission.WRITE_CLINICAL_NOTES)
        val desc = Validators.requireName("diagnosis", description)
        val finalized = e.status == EncounterStatus.FINALIZED.name
        if (!finalized && e.doctorStaffId != s.staffId) throw ConflictException("Only the author can edit this draft")
        val why = if (finalized) Validators.requireName("reason", reason.orEmpty()) else null
        val now = clock.millis()
        tx.run {
            if (primary) dao.clearPrimary(e.id)
            dao.insertDiagnosis(
                DiagnosisEntity(UUID.randomUUID().toString(), e.id, e.patientId, desc, Validators.optionalText(code, 20), certainty.name, primary, false, now, s.staffId),
            )
            if (why != null) dao.insertAmendment(EncounterAmendmentEntity(UUID.randomUUID().toString(), e.id, "diagnosis", "", desc, why, now, s.staffId))
            audit.log(s.staffId, "DIAGNOSIS_ADDED", "patient", e.patientId)
        }
    }

    /** Diagnoses are never deleted; one recorded by mistake is marked entered-in-error (reason required once finalized). */
    suspend fun markDiagnosisInError(diagnosisId: String, reason: String?) {
        val d = dao.getDiagnosis(diagnosisId) ?: throw ConflictException("Diagnosis not found")
        val (s, _, e) = requireEncounter(d.encounterId, Permission.WRITE_CLINICAL_NOTES)
        val finalized = e.status == EncounterStatus.FINALIZED.name
        if (!finalized && e.doctorStaffId != s.staffId) throw ConflictException("Only the author can edit this draft")
        val why = if (finalized) Validators.requireName("reason", reason.orEmpty()) else null
        val now = clock.millis()
        tx.run {
            dao.updateDiagnosis(d.copy(enteredInError = true, isPrimary = false))
            if (why != null) dao.insertAmendment(EncounterAmendmentEntity(UUID.randomUUID().toString(), e.id, "diagnosis", d.description, "(entered in error)", why, now, s.staffId))
            audit.log(s.staffId, "DIAGNOSIS_ENTERED_IN_ERROR", "patient", e.patientId)
        }
    }

    // ---------- Vital signs ----------

    fun observeVitals(patientId: String): Flow<List<VitalReading>> = flow {
        requirePatient(patientId, Permission.VIEW_CLINICAL_NOTES, Permission.RECORD_VITALS)
        emitAll(
            dao.observeVitals(patientId).map { l ->
                l.map {
                    VitalReading(
                        it.v.id, VitalType.valueOf(it.v.type), it.v.value, it.v.value2, Instant.ofEpochMilli(it.v.measuredAt),
                        MeasurementSource.valueOf(it.v.source), it.byName, it.v.encounterId, it.v.notes,
                    )
                }
            },
        )
    }

    suspend fun recordVitals(patientId: String, inputs: List<VitalInput>, measuredAt: Instant, encounterId: String?) {
        val (s, _) = requirePatient(patientId, Permission.RECORD_VITALS)
        if (inputs.isEmpty()) throw ValidationException("value", "Enter at least one measurement")
        if (measuredAt.isAfter(clock.instant().plusSeconds(300))) throw ValidationException("measuredAt", "Cannot be in the future")
        if (encounterId != null) {
            val e = dao.getEncounter(encounterId)
            if (e == null || e.patientId != patientId) throw ConflictException("Consultation not found")
        }
        val parsed = inputs.map { it to VitalValidation.parse(it) }
        val now = clock.millis()
        tx.run {
            parsed.forEach { (input, values) ->
                dao.insertVital(
                    VitalSignEntity(
                        UUID.randomUUID().toString(), patientId, encounterId, input.type.name, values.first, values.second, input.type.unit,
                        measuredAt.toEpochMilli(), input.source.name, Validators.optionalText(input.notes, 300), false, now, s.staffId,
                    ),
                )
            }
            audit.log(s.staffId, "VITALS_RECORDED", "patient", patientId)
        }
    }

    suspend fun markVitalInError(vitalId: String) {
        val v = dao.getVital(vitalId) ?: throw ConflictException("Measurement not found")
        val (s, _) = requirePatient(v.patientId, Permission.RECORD_VITALS)
        tx.run {
            dao.updateVital(v.copy(enteredInError = true))
            audit.log(s.staffId, "VITAL_ENTERED_IN_ERROR", "patient", v.patientId)
        }
    }
}

private fun EncounterEntity.content() = EncounterContent(
    chiefComplaint, symptoms, symptomDuration, relevantHistory, examinationFindings, assessment, treatmentPlan,
    followUpInstructions, followUpDate?.let { LocalDate.ofEpochDay(it) }, notes,
)

private fun EncounterEntity.withContent(c: EncounterContent) = copy(
    chiefComplaint = c.chiefComplaint, symptoms = c.symptoms, symptomDuration = c.symptomDuration, relevantHistory = c.relevantHistory,
    examinationFindings = c.examinationFindings, assessment = c.assessment, treatmentPlan = c.treatmentPlan,
    followUpInstructions = c.followUpInstructions, followUpDate = c.followUpDate?.toEpochDay(), notes = c.notes,
)

private fun EncounterRow.toModel() = Encounter(
    e.id, e.patientId, e.doctorStaffId, doctorName, Instant.ofEpochMilli(e.encounterAt), EncounterStatus.valueOf(e.status),
    e.content(), e.version, e.finalizedAt?.let { Instant.ofEpochMilli(it) },
)
