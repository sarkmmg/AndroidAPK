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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AirlineSeatReclineNormal
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.Pets
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material.icons.rounded.Whatshot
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
import androidx.compose.runtime.mutableFloatStateOf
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
import com.teslakey.companion.telemetry.FirebaseTelemetryPayload
import com.teslakey.companion.ui.components.TeslaGridIconTile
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
fun ClimateScreen(
    vehicleSnapshot: VehicleSnapshot,
    telemetry: FirebaseTelemetryPayload?,
    activityStage: Stage?,
    onExecuteBleCommand: (String, Map<String, String>) -> Unit
) {
    val climate = vehicleSnapshot.climate
    val isClimateOn = vehicleSnapshot.isClimateOn == true
    val defrostOn = climate?.takeIf { it.hasIsFrontDefrosterOn() }?.isFrontDefrosterOn == true
    val wheelHeatOn = climate?.takeIf { it.hasSteeringWheelHeater() }?.steeringWheelHeater == true
    val leftSeatLvl = climate?.takeIf { it.hasSeatHeaterLeft() }?.seatHeaterLeft ?: 0
    val rightSeatLvl = climate?.takeIf { it.hasSeatHeaterRight() }?.seatHeaterRight ?: 0
    val activeKeeper = climate?.takeIf { it.hasClimateKeeperMode() }?.climateKeeperMode?.typeCase
    val liveTemp = vehicleSnapshot.driverTempSetting ?: 21.5f

    var targetTempC by rememberSaveable { mutableFloatStateOf(liveTemp) }

    LaunchedEffect(climate, vehicleSnapshot.driverTempSetting) {
        vehicleSnapshot.driverTempSetting?.let {
            targetTempC = ((it * 2f).roundToInt() / 2f).coerceIn(15f, 28f)
        }
    }

    val insideStr = vehicleSnapshot.insideTempCelsius?.let { String.format(Locale.US, "%.1f°C", it) }
        ?: telemetry?.insideTemp?.let { "$it°C" }
        ?: "—"
    val outsideStr = vehicleSnapshot.outsideTempCelsius?.let { String.format(Locale.US, "%.1f°C", it) }
        ?: telemetry?.outsideTemp?.let { "$it°C" }
        ?: "—"

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Cabin & Outside Temperatures
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                modifier = Modifier.weight(1f),
                color = SurfaceCard,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, if (isClimateOn) EmeraldNominal.copy(alpha = 0.45f) else HairlineBorder)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = stringResource(R.string.cabin_temp_label),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    Text(
                        text = insideStr,
                        style = MaterialTheme.typography.headlineMedium,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = if (isClimateOn) EmeraldNominal else TextPrimary
                    )
                }
            }
            Surface(
                modifier = Modifier.weight(1f),
                color = SurfaceCard,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, HairlineBorder)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = stringResource(R.string.outside_temp_label),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    Text(
                        text = outsideStr,
                        style = MaterialTheme.typography.headlineMedium,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                }
            }
        }

        // Power Toggle + Interactive Target Temperature Dial / Slider
        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, if (isClimateOn) EmeraldNominal.copy(alpha = 0.45f) else HairlineBorder)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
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
                            imageVector = Icons.Rounded.Thermostat,
                            contentDescription = null,
                            tint = if (isClimateOn) EmeraldNominal else TextSecondary
                        )
                        Text(
                            text = stringResource(R.string.target_temp_label),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                    }
                    Text(
                        text = String.format(Locale.US, "%.1f°C", targetTempC),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                }

                Slider(
                    value = targetTempC,
                    onValueChange = { raw ->
                        targetTempC = ((raw * 2f).roundToInt() / 2f).coerceIn(15f, 28f)
                    },
                    valueRange = 15f..28f,
                    steps = 25,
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
                        onClick = { targetTempC = (targetTempC - 0.5f).coerceAtLeast(15.0f) },
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(0.dp),
                        modifier = Modifier.size(46.dp)
                    ) {
                        Icon(Icons.Rounded.Remove, contentDescription = null, tint = TextPrimary)
                    }

                    Button(
                        onClick = {
                            val formatted = String.format(Locale.US, "%.1f", targetTempC)
                            onExecuteBleCommand(
                                "climate-set-temp",
                                mapOf("TEMP" to formatted, "PASSENGER_TEMP" to formatted)
                            )
                        },
                        enabled = activityStage == null,
                        colors = ButtonDefaults.buttonColors(containerColor = TeslaCrimson),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f).height(46.dp)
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
                        onClick = { targetTempC = (targetTempC + 0.5f).coerceAtMost(28.0f) },
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(0.dp),
                        modifier = Modifier.size(46.dp)
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, tint = TextPrimary)
                    }
                }

                // Iconic Power On / Off row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = { onExecuteBleCommand("climate-on", emptyMap()) },
                        enabled = activityStage == null,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isClimateOn) EmeraldNominal else SurfaceElevated
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f).height(46.dp)
                    ) {
                        Icon(
                            Icons.Rounded.AcUnit,
                            contentDescription = null,
                            tint = if (isClimateOn) ObsidianBackground else TextPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = stringResource(R.string.state_on),
                            color = if (isClimateOn) ObsidianBackground else TextPrimary,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = 6.dp)
                        )
                    }
                    OutlinedButton(
                        onClick = { onExecuteBleCommand("climate-off", emptyMap()) },
                        enabled = activityStage == null,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f).height(46.dp)
                    ) {
                        Icon(
                            Icons.Rounded.PowerSettingsNew,
                            contentDescription = null,
                            tint = TextPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = stringResource(R.string.state_off),
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = 6.dp)
                        )
                    }
                }
            }
        }

        // Defrost, Steering Wheel Heater & Front Seat Heaters
        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, HairlineBorder)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    TeslaGridIconTile(
                        label = stringResource(R.string.defrost_max),
                        active = defrostOn,
                        enabled = activityStage == null,
                        activeColor = TeslaCrimson,
                        onClick = {
                            onExecuteBleCommand(
                                "preconditioning-max",
                                mapOf("STATE" to if (defrostOn) "off" else "on")
                            )
                        },
                        modifier = Modifier.weight(1f)
                    ) { tint ->
                        Icon(Icons.Rounded.Whatshot, contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
                    }
                    TeslaGridIconTile(
                        label = stringResource(R.string.wheel_heater),
                        active = wheelHeatOn,
                        enabled = activityStage == null,
                        activeColor = TeslaCrimson,
                        onClick = {
                            onExecuteBleCommand(
                                "steering-wheel-heater",
                                mapOf("STATE" to if (wheelHeatOn) "off" else "on")
                            )
                        },
                        modifier = Modifier.weight(1f)
                    ) { tint ->
                        Icon(Icons.Rounded.Thermostat, contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SeatHeaterTile(
                        label = stringResource(R.string.seat_driver),
                        level = leftSeatLvl,
                        enabled = activityStage == null,
                        onClick = {
                            onExecuteBleCommand(
                                "seat-heater",
                                mapOf("SEAT" to "front-left", "LEVEL" to nextSeatLevel(leftSeatLvl))
                            )
                        },
                        modifier = Modifier.weight(1f)
                    )
                    SeatHeaterTile(
                        label = stringResource(R.string.seat_passenger),
                        level = rightSeatLvl,
                        enabled = activityStage == null,
                        onClick = {
                            onExecuteBleCommand(
                                "seat-heater",
                                mapOf("SEAT" to "front-right", "LEVEL" to nextSeatLevel(rightSeatLvl))
                            )
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Climate Keeper Modes (2x2 Icon Grid)
        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, HairlineBorder)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = stringResource(R.string.climate_keeper_label),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = TextSecondary
                )
                val modes = listOf(
                    KeeperSpec("off", R.string.keeper_off, Vehicle.ClimateState.ClimateKeeperMode.TypeCase.OFF, Icons.Rounded.PowerSettingsNew),
                    KeeperSpec("on", R.string.keeper_keep, Vehicle.ClimateState.ClimateKeeperMode.TypeCase.ON, Icons.Rounded.AcUnit),
                    KeeperSpec("dog", R.string.keeper_dog, Vehicle.ClimateState.ClimateKeeperMode.TypeCase.DOG, Icons.Rounded.Pets),
                    KeeperSpec("camp", R.string.keeper_camp, Vehicle.ClimateState.ClimateKeeperMode.TypeCase.PARTY, Icons.Rounded.NightsStay)
                )
                modes.chunked(2).forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        pair.forEach { spec ->
                            val selected = activeKeeper == spec.protoCase
                            TeslaGridIconTile(
                                label = stringResource(spec.labelRes),
                                active = selected,
                                enabled = activityStage == null,
                                activeColor = EmeraldNominal,
                                onClick = {
                                    onExecuteBleCommand("climate-keeper", mapOf("MODE" to spec.cmdMode))
                                },
                                modifier = Modifier.weight(1f)
                            ) { tint ->
                                Icon(spec.icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

private data class KeeperSpec(
    val cmdMode: String,
    val labelRes: Int,
    val protoCase: Vehicle.ClimateState.ClimateKeeperMode.TypeCase,
    val icon: androidx.compose.ui.graphics.vector.ImageVector
)

@Composable
private fun SeatHeaterTile(
    label: String,
    level: Int,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    TeslaGridIconTile(
        label = label,
        active = level > 0,
        enabled = enabled,
        activeColor = TeslaCrimson,
        onClick = onClick,
        modifier = modifier
    ) { tint ->
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.AirlineSeatReclineNormal,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(24.dp)
            )
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                repeat(3) { idx ->
                    val lit = level > idx
                    Surface(
                        modifier = Modifier.size(width = 10.dp, height = 4.dp),
                        shape = CircleShape,
                        color = if (lit) TeslaCrimson else HairlineBorder
                    ) {
                        Box(modifier = Modifier.fillMaxSize())
                    }
                }
            }
        }
    }
}

private fun nextSeatLevel(current: Int): String = when (current) {
    0 -> "low"
    1 -> "medium"
    2 -> "high"
    else -> "off"
}
