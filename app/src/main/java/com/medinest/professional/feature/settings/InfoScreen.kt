package com.medinest.professional.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.medinest.professional.BuildConfig
import com.medinest.professional.R
import com.medinest.professional.core.designsystem.component.GlassPanel
import com.medinest.professional.core.designsystem.theme.MediNestTheme

/** About, privacy policy and terms. Policy and terms are templates the clinic must review with its own advisers. */
@Composable
fun InfoScreen(page: String) {
    val sp = MediNestTheme.spacing
    val (title, body) = when (page) {
        "privacy" -> R.string.privacy_title to R.string.privacy_body
        "terms" -> R.string.terms_title to R.string.terms_body
        else -> R.string.about_title to R.string.about_body
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(sp.screenPadding), verticalArrangement = Arrangement.spacedBy(sp.md)) {
        Text(stringResource(title), style = MediNestTheme.clinicalType.pageTitle)
        if (page == "about") GlassPanel(Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.app_full_name), style = MediNestTheme.typography.titleMedium)
            Text(stringResource(R.string.tagline), style = MediNestTheme.typography.bodySmall)
            Text(stringResource(R.string.about_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE), style = MediNestTheme.typography.labelSmall)
        }
        if (page != "about") Text(stringResource(R.string.template_notice), style = MediNestTheme.typography.labelSmall, color = MediNestTheme.scheme.error)
        Text(stringResource(body), style = MediNestTheme.clinicalType.document)
        if (page == "about") NexonicSection(Modifier.fillMaxWidth())
    }
}
