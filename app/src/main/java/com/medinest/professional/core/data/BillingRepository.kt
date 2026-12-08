package com.medinest.professional.core.data

import com.medinest.professional.core.database.dao.BillingDao
import com.medinest.professional.core.database.dao.ClinicalDao
import com.medinest.professional.core.database.dao.PatientDao
import com.medinest.professional.core.database.entity.InvoiceEntity
import com.medinest.professional.core.database.entity.InvoiceItemEntity
import com.medinest.professional.core.database.entity.InvoicePaymentEntity
import com.medinest.professional.core.database.entity.PatientEntity
import com.medinest.professional.core.database.entity.PatientInsuranceEntity
import com.medinest.professional.core.model.AccessDeniedException
import com.medinest.professional.core.model.ConflictException
import com.medinest.professional.core.model.InsuranceCoverage
import com.medinest.professional.core.model.InsuranceInput
import com.medinest.professional.core.model.Invoice
import com.medinest.professional.core.model.InvoiceInput
import com.medinest.professional.core.model.InvoiceLine
import com.medinest.professional.core.model.InvoicePayment
import com.medinest.professional.core.model.InvoiceStatus
import com.medinest.professional.core.model.Money
import com.medinest.professional.core.model.PaymentMethod
import com.medinest.professional.core.model.Permission
import com.medinest.professional.core.model.Session
import com.medinest.professional.core.model.ValidationException
import com.medinest.professional.core.model.Validators
import com.medinest.professional.core.security.SessionManager
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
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
 * Insurance coverage, invoices and payments (DB v24). Front desk and doctors bill; only administrators void.
 * Amounts are minor-unit Longs; totals are recomputed here, never trusted from the UI. Every write is audited.
 */
@Singleton
class BillingRepository @Inject constructor(
    private val dao: BillingDao,
    private val patients: PatientDao,
    private val clinical: ClinicalDao,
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

    // ---------- Insurance ----------

    fun observeInsurance(patientId: String): Flow<List<InsuranceCoverage>> = flow {
        requirePatient(patientId, Permission.VIEW_PATIENT_DEMOGRAPHICS)
        emitAll(dao.observeInsurance(patientId).map { list -> list.map { it.toModel() } })
    }

    suspend fun addInsurance(patientId: String, input: InsuranceInput): String {
        val (s, p) = requirePatient(patientId, Permission.EDIT_PATIENT_DEMOGRAPHICS)
        checkActive(p)
        val payer = input.payerName.trim().ifEmpty { throw ValidationException("payerName", "Required") }
        val member = input.memberId.trim().ifEmpty { throw ValidationException("memberId", "Required") }
        if (payer.length > 120) throw ValidationException("payerName", "Must be 120 characters or fewer")
        if (member.length > 60) throw ValidationException("memberId", "Must be 60 characters or fewer")
        if (input.validFrom != null && input.validTo != null && input.validTo.isBefore(input.validFrom)) {
            throw ValidationException("validTo", "End date is before the start date")
        }
        val id = UUID.randomUUID().toString()
        tx.run {
            if (input.isPrimary) dao.clearPrimaryInsurance(patientId)
            dao.insertInsurance(
                PatientInsuranceEntity(
                    id, patientId, payer, Validators.optionalText(input.planName, 120), member,
                    Validators.optionalText(input.groupNumber, 60), Validators.optionalText(input.holderName, 120),
                    Validators.optionalText(input.holderRelation, 40), input.validFrom?.toEpochDay(), input.validTo?.toEpochDay(),
                    input.isPrimary, true, clock.millis(), s.staffId,
                ),
            )
            audit.log(s.staffId, "INSURANCE_ADDED", "patient", patientId)
        }
        return id
    }

    suspend fun deactivateInsurance(insuranceId: String) {
        val e = dao.getInsurance(insuranceId) ?: throw ConflictException("Coverage not found")
        val (s, p) = requirePatient(e.patientId, Permission.EDIT_PATIENT_DEMOGRAPHICS)
        checkActive(p)
        if (!e.active) return
        tx.run {
            dao.updateInsurance(e.copy(active = false, isPrimary = false))
            audit.log(s.staffId, "INSURANCE_DEACTIVATED", "patient", e.patientId)
        }
    }

    // ---------- Invoices ----------

    fun observeInvoices(patientId: String): Flow<List<Invoice>> = flow {
        requirePatient(patientId, Permission.VIEW_PATIENT_DEMOGRAPHICS)
        emitAll(
            combine(dao.observeInvoices(patientId), dao.observeItemsForPatient(patientId), dao.observePaymentsForPatient(patientId)) { inv, items, pays ->
                val byInvoice = items.groupBy { it.invoiceId }
                val payByInvoice = pays.groupBy { it.invoiceId }
                inv.map { it.toModel(byInvoice[it.id].orEmpty(), payByInvoice[it.id].orEmpty()) }
            },
        )
    }

    suspend fun createInvoice(patientId: String, input: InvoiceInput): String {
        val (s, p) = requirePatient(patientId, Permission.MANAGE_APPOINTMENTS, Permission.WRITE_CLINICAL_NOTES)
        checkActive(p)
        val currency = input.currency.trim().uppercase()
        if (!Money.isKnownCurrency(currency)) throw ValidationException("currency", "Unknown currency code")
        val lines = input.lines.filterNot { it.description.isBlank() && it.unitPrice.isBlank() }
        if (lines.isEmpty()) throw ValidationException("lines", "Add at least one item")
        if (lines.size > MAX_LINES) throw ValidationException("lines", "At most $MAX_LINES items per invoice")
        val parsed = lines.mapIndexed { i, l ->
            val desc = l.description.trim().ifEmpty { throw ValidationException("lines", "Item ${i + 1}: description is required") }
            if (desc.length > 150) throw ValidationException("lines", "Item ${i + 1}: description is too long")
            val qty = l.quantity.trim().toIntOrNull()?.takeIf { it in 1..999 } ?: throw ValidationException("lines", "Item ${i + 1}: quantity must be 1–999")
            val price = Money.parse(l.unitPrice, currency, "lines")
            Triple(desc, qty, price)
        }
        val subtotal = parsed.sumOf { Math.multiplyExact(it.second.toLong(), it.third) }
        val discount = input.discount.takeIf { it.isNotBlank() }?.let { Money.parse(it, currency, "discount") } ?: 0L
        if (discount > subtotal) throw ValidationException("discount", "Discount is larger than the subtotal")
        input.insuranceId?.let { iid ->
            val ins = dao.getInsurance(iid)
            if (ins == null || ins.patientId != patientId || !ins.active) throw ValidationException("insuranceId", "Coverage does not belong to this patient")
        }
        input.encounterId?.let { eid ->
            val enc = clinical.getEncounter(eid)
            if (enc == null || enc.patientId != patientId) throw ValidationException("encounterId", "Consultation does not belong to this patient")
        }
        val now = clock.millis()
        val id = UUID.randomUUID().toString()
        tx.run {
            val number = dao.maxInvoiceNumber(s.clinicId) + 1
            dao.insertInvoice(
                InvoiceEntity(
                    id, s.clinicId, patientId, number, input.encounterId, input.insuranceId, now, InvoiceStatus.ISSUED.name, currency,
                    subtotal, discount, subtotal - discount, 0, Validators.optionalText(input.notes, 300), null, now, s.staffId,
                ),
            )
            dao.insertItems(
                parsed.mapIndexed { i, (d, q, price) -> InvoiceItemEntity(UUID.randomUUID().toString(), id, d, q, price, q * price, i) },
            )
            audit.log(s.staffId, "INVOICE_ISSUED", "patient", patientId)
        }
        return id
    }

    suspend fun recordPayment(invoiceId: String, amount: String, method: PaymentMethod, reference: String) {
        val first = dao.getInvoice(invoiceId) ?: throw ConflictException("Invoice not found")
        val (s, _) = requirePatient(first.patientId, Permission.MANAGE_APPOINTMENTS, Permission.WRITE_CLINICAL_NOTES)
        val minor = Money.parse(amount, first.currency, "amount")
        if (minor <= 0) throw ValidationException("amount", "Enter an amount above zero")
        val now = clock.millis()
        // Read, check and write in one transaction: two quick taps (or two staff) can't both pass the balance check
        // against the same old total and overpay or lose a payment.
        tx.run {
            val inv = dao.getInvoice(invoiceId) ?: throw ConflictException("Invoice not found")
            if (inv.status == InvoiceStatus.VOID.name) throw ConflictException("A void invoice can't take payments")
            val balance = inv.totalMinor - inv.paidMinor
            if (minor > balance) throw ValidationException("amount", "More than the balance of ${Money.format(balance, inv.currency)}")
            dao.insertPayment(InvoicePaymentEntity(UUID.randomUUID().toString(), invoiceId, minor, method.name, Validators.optionalText(reference, 80), now, s.staffId))
            val paid = inv.paidMinor + minor
            dao.updateInvoice(inv.copy(paidMinor = paid, status = (if (paid >= inv.totalMinor) InvoiceStatus.PAID else InvoiceStatus.PARTIAL).name))
            audit.log(s.staffId, "INVOICE_PAYMENT_RECORDED", "patient", inv.patientId)
        }
    }

    /** Administrators only. The invoice and its payments are kept for the audit trail. */
    suspend fun voidInvoice(invoiceId: String, reason: String) {
        val inv = dao.getInvoice(invoiceId) ?: throw ConflictException("Invoice not found")
        val (s, _) = requirePatient(inv.patientId, Permission.MANAGE_CLINIC)
        if (inv.status == InvoiceStatus.VOID.name) return
        val why = reason.trim().ifEmpty { throw ValidationException("reason", "A reason is required") }
        tx.run {
            dao.updateInvoice(inv.copy(status = InvoiceStatus.VOID.name, voidReason = why.take(300)))
            audit.log(s.staffId, "INVOICE_VOIDED", "patient", inv.patientId)
        }
    }

    private fun PatientInsuranceEntity.toModel() = InsuranceCoverage(
        id, payerName, planName, memberId, groupNumber, holderName, holderRelation,
        validFromEpochDay?.let(LocalDate::ofEpochDay), validToEpochDay?.let(LocalDate::ofEpochDay), isPrimary,
    )

    private fun InvoiceEntity.toModel(items: List<InvoiceItemEntity>, pays: List<InvoicePaymentEntity>) = Invoice(
        id = id, number = invoiceNumber, patientId = patientId, encounterId = encounterId, insuranceId = insuranceId,
        issuedAt = Instant.ofEpochMilli(issuedAt),
        status = runCatching { InvoiceStatus.valueOf(status) }.getOrDefault(InvoiceStatus.ISSUED),
        currency = currency, subtotalMinor = subtotalMinor, discountMinor = discountMinor, totalMinor = totalMinor, paidMinor = paidMinor,
        notes = notes, voidReason = voidReason,
        lines = items.map { InvoiceLine(it.description, it.quantity, it.unitPriceMinor, it.amountMinor) },
        payments = pays.map {
            InvoicePayment(it.amountMinor, runCatching { PaymentMethod.valueOf(it.method) }.getOrDefault(PaymentMethod.OTHER), it.reference, Instant.ofEpochMilli(it.receivedAt))
        },
    )

    private companion object { const val MAX_LINES = 30 }
}
