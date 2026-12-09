package com.medinest.professional.feature.patients

import androidx.compose.ui.graphics.asAndroidBitmap
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.map
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.clickable
import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.medinest.professional.R
import com.medinest.professional.core.data.PatientProfileRepository
import com.medinest.professional.core.data.PatientRepository
import com.medinest.professional.core.data.PrescriptionRepository
import com.medinest.professional.core.designsystem.component.GlassPanel
import com.medinest.professional.core.designsystem.component.MediNestButton
import com.medinest.professional.core.designsystem.component.ButtonKind
import com.medinest.professional.core.designsystem.component.SkeletonBlock
import com.medinest.professional.core.designsystem.component.heroSurface
import com.medinest.professional.core.designsystem.theme.MediNestTheme
import com.medinest.professional.core.model.AdvanceDirective
import com.medinest.professional.core.model.Allergy
import com.medinest.professional.core.model.AllergySeverity
import com.medinest.professional.core.model.ConditionStatus
import com.medinest.professional.core.model.EmergencyContact
import com.medinest.professional.core.model.EmergencyInfo
import com.medinest.professional.core.model.MedicalCondition
import com.medinest.professional.core.model.Patient
import com.medinest.professional.core.model.PatientAge
import com.medinest.professional.core.model.PatientTag
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import javax.inject.Inject

/** Everything a first responder needs, gathered from the record. National ID and passport are left out on purpose. */
data class EmergencyCardData(
    val patient: Patient,
    val info: EmergencyInfo?,
    val allergies: List<Allergy>,
    val conditions: List<MedicalCondition>,
    val medicines: List<String>,
    val alertTags: List<PatientTag>,
    val contact: EmergencyContact?,
)

/** Plain-text emergency summary: shared as text; a shorter version ([qr]) is encoded in the card's QR code. */
object EmergencyCardText {
    /**
     * Lock-screen QR: what a responder needs and nothing that identifies the person beyond their first name
     * (no surname, no date of birth). Same priorities and size cap as [qr].
     */
    fun lockScreenQr(d: EmergencyCardData): String {
        val lines = buildList {
            add("EMERGENCY ID: ${d.patient.fullName.substringBefore(' ')}")
            d.patient.bloodGroup?.let { add("Blood: ${it.label}") }
            d.info?.criticalAlert?.takeIf { it.isNotBlank() }?.let { add("ALERT: $it") }
            d.alertTags.forEach { add("ALERT: ${it.label}") }
            d.allergies.filter { it.severity == AllergySeverity.SEVERE }.forEach { add("SEVERE ALLERGY: ${it.substance}") }
            d.contact?.let { c -> add("Contact: ${c.name}" + (c.phone?.let { " $it" } ?: "")) }
        }
        val out = StringBuilder()
        for (l in lines) {
            val next = if (out.isEmpty()) l else "\n$l"
            if ((out.toString() + next).toByteArray(Charsets.UTF_8).size > QR_MAX_BYTES) continue
            out.append(next)
        }
        return out.toString()
    }

    /** Upper bound for the QR text: small enough to stay easy to scan with any phone camera. */
    const val QR_MAX_BYTES = 600

    /**
     * QR version: the essentials in order of importance (identity, blood group, alerts, severe then other allergies,
     * medicines, contact), adding lines only while they fit in [QR_MAX_BYTES]. Lines that don't fit are left out,
     * and the full summary stays available through Share.
     */
    fun qr(d: EmergencyCardData, today: LocalDate = LocalDate.now()): String {
        val lines = buildList {
            add("EMERGENCY ID: ${d.patient.fullName}, born ${DOB.format(d.patient.dateOfBirth)} (${PatientAge.describe(d.patient.dateOfBirth, today)})")
            d.patient.bloodGroup?.let { add("Blood: ${it.label}") }
            d.info?.criticalAlert?.takeIf { it.isNotBlank() }?.let { add("ALERT: $it") }
            d.alertTags.forEach { add("ALERT: ${it.label}") }
            val (severe, other) = d.allergies.partition { it.severity == AllergySeverity.SEVERE }
            severe.forEach { add("SEVERE ALLERGY: ${it.substance}") }
            if (other.isNotEmpty()) add("Allergies: " + other.joinToString(", ") { it.substance })
            d.contact?.let { c -> add("Contact: ${c.name}" + (c.phone?.let { " $it" } ?: "")) }
            d.medicines.forEach { add("Med: $it") }
            d.conditions.forEach { add("Condition: ${it.name}") }
        }
        val out = StringBuilder()
        for (l in lines) {
            val next = if (out.isEmpty()) l else "\n$l"
            if ((out.toString() + next).toByteArray(Charsets.UTF_8).size > QR_MAX_BYTES) continue
            out.append(next)
        }
        return out.toString()
    }

    private val DOB = DateTimeFormatter.ofPattern("d MMM yyyy")

    fun render(d: EmergencyCardData, today: LocalDate = LocalDate.now()): String = buildString {
        appendLine("EMERGENCY MEDICAL ID")
        appendLine("${d.patient.fullName}, born ${DOB.format(d.patient.dateOfBirth)} (${PatientAge.describe(d.patient.dateOfBirth, today)}), ${d.patient.sex.name.lowercase().replaceFirstChar { it.uppercase() }}")
        d.patient.bloodGroup?.let { appendLine("Blood group: ${it.label}") }
        d.info?.criticalAlert?.takeIf { it.isNotBlank() }?.let { appendLine("ALERT: $it") }
        d.alertTags.forEach { appendLine("ALERT: ${it.label}") }
        appendLine("Allergies: " + if (d.allergies.isEmpty()) "none recorded" else d.allergies.joinToString("; ") { a ->
            a.substance + (a.reaction?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: "") + if (a.severity == AllergySeverity.SEVERE) " SEVERE" else ""
        })
        if (d.conditions.isNotEmpty()) appendLine("Conditions: " + d.conditions.joinToString("; ") { it.name })
        if (d.medicines.isNotEmpty()) appendLine("Medicines: " + d.medicines.joinToString("; "))
        d.info?.advanceDirective?.takeIf { it != AdvanceDirective.NOT_RECORDED }?.let { appendLine("Advance directive: ${it.label}") }
        d.info?.organDonor?.let { appendLine("Organ donor: " + if (it) "yes" else "no") }
        d.info?.preferredLanguage?.takeIf { it.isNotBlank() }?.let { appendLine("Language: $it") }
        d.contact?.let { c -> appendLine("Emergency contact: ${c.name}" + (c.relationship?.let { " ($it)" } ?: "") + (c.phone?.let { ", $it" } ?: "")) }
        append("From MediNest. Check with the patient's doctor.")
    }
}

@HiltViewModel
class EmergencyCardViewModel @Inject constructor(
    savedState: SavedStateHandle,
    patients: PatientRepository,
    profile: PatientProfileRepository,
    prescriptions: PrescriptionRepository,
) : ViewModel() {
    private val id: String = checkNotNull(savedState["patientId"])
    /** Re-read whenever the patient's record changes, so an edited emergency contact shows straight away. */
    private val contact = patients.observeEmergencyContact(id).catch { emit(null) }

    private val _error = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    /** Set when the record can't be opened (no access, or it was removed), so the screen says so instead of crashing. */
    val error: StateFlow<String?> = _error

    val card: StateFlow<EmergencyCardData?> = combine(
        patients.observePatient(id).catch { e ->
            if (e is kotlinx.coroutines.CancellationException) throw e
            _error.value = e.message ?: "This record can't be opened."
            emit(null)
        },
        profile.observeEmergency(id).catch { emit(null) },
        patients.observeAllergies(id).catch { emit(emptyList()) },
        patients.observeConditions(id).catch { emit(emptyList()) },
        combine(
            prescriptions.observePatientMedications(id).catch { emit(emptyList()) },
            profile.observeTags(id).catch { emit(emptyList()) },
            contact,
        ) { meds, tags, c -> Triple(meds, tags, c) },
    ) { p, info, allergies, conditions, (meds, tags, c) ->
        p?.let {
            EmergencyCardData(
                it, info, allergies, conditions.filter { x -> x.status == ConditionStatus.ACTIVE },
                meds.filter { m -> m.status.name == "ACTIVE" }.map { m -> listOfNotNull(m.medicineName, m.strength, m.frequency).joinToString(" ") },
                tags.filter { t -> t.isAlert }, c,
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

/** QR code for [text], drawn locally (no network). */
private fun qr(text: String, px: Int = 640): ImageBitmap {
    val hints = mapOf(com.google.zxing.EncodeHintType.ERROR_CORRECTION to com.google.zxing.qrcode.decoder.ErrorCorrectionLevel.M, com.google.zxing.EncodeHintType.MARGIN to 1, com.google.zxing.EncodeHintType.CHARACTER_SET to "UTF-8")
    val m = com.google.zxing.qrcode.QRCodeWriter().encode(text, com.google.zxing.BarcodeFormat.QR_CODE, px, px, hints)
    val pixels = IntArray(px * px) { i -> if (m[i % px, i / px]) android.graphics.Color.BLACK else android.graphics.Color.WHITE }
    return android.graphics.Bitmap.createBitmap(pixels, px, px, android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap()
}

private val Crimson = listOf(Color(0xFFFF6B6B), Color(0xFFE11D48), Color(0xFF7F1D1D))

/**
 * Emergency medical ID: a crimson card a responder can read at a glance (blood group, alerts, allergies,
 * conditions, medicines, directive, donor status, contact) plus a QR code carrying the same summary as text,
 * readable offline by any phone camera. Shared as text; identity documents are never included.
 */
@Composable
fun EmergencyCardScreen(vm: EmergencyCardViewModel = hiltViewModel()) {
    val data by vm.card.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(MediNestTheme.spacing.screenPadding), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        val d = data ?: run {
            error?.let { com.medinest.professional.core.designsystem.component.ErrorState(it) } ?: SkeletonBlock()
            return@Column
        }
        val text = remember(d) { EmergencyCardText.render(d) }
        val qrText = remember(d) { EmergencyCardText.qr(d) }
        // Drawn off the main thread so opening the card never stutters.
        val code by androidx.compose.runtime.produceState<ImageBitmap?>(null, qrText) {
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { runCatching { qr(qrText) }.getOrNull() }
        }
        var bigQr by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
        val white = Color.White
        Column(Modifier.heroSurface(Crimson).padding(22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Filled.Favorite, null, tint = white)
                Text(stringResource(R.string.emergency_card_title), style = MediNestTheme.typography.labelLarge, color = white.copy(alpha = 0.9f))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(d.patient.fullName, style = MediNestTheme.typography.headlineMedium, color = white)
                    Text("${PatientAge.describe(d.patient.dateOfBirth, LocalDate.now())} · ${d.patient.sex.name.lowercase().replaceFirstChar { it.uppercase() }}", style = MediNestTheme.typography.bodyMedium, color = white.copy(alpha = 0.85f))
                }
                d.patient.bloodGroup?.let { bg ->
                    Column(
                        Modifier.clip(RoundedCornerShape(18.dp)).background(white.copy(alpha = 0.18f)).border(1.dp, white.copy(alpha = 0.5f), RoundedCornerShape(18.dp)).padding(horizontal = 14.dp, vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(bg.label, style = MediNestTheme.typography.headlineMedium, color = white)
                        Text(stringResource(R.string.emergency_blood), style = MediNestTheme.typography.labelSmall, color = white.copy(alpha = 0.85f))
                    }
                }
            }
            val alerts = listOfNotNull(d.info?.criticalAlert?.takeIf { it.isNotBlank() }) + d.alertTags.map { it.label }
            alerts.forEach { a ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(white).padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Filled.Warning, null, tint = Color(0xFFE11D48))
                    Text(a, style = MediNestTheme.typography.titleSmall, color = Color(0xFF7F1D1D))
                }
            }
        }

        Section(stringResource(R.string.emergency_allergies), if (d.allergies.isEmpty()) listOf(stringResource(R.string.emergency_none)) else d.allergies.map { a ->
            a.substance + (a.reaction?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: "") + if (a.severity == AllergySeverity.SEVERE) " · severe" else ""
        }, highlight = d.allergies.any { it.severity == AllergySeverity.SEVERE })
        if (d.conditions.isNotEmpty()) Section(stringResource(R.string.emergency_conditions), d.conditions.map { it.name })
        if (d.medicines.isNotEmpty()) Section(stringResource(R.string.emergency_medicines), d.medicines)
        val extra = listOfNotNull(
            d.info?.advanceDirective?.takeIf { it != AdvanceDirective.NOT_RECORDED }?.let { stringResource(R.string.emergency_directive, it.label) },
            d.info?.organDonor?.let { stringResource(if (it) R.string.emergency_donor_yes else R.string.emergency_donor_no) },
            d.info?.preferredLanguage?.takeIf { it.isNotBlank() }?.let { stringResource(R.string.emergency_language, it) },
        )
        if (extra.isNotEmpty()) Section(stringResource(R.string.emergency_wishes), extra)

        d.contact?.let { c ->
            GlassPanel(Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.emergency_card_contact), style = MediNestTheme.typography.labelLarge, color = MediNestTheme.scheme.onSurfaceVariant)
                Text(c.name + (c.relationship?.let { " · $it" } ?: ""), style = MediNestTheme.typography.titleMedium)
                c.phone?.takeIf { it.isNotBlank() }?.let { phone ->
                    MediNestButton(stringResource(R.string.emergency_call, phone), {
                        runCatching { context.startActivity(Intent(Intent.ACTION_DIAL, android.net.Uri.parse("tel:$phone"))) }
                    }, Modifier.fillMaxWidth().padding(top = 8.dp), icon = Icons.Filled.Call)
                }
            }
        }

        code?.let { bmp ->
            GlassPanel(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(Modifier.size(132.dp).clip(RoundedCornerShape(12.dp)).background(Color.White).clickable { bigQr = true }.padding(6.dp)) {
                        Image(bmp, stringResource(R.string.emergency_qr_desc), Modifier.fillMaxSize())
                    }
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.emergency_qr_title), style = MediNestTheme.typography.titleSmall)
                        Text(stringResource(R.string.emergency_qr_body), style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)
                    }
                }
            }
        }
        if (bigQr) code?.let { bmp ->
            androidx.compose.ui.window.Dialog(onDismissRequest = { bigQr = false }) {
                Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color.White).clickable { bigQr = false }.padding(20.dp)) {
                    Image(bmp, stringResource(R.string.emergency_qr_desc), Modifier.fillMaxWidth().aspectRatio(1f))
                }
            }
        }
        var lockAsk by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
        var imageMsg by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        MediNestButton(stringResource(R.string.emergency_wallet), {
            scope.launch {
                val bmp = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { EmergencyCardImage.wallet(d, code?.asAndroidBitmap()) }
                try { EmergencyCardImage.share(context, bmp, context.getString(R.string.emergency_wallet)) } finally { bmp.recycle() }
            }
        }, Modifier.fillMaxWidth(), kind = ButtonKind.Secondary)
        MediNestButton(stringResource(R.string.emergency_lock_screen), { lockAsk = true }, Modifier.fillMaxWidth(), kind = ButtonKind.Secondary)
        imageMsg?.let { Text(it, style = MediNestTheme.typography.labelSmall) }
        if (lockAsk) androidx.compose.material3.AlertDialog(
            onDismissRequest = { lockAsk = false },
            title = { Text(stringResource(R.string.emergency_lock_screen)) },
            text = { Text(stringResource(R.string.emergency_lock_screen_body)) },
            confirmButton = {
                androidx.compose.material3.TextButton({
                    lockAsk = false
                    scope.launch {
                        val dm = context.resources.displayMetrics
                        imageMsg = runCatching {
                            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                                val lockQr = runCatching { qr(EmergencyCardText.lockScreenQr(d)).asAndroidBitmap() }.getOrNull()
                                val wall = EmergencyCardImage.lockScreen(d, lockQr, dm.widthPixels, dm.heightPixels)
                                try { EmergencyCardImage.setLockScreen(context, wall) } finally { wall.recycle(); lockQr?.recycle() }
                            }
                        }.fold({ context.getString(R.string.emergency_lock_screen_done) }, { context.getString(R.string.emergency_lock_screen_failed) })
                    }
                }) { Text(stringResource(R.string.emergency_lock_screen_confirm)) }
            },
            dismissButton = { androidx.compose.material3.TextButton({ lockAsk = false }) { Text(stringResource(R.string.cancel)) } },
        )
        MediNestButton(stringResource(R.string.emergency_share), {
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                .putExtra(Intent.EXTRA_SUBJECT, "Emergency medical ID: ${d.patient.fullName}")
            context.startActivity(Intent.createChooser(send, context.getString(R.string.emergency_share)))
        }, Modifier.fillMaxWidth(), kind = ButtonKind.Secondary, icon = Icons.Filled.Share)
        Text(stringResource(R.string.emergency_privacy), style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun Section(title: String, items: List<String>, highlight: Boolean = false) {
    GlassPanel(Modifier.fillMaxWidth()) {
        Text(title, style = MediNestTheme.typography.labelLarge, color = if (highlight) Color(0xFFE11D48) else MediNestTheme.scheme.onSurfaceVariant)
        FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items.forEach { t ->
                Text(
                    t, style = MediNestTheme.typography.bodyMedium,
                    modifier = Modifier.clip(RoundedCornerShape(12.dp))
                        .background(if (highlight) Color(0xFFE11D48).copy(alpha = 0.10f) else MediNestTheme.scheme.primary.copy(alpha = 0.08f))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
        }
    }
}
