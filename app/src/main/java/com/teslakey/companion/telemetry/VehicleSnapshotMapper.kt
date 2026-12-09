package com.teslakey.companion.telemetry

import com.tesla.generated.carserver.vehicle.Vehicle
import io.github.teslablecontrol.core.VehicleSnapshot
import kotlin.math.roundToInt

/**
 * Converts a live offline BLE [VehicleSnapshot] (populated by StrajnarFilip/tesla-ble-control's
 * protocol engine) into [FirebaseTelemetryPayload] so TelemetryScreen renders live BLE vehicle
 * metrics seamlessly even without internet or TeslaMedia login.
 */
object VehicleSnapshotMapper {

    private const val MILES_TO_KM = 1.60934

    fun toTelemetryPayload(
        snapshot: VehicleSnapshot,
        fallback: FirebaseTelemetryPayload? = null,
        nowEpochMs: Long = System.currentTimeMillis()
    ): FirebaseTelemetryPayload? {
        val hasBleTelemetry = snapshot.charge != null ||
            snapshot.climate != null ||
            snapshot.tires != null ||
            snapshot.drive != null ||
            snapshot.closures != null ||
            snapshot.softwareUpdate != null
        if (!hasBleTelemetry) return fallback

        val charge = snapshot.charge
        val climate = snapshot.climate
        val tires = snapshot.tires
        val drive = snapshot.drive
        val software = snapshot.softwareUpdate

        val battery = snapshot.batteryLevel ?: fallback?.battery ?: 0
        val rangeKm = snapshot.rangeMiles?.let { (it * MILES_TO_KM).roundToInt() }
            ?: fallback?.rangeKm
            ?: 0

        val odometerKm = drive?.takeIf { it.hasOdometerInHundredthsOfAMile() }
            ?.let { ((it.odometerInHundredthsOfAMile / 100.0) * MILES_TO_KM).roundToInt() }
            ?: fallback?.odometerKm
            ?: 0

        val chargingStateStr = charge?.takeIf { it.hasChargingState() }?.chargingState?.typeCase?.let { type ->
            when (type) {
                Vehicle.ChargeState.ChargingState.TypeCase.CHARGING -> "Charging"
                Vehicle.ChargeState.ChargingState.TypeCase.STARTING -> "Starting"
                Vehicle.ChargeState.ChargingState.TypeCase.COMPLETE -> "Complete"
                Vehicle.ChargeState.ChargingState.TypeCase.STOPPED -> "Stopped"
                Vehicle.ChargeState.ChargingState.TypeCase.DISCONNECTED -> "Disconnected"
                Vehicle.ChargeState.ChargingState.TypeCase.NO_POWER -> "No Power"
                Vehicle.ChargeState.ChargingState.TypeCase.CALIBRATING -> "Calibrating"
                else -> "Unknown"
            }
        } ?: fallback?.charging?.state ?: "Disconnected"

        val powerKw = charge?.takeIf { it.hasChargerPower() }?.chargerPower?.toDouble()
            ?: fallback?.charging?.powerKw
            ?: 0.0

        val minutesToFull = when {
            charge != null && charge.hasMinutesToChargeLimit() -> charge.minutesToChargeLimit
            charge != null && charge.hasMinutesToFullCharge() -> charge.minutesToFullCharge
            else -> fallback?.charging?.minutesToFull ?: 0
        }

        val chargeLimit = snapshot.chargeLimit ?: fallback?.charging?.limit ?: 80

        val insideTemp = snapshot.insideTempCelsius?.roundToInt() ?: fallback?.insideTemp ?: 0
        val outsideTemp = snapshot.outsideTempCelsius?.roundToInt() ?: fallback?.outsideTemp ?: 0

        val tpmsFl = tires?.takeIf { it.hasTpmsPressureFl() }?.tpmsPressureFl?.toDouble()?.roundOneDecimal()
            ?: fallback?.tires?.fl
            ?: 0.0
        val tpmsFr = tires?.takeIf { it.hasTpmsPressureFr() }?.tpmsPressureFr?.toDouble()?.roundOneDecimal()
            ?: fallback?.tires?.fr
            ?: 0.0
        val tpmsRl = tires?.takeIf { it.hasTpmsPressureRl() }?.tpmsPressureRl?.toDouble()?.roundOneDecimal()
            ?: fallback?.tires?.rl
            ?: 0.0
        val tpmsRr = tires?.takeIf { it.hasTpmsPressureRr() }?.tpmsPressureRr?.toDouble()?.roundOneDecimal()
            ?: fallback?.tires?.rr
            ?: 0.0

        val swVersion = software?.takeIf { it.hasVersion() }?.version?.substringBefore(" ")?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: fallback?.software
            ?: "—"

        val latestAt = snapshot.categories.values.maxOfOrNull { it.atMillis }
            ?: snapshot.bodyUpdatedAtMillis
            ?: nowEpochMs

        return FirebaseTelemetryPayload(
            battery = battery,
            rangeKm = rangeKm,
            odometerKm = odometerKm,
            charging = ChargingTelemetry(
                state = chargingStateStr,
                powerKw = powerKw,
                minutesToFull = minutesToFull,
                limit = chargeLimit
            ),
            insideTemp = insideTemp,
            outsideTemp = outsideTemp,
            locked = snapshot.isLocked ?: fallback?.locked ?: true,
            sentry = snapshot.isSentryOn ?: fallback?.sentry ?: false,
            tires = TirePressuresBar(
                fl = tpmsFl,
                fr = tpmsFr,
                rl = tpmsRl,
                rr = tpmsRr
            ),
            software = swVersion,
            updatedAt = latestAt
        )
    }

    private fun Double.roundOneDecimal(): Double = (this * 10.0).roundToInt() / 10.0
}
