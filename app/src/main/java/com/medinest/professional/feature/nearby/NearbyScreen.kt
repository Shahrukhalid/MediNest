package com.medinest.professional.feature.nearby

import android.Manifest
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Place
import com.medinest.professional.core.designsystem.component.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.medinest.professional.R
import com.medinest.professional.core.data.NearbyRepository
import com.medinest.professional.core.designsystem.component.ButtonKind
import com.medinest.professional.core.designsystem.component.EmptyState
import com.medinest.professional.core.designsystem.component.ErrorState
import com.medinest.professional.core.designsystem.component.GlassPanel
import com.medinest.professional.core.designsystem.component.MediNestButton
import com.medinest.professional.core.designsystem.component.NeuCard
import com.medinest.professional.core.designsystem.component.PasswordField
import com.medinest.professional.core.designsystem.component.SectionHeading
import com.medinest.professional.core.designsystem.component.StatusChip
import com.medinest.professional.core.designsystem.component.ClinicalStatus
import com.medinest.professional.core.designsystem.component.staggeredEnter
import com.medinest.professional.core.designsystem.component.toFormError
import com.medinest.professional.core.designsystem.theme.MediNestTheme
import com.medinest.professional.core.network.NearbyPlace
import com.medinest.professional.core.network.PlaceKind
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface NearbyState {
    data object Idle : NearbyState
    data object Locating : NearbyState
    data object Searching : NearbyState
    data class Results(val places: List<NearbyPlace>) : NearbyState
    data class Error(val message: String) : NearbyState
}

@HiltViewModel
class NearbyViewModel @Inject constructor(private val repo: NearbyRepository) : ViewModel() {
    private val _state = MutableStateFlow<NearbyState>(NearbyState.Idle)
    val state: StateFlow<NearbyState> = _state.asStateFlow()
    private val _hasKey = MutableStateFlow(repo.hasKey())
    val hasKey: StateFlow<Boolean> = _hasKey.asStateFlow()
    val canManage = repo.canManage()
    fun masked() = repo.maskedKey()
    fun hasLocationPermission() = repo.hasLocationPermission()

    fun search(kind: PlaceKind, radiusKm: Int) = viewModelScope.launch {
        _state.value = NearbyState.Locating
        _state.value = try {
            val loc = repo.location() ?: throw IllegalStateException("Could not get this phone's location. Turn on location and try again.")
            _state.value = NearbyState.Searching
            NearbyState.Results(repo.search(loc.latitude, loc.longitude, radiusKm, kind))
        } catch (e: CancellationException) { throw e } catch (e: Exception) { NearbyState.Error(e.toFormError().message) }
    }

    fun saveKey(k: String) = viewModelScope.launch {
        try { repo.saveKey(k); _hasKey.value = true; _state.value = NearbyState.Idle }
        catch (e: CancellationException) { throw e } catch (e: Exception) { _state.value = NearbyState.Error(e.toFormError().message) }
    }

    fun deleteKey() = viewModelScope.launch {
        try { repo.deleteKey(); _hasKey.value = false; _state.value = NearbyState.Idle }
        catch (e: CancellationException) { throw e } catch (e: Exception) { _state.value = NearbyState.Error(e.toFormError().message) }
    }
}

/** Find nearby hospitals, pharmacies, doctors and labs around this phone, with call and directions. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NearbyScreen(vm: NearbyViewModel = hiltViewModel()) {
    val st by vm.state.collectAsStateWithLifecycle()
    val hasKey by vm.hasKey.collectAsStateWithLifecycle()
    var kind by rememberSaveable { mutableStateOf(PlaceKind.HOSPITAL) }
    var radius by rememberSaveable { mutableStateOf(5) }
    var keyInput by remember { mutableStateOf("") }
    var showKey by rememberSaveable { mutableStateOf(false) }
    val ctx = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        if (granted.values.any { it }) vm.search(kind, radius)
    }
    val sp = MediNestTheme.spacing

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(sp.screenPadding), verticalArrangement = Arrangement.spacedBy(sp.md)) {
        Text(stringResource(R.string.nearby_title), style = MediNestTheme.clinicalType.pageTitle)
        Text(stringResource(R.string.nearby_explain), style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)

        if (!hasKey) {
            GlassPanel(Modifier.fillMaxWidth()) {
                SectionHeading(stringResource(R.string.nearby_key_needed))
                Text(stringResource(if (vm.canManage) R.string.nearby_key_how else R.string.nearby_key_ask_admin), style = MediNestTheme.typography.bodySmall)
            }
        }

        if (hasKey) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(sp.xs)) {
                PlaceKind.entries.forEach { k -> FilterChip(kind == k, { kind = k }, { Text(stringResource(kindLabel(k))) }) }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(sp.xs)) {
                listOf(2, 5, 10, 25).forEach { r -> FilterChip(radius == r, { radius = r }, { Text("$r km") }) }
            }
            MediNestButton(stringResource(R.string.nearby_search), {
                if (vm.hasLocationPermission()) vm.search(kind, radius)
                else ask.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
            }, Modifier.fillMaxWidth(), icon = Icons.Filled.LocationOn, enabled = st !is NearbyState.Locating && st !is NearbyState.Searching)
        }

        when (val s = st) {
            NearbyState.Idle -> Unit
            NearbyState.Locating, NearbyState.Searching -> Radar(stringResource(if (s == NearbyState.Locating) R.string.nearby_locating else R.string.nearby_searching))
            is NearbyState.Error -> ErrorState(s.message)
            is NearbyState.Results -> {
                if (s.places.isEmpty()) EmptyState(stringResource(R.string.nearby_none_title), stringResource(R.string.nearby_none_body), icon = Icons.Filled.Place)
                s.places.forEachIndexed { i, p -> PlaceCard(p, Modifier.staggeredEnter(i.coerceAtMost(10)), ctx) }
                if (s.places.isNotEmpty()) GoogleMapsAttribution()
            }
        }

        if (vm.canManage) {
            TextButton(onClick = { showKey = !showKey }) { Text(stringResource(R.string.nearby_manage_key)) }
            if (showKey) GlassPanel(Modifier.fillMaxWidth()) {
                vm.masked()?.let { Text(stringResource(R.string.nearby_key_saved, it), style = MediNestTheme.typography.bodySmall) }
                PasswordField(stringResource(R.string.nearby_key_label), keyInput, { keyInput = it })
                Row(horizontalArrangement = Arrangement.spacedBy(sp.sm)) {
                    MediNestButton(stringResource(R.string.save), { vm.saveKey(keyInput); keyInput = "" }, Modifier.weight(1f), enabled = keyInput.length >= 30)
                    if (hasKey) MediNestButton(stringResource(R.string.remove), vm::deleteKey, Modifier.weight(1f), kind = ButtonKind.Critical)
                }
                Text(stringResource(R.string.nearby_key_billing), style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun PlaceCard(p: NearbyPlace, modifier: Modifier, ctx: android.content.Context) {
    NeuCard(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(p.name, style = MediNestTheme.typography.titleSmall)
                p.address?.let { Text(it, style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant) }
            }
            Text("%.1f km".format(p.distanceKm), style = MediNestTheme.typography.labelLarge, color = MediNestTheme.scheme.primary)
        }
        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            when (p.openNow) {
                true -> StatusChip(stringResource(R.string.nearby_open), ClinicalStatus.Healthy)
                false -> StatusChip(stringResource(R.string.nearby_closed), ClinicalStatus.FollowUp)
                null -> Unit
            }
            Box(Modifier.weight(1f))
            p.phone?.let { phone -> TextButton(onClick = { ctx.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + phone.filter { it.isDigit() || it == '+' }))) }) {
                Icon(Icons.Filled.Call, null, Modifier.size(18.dp)); Text(" " + stringResource(R.string.nearby_call))
            } }
            p.mapsUri?.let { uri -> TextButton(onClick = { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri))) }) {
                Icon(Icons.Filled.Place, null, Modifier.size(18.dp)); Text(" " + stringResource(R.string.nearby_directions))
            } }
        }
    }
}

/** Text attribution per Google's policy when results are shown without a Google map: "Google Maps", not translated. */
@Composable
private fun GoogleMapsAttribution() {
    Text(
        "Google Maps",
        Modifier.padding(start = 10.dp, top = 10.dp, bottom = 5.dp).semantics { contentDescription = "Google Maps" },
        fontFamily = FontFamily.SansSerif, fontSize = 12.sp,
        color = if (MediNestTheme.isDark) Color.White else Color(0xFF5E5E5E),
    )
}

/** Searching animation: rings expanding from a pin. Still with reduced motion. */
@Composable
private fun Radar(label: String) {
    val reduced = MediNestTheme.reducedMotion
    val t = rememberInfiniteTransition(label = "radar")
    val p by t.animateFloat(0f, 1f, infiniteRepeatable(tween(1600, easing = LinearEasing), RepeatMode.Restart), label = "p")
    val c = MediNestTheme.scheme.primary
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(Modifier.size(140.dp).semantics { contentDescription = label }) {
            val center = Offset(size.width / 2, size.height / 2)
            val maxR = size.minDimension / 2
            if (!reduced) for (k in 0..2) {
                val q = (p + k / 3f) % 1f
                drawCircle(c.copy(alpha = 0.45f * (1f - q)), maxR * q, center, style = Stroke(3.dp.toPx()))
            }
            drawCircle(c.copy(alpha = 0.18f), maxR * 0.22f, center)
            drawCircle(c, maxR * 0.1f, center)
        }
        Text(label, style = MediNestTheme.typography.bodyMedium, color = MediNestTheme.scheme.onSurfaceVariant)
    }
}

private fun kindLabel(k: PlaceKind) = when (k) {
    PlaceKind.HOSPITAL -> R.string.nearby_hospitals
    PlaceKind.PHARMACY -> R.string.nearby_pharmacies
    PlaceKind.DOCTOR -> R.string.nearby_doctors
    PlaceKind.LAB -> R.string.nearby_labs
}
