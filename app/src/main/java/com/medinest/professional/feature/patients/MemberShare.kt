package com.medinest.professional.feature.patients

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.medinest.professional.R
import java.io.File

/** Hands a password-protected member file to the share sheet (WhatsApp, email, Nearby Share, ...). */
object MemberShare {
    fun send(context: Context, file: File) {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".camera", file)
        val i = Intent(Intent.ACTION_SEND).setType("application/zip").putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_TEXT, context.getString(R.string.share_message)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(i, context.getString(R.string.share_send)))
    }
}
