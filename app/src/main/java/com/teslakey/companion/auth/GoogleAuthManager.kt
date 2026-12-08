package com.teslakey.companion.auth

import android.app.Activity
import android.content.Intent
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class GoogleUserProfile(
    val name: String = "",
    val email: String = "",
    val picture: String = ""
)

data class GoogleAuthSession(
    val accessToken: String = "",
    val expiresAt: Long = 0L,
    val user: GoogleUserProfile = GoogleUserProfile()
) {
    fun isValid(): Boolean = accessToken.isNotBlank() && System.currentTimeMillis() < expiresAt

    fun isNearExpiry(thresholdMs: Long = 5 * 60 * 1000L): Boolean {
        if (accessToken.isBlank()) return true
        if (expiresAt <= 0L) return false
        return System.currentTimeMillis() >= (expiresAt - thresholdMs)
    }

    fun toTeslaMediaJson(): String {
        val userObj = JSONObject()
            .put("name", user.name)
            .put("email", user.email)
            .put("picture", user.picture)
        return JSONObject()
            .put("accessToken", accessToken)
            .put("expiresAt", expiresAt)
            .put("user", userObj)
            .toString()
    }
}

/**
 * Native Google Sign-In & OAuth2 Authorization helper using Google Play Services AuthorizationClient.
 * Google OAuth blocks embedded WebViews, so this obtains the access token natively and formats
 * the session JSON expected by https://teslamedia.onrender.com in localStorage ("teslamedia_google_auth_v1").
 *
 * Security: NEVER logs access tokens.
 */
class GoogleAuthManager(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()
) {
    fun requestAuthorization(
        activity: Activity,
        resolutionLauncher: ActivityResultLauncher<IntentSenderRequest>?,
        onAuthorized: (AuthorizationResult) -> Unit,
        onError: (String) -> Unit
    ) {
        val request = AuthorizationRequest.builder()
            .setRequestedScopes(REQUESTED_SCOPES)
            .build()

        Identity.getAuthorizationClient(activity)
            .authorize(request)
            .addOnSuccessListener { result ->
                if (result.hasResolution()) {
                    val pendingIntent = result.pendingIntent
                    if (resolutionLauncher != null && pendingIntent != null) {
                        val intentSenderReq = IntentSenderRequest.Builder(pendingIntent.intentSender).build()
                        resolutionLauncher.launch(intentSenderReq)
                    } else if (resolutionLauncher != null) {
                        onError("Google sign-in resolution missing PendingIntent.")
                    }
                } else {
                    onAuthorized(result)
                }
            }
            .addOnFailureListener { exc ->
                onError(
                    "Google Sign-In failed (${exc.message ?: "check Android OAuth client + SHA-1 in Google Cloud"})."
                )
            }
    }

    fun extractResultFromIntent(activity: Activity, data: Intent?): AuthorizationResult? {
        return runCatching {
            Identity.getAuthorizationClient(activity).getAuthorizationResultFromIntent(data)
        }.getOrNull()
    }

    suspend fun completeSessionFromResult(result: AuthorizationResult): GoogleAuthSession? =
        withContext(Dispatchers.IO) {
            val token = result.accessToken?.trim().orEmpty()
            if (token.isEmpty()) return@withContext null

            val profile = fetchUserProfile(token)
            val expiresAt = System.currentTimeMillis() + DEFAULT_TOKEN_TTL_MS
            GoogleAuthSession(
                accessToken = token,
                expiresAt = expiresAt,
                user = profile
            )
        }

    private fun fetchUserProfile(accessToken: String): GoogleUserProfile {
        val req = Request.Builder()
            .url("https://www.googleapis.com/oauth2/v3/userinfo")
            .addHeader("Authorization", "Bearer $accessToken")
            .get()
            .build()
        return runCatching {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use GoogleUserProfile()
                val body = resp.body?.string().orEmpty()
                if (body.isBlank()) return@use GoogleUserProfile()
                val json = JSONObject(body)
                GoogleUserProfile(
                    name = json.optString("name", ""),
                    email = json.optString("email", ""),
                    picture = json.optString("picture", "")
                )
            }
        }.getOrDefault(GoogleUserProfile())
    }

    companion object {
        private const val DEFAULT_TOKEN_TTL_MS = 55 * 60 * 1000L
        private val REQUESTED_SCOPES = listOf(
            Scope("openid"),
            Scope("email"),
            Scope("profile"),
            Scope("https://www.googleapis.com/auth/youtube.readonly")
        )
    }
}
