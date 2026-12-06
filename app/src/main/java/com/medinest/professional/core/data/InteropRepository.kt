package com.medinest.professional.core.data

import com.medinest.professional.core.database.dao.ClinicalDao
import com.medinest.professional.core.database.dao.DocumentDao
import com.medinest.professional.core.database.dao.MedicationDao
import com.medinest.professional.core.database.dao.PatientDao
import com.medinest.professional.core.model.AccessDeniedException
import com.medinest.professional.core.model.ConflictException
import com.medinest.professional.core.model.FhirAllergy
import com.medinest.professional.core.model.FhirCondition
import com.medinest.professional.core.model.FhirExportInput
import com.medinest.professional.core.model.FhirLab
import com.medinest.professional.core.model.FhirMedication
import com.medinest.professional.core.model.FhirR4
import com.medinest.professional.core.model.FhirVital
import com.medinest.professional.core.model.Permission
import com.medinest.professional.core.model.Sex
import com.medinest.professional.core.model.formatPatientNumber
import com.medinest.professional.core.security.SessionManager
import kotlinx.coroutines.flow.first
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

/**
 * HL7 FHIR R4 export of one patient's record for interoperability. The export contains identifiers by design (it is
 * meant for another clinical system), so it needs both demographic and clinical access to the patient and is audited.
 */
@Singleton
class InteropRepository @Inject constructor(
    private val patients: PatientDao,
    private val clinical: ClinicalDao,
    private val meds: MedicationDao,
    private val documents: DocumentDao,
    private val sessions: SessionManager,
    private val audit: AuditLogger,
    private val clock: Clock,
) {
    suspend fun exportFhirBundle(patientId: String): String {
        val s = sessions.require(Permission.VIEW_CLINICAL_NOTES)
        if (!s.has(Permission.VIEW_PATIENT_DEMOGRAPHICS)) throw AccessDeniedException(Permission.VIEW_PATIENT_DEMOGRAPHICS)
        val p = patients.getById(patientId) ?: throw ConflictException("Patient not found")
        if (!patients.canOpen(s, p)) throw AccessDeniedException(Permission.VIEW_CLINICAL_NOTES)

        val input = FhirExportInput(
            patientId = p.id,
            patientNumber = formatPatientNumber(p.patientNumber),
            fullName = p.fullName,
            dateOfBirth = LocalDate.ofEpochDay(p.dateOfBirthEpochDay),
            sex = runCatching { Sex.valueOf(p.sex) }.getOrDefault(Sex.UNKNOWN),
            phone = p.phone,
            email = p.email,
            allergies = patients.observeActiveAllergies(p.id).first().map { FhirAllergy(it.id, it.substance, it.reaction, it.severity, Instant.ofEpochMilli(it.recordedAt)) },
            conditions = patients.observeConditions(p.id).first().map { FhirCondition(it.id, it.name, it.status, Instant.ofEpochMilli(it.recordedAt)) },
            vitals = clinical.validVitals(p.id).map { FhirVital(it.id, it.type, it.value, it.value2, Instant.ofEpochMilli(it.measuredAt)) },
            labs = documents.verifiedResults(p.id).map { r ->
                val x = r.res
                FhirLab(x.id, x.testName, x.valueText, x.valueNum, x.unit, x.refLow, x.refHigh, LocalDate.ofEpochDay(r.reportDate))
            },
            medications = meds.allMedications(p.id).map { m ->
                FhirMedication(
                    m.id, m.medicineName, m.activeIngredient,
                    listOfNotNull(m.strength, m.dosage, m.route, m.frequency).filter { it.isNotBlank() }.joinToString(", "),
                    m.status == "ACTIVE", m.startedOn?.let { LocalDate.ofEpochDay(it) },
                )
            },
        )
        val json = FhirR4.bundle(input, Instant.now(clock)).toString(2)
        audit.log(s.staffId, "FHIR_EXPORTED", "patient", p.id)
        return json
    }
}
