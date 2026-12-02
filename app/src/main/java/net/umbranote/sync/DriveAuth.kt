package net.umbranote.sync

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.tasks.await

/** Google Drive access via the Google Identity authorization API. */
object DriveAuth {
    /** Full Drive scope, so notes added from a computer into the folder are seen too. */
    private val scopes = listOf(Scope("https://www.googleapis.com/auth/drive"))

    sealed interface Outcome {
        data class Token(val token: String) : Outcome
        data class NeedsUser(val intent: PendingIntent) : Outcome
    }

    suspend fun authorize(context: Context): Outcome {
        val req = AuthorizationRequest.builder().setRequestedScopes(scopes).build()
        val res = Identity.getAuthorizationClient(context).authorize(req).await()
        return res.toOutcome()
    }

    fun fromIntent(context: Context, data: Intent?): String? =
        runCatching { Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(data).accessToken }.getOrNull()

    suspend fun clearToken(context: Context, token: String) {
        runCatching {
            Identity.getAuthorizationClient(context)
                .clearToken(ClearTokenRequest.builder().setToken(token).build()).await()
        }
    }

    private fun AuthorizationResult.toOutcome(): Outcome {
        val pi = pendingIntent
        return if (hasResolution() && pi != null) Outcome.NeedsUser(pi)
        else Outcome.Token(accessToken ?: error("No access token"))
    }
}
