package com.medinest.professional.feature.settings

import kotlinx.coroutines.launch
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.medinest.professional.R
import com.medinest.professional.core.designsystem.component.ButtonKind
import com.medinest.professional.core.designsystem.component.GlassPanel
import com.medinest.professional.core.designsystem.component.MediNestButton
import com.medinest.professional.core.designsystem.component.NeuCard
import com.medinest.professional.core.designsystem.component.shimmerSweep
import com.medinest.professional.core.designsystem.component.staggeredEnter
import com.medinest.professional.core.designsystem.theme.BrandGradients
import com.medinest.professional.core.designsystem.theme.MediNestTheme

private const val WEBSITE = "https://nexonictechnologies.com/"
private const val EMAIL = "info@nexonictechnologies.com"
private const val NDM_PAGE = "https://nexonictechnologies.com/project/ndm/"
private const val NDM_DOWNLOAD = "https://github.com/nexonic-technologies/nexonic-download-manager/releases/latest"
private const val NDM_LATEST_API = "https://api.github.com/repos/nexonic-technologies/nexonic-download-manager/releases/latest"

/**
 * Finds the newest Android build of Nexonic Download Manager on GitHub and hands it to Android's download manager,
 * which shows progress and, when finished, a notification the user taps to install. Falls back to the releases page.
 */
private suspend fun downloadLatestNdm(context: android.content.Context): Boolean = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
    runCatching {
        val req = okhttp3.Request.Builder().url(NDM_LATEST_API).header("Accept", "application/vnd.github+json").build()
        val json = okhttp3.OkHttpClient().newCall(req).execute().use { r -> if (!r.isSuccessful) null else r.body?.string() } ?: return@runCatching false
        val rel = org.json.JSONObject(json)
        val assets = rel.optJSONArray("assets") ?: return@runCatching false
        val apks = (0 until assets.length()).map { assets.getJSONObject(it) }.filter { it.optString("name").endsWith(".apk", ignoreCase = true) }
        val pick = apks.firstOrNull { it.optString("name").contains("universal", true) } ?: apks.firstOrNull { it.optString("name").contains("arm64", true) } ?: apks.firstOrNull()
            ?: return@runCatching false
        val name = pick.getString("name").replace(Regex("[^A-Za-z0-9._ -]"), "_")
        val dm = context.getSystemService(android.app.DownloadManager::class.java)
        dm.enqueue(
            android.app.DownloadManager.Request(android.net.Uri.parse(pick.getString("browser_download_url")))
                .setTitle("Nexonic Download Manager ${rel.optString("tag_name")}")
                .setDescription("Tap when finished to install")
                .setMimeType("application/vnd.android.package-archive")
                .setNotificationVisibility(android.app.DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(android.os.Environment.DIRECTORY_DOWNLOADS, name),
        )
        true
    }.getOrDefault(false)
}

/** "Made by Nexonic Technologies" block on the About screen: company, website, contact and the NDM app. */
@Composable
fun NexonicSection(modifier: Modifier = Modifier) {
    val uri = LocalUriHandler.current
    val sp = MediNestTheme.spacing
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var ndmStatus by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
    var contactOpen by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(sp.md)) {
        // Brand header: gradient mark, name and a light sweep.
        Column(
            Modifier.fillMaxWidth().staggeredEnter(0)
                .background(Brush.linearGradient(BrandGradients.Background), MediNestTheme.shapes.large)
                .background(Brush.linearGradient(BrandGradients.Primary.map { it.copy(alpha = 0.28f) }), MediNestTheme.shapes.large)
                .border(1.dp, Brush.linearGradient(BrandGradients.Primary.map { it.copy(alpha = 0.6f) }), MediNestTheme.shapes.large)
                .shimmerSweep()
                .padding(sp.lg),
            verticalArrangement = Arrangement.spacedBy(sp.sm),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(sp.md)) {
                Box(Modifier.size(52.dp).background(Brush.linearGradient(BrandGradients.Primary), CircleShape), contentAlignment = Alignment.Center) {
                    Text("N", color = Color.White, style = MediNestTheme.typography.headlineSmall)
                }
                Column {
                    Text(stringResource(R.string.nexonic_made_by), style = MediNestTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.75f))
                    Text(stringResource(R.string.nexonic_name), style = MediNestTheme.typography.titleLarge, color = Color.White)
                }
            }
            Text(stringResource(R.string.nexonic_about), style = MediNestTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.85f))
            MediNestButton(stringResource(R.string.nexonic_visit), { uri.openUri(WEBSITE) }, Modifier.padding(top = sp.xs), icon = Icons.Filled.Home)
        }

        // Nexonic Download Manager
        NeuCard(Modifier.fillMaxWidth().staggeredEnter(1)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(sp.md)) {
                Box(Modifier.size(44.dp).background(Brush.linearGradient(BrandGradients.Accent), MediNestTheme.shapes.medium), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.KeyboardArrowDown, null, tint = Color.White)
                }
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.ndm_name), style = MediNestTheme.typography.titleMedium)
                    Text(stringResource(R.string.ndm_body), style = MediNestTheme.typography.bodySmall, color = MediNestTheme.scheme.onSurfaceVariant)
                }
            }
            Row(Modifier.padding(top = sp.sm), horizontalArrangement = Arrangement.spacedBy(sp.sm), verticalAlignment = Alignment.CenterVertically) {
                val starting = stringResource(R.string.ndm_downloading)
                MediNestButton(stringResource(R.string.ndm_download), {
                    ndmStatus = starting
                    scope.launch {
                        if (downloadLatestNdm(context)) ndmStatus = context.getString(R.string.ndm_download_started)
                        else { ndmStatus = null; uri.openUri(NDM_DOWNLOAD) }
                    }
                }, kind = ButtonKind.Ai, enabled = ndmStatus != starting)
                TextButton(onClick = { uri.openUri(NDM_PAGE) }) { Text(stringResource(R.string.ndm_learn_more)) }
            }
            ndmStatus?.let { Text(it, style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant) }
        }

        // Contact
        GlassPanel(Modifier.fillMaxWidth().staggeredEnter(2)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(sp.md)) {
                Icon(Icons.Filled.Email, null, tint = MediNestTheme.scheme.primary)
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.nexonic_contact), style = MediNestTheme.typography.labelMedium, color = MediNestTheme.scheme.onSurfaceVariant)
                    Text(EMAIL, style = MediNestTheme.typography.titleSmall)
                }
            }
            MediNestButton(stringResource(R.string.nexonic_send_message), { contactOpen = true }, Modifier.fillMaxWidth().padding(top = sp.sm), icon = Icons.Filled.Email)
            Text(stringResource(R.string.nexonic_copyright), style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant, modifier = Modifier.padding(top = sp.sm))
        }
    }
    if (contactOpen) ContactDialog(onDismiss = { contactOpen = false })
}

/** Small in-app contact form; "Send" opens the user's email app with the message ready to send to Nexonic. */
@Composable
private fun ContactDialog(onDismiss: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var name by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf("") }
    var topic by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf("Question") }
    var message by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf("") }
    var error by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
    val topics = listOf("Question", "Support", "Feedback", "Business")
    com.medinest.professional.core.designsystem.component.GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.nexonic_contact)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    topics.forEach { t -> com.medinest.professional.core.designsystem.component.FilterChip(topic == t, { topic = t }, { Text(t) }) }
                }
                com.medinest.professional.core.designsystem.component.FormField(stringResource(R.string.field_full_name), name, { name = it })
                com.medinest.professional.core.designsystem.component.FormField(stringResource(R.string.nexonic_message), message, { message = it; error = null }, singleLine = false, error = error)
                Text(stringResource(R.string.nexonic_message_hint), style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (message.isBlank()) { error = "Write your message"; return@TextButton }
                val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull()
                val body = message.trim() + "\n\n— " + name.ifBlank { "MediNest user" } + "\nMediNest " + (version ?: "") + " · Android " + android.os.Build.VERSION.RELEASE
                val intent = android.content.Intent(android.content.Intent.ACTION_SENDTO, android.net.Uri.parse("mailto:")).apply {
                    putExtra(android.content.Intent.EXTRA_EMAIL, arrayOf(EMAIL))
                    putExtra(android.content.Intent.EXTRA_SUBJECT, "MediNest $topic" + if (name.isNotBlank()) " from ${name.trim()}" else "")
                    putExtra(android.content.Intent.EXTRA_TEXT, body)
                }
                try { context.startActivity(android.content.Intent.createChooser(intent, context.getString(R.string.nexonic_send_message))); onDismiss() }
                catch (e: android.content.ActivityNotFoundException) { error = "No email app found. Write to $EMAIL" }
            }) { Text(stringResource(R.string.nexonic_send)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
