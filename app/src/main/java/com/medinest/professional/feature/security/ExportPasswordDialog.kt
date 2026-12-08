package com.medinest.professional.feature.security

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.medinest.professional.R
import com.medinest.professional.core.designsystem.component.GlassAlertDialog
import com.medinest.professional.core.designsystem.component.PasswordField
import com.medinest.professional.core.designsystem.theme.MediNestTheme
import com.medinest.professional.core.security.BackupCrypto

/**
 * Asks for the password that protects an export. Uses the same strength rule as encrypted backups.
 * [onConfirm] receives a fresh CharArray that the caller must clear after use.
 */
@Composable
fun ExportPasswordDialog(onConfirm: (CharArray) -> Unit, onDismiss: () -> Unit) {
    var pw by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    GlassAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.export_password_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(MediNestTheme.spacing.sm)) {
                Text(stringResource(R.string.export_password_body), style = MediNestTheme.typography.bodySmall)
                PasswordField(stringResource(R.string.backup_password), pw, { pw = it; error = null })
                PasswordField(stringResource(R.string.field_confirm_password), confirm, { confirm = it; error = null }, error = error)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val chars = pw.toCharArray()
                error = BackupCrypto.validatePassword(chars) ?: if (pw != confirm) "Passwords do not match" else null
                if (error != null) chars.fill('\u0000') else { pw = ""; confirm = ""; onConfirm(chars) }
            }) { Text(stringResource(R.string.confirm)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
