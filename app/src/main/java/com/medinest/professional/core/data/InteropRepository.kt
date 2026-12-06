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
    private val ai: com.medinest.professional.core.database.dao.AiDao,
    private val clinics: com.medinest.professional.core.database.dao.ClinicDao,
    private val sessions: SessionManager,
    private val audit: AuditLogger,
    private val clock: Clock,
) {
    private suspend fun authorized(patientId: String): Pair<com.medinest.professional.core.model.Session, com.medinest.professional.core.database.entity.PatientEntity> {
        val s = sessions.require(Permission.VIEW_CLINICAL_NOTES)
        if (!s.has(Permission.VIEW_PATIENT_DEMOGRAPHICS)) throw AccessDeniedException(Permission.VIEW_PATIENT_DEMOGRAPHICS)
        val p = patients.getById(patientId) ?: throw ConflictException("Patient not found")
        if (!patients.canOpen(s, p)) throw AccessDeniedException(Permission.VIEW_CLINICAL_NOTES)
        return s to p
    }

    suspend fun exportFhirBundle(patientId: String): String {
        val (s, p) = authorized(patientId)
        val json = FhirR4.bundle(collect(p), Instant.now(clock)).toString(2)
        audit.log(s.staffId, "FHIR_EXPORTED", "patient", p.id)
        return json
    }

    /** Lines for the patient history PDF (Part 23); printed through the system dialog, so nothing is written by the app. */
    suspend fun patientHistoryLines(patientId: String): List<Pair<String, Int>> {
        val (s, p) = authorized(patientId)
        val consultations = clinical.observeEncountersForPatient(p.id).first()
            .filter { it.e.status == com.medinest.professional.core.model.EncounterStatus.FINALIZED.name }
            .map { row ->
                val e = row.e
                val dx = clinical.observeDiagnoses(e.id).first().filterNot { it.enteredInError }.map { "${it.description} (${it.certainty.lowercase()})" }
                com.medinest.professional.core.model.HistoryConsultation(Instant.ofEpochMilli(e.encounterAt), row.doctorName, e.chiefComplaint, e.assessment, e.treatmentPlan, dx)
            }
        val approved = ai.observeAnalyses(p.id).first().filter { it.a.status == com.medinest.professional.core.model.AnalysisStatus.APPROVED.name }
            .map { com.medinest.professional.core.model.HistorySummary(Instant.ofEpochMilli(it.a.createdAt), it.byName, it.a.content) }
        val lines = com.medinest.professional.core.model.PatientHistoryDocument.lines(collect(p), consultations, approved, Instant.now(clock), clinics.getById(p.clinicId)?.name)
        audit.log(s.staffId, "HISTORY_PRINTED", "patient", p.id)
        return lines
    }

    /** Clinic-wide patient list as CSV, for administrators with backup/export rights. */
    suspend fun patientsCsv(): String {
        val s = sessions.require(Permission.MANAGE_BACKUP)
        val sb = StringBuilder(com.medinest.professional.core.model.Csv.row(listOf("patient_id", "full_name", "date_of_birth", "sex", "phone", "email", "address", "blood_group", "registered_at", "archived")))
        patients.allForClinic(s.clinicId).forEach { p ->
            sb.append(com.medinest.professional.core.model.Csv.row(listOf(
                formatPatientNumber(p.patientNumber), p.fullName, LocalDate.ofEpochDay(p.dateOfBirthEpochDay).toString(), p.sex, p.phone, p.email, p.address,
                p.bloodGroup, Instant.ofEpochMilli(p.registeredAt).toString(), if (p.isArchived) "yes" else "no",
            )))
        }
        audit.log(s.staffId, "PATIENTS_CSV_EXPORTED", "clinic", s.clinicId)
        return sb.toString()
    }

    private suspend fun collect(p: com.medinest.professional.core.database.entity.PatientEntity): FhirExportInput {
        return FhirExportInput(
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
    }
}
