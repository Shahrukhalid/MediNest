package com.medinest.professional.feature.patients

import com.medinest.professional.core.designsystem.component.staggeredEnter
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Search
import com.medinest.professional.core.designsystem.component.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.medinest.professional.R
import com.medinest.professional.core.designsystem.component.EmptyState
import com.medinest.professional.core.designsystem.component.ErrorState
import com.medinest.professional.core.designsystem.component.MediNestButton
import com.medinest.professional.core.designsystem.component.SkeletonBlock
import com.medinest.professional.core.designsystem.theme.MediNestTheme
import com.medinest.professional.core.model.AgeGroup
import com.medinest.professional.core.model.PatientSort
import com.medinest.professional.core.model.Sex

@Composable
fun PatientDirectoryScreen(
    openPatient: (String) -> Unit,
    registerPatient: () -> Unit,
    showAllergyBadges: Boolean,
    viewModel: PatientDirectoryViewModel = hiltViewModel(),
) {
    val filter by viewModel.filter.collectAsStateWithLifecycle()
    val results by viewModel.results.collectAsStateWithLifecycle()
    val s = MediNestTheme.spacing
    val today = viewModel.today()
    val personal = com.medinest.professional.core.designsystem.theme.LocalPersonalMode.current
    val receiveMsg by viewModel.receiveMessage.collectAsStateWithLifecycle()
    val received by viewModel.received.collectAsStateWithLifecycle()
    androidx.compose.runtime.LaunchedEffect(received) { received?.let { openPatient(it); viewModel.consumeReceived() } }
    var pickedShare by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<android.net.Uri?>(null) }
    val sharePicker = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { pickedShare = it }
    pickedShare?.let { uri ->
        ReceivePasswordDialog({ pw -> pickedShare = null; viewModel.receiveMember(uri, pw) }, { pickedShare = null })
    }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = s.screenPadding), verticalArrangement = Arrangement.spacedBy(s.md)) {
        item {
            Row(Modifier.fillMaxWidth().padding(top = s.screenPadding), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.nav_patients), style = MediNestTheme.clinicalType.pageTitle, modifier = Modifier.weight(1f))
                if (viewModel.canRegister) MediNestButton(stringResource(R.string.qa_add_patient), registerPatient, icon = Icons.Filled.Add)
            }
        }
        if (personal && viewModel.canRegister) item {
            com.medinest.professional.core.designsystem.component.MediNestButton(
                stringResource(R.string.share_receive), { sharePicker.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) },
                Modifier.fillMaxWidth(), kind = com.medinest.professional.core.designsystem.component.ButtonKind.Secondary,
            )
            receiveMsg?.let { Text(it, style = MediNestTheme.typography.bodySmall) }
        }
        item {
            com.medinest.professional.core.designsystem.component.GlassTextField(
                value = filter.query,
                onValueChange = { v -> viewModel.update { copy(query = v) } },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                placeholder = { Text(stringResource(R.string.search_patients_hint)) },
                singleLine = true,
                shape = MediNestTheme.shapes.extraLarge,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(s.sm)) {
                FilterChip(filter.ageGroup == AgeGroup.CHILD, { viewModel.update { copy(ageGroup = if (ageGroup == AgeGroup.CHILD) null else AgeGroup.CHILD) } }, { Text(stringResource(R.string.filter_children)) })
                FilterChip(filter.ageGroup == AgeGroup.ADULT, { viewModel.update { copy(ageGroup = if (ageGroup == AgeGroup.ADULT) null else AgeGroup.ADULT) } }, { Text(stringResource(R.string.filter_adults)) })
                listOf(Sex.FEMALE, Sex.MALE).forEach { x ->
                    FilterChip(filter.sex == x, { viewModel.update { copy(sex = if (sex == x) null else x) } }, { Text(sexLabel(x)) })
                }
            }
        }
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(s.sm), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.sort_by), style = MediNestTheme.clinicalType.fieldLabel)
                // Record numbers mean nothing at home, so that sort is clinic-only.
                PatientSort.entries.filter { !(com.medinest.professional.core.designsystem.theme.LocalPersonalMode.current && it == PatientSort.NUMBER) }.forEach { o ->
                    FilterChip(filter.sort == o, { viewModel.update { copy(sort = o) } }, {
                        Text(stringResource(when (o) { PatientSort.NAME -> R.string.sort_name; PatientSort.NEWEST -> R.string.sort_newest; PatientSort.NUMBER -> R.string.sort_number }))
                    })
                }
            }
        }
        when (val r = results) {
            LoadState.Loading -> items(3) { SkeletonBlock() }
            is LoadState.Error -> item { ErrorState(r.message) }
            is LoadState.Ready ->
                if (r.value.isEmpty()) item {
                    EmptyState(
                        stringResource(if (filter.query.isBlank()) R.string.patients_empty else R.string.patients_no_match),
                        stringResource(R.string.patients_empty_body),
                    )
                } else itemsIndexed(r.value, key = { _, it -> it.patient.id }) { i, p ->
                    // Rows glide into place when filters change and enter in a short stagger the first time.
                    androidx.compose.foundation.layout.Box(Modifier.animateItem().staggeredEnter(minOf(i, 8))) {
                        PatientCard(p, today, { openPatient(p.patient.id) }, showAllergyBadges)
                    }
                }
        }
        item { Spacer(Modifier.height(s.xl)) }
    }
}

/** Password for a member file shared from another phone (the sender tells it separately, never in the same message). */
@Composable
private fun ReceivePasswordDialog(onConfirm: (CharArray) -> Unit, onDismiss: () -> Unit) {
    var pw by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf("") }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.share_receive)) },
        text = {
            androidx.compose.foundation.layout.Column {
                Text(stringResource(R.string.share_receive_hint), style = MediNestTheme.typography.bodySmall)
                com.medinest.professional.core.designsystem.component.PasswordField(stringResource(R.string.share_password), pw, { pw = it })
            }
        },
        confirmButton = { androidx.compose.material3.TextButton({ onConfirm(pw.toCharArray()); pw = "" }, enabled = pw.isNotEmpty()) { Text(stringResource(R.string.share_open)) } },
        dismissButton = { androidx.compose.material3.TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
