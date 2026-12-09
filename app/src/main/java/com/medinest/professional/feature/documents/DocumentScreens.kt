package com.medinest.professional.feature.documents

import com.medinest.professional.core.designsystem.component.DateField
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import com.medinest.professional.core.designsystem.component.GlassAlertDialog
import com.medinest.professional.core.designsystem.component.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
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
import com.medinest.professional.core.model.DocumentCategory
import com.medinest.professional.core.model.LabReportStatus
import com.medinest.professional.core.model.OcrStatus
import com.medinest.professional.feature.consultation.DATE_TIME
import com.medinest.professional.feature.patients.LoadState
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val DAY: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy")

@Composable
private fun ocrChip(s: OcrStatus) = when (s) {
    OcrStatus.PENDING -> StatusChip(stringResource(R.string.ocr_pending), ClinicalStatus.Info)
    OcrStatus.DONE -> StatusChip(stringResource(R.string.ocr_done), ClinicalStatus.Healthy)
    OcrStatus.FAILED -> StatusChip(stringResource(R.string.ocr_failed), ClinicalStatus.FollowUp)
    OcrStatus.NOT_APPLICABLE -> Unit
}

@Composable
private fun CategoryChips(selected: DocumentCategory?, allowNone: Boolean, onSelect: (DocumentCategory?) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        if (allowNone) FilterChip(selected == null, { onSelect(null) }, { Text(stringResource(R.string.all)) })
        DocumentCategory.entries.forEach { c -> FilterChip(selected == c, { onSelect(c) }, { Text(c.label) }) }
    }
}

/** Patient profile tab: documents (search + category filter, upload) and laboratory reports. */
@Composable
fun DocumentsTab(openDocument: (String) -> Unit, openLab: (String) -> Unit, vm: PatientDocumentsViewModel = hiltViewModel()) {
    val docs by vm.documents.collectAsStateWithLifecycle()
    val labs by vm.labReports.collectAsStateWithLifecycle()
    val filter by vm.filter.collectAsStateWithLifecycle()
    val opened by vm.opened.collectAsStateWithLifecycle()
    var picked by remember { mutableStateOf<Uri?>(null) }
    var newLab by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> picked = uri }
    var cameraTarget by remember { mutableStateOf<Uri?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) picked = cameraTarget else vm.clearCamera() }
    val scanScope = androidx.compose.runtime.rememberCoroutineScope()
    val scanning by vm.scanning.collectAsStateWithLifecycle()
    var scanError by remember { mutableStateOf<String?>(null) }
    var scanTarget by remember { mutableStateOf<Uri?>(null) }
    val scanCamera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val u = scanTarget
        if (ok && u != null) scanScope.launch { scanError = vm.scanLabReport(u)?.message } else vm.clearCamera()
    }
    LaunchedEffect(opened) {
        opened?.let { if (it.startsWith("doc:")) openDocument(it.removePrefix("doc:")) else openLab(it.removePrefix("lab:")); vm.consumeOpened() }
    }
    val sp = MediNestTheme.spacing

    Row(horizontalArrangement = Arrangement.spacedBy(sp.sm)) {
        if (vm.canUpload) MediNestButton(stringResource(R.string.upload_document), {
            picker.launch(arrayOf("application/pdf", "image/jpeg", "image/png", "image/webp"))
        }, icon = Icons.Filled.Add)
        if (vm.canUpload) MediNestButton(stringResource(R.string.take_photo), {
            val target = vm.newCameraUri(); cameraTarget = target; camera.launch(target)
        }, kind = ButtonKind.Secondary)
        if (vm.canEnterLabs) MediNestButton(stringResource(R.string.new_lab_report), { newLab = true }, kind = ButtonKind.Secondary)
    }
    if (vm.canUpload && vm.canEnterLabs) {
        MediNestButton(
            stringResource(if (scanning) R.string.scan_lab_reading else R.string.scan_lab), {
                if (!scanning) { scanError = null; val t = vm.newCameraUri(); scanTarget = t; scanCamera.launch(t) }
            }, Modifier.fillMaxWidth(), kind = ButtonKind.Ai, enabled = !scanning,
        )
        Text(stringResource(R.string.scan_lab_hint), style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)
        scanError?.let { Text(it, color = MediNestTheme.colors.critical) }
    }

    if (vm.canSeeLabs) {
        SectionHeading(stringResource(R.string.lab_reports))
        when (val l = labs) {
            LoadState.Loading -> SkeletonBlock()
            is LoadState.Error -> ErrorState(l.message)
            is LoadState.Ready -> if (l.value.isEmpty()) Text(stringResource(R.string.none_recorded), color = MediNestTheme.scheme.onSurfaceVariant)
            else l.value.forEach { r ->
                NeuCard(Modifier.fillMaxWidth(), onClick = { openLab(r.id) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${r.category.label} · ${r.reportDate.format(DAY)}", style = MediNestTheme.typography.titleSmall)
                            Text(r.labName ?: stringResource(R.string.lab_unspecified), style = MediNestTheme.typography.bodySmall)
                        }
                        StatusChip(
                            stringResource(if (r.status == LabReportStatus.VERIFIED) R.string.verified else R.string.status_draft),
                            if (r.status == LabReportStatus.VERIFIED) ClinicalStatus.Healthy else ClinicalStatus.FollowUp,
                        )
                    }
                }
            }
        }
    }

    if (vm.canView) {
        SectionHeading(stringResource(R.string.documents))
        com.medinest.professional.core.designsystem.component.GlassTextField(filter.query, { q -> vm.setFilter { copy(query = q) } }, Modifier.fillMaxWidth(),
            placeholder = { Text(stringResource(R.string.search_documents)) }, singleLine = true, shape = MediNestTheme.shapes.extraLarge)
        CategoryChips(filter.category, allowNone = true) { c -> vm.setFilter { copy(category = c) } }
        when (val d = docs) {
            LoadState.Loading -> SkeletonBlock()
            is LoadState.Error -> ErrorState(d.message)
            is LoadState.Ready -> if (d.value.isEmpty()) EmptyState(stringResource(R.string.no_documents), "")
            else d.value.forEach { doc ->
                NeuCard(Modifier.fillMaxWidth(), onClick = { openDocument(doc.id) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(doc.title, style = MediNestTheme.typography.titleSmall)
                            Text(
                                "${doc.category.label} · ${(doc.reportDate?.format(DAY)) ?: DATE_TIME.format(doc.uploadedAt)} · ${doc.uploadedByName ?: "—"}",
                                style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant,
                            )
                        }
                        ocrChip(doc.ocrStatus)
                    }
                }
            }
        }
    } else if (vm.canUpload) {
        Text(stringResource(R.string.upload_only_note), style = MediNestTheme.typography.bodySmall)
    }

    val scope = rememberCoroutineScope()
    picked?.let { uri ->
        var title by remember(uri) { mutableStateOf(vm.displayName(uri)?.substringBeforeLast('.') ?: "") }
        var category by remember(uri) { mutableStateOf<DocumentCategory?>(DocumentCategory.LAB_BLOOD) }
        var date by remember(uri) { mutableStateOf("") }
        var notes by remember(uri) { mutableStateOf("") }
        var error by remember(uri) { mutableStateOf<String?>(null) }
        var saving by remember(uri) { mutableStateOf(false) }
        GlassAlertDialog(
            onDismissRequest = { if (!saving) { picked = null; vm.clearCamera() } },
            title = { Text(stringResource(R.string.upload_document)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    FormField(stringResource(R.string.doc_title), title, { title = it })
                    CategoryChips(category, allowNone = false) { category = it }
                    DateField(stringResource(R.string.report_date_hint), date, { date = it })
                    FormField(stringResource(R.string.field_notes), notes, { notes = it })
                    Text(stringResource(R.string.upload_privacy_note), style = MediNestTheme.typography.labelSmall)
                    error?.let { Text(it, color = MediNestTheme.scheme.error) }
                }
            },
            confirmButton = {
                TextButton(enabled = !saving, onClick = {
                    val d = date.trim().takeIf { it.isNotEmpty() }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                    if (date.isNotBlank() && d == null) { error = "Use the format YYYY-MM-DD"; return@TextButton }
                    saving = true
                    scope.launch {
                        val e = vm.upload(uri, title, category ?: DocumentCategory.OTHER, d, notes)
                        saving = false
                        if (e == null) picked = null else error = e.message
                    }
                }) { Text(stringResource(if (saving) R.string.saving else R.string.save)) }
            },
            dismissButton = { TextButton(enabled = !saving, onClick = { picked = null; vm.clearCamera() }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (newLab) {
        var date by remember { mutableStateOf(LocalDate.now().toString()) }
        var lab by remember { mutableStateOf("") }
        var category by remember { mutableStateOf<DocumentCategory?>(DocumentCategory.LAB_BLOOD) }
        var error by remember { mutableStateOf<String?>(null) }
        GlassAlertDialog(
            onDismissRequest = { newLab = false },
            title = { Text(stringResource(R.string.new_lab_report)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    DateField(stringResource(R.string.report_date_hint), date, { date = it })
                    FormField(stringResource(R.string.lab_name), lab, { lab = it })
                    CategoryChips(category, allowNone = false) { category = it }
                    error?.let { Text(it, color = MediNestTheme.scheme.error) }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val d = runCatching { LocalDate.parse(date.trim()) }.getOrNull()
                    if (d == null) { error = "Use the format YYYY-MM-DD"; return@TextButton }
                    scope.launch { val e = vm.newLabReport(d, lab, category ?: DocumentCategory.OTHER); if (e == null) newLab = false else error = e.message }
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = { TextButton(onClick = { newLab = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
fun DocumentViewerScreen(openLab: (String) -> Unit, vm: DocumentViewerViewModel = hiltViewModel()) {
    val doc by vm.document.collectAsStateWithLifecycle()
    val content by vm.content.collectAsStateWithLifecycle()
    val text by vm.text.collectAsStateWithLifecycle()
    val notes by vm.annotations.collectAsStateWithLifecycle()
    val opened by vm.openedLab.collectAsStateWithLifecycle()
    LaunchedEffect(opened) { opened?.let { openLab(it); vm.consumeOpened() } }
    var showText by remember { mutableStateOf(false) }
    var newNote by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val sp = MediNestTheme.spacing

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(sp.screenPadding), verticalArrangement = Arrangement.spacedBy(sp.md)) {
        val d = (doc as? LoadState.Ready)?.value
        when {
            doc is LoadState.Loading -> SkeletonBlock()
            doc is LoadState.Error -> ErrorState((doc as LoadState.Error).message)
            d == null -> ErrorState(stringResource(R.string.document_not_found))
            else -> {
                GlassPanel(Modifier.fillMaxWidth()) {
                    Text(d.title, style = MediNestTheme.typography.headlineSmall)
                    Text("${d.category.label} · ${d.reportDate?.format(DAY) ?: "—"} · ${d.uploadedByName ?: "—"}", style = MediNestTheme.typography.bodySmall)
                    Text(stringResource(R.string.original_preserved, d.sha256.take(12)), style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)
                    Row(Modifier.padding(top = sp.sm), horizontalArrangement = Arrangement.spacedBy(sp.sm)) { ocrChip(d.ocrStatus) }
                }
                message?.let { ErrorState(it) }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(sp.sm)) {
                    if (vm.canEnterLabs) MediNestButton(stringResource(R.string.create_lab_from_doc), {
                        scope.launch { vm.createLabReport(d)?.let { message = it.message } }
                    })
                    if (d.ocrStatus == OcrStatus.FAILED && vm.canUpload) MediNestButton(stringResource(R.string.retry_extraction), { vm.retry() }, kind = ButtonKind.Secondary)
                    MediNestButton(stringResource(if (showText) R.string.hide_text else R.string.show_text), { showText = !showText }, kind = ButtonKind.Secondary)
                }

                if (showText) {
                    when (val t = text) {
                        LoadState.Loading -> SkeletonBlock()
                        is LoadState.Error -> ErrorState(t.message)
                        is LoadState.Ready -> if (t.value.isEmpty()) Text(stringResource(R.string.no_text_yet)) else t.value.forEach { pg ->
                            NeuCard(Modifier.fillMaxWidth()) {
                                Text(stringResource(R.string.page_n_method, pg.page, pg.method), style = MediNestTheme.typography.labelSmall)
                                Text(pg.text, style = MediNestTheme.clinicalType.document)
                            }
                        }
                    }
                    Text(stringResource(R.string.ocr_note), style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)
                }

                when (val c = content) {
                    DocumentViewerViewModel.Content.Loading -> SkeletonBlock()
                    is DocumentViewerViewModel.Content.Failed -> ErrorState(c.message)
                    is DocumentViewerViewModel.Content.Image -> ZoomableBitmap(c.bitmap)
                    is DocumentViewerViewModel.Content.Pdf -> (0 until c.pageCount).forEach { i -> PdfPageView(vm, i) }
                }

                SectionHeading(stringResource(R.string.annotations))
                if (vm.canAnnotate) {
                    FormField(stringResource(R.string.add_note), newNote, { newNote = it }, singleLine = false)
                    MediNestButton(stringResource(R.string.save), {
                        scope.launch { val e = vm.annotate(null, newNote); if (e == null) newNote = "" else message = e.message }
                    }, kind = ButtonKind.Secondary, enabled = newNote.isNotBlank())
                }
                (notes as? LoadState.Ready)?.value?.forEach { a ->
                    NeuCard(Modifier.fillMaxWidth()) {
                        Text(a.note, style = MediNestTheme.typography.bodyMedium)
                        Text("${DATE_TIME.format(a.at)} · ${a.byName ?: "—"}", style = MediNestTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun PdfPageView(vm: DocumentViewerViewModel, index: Int) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val px = with(LocalDensity.current) { maxWidth.roundToPx() }.coerceIn(600, 1600)
        var bmp by remember(index, px) { mutableStateOf<android.graphics.Bitmap?>(null) }
        LaunchedEffect(index, px) { bmp = vm.renderPage(index, px) }
        val b = bmp
        if (b == null) SkeletonBlock(Modifier.height(400.dp)) else ZoomableBitmap(b)
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ZoomableBitmap(bitmap: android.graphics.Bitmap) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }
    val state = rememberTransformableState { zoom, pan, _ ->
        scale = (scale * zoom).coerceIn(1f, 5f)
        offsetX = if (scale == 1f) 0f else offsetX + pan.x
        offsetY = if (scale == 1f) 0f else offsetY + pan.y
    }
    Box(Modifier.fillMaxWidth().clipToBounds().transformable(state, canPan = { scale > 1f })) {
        Image(
            bitmap.asImageBitmap(), contentDescription = null,
            modifier = Modifier.fillMaxWidth().aspectRatio(bitmap.width.toFloat() / bitmap.height)
                .graphicsLayer(scaleX = scale, scaleY = scale, translationX = offsetX, translationY = offsetY),
        )
    }
}
