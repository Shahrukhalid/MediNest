package com.medinest.professional.feature.patients

import android.content.Context
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.medinest.professional.R
import com.medinest.professional.core.data.BillingRepository
import com.medinest.professional.core.designsystem.component.ClinicalStatus
import com.medinest.professional.core.designsystem.component.DateField
import com.medinest.professional.core.designsystem.component.ErrorState
import com.medinest.professional.core.designsystem.component.FilterChip
import com.medinest.professional.core.designsystem.component.FormError
import com.medinest.professional.core.designsystem.component.FormField
import com.medinest.professional.core.designsystem.component.GlassAlertDialog
import com.medinest.professional.core.designsystem.component.NeuCard
import com.medinest.professional.core.designsystem.component.SectionHeading
import com.medinest.professional.core.designsystem.component.SkeletonBlock
import com.medinest.professional.core.designsystem.component.StatusChip
import com.medinest.professional.core.designsystem.component.toFormError
import com.medinest.professional.core.designsystem.theme.MediNestTheme
import com.medinest.professional.core.model.InsuranceCoverage
import com.medinest.professional.core.model.InsuranceInput
import com.medinest.professional.core.model.Invoice
import com.medinest.professional.core.model.InvoiceInput
import com.medinest.professional.core.model.InvoiceLineInput
import com.medinest.professional.core.model.InvoiceStatus
import com.medinest.professional.core.model.Money
import com.medinest.professional.core.model.PaymentMethod
import com.medinest.professional.core.model.Permission
import com.medinest.professional.core.print.TextDocumentPrinter
import com.medinest.professional.core.security.SessionManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject

@HiltViewModel
class BillingViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val repo: BillingRepository,
    sessions: SessionManager,
    prefs: com.medinest.professional.core.data.preferences.UserPreferencesRepository,
) : ViewModel() {
    /** Invoice currency defaults to the country chosen at setup (e.g. PK → PKR), else the device locale's. */
    val defaultCurrency: StateFlow<String> = prefs.country
        .map { cc -> cc?.let { runCatching { java.util.Currency.getInstance(java.util.Locale("", it)).currencyCode }.getOrNull() } ?: Money.defaultCurrency() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, Money.defaultCurrency())
    val patientId: String = checkNotNull(savedState.get<String>("patientId"))
    private val s = sessions.current()
    val canEditInsurance = s?.has(Permission.EDIT_PATIENT_DEMOGRAPHICS) == true
    val canBill = s?.has(Permission.MANAGE_APPOINTMENTS) == true || s?.has(Permission.WRITE_CLINICAL_NOTES) == true
    val canVoid = s?.has(Permission.MANAGE_CLINIC) == true

    private fun <T> Flow<T>.load(): StateFlow<LoadState<T>> =
        map<T, LoadState<T>> { LoadState.Ready(it) }
            .catch { emit(LoadState.Error("Could not load billing.")) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LoadState.Loading)

    val insurance: StateFlow<LoadState<List<InsuranceCoverage>>> = repo.observeInsurance(patientId).load()
    val invoices: StateFlow<LoadState<List<Invoice>>> = repo.observeInvoices(patientId).load()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()
    fun dismissError() { _error.value = null }

    private suspend fun attempt(block: suspend () -> Unit): FormError? = try {
        _error.value = null; block(); null
    } catch (e: CancellationException) { throw e } catch (e: Exception) { e.toFormError().also { _error.value = it.message } }

    suspend fun addInsurance(input: InsuranceInput) = attempt { repo.addInsurance(patientId, input) }
    fun deactivateInsurance(id: String) = viewModelScope.launch { attempt { repo.deactivateInsurance(id) } }
    suspend fun createInvoice(input: InvoiceInput) = attempt { repo.createInvoice(patientId, input) }
    suspend fun recordPayment(id: String, amount: String, method: PaymentMethod, ref: String) = attempt { repo.recordPayment(id, amount, method, ref) }
    suspend fun voidInvoice(id: String, reason: String) = attempt { repo.voidInvoice(id, reason) }
}

private fun FormError?.forField(name: String): String? = this?.takeIf { it.field == name }?.message
private val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy").withZone(ZoneId.systemDefault())

object InvoicePrinter {
    /** Pure (text, style) lines for an invoice; style 0 body, 1 heading, 2 title. */
    fun buildLines(patientName: String, patientDisplayId: String, inv: Invoice, coverage: InsuranceCoverage?): List<Pair<String, Int>> = buildList {
        val m = { v: Long -> Money.format(v, inv.currency) }
        add("Invoice ${inv.displayNumber}" to 2)
        add("$patientName · $patientDisplayId" to 1)
        add("Issued ${DAY.format(inv.issuedAt)} · Status: ${inv.status.label}" to 0)
        coverage?.let { add("Insurance: ${it.payerName}${it.planName?.let { p -> " ($p)" } ?: ""} · Member ${it.memberId}" to 0) }
        add("Items" to 1)
        inv.lines.forEach { add("${it.description} — ${it.quantity} × ${m(it.unitPriceMinor)} = ${m(it.amountMinor)}" to 0) }
        add("Subtotal: ${m(inv.subtotalMinor)}" to 0)
        if (inv.discountMinor > 0) add("Discount: −${m(inv.discountMinor)}" to 0)
        add("Total: ${m(inv.totalMinor)}" to 1)
        if (inv.payments.isNotEmpty()) {
            add("Payments" to 1)
            inv.payments.forEach { add("${DAY.format(it.receivedAt)} · ${it.method.label} · ${m(it.amountMinor)}${it.reference?.let { r -> " · $r" } ?: ""}" to 0) }
        }
        add("Balance due: ${m(inv.balanceMinor)}" to 1)
        inv.voidReason?.let { add("VOID — $it" to 1) }
        inv.notes?.let { add(it to 0) }
        add("Generated by MediNest Professional." to 0)
    }

    fun print(context: Context, patientName: String, patientDisplayId: String, inv: Invoice, coverage: InsuranceCoverage?) =
        TextDocumentPrinter.print(context, "MediNest ${inv.displayNumber}", buildLines(patientName, patientDisplayId, inv, coverage))
}

/** Overview-tab block: insurance coverage and invoices with payments. */
@Composable
fun BillingSection(patientName: String, patientDisplayId: String, vm: BillingViewModel = hiltViewModel()) {
    val insurance by vm.insurance.collectAsStateWithLifecycle()
    val invoices by vm.invoices.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val sp = MediNestTheme.spacing
    var addInsurance by remember { mutableStateOf(false) }
    var newInvoice by remember { mutableStateOf(false) }
    var payFor by remember { mutableStateOf<Invoice?>(null) }
    var voidFor by remember { mutableStateOf<Invoice?>(null) }
    val coverages = (insurance as? LoadState.Ready)?.value.orEmpty()

    Column(verticalArrangement = Arrangement.spacedBy(sp.sm)) {
        error?.let { ErrorState(it); TextButton(onClick = vm::dismissError) { Text(stringResource(R.string.dismiss)) } }
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionHeading(stringResource(R.string.billing_insurance_title), Modifier.weight(1f))
            if (vm.canEditInsurance) TextButton(onClick = { addInsurance = true }) { Text(stringResource(R.string.add)) }
        }
        when (val st = insurance) {
            LoadState.Loading -> SkeletonBlock()
            is LoadState.Error -> ErrorState(st.message)
            is LoadState.Ready -> if (st.value.isEmpty()) Text(stringResource(R.string.billing_no_insurance), style = MediNestTheme.typography.bodySmall) else st.value.forEach { c ->
                NeuCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(c.payerName + (c.planName?.let { " · $it" } ?: ""), style = MediNestTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        if (c.isPrimary) StatusChip(stringResource(R.string.billing_primary), ClinicalStatus.Info)
                    }
                    Text("${stringResource(R.string.billing_member_id)}: ${c.memberId}" + (c.groupNumber?.let { " · ${stringResource(R.string.billing_group)} $it" } ?: ""), style = MediNestTheme.typography.bodySmall)
                    val valid = c.isValidOn(LocalDate.now())
                    StatusChip(
                        if (valid) stringResource(R.string.billing_valid) else stringResource(R.string.billing_expired),
                        if (valid) ClinicalStatus.Healthy else ClinicalStatus.FollowUp,
                    )
                    if (vm.canEditInsurance) TextButton(onClick = { vm.deactivateInsurance(c.id) }) { Text(stringResource(R.string.billing_remove_coverage)) }
                }
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionHeading(stringResource(R.string.billing_invoices_title), Modifier.weight(1f))
            if (vm.canBill) TextButton(onClick = { newInvoice = true }) { Text(stringResource(R.string.billing_new_invoice)) }
        }
        when (val st = invoices) {
            LoadState.Loading -> SkeletonBlock()
            is LoadState.Error -> ErrorState(st.message)
            is LoadState.Ready -> if (st.value.isEmpty()) Text(stringResource(R.string.billing_no_invoices), style = MediNestTheme.typography.bodySmall) else st.value.forEach { inv ->
                NeuCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${inv.displayNumber} · ${Money.format(inv.totalMinor, inv.currency)}", style = MediNestTheme.typography.titleSmall)
                            Text(DAY.format(inv.issuedAt) + " · " + inv.lines.joinToString { it.description }, style = MediNestTheme.typography.bodySmall, maxLines = 1)
                        }
                        StatusChip(
                            inv.status.label,
                            when (inv.status) { InvoiceStatus.PAID -> ClinicalStatus.Healthy; InvoiceStatus.VOID -> ClinicalStatus.Info; InvoiceStatus.PARTIAL -> ClinicalStatus.FollowUp; InvoiceStatus.ISSUED -> ClinicalStatus.Critical },
                        )
                    }
                    if (inv.balanceMinor > 0) Text("${stringResource(R.string.billing_balance)}: ${Money.format(inv.balanceMinor, inv.currency)}", style = MediNestTheme.typography.bodySmall)
                    Row {
                        if (vm.canBill && inv.balanceMinor > 0) TextButton(onClick = { payFor = inv }) { Text(stringResource(R.string.billing_record_payment)) }
                        TextButton(onClick = { InvoicePrinter.print(context, patientName, patientDisplayId, inv, coverages.firstOrNull { it.id == inv.insuranceId }) }) { Text(stringResource(R.string.billing_print)) }
                        if (vm.canVoid && inv.status != InvoiceStatus.VOID) TextButton(onClick = { voidFor = inv }) { Text(stringResource(R.string.billing_void)) }
                    }
                }
            }
        }
    }

    if (addInsurance) InsuranceDialog(vm) { addInsurance = false }
    if (newInvoice) InvoiceDialog(vm, coverages) { newInvoice = false }
    payFor?.let { inv -> PaymentDialog(vm, inv) { payFor = null } }
    voidFor?.let { inv -> VoidDialog(vm, inv) { voidFor = null } }
}

@Composable
private fun InsuranceDialog(vm: BillingViewModel, onDismiss: () -> Unit) {
    var payer by remember { mutableStateOf("") }
    var plan by remember { mutableStateOf("") }
    var member by remember { mutableStateOf("") }
    var group by remember { mutableStateOf("") }
    var holder by remember { mutableStateOf("") }
    var relation by remember { mutableStateOf("") }
    var from by remember { mutableStateOf("") }
    var to by remember { mutableStateOf("") }
    var primary by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf<FormError?>(null) }
    val scope = rememberCoroutineScope()
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.billing_insurance_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FormField(stringResource(R.string.billing_payer), payer, { payer = it }, error = err.forField("payerName"))
                FormField(stringResource(R.string.billing_plan), plan, { plan = it })
                FormField(stringResource(R.string.billing_member_id), member, { member = it }, error = err.forField("memberId"))
                FormField(stringResource(R.string.billing_group), group, { group = it })
                FormField(stringResource(R.string.billing_holder), holder, { holder = it })
                FormField(stringResource(R.string.billing_holder_relation), relation, { relation = it })
                DateField(stringResource(R.string.billing_valid_from), from, { from = it })
                DateField(stringResource(R.string.billing_valid_to), to, { to = it }, error = err.forField("validTo"))
                Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(primary, { primary = it }); Text(stringResource(R.string.billing_primary)) }
                err?.takeIf { it.field == null || it.field == "text" }?.let { ErrorState(it.message) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                scope.launch {
                    val f = from.takeIf { it.isNotBlank() }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                    val t = to.takeIf { it.isNotBlank() }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                    err = vm.addInsurance(InsuranceInput(payer, plan, member, group, holder, relation, f, t, primary))
                    if (err == null) onDismiss()
                }
            }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun InvoiceDialog(vm: BillingViewModel, coverages: List<InsuranceCoverage>, onDismiss: () -> Unit) {
    val lines = remember { mutableStateListOf(InvoiceLineInput()) }
    var discount by remember { mutableStateOf("") }
    var currency by remember { mutableStateOf(vm.defaultCurrency.value) }
    var insuranceId by remember { mutableStateOf<String?>(coverages.firstOrNull { it.isPrimary }?.id) }
    var notes by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<FormError?>(null) }
    val scope = rememberCoroutineScope()
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.billing_new_invoice)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FormField(stringResource(R.string.billing_currency), currency, { currency = it.uppercase().take(3) }, error = err.forField("currency"))
                lines.forEachIndexed { i, l ->
                    Text(stringResource(R.string.billing_item_n, i + 1), style = MediNestTheme.typography.labelLarge)
                    FormField(stringResource(R.string.billing_item_description), l.description, { v -> lines[i] = l.copy(description = v) })
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FormField(stringResource(R.string.billing_qty), l.quantity, { v -> lines[i] = l.copy(quantity = v) }, Modifier.weight(1f), keyboardType = KeyboardType.Number)
                        FormField(stringResource(R.string.billing_unit_price), l.unitPrice, { v -> lines[i] = l.copy(unitPrice = v) }, Modifier.weight(2f), keyboardType = KeyboardType.Decimal)
                    }
                }
                Row {
                    if (lines.size < 30) TextButton(onClick = { lines.add(InvoiceLineInput()) }) { Text(stringResource(R.string.billing_add_item)) }
                    if (lines.size > 1) TextButton(onClick = { lines.removeAt(lines.lastIndex) }) { Text(stringResource(R.string.remove)) }
                }
                err.forField("lines")?.let { ErrorState(it) }
                FormField(stringResource(R.string.billing_discount), discount, { discount = it }, error = err.forField("discount"), keyboardType = KeyboardType.Decimal)
                if (coverages.isNotEmpty()) {
                    Text(stringResource(R.string.billing_bill_to_insurance), style = MediNestTheme.typography.bodySmall)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        FilterChip(insuranceId == null, { insuranceId = null }, { Text(stringResource(R.string.billing_self_pay)) })
                        coverages.forEach { c -> FilterChip(insuranceId == c.id, { insuranceId = c.id }, { Text(c.payerName) }) }
                    }
                }
                FormField(stringResource(R.string.profile_notes), notes, { notes = it }, singleLine = false)
                err?.takeIf { it.field == null || it.field == "text" || it.field == "insuranceId" }?.let { ErrorState(it.message) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                scope.launch {
                    err = vm.createInvoice(InvoiceInput(lines.toList(), discount, currency, insuranceId, null, notes))
                    if (err == null) onDismiss()
                }
            }) { Text(stringResource(R.string.billing_issue)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun PaymentDialog(vm: BillingViewModel, inv: Invoice, onDismiss: () -> Unit) {
    var amount by remember { mutableStateOf("") }
    var method by remember { mutableStateOf(PaymentMethod.CASH) }
    var ref by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<FormError?>(null) }
    val scope = rememberCoroutineScope()
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${stringResource(R.string.billing_record_payment)} · ${inv.displayNumber}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${stringResource(R.string.billing_balance)}: ${Money.format(inv.balanceMinor, inv.currency)}", style = MediNestTheme.typography.bodyMedium)
                FormField(stringResource(R.string.billing_amount), amount, { amount = it }, error = err.forField("amount"), keyboardType = KeyboardType.Decimal)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    PaymentMethod.entries.forEach { m -> FilterChip(method == m, { method = m }, { Text(m.label) }) }
                }
                FormField(stringResource(R.string.billing_reference), ref, { ref = it })
                err?.takeIf { it.field != "amount" }?.let { ErrorState(it.message) }
            }
        },
        confirmButton = { TextButton(onClick = { scope.launch { err = vm.recordPayment(inv.id, amount, method, ref); if (err == null) onDismiss() } }) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun VoidDialog(vm: BillingViewModel, inv: Invoice, onDismiss: () -> Unit) {
    var reason by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<FormError?>(null) }
    val scope = rememberCoroutineScope()
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${stringResource(R.string.billing_void)} · ${inv.displayNumber}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.billing_void_explain), style = MediNestTheme.typography.bodySmall)
                FormField(stringResource(R.string.billing_void_reason), reason, { reason = it }, error = err?.message, singleLine = false)
            }
        },
        confirmButton = { TextButton(onClick = { scope.launch { err = vm.voidInvoice(inv.id, reason); if (err == null) onDismiss() } }) { Text(stringResource(R.string.billing_void)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
