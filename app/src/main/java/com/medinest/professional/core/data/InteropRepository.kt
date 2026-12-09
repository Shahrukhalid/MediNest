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
import com.medinest.professional.core.model.ValidationException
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
    private val pediatrics: com.medinest.professional.core.database.dao.PediatricDao?,
    private val tx: TransactionRunner?,
) {
    constructor(
        patients: PatientDao,
        clinical: ClinicalDao,
        meds: MedicationDao,
        documents: DocumentDao,
        ai: com.medinest.professional.core.database.dao.AiDao,
        clinics: com.medinest.professional.core.database.dao.ClinicDao,
        sessions: SessionManager,
        audit: AuditLogger,
        clock: Clock,
    ) : this(patients, clinical, meds, documents, ai, clinics, sessions, audit, clock, null, null)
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

    /** Visit summary to print or save as PDF before a doctor's appointment. */
    suspend fun visitPrepLines(patientId: String, adherencePercent: Double?, questions: List<String> = emptyList()): List<Pair<String, Int>> {
        val (s, p) = authorized(patientId)
        val lines = com.medinest.professional.core.model.VisitPrepDocument.lines(collect(p), adherencePercent, LocalDate.now(clock), questions)
        audit.log(s.staffId, "VISIT_SUMMARY_PRINTED", "patient", p.id)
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

    /**
     * Receives a family member shared from another phone: finds the same person here (name and date of birth) or
     * adds them, then imports their records, skipping what is already here. Returns the member's id.
     */
    suspend fun receiveMember(rawJson: String, register: suspend (com.medinest.professional.core.model.PatientDraft) -> String): Pair<String, Int> {
        val parsed = FhirR4.parseImportBundle(rawJson)
        val who = parsed.patient ?: throw ValidationException("fhir", "This file has no person in it")
        val dob = who.dob ?: throw ValidationException("fhir", "The shared file has no date of birth")
        val id = patients.findByNameAndBirth(who.fullName.trim(), dob.toEpochDay())
            ?: register(com.medinest.professional.core.model.PatientDraft(fullName = who.fullName.trim(), dateOfBirth = dob, sex = who.sex, phone = who.phone.orEmpty(), email = who.email.orEmpty()))
        val res = importFhirIntoPatient(id, rawJson)
        return id to res.totalRecords
    }

    fun previewFhirImport(rawJson: String): FhirR4.FhirImportPreview {
        sessions.requireAny(Permission.WRITE_CLINICAL_NOTES, Permission.RECORD_VITALS)
        return FhirR4.parseImportBundle(rawJson)
    }

    /** Imports clinician-reviewed FHIR R4 records into an existing accessible patient chart with explicit provenance. */
    suspend fun importFhirIntoPatient(patientId: String, rawJson: String): FhirR4.FhirImportPreview {
        val s = sessions.requireAny(Permission.WRITE_CLINICAL_NOTES, Permission.RECORD_VITALS)
        val p = patients.getById(patientId) ?: throw ConflictException("Patient not found")
        if (!patients.canOpen(s, p)) throw AccessDeniedException(Permission.WRITE_CLINICAL_NOTES)
        if (p.isArchived) throw ConflictException("Unarchive the patient before importing records")
        val parsed = FhirR4.parseImportBundle(rawJson)
        // Importing the same share again (an updated copy from another phone) adds only what is new.
        val haveAllergies = patients.allergySubstances(p.id).map { com.medinest.professional.core.model.NameMatching.normalize(it) }.toSet()
        val haveConditions = patients.conditionNames(p.id).map { com.medinest.professional.core.model.NameMatching.normalize(it) }.toSet()
        val haveVitals = clinical.vitalKeys(p.id).toSet()
        val preview = parsed.copy(
            allergies = parsed.allergies.filter { com.medinest.professional.core.model.NameMatching.normalize(it.substance) !in haveAllergies },
            conditions = parsed.conditions.filter { com.medinest.professional.core.model.NameMatching.normalize(it.name) !in haveConditions },
            vitals = parsed.vitals.filter { "${it.type}:${it.at.toEpochMilli()}" !in haveVitals },
        )
        val now = clock.millis()
        val writeBlock: suspend () -> Unit = {
            preview.allergies.forEach { a ->
                patients.insertAllergy(
                    com.medinest.professional.core.database.entity.PatientAllergyEntity(
                        java.util.UUID.randomUUID().toString(), p.id, a.substance.take(120),
                        a.reaction?.take(200),
                        runCatching { com.medinest.professional.core.model.AllergySeverity.valueOf(a.severity) }.getOrDefault(com.medinest.professional.core.model.AllergySeverity.UNKNOWN).name,
                        true, now, s.staffId,
                    ),
                )
            }
            if (s.has(Permission.WRITE_CLINICAL_NOTES)) {
                preview.conditions.forEach { c ->
                    patients.insertCondition(
                        com.medinest.professional.core.database.entity.MedicalConditionEntity(
                            java.util.UUID.randomUUID().toString(), p.id, c.name.take(120),
                            if (c.status.equals("RESOLVED", true)) "RESOLVED" else "ACTIVE",
                            "Imported via HL7 FHIR R4", now, s.staffId,
                        ),
                    )
                }
            }
            preview.vitals.forEach { v ->
                val vt = runCatching { com.medinest.professional.core.model.VitalType.valueOf(v.type) }.getOrNull() ?: return@forEach
                clinical.insertVital(
                    com.medinest.professional.core.database.entity.VitalSignEntity(
                        java.util.UUID.randomUUID().toString(), p.id, null, vt.name,
                        v.value, v.value2, vt.unit, v.at.toEpochMilli(),
                        com.medinest.professional.core.model.MeasurementSource.DEVICE.name,
                        "Imported via HL7 FHIR R4", false, now, s.staffId,
                    ),
                )
            }
            if (preview.labs.isNotEmpty() && s.has(Permission.WRITE_CLINICAL_NOTES)) {
                val repId = java.util.UUID.randomUUID().toString()
                documents.insertReport(
                    com.medinest.professional.core.database.entity.LabReportEntity(
                        repId, p.id, null, preview.labs.first().date.toEpochDay(), "FHIR R4 Import",
                        com.medinest.professional.core.model.DocumentCategory.LAB_BLOOD.name,
                        com.medinest.professional.core.model.LabReportStatus.DRAFT.name,
                        null, null, now, s.staffId,
                    ),
                )
                preview.labs.forEachIndexed { idx, l ->
                    documents.insertResult(
                        com.medinest.professional.core.database.entity.LabResultEntity(
                            java.util.UUID.randomUUID().toString(), repId, idx,
                            l.testName.take(120), com.medinest.professional.core.model.NameMatching.normalize(l.testName),
                            l.valueText.take(60), l.valueNum, l.unit.take(40),
                            l.refLow, l.refHigh, "", "", com.medinest.professional.core.model.ResultSource.MANUAL.name,
                            null, null,
                        ),
                    )
                }
            }
            preview.medications.forEach { m ->
                meds.insertPatientMedication(
                    com.medinest.professional.core.database.entity.PatientMedicationEntity(
                        java.util.UUID.randomUUID().toString(), p.id, null,
                        m.name.take(120), m.ingredient.ifBlank { m.name }.take(120),
                        null, m.dosageText.take(120).ifBlank { null }, null, null,
                        if (m.active) com.medinest.professional.core.model.MedicationStatus.ACTIVE.name else com.medinest.professional.core.model.MedicationStatus.STOPPED.name,
                        com.medinest.professional.core.model.MedicationSource.EXTERNAL.name,
                        m.startedOn?.toEpochDay(), null, null, "Imported via HL7 FHIR R4", now, s.staffId, null, null,
                    ),
                )
            }
            audit.log(s.staffId, "FHIR_IMPORTED", "patient", p.id)
        }
        if (tx != null) tx.run(writeBlock) else writeBlock()
        return preview
    }

    private suspend fun collect(p: com.medinest.professional.core.database.entity.PatientEntity): FhirExportInput {
        val encounters = clinical.observeEncountersForPatient(p.id).first()
            .filter { it.e.status == com.medinest.professional.core.model.EncounterStatus.FINALIZED.name }
            .map { com.medinest.professional.core.model.FhirEncounter(it.e.id, Instant.ofEpochMilli(it.e.encounterAt), it.e.chiefComplaint, it.doctorName) }
        val immunizations = pediatrics?.observeVaccinations(p.id)?.first().orEmpty()
            .filter { it.status == com.medinest.professional.core.model.VaccineStatus.GIVEN.name && it.givenOn != null }
            .map { com.medinest.professional.core.model.FhirImmunization(it.id, it.vaccineName, LocalDate.ofEpochDay(it.givenOn!!), it.lotNumber, it.site) }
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
            encounters = encounters,
            immunizations = immunizations,
        )
    }
}
