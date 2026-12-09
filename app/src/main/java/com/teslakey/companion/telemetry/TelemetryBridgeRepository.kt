package com.teslakey.companion.telemetry

import com.teslakey.companion.data.BridgeConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.concurrent.TimeUnit

data class BridgeSyncResult(
    val success: Boolean,
    val isAsleep: Boolean = false,
    val payload: FirebaseTelemetryPayload? = null,
    val errorMessage: String? = null
)

data class FirebasePushResult(
    val success: Boolean,
    val uploadedAtMillis: Long = 0L,
    val errorMessage: String? = null
)

/**
 * Optional Firebase Realtime Database bridge for live BLE telemetry:
 * - Pushes direct BLE telemetry snapshots via REST PUT to <firebaseUrl>/vehicles/<VIN>/telemetry.json
 * - Reads remote telemetry snapshots via REST GET when configured and away from BLE range
 *
 * Works with zero Google OAuth login. Never logs Firebase auth tokens or secrets.
 */
class TelemetryBridgeRepository(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()
) {
    suspend fun pushBleTelemetryToFirebase(
        config: BridgeConfig,
        payload: FirebaseTelemetryPayload
    ): FirebasePushResult = withContext(Dispatchers.IO) {
        val endpoint = buildFirebaseTelemetryEndpoint(
            firebaseUrl = config.firebaseDatabaseUrl,
            vin = config.vin,
            vehicleId = config.vehicleId,
            authToken = config.firebaseAuthToken
        ) ?: return@withContext FirebasePushResult(
            success = false,
            errorMessage = "Firebase RTDB URL is not configured."
        )

        val jsonBody = TelemetryMapper.encodePayloadJson(payload)
        val request = Request.Builder()
            .url(endpoint)
            .put(jsonBody.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext FirebasePushResult(
                        success = false,
                        errorMessage = "Firebase upload HTTP ${response.code}"
                    )
                }
                FirebasePushResult(
                    success = true,
                    uploadedAtMillis = System.currentTimeMillis()
                )
            }
        } catch (_: Exception) {
            FirebasePushResult(
                success = false,
                errorMessage = "Network error uploading telemetry to Firebase"
            )
        }
    }

    suspend fun fetchFromFirebaseRtdb(config: BridgeConfig): BridgeSyncResult = withContext(Dispatchers.IO) {
        val endpoint = buildFirebaseTelemetryEndpoint(
            firebaseUrl = config.firebaseDatabaseUrl,
            vin = config.vin,
            vehicleId = config.vehicleId,
            authToken = config.firebaseAuthToken
        ) ?: return@withContext BridgeSyncResult(
            success = false,
            errorMessage = null
        )

        val request = Request.Builder()
            .url(endpoint)
            .get()
            .build()

        val rawBody = try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext BridgeSyncResult(
                        success = false,
                        errorMessage = "Firebase RTDB HTTP ${response.code}"
                    )
                }
                response.body?.string() ?: ""
            }
        } catch (_: Exception) {
            return@withContext BridgeSyncResult(
                success = false,
                errorMessage = "Network error reading Firebase RTDB"
            )
        }

        if (rawBody.isBlank() || rawBody.trim() == "null") {
            return@withContext BridgeSyncResult(success = true, payload = null)
        }

        if (TelemetryMapper.isVehicleAsleep(rawBody)) {
            return@withContext BridgeSyncResult(success = true, isAsleep = true)
        }

        val mapped = runCatching { TelemetryMapper.mapToFirebasePayload(rawBody) }.getOrElse {
            return@withContext BridgeSyncResult(
                success = false,
                errorMessage = "Failed to parse Firebase telemetry JSON"
            )
        }

        BridgeSyncResult(success = true, isAsleep = false, payload = mapped)
    }

    companion object {
        fun buildFirebaseTelemetryEndpoint(
            firebaseUrl: String,
            vin: String,
            vehicleId: String = "",
            authToken: String = ""
        ): String? {
            val cleanBase = firebaseUrl.trim().trimEnd('/')
            if (cleanBase.isEmpty() || !cleanBase.startsWith("https://")) return null

            val host = runCatching { URI(cleanBase).host.orEmpty() }.getOrDefault("")
            if (host.isEmpty()) return null

            val cleanPathBase = if (cleanBase.endsWith(".json", ignoreCase = true)) {
                cleanBase
            } else {
                val vehicleKey = vin.trim().uppercase(Locale.US)
                    .ifEmpty { vehicleId.trim().ifEmpty { "default" } }
                    .replace(Regex("[^A-Za-z0-9_-]"), "")
                "$cleanBase/vehicles/$vehicleKey/telemetry.json"
            }

            val token = authToken.trim()
            return if (token.isNotEmpty()) {
                val sep = if ('?' in cleanPathBase) '&' else '?'
                val encodedToken = URLEncoder.encode(token, StandardCharsets.UTF_8.name())
                "$cleanPathBase${sep}auth=$encodedToken"
            } else {
                cleanPathBase
            }
        }
    }
}
