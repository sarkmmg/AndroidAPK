package com.teslakey.companion.telemetry

import android.net.Uri
import com.teslakey.companion.data.BridgeConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

data class BridgeSyncResult(
    val success: Boolean,
    val isAsleep: Boolean = false,
    val payload: FirebaseTelemetryPayload? = null,
    val errorMessage: String? = null
)

/**
 * Fetches vehicle telemetry exclusively through TeslaMedia's backend API:
 * - POST https://teslamedia.onrender.com/api/me/hello (session, config & consent; falls back to GET)
 * - GET https://teslamedia.onrender.com/api/tesla/data (server-side Teslemetry proxy)
 *
 * Security rules:
 * - NEVER connects directly to Firebase RTDB (rules are .read:false, .write:false).
 * - NEVER stores or sends a Teslemetry API token from the mobile client.
 * - Sends the user's Google OAuth access token ONLY to https://teslamedia.onrender.com/api/...
 * - NEVER logs Authorization headers or tokens.
 */
class TelemetryBridgeRepository(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()
) {
    suspend fun pollAndForward(config: BridgeConfig): BridgeSyncResult = withContext(Dispatchers.IO) {
        val token = config.googleAccessToken.trim()
        if (token.isEmpty()) {
            return@withContext BridgeSyncResult(
                success = false,
                errorMessage = "Sign in with Google first (Media or Settings tab) to authorize API access."
            )
        }

        val parsedBase = Uri.parse(config.serverBaseUrl)
        if (parsedBase.scheme != "https" || parsedBase.host != ALLOWED_API_HOST) {
            return@withContext BridgeSyncResult(
                success = false,
                errorMessage = "Invalid TeslaMedia API host."
            )
        }

        val baseUrl = "https://$ALLOWED_API_HOST"

        // 1. Verify session & consent via POST /api/me/hello (with GET fallback)
        val postHelloReq = Request.Builder()
            .url("$baseUrl/api/me/hello")
            .addHeader("Authorization", "Bearer $token")
            .post("{}".toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        try {
            var helloCode = client.newCall(postHelloReq).execute().use { it.code }
            if (helloCode == 404 || helloCode == 405) {
                val getHelloReq = Request.Builder()
                    .url("$baseUrl/api/me/hello")
                    .addHeader("Authorization", "Bearer $token")
                    .get()
                    .build()
                helloCode = client.newCall(getHelloReq).execute().use { it.code }
            }
            if (helloCode == 401 || helloCode == 403) {
                return@withContext BridgeSyncResult(
                    success = false,
                    errorMessage = "Google session expired or unauthorized (HTTP $helloCode). Sign in again."
                )
            }
            if (helloCode !in 200..299) {
                return@withContext BridgeSyncResult(
                    success = false,
                    errorMessage = "TeslaMedia /api/me/hello HTTP $helloCode"
                )
            }
        } catch (_: Exception) {
            return@withContext BridgeSyncResult(
                success = false,
                errorMessage = "Network error contacting TeslaMedia API"
            )
        }

        // 2. Fetch vehicle telemetry through server proxy (/api/tesla/data)
        val dataUriBuilder = Uri.parse("$baseUrl/api/tesla/data").buildUpon()
        if (config.vin.isNotBlank()) {
            dataUriBuilder.appendQueryParameter("vin", config.vin.trim().uppercase())
        }
        if (config.vehicleId.isNotBlank()) {
            dataUriBuilder.appendQueryParameter("vehicleId", config.vehicleId.trim())
        }

        val dataRequest = Request.Builder()
            .url(dataUriBuilder.build().toString())
            .addHeader("Authorization", "Bearer $token")
            .get()
            .build()

        val rawBody = try {
            client.newCall(dataRequest).execute().use { response ->
                if (response.code == 408) {
                    return@withContext BridgeSyncResult(success = true, isAsleep = true)
                }
                if (response.code == 401 || response.code == 403) {
                    return@withContext BridgeSyncResult(
                        success = false,
                        errorMessage = "Google session unauthorized (HTTP ${response.code})."
                    )
                }
                if (!response.isSuccessful) {
                    return@withContext BridgeSyncResult(
                        success = false,
                        errorMessage = "TeslaMedia /api/tesla/data HTTP ${response.code}"
                    )
                }
                response.body?.string() ?: ""
            }
        } catch (_: Exception) {
            return@withContext BridgeSyncResult(
                success = false,
                errorMessage = "Network error reading /api/tesla/data"
            )
        }

        if (rawBody.isBlank() || TelemetryMapper.isVehicleAsleep(rawBody)) {
            return@withContext BridgeSyncResult(success = true, isAsleep = true)
        }

        val mapped = runCatching { TelemetryMapper.mapToFirebasePayload(rawBody) }.getOrElse {
            return@withContext BridgeSyncResult(
                success = false,
                errorMessage = "Failed to parse vehicle telemetry response"
            )
        }

        BridgeSyncResult(success = true, isAsleep = false, payload = mapped)
    }

    companion object {
        private const val ALLOWED_API_HOST = "teslamedia.onrender.com"
    }
}
