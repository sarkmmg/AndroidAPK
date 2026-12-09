package com.teslakey.companion.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.teslakey.companion.R
import com.teslakey.companion.telemetry.FirebaseTelemetryPayload
import com.teslakey.companion.ui.theme.AmberWarning
import com.teslakey.companion.ui.theme.EmeraldNominal
import com.teslakey.companion.ui.theme.HairlineBorder
import com.teslakey.companion.ui.theme.SurfaceCard
import com.teslakey.companion.ui.theme.TeslaCrimson
import com.teslakey.companion.ui.theme.TextPrimary
import com.teslakey.companion.ui.theme.TextSecondary
import io.github.teslablecontrol.core.VehicleSnapshot
import kotlin.math.roundToInt

@Composable
fun TelemetryScreen(
    telemetry: FirebaseTelemetryPayload?,
    snapshot: VehicleSnapshot,
    isAsleep: Boolean,
    isSyncing: Boolean,
    errorMessage: String?,
    onSyncNow: (wake: Boolean) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text(
                    text = stringResource(R.string.telemetry_title),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = stringResource(R.string.ble_live_badge),
                    style = MaterialTheme.typography.labelSmall,
                    color = EmeraldNominal
                )
            }
            Button(
                onClick = { onSyncNow(false) },
                enabled = !isSyncing,
                colors = ButtonDefaults.buttonColors(containerColor = TeslaCrimson),
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                modifier = Modifier.height(40.dp)
            ) {
                if (isSyncing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = TextPrimary
                    )
                } else {
                    Text(
                        text = stringResource(R.string.poll_now),
                        maxLines = 1,
                        softWrap = false,
                        fontSize = 13.sp
                    )
                }
            }
        }

        if (isAsleep) {
            Surface(
                color = AmberWarning.copy(alpha = 0.14f),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, AmberWarning.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.sleep_backoff_notice),
                        color = TextPrimary,
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedButton(
                        onClick = { onSyncNow(true) },
                        enabled = !isSyncing,
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        modifier = Modifier.fillMaxWidth().height(38.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.wake_and_sync),
                            color = TextPrimary,
                            maxLines = 1,
                            softWrap = false,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }

        if (!errorMessage.isNullOrBlank()) {
            Surface(
                color = TeslaCrimson.copy(alpha = 0.14f),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, TeslaCrimson.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = errorMessage,
                    color = TextPrimary,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        if (telemetry != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                MetricTile(
                    label = stringResource(R.string.battery_label),
                    value = "${telemetry.battery}%",
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    label = stringResource(R.string.range_label),
                    value = "${telemetry.rangeKm} km",
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                MetricTile(
                    label = stringResource(R.string.cabin_temp_label),
                    value = "${telemetry.insideTemp}°C",
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    label = stringResource(R.string.outside_temp_label),
                    value = "${telemetry.outsideTemp}°C",
                    modifier = Modifier.weight(1f)
                )
            }

            snapshot.isClimateOn?.let { climateOn ->
                Surface(
                    color = SurfaceCard,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, HairlineBorder)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.climate_status_label),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                        val targetC = snapshot.driverTempSetting?.roundToInt()
                        val stateStr = stringResource(if (climateOn) R.string.state_on else R.string.state_off)
                        Text(
                            text = if (targetC != null) "$stateStr · $targetC°C" else stateStr,
                            fontFamily = FontFamily.Monospace,
                            color = if (climateOn) EmeraldNominal else TextSecondary,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }

            Surface(
                color = SurfaceCard,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, HairlineBorder)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.charging_label),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    Text(
                        text = "${telemetry.charging.state} · ${telemetry.charging.powerKw} kW · ${telemetry.charging.minutesToFull}m · ${telemetry.charging.limit}%",
                        fontFamily = FontFamily.Monospace,
                        color = TextSecondary,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }

            // Security & Closures (live from VCSEC BodyControllerState + ClosuresState)
            Surface(
                color = SurfaceCard,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, HairlineBorder)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.closures_status_label),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    val lockText = stringResource(
                        if (telemetry.locked) R.string.lock_state_locked else R.string.lock_state_unlocked
                    )
                    val frunkText = stringResource(
                        if (snapshot.isFrunkOpen == true) R.string.state_open else R.string.state_closed
                    )
                    val trunkText = stringResource(
                        if (snapshot.isTrunkOpen == true) R.string.state_open else R.string.state_closed
                    )
                    val chargePortText = stringResource(
                        if (snapshot.isChargePortOpen == true) R.string.state_open else R.string.state_closed
                    )
                    val windowsText = stringResource(
                        if (snapshot.areWindowsOpen == true) R.string.state_open else R.string.state_closed
                    )
                    val sentryText = stringResource(
                        if (telemetry.sentry) R.string.state_on else R.string.state_off
                    )
                    Text(
                        text = "$lockText · ${stringResource(R.string.sentry_label)}: $sentryText",
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextPrimary
                    )
                    Text(
                        text = "${stringResource(R.string.frunk_label)}: $frunkText · ${stringResource(R.string.trunk_label)}: $trunkText",
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    Text(
                        text = "${stringResource(R.string.charge_port_label)}: $chargePortText · ${stringResource(R.string.windows_label)}: $windowsText",
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }

            Surface(
                color = SurfaceCard,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, HairlineBorder)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = stringResource(R.string.tires_label),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("FL ${telemetry.tires.fl} bar", fontFamily = FontFamily.Monospace, color = TextPrimary)
                        Text("FR ${telemetry.tires.fr} bar", fontFamily = FontFamily.Monospace, color = TextPrimary)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("RL ${telemetry.tires.rl} bar", fontFamily = FontFamily.Monospace, color = TextPrimary)
                        Text("RR ${telemetry.tires.rr} bar", fontFamily = FontFamily.Monospace, color = TextPrimary)
                    }
                }
            }

            Surface(
                color = SurfaceCard,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, HairlineBorder)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "${stringResource(R.string.odometer_label)}: ${telemetry.odometerKm} km",
                        fontFamily = FontFamily.Monospace,
                        color = TextPrimary
                    )
                    Text(
                        text = "${stringResource(R.string.software_label)}: ${telemetry.software}",
                        fontFamily = FontFamily.Monospace,
                        color = TextSecondary
                    )
                }
            }
        }
    }
}

@Composable
private fun MetricTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        color = SurfaceCard,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, HairlineBorder)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(text = label, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            Text(
                text = value,
                style = MaterialTheme.typography.headlineMedium,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )
        }
    }
}
