package com.medinest.professional.core.designsystem.component

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.medinest.professional.R
import com.medinest.professional.core.designsystem.theme.MediNestTheme
import java.time.Instant
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

/** One choice in a searchable picker. [search] holds extra words that match (country names, abbreviations). */
data class PickerOption(val value: String, val title: String, val subtitle: String? = null, val search: String = "")

/** A read-only field that opens a searchable list; typing is never needed to pick a valid value. */
@Composable
fun SearchablePickerField(
    label: String,
    value: String,
    display: String,
    options: () -> List<PickerOption>,
    onPick: (String) -> Unit,
    modifier: Modifier = Modifier,
    error: String? = null,
    enabled: Boolean = true,
) {
    var open by remember { mutableStateOf(false) }
    Column(modifier) {
        NeuCard(Modifier.fillMaxWidth(), onClick = if (enabled) ({ open = true }) else null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(label, style = MediNestTheme.typography.labelMedium, color = MediNestTheme.scheme.onSurfaceVariant)
                    Text(display.ifBlank { stringResource(R.string.picker_choose) }, style = MediNestTheme.typography.bodyLarge)
                }
                Icon(Icons.Filled.ArrowDropDown, null, tint = MediNestTheme.scheme.onSurfaceVariant)
            }
        }
        error?.let { Text(it, style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.error, modifier = Modifier.padding(start = 12.dp, top = 4.dp)) }
    }
    if (open) {
        val all = remember { options() }
        var query by remember { mutableStateOf("") }
        val shown = remember(query) {
            val q = query.trim().lowercase(Locale.ROOT)
            if (q.isEmpty()) all else all.filter { o -> listOf(o.title, o.subtitle.orEmpty(), o.value, o.search).any { it.lowercase(Locale.ROOT).contains(q) } }
        }
        GlassAlertDialog(
            onDismissRequest = { open = false },
            title = { Text(label) },
            text = {
                Column {
                    FormField(stringResource(R.string.picker_search), query, { query = it })
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 380.dp).padding(top = 8.dp)) {
                        items(shown, key = { it.value }) { o ->
                            Row(
                                Modifier.fillMaxWidth().clickable(role = Role.Button) { onPick(o.value); open = false }.padding(vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(o.title, style = MediNestTheme.typography.bodyLarge, color = if (o.value == value) MediNestTheme.scheme.primary else MediNestTheme.scheme.onSurface)
                                    o.subtitle?.let { Text(it, style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant) }
                                }
                            }
                            HorizontalDivider(color = MediNestTheme.scheme.outlineVariant)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

object PickerData {
    /** Region time zones (no legacy aliases), labelled "Asia/Karachi" + "GMT+05:00 · Pakistan Time". */
    fun timeZones(): List<PickerOption> {
        val now = Instant.now()
        return ZoneId.getAvailableZoneIds()
            .filter { it.contains('/') && !it.startsWith("Etc/") && !it.startsWith("SystemV/") && it.first().isUpperCase() }
            .map { id ->
                val z = ZoneId.of(id)
                val off = z.rules.getOffset(now).id.let { if (it == "Z") "+00:00" else it }
                PickerOption(id, id.replace('_', ' '), "GMT$off · ${z.getDisplayName(TextStyle.FULL, Locale.getDefault())}", off)
            }
            .sortedWith(compareBy({ ZoneId.of(it.value).rules.getOffset(now).totalSeconds }, { it.title }))
    }

    /** ISO countries by display name. */
    fun countries(): List<PickerOption> = Locale.getISOCountries()
        .map { cc -> PickerOption(cc, Locale("", cc).getDisplayCountry(Locale.getDefault()).ifBlank { cc }, cc) }
        .sortedBy { it.title }

    fun countryName(cc: String?): String = cc?.takeIf { it.isNotBlank() }?.let { Locale("", it).getDisplayCountry(Locale.getDefault()) }.orEmpty()

    /** First time zone ICU lists for a country (e.g. PK → Asia/Karachi), or null. */
    fun zoneForCountry(cc: String): String? = runCatching { android.icu.util.TimeZone.getAvailableIDs(cc).firstOrNull { it.contains('/') } }.getOrNull()

    fun zoneLabel(id: String): String = runCatching {
        val z = ZoneId.of(id)
        val off = z.rules.getOffset(Instant.now()).id.let { if (it == "Z") "+00:00" else it }
        "${id.replace('_', ' ')} (GMT$off)"
    }.getOrDefault(id)
}

/** Time-zone field backed by the searchable list. */
@Composable
fun TimeZoneField(value: String, onPick: (String) -> Unit, modifier: Modifier = Modifier, error: String? = null, enabled: Boolean = true) =
    SearchablePickerField(stringResource(R.string.field_timezone), value, PickerData.zoneLabel(value), PickerData::timeZones, onPick, modifier, error, enabled)

/** Country field backed by the searchable list. */
@Composable
fun CountryField(value: String, onPick: (String) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) =
    SearchablePickerField(stringResource(R.string.field_country), value, PickerData.countryName(value), PickerData::countries, onPick, modifier, null, enabled)
