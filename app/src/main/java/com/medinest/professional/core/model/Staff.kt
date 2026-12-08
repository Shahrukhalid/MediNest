package com.medinest.professional.core.model

enum class StaffRole { ADMINISTRATOR, DOCTOR, NURSE, MEDICAL_ASSISTANT, RECEPTIONIST }

enum class Permission {
    MANAGE_CLINIC, MANAGE_STAFF, VIEW_AUDIT_LOG, MANAGE_BACKUP, CONFIGURE_AI,
    VIEW_PATIENT_DEMOGRAPHICS, EDIT_PATIENT_DEMOGRAPHICS,
    VIEW_CLINICAL_NOTES, WRITE_CLINICAL_NOTES, FINALIZE_ENCOUNTER, PRESCRIBE, RECORD_VITALS,
    VIEW_DOCUMENTS, UPLOAD_DOCUMENTS, MANAGE_APPOINTMENTS, USE_AI,
}

/**
 * Role-based permission policy (spec Part 6). An account has one clinical role and may additionally
 * hold administrator rights, which covers the common case of an independent doctor who also runs the clinic.
 * Receptionists never receive clinical-note permissions.
 * Per-patient authorization for doctors (assigned patients only) is layered on top in Phase 3.
 */
object RolePolicy {
    private val ADMIN = setOf(
        Permission.MANAGE_CLINIC, Permission.MANAGE_STAFF, Permission.VIEW_AUDIT_LOG,
        Permission.MANAGE_BACKUP, Permission.CONFIGURE_AI,
    )

    private val BY_ROLE: Map<StaffRole, Set<Permission>> = mapOf(
        StaffRole.ADMINISTRATOR to ADMIN + setOf(
            Permission.VIEW_PATIENT_DEMOGRAPHICS, Permission.EDIT_PATIENT_DEMOGRAPHICS, Permission.MANAGE_APPOINTMENTS,
        ),
        StaffRole.DOCTOR to setOf(
            Permission.VIEW_PATIENT_DEMOGRAPHICS, Permission.EDIT_PATIENT_DEMOGRAPHICS,
            Permission.VIEW_CLINICAL_NOTES, Permission.WRITE_CLINICAL_NOTES, Permission.FINALIZE_ENCOUNTER,
            Permission.PRESCRIBE, Permission.RECORD_VITALS, Permission.VIEW_DOCUMENTS, Permission.UPLOAD_DOCUMENTS,
            Permission.MANAGE_APPOINTMENTS, Permission.USE_AI,
        ),
        StaffRole.NURSE to setOf(
            Permission.VIEW_PATIENT_DEMOGRAPHICS, Permission.VIEW_CLINICAL_NOTES, Permission.RECORD_VITALS,
            Permission.VIEW_DOCUMENTS, Permission.UPLOAD_DOCUMENTS, Permission.MANAGE_APPOINTMENTS,
        ),
        StaffRole.MEDICAL_ASSISTANT to setOf(
            Permission.VIEW_PATIENT_DEMOGRAPHICS, Permission.RECORD_VITALS, Permission.UPLOAD_DOCUMENTS,
            Permission.MANAGE_APPOINTMENTS,
        ),
        StaffRole.RECEPTIONIST to setOf(
            Permission.VIEW_PATIENT_DEMOGRAPHICS, Permission.EDIT_PATIENT_DEMOGRAPHICS, Permission.MANAGE_APPOINTMENTS,
        ),
    )

    fun permissionsFor(role: StaffRole, isAdministrator: Boolean): Set<Permission> =
        BY_ROLE.getValue(role) + if (isAdministrator) ADMIN else emptySet()
}

data class Session(
    val staffId: String,
    val clinicId: String,
    val displayName: String,
    val username: String,
    val role: StaffRole,
    val isAdministrator: Boolean,
) {
    val permissions: Set<Permission> = RolePolicy.permissionsFor(role, isAdministrator)
    fun has(p: Permission) = p in permissions
}

data class StaffMember(
    val id: String,
    val fullName: String,
    val username: String,
    val role: StaffRole,
    val isAdministrator: Boolean,
    val isActive: Boolean,
)

data class NewStaff(
    val fullName: String,
    val username: String,
    val password: String,
    val role: StaffRole,
    val isAdministrator: Boolean,
)

data class Clinic(
    val id: String,
    val name: String,
    val address: String?,
    val phone: String?,
    val email: String?,
    val workingHours: String?,
    val timezone: String,
    val practitionerInfo: String?,
)

class AccessDeniedException(val permission: Permission) : SecurityException("Missing permission: $permission")
class ValidationException(val field: String, message: String) : IllegalArgumentException(message)
class ConflictException(message: String) : IllegalStateException(message)

/** How this installation is used: a clinic with staff, a doctor working alone, or a person keeping their family's health records. */
enum class WorkspaceMode { CLINIC, INDIVIDUAL, FAMILY }
