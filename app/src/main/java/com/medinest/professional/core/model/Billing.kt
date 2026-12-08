package com.medinest.professional.core.model

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate
import java.util.Currency
import java.util.Locale

enum class InvoiceStatus(val label: String) { ISSUED("Unpaid"), PARTIAL("Partly paid"), PAID("Paid"), VOID("Void") }
enum class PaymentMethod(val label: String) { CASH("Cash"), CARD("Card"), BANK_TRANSFER("Bank transfer"), MOBILE_WALLET("Mobile wallet"), INSURANCE("Insurance"), OTHER("Other") }

data class InsuranceCoverage(
    val id: String,
    val payerName: String,
    val planName: String?,
    val memberId: String,
    val groupNumber: String?,
    val holderName: String?,
    val holderRelation: String?,
    val validFrom: LocalDate?,
    val validTo: LocalDate?,
    val isPrimary: Boolean,
) {
    fun isValidOn(day: LocalDate) = (validFrom == null || !day.isBefore(validFrom)) && (validTo == null || !day.isAfter(validTo))
}

data class InvoiceLine(val description: String, val quantity: Int, val unitPriceMinor: Long, val amountMinor: Long)
data class InvoicePayment(val amountMinor: Long, val method: PaymentMethod, val reference: String?, val receivedAt: Instant)

data class Invoice(
    val id: String,
    val number: Long,
    val patientId: String,
    val encounterId: String?,
    val insuranceId: String?,
    val issuedAt: Instant,
    val status: InvoiceStatus,
    val currency: String,
    val subtotalMinor: Long,
    val discountMinor: Long,
    val totalMinor: Long,
    val paidMinor: Long,
    val notes: String?,
    val voidReason: String?,
    val lines: List<InvoiceLine>,
    val payments: List<InvoicePayment>,
) {
    val balanceMinor: Long get() = if (status == InvoiceStatus.VOID) 0 else totalMinor - paidMinor
    val displayNumber: String get() = formatInvoiceNumber(number)
}

fun formatInvoiceNumber(n: Long) = "INV-" + n.toString().padStart(6, '0')

data class InsuranceInput(
    val payerName: String = "",
    val planName: String = "",
    val memberId: String = "",
    val groupNumber: String = "",
    val holderName: String = "",
    val holderRelation: String = "",
    val validFrom: LocalDate? = null,
    val validTo: LocalDate? = null,
    val isPrimary: Boolean = true,
)

data class InvoiceLineInput(val description: String = "", val quantity: String = "1", val unitPrice: String = "")

data class InvoiceInput(
    val lines: List<InvoiceLineInput> = listOf(InvoiceLineInput()),
    val discount: String = "",
    val currency: String = Money.defaultCurrency(),
    val insuranceId: String? = null,
    val encounterId: String? = null,
    val notes: String = "",
)

/** Money is kept in the currency's minor unit (paisa, cents) as a Long. Parsing never rounds silently. */
object Money {
    fun defaultCurrency(): String = runCatching { Currency.getInstance(Locale.getDefault()).currencyCode }.getOrDefault("PKR")

    /** Android's Currency.getInstance accepts some unassigned codes, so check against the available set. */
    fun isKnownCurrency(code: String): Boolean =
        code.length == 3 && runCatching { Currency.getAvailableCurrencies().any { it.currencyCode == code } }.getOrDefault(false)

    private fun digits(currency: String) = runCatching { Currency.getInstance(currency).defaultFractionDigits }.getOrDefault(2).coerceAtLeast(0)

    /** "1,250.50" → 125050 for a 2-digit currency. Throws [ValidationException] on bad input or too many decimals. */
    fun parse(raw: String, currency: String, field: String): Long {
        val cleaned = raw.trim().replace(",", "").replace(" ", "")
        val value = cleaned.toBigDecimalOrNull() ?: throw ValidationException(field, "Enter an amount")
        if (value.signum() < 0) throw ValidationException(field, "Amount can't be negative")
        val d = digits(currency)
        if (value.scale() > d) throw ValidationException(field, "Use at most $d decimal places")
        val minor = value.movePointRight(d).setScale(0, RoundingMode.UNNECESSARY)
        if (minor > BigDecimal.valueOf(MAX_MINOR)) throw ValidationException(field, "Amount is too large")
        return minor.toLong()
    }

    fun format(minor: Long, currency: String): String {
        val d = digits(currency)
        return currency + " " + BigDecimal.valueOf(minor).movePointLeft(d).setScale(d).toPlainString()
    }

    private const val MAX_MINOR = 100_000_000_000L
}
