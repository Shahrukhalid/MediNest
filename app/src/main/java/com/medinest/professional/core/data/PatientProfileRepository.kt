package com.medinest.professional.core.data

import com.medinest.professional.core.database.dao.PatientDao
import com.medinest.professional.core.database.dao.PatientProfileDao
import com.medinest.professional.core.database.entity.PatientEmergencyInfoEntity
import com.medinest.professional.core.database.entity.PatientEntity
import com.medinest.professional.core.database.entity.PatientTagEntity
import com.medinest.professional.core.database.entity.SocialHistoryEntity
import com.medinest.professional.core.database.entity.SurgicalHistoryEntity
import com.medinest.professional.core.model.AccessDeniedException
import com.medinest.professional.core.model.AdvanceDirective
import com.medinest.professional.core.model.AlcoholUse
import com.medinest.professional.core.model.ConflictException
import com.medinest.professional.core.model.DirectiveInput
import com.medinest.professional.core.model.EmergencyInfo
import com.medinest.professional.core.model.IdentifiersInput
import com.medinest.professional.core.model.PatientIdentifiers
import com.medinest.professional.core.model.PatientTag
import com.medinest.professional.core.model.Permission
import com.medinest.professional.core.model.Session
import com.medinest.professional.core.model.SmokingStatus
import com.medinest.professional.core.model.SocialHistory
import com.medinest.professional.core.model.SocialHistoryInput
import com.medinest.professional.core.model.SurgicalHistoryItem
import com.medinest.professional.core.model.SurgicalInput
import com.medinest.professional.core.model.TagColor
import com.medinest.professional.core.model.TagInput
import com.medinest.professional.core.model.ValidationException
import com.medinest.professional.core.model.Validators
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
 * Patient profile details added in DB v23: emergency information and identifiers, tags and alert flags,
 * surgical history and social history. Every call checks the role permission and patient-level access,
 * archived records are read-only, and every write is audited in the same transaction.
 */
@Singleton
class PatientProfileRepository @Inject constructor(
    private val dao: PatientProfileDao,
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

    private fun emptyEmergency(patientId: String, now: Long, by: String) = PatientEmergencyInfoEntity(
        patientId, null, null, null, null, AdvanceDirective.NOT_RECORDED.name, null, null, now, by,
    )

    // ---------- Emergency information & identifiers ----------

    fun observeEmergency(patientId: String): Flow<EmergencyInfo?> = flow {
        requirePatient(patientId, Permission.VIEW_PATIENT_DEMOGRAPHICS)
        emitAll(
            dao.observeEmergency(patientId).map { e ->
                e?.let {
                    EmergencyInfo(
                        nationalId = it.nationalId, passportNumber = it.passportNumber, preferredLanguage = it.preferredLanguage,
                        organDonor = it.organDonor,
                        advanceDirective = runCatching { AdvanceDirective.valueOf(it.advanceDirective) }.getOrDefault(AdvanceDirective.NOT_RECORDED),
                        directiveNotes = it.directiveNotes, criticalAlert = it.criticalAlert,
                        updatedAt = Instant.ofEpochMilli(it.updatedAt),
                    )
                }
            },
        )
    }

    /** National ID, passport, language and organ donation are demographic: front desk and doctors can edit them. */
    suspend fun saveIdentifiers(patientId: String, input: IdentifiersInput) {
        val (s, p) = requirePatient(patientId, Permission.EDIT_PATIENT_DEMOGRAPHICS)
        checkActive(p)
        val national = PatientIdentifiers.nationalId(input.nationalId)
        val passport = PatientIdentifiers.passport(input.passportNumber)
        val language = Validators.optionalText(input.preferredLanguage, 40)
        val now = clock.millis()
        tx.run {
            val base = dao.getEmergency(patientId) ?: emptyEmergency(patientId, now, s.staffId)
            dao.upsertEmergency(
                base.copy(nationalId = national, passportNumber = passport, preferredLanguage = language, organDonor = input.organDonor, updatedAt = now, updatedBy = s.staffId),
            )
            audit.log(s.staffId, "PATIENT_IDENTIFIERS_UPDATED", "patient", patientId)
        }
    }

    /** Advance directive and the critical alert are clinical statements: doctors only. */
    suspend fun saveDirectives(patientId: String, input: DirectiveInput) {
        val (s, p) = requirePatient(patientId, Permission.WRITE_CLINICAL_NOTES)
        checkActive(p)
        val notes = Validators.optionalText(input.directiveNotes, 500)
        val alert = Validators.optionalText(input.criticalAlert, 200)
        val now = clock.millis()
        tx.run {
            val base = dao.getEmergency(patientId) ?: emptyEmergency(patientId, now, s.staffId)
            dao.upsertEmergency(
                base.copy(advanceDirective = input.advanceDirective.name, directiveNotes = notes, criticalAlert = alert, updatedAt = now, updatedBy = s.staffId),
            )
            audit.log(s.staffId, "PATIENT_DIRECTIVES_UPDATED", "patient", patientId)
        }
    }

    // ---------- Tags & alert flags ----------

    fun observeTags(patientId: String): Flow<List<PatientTag>> = flow {
        requirePatient(patientId, Permission.VIEW_PATIENT_DEMOGRAPHICS)
        emitAll(
            dao.observeTags(patientId).map { list ->
                list.map { PatientTag(it.id, it.label, runCatching { TagColor.valueOf(it.color) }.getOrDefault(TagColor.BLUE), it.isAlert) }
            },
        )
    }

    suspend fun addTag(patientId: String, input: TagInput): String {
        // Alert flags warn every clinician who opens the chart, so only clinical staff can raise them.
        val (s, p) = if (input.isAlert) requirePatient(patientId, Permission.WRITE_CLINICAL_NOTES, Permission.RECORD_VITALS)
        else requirePatient(patientId, Permission.EDIT_PATIENT_DEMOGRAPHICS, Permission.WRITE_CLINICAL_NOTES, Permission.RECORD_VITALS)
        checkActive(p)
        val label = input.label.trim()
        if (label.isEmpty()) throw ValidationException("label", "Required")
        if (label.length > MAX_TAG_LENGTH) throw ValidationException("label", "Must be $MAX_TAG_LENGTH characters or fewer")
        val id = UUID.randomUUID().toString()
        tx.run {
            val existing = dao.activeTags(patientId)
            if (existing.any { it.label.equals(label, ignoreCase = true) }) throw ValidationException("label", "This tag is already on the patient")
            if (existing.size >= MAX_TAGS) throw ValidationException("label", "A patient can have at most $MAX_TAGS tags")
            dao.insertTag(PatientTagEntity(id, patientId, label, input.color.name, input.isAlert, true, clock.millis(), s.staffId))
            audit.log(s.staffId, if (input.isAlert) "PATIENT_ALERT_FLAG_ADDED" else "PATIENT_TAG_ADDED", "patient", patientId)
        }
        return id
    }

    suspend fun removeTag(tagId: String) {
        val t = dao.getTag(tagId) ?: throw ConflictException("Tag not found")
        val (s, p) = if (t.isAlert) requirePatient(t.patientId, Permission.WRITE_CLINICAL_NOTES, Permission.RECORD_VITALS)
        else requirePatient(t.patientId, Permission.EDIT_PATIENT_DEMOGRAPHICS, Permission.WRITE_CLINICAL_NOTES, Permission.RECORD_VITALS)
        checkActive(p)
        if (!t.active) return
        tx.run {
            dao.updateTag(t.copy(active = false))
            audit.log(s.staffId, if (t.isAlert) "PATIENT_ALERT_FLAG_REMOVED" else "PATIENT_TAG_REMOVED", "patient", t.patientId)
        }
    }

    // ---------- Surgical history ----------

    fun observeSurgical(patientId: String): Flow<List<SurgicalHistoryItem>> = flow {
        requirePatient(patientId, Permission.VIEW_CLINICAL_NOTES, Permission.RECORD_VITALS)
        emitAll(
            dao.observeSurgical(patientId).map { list ->
                list.map {
                    SurgicalHistoryItem(it.id, it.procedureName, it.performedOnEpochDay?.let(LocalDate::ofEpochDay), it.facility, it.complications, it.notes)
                }
            },
        )
    }

    suspend fun addSurgical(patientId: String, input: SurgicalInput): String {
        val (s, p) = requirePatient(patientId, Permission.WRITE_CLINICAL_NOTES, Permission.RECORD_VITALS)
        checkActive(p)
        val name = input.procedure.trim()
        if (name.isEmpty()) throw ValidationException("procedure", "Required")
        if (name.length > 150) throw ValidationException("procedure", "Must be 150 characters or fewer")
        val today = LocalDate.now(clock)
        input.performedOn?.let {
            if (it.isAfter(today)) throw ValidationException("performedOn", "Date can't be in the future")
            if (it.isBefore(LocalDate.ofEpochDay(p.dateOfBirthEpochDay))) throw ValidationException("performedOn", "Date is before the patient's birth")
        }
        val now = clock.millis()
        val id = UUID.randomUUID().toString()
        tx.run {
            dao.insertSurgical(
                SurgicalHistoryEntity(
                    id, patientId, name, input.performedOn?.toEpochDay(),
                    Validators.optionalText(input.facility, 120), Validators.optionalText(input.complications, 300),
                    Validators.optionalText(input.notes, 500), false, now, s.staffId,
                ),
            )
            audit.log(s.staffId, "SURGICAL_HISTORY_ADDED", "patient", patientId)
        }
        return id
    }

    /** History is never deleted: a wrong entry is marked as entered in error and hidden. */
    suspend fun markSurgicalEnteredInError(itemId: String) {
        val e = dao.getSurgical(itemId) ?: throw ConflictException("Entry not found")
        val (s, p) = requirePatient(e.patientId, Permission.WRITE_CLINICAL_NOTES)
        checkActive(p)
        if (e.enteredInError) return
        tx.run {
            dao.updateSurgical(e.copy(enteredInError = true))
            audit.log(s.staffId, "SURGICAL_HISTORY_ENTERED_IN_ERROR", "patient", e.patientId)
        }
    }

    // ---------- Social history ----------

    fun observeSocial(patientId: String): Flow<SocialHistory?> = flow {
        requirePatient(patientId, Permission.VIEW_CLINICAL_NOTES, Permission.RECORD_VITALS)
        emitAll(
            dao.observeSocial(patientId).map { e ->
                e?.let {
                    SocialHistory(
                        smoking = runCatching { SmokingStatus.valueOf(it.smoking) }.getOrDefault(SmokingStatus.UNKNOWN),
                        packYears = it.packYears,
                        alcohol = runCatching { AlcoholUse.valueOf(it.alcohol) }.getOrDefault(AlcoholUse.UNKNOWN),
                        substanceUse = it.substanceUse, occupation = it.occupation, physicalActivity = it.physicalActivity,
                        diet = it.diet, livingSituation = it.livingSituation, updatedAt = Instant.ofEpochMilli(it.updatedAt),
                    )
                }
            },
        )
    }

    suspend fun saveSocial(patientId: String, input: SocialHistoryInput) {
        val (s, p) = requirePatient(patientId, Permission.WRITE_CLINICAL_NOTES, Permission.RECORD_VITALS)
        checkActive(p)
        val packYears = input.packYears.trim().takeIf { it.isNotEmpty() }?.let { raw ->
            raw.replace(',', '.').toDoubleOrNull()?.takeIf { it in 0.0..200.0 }
                ?: throw ValidationException("packYears", "Enter 0–200")
        }
        if (packYears != null && input.smoking == SmokingStatus.NEVER && packYears > 0.0) {
            throw ValidationException("packYears", "Pack-years must be empty for someone who never smoked")
        }
        val now = clock.millis()
        tx.run {
            dao.upsertSocial(
                SocialHistoryEntity(
                    patientId, input.smoking.name, packYears, input.alcohol.name,
                    Validators.optionalText(input.substanceUse, 200), Validators.optionalText(input.occupation, 120),
                    Validators.optionalText(input.physicalActivity, 200), Validators.optionalText(input.diet, 200),
                    Validators.optionalText(input.livingSituation, 200), now, s.staffId,
                ),
            )
            audit.log(s.staffId, "SOCIAL_HISTORY_UPDATED", "patient", patientId)
        }
    }

    private companion object {
        const val MAX_TAGS = 12
        const val MAX_TAG_LENGTH = 30
    }
}
