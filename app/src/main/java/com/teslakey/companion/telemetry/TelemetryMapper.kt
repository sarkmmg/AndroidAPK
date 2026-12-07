package com.teslakey.companion.telemetry

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.roundToInt

/**
 * Maps raw Teslemetry / Tessie vehicle_data JSON into the exact Firebase RTDB telemetry payload.
 * Conversions enforced:
 * - rangeKm: miles -> km (* 1.60934)
 * - odometerKm: miles -> km (* 1.60934)
 * - temperatures: Celsius (rounded Int)
 * - tires: bar (2 decimals; converts PSI -> bar if source value > 10.0)
 * - updatedAt: epoch milliseconds
 */
object TelemetryMapper {

    private const val MILES_TO_KM = 1.60934
    private const val PSI_TO_BAR = 0.0689476
    private val jsonParser = Json { ignoreUnknownKeys = true }

    fun isVehicleAsleep(rawJson: String): Boolean {
        val root = runCatching { jsonParser.parseToJsonElement(rawJson).jsonObject }.getOrNull()
            ?: return false
        val container = root["response"]?.jsonObject ?: root
        val state = container["state"]?.jsonPrimitive?.content?.lowercase() ?: return false
        return state == "asleep" || state == "offline"
    }

    fun mapToFirebasePayload(
        rawJson: String,
        nowEpochMs: Long = System.currentTimeMillis()
    ): FirebaseTelemetryPayload {
        val root = jsonParser.parseToJsonElement(rawJson).jsonObject
        val vehicle = root["response"]?.jsonObject ?: root

        val chargeState = vehicle["charge_state"]?.jsonObject ?: JsonObject(emptyMap())
        val vehicleState = vehicle["vehicle_state"]?.jsonObject ?: JsonObject(emptyMap())
        val climateState = vehicle["climate_state"]?.jsonObject ?: JsonObject(emptyMap())

        val battery = chargeState["battery_level"]?.jsonPrimitive?.intOrNull ?: 0
        val rangeMiles = chargeState["battery_range"]?.jsonPrimitive?.doubleOrNull ?: 0.0
        val odometerMiles = vehicleState["odometer"]?.jsonPrimitive?.doubleOrNull ?: 0.0

        val chargingState = chargeState["charging_state"]?.jsonPrimitive?.content ?: "Disconnected"
        val powerKw = chargeState["charger_power"]?.jsonPrimitive?.doubleOrNull ?: 0.0
        val minutesToFull = chargeState["minutes_to_full_charge"]?.jsonPrimitive?.intOrNull ?: 0
        val chargeLimit = chargeState["charge_limit_soc"]?.jsonPrimitive?.intOrNull ?: 80

        val insideTemp = (climateState["inside_temp"]?.jsonPrimitive?.doubleOrNull ?: 0.0).roundToInt()
        val outsideTemp = (climateState["outside_temp"]?.jsonPrimitive?.doubleOrNull ?: 0.0).roundToInt()
        val locked = vehicleState["locked"]?.jsonPrimitive?.booleanOrNull ?: true
        val sentry = vehicleState["sentry_mode"]?.jsonPrimitive?.booleanOrNull ?: false

        val fl = normalizeBar(vehicleState["tpms_pressure_fl"]?.jsonPrimitive?.doubleOrNull ?: 0.0)
        val fr = normalizeBar(vehicleState["tpms_pressure_fr"]?.jsonPrimitive?.doubleOrNull ?: 0.0)
        val rl = normalizeBar(vehicleState["tpms_pressure_rl"]?.jsonPrimitive?.doubleOrNull ?: 0.0)
        val rr = normalizeBar(vehicleState["tpms_pressure_rr"]?.jsonPrimitive?.doubleOrNull ?: 0.0)

        val rawVersion = vehicleState["car_version"]?.jsonPrimitive?.content ?: "unknown"
        val cleanSoftware = rawVersion.substringBefore(" ").trim()

        return FirebaseTelemetryPayload(
            battery = battery,
            rangeKm = (rangeMiles * MILES_TO_KM).roundToInt(),
            odometerKm = (odometerMiles * MILES_TO_KM).roundToInt(),
            charging = ChargingTelemetry(
                state = chargingState,
                powerKw = (powerKw * 10.0).roundToInt() / 10.0,
                minutesToFull = minutesToFull,
                limit = chargeLimit
            ),
            insideTemp = insideTemp,
            outsideTemp = outsideTemp,
            locked = locked,
            sentry = sentry,
            tires = TirePressuresBar(fl = fl, fr = fr, rl = rl, rr = rr),
            software = cleanSoftware,
            updatedAt = nowEpochMs
        )
    }

    fun encodePayloadJson(payload: FirebaseTelemetryPayload): String {
        return jsonParser.encodeToString(FirebaseTelemetryPayload.serializer(), payload)
    }

    private fun normalizeBar(value: Double): Double {
        val bar = if (value > 10.0) value * PSI_TO_BAR else value
        return (bar * 10.0).roundToInt() / 10.0
    }
}
