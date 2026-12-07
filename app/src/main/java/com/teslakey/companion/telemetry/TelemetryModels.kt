package com.teslakey.companion.telemetry

import kotlinx.serialization.Serializable

enum class TelemetryProvider {
    TESLEMETRY,
    TESSIE
}

@Serializable
data class ChargingTelemetry(
    val state: String,
    val powerKw: Double,
    val minutesToFull: Int,
    val limit: Int
)

@Serializable
data class TirePressuresBar(
    val fl: Double,
    val fr: Double,
    val rl: Double,
    val rr: Double
)

/**
 * Exact Firebase Realtime Database JSON shape expected by TeslaMedia at:
 * PUT {databaseUrl}/telemetry.json
 */
@Serializable
data class FirebaseTelemetryPayload(
    val battery: Int,
    val rangeKm: Int,
    val odometerKm: Int,
    val charging: ChargingTelemetry,
    val insideTemp: Int,
    val outsideTemp: Int,
    val locked: Boolean,
    val sentry: Boolean,
    val tires: TirePressuresBar,
    val software: String,
    val updatedAt: Long
)
