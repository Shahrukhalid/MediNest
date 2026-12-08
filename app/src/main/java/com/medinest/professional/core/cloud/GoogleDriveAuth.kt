package com.medinest.professional.core.cloud

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Result of asking Google for a Drive access token. */
sealed interface DriveAuthStep {
    data class Token(val accessToken: String) : DriveAuthStep
    /** The user must pick an account or grant access first; launch this, then call [GoogleDriveAuth.tokenFrom]. */
    data class NeedsUser(val intent: PendingIntent) : DriveAuthStep
}

/**
 * Google authorization for the Drive `appDataFolder` only (AuthorizationClient, the replacement for the
 * deprecated Google Sign-In). Requires an Android OAuth client in Google Cloud for this package and signing SHA-1.
 * Tokens are short-lived and never stored: every Drive action asks for a fresh one.
 */
object GoogleDriveAuth {
    const val DRIVE_APPDATA_SCOPE = "https://www.googleapis.com/auth/drive.appdata"

    private fun request() = AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(DRIVE_APPDATA_SCOPE))).build()

    suspend fun authorize(context: Context): DriveAuthStep = suspendCancellableCoroutine { cont ->
        Identity.getAuthorizationClient(context).authorize(request())
            .addOnSuccessListener { r ->
                val pending = r.pendingIntent
                when {
                    r.hasResolution() && pending != null -> cont.resume(DriveAuthStep.NeedsUser(pending))
                    else -> r.accessToken?.let { cont.resume(DriveAuthStep.Token(it)) }
                        ?: cont.resumeWithException(DriveException("Google did not grant Drive access"))
                }
            }
            .addOnFailureListener { e -> cont.resumeWithException(DriveException(friendly(e))) }
    }

    fun tokenFrom(context: Context, data: Intent?): String {
        val r = Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(data)
        return r.accessToken ?: throw DriveException("Google did not grant Drive access")
    }

    private fun friendly(e: Exception): String {
        val m = e.message.orEmpty()
        return when {
            "DEVELOPER_ERROR" in m || m.startsWith("10:") -> "Google sign-in isn't set up for this build yet (OAuth client / SHA-1 missing)."
            "NETWORK" in m.uppercase() || m.startsWith("7:") -> "No internet connection."
            else -> "Google sign-in failed${if (m.isNotBlank()) ": $m" else ""}"
        }
    }
}
