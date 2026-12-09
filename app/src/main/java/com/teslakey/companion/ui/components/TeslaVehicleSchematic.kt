package com.teslakey.companion.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import com.teslakey.companion.R
import com.teslakey.companion.ble.VinUtils
import com.teslakey.companion.telemetry.FirebaseTelemetryPayload
import com.teslakey.companion.ui.theme.AmberWarning
import com.teslakey.companion.ui.theme.EmeraldNominal
import com.teslakey.companion.ui.theme.HairlineBorder
import com.teslakey.companion.ui.theme.ObsidianBackground
import com.teslakey.companion.ui.theme.SurfaceCard
import com.teslakey.companion.ui.theme.SurfaceElevated
import com.teslakey.companion.ui.theme.TeslaCrimson
import com.teslakey.companion.ui.theme.TextPrimary
import com.teslakey.companion.ui.theme.TextSecondary
import io.github.teslablecontrol.core.VehicleSnapshot

/**
 * Top-down Tesla vehicle status schematic matching the Obsidian & Crimson visual design:
 * shows lock state, frunk/trunk/doors/charge port state, 4 wheel TPMS pressures, and quick badges.
 */
@Composable
fun TeslaVehicleSchematicCard(
    vin: String,
    snapshot: VehicleSnapshot,
    telemetry: FirebaseTelemetryPayload?,
    locked: Boolean,
    frunkOpen: Boolean,
    trunkOpen: Boolean,
    chargePortOpen: Boolean,
    isAsleep: Boolean,
    modifier: Modifier = Modifier
) {
    val vinInfo = VinUtils.parseVinInfo(vin)
    val modelTitle = vinInfo?.modelName ?: "Tesla"
    val batteryPct = snapshot.batteryLevel ?: telemetry?.battery
    val rangeKm = telemetry?.rangeKm
    val isClimateOn = snapshot.isClimateOn == true
    val isCharging = snapshot.isCharging == true ||
        telemetry?.charging?.state.equals("Charging", ignoreCase = true)

    val closures = snapshot.closures
    val driverFrontDoorOpen = closures?.takeIf { it.hasDoorOpenDriverFront() }?.doorOpenDriverFront == true
    val passFrontDoorOpen = closures?.takeIf { it.hasDoorOpenPassengerFront() }?.doorOpenPassengerFront == true
    val driverRearDoorOpen = closures?.takeIf { it.hasDoorOpenDriverRear() }?.doorOpenDriverRear == true
    val passRearDoorOpen = closures?.takeIf { it.hasDoorOpenPassengerRear() }?.doorOpenPassengerRear == true

    val tires = telemetry?.tires

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = SurfaceCard,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, if (locked) HairlineBorder else TeslaCrimson.copy(alpha = 0.55f))
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Top status bar inside schematic card
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = modelTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = buildString {
                            append(if (locked) stringResource(R.string.lock_state_locked) else stringResource(R.string.lock_state_unlocked))
                            if (batteryPct != null) {
                                append(" · $batteryPct%")
                            } else {
                                append(" · —%")
                            }
                            if (rangeKm != null && rangeKm > 0) {
                                append(" · $rangeKm km")
                            }
                        },
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = if (locked) TextSecondary else TeslaCrimson
                    )
                }

                val statusColor = if (isAsleep) AmberWarning else EmeraldNominal
                Surface(
                    color = statusColor.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, statusColor.copy(alpha = 0.5f))
                ) {
                    Text(
                        text = stringResource(if (isAsleep) R.string.state_asleep else R.string.state_awake),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = statusColor,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            if (batteryPct != null) {
                val fillFraction = (batteryPct / 100f).coerceIn(0f, 1f)
                val barColor = when {
                    isCharging -> EmeraldNominal
                    batteryPct < 20 -> TeslaCrimson
                    else -> TextPrimary
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                ) {
                    Surface(
                        color = HairlineBorder,
                        shape = RoundedCornerShape(3.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {}
                    Surface(
                        color = barColor,
                        shape = RoundedCornerShape(3.dp),
                        modifier = Modifier
                            .fillMaxWidth(fillFraction)
                            .height(5.dp)
                    ) {}
                }
            }

            // Center Top-Down Car Schematic with flanking TPMS tire pressures
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(236.dp),
                contentAlignment = Alignment.Center
            ) {
                // Car canvas in the middle
                Canvas(
                    modifier = Modifier
                        .width(154.dp)
                        .height(228.dp)
                ) {
                    val w = size.width
                    val h = size.height
                    val bodyStroke = if (locked) Color(0xFF52525B) else TeslaCrimson

                    val bodyLeft = w * 0.19f
                    val bodyTop = h * 0.06f
                    val bodyW = w * 0.62f
                    val bodyH = h * 0.88f

                    // Four wheels
                    val wheelW = w * 0.065f
                    val wheelH = h * 0.12f
                    drawRoundRect(
                        color = Color(0xFF27272A),
                        topLeft = Offset(bodyLeft - wheelW * 0.72f, h * 0.18f),
                        size = Size(wheelW, wheelH),
                        cornerRadius = CornerRadius(6f, 6f)
                    )
                    drawRoundRect(
                        color = Color(0xFF27272A),
                        topLeft = Offset(bodyLeft + bodyW - wheelW * 0.28f, h * 0.18f),
                        size = Size(wheelW, wheelH),
                        cornerRadius = CornerRadius(6f, 6f)
                    )
                    drawRoundRect(
                        color = Color(0xFF27272A),
                        topLeft = Offset(bodyLeft - wheelW * 0.72f, h * 0.70f),
                        size = Size(wheelW, wheelH),
                        cornerRadius = CornerRadius(6f, 6f)
                    )
                    drawRoundRect(
                        color = Color(0xFF27272A),
                        topLeft = Offset(bodyLeft + bodyW - wheelW * 0.28f, h * 0.70f),
                        size = Size(wheelW, wheelH),
                        cornerRadius = CornerRadius(6f, 6f)
                    )

                    // Side mirrors
                    drawRoundRect(
                        color = bodyStroke,
                        topLeft = Offset(bodyLeft - w * 0.06f, h * 0.31f),
                        size = Size(w * 0.06f, h * 0.035f),
                        cornerRadius = CornerRadius(4f, 4f)
                    )
                    drawRoundRect(
                        color = bodyStroke,
                        topLeft = Offset(bodyLeft + bodyW, h * 0.31f),
                        size = Size(w * 0.06f, h * 0.035f),
                        cornerRadius = CornerRadius(4f, 4f)
                    )

                    // Vehicle chassis outline
                    drawRoundRect(
                        color = SurfaceElevated,
                        topLeft = Offset(bodyLeft, bodyTop),
                        size = Size(bodyW, bodyH),
                        cornerRadius = CornerRadius(w * 0.22f, w * 0.22f)
                    )
                    drawRoundRect(
                        color = bodyStroke,
                        topLeft = Offset(bodyLeft, bodyTop),
                        size = Size(bodyW, bodyH),
                        cornerRadius = CornerRadius(w * 0.22f, w * 0.22f),
                        style = Stroke(width = 3.5f)
                    )

                    // Frunk hood seam
                    val frunkPath = Path().apply {
                        moveTo(bodyLeft + bodyW * 0.12f, bodyTop + bodyH * 0.22f)
                        quadraticTo(
                            w * 0.5f,
                            bodyTop + bodyH * 0.17f,
                            bodyLeft + bodyW * 0.88f,
                            bodyTop + bodyH * 0.22f
                        )
                    }
                    drawPath(
                        path = frunkPath,
                        color = if (frunkOpen) TeslaCrimson else Color(0xFF3F3F46),
                        style = Stroke(width = if (frunkOpen) 4.5f else 2.2f, cap = StrokeCap.Round)
                    )

                    // Cabin roof glass
                    val roofPath = Path().apply {
                        moveTo(bodyLeft + bodyW * 0.14f, bodyTop + bodyH * 0.28f)
                        quadraticTo(
                            w * 0.5f,
                            bodyTop + bodyH * 0.23f,
                            bodyLeft + bodyW * 0.86f,
                            bodyTop + bodyH * 0.28f
                        )
                        lineTo(bodyLeft + bodyW * 0.82f, bodyTop + bodyH * 0.72f)
                        quadraticTo(
                            w * 0.5f,
                            bodyTop + bodyH * 0.77f,
                            bodyLeft + bodyW * 0.18f,
                            bodyTop + bodyH * 0.72f
                        )
                        close()
                    }
                    drawPath(path = roofPath, color = ObsidianBackground)
                    drawPath(
                        path = roofPath,
                        color = Color(0xFF27272A),
                        style = Stroke(width = 2.2f)
                    )

                    // Rear trunk seam
                    val trunkPath = Path().apply {
                        moveTo(bodyLeft + bodyW * 0.13f, bodyTop + bodyH * 0.79f)
                        quadraticTo(
                            w * 0.5f,
                            bodyTop + bodyH * 0.84f,
                            bodyLeft + bodyW * 0.87f,
                            bodyTop + bodyH * 0.79f
                        )
                    }
                    drawPath(
                        path = trunkPath,
                        color = if (trunkOpen) TeslaCrimson else Color(0xFF3F3F46),
                        style = Stroke(width = if (trunkOpen) 4.5f else 2.2f, cap = StrokeCap.Round)
                    )

                    // Door open indicators on body edges
                    if (driverFrontDoorOpen) {
                        drawLine(
                            color = TeslaCrimson,
                            start = Offset(bodyLeft, h * 0.35f),
                            end = Offset(bodyLeft - w * 0.11f, h * 0.46f),
                            strokeWidth = 4.5f,
                            cap = StrokeCap.Round
                        )
                    }
                    if (passFrontDoorOpen) {
                        drawLine(
                            color = TeslaCrimson,
                            start = Offset(bodyLeft + bodyW, h * 0.35f),
                            end = Offset(bodyLeft + bodyW + w * 0.11f, h * 0.46f),
                            strokeWidth = 4.5f,
                            cap = StrokeCap.Round
                        )
                    }
                    if (driverRearDoorOpen) {
                        drawLine(
                            color = TeslaCrimson,
                            start = Offset(bodyLeft, h * 0.52f),
                            end = Offset(bodyLeft - w * 0.11f, h * 0.63f),
                            strokeWidth = 4.5f,
                            cap = StrokeCap.Round
                        )
                    }
                    if (passRearDoorOpen) {
                        drawLine(
                            color = TeslaCrimson,
                            start = Offset(bodyLeft + bodyW, h * 0.52f),
                            end = Offset(bodyLeft + bodyW + w * 0.11f, h * 0.63f),
                            strokeWidth = 4.5f,
                            cap = StrokeCap.Round
                        )
                    }

                    // Charge port indicator (rear-left)
                    if (chargePortOpen || isCharging) {
                        drawCircle(
                            color = if (isCharging) EmeraldNominal else TeslaCrimson,
                            radius = 6f,
                            center = Offset(bodyLeft - 2f, h * 0.79f)
                        )
                    }

                    // Headlights
                    drawLine(
                        color = Color(0xFFE4E4E7),
                        start = Offset(bodyLeft + bodyW * 0.12f, bodyTop + bodyH * 0.03f),
                        end = Offset(bodyLeft + bodyW * 0.32f, bodyTop + bodyH * 0.015f),
                        strokeWidth = 4f,
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        color = Color(0xFFE4E4E7),
                        start = Offset(bodyLeft + bodyW * 0.68f, bodyTop + bodyH * 0.015f),
                        end = Offset(bodyLeft + bodyW * 0.88f, bodyTop + bodyH * 0.03f),
                        strokeWidth = 4f,
                        cap = StrokeCap.Round
                    )

                    // Taillights
                    drawLine(
                        color = TeslaCrimson,
                        start = Offset(bodyLeft + bodyW * 0.12f, bodyTop + bodyH * 0.97f),
                        end = Offset(bodyLeft + bodyW * 0.34f, bodyTop + bodyH * 0.985f),
                        strokeWidth = 4f,
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        color = TeslaCrimson,
                        start = Offset(bodyLeft + bodyW * 0.66f, bodyTop + bodyH * 0.985f),
                        end = Offset(bodyLeft + bodyW * 0.88f, bodyTop + bodyH * 0.97f),
                        strokeWidth = 4f,
                        cap = StrokeCap.Round
                    )
                }

                // Flanking Tire Pressures + Open Badges
                Column(
                    modifier = Modifier.fillMaxSize().padding(vertical = 38.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        TirePressureReadout(label = "FL", valueBar = tires?.fl)
                        TirePressureReadout(label = "FR", valueBar = tires?.fr)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        TirePressureReadout(label = "RL", valueBar = tires?.rl)
                        TirePressureReadout(label = "RR", valueBar = tires?.rr)
                    }
                }

                // Open hood / trunk callouts over the schematic ends
                if (frunkOpen) {
                    Surface(
                        color = TeslaCrimson.copy(alpha = 0.9f),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.align(Alignment.TopCenter).padding(top = 26.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.frunk_open_badge),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
                if (trunkOpen) {
                    Surface(
                        color = TeslaCrimson.copy(alpha = 0.9f),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 26.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.trunk_open_badge),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            // Bottom status strip (Climate, Charging)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val cabinStr = snapshot.insideTempCelsius?.let { String.format(Locale.US, "%.1f°C", it) }
                val targetStr = snapshot.driverTempSetting?.let { String.format(Locale.US, "%.1f°C", it) }
                MiniStatusTag(
                    text = if (isClimateOn) {
                        "${stringResource(R.string.short_climate)}: ${targetStr ?: cabinStr ?: stringResource(R.string.state_on)}"
                    } else if (cabinStr != null) {
                        "${stringResource(R.string.short_climate)}: $cabinStr"
                    } else {
                        "${stringResource(R.string.short_climate)}: ${stringResource(R.string.keeper_off)}"
                    },
                    highlighted = isClimateOn,
                    highlightColor = EmeraldNominal,
                    modifier = Modifier.weight(1f)
                )
                val limitStr = snapshot.chargeLimit?.let { "$it%" }
                MiniStatusTag(
                    text = if (isCharging) {
                        val kw = telemetry?.charging?.powerKw ?: 0.0
                        "${stringResource(R.string.short_charge)}: $kw kW"
                    } else if (chargePortOpen) {
                        "${stringResource(R.string.short_port)}: ${stringResource(R.string.state_open)}"
                    } else if (limitStr != null) {
                        "${stringResource(R.string.short_charge)}: $limitStr"
                    } else {
                        "${stringResource(R.string.short_charge)}: ${telemetry?.charging?.state ?: "—"}"
                    },
                    highlighted = isCharging || chargePortOpen,
                    highlightColor = if (isCharging) EmeraldNominal else TeslaCrimson,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun TirePressureReadout(label: String, valueBar: Double?) {
    val text = if (valueBar != null && valueBar > 0.1) "%.1f bar".format(valueBar) else "— bar"
    val lowPressure = valueBar != null && valueBar > 0.1 && valueBar < 2.5
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = label,
            fontSize = 10.sp,
            color = TextSecondary,
            fontFamily = FontFamily.Monospace
        )
        Text(
            text = text,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = FontFamily.Monospace,
            color = if (lowPressure) AmberWarning else TextPrimary
        )
    }
}

@Composable
private fun MiniStatusTag(
    text: String,
    highlighted: Boolean,
    highlightColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        color = if (highlighted) highlightColor.copy(alpha = 0.14f) else ObsidianBackground,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, if (highlighted) highlightColor.copy(alpha = 0.55f) else HairlineBorder)
    ) {
        Text(
            text = text,
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = if (highlighted) TextPrimary else TextSecondary,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
        )
    }
}
