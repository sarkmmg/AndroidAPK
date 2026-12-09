package com.teslakey.companion.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tesla.generated.carserver.vehicle.Vehicle
import com.teslakey.companion.R
import com.teslakey.companion.ble.VehicleClosureState
import com.teslakey.companion.telemetry.FirebaseTelemetryPayload
import com.teslakey.companion.ui.components.ChargePortIcon
import com.teslakey.companion.ui.components.TeslaCircleIconButton
import com.teslakey.companion.ui.theme.EmeraldNominal
import com.teslakey.companion.ui.theme.HairlineBorder
import com.teslakey.companion.ui.theme.ObsidianBackground
import com.teslakey.companion.ui.theme.SurfaceCard
import com.teslakey.companion.ui.theme.SurfaceElevated
import com.teslakey.companion.ui.theme.TeslaCrimson
import com.teslakey.companion.ui.theme.TextPrimary
import com.teslakey.companion.ui.theme.TextSecondary
import io.github.teslablecontrol.core.Stage
import io.github.teslablecontrol.core.VehicleSnapshot
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun ChargingScreen(
    vehicleSnapshot: VehicleSnapshot,
    telemetry: FirebaseTelemetryPayload?,
    closureState: VehicleClosureState,
    activityStage: Stage?,
    onExecuteBleCommand: (String, Map<String, String>) -> Unit
) {
    val charge = vehicleSnapshot.charge
    val isCharging = vehicleSnapshot.isCharging == true ||
        telemetry?.charging?.state.equals("Charging", ignoreCase = true)
    val batteryPct = vehicleSnapshot.batteryLevel ?: telemetry?.battery
    val rangeKm = telemetry?.rangeKm
    val liveLimit = vehicleSnapshot.chargeLimit ?: telemetry?.charging?.limit ?: 80
    val maxAmps = charge?.takeIf { it.hasChargeCurrentRequestMax() && it.chargeCurrentRequestMax > 0 }
        ?.chargeCurrentRequestMax?.coerceIn(5, 80) ?: 48
    val liveAmps = when {
        charge != null && charge.hasChargingAmps() && charge.chargingAmps > 0 -> charge.chargingAmps
        charge != null && charge.hasChargeCurrentRequest() && charge.chargeCurrentRequest > 0 -> charge.chargeCurrentRequest
        charge != null && charge.hasChargerActualCurrent() && charge.chargerActualCurrent > 0 -> charge.chargerActualCurrent
        charge != null && charge.hasChargerPilotCurrent() && charge.chargerPilotCurrent > 0 -> charge.chargerPilotCurrent
        else -> 16
    }.coerceIn(5, maxAmps)

    val liveSchedMins = charge?.takeIf { it.hasScheduledChargingStartTimeMinutes() }
        ?.scheduledChargingStartTimeMinutes ?: (23 * 60)
    val isScheduled = charge?.takeIf { it.hasScheduledChargingPending() }?.scheduledChargingPending == true ||
        (charge?.takeIf { it.hasScheduledChargingMode() }?.scheduledChargingMode ==
            Vehicle.ChargeState.ScheduledChargingMode.ScheduledChargingModeStartAt)

    var chargeLimitPct by rememberSaveable { mutableIntStateOf(liveLimit) }
    var chargeAmps by rememberSaveable { mutableIntStateOf(liveAmps) }
    var scheduleHour by rememberSaveable { mutableIntStateOf((liveSchedMins / 60).coerceIn(0, 23)) }
    var scheduleMinute by rememberSaveable { mutableIntStateOf(((liveSchedMins % 60) / 15) * 15) }

    LaunchedEffect(charge, vehicleSnapshot.chargeLimit) {
        vehicleSnapshot.chargeLimit?.let { chargeLimitPct = it.coerceIn(50, 100) }
    }
    LaunchedEffect(charge) {
        val reported = when {
            charge != null && charge.hasChargingAmps() && charge.chargingAmps > 0 -> charge.chargingAmps
            charge != null && charge.hasChargeCurrentRequest() && charge.chargeCurrentRequest > 0 -> charge.chargeCurrentRequest
            charge != null && charge.hasChargerActualCurrent() && charge.chargerActualCurrent > 0 -> charge.chargerActualCurrent
            charge != null && charge.hasChargerPilotCurrent() && charge.chargerPilotCurrent > 0 -> charge.chargerPilotCurrent
            else -> null
        }
        if (reported != null) {
            chargeAmps = reported.coerceIn(5, maxAmps)
        }
        if (charge != null && charge.hasScheduledChargingStartTimeMinutes()) {
            val m = charge.scheduledChargingStartTimeMinutes
            scheduleHour = (m / 60).coerceIn(0, 23)
            scheduleMinute = ((m % 60) / 15) * 15
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Hero Battery Gauge & Live Electrical Readouts
        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, if (isCharging) EmeraldNominal.copy(alpha = 0.5f) else HairlineBorder)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (isCharging) Icons.Rounded.BatteryChargingFull else Icons.Rounded.Bolt,
                            contentDescription = null,
                            tint = if (isCharging) EmeraldNominal else TextPrimary,
                            modifier = Modifier.size(30.dp)
                        )
                        Column {
                            Text(
                                text = if (batteryPct != null) "$batteryPct%" else "—%",
                                style = MaterialTheme.typography.headlineMedium,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary
                            )
                            Text(
                                text = if (rangeKm != null && rangeKm > 0) "$rangeKm km" else "— km",
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                color = TextSecondary
                            )
                        }
                    }

                    val statusColor = if (isCharging) EmeraldNominal else TextSecondary
                    Surface(
                        color = statusColor.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, statusColor.copy(alpha = 0.45f))
                    ) {
                        Text(
                            text = telemetry?.charging?.state ?: "—",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = statusColor,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }

                // Visual SoC Bar
                val fillFraction = ((batteryPct ?: 0) / 100f).coerceIn(0f, 1f)
                Box(modifier = Modifier.fillMaxWidth().height(10.dp)) {
                    Surface(
                        color = HairlineBorder,
                        shape = RoundedCornerShape(5.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {}
                    Surface(
                        color = if (isCharging) EmeraldNominal else TextPrimary,
                        shape = RoundedCornerShape(5.dp),
                        modifier = Modifier.fillMaxWidth(fillFraction).height(10.dp)
                    ) {}
                }

                // 4 Electrical Telemetry Tiles
                val voltsStr = if (charge != null && charge.hasChargerVoltage()) "${charge.chargerVoltage}V" else "—V"
                val ampsReported = when {
                    charge != null && charge.hasChargerActualCurrent() -> "${charge.chargerActualCurrent}A"
                    charge != null && charge.hasChargingAmps() -> "${charge.chargingAmps}A"
                    charge != null && charge.hasChargeCurrentRequest() -> "${charge.chargeCurrentRequest}A"
                    else -> "—A"
                }
                val addedStr = if (charge != null && charge.hasChargeEnergyAdded()) {
                    String.format(Locale.US, "+%.1f kWh", charge.chargeEnergyAdded)
                } else "— kWh"
                val etaStr = telemetry?.charging?.minutesToFull?.takeIf { it > 0 }?.let { "${it}m" } ?: "—"

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ChargeMiniMetric(
                        label = stringResource(R.string.charging_stats_voltage),
                        value = voltsStr,
                        modifier = Modifier.weight(1f)
                    )
                    ChargeMiniMetric(
                        label = stringResource(R.string.charging_stats_current),
                        value = ampsReported,
                        modifier = Modifier.weight(1f)
                    )
                    ChargeMiniMetric(
                        label = stringResource(R.string.charging_stats_added),
                        value = addedStr,
                        modifier = Modifier.weight(1f)
                    )
                    ChargeMiniMetric(
                        label = stringResource(R.string.charging_stats_eta),
                        value = etaStr,
                        modifier = Modifier.weight(1f)
                    )
                }

                // Quick Iconic Actions: Start / Stop / Charge Port
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    TeslaCircleIconButton(
                        label = stringResource(R.string.state_on),
                        active = isCharging,
                        enabled = activityStage == null,
                        activeColor = EmeraldNominal,
                        onClick = { onExecuteBleCommand("charging-start", emptyMap()) },
                        modifier = Modifier.weight(1f)
                    ) { tint ->
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = tint, modifier = Modifier.size(26.dp))
                    }
                    TeslaCircleIconButton(
                        label = stringResource(R.string.state_off),
                        active = false,
                        enabled = activityStage == null,
                        onClick = { onExecuteBleCommand("charging-stop", emptyMap()) },
                        modifier = Modifier.weight(1f)
                    ) { tint ->
                        Icon(Icons.Rounded.Stop, contentDescription = null, tint = tint, modifier = Modifier.size(26.dp))
                    }
                    TeslaCircleIconButton(
                        label = stringResource(R.string.short_port),
                        active = closureState.chargePortOpen,
                        enabled = activityStage == null,
                        activeColor = TeslaCrimson,
                        onClick = {
                            val cmd = if (closureState.chargePortOpen) "charge-port-close" else "charge-port-open"
                            onExecuteBleCommand(cmd, emptyMap())
                        },
                        modifier = Modifier.weight(1f)
                    ) { tint ->
                        ChargePortIcon(tint = tint, modifier = Modifier.size(24.dp))
                    }
                }
            }
        }

        // Charge Limit Slider Card (50% - 100%)
        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, HairlineBorder)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.charge_limit_label),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    Text(
                        text = "$chargeLimitPct%",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                }
                Slider(
                    value = chargeLimitPct.toFloat(),
                    onValueChange = { chargeLimitPct = it.roundToInt().coerceIn(50, 100) },
                    valueRange = 50f..100f,
                    colors = SliderDefaults.colors(
                        thumbColor = TeslaCrimson,
                        activeTrackColor = TeslaCrimson,
                        inactiveTrackColor = HairlineBorder
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = { chargeLimitPct = (chargeLimitPct - 5).coerceAtLeast(50) },
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(0.dp),
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(Icons.Rounded.Remove, contentDescription = null, tint = TextPrimary)
                    }
                    Button(
                        onClick = {
                            onExecuteBleCommand("charging-set-limit", mapOf("PERCENT" to chargeLimitPct.toString()))
                        },
                        enabled = activityStage == null,
                        colors = ButtonDefaults.buttonColors(containerColor = TeslaCrimson),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f).height(44.dp)
                    ) {
                        Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text(
                            text = stringResource(R.string.apply_action),
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = 6.dp)
                        )
                    }
                    OutlinedButton(
                        onClick = { chargeLimitPct = (chargeLimitPct + 5).coerceAtMost(100) },
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(0.dp),
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, tint = TextPrimary)
                    }
                }
            }
        }

        // Charge Current (Amps) Slider Card
        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, HairlineBorder)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.charge_amps_label),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    Text(
                        text = "${chargeAmps}A",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = EmeraldNominal
                    )
                }
                Slider(
                    value = chargeAmps.toFloat(),
                    onValueChange = { chargeAmps = it.roundToInt().coerceIn(5, maxAmps) },
                    valueRange = 5f..maxAmps.toFloat(),
                    colors = SliderDefaults.colors(
                        thumbColor = EmeraldNominal,
                        activeTrackColor = EmeraldNominal,
                        inactiveTrackColor = HairlineBorder
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = { chargeAmps = (chargeAmps - 1).coerceAtLeast(5) },
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(0.dp),
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(Icons.Rounded.Remove, contentDescription = null, tint = TextPrimary)
                    }
                    Button(
                        onClick = {
                            onExecuteBleCommand("charging-set-amps", mapOf("AMPS" to chargeAmps.toString()))
                        },
                        enabled = activityStage == null,
                        colors = ButtonDefaults.buttonColors(containerColor = TeslaCrimson),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f).height(44.dp)
                    ) {
                        Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text(
                            text = stringResource(R.string.apply_action),
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = 6.dp)
                        )
                    }
                    OutlinedButton(
                        onClick = { chargeAmps = (chargeAmps + 1).coerceAtMost(maxAmps) },
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(0.dp),
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, tint = TextPrimary)
                    }
                }
            }
        }

        // Scheduled Charging Card
        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, if (isScheduled) EmeraldNominal.copy(alpha = 0.45f) else HairlineBorder)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Schedule,
                            contentDescription = null,
                            tint = if (isScheduled) EmeraldNominal else TextSecondary
                        )
                        Text(
                            text = stringResource(R.string.charge_schedule_label),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                    }
                    Text(
                        text = String.format(Locale.US, "%02d:%02d", scheduleHour, scheduleMinute),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isScheduled) EmeraldNominal else TextPrimary
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { scheduleHour = (scheduleHour + 23) % 24 },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        modifier = Modifier.weight(1f).height(40.dp)
                    ) {
                        Text("-1h", color = TextPrimary, fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = { scheduleHour = (scheduleHour + 1) % 24 },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        modifier = Modifier.weight(1f).height(40.dp)
                    ) {
                        Text("+1h", color = TextPrimary, fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = { scheduleMinute = (scheduleMinute + 15) % 60 },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        modifier = Modifier.weight(1f).height(40.dp)
                    ) {
                        Text("+15m", color = TextPrimary, fontSize = 12.sp)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = {
                            val timeStr = String.format(Locale.US, "%02d:%02d", scheduleHour, scheduleMinute)
                            onExecuteBleCommand("charging-schedule", mapOf("TIME" to timeStr))
                        },
                        enabled = activityStage == null,
                        colors = ButtonDefaults.buttonColors(containerColor = SurfaceElevated),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f).height(44.dp)
                    ) {
                        Icon(Icons.Rounded.Check, contentDescription = null, tint = EmeraldNominal, modifier = Modifier.size(18.dp))
                        Text(
                            text = stringResource(R.string.apply_action),
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = 6.dp)
                        )
                    }
                    OutlinedButton(
                        onClick = { onExecuteBleCommand("charging-schedule-cancel", emptyMap()) },
                        enabled = activityStage == null,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f).height(44.dp)
                    ) {
                        Icon(Icons.Rounded.Cancel, contentDescription = null, tint = TeslaCrimson, modifier = Modifier.size(18.dp))
                        Text(
                            text = stringResource(R.string.charge_schedule_cancel),
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = 6.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChargeMiniMetric(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        color = ObsidianBackground,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, HairlineBorder)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = value,
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = label,
                fontSize = 9.sp,
                color = TextSecondary,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
