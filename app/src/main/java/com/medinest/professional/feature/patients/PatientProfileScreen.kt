package com.medinest.professional.feature.patients

import kotlinx.coroutines.launch
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.animation.togetherWith
import com.medinest.professional.core.designsystem.component.staggeredEnter
import com.medinest.professional.core.designsystem.component.glass
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.border
import com.medinest.professional.core.designsystem.component.heroSurface
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.medinest.professional.core.designsystem.component.GlassAlertDialog
import com.medinest.professional.core.designsystem.component.FilterChip
import androidx.compose.material3.Tab
import androidx.compose.material3.ScrollableTabRow
import com.medinest.professional.feature.consultation.ConsultationsTab
import com.medinest.professional.feature.consultation.VitalsTab
import com.medinest.professional.feature.prescription.MedicationsTab
import com.medinest.professional.feature.documents.DocumentsTab
import com.medinest.professional.feature.pediatric.PediatricTab
import com.medinest.professional.feature.calendar.PatientAppointmentsTab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.medinest.professional.R
import com.medinest.professional.core.designsystem.component.ButtonKind
import com.medinest.professional.core.designsystem.component.ClinicalStatus
import com.medinest.professional.core.designsystem.component.EmptyState
import com.medinest.professional.core.designsystem.component.ErrorState
import com.medinest.professional.core.designsystem.component.FormField
import com.medinest.professional.core.designsystem.component.GlassPanel
import com.medinest.professional.core.designsystem.component.MediNestButton
import com.medinest.professional.core.designsystem.component.NeuCard
import com.medinest.professional.core.designsystem.component.SectionHeading
import com.medinest.professional.core.designsystem.component.SkeletonBlock
import com.medinest.professional.core.designsystem.component.StatusChip
import com.medinest.professional.core.designsystem.theme.MediNestTheme
import com.medinest.professional.core.model.AllergySeverity
import com.medinest.professional.core.model.ConditionStatus
import com.medinest.professional.core.model.Patient
import com.medinest.professional.core.model.PatientAge
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun PatientProfileScreen(onEdit: (String) -> Unit, openEncounter: (String) -> Unit, openPrescription: (String) -> Unit, openDocument: (String) -> Unit, openLab: (String) -> Unit, bookAppointment: (String) -> Unit, openAppointment: (String) -> Unit, openTrends: (String) -> Unit, openAssistant: (String) -> Unit, openDailyReport: (String) -> Unit = {}, openEmergency: (String) -> Unit = {}, viewModel: PatientProfileViewModel = hiltViewModel()) {
    val patient by viewModel.patient.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val info by viewModel.info.collectAsStateWithLifecycle()
    val printContext = androidx.compose.ui.platform.LocalContext.current
    var accessDialog by remember { mutableStateOf(false) }
    var questionsFor by remember { mutableStateOf<String?>(null) }
    var canTakeOpen by remember { mutableStateOf(false) }
    var sharePw by remember { mutableStateOf(false) }
    val shareCtx = androidx.compose.ui.platform.LocalContext.current
    if (sharePw) com.medinest.professional.feature.security.ExportPasswordDialog(
        onConfirm = { pw -> sharePw = false; viewModel.shareMember(pw) { f -> com.medinest.professional.feature.patients.MemberShare.send(shareCtx, f) } },
        onDismiss = { sharePw = false },
    )
    if (canTakeOpen) CanITakeDialog(viewModel) { canTakeOpen = false }
    questionsFor?.let { name ->
        val printCtx = androidx.compose.ui.platform.LocalContext.current
        var text by remember { mutableStateOf(viewModel.visitQuestions()) }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { viewModel.saveVisitQuestions(text); questionsFor = null },
            title = { Text(stringResource(R.string.visit_questions_title)) },
            text = {
                androidx.compose.foundation.layout.Column {
                    Text(stringResource(R.string.visit_questions_hint), style = MediNestTheme.typography.bodySmall)
                    com.medinest.professional.core.designsystem.component.FormField(stringResource(R.string.visit_questions_field), text, { text = it }, singleLine = false)
                }
            },
            confirmButton = {
                androidx.compose.material3.TextButton({
                    viewModel.saveVisitQuestions(text); questionsFor = null
                    viewModel.printVisitPrep { lines -> com.medinest.professional.core.print.TextDocumentPrinter.print(printCtx, "Visit summary $name", lines) }
                }) { Text(stringResource(R.string.visit_questions_print)) }
            },
            dismissButton = { androidx.compose.material3.TextButton({ viewModel.saveVisitQuestions(text); questionsFor = null }) { Text(stringResource(R.string.save)) } },
        )
    }
    var archiveDialog by remember { mutableStateOf(false) }
    if (accessDialog) AccessDialog(viewModel) { accessDialog = false }
    if (archiveDialog) GlassAlertDialog(
        onDismissRequest = { archiveDialog = false },
        title = { Text(stringResource(R.string.archive_patient)) },
        text = { Text(stringResource(R.string.archive_confirm)) },
        confirmButton = { TextButton(onClick = { archiveDialog = false; viewModel.archive() }) { Text(stringResource(R.string.archive_patient)) } },
        dismissButton = { TextButton(onClick = { archiveDialog = false }) { Text(stringResource(R.string.cancel)) } },
    )
    var fhirEntry by remember { mutableStateOf<String?>(null) }
    val fhirLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument(com.medinest.professional.core.files.ProtectedExport.MIME),
    ) { uri ->
        val entry = fhirEntry
        if (uri != null && entry != null) viewModel.exportFhir(uri, entry) else viewModel.holdExportPassword(null)
    }
    var fhirPasswordFor by remember { mutableStateOf<String?>(null) }
    fhirPasswordFor?.let { entry ->
        com.medinest.professional.feature.security.ExportPasswordDialog(
            onConfirm = { pw ->
                viewModel.holdExportPassword(pw); fhirEntry = entry; fhirPasswordFor = null
                fhirLauncher.launch(com.medinest.professional.core.files.ProtectedExport.fileName(entry))
            },
            onDismiss = { fhirPasswordFor = null },
        )
    }
    val fhirImportLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
    ) { uri -> uri?.let(viewModel::importFhir) }
    val sp = MediNestTheme.spacing

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(sp.screenPadding), verticalArrangement = Arrangement.spacedBy(sp.md)) {
        when (val p = patient) {
            LoadState.Loading -> repeat(3) { SkeletonBlock() }
            is LoadState.Error -> ErrorState(p.message)
            is LoadState.Ready -> {
                val pt = p.value
                if (pt == null) ErrorState(stringResource(R.string.patient_not_found)) else {
                    Header(pt, viewModel) { openEmergency(pt.id) }
                    message?.let { m ->
                        ErrorState(m)
                        TextButton(onClick = viewModel::dismissMessage) { Text(stringResource(R.string.dismiss)) }
                    }
                    info?.let { m ->
                        StatusChip(m, ClinicalStatus.Healthy)
                        TextButton(onClick = viewModel::dismissInfo) { Text(stringResource(R.string.dismiss)) }
                    }
                    // Main actions stay one tap away; the rest live in a glass bottom sheet.
                    val manageAccess by viewModel.canManageAccess.collectAsStateWithLifecycle()
                    var moreSheet by remember { mutableStateOf(false) }
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(sp.sm)) {
                        if (viewModel.canUseAi) MediNestButton(stringResource(R.string.ask_ai), { openAssistant(pt.id) }, kind = ButtonKind.Ai, icon = androidx.compose.material.icons.Icons.Filled.Star)
                        if (viewModel.canEdit) MediNestButton(stringResource(R.string.edit_patient), { onEdit(pt.id) }, kind = ButtonKind.Secondary)
                        MediNestButton(stringResource(R.string.nav_more), { moreSheet = true }, kind = ButtonKind.Secondary, icon = androidx.compose.material.icons.Icons.Filled.MoreVert)
                    }
                    if (moreSheet) com.medinest.professional.core.designsystem.component.GlassBottomSheet({ moreSheet = false }) {
                        @Composable
                        fun SheetRow(label: String, critical: Boolean = false, onClick: () -> Unit) = TextButton(
                            onClick = { moreSheet = false; onClick() }, modifier = Modifier.fillMaxWidth(),
                        ) { Text(label, Modifier.fillMaxWidth(), color = if (critical) MediNestTheme.colors.critical else MediNestTheme.scheme.onSurface, style = MediNestTheme.typography.titleSmall) }
                        Text(pt.fullName, style = MediNestTheme.typography.titleLarge, modifier = Modifier.padding(bottom = sp.sm))
                        if (viewModel.canViewClinical || viewModel.canRecordAllergy) SheetRow(stringResource(R.string.open_trends)) { openTrends(pt.id) }
                        if (manageAccess && !com.medinest.professional.core.designsystem.theme.LocalPersonalMode.current) SheetRow(stringResource(R.string.manage_access)) { accessDialog = true }
                        if (viewModel.canViewClinical) SheetRow(stringResource(R.string.can_i_take)) { canTakeOpen = true }
                        if (viewModel.canExportFhir && com.medinest.professional.core.designsystem.theme.LocalPersonalMode.current) SheetRow(stringResource(R.string.share_send)) { sharePw = true }
                        if (viewModel.canViewClinical) SheetRow(stringResource(R.string.visit_prep)) { questionsFor = pt.fullName }
                        if (viewModel.canExportFhir) SheetRow(stringResource(R.string.print_history)) {
                            viewModel.printHistory { lines -> com.medinest.professional.core.print.TextDocumentPrinter.print(printContext, "MediNest history ${pt.displayId}", lines) }
                        }
                        if (viewModel.canExportFhir) SheetRow(stringResource(R.string.export_fhir)) { fhirPasswordFor = "patient-${pt.displayId}-fhir.json" }
                        if (viewModel.canImportFhir) SheetRow(stringResource(R.string.import_fhir)) { fhirImportLauncher.launch(arrayOf("application/json", "application/fhir+json", "*/*")) }
                        if (viewModel.canArchive) SheetRow(stringResource(R.string.archive_patient), critical = true) { archiveDialog = true }
                    }
                    Tabs(pt, viewModel, openEncounter, openPrescription, openDocument, openLab, bookAppointment, openAppointment, openDailyReport)
                }
            }
        }
    }
}

@Composable
private fun Header(p: Patient, vm: PatientProfileViewModel, openEmergency: () -> Unit) {
    val sp = MediNestTheme.spacing
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(0.dp)) {
        Column(Modifier.heroSurface(com.medinest.professional.core.designsystem.component.HeroTones.Teal).padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(sp.xs)) {
            val photo by vm.photo.collectAsStateWithLifecycle()
            val picker = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia()) { uri ->
                if (uri != null) vm.setPhoto(uri)
            }
            val bmp = photo
            if (bmp != null) androidx.compose.foundation.Image(
                bmp.asImageBitmap(), stringResource(R.string.patient_photo),
                Modifier.size(92.dp).border(3.dp, androidx.compose.ui.graphics.Color.White.copy(alpha = 0.85f), androidx.compose.foundation.shape.CircleShape).padding(3.dp).clip(androidx.compose.foundation.shape.CircleShape), contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            ) else Box(Modifier.border(3.dp, androidx.compose.ui.graphics.Color.White.copy(alpha = 0.85f), androidx.compose.foundation.shape.CircleShape).padding(3.dp)) { PatientAvatar(p.fullName, size = 86.dp) }
            Text(p.fullName, style = MediNestTheme.typography.headlineSmall, color = androidx.compose.ui.graphics.Color.White)
            Text(stringResource(R.string.patient_id_label, p.displayId), style = MediNestTheme.typography.bodySmall, color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.85f))
            com.medinest.professional.core.designsystem.component.HeroButton(stringResource(R.string.emergency_card_open), openEmergency, androidx.compose.material.icons.Icons.Filled.Favorite)
            if (vm.canEdit) Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                com.medinest.professional.core.designsystem.component.HeroButton(stringResource(if (bmp == null) R.string.add_photo else R.string.change_photo), {
                    picker.launch(androidx.activity.result.PickVisualMediaRequest(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly))
                })
                if (bmp != null) com.medinest.professional.core.designsystem.component.HeroButton(stringResource(R.string.remove), { vm.setPhoto(null) })
            }
        }
        Row(Modifier.padding(top = sp.md).staggeredEnter(1), horizontalArrangement = Arrangement.spacedBy(sp.sm)) {
            InfoTile(stringResource(R.string.age), PatientAge.describe(p.dateOfBirth, vm.today()), Modifier.weight(1f))
            InfoTile(stringResource(R.string.field_sex), sexLabel(p.sex), Modifier.weight(1f))
            InfoTile(stringResource(R.string.field_blood_group), p.bloodGroup?.label ?: "—", Modifier.weight(1f))
        }
        // Vitals tiles: only readings that exist in the record are shown, with their units.
        val vitals by vm.latestVitals.collectAsStateWithLifecycle()
        val shown = listOf(
            com.medinest.professional.core.model.VitalType.BLOOD_PRESSURE, com.medinest.professional.core.model.VitalType.HEART_RATE,
            com.medinest.professional.core.model.VitalType.OXYGEN_SATURATION, com.medinest.professional.core.model.VitalType.TEMPERATURE,
        ).mapNotNull { vitals[it] }
        if (shown.isNotEmpty()) Row(Modifier.padding(top = sp.sm), horizontalArrangement = Arrangement.spacedBy(sp.sm)) {
            shown.forEachIndexed { i, v -> VitalTile(v, Modifier.weight(1f).staggeredEnter(i)) }
        }
    }
}

@Composable
private fun Tabs(p: Patient, vm: PatientProfileViewModel, openEncounter: (String) -> Unit, openPrescription: (String) -> Unit, openDocument: (String) -> Unit, openLab: (String) -> Unit, bookAppointment: (String) -> Unit, openAppointment: (String) -> Unit, openDailyReport: (String) -> Unit) {
    val canCare = vm.canViewClinical || vm.canRecordAllergy
    val isChild = PatientAge.isChild(p.dateOfBirth, vm.today())
    val tabs = buildList {
        add(R.string.tab_overview)
        if (canCare) add(R.string.tab_clinical)
        if (canCare) add(R.string.tab_activity)
        if (canCare && isChild) add(R.string.tab_pediatrics)
        if (canCare) add(R.string.tab_medicines)
        if (canCare) add(R.string.tab_trends)
        if (vm.canViewDocuments || vm.canUploadDocuments || vm.canBook) add(R.string.tab_records)
        add(R.string.tab_timeline)
    }
    var selected by rememberSaveable { mutableIntStateOf(0) }
    val safeIndex = selected.coerceAtMost(tabs.lastIndex)
    com.medinest.professional.core.designsystem.component.GlassTabs(tabs.map { stringResource(it) }, safeIndex, { selected = it })
    val reduced = MediNestTheme.reducedMotion
    androidx.compose.animation.AnimatedContent(
        targetState = tabs.getOrNull(safeIndex),
        transitionSpec = {
            val dir = if (tabs.indexOf(targetState) >= tabs.indexOf(initialState)) 1 else -1
            if (reduced) androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(0)) togetherWith androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(0))
            else (androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(220, 60)) + androidx.compose.animation.slideInHorizontally(androidx.compose.animation.core.tween(280)) { it / 8 * dir }) togetherWith
                (androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(120)) + androidx.compose.animation.slideOutHorizontally(androidx.compose.animation.core.tween(200)) { -it / 8 * dir })
        },
        label = "profileTab",
    ) { tab -> Column(verticalArrangement = Arrangement.spacedBy(MediNestTheme.spacing.md)) { when (tab) {
        R.string.tab_overview -> Overview(p, vm)
        R.string.tab_clinical -> ClinicalHub(p, vm, openEncounter)
        R.string.tab_activity -> ActivityHub(openDailyReport = { openDailyReport(p.id) })
        R.string.tab_pediatrics -> PediatricTab(p)
        R.string.tab_medicines -> MedicationsTab(openPrescription)
        R.string.tab_trends -> com.medinest.professional.feature.analytics.PatientTrendsContent(embedded = true)
        R.string.tab_records -> RecordsHub(p, vm, openDocument, openLab, bookAppointment, openAppointment)
        R.string.tab_timeline -> {
            val approved by vm.approvedAi.collectAsStateWithLifecycle()
            com.medinest.professional.feature.care.UnifiedTimelineSection(approvedAi = approved)
        }
        else -> Unit
    } } }
}

private enum class ClinicalSub(val labelRes: Int) {
    CONDITIONS(R.string.tab_clinical),
    CONSULTATIONS(R.string.tab_consultations),
    VITALS(R.string.tab_vitals),
    CHRONIC(R.string.chronic_care_title),
    PREVENTIVE(R.string.preventive_care_title),
    SYMPTOMS(R.string.care_symptoms),
    CARE_PLANS(R.string.care_plans),
    MATERNAL(R.string.care_maternal),
    WELLNESS(R.string.care_wellness),
}

@Composable
private fun ClinicalHub(p: Patient, vm: PatientProfileViewModel, openEncounter: (String) -> Unit) {
    val ageYears = PatientAge.years(p.dateOfBirth, vm.today())
    val showMaternal = (p.sex == com.medinest.professional.core.model.Sex.FEMALE || p.sex == com.medinest.professional.core.model.Sex.INTERSEX || p.sex == com.medinest.professional.core.model.Sex.UNKNOWN) && ageYears >= 12
    val subs = buildList {
        if (vm.canViewClinical) add(ClinicalSub.CONDITIONS)
        if (vm.canViewClinical) add(ClinicalSub.CONSULTATIONS)
        add(ClinicalSub.VITALS)
        if (vm.canViewClinical) add(ClinicalSub.CHRONIC)
        add(ClinicalSub.PREVENTIVE)
        add(ClinicalSub.SYMPTOMS)
        add(ClinicalSub.CARE_PLANS)
        if (showMaternal) add(ClinicalSub.MATERNAL)
        add(ClinicalSub.WELLNESS)
    }
    var sub by rememberSaveable { mutableStateOf(subs.first()) }
    if (sub !in subs) sub = subs.first()
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        val personal = com.medinest.professional.core.designsystem.theme.LocalPersonalMode.current
        subs.forEach { s -> FilterChip(s == sub, { sub = s }, { Text(stringResource(if (personal && s == ClinicalSub.CONSULTATIONS) R.string.tab_doctor_visits else s.labelRes)) }) }
    }
    when (sub) {
        ClinicalSub.CONDITIONS -> Clinical(vm)
        ClinicalSub.CONSULTATIONS -> ConsultationsTab(openEncounter)
        ClinicalSub.VITALS -> VitalsTab(ageYears)
        ClinicalSub.CHRONIC -> com.medinest.professional.feature.care.ChronicCareSection(ageYears)
        ClinicalSub.PREVENTIVE -> com.medinest.professional.feature.care.PreventiveCareSection()
        ClinicalSub.SYMPTOMS -> com.medinest.professional.feature.care.SymptomsSection()
        ClinicalSub.CARE_PLANS -> com.medinest.professional.feature.care.CarePlansSection()
        ClinicalSub.MATERNAL -> com.medinest.professional.feature.care.MaternalHealthSection()
        ClinicalSub.WELLNESS -> com.medinest.professional.feature.care.MentalWellnessSection()
    }
}

private enum class ActivitySub(val labelRes: Int) {
    FEED(R.string.view_feed),
    SLEEP(R.string.care_sleep),
    NUTRITION(R.string.care_nutrition),
    HYDRATION(R.string.care_hydration),
    PHYSICAL(R.string.care_physical),
    REHAB(R.string.care_rehab),
}

@Composable
private fun ActivityHub(openDailyReport: () -> Unit) {
    var sub by rememberSaveable { mutableStateOf(ActivitySub.FEED) }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        ActivitySub.entries.forEach { s -> FilterChip(s == sub, { sub = s }, { Text(stringResource(s.labelRes)) }) }
    }
    when (sub) {
        ActivitySub.FEED -> ActivityTab(openDailyReport = openDailyReport)
        ActivitySub.SLEEP -> com.medinest.professional.feature.pediatric.SleepTrackingSection()
        ActivitySub.NUTRITION -> com.medinest.professional.feature.care.NutritionSection()
        ActivitySub.HYDRATION -> com.medinest.professional.feature.care.HydrationSection()
        ActivitySub.PHYSICAL -> com.medinest.professional.feature.care.PhysicalActivitySection()
        ActivitySub.REHAB -> com.medinest.professional.feature.care.RehabilitationSection()
    }
}

private enum class RecordsSub(val labelRes: Int) {
    DOCUMENTS(R.string.tab_records),
    APPOINTMENTS(R.string.tab_appointments),
    REFERRALS(R.string.referrals_title),
}

@Composable
private fun RecordsHub(
    p: Patient,
    vm: PatientProfileViewModel,
    openDocument: (String) -> Unit,
    openLab: (String) -> Unit,
    bookAppointment: (String) -> Unit,
    openAppointment: (String) -> Unit,
) {
    val canDocs = vm.canViewDocuments || vm.canUploadDocuments
    val subs = buildList {
        if (canDocs) add(RecordsSub.DOCUMENTS)
        if (vm.canBook) add(RecordsSub.APPOINTMENTS)
        if (vm.canViewClinical || vm.canBook) add(RecordsSub.REFERRALS)
    }
    if (subs.isEmpty()) return
    var sub by rememberSaveable { mutableStateOf(subs.first()) }
    if (sub !in subs) sub = subs.first()
    if (subs.size > 1) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            subs.forEach { s -> FilterChip(s == sub, { sub = s }, { Text(stringResource(s.labelRes)) }) }
        }
    }
    when (sub) {
        RecordsSub.DOCUMENTS -> DocumentsTab(openDocument, openLab)
        RecordsSub.APPOINTMENTS -> {
            val appts by vm.appointments.collectAsStateWithLifecycle()
            val zone by vm.zone.collectAsStateWithLifecycle()
            PatientAppointmentsTab(appts, zone, vm.canBook, { bookAppointment(p.id) }, openAppointment)
        }
        RecordsSub.REFERRALS -> com.medinest.professional.feature.care.ReferralsSection()
    }
}

@Composable
private fun VitalTile(v: com.medinest.professional.core.model.VitalReading, modifier: Modifier = Modifier) {
    val c = MediNestTheme.colors
    val tint = when (v.type) {
        com.medinest.professional.core.model.VitalType.BLOOD_PRESSURE -> c.iconChipPurple
        com.medinest.professional.core.model.VitalType.HEART_RATE -> c.critical
        com.medinest.professional.core.model.VitalType.OXYGEN_SATURATION -> c.iconChipBlue
        else -> c.iconChipOrange
    }
    Column(modifier.glass(MediNestTheme.shapes.medium).padding(horizontal = 10.dp, vertical = 10.dp)) {
        Box(Modifier.size(8.dp).background(tint, androidx.compose.foundation.shape.CircleShape))
        Text(v.display, style = MediNestTheme.typography.titleMedium, maxLines = 1, modifier = Modifier.padding(top = 6.dp))
        Text(v.type.unit, style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)
        Text(com.medinest.professional.feature.consultation.vitalLabel(v.type), style = MediNestTheme.typography.labelSmall, color = tint, maxLines = 1)
    }
}

@Composable
private fun Overview(p: Patient, vm: PatientProfileViewModel) {
    val (contact, doctor) = vm.contactAndDoctor.collectAsStateWithLifecycle().value
    val dataConsent by vm.dataProcessingConsent.collectAsStateWithLifecycle()
    NeuCard(Modifier.fillMaxWidth()) {
        Field(stringResource(R.string.field_dob), p.dateOfBirth.format(DATE))
        p.gestationalAgeWeeks?.let { Field(stringResource(R.string.field_gestational_age_weeks), "$it w") }
        Field(stringResource(R.string.field_phone), p.phone)
        Field(stringResource(R.string.field_email), p.email)
        Field(stringResource(R.string.field_address), p.address)
        Field(stringResource(R.string.field_responsible), doctor ?: stringResource(R.string.unassigned))
        Field(stringResource(R.string.registered_on), p.registeredAt.atZone(ZoneId.systemDefault()).toLocalDate().format(DATE))
        Field(stringResource(R.string.field_notes), p.notes)
    }
    SectionHeading(stringResource(R.string.data_processing_consent_title))
    NeuCard(Modifier.fillMaxWidth()) {
        val statusLabel = when (dataConsent) {
            true -> stringResource(R.string.consent_granted_label)
            false -> stringResource(R.string.consent_revoked_label)
            null -> stringResource(R.string.consent_not_recorded_label)
        }
        StatusChip(statusLabel, if (dataConsent == true) ClinicalStatus.Healthy else ClinicalStatus.Info)
        Text(stringResource(R.string.data_processing_consent_body), style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)
        if (vm.canRecordAllergy || vm.canWriteClinical) Row(horizontalArrangement = Arrangement.spacedBy(MediNestTheme.spacing.sm)) {
            if (dataConsent != true) MediNestButton(stringResource(R.string.grant_data_consent), { vm.setDataProcessingConsent(true) }, kind = ButtonKind.Secondary)
            else TextButton(onClick = { vm.setDataProcessingConsent(false) }) { Text(stringResource(R.string.revoke_consent)) }
        }
    }
    SectionHeading(stringResource(R.string.emergency_contact))
    NeuCard(Modifier.fillMaxWidth()) {
        if (contact == null) Text(stringResource(R.string.none_recorded), color = MediNestTheme.scheme.onSurfaceVariant)
        else {
            Text(contact.name, style = MediNestTheme.typography.titleSmall)
            Text(listOfNotNull(contact.relationship, contact.phone).joinToString(" · "), style = MediNestTheme.typography.bodySmall)
        }
    }
    com.medinest.professional.feature.care.FamilyCaregiversSection()
    PatientProfileExtrasSection()
    // Invoices and insurance are for practices; a family keeping its own records doesn't need them.
    val mode by androidx.hilt.navigation.compose.hiltViewModel<com.medinest.professional.ui.MainViewModel>().workspaceMode.collectAsStateWithLifecycle()
    if (mode != com.medinest.professional.core.model.WorkspaceMode.FAMILY) BillingSection(p.fullName, p.displayId)
}

@Composable
private fun Field(label: String, value: String?) {
    Column(Modifier.padding(vertical = 4.dp)) {
        Text(label, style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)
        Text(value?.takeIf { it.isNotBlank() } ?: "—", style = MediNestTheme.typography.bodyMedium)
    }
}

@Composable
private fun Clinical(vm: PatientProfileViewModel) {
    val allergies by vm.allergies.collectAsStateWithLifecycle()
    val conditions by vm.conditions.collectAsStateWithLifecycle()
    var addAllergy by remember { mutableStateOf(false) }
    var addCondition by remember { mutableStateOf(false) }
    var confirmInactivate by remember { mutableStateOf<String?>(null) }

    Row(verticalAlignment = Alignment.CenterVertically) {
        SectionHeading(stringResource(R.string.allergies), Modifier.weight(1f))
        if (vm.canRecordAllergy) TextButton(onClick = { addAllergy = true }) { Text(stringResource(R.string.add)) }
    }
    when (val a = allergies) {
        LoadState.Loading -> SkeletonBlock()
        is LoadState.Error -> ErrorState(a.message)
        is LoadState.Ready -> if (a.value.isEmpty()) {
            StatusChip(stringResource(R.string.no_known_allergies_recorded), ClinicalStatus.Info)
        } else a.value.forEach { al ->
            NeuCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(al.substance, style = MediNestTheme.typography.titleSmall)
                        al.reaction?.let { Text(it, style = MediNestTheme.typography.bodySmall) }
                    }
                    StatusChip(severityLabel(al.severity), if (al.severity == AllergySeverity.SEVERE) ClinicalStatus.Critical else ClinicalStatus.FollowUp)
                }
                if (vm.canRecordAllergy) TextButton(onClick = { confirmInactivate = al.id }) { Text(stringResource(R.string.mark_inactive)) }
            }
        }
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        SectionHeading(stringResource(R.string.conditions), Modifier.weight(1f))
        if (vm.canWriteClinical) TextButton(onClick = { addCondition = true }) { Text(stringResource(R.string.add)) }
    }
    when (val c = conditions) {
        LoadState.Loading -> SkeletonBlock()
        is LoadState.Error -> ErrorState(c.message)
        is LoadState.Ready -> if (c.value.isEmpty()) Text(stringResource(R.string.none_recorded), color = MediNestTheme.scheme.onSurfaceVariant)
        else c.value.forEach { mc ->
            NeuCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(mc.name, style = MediNestTheme.typography.titleSmall)
                        mc.notes?.let { Text(it, style = MediNestTheme.typography.bodySmall) }
                    }
                    StatusChip(
                        stringResource(if (mc.status == ConditionStatus.ACTIVE) R.string.status_active else R.string.resolved),
                        if (mc.status == ConditionStatus.ACTIVE) ClinicalStatus.FollowUp else ClinicalStatus.Healthy,
                    )
                }
                if (vm.canWriteClinical) TextButton(onClick = {
                    vm.setCondition(mc.id, if (mc.status == ConditionStatus.ACTIVE) ConditionStatus.RESOLVED else ConditionStatus.ACTIVE)
                }) { Text(stringResource(if (mc.status == ConditionStatus.ACTIVE) R.string.mark_resolved else R.string.mark_active)) }
            }
        }
    }

    if (addAllergy) {
        var substance by remember { mutableStateOf("") }
        var reaction by remember { mutableStateOf("") }
        var severity by remember { mutableStateOf(AllergySeverity.UNKNOWN) }
        GlassAlertDialog(
            onDismissRequest = { addAllergy = false },
            title = { Text(stringResource(R.string.add_allergy)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(MediNestTheme.spacing.sm)) {
                    FormField(stringResource(R.string.field_substance), substance, { substance = it }, capitalization = KeyboardCapitalization.Sentences)
                    FormField(stringResource(R.string.field_reaction), reaction, { reaction = it })
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(MediNestTheme.spacing.xs)) {
                        AllergySeverity.entries.forEach { s -> FilterChip(s == severity, { severity = s }, { Text(severityLabel(s)) }) }
                    }
                }
            },
            confirmButton = { TextButton(enabled = substance.isNotBlank(), onClick = { vm.addAllergy(substance, reaction, severity); addAllergy = false }) { Text(stringResource(R.string.save)) } },
            dismissButton = { TextButton(onClick = { addAllergy = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (addCondition) {
        var name by remember { mutableStateOf("") }
        var notes by remember { mutableStateOf("") }
        GlassAlertDialog(
            onDismissRequest = { addCondition = false },
            title = { Text(stringResource(R.string.add_condition)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(MediNestTheme.spacing.sm)) {
                    FormField(stringResource(R.string.field_condition), name, { name = it }, capitalization = KeyboardCapitalization.Sentences)
                    FormField(stringResource(R.string.field_notes), notes, { notes = it }, singleLine = false)
                }
            },
            confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { vm.addCondition(name, notes); addCondition = false }) { Text(stringResource(R.string.save)) } },
            dismissButton = { TextButton(onClick = { addCondition = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    confirmInactivate?.let { id ->
        GlassAlertDialog(
            onDismissRequest = { confirmInactivate = null },
            title = { Text(stringResource(R.string.mark_inactive)) },
            text = { Text(stringResource(R.string.mark_inactive_body)) },
            confirmButton = { TextButton(onClick = { vm.deactivateAllergy(id); confirmInactivate = null }) { Text(stringResource(R.string.mark_inactive)) } },
            dismissButton = { TextButton(onClick = { confirmInactivate = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun AccessDialog(vm: PatientProfileViewModel, onDismiss: () -> Unit) {
    val grants by vm.grants.collectAsStateWithLifecycle()
    val doctors by vm.doctors.collectAsStateWithLifecycle()
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.manage_access)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.access_explain), style = MediNestTheme.typography.bodySmall)
                SectionHeading(stringResource(R.string.access_granted))
                if (grants.isEmpty()) Text(stringResource(R.string.none_recorded), style = MediNestTheme.typography.bodySmall)
                grants.forEach { g ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(g.fullName, Modifier.weight(1f))
                        TextButton(onClick = { vm.revoke(g.id) }) { Text(stringResource(R.string.revoke)) }
                    }
                }
                SectionHeading(stringResource(R.string.access_add))
                doctors.filter { d -> grants.none { it.id == d.id } }.forEach { d ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(d.fullName, Modifier.weight(1f))
                        TextButton(onClick = { vm.grant(d.id) }) { Text(stringResource(R.string.grant)) }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.done)) } },
    )
}

/** "Can I take this?": checks a medicine against this person's allergies and current medicines. */
@Composable
private fun CanITakeDialog(vm: PatientProfileViewModel, close: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<com.medinest.professional.core.model.CanITake.Result?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var checked by remember { mutableStateOf("") }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    androidx.compose.material3.AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.can_i_take)) },
        text = {
            androidx.compose.foundation.layout.Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                com.medinest.professional.core.designsystem.component.FormField(stringResource(R.string.can_i_take_field), name, { name = it; result = null; error = null })
                error?.let { Text(it, color = MediNestTheme.colors.critical) }
                result?.let { r ->
                    if (r.warnings.isEmpty()) Text(stringResource(R.string.can_i_take_none, checked), style = MediNestTheme.typography.bodyMedium)
                    else r.warnings.forEach { w -> Text("• $w", color = MediNestTheme.colors.critical, style = MediNestTheme.typography.bodyMedium) }
                    if (r.pregnant) Text(stringResource(R.string.can_i_take_pregnant), color = MediNestTheme.colors.warning)
                    Text(stringResource(R.string.can_i_take_disclaimer), style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)
                }
            }
        },
        confirmButton = {
            androidx.compose.material3.TextButton({
                scope.launch {
                    vm.canITake(name).fold({ result = it; checked = name.trim(); error = null }, { error = it.message ?: "Could not check" })
                }
            }) { Text(stringResource(R.string.can_i_take_check)) }
        },
        dismissButton = { androidx.compose.material3.TextButton(close) { Text(stringResource(R.string.close)) } },
    )
}
