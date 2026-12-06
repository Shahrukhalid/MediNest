package com.medinest.professional.core.data

import com.medinest.professional.core.database.dao.ClinicDao
import com.medinest.professional.core.database.dao.PatientDao
import com.medinest.professional.core.database.dao.StaffDao
import com.medinest.professional.core.database.entity.PatientEntity
import com.medinest.professional.core.database.entity.StaffPatientAccessEntity
import com.medinest.professional.core.files.DocumentStore
import com.medinest.professional.core.model.AccessDeniedException
import com.medinest.professional.core.model.ConflictException
import com.medinest.professional.core.model.Permission
import com.medinest.professional.core.model.Session
import com.medinest.professional.core.model.StaffRole
import com.medinest.professional.core.model.ValidationException
import com.medinest.professional.core.model.formatPatientNumber
import com.medinest.professional.core.security.SessionManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

data class ArchivedPatient(val id: String, val displayId: String, val fullName: String)
data class StaffRef(val id: String, val fullName: String)

/** Images are stored encrypted in DocumentStore; the row keeps "path|sha256" so every read is verified. */
internal object MediaRef {
    fun encode(path: String, sha: String) = "$path|$sha"
    fun decode(ref: String?): Pair<String, String>? = ref?.split('|')?.takeIf { it.size == 2 }?.let { it[0] to it[1] }
}

/** Patient photos, clinic logo, archiving and per-patient access grants (Phase 13). All changes are audited. */
@Singleton
class PatientManagementRepository @Inject constructor(
    private val patients: PatientDao,
    private val clinics: ClinicDao,
    private val staff: StaffDao,
    private val store: DocumentStore,
    private val sessions: SessionManager,
    private val audit: AuditLogger,
    private val tx: TransactionRunner,
    private val clock: Clock,
) {
    private suspend fun patient(s: Session, id: String): PatientEntity {
        val p = patients.getById(id)?.takeIf { it.clinicId == s.clinicId } ?: throw ConflictException("Patient not found")
        if (!patients.canOpen(s, p)) throw AccessDeniedException(Permission.VIEW_PATIENT_DEMOGRAPHICS)
        return p
    }

    private fun checkImage(bytes: ByteArray) {
        if (bytes.isEmpty() || bytes.size > MAX_IMAGE) throw ValidationException("image", "Choose an image under ${MAX_IMAGE / 1024} KB")
    }

    // ----- Photo -----
    suspend fun setPhoto(patientId: String, jpeg: ByteArray?) = withContext(Dispatchers.IO) {
        val s = sessions.require(Permission.EDIT_PATIENT_DEMOGRAPHICS)
        val p = patient(s, patientId)
        val ref = jpeg?.let { checkImage(it); store.save(ByteArrayInputStream(it)).let { f -> MediaRef.encode(f.path, f.sha256) } }
        tx.run {
            patients.update(p.copy(photoRef = ref, updatedAt = clock.millis(), updatedBy = s.staffId))
            audit.log(s.staffId, if (ref == null) "PHOTO_REMOVED" else "PHOTO_UPDATED", "patient", p.id)
        }
        MediaRef.decode(p.photoRef)?.let { store.rawFile(it.first).delete() } // photos are not clinical originals
    }

    suspend fun photo(patientId: String): ByteArray? = withContext(Dispatchers.IO) {
        val s = sessions.require(Permission.VIEW_PATIENT_DEMOGRAPHICS)
        MediaRef.decode(patient(s, patientId).photoRef)?.let { (path, sha) -> runCatching { store.read(path, sha) }.getOrNull() }
    }

    // ----- Clinic logo -----
    suspend fun setClinicLogo(png: ByteArray?) = withContext(Dispatchers.IO) {
        val s = sessions.require(Permission.MANAGE_CLINIC)
        val c = clinics.getById(s.clinicId) ?: throw ConflictException("Clinic not found")
        val ref = png?.let { checkImage(it); store.save(ByteArrayInputStream(it)).let { f -> MediaRef.encode(f.path, f.sha256) } }
        tx.run {
            clinics.update(c.copy(logoPath = ref, updatedAt = clock.millis(), updatedBy = s.staffId))
            audit.log(s.staffId, "CLINIC_LOGO_UPDATED", "clinic", c.id)
        }
        MediaRef.decode(c.logoPath)?.let { store.rawFile(it.first).delete() }
    }

    suspend fun clinicLogo(): ByteArray? = withContext(Dispatchers.IO) {
        val s = sessions.current() ?: return@withContext null
        MediaRef.decode(clinics.getById(s.clinicId)?.logoPath)?.let { (path, sha) -> runCatching { store.read(path, sha) }.getOrNull() }
    }

    // ----- Archive (records are kept; archived patients leave the directory) -----
    suspend fun setArchived(patientId: String, archived: Boolean) {
        val s = sessions.require(Permission.MANAGE_CLINIC)
        val p = patients.getById(patientId)?.takeIf { it.clinicId == s.clinicId } ?: throw ConflictException("Patient not found")
        tx.run {
            patients.update(p.copy(isArchived = archived, updatedAt = clock.millis(), updatedBy = s.staffId))
            audit.log(s.staffId, if (archived) "PATIENT_ARCHIVED" else "PATIENT_UNARCHIVED", "patient", p.id)
        }
    }

    fun observeArchived(): Flow<List<ArchivedPatient>> = flow {
        val s = sessions.require(Permission.MANAGE_CLINIC)
        emitAll(patients.observeArchived(s.clinicId).map { l -> l.map { ArchivedPatient(it.id, formatPatientNumber(it.patientNumber), it.fullName) } })
    }

    // ----- Access grants for doctors other than the responsible practitioner -----
    private suspend fun requireGrantRights(patientId: String): Pair<Session, PatientEntity> {
        val s = sessions.current() ?: throw AccessDeniedException(Permission.MANAGE_STAFF)
        val p = patients.getById(patientId)?.takeIf { it.clinicId == s.clinicId } ?: throw ConflictException("Patient not found")
        if (!s.has(Permission.MANAGE_STAFF) && p.responsibleStaffId != s.staffId) throw AccessDeniedException(Permission.MANAGE_STAFF)
        return s to p
    }

    suspend fun canManageAccess(patientId: String): Boolean = runCatching { requireGrantRights(patientId) }.isSuccess

    fun observeGrants(patientId: String): Flow<List<StaffRef>> = flow {
        requireGrantRights(patientId)
        emitAll(patients.observeGrantedStaff(patientId).map { l -> l.map { StaffRef(it.id, it.fullName) } })
    }

    fun observeDoctors(): Flow<List<StaffRef>> = flow {
        val s = sessions.current() ?: throw AccessDeniedException(Permission.MANAGE_STAFF)
        emitAll(patients.observeActiveDoctors(s.clinicId).map { l -> l.map { StaffRef(it.id, it.fullName) } })
    }

    suspend fun grant(patientId: String, staffId: String) {
        val (s, p) = requireGrantRights(patientId)
        val target = staff.findById(staffId)?.takeIf { it.clinicId == s.clinicId && it.isActive } ?: throw ValidationException("staff", "Choose an active staff member")
        if (target.role != StaffRole.DOCTOR.name) throw ValidationException("staff", "Access grants are for doctors")
        tx.run {
            patients.grantAccess(StaffPatientAccessEntity(p.id, target.id, clock.millis(), s.staffId))
            audit.log(s.staffId, "ACCESS_GRANTED", "patient", p.id)
        }
    }

    suspend fun revoke(patientId: String, staffId: String) {
        val (s, p) = requireGrantRights(patientId)
        tx.run {
            patients.revokeAccess(p.id, staffId)
            audit.log(s.staffId, "ACCESS_REVOKED", "patient", p.id)
        }
    }

    companion object { const val MAX_IMAGE = 2 * 1024 * 1024 }
}
