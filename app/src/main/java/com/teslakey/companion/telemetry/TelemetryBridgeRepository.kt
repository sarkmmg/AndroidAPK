package com.teslakey.companion.telemetry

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
 * Polls Teslemetry or Tessie without waking a sleeping vehicle, maps telemetry,
 * and PUTs JSON to {databaseUrl}/telemetry.json.
 *
 * Security: NEVER logs API tokens or database URLs.
 */
class TelemetryBridgeRepository(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()
) {
    suspend fun pollAndForward(config: BridgeConfig): BridgeSyncResult = withContext(Dispatchers.IO) {
        if (config.apiToken.isBlank() || config.vehicleId.isBlank()) {
            return@withContext BridgeSyncResult(
                success = false,
                errorMessage = "API token and Vehicle ID are required."
            )
        }

        val endpoint = when (config.provider) {
            TelemetryProvider.TESLEMETRY ->
                "https://api.teslemetry.com/api/1/vehicles/${config.vehicleId}/vehicle_data?wake=false"
            TelemetryProvider.TESSIE ->
                "https://api.tessie.com/${config.vehicleId}/state?use_cache=true"
        }

        val request = Request.Builder()
            .url(endpoint)
            .addHeader("Authorization", "Bearer ${config.apiToken}")
            .get()
            .build()

        val rawBody = try {
            client.newCall(request).execute().use { response ->
                if (response.code == 408) {
                    // Vehicle is asleep (HTTP 408 Request Timeout from Tesla Fleet / Teslemetry)
                    return@withContext BridgeSyncResult(success = true, isAsleep = true)
                }
                if (!response.isSuccessful) {
                    return@withContext BridgeSyncResult(
                        success = false,
                        errorMessage = "Telemetry API HTTP ${response.code}"
                    )
                }
                response.body?.string() ?: ""
            }
        } catch (e: Exception) {
            return@withContext BridgeSyncResult(
                success = false,
                errorMessage = "Network error while reading vehicle telemetry"
            )
        }

        if (rawBody.isBlank() || TelemetryMapper.isVehicleAsleep(rawBody)) {
            return@withContext BridgeSyncResult(success = true, isAsleep = true)
        }

        val mapped = runCatching { TelemetryMapper.mapToFirebasePayload(rawBody) }.getOrElse {
            return@withContext BridgeSyncResult(
                success = false,
                errorMessage = "Failed to parse vehicle telemetry payload"
            )
        }

        if (config.firebaseDatabaseUrl.isNotBlank()) {
            val putError = putToFirebaseRtdb(config.firebaseDatabaseUrl, mapped)
            if (putError != null) {
                return@withContext BridgeSyncResult(
                    success = false,
                    payload = mapped,
                    errorMessage = putError
                )
            }
        }

        BridgeSyncResult(success = true, isAsleep = false, payload = mapped)
    }

    private fun putToFirebaseRtdb(databaseUrl: String, payload: FirebaseTelemetryPayload): String? {
        val cleanUrl = databaseUrl.trim().trimEnd('/')
        if (!cleanUrl.startsWith("https://")) {
            return "Firebase RTDB URL must start with https://"
        }
        val jsonBody = TelemetryMapper.encodePayloadJson(payload)
        val request = Request.Builder()
            .url("$cleanUrl/telemetry.json")
            .put(jsonBody.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        return try {
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) null else "Firebase PUT failed (HTTP ${response.code})"
            }
        } catch (_: Exception) {
            "Firebase PUT network error"
        }
    }
}
