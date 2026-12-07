package com.teslakey.companion.telemetry

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlin.math.roundToInt

/**
 * Maps TeslaMedia /api/tesla/data JSON (either normalized payload or wrapped Teslemetry response)
 * into [FirebaseTelemetryPayload].
 */
object TelemetryMapper {

    private const val MILES_TO_KM = 1.60934
    private const val PSI_TO_BAR = 0.0689476
    private val jsonParser = Json { ignoreUnknownKeys = true }

    fun isVehicleAsleep(rawJson: String): Boolean {
        val root = runCatching { jsonParser.parseToJsonElement(rawJson).jsonObject }.getOrNull()
            ?: return false
        val container = root["response"]?.jsonObject
            ?: root["data"]?.jsonObject
            ?: root
        val state = container["state"]?.jsonPrimitive?.content?.lowercase()
        val asleepFlag = container["asleep"]?.jsonPrimitive?.booleanOrNull == true
        return asleepFlag || state == "asleep" || state == "offline" || state == "sleeping"
    }

    fun mapToFirebasePayload(
        rawJson: String,
        nowEpochMs: Long = System.currentTimeMillis()
    ): FirebaseTelemetryPayload {
        val root = jsonParser.parseToJsonElement(rawJson).jsonObject
        val container = root["response"]?.jsonObject
            ?: root["data"]?.jsonObject
            ?: root["telemetry"]?.jsonObject
            ?: root

        // Support already-normalized server payload when charge_state is absent
        if (container["charge_state"] == null && container["battery"] != null) {
            val chargingObj = container["charging"]?.jsonObject ?: JsonObject(emptyMap())
            val tiresObj = container["tires"]?.jsonObject ?: JsonObject(emptyMap())
            return FirebaseTelemetryPayload(
                battery = container["battery"]?.jsonPrimitive?.intOrNull ?: 0,
                rangeKm = container["rangeKm"]?.jsonPrimitive?.intOrNull ?: 0,
                odometerKm = container["odometerKm"]?.jsonPrimitive?.intOrNull ?: 0,
                charging = ChargingTelemetry(
                    state = chargingObj["state"]?.jsonPrimitive?.content ?: "Disconnected",
                    powerKw = chargingObj["powerKw"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
                    minutesToFull = chargingObj["minutesToFull"]?.jsonPrimitive?.intOrNull ?: 0,
                    limit = chargingObj["limit"]?.jsonPrimitive?.intOrNull ?: 80
                ),
                insideTemp = container["insideTemp"]?.jsonPrimitive?.intOrNull ?: 0,
                outsideTemp = container["outsideTemp"]?.jsonPrimitive?.intOrNull ?: 0,
                locked = container["locked"]?.jsonPrimitive?.booleanOrNull ?: true,
                sentry = container["sentry"]?.jsonPrimitive?.booleanOrNull ?: false,
                tires = TirePressuresBar(
                    fl = normalizeBar(tiresObj["fl"]?.jsonPrimitive?.doubleOrNull ?: 0.0),
                    fr = normalizeBar(tiresObj["fr"]?.jsonPrimitive?.doubleOrNull ?: 0.0),
                    rl = normalizeBar(tiresObj["rl"]?.jsonPrimitive?.doubleOrNull ?: 0.0),
                    rr = normalizeBar(tiresObj["rr"]?.jsonPrimitive?.doubleOrNull ?: 0.0)
                ),
                software = container["software"]?.jsonPrimitive?.content ?: "unknown",
                updatedAt = container["updatedAt"]?.jsonPrimitive?.longOrNull ?: nowEpochMs
            )
        }

        val chargeState = container["charge_state"]?.jsonObject ?: JsonObject(emptyMap())
        val vehicleState = container["vehicle_state"]?.jsonObject ?: JsonObject(emptyMap())
        val climateState = container["climate_state"]?.jsonObject ?: JsonObject(emptyMap())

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
