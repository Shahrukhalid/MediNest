package com.medinest.professional.feature.staff

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.medinest.professional.R
import com.medinest.professional.core.data.PatientManagementRepository
import com.medinest.professional.core.designsystem.component.NeuCard
import com.medinest.professional.core.designsystem.component.toFormError
import com.medinest.professional.core.designsystem.theme.MediNestTheme
import com.medinest.professional.core.files.Images
import com.medinest.professional.core.model.Permission
import com.medinest.professional.core.security.SessionManager
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

@HiltViewModel
class ClinicLogoViewModel @Inject constructor(
    private val repo: PatientManagementRepository,
    sessions: SessionManager,
    @ApplicationContext private val context: Context,
) : ViewModel() {
    val canEdit = sessions.current()?.has(Permission.MANAGE_CLINIC) == true
    private val _logo = MutableStateFlow<Bitmap?>(null)
    val logo: StateFlow<Bitmap?> = _logo.asStateFlow()
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    init { load() }
    private fun load() = viewModelScope.launch { _logo.value = runCatching { repo.clinicLogo()?.let(Images::decode) }.getOrNull() }

    fun set(uri: Uri?) = viewModelScope.launch {
        _error.value = null
        try {
            val bytes = uri?.let { withContext(Dispatchers.IO) { Images.downscale(context, it, 512, Bitmap.CompressFormat.PNG) } }
            repo.setClinicLogo(bytes); load()
        } catch (e: CancellationException) { throw e } catch (e: Exception) { _error.value = e.toFormError().message }
    }
}

@Composable
fun ClinicLogoSection(vm: ClinicLogoViewModel = hiltViewModel()) {
    val logo by vm.logo.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) vm.set(uri) }
    NeuCard(Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.clinic_logo), style = MediNestTheme.typography.titleSmall)
        Row(verticalAlignment = Alignment.CenterVertically) {
            logo?.let { Image(it.asImageBitmap(), stringResource(R.string.clinic_logo), Modifier.size(72.dp)) }
                ?: Text(stringResource(R.string.no_logo), style = MediNestTheme.typography.bodySmall)
            if (vm.canEdit) {
                TextButton(onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) { Text(stringResource(R.string.choose_logo)) }
                if (logo != null) TextButton(onClick = { vm.set(null) }) { Text(stringResource(R.string.remove)) }
            }
        }
        error?.let { Text(it, color = MediNestTheme.scheme.error, style = MediNestTheme.typography.bodySmall) }
    }
}
