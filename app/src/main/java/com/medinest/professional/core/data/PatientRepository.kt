package com.medinest.professional.core.data

import com.medinest.professional.core.database.dao.PatientDao
import com.medinest.professional.core.database.dao.PatientQueries
import com.medinest.professional.core.database.entity.MedicalConditionEntity
import com.medinest.professional.core.database.entity.PatientAllergyEntity
import com.medinest.professional.core.database.entity.PatientContactEntity
import com.medinest.professional.core.database.entity.PatientEntity
import com.medinest.professional.core.database.entity.StaffPatientAccessEntity
import com.medinest.professional.core.model.AccessDeniedException
import com.medinest.professional.core.model.AgeGroup
import com.medinest.professional.core.model.Allergy
import com.medinest.professional.core.model.AllergySeverity
import com.medinest.professional.core.model.BloodGroup
import com.medinest.professional.core.model.ConditionStatus
import com.medinest.professional.core.model.ConflictException
import com.medinest.professional.core.model.DoctorOption
import com.medinest.professional.core.model.DuplicateCandidate
import com.medinest.professional.core.model.DuplicateReason
import com.medinest.professional.core.model.EmergencyContact
import com.medinest.professional.core.model.MedicalCondition
import com.medinest.professional.core.model.NameMatching
import com.medinest.professional.core.model.Patient
import com.medinest.professional.core.model.PatientDraft
import com.medinest.professional.core.model.PatientFilter
import com.medinest.professional.core.model.PatientSummary
import com.medinest.professional.core.model.Permission
import com.medinest.professional.core.model.RegistrationResult
import com.medinest.professional.core.model.Session
import com.medinest.professional.core.model.Sex
import com.medinest.professional.core.model.StaffRole
import com.medinest.professional.core.model.TimelineEntry
import com.medinest.professional.core.model.ValidationException
import com.medinest.professional.core.model.Validators
import com.medinest.professional.core.model.parsePatientNumber
import com.medinest.professional.core.security.SessionManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Patient records. Permissions are checked on every call; non-admin doctors are limited to patients
 * they are responsible for or have been granted access to (spec Part 6).
 */
@Singleton
class PatientRepository(
    private val dao: PatientDao,
    private val sessions: SessionManager,
    private val audit: AuditLogger,
    private val tx: TransactionRunner,
    private val clock: Clock,
    private val zone: ZoneId,
) {
    @Inject constructor(dao: PatientDao, sessions: SessionManager, audit: AuditLogger, tx: TransactionRunner, clock: Clock) :
        this(dao, sessions, audit, tx, clock, ZoneId.systemDefault())

    fun today(): LocalDate = clock.instant().atZone(zone).toLocalDate()

    // ---------- Access ----------

    private suspend fun canOpen(s: Session, p: PatientEntity): Boolean = dao.canOpen(s, p)

    private suspend fun requirePatient(id: String, permission: Permission): Pair<Session, PatientEntity> {
        val s = sessions.require(permission)
        val p = dao.getById(id) ?: throw ConflictException("Patient not found")
        if (!canOpen(s, p)) throw AccessDeniedException(permission)
        return s to p
    }

    private fun requireAny(vararg permissions: Permission): Session {
        val s = sessions.current() ?: throw AccessDeniedException(permissions.first())
        if (permissions.none { s.has(it) }) throw AccessDeniedException(permissions.first())
        return s
    }

    // ---------- Directory ----------

    fun observeDirectory(filter: PatientFilter): Flow<List<PatientSummary>> {
        val s = sessions.require(Permission.VIEW_PATIENT_DEMOGRAPHICS)
        val q = filter.query.trim()
        val norm = NameMatching.normalize(q).takeIf { it.isNotEmpty() }
        val digits = q.filter { it.isDigit() }.takeIf { it.length >= 3 }
        val adultCutoff = today().minusYears(18).toEpochDay()
        val query = PatientQueries.list(
            clinicId = s.clinicId,
            restrictToStaffId = restrictedStaffId(s),
            nameLike = norm?.let { "%" + PatientQueries.escapeLike(it) + "%" },
            phoneLike = digits?.let { "%$it%" },
            number = if (q.isNotEmpty()) parsePatientNumber(q) else null,
            sex = filter.sex?.name,
            bornAfterEpochDay = if (filter.ageGroup == AgeGroup.CHILD) adultCutoff else null,
            bornOnOrBeforeEpochDay = if (filter.ageGroup == AgeGroup.ADULT) adultCutoff else null,
            responsibleStaffId = filter.responsibleStaffId,
            orderBy = filter.sort.name,
        )
        return dao.observeList(query).map { rows -> rows.map { PatientSummary(it.patient.toModel(), it.allergyCount) } }
    }

    fun observeAssignableDoctors(): Flow<List<DoctorOption>> {
        val s = sessions.require(Permission.EDIT_PATIENT_DEMOGRAPHICS)
        return dao.observeActiveDoctors(s.clinicId).map { l -> l.map { DoctorOption(it.id, it.fullName) } }
    }

    // ---------- Registration ----------

    private data class Clean(
        val name: String, val norm: String, val dob: LocalDate, val phone: String?, val phoneDigits: String?,
        val email: String?, val address: String?, val notes: String?, val contact: EmergencyContact?,
        val gestationalAgeWeeks: Int?,
    )

    private fun validate(d: PatientDraft): Clean {
        val name = Validators.requireName("fullName", d.fullName)
        val dob = d.dateOfBirth ?: throw ValidationException("dateOfBirth", "Required")
        if (dob.isAfter(today())) throw ValidationException("dateOfBirth", "Cannot be in the future")
        if (dob.isBefore(today().minusYears(130))) throw ValidationException("dateOfBirth", "Check the year")
        d.gestationalAgeWeeks?.let {
            if (it !in 22..42) throw ValidationException("gestationalAgeWeeks", "Gestational age must be 22–42 weeks")
        }
        val phone = Validators.optionalPhone(d.phone)
        val contact = d.emergencyContact?.takeIf { !it.name.isBlank() || !it.phone.isNullOrBlank() || !it.relationship.isNullOrBlank() }?.let {
            EmergencyContact(
                it.id,
                Validators.requireName("contactName", it.name),
                Validators.optionalText(it.relationship, 60),
                try { Validators.optionalPhone(it.phone) } catch (e: ValidationException) { throw ValidationException("contactPhone", "Invalid phone number") },
            )
        }
        return Clean(
            name, NameMatching.normalize(name), dob, phone, NameMatching.phoneDigits(phone),
            Validators.optionalEmail(d.email), Validators.optionalText(d.address), Validators.optionalText(d.notes, 2000), contact,
            d.gestationalAgeWeeks,
        )
    }

    private suspend fun validateDoctor(s: Session, id: String?): String? {
        if (id == null) return null
        val ok = sessionsDoctorIds(s).contains(id)
        if (!ok) throw ValidationException("responsible", "Choose an active doctor of this clinic")
        return id
    }

    private suspend fun sessionsDoctorIds(s: Session): Set<String> =
        dao.observeActiveDoctors(s.clinicId).first().map { it.id }.toSet()

    suspend fun findDuplicates(draft: PatientDraft, excludeId: String = ""): List<DuplicateCandidate> {
        val s = sessions.require(Permission.VIEW_PATIENT_DEMOGRAPHICS)
        val c = validate(draft)
        return findDuplicates(s, c.norm, c.dob, c.phoneDigits, excludeId)
    }

    private suspend fun findDuplicates(s: Session, norm: String, dob: LocalDate, phoneDigits: String?, excludeId: String) =
        dao.duplicateCandidates(s.clinicId, norm, dob.toEpochDay(), phoneDigits, excludeId).mapNotNull { e ->
            val sameDob = e.dateOfBirthEpochDay == dob.toEpochDay()
            val reasons = buildList {
                if (sameDob && e.nameNormalized == norm) add(DuplicateReason.SAME_NAME_AND_DOB)
                else if (sameDob && NameMatching.similar(e.nameNormalized, norm)) add(DuplicateReason.SIMILAR_NAME_AND_DOB)
                else if (e.nameNormalized == norm) add(DuplicateReason.SAME_NAME)
                if (phoneDigits != null && e.phoneDigits == phoneDigits) add(DuplicateReason.SAME_PHONE)
            }
            if (reasons.isEmpty()) null
            else DuplicateCandidate(PatientSummary(e.toModel(), dao.activeAllergyCount(e.id)), reasons, restricted = !canOpen(s, e))
        }

    /**
     * Registers a patient. Unless [confirmedNotDuplicate], possible duplicates are returned and nothing is saved.
     * Records are never merged automatically.
     */
    suspend fun register(draft: PatientDraft, confirmedNotDuplicate: Boolean): RegistrationResult {
        val s = sessions.require(Permission.EDIT_PATIENT_DEMOGRAPHICS)
        val c = validate(draft)
        val restricted = restrictedStaffId(s)
        val responsible = validateDoctor(s, draft.responsibleStaffId ?: restricted)
        if (!confirmedNotDuplicate) {
            val dups = findDuplicates(s, c.norm, c.dob, c.phoneDigits, "")
            if (dups.isNotEmpty()) return RegistrationResult.PossibleDuplicates(dups)
        }
        val now = clock.millis()
        val id = UUID.randomUUID().toString()
        val entity = tx.run {
            val e = PatientEntity(
                id, s.clinicId, dao.maxNumber(s.clinicId) + 1, c.name, c.norm, c.dob.toEpochDay(), draft.sex.name,
                c.phone, c.phoneDigits, c.email, c.address, draft.bloodGroup?.name, responsible, c.notes,
                registeredAt = now, isArchived = false, createdAt = now, createdBy = s.staffId, updatedAt = now, updatedBy = s.staffId,
                gestationalAgeWeeks = c.gestationalAgeWeeks,
            )
            dao.insert(e)
            c.contact?.let { dao.insertContact(PatientContactEntity(UUID.randomUUID().toString(), id, it.name, it.relationship, it.phone, true, now, s.staffId)) }
            // A doctor who registers a patient for a colleague keeps access to the record they created.
            if (restricted != null && responsible != restricted) dao.grantAccess(StaffPatientAccessEntity(id, restricted, now, s.staffId))
            audit.log(s.staffId, AuditAction.CREATE, "patient", id)
            e
        }
        return RegistrationResult.Created(entity.toModel())
    }

    suspend fun update(patientId: String, draft: PatientDraft) {
        val (s, current) = requirePatient(patientId, Permission.EDIT_PATIENT_DEMOGRAPHICS)
        if (current.isArchived) throw ConflictException("Unarchive the patient before editing details")
        val c = validate(draft)
        val responsible = validateDoctor(s, draft.responsibleStaffId)
        val now = clock.millis()
        tx.run {
            dao.update(
                current.copy(
                    fullName = c.name, nameNormalized = c.norm, dateOfBirthEpochDay = c.dob.toEpochDay(), sex = draft.sex.name,
                    phone = c.phone, phoneDigits = c.phoneDigits, email = c.email, address = c.address,
                    bloodGroup = draft.bloodGroup?.name, responsibleStaffId = responsible, notes = c.notes,
                    gestationalAgeWeeks = c.gestationalAgeWeeks,
                    updatedAt = now, updatedBy = s.staffId,
                ),
            )
            val existing = dao.emergencyContact(patientId)
            val ct = c.contact
            if (ct != null && existing != null) dao.updateContact(existing.copy(name = ct.name, relationship = ct.relationship, phone = ct.phone))
            else if (ct != null) dao.insertContact(PatientContactEntity(UUID.randomUUID().toString(), patientId, ct.name, ct.relationship, ct.phone, true, now, s.staffId))
            val restricted = restrictedStaffId(s)
            if (restricted != null && responsible != restricted) dao.grantAccess(StaffPatientAccessEntity(patientId, restricted, now, s.staffId))
            audit.log(s.staffId, AuditAction.UPDATE, "patient", patientId)
        }
    }

    suspend fun grantDoctorAccess(patientId: String, staffId: String) {
        val s = sessions.require(Permission.MANAGE_STAFF)
        val p = dao.getById(patientId)?.takeIf { it.clinicId == s.clinicId } ?: throw ConflictException("Patient not found")
        validateDoctor(s, staffId)
        tx.run {
            dao.grantAccess(StaffPatientAccessEntity(p.id, staffId, clock.millis(), s.staffId))
            audit.log(s.staffId, "ACCESS_GRANTED", "patient", p.id)
        }
    }

    // ---------- Profile ----------

    fun observePatient(id: String): Flow<Patient?> = flow {
        requirePatient(id, Permission.VIEW_PATIENT_DEMOGRAPHICS)
        emitAll(dao.observeById(id).map { it?.toModel() })
    }

    suspend fun emergencyContact(id: String): EmergencyContact? {
        requirePatient(id, Permission.VIEW_PATIENT_DEMOGRAPHICS)
        return dao.emergencyContact(id)?.let { EmergencyContact(it.id, it.name, it.relationship, it.phone) }
    }

    fun observeEmergencyContact(id: String): Flow<EmergencyContact?> = flow {
        requirePatient(id, Permission.VIEW_PATIENT_DEMOGRAPHICS)
        emitAll(dao.observeEmergencyContact(id).map { e -> e?.let { EmergencyContact(it.id, it.name, it.relationship, it.phone) } })
    }

    suspend fun staffName(staffId: String?): String? {
        sessions.require(Permission.VIEW_PATIENT_DEMOGRAPHICS)
        return staffId?.let { dao.staffName(it) }
    }

    /** Opening a record is itself audited (who viewed which patient, when). */
    suspend fun recordView(id: String) {
        val (s, _) = requirePatient(id, Permission.VIEW_PATIENT_DEMOGRAPHICS)
        audit.log(s.staffId, "VIEW", "patient", id)
    }

    fun observeTimeline(id: String): Flow<List<TimelineEntry>> = flow {
        requirePatient(id, Permission.VIEW_PATIENT_DEMOGRAPHICS)
        emitAll(dao.observeTimeline(id).map { l -> l.map { TimelineEntry(it.action, Instant.ofEpochMilli(it.occurredAt), it.actorName) } })
    }

    // ---------- Allergies and conditions (clinical: receptionists excluded) ----------

    fun observeAllergies(id: String): Flow<List<Allergy>> = flow {
        requirePatient(id, Permission.VIEW_CLINICAL_NOTES)
        emitAll(dao.observeActiveAllergies(id).map { l -> l.map { it.toModel() } })
    }

    suspend fun addAllergy(patientId: String, substance: String, reaction: String?, severity: AllergySeverity) {
        requireAny(Permission.WRITE_CLINICAL_NOTES, Permission.RECORD_VITALS)
        val (s, _) = requirePatient(patientId, Permission.VIEW_CLINICAL_NOTES)
        val sub = Validators.requireName("substance", substance)
        tx.run {
            dao.insertAllergy(PatientAllergyEntity(UUID.randomUUID().toString(), patientId, sub, Validators.optionalText(reaction, 200), severity.name, true, clock.millis(), s.staffId))
            audit.log(s.staffId, "ALLERGY_ADDED", "patient", patientId)
        }
    }

    /** Allergies are never deleted; an entry made in error or no longer relevant is marked inactive. */
    suspend fun deactivateAllergy(allergyId: String) {
        requireAny(Permission.WRITE_CLINICAL_NOTES, Permission.RECORD_VITALS)
        val a = dao.getAllergy(allergyId) ?: throw ConflictException("Allergy not found")
        val (s, _) = requirePatient(a.patientId, Permission.VIEW_CLINICAL_NOTES)
        tx.run {
            dao.updateAllergy(a.copy(isActive = false))
            audit.log(s.staffId, "ALLERGY_INACTIVATED", "patient", a.patientId)
        }
    }

    fun observeConditions(id: String): Flow<List<MedicalCondition>> = flow {
        requirePatient(id, Permission.VIEW_CLINICAL_NOTES)
        emitAll(dao.observeConditions(id).map { l -> l.map { it.toModel() } })
    }

    suspend fun addCondition(patientId: String, name: String, notes: String?) {
        val (s, _) = requirePatient(patientId, Permission.WRITE_CLINICAL_NOTES)
        val n = Validators.requireName("condition", name)
        tx.run {
            dao.insertCondition(MedicalConditionEntity(UUID.randomUUID().toString(), patientId, n, ConditionStatus.ACTIVE.name, Validators.optionalText(notes), clock.millis(), s.staffId))
            audit.log(s.staffId, "CONDITION_ADDED", "patient", patientId)
        }
    }

    suspend fun setConditionStatus(conditionId: String, status: ConditionStatus) {
        val c = dao.getCondition(conditionId) ?: throw ConflictException("Condition not found")
        val (s, _) = requirePatient(c.patientId, Permission.WRITE_CLINICAL_NOTES)
        tx.run {
            dao.updateCondition(c.copy(status = status.name))
            audit.log(s.staffId, "CONDITION_${status.name}", "patient", c.patientId)
        }
    }
}

/** Non-admin doctors are limited to their own and explicitly granted patients. */
internal fun restrictedStaffId(s: Session): String? =
    if (s.role == StaffRole.DOCTOR && !s.isAdministrator) s.staffId else null

internal suspend fun PatientDao.canOpen(s: Session, p: PatientEntity): Boolean {
    if (p.clinicId != s.clinicId) return false
    val restricted = restrictedStaffId(s) ?: return true
    return p.responsibleStaffId == restricted || hasAccessGrant(p.id, restricted)
}

internal fun PatientEntity.toModel() = Patient(
    id, patientNumber, fullName, LocalDate.ofEpochDay(dateOfBirthEpochDay), Sex.valueOf(sex), phone, email, address,
    bloodGroup?.let { BloodGroup.valueOf(it) }, responsibleStaffId, notes, Instant.ofEpochMilli(registeredAt),
    gestationalAgeWeeks,
)

private fun PatientAllergyEntity.toModel() =
    Allergy(id, substance, reaction, AllergySeverity.valueOf(severity), Instant.ofEpochMilli(recordedAt))

private fun MedicalConditionEntity.toModel() =
    MedicalCondition(id, name, ConditionStatus.valueOf(status), notes, Instant.ofEpochMilli(recordedAt))
