package com.medinest.professional.core.data

import android.content.Context
import androidx.work.WorkManager
import com.medinest.professional.core.database.dao.ActivityDao
import com.medinest.professional.core.database.dao.ClinicDao
import com.medinest.professional.core.database.dao.MedicationDao
import com.medinest.professional.core.database.dao.PatientDao
import com.medinest.professional.core.database.dao.PatientQueries
import dagger.hilt.android.qualifiers.ApplicationContext
import com.medinest.professional.core.database.entity.MedicationEntity
import com.medinest.professional.core.database.entity.PatientEntity
import com.medinest.professional.core.database.entity.PatientMedicationEntity
import com.medinest.professional.core.database.entity.PrescriptionEntity
import com.medinest.professional.core.database.entity.PrescriptionItemEntity
import com.medinest.professional.core.database.entity.PrescriptionRow
import com.medinest.professional.core.model.AccessDeniedException
import com.medinest.professional.core.model.CatalogMedicine
import com.medinest.professional.core.model.Clinic
import com.medinest.professional.core.model.ConflictException
import com.medinest.professional.core.model.MedicationSafety
import com.medinest.professional.core.model.MedicationSource
import com.medinest.professional.core.model.MedicationStatus
import com.medinest.professional.core.model.NameMatching
import com.medinest.professional.core.model.Patient
import com.medinest.professional.core.model.PatientMedication
import com.medinest.professional.core.model.Permission
import com.medinest.professional.core.model.Prescription
import com.medinest.professional.core.model.PrescriptionItem
import com.medinest.professional.core.model.PrescriptionItemInput
import com.medinest.professional.core.model.PrescriptionStatus
import com.medinest.professional.core.model.SafetyWarning
import com.medinest.professional.core.model.Session
import com.medinest.professional.core.model.ValidationException
import com.medinest.professional.core.model.Validators
import com.medinest.professional.core.model.WarningKind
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

/** Everything needed to print a prescription, read in one permission-checked call. */
data class PrescriptionPrintData(
    val clinic: Clinic?,
    val patient: Patient,
    val prescription: Prescription,
    val items: List<PrescriptionItem>,
    val latestWeightKg: Double?,
)

/**
 * Prescriptions are written only by prescribers (doctors) and only for patients they may access.
 * AI never creates, edits or issues prescriptions. Issued prescriptions are immutable.
 */
@Singleton
class PrescriptionRepository @Inject constructor(
    private val dao: MedicationDao,
    private val patients: PatientDao,
    private val clinics: ClinicDao,
    private val sessions: SessionManager,
    private val audit: AuditLogger,
    private val tx: TransactionRunner,
    private val clock: Clock,
    private val activityDao: ActivityDao?,
    @ApplicationContext private val appContext: Context?,
) {
    constructor(
        dao: MedicationDao,
        patients: PatientDao,
        clinics: ClinicDao,
        sessions: SessionManager,
        audit: AuditLogger,
        tx: TransactionRunner,
        clock: Clock,
    ) : this(dao, patients, clinics, sessions, audit, tx, clock, null, null)

    private suspend fun deactivateReminders(medicationIds: List<String>) {
        if (activityDao == null || medicationIds.isEmpty()) return
        val reminderIds = medicationIds.flatMap { activityDao.activeReminderIdsForMedication(it) }
        medicationIds.forEach { activityDao.deactivateRemindersForMedication(it) }
        appContext?.let { ctx ->
            val wm = WorkManager.getInstance(ctx)
            reminderIds.forEach { wm.cancelUniqueWork("med-reminder-$it") }
        }
    }
    private fun today(): LocalDate = clock.instant().atZone(ZoneId.systemDefault()).toLocalDate()

    private fun requireAny(vararg p: Permission): Session {
        val s = sessions.current() ?: throw AccessDeniedException(p.first())
        if (p.none { s.has(it) }) throw AccessDeniedException(p.first())
        return s
    }

    private suspend fun requirePatient(patientId: String, vararg p: Permission): Pair<Session, PatientEntity> {
        val s = requireAny(*p)
        val pt = patients.getById(patientId) ?: throw ConflictException("Patient not found")
        if (!patients.canOpen(s, pt)) throw AccessDeniedException(p.first())
        return s to pt
    }

    private suspend fun requirePrescription(id: String, vararg p: Permission): Triple<Session, PatientEntity, PrescriptionEntity> {
        val rx = dao.getPrescription(id) ?: throw ConflictException("Prescription not found")
        val (s, pt) = requirePatient(rx.patientId, *p)
        return Triple(s, pt, rx)
    }

    private suspend fun requireOwnDraft(id: String): Triple<Session, PatientEntity, PrescriptionEntity> {
        val t = requirePrescription(id, Permission.PRESCRIBE)
        if (t.third.status != PrescriptionStatus.DRAFT.name) throw ConflictException("Issued prescriptions cannot be changed; cancel and write a new one")
        if (t.third.prescriberStaffId != t.first.staffId) throw ConflictException("Only the prescriber can edit this draft")
        return t
    }

    // ---------- Catalog ----------

    fun observeCatalog(): Flow<List<CatalogMedicine>> {
        val s = requireAny(Permission.PRESCRIBE, Permission.MANAGE_CLINIC)
        return dao.observeCatalog(s.clinicId).map { l -> l.filter { it.isActive }.map { it.toModel() } }
    }

    suspend fun searchCatalog(query: String): List<CatalogMedicine> {
        val s = requireAny(Permission.PRESCRIBE, Permission.MANAGE_CLINIC)
        val q = NameMatching.normalize(query)
        if (q.length < 2) return emptyList()
        return dao.searchCatalog(s.clinicId, "%" + PatientQueries.escapeLike(q) + "%").map { it.toModel() }
    }

    suspend fun addCatalogMedicine(name: String, ingredient: String, strength: String?, form: String?, route: String?): CatalogMedicine {
        val s = requireAny(Permission.PRESCRIBE, Permission.MANAGE_CLINIC)
        val n = Validators.requireName("medicineName", name)
        val i = Validators.requireName("activeIngredient", ingredient)
        val e = MedicationEntity(
            UUID.randomUUID().toString(), s.clinicId, n, NameMatching.normalize(n), i, NameMatching.normalize(i),
            Validators.optionalText(strength, 60), Validators.optionalText(form, 60), Validators.optionalText(route, 30), true, clock.millis(), s.staffId,
        )
        tx.run {
            dao.insertCatalog(e)
            audit.log(s.staffId, "CATALOG_ADDED", "medication", e.id)
        }
        return e.toModel()
    }

    suspend fun deactivateCatalogMedicine(id: String) {
        val s = requireAny(Permission.PRESCRIBE, Permission.MANAGE_CLINIC)
        val m = dao.getCatalog(id)?.takeIf { it.clinicId == s.clinicId } ?: throw ConflictException("Medicine not found")
        tx.run {
            dao.updateCatalog(m.copy(isActive = false))
            audit.log(s.staffId, "CATALOG_DEACTIVATED", "medication", id)
        }
    }

    // ---------- Prescriptions ----------

    fun observePrescriptions(patientId: String): Flow<List<Prescription>> = flow {
        requirePatient(patientId, Permission.VIEW_CLINICAL_NOTES)
        emitAll(dao.observePrescriptions(patientId).map { l -> l.map { it.toModel() } })
    }

    fun observePrescription(id: String): Flow<Prescription?> = flow {
        requirePrescription(id, Permission.VIEW_CLINICAL_NOTES)
        emitAll(dao.observePrescription(id).map { it?.toModel() })
    }

    fun observeItems(id: String): Flow<List<PrescriptionItem>> = flow {
        requirePrescription(id, Permission.VIEW_CLINICAL_NOTES)
        emitAll(dao.observeItems(id).map { l -> l.map { it.toModel() } })
    }

    suspend fun createDraft(patientId: String, encounterId: String?): String {
        val (s, pt) = requirePatient(patientId, Permission.PRESCRIBE)
        val now = clock.millis()
        val id = UUID.randomUUID().toString()
        tx.run {
            dao.insertPrescription(PrescriptionEntity(id, pt.clinicId, pt.id, encounterId, s.staffId, PrescriptionStatus.DRAFT.name, null, null, null, null, null, now, now))
            audit.log(s.staffId, "PRESCRIPTION_STARTED", "patient", pt.id)
        }
        return id
    }

    private fun clean(i: PrescriptionItemInput): PrescriptionItemInput {
        fun req(field: String, v: String, max: Int = 120) = v.trim().also {
            if (it.isEmpty()) throw ValidationException(field, "Required")
            if (it.length > max) throw ValidationException(field, "Too long")
        }
        return i.copy(
            medicineName = req("medicineName", i.medicineName), activeIngredient = req("activeIngredient", i.activeIngredient),
            strength = i.strength.trim().take(60), dosage = req("dosage", i.dosage), route = req("route", i.route, 30),
            frequency = req("frequency", i.frequency), duration = req("duration", i.duration), quantity = req("quantity", i.quantity),
            instructions = i.instructions.trim().take(500),
        )
    }

    /**
     * "Can I take this?": looks the name up in the medicine list for its active ingredient, then checks it against
     * this person's recorded allergies and current medicines. [pregnant] adds the advice to ask first.
     */
    suspend fun canITake(patientId: String, name: String, pregnant: Boolean): com.medinest.professional.core.model.CanITake.Result {
        val (s, _) = requirePatient(patientId, Permission.VIEW_CLINICAL_NOTES)
        val q = name.trim()
        if (q.length < 3) throw ValidationException("name", "Type at least 3 letters")
        val norm = com.medinest.professional.core.model.NameMatching.normalize(q)
        val hit = dao.searchCatalog(s.clinicId, "%" + norm.replace("%", "\\%").replace("_", "\\_") + "%").firstOrNull()
        val current = dao.activeMedications(patientId).map { com.medinest.professional.core.model.CanITake.Current(it.medicineName, it.activeIngredient) }
        return com.medinest.professional.core.model.CanITake.check(q, hit?.activeIngredient ?: q, dao.activeAllergySubstances(patientId), current, pregnant)
    }

    private suspend fun warningsFor(patientId: String, input: PrescriptionItemInput): List<SafetyWarning> =
        MedicationSafety.check(input, dao.activeAllergySubstances(patientId), dao.activeMedications(patientId).map { it.activeIngredient })

    /** Adds a medicine and returns the safety warnings found; warnings must be acknowledged before issuing. */
    suspend fun addItem(prescriptionId: String, input: PrescriptionItemInput): List<SafetyWarning> {
        val (s, pt, rx) = requireOwnDraft(prescriptionId)
        val c = clean(input)
        val warnings = warningsFor(pt.id, c)
        tx.run {
            dao.insertItem(
                PrescriptionItemEntity(
                    UUID.randomUUID().toString(), rx.id, c.medicationId, dao.maxPosition(rx.id) + 1, c.medicineName, c.activeIngredient,
                    c.strength.ifEmpty { null }, c.dosage, c.route, c.frequency, c.duration, c.quantity, c.instructions.ifEmpty { null },
                    WarningCodec.encode(warnings), null,
                ),
            )
            audit.log(s.staffId, "PRESCRIPTION_ITEM_ADDED", "patient", pt.id)
        }
        return warnings
    }

    suspend fun removeItem(itemId: String) {
        val item = dao.getItem(itemId) ?: throw ConflictException("Item not found")
        val (s, pt, _) = requireOwnDraft(item.prescriptionId)
        tx.run {
            dao.deleteDraftItem(itemId)
            audit.log(s.staffId, "PRESCRIPTION_ITEM_REMOVED", "patient", pt.id)
        }
    }

    suspend fun acknowledgeWarnings(itemId: String, reason: String) {
        val item = dao.getItem(itemId) ?: throw ConflictException("Item not found")
        val (s, pt, _) = requireOwnDraft(item.prescriptionId)
        val why = Validators.requireName("overrideReason", reason)
        tx.run {
            dao.updateItem(item.copy(overrideReason = why))
            audit.log(s.staffId, "PRESCRIPTION_WARNING_OVERRIDDEN", "patient", pt.id)
        }
    }

    suspend fun setPharmacyNotes(prescriptionId: String, notes: String) {
        val (s, _, rx) = requireOwnDraft(prescriptionId)
        dao.updatePrescription(rx.copy(pharmacyNotes = Validators.optionalText(notes), updatedAt = clock.millis()))
        audit.log(s.staffId, "PRESCRIPTION_NOTES_UPDATED", "patient", rx.patientId)
    }

    /**
     * Issues the prescription. Safety warnings are recomputed now (allergies may have changed since items were added);
     * every item with a warning must carry an override reason. Issued medicines join the patient's active list.
     */
    suspend fun issue(prescriptionId: String) {
        val (s, pt, rx) = requireOwnDraft(prescriptionId)
        val items = dao.items(rx.id)
        if (items.isEmpty()) throw ValidationException("items", "Add at least one medicine")
        val now = clock.millis()
        // Persist refreshed warnings first so the prescriber sees any new ones even if issuing is refused.
        val refreshed = items.map { it to warningsFor(pt.id, it.toInput()) }
        tx.run { refreshed.forEach { (item, w) -> dao.updateItem(item.copy(warnings = WarningCodec.encode(w))) } }
        val unacknowledged = refreshed.filter { (item, w) -> w.isNotEmpty() && item.overrideReason.isNullOrBlank() }
        if (unacknowledged.isNotEmpty()) {
            throw ValidationException("warnings", "Review the safety warnings for: ${unacknowledged.joinToString { it.first.medicineName }}")
        }
        tx.run {
            dao.updatePrescription(rx.copy(status = PrescriptionStatus.ISSUED.name, issuedAt = now, updatedAt = now))
            items.forEach { i ->
                dao.insertPatientMedication(
                    PatientMedicationEntity(
                        UUID.randomUUID().toString(), pt.id, i.id, i.medicineName, i.activeIngredient, i.strength, i.dosage, i.route, i.frequency,
                        MedicationStatus.ACTIVE.name, MedicationSource.PRESCRIBED_HERE.name, today().toEpochDay(), null, null, null, now, s.staffId, null, null,
                    ),
                )
            }
            audit.log(s.staffId, "PRESCRIPTION_ISSUED", "patient", pt.id)
        }
    }

    /** Cancels a draft or an issued prescription. Issued ones need a reason and their medicines are stopped. */
    suspend fun cancel(prescriptionId: String, reason: String) {
        val (s, pt, rx) = requirePrescription(prescriptionId, Permission.PRESCRIBE)
        if (rx.status == PrescriptionStatus.CANCELLED.name) throw ConflictException("Already cancelled")
        if (rx.status == PrescriptionStatus.DRAFT.name && rx.prescriberStaffId != s.staffId) throw ConflictException("Only the prescriber can discard this draft")
        val why = if (rx.status == PrescriptionStatus.ISSUED.name) Validators.requireName("reason", reason) else reason.trim().ifEmpty { "Draft discarded" }
        val now = clock.millis()
        tx.run {
            dao.updatePrescription(rx.copy(status = PrescriptionStatus.CANCELLED.name, cancelReason = why, cancelledAt = now, cancelledBy = s.staffId, updatedAt = now))
            val itemIds = dao.items(rx.id).map { it.id }.toSet()
            val stoppedIds = mutableListOf<String>()
            dao.activeMedications(pt.id).filter { it.prescriptionItemId in itemIds }.forEach {
                dao.updatePatientMedication(it.copy(status = MedicationStatus.STOPPED.name, stoppedOn = today().toEpochDay(), stopReason = "Prescription cancelled: $why"))
                stoppedIds += it.id
            }
            deactivateReminders(stoppedIds)
            audit.log(s.staffId, "PRESCRIPTION_CANCELLED", "patient", pt.id)
        }
    }

    suspend fun printData(prescriptionId: String): PrescriptionPrintData {
        val (s, pt, _) = requirePrescription(prescriptionId, Permission.VIEW_CLINICAL_NOTES)
        val rx = dao.observePrescription(prescriptionId).first()?.toModel() ?: throw ConflictException("Prescription not found")
        if (rx.status != PrescriptionStatus.ISSUED) throw ConflictException("Only issued prescriptions can be printed")
        audit.log(s.staffId, "PRESCRIPTION_PRINTED", "patient", pt.id)
        return PrescriptionPrintData(
            clinics.getById(pt.clinicId)?.toModel(), pt.toModel(), rx, dao.items(prescriptionId).map { it.toModel() }, dao.latestWeightKg(pt.id),
        )
    }

    // ---------- Patient medication list ----------

    fun observePatientMedications(patientId: String): Flow<List<PatientMedication>> = flow {
        requirePatient(patientId, Permission.VIEW_CLINICAL_NOTES, Permission.RECORD_VITALS)
        emitAll(dao.observePatientMedications(patientId).map { l -> l.map { it.toModel() } })
    }

    /** Records a medicine prescribed elsewhere or reported by the patient (nurses and doctors). */
    suspend fun addExternalMedication(patientId: String, input: PrescriptionItemInput, source: MedicationSource, notes: String?) {
        if (source == MedicationSource.PRESCRIBED_HERE) throw ValidationException("source", "Use a prescription for medicines prescribed here")
        val (s, pt) = requirePatient(patientId, Permission.WRITE_CLINICAL_NOTES, Permission.RECORD_VITALS)
        val name = Validators.requireName("medicineName", input.medicineName)
        val ingredient = input.activeIngredient.trim().ifEmpty { name }
        val now = clock.millis()
        tx.run {
            dao.insertPatientMedication(
                PatientMedicationEntity(
                    UUID.randomUUID().toString(), pt.id, null, name, ingredient, input.strength.trim().ifEmpty { null },
                    input.dosage.trim().ifEmpty { null }, input.route.trim().ifEmpty { null }, input.frequency.trim().ifEmpty { null },
                    MedicationStatus.ACTIVE.name, source.name, null, null, null, Validators.optionalText(notes), now, s.staffId, null, null,
                ),
            )
            audit.log(s.staffId, "MEDICATION_RECORDED", "patient", pt.id)
        }
    }

    suspend fun stopMedication(medicationId: String, reason: String, completed: Boolean = false) {
        val m = dao.getPatientMedication(medicationId) ?: throw ConflictException("Medication not found")
        val (s, _) = requirePatient(m.patientId, Permission.PRESCRIBE)
        if (m.status != MedicationStatus.ACTIVE.name) throw ConflictException("Medication is not active")
        val why = Validators.requireName("reason", reason)
        tx.run {
            dao.updatePatientMedication(
                m.copy(status = (if (completed) MedicationStatus.COMPLETED else MedicationStatus.STOPPED).name, stoppedOn = today().toEpochDay(), stopReason = why),
            )
            deactivateReminders(listOf(m.id))
            audit.log(s.staffId, if (completed) "MEDICATION_COMPLETED" else "MEDICATION_STOPPED", "patient", m.patientId)
        }
    }

    suspend fun configureRefillAlert(medicationId: String, remainingDoses: Int?, threshold: Int?, enabled: Boolean) {
        val m = dao.getPatientMedication(medicationId) ?: throw ConflictException("Medication not found")
        val (s, _) = requirePatient(m.patientId, Permission.PRESCRIBE, Permission.RECORD_VITALS)
        if (remainingDoses != null && remainingDoses !in 0..10_000) throw ValidationException("remainingDoses", "Enter 0–10000 doses")
        if (threshold != null && threshold !in 0..1_000) throw ValidationException("refillThreshold", "Enter 0–1000 doses")
        if (enabled && (remainingDoses == null || threshold == null)) {
            throw ValidationException("remainingDoses", "Enter remaining doses and alert threshold")
        }
        tx.run {
            dao.updatePatientMedication(
                m.copy(
                    remainingDoses = remainingDoses,
                    refillThreshold = threshold,
                    refillAlertEnabled = enabled,
                ),
            )
            audit.log(s.staffId, "MEDICATION_REFILL_CONFIGURED", "patient", m.patientId)
        }
    }

    suspend fun logRefill(medicationId: String, addedDoses: Int, threshold: Int? = null) {
        val m = dao.getPatientMedication(medicationId) ?: throw ConflictException("Medication not found")
        val (s, _) = requirePatient(m.patientId, Permission.PRESCRIBE, Permission.RECORD_VITALS)
        if (addedDoses !in 1..10_000) throw ValidationException("addedDoses", "Enter 1–10000 doses")
        val now = clock.millis()
        val nextRemaining = (m.remainingDoses ?: 0) + addedDoses
        tx.run {
            dao.updatePatientMedication(
                m.copy(
                    remainingDoses = nextRemaining,
                    refillThreshold = threshold ?: m.refillThreshold ?: 5,
                    refillAlertEnabled = true,
                    lastRefilledAt = now,
                ),
            )
            audit.log(s.staffId, "MEDICATION_REFILLED", "patient", m.patientId)
        }
    }

    /**
     * Medication reconciliation: the clinician reviews every active medicine, stops those listed in [stop]
     * (id → reason) and marks the remaining ones as reviewed now.
     */
    suspend fun reconcile(patientId: String, stop: Map<String, String>) {
        val (s, pt) = requirePatient(patientId, Permission.PRESCRIBE)
        val active = dao.activeMedications(pt.id).associateBy { it.id }
        if (!active.keys.containsAll(stop.keys)) throw ConflictException("The medication list changed; reload and try again")
        val now = clock.millis()
        tx.run {
            stop.forEach { (id, reason) ->
                val why = Validators.requireName("reason", reason)
                dao.updatePatientMedication(active.getValue(id).copy(status = MedicationStatus.STOPPED.name, stoppedOn = today().toEpochDay(), stopReason = why))
            }
            deactivateReminders(stop.keys.toList())
            dao.markReviewed(pt.id, now, s.staffId)
            audit.log(s.staffId, "MEDICATIONS_RECONCILED", "patient", pt.id)
        }
    }
}

/** Stores warnings as tab-separated lines so they travel with the item without a JSON dependency. */
internal object WarningCodec {
    private fun clean(s: String) = s.replace('\t', ' ').replace('\n', ' ')
    fun encode(w: List<SafetyWarning>): String? =
        w.takeIf { it.isNotEmpty() }?.joinToString("\n") { "${it.kind.name}\t${clean(it.trigger)}\t${clean(it.detail)}" }
    fun decode(s: String?): List<SafetyWarning> = s.orEmpty().lines().mapNotNull { line ->
        val p = line.split('\t')
        if (p.size != 3) null else runCatching { SafetyWarning(WarningKind.valueOf(p[0]), p[1], p[2]) }.getOrNull()
    }
}

private fun MedicationEntity.toModel() = CatalogMedicine(id, name, activeIngredient, strength, form, defaultRoute)

private fun PrescriptionItemEntity.toInput() = PrescriptionItemInput(
    medicationId, medicineName, activeIngredient, strength.orEmpty(), dosage, route, frequency, duration, quantity, instructions.orEmpty(),
)

private fun PrescriptionItemEntity.toModel() = PrescriptionItem(id, toInput(), WarningCodec.decode(warnings), overrideReason)

private fun PrescriptionRow.toModel() = Prescription(
    p.id, p.patientId, p.encounterId, p.prescriberStaffId, prescriberName, PrescriptionStatus.valueOf(p.status),
    Instant.ofEpochMilli(p.createdAt), p.issuedAt?.let { Instant.ofEpochMilli(it) }, p.pharmacyNotes, p.cancelReason, itemCount,
)

private fun PatientMedicationEntity.toModel() = PatientMedication(
    id, medicineName, activeIngredient, strength, dosage, route, frequency, MedicationStatus.valueOf(status), MedicationSource.valueOf(source),
    startedOn?.let { LocalDate.ofEpochDay(it) }, stoppedOn?.let { LocalDate.ofEpochDay(it) }, stopReason, lastReviewedAt?.let { Instant.ofEpochMilli(it) },
    remainingDoses, refillThreshold, refillAlertEnabled, lastRefilledAt?.let { Instant.ofEpochMilli(it) },
)
