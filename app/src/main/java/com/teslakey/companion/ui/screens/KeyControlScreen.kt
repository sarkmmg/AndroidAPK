package com.teslakey.companion.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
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
import com.teslakey.companion.ble.BleConnectionState
import com.teslakey.companion.ble.DiscoveredTesla
import com.teslakey.companion.ble.EnrollmentState
import com.teslakey.companion.ble.VehicleClosureState
import com.teslakey.companion.ble.VinUtils
import com.teslakey.companion.data.LocaleHelper
import com.teslakey.companion.telemetry.FirebaseTelemetryPayload
import com.teslakey.companion.ui.components.TeslaVehicleSchematicCard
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
fun KeyControlScreen(
    vin: String,
    onVinChange: (String) -> Unit,
    hasRequiredPermissions: Boolean,
    isBluetoothEnabled: Boolean,
    isLocationEnabled: Boolean,
    connectionState: BleConnectionState,
    discoveredCars: List<DiscoveredTesla>,
    enrollmentState: EnrollmentState,
    closureState: VehicleClosureState,
    activityStage: Stage?,
    vehicleSnapshot: VehicleSnapshot,
    telemetry: FirebaseTelemetryPayload?,
    passivePhoneKeyEnabled: Boolean,
    lastError: String?,
    currentRssi: Int?,
    proximityStatus: String?,
    sessionReady: Boolean,
    isVehicleConfirmed: Boolean,
    currentLanguage: String,
    onChangeLanguage: (String) -> Unit,
    onRequestPermissions: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onOpenLocationSettings: () -> Unit,
    onEnableBluetooth: () -> Unit,
    onStartScan: () -> Unit,
    onStopScan: () -> Unit,
    onConnectCar: (DiscoveredTesla) -> Unit,
    onConfirmAndPairCar: (DiscoveredTesla) -> Unit,
    onConnectByMac: (String) -> Unit,
    onDisconnect: () -> Unit,
    onRefreshSession: () -> Unit,
    onEnrollKey: () -> Unit,
    onLock: () -> Unit,
    onUnlockWithBiometric: () -> Unit,
    onTrunkWithBiometric: () -> Unit,
    onFrunkWithBiometric: () -> Unit,
    onWakeVehicle: () -> Unit,
    onExecuteBleCommand: (String, Map<String, String>) -> Unit,
    onTogglePassivePhoneKey: (Boolean) -> Unit
) {
    val vinInfo = VinUtils.parseVinInfo(vin)
    val isBleSupported = vinInfo?.isBlePhoneKeySupported != false
    val usesWirelessChargerNfc = vinInfo?.usesWirelessChargerNfc == true
    val expectedBleName = if (VinUtils.isValidVin(vin) && isBleSupported) VinUtils.vinToBleLocalName(vin) else null
    val hasMatchedDiscoveredCar = expectedBleName != null &&
        discoveredCars.any { it.localName.equals(expectedBleName, ignoreCase = true) }
    var selectedDeviceAddress by rememberSaveable { mutableStateOf<String?>(null) }
    var macInput by rememberSaveable { mutableStateOf("") }
    var showMacConnect by rememberSaveable { mutableStateOf(false) }

    val climate = vehicleSnapshot.climate
    val charge = vehicleSnapshot.charge
    val liveTemp = vehicleSnapshot.driverTempSetting ?: 21.5f
    val liveLimit = vehicleSnapshot.chargeLimit ?: telemetry?.charging?.limit ?: 80
    val liveAmps = when {
        charge != null && charge.hasChargingAmps() -> charge.chargingAmps
        charge != null && charge.hasChargeCurrentRequest() -> charge.chargeCurrentRequest
        else -> 16
    }.coerceIn(5, 48)
    val maxAmps = charge?.takeIf { it.hasChargeCurrentRequestMax() }?.chargeCurrentRequestMax?.coerceIn(5, 80) ?: 48
    val liveSchedMins = charge?.takeIf { it.hasScheduledChargingStartTimeMinutes() }?.scheduledChargingStartTimeMinutes ?: (23 * 60)

    var targetTempC by rememberSaveable { mutableFloatStateOf(liveTemp) }
    var chargeLimitPct by rememberSaveable { mutableIntStateOf(liveLimit) }
    var chargeAmps by rememberSaveable { mutableIntStateOf(liveAmps) }
    var scheduleHour by rememberSaveable { mutableIntStateOf((liveSchedMins / 60).coerceIn(0, 23)) }
    var scheduleMinute by rememberSaveable { mutableIntStateOf(((liveSchedMins % 60) / 15) * 15) }

    LaunchedEffect(vehicleSnapshot.driverTempSetting) {
        vehicleSnapshot.driverTempSetting?.let {
            targetTempC = ((it * 2f).roundToInt() / 2f).coerceIn(15f, 28f)
        }
    }
    LaunchedEffect(vehicleSnapshot.chargeLimit) {
        vehicleSnapshot.chargeLimit?.let { chargeLimitPct = it.coerceIn(50, 100) }
    }
    LaunchedEffect(charge?.chargingAmps, charge?.chargeCurrentRequest) {
        val reported = when {
            charge != null && charge.hasChargingAmps() -> charge.chargingAmps
            charge != null && charge.hasChargeCurrentRequest() -> charge.chargeCurrentRequest
            else -> null
        }
        if (reported != null && reported > 0) {
            chargeAmps = reported.coerceIn(5, maxAmps)
        }
    }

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
            Text(
                text = stringResource(R.string.key_title),
                style = MaterialTheme.typography.titleLarge,
                fontSize = 17.sp,
                lineHeight = 22.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
                modifier = Modifier.weight(1f).padding(end = 8.dp)
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(
                    selected = currentLanguage == LocaleHelper.LANG_KA,
                    onClick = { onChangeLanguage(LocaleHelper.LANG_KA) },
                    label = { Text("ქარ", maxLines = 1, softWrap = false) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = TeslaCrimson.copy(alpha = 0.22f),
                        selectedLabelColor = TextPrimary
                    )
                )
                FilterChip(
                    selected = currentLanguage == LocaleHelper.LANG_EN,
                    onClick = { onChangeLanguage(LocaleHelper.LANG_EN) },
                    label = { Text("EN", maxLines = 1, softWrap = false) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = TeslaCrimson.copy(alpha = 0.22f),
                        selectedLabelColor = TextPrimary
                    )
                )
            }
        }

        if (!hasRequiredPermissions) {
            PermissionRationaleCard(
                onGrantClick = onRequestPermissions,
                onOpenSettingsClick = onOpenAppSettings
            )
        } else if (!isBluetoothEnabled) {
            BluetoothOffBanner(onEnableBluetoothClick = onEnableBluetooth)
        } else if (!isLocationEnabled) {
            LocationOffBanner(onEnableLocationClick = onOpenLocationSettings)
        }

        if (activityStage != null) {
            val stageTextRes = when (activityStage) {
                Stage.CONNECTING -> R.string.stage_connecting
                Stage.SECURING -> R.string.stage_securing
                Stage.WAKING -> R.string.stage_waking
                Stage.SENDING -> R.string.stage_sending
                Stage.REFRESHING -> R.string.stage_refreshing
            }
            Surface(
                color = EmeraldNominal.copy(alpha = 0.12f),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, EmeraldNominal.copy(alpha = 0.55f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = EmeraldNominal
                    )
                    Text(
                        text = stringResource(stageTextRes),
                        color = TextPrimary,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }

        if (connectionState == BleConnectionState.CONNECTED) {
            val badgeAccent = if (sessionReady) EmeraldNominal else TextSecondary
            Surface(
                color = if (sessionReady) EmeraldNominal.copy(alpha = 0.14f) else SurfaceCard,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, badgeAccent.copy(alpha = if (sessionReady) 0.6f else 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = stringResource(
                            if (sessionReady) R.string.session_status_ready else R.string.session_status_waiting
                        ),
                        color = if (sessionReady) TextPrimary else TextSecondary,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = if (sessionReady) FontWeight.SemiBold else FontWeight.Normal,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (!sessionReady && enrollmentState != EnrollmentState.REQUEST_SENT_TAP_KEYCARD) {
                        OutlinedButton(
                            onClick = onRefreshSession,
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            modifier = Modifier.fillMaxWidth().height(36.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.verify_key_status),
                                color = TextPrimary,
                                fontSize = 12.sp,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        if (!lastError.isNullOrBlank()) {
            Surface(
                color = TeslaCrimson.copy(alpha = 0.14f),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, TeslaCrimson.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = lastError,
                    color = TextPrimary,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        if ((connectionState == BleConnectionState.CONNECTED || enrollmentState == EnrollmentState.REQUEST_SENT_TAP_KEYCARD) && !isVehicleConfirmed) {
            KeyEnrollmentCard(
                connectionState = connectionState,
                enrollmentState = enrollmentState,
                usesWirelessChargerNfc = usesWirelessChargerNfc,
                onEnrollKey = onEnrollKey,
                onRefreshSession = onRefreshSession
            )
        }

        // VIN & Expected BLE Name Card
        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, HairlineBorder)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = vin,
                    onValueChange = { onVinChange(it.uppercase().take(17)) },
                    label = { Text(stringResource(R.string.vin_label)) },
                    placeholder = { Text(stringResource(R.string.vin_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (vinInfo != null && !vinInfo.isBlePhoneKeySupported) {
                    val vehicleDesc = listOfNotNull(vinInfo.modelYear?.toString(), vinInfo.modelName).joinToString(" ")
                    Surface(
                        color = TeslaCrimson.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, TeslaCrimson.copy(alpha = 0.55f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = stringResource(R.string.legacy_sx_unsupported, vehicleDesc),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextPrimary,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                } else if (expectedBleName != null) {
                    if (vinInfo != null) {
                        val vehicleDesc = listOfNotNull(vinInfo.modelYear?.toString(), vinInfo.modelName).joinToString(" ")
                        Text(
                            text = stringResource(R.string.vin_vehicle_detected, vehicleDesc),
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (hasMatchedDiscoveredCar) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = EmeraldNominal,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        Text(
                            text = stringResource(R.string.ble_expected_name, expectedBleName),
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = if (hasMatchedDiscoveredCar) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (hasMatchedDiscoveredCar) EmeraldNominal else TextSecondary
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Button(
                        onClick = {
                            if (connectionState == BleConnectionState.SCANNING) onStopScan() else onStartScan()
                        },
                        enabled = hasRequiredPermissions && isBluetoothEnabled && isBleSupported,
                        colors = ButtonDefaults.buttonColors(containerColor = TeslaCrimson),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        modifier = Modifier.weight(1f).height(48.dp)
                    ) {
                        Text(
                            text = if (connectionState == BleConnectionState.SCANNING)
                                stringResource(R.string.stop_scan)
                            else
                                stringResource(R.string.scan_vehicles),
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            fontSize = 14.sp
                        )
                    }
                    if (connectionState == BleConnectionState.CONNECTED) {
                        OutlinedButton(
                            onClick = onDisconnect,
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            modifier = Modifier.height(48.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.disconnect_device),
                                color = TextPrimary,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                fontSize = 14.sp
                            )
                        }
                    }
                }
                if (connectionState != BleConnectionState.CONNECTED) {
                    if (!showMacConnect && macInput.isEmpty()) {
                        TextButton(
                            onClick = { showMacConnect = true },
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.toggle_mac_connect),
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                    } else {
                        OutlinedTextField(
                            value = macInput,
                            onValueChange = { macInput = it.uppercase().take(17) },
                            label = { Text(stringResource(R.string.mac_address_label)) },
                            placeholder = { Text(stringResource(R.string.mac_address_hint)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (macInput.length == 17) {
                            OutlinedButton(
                                onClick = { onConnectByMac(macInput) },
                                enabled = hasRequiredPermissions && isBluetoothEnabled && isBleSupported,
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                modifier = Modifier.fillMaxWidth().height(44.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.connect_mac),
                                    color = TextPrimary,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                    fontSize = 13.sp
                                )
                            }
                        }
                    }
                }
            }
        }

        // Active BLE scanning indicator
        if (connectionState == BleConnectionState.SCANNING && discoveredCars.isEmpty()) {
            Surface(
                color = SurfaceCard,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, TeslaCrimson.copy(alpha = 0.4f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = TeslaCrimson
                    )
                    Text(
                        text = stringResource(R.string.scanning_status),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }
        }

        // Discovered Tesla BLE Devices
        if (discoveredCars.isNotEmpty() && connectionState != BleConnectionState.CONNECTED) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                discoveredCars.forEach { car ->
                    val isVinMatch = expectedBleName != null &&
                        car.localName.equals(expectedBleName, ignoreCase = true)
                    val isSelected = selectedDeviceAddress == car.address ||
                        (selectedDeviceAddress == null && isVinMatch)
                    val highlighted = isVinMatch || isSelected

                    Surface(
                        color = if (highlighted) EmeraldNominal.copy(alpha = 0.14f) else SurfaceCard,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(
                            width = if (highlighted) 1.5.dp else 1.dp,
                            color = if (highlighted) EmeraldNominal else HairlineBorder
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { selectedDeviceAddress = car.address }
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = car.localName,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 15.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    fontWeight = FontWeight.Bold,
                                    color = if (highlighted) EmeraldNominal else TextPrimary,
                                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                                )
                                if (highlighted) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.CheckCircle,
                                            contentDescription = null,
                                            tint = EmeraldNominal,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = stringResource(R.string.ble_vin_matched),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = EmeraldNominal,
                                            maxLines = 1,
                                            softWrap = false
                                        )
                                    }
                                }
                            }
                            Text(
                                text = "${car.address} · ${car.rssi} dBm",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                color = if (highlighted) TextPrimary else TextSecondary
                            )
                            Button(
                                onClick = {
                                    selectedDeviceAddress = car.address
                                    if (isVinMatch || isSelected) {
                                        onConfirmAndPairCar(car)
                                    } else {
                                        onConnectCar(car)
                                    }
                                },
                                enabled = connectionState != BleConnectionState.CONNECTING,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (highlighted) EmeraldNominal else SurfaceElevated
                                ),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                modifier = Modifier.fillMaxWidth().height(44.dp)
                            ) {
                                Text(
                                    text = stringResource(
                                        if (highlighted) R.string.confirm_and_request_key else R.string.connect_device
                                    ),
                                    color = if (highlighted) ObsidianBackground else TextPrimary,
                                    fontWeight = if (highlighted) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                    fontSize = 13.sp
                                )
                            }
                        }
                    }
                }
            }
        }

        // Everything below remains hidden until vehicle connection + NFC key is confirmed
        if (isVehicleConfirmed) {
            // Top-down visual car status card
            TeslaVehicleSchematicCard(
                vin = vin,
                snapshot = vehicleSnapshot,
                telemetry = telemetry,
                locked = closureState.locked,
                frunkOpen = closureState.frunkOpen,
                trunkOpen = closureState.trunkOpen,
                chargePortOpen = closureState.chargePortOpen,
                isAsleep = vehicleSnapshot.isAsleep ?: !closureState.isAwake
            )

            // 1. Access, Locks & Closures
            Surface(
                color = SurfaceCard,
                shape = RoundedCornerShape(16.dp),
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
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (closureState.locked) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                                contentDescription = null,
                                tint = if (closureState.locked) TextSecondary else TeslaCrimson
                            )
                            Text(
                                text = if (closureState.locked) stringResource(R.string.lock_state_locked) else stringResource(R.string.lock_state_unlocked),
                                color = TextPrimary,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Icon(Icons.Rounded.DirectionsCar, contentDescription = null, tint = TextSecondary)
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = onLock,
                            enabled = activityStage == null,
                            colors = ButtonDefaults.buttonColors(containerColor = SurfaceElevated),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                            modifier = Modifier.weight(1f).height(46.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.lock_car),
                                color = TextPrimary,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                fontSize = 13.sp
                            )
                        }
                        Button(
                            onClick = onUnlockWithBiometric,
                            enabled = activityStage == null,
                            colors = ButtonDefaults.buttonColors(containerColor = TeslaCrimson),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                            modifier = Modifier.weight(1f).height(46.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.unlock_car),
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                fontSize = 13.sp
                            )
                        }
                    }

                    // Rear Trunk Open & Close + Frunk Open
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = onTrunkWithBiometric,
                            enabled = activityStage == null,
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                            modifier = Modifier.weight(1f).height(44.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.trunk_open),
                                color = if (closureState.trunkOpen) TeslaCrimson else TextPrimary,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                fontSize = 12.sp
                            )
                        }
                        OutlinedButton(
                            onClick = { onExecuteBleCommand("trunk-close", emptyMap()) },
                            enabled = activityStage == null,
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                            modifier = Modifier.weight(1f).height(44.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.trunk_close),
                                color = TextPrimary,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                fontSize = 12.sp
                            )
                        }
                        OutlinedButton(
                            onClick = onFrunkWithBiometric,
                            enabled = activityStage == null,
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                            modifier = Modifier.weight(1f).height(44.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.frunk_open),
                                color = if (closureState.frunkOpen) TeslaCrimson else TextPrimary,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                fontSize = 12.sp
                            )
                        }
                    }

                    // Charge port & Windows
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                val cmd = if (closureState.chargePortOpen) "charge-port-close" else "charge-port-open"
                                onExecuteBleCommand(cmd, emptyMap())
                            },
                            enabled = activityStage == null,
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                            modifier = Modifier.weight(1f).height(42.dp)
                        ) {
                            Text(
                                text = stringResource(
                                    if (closureState.chargePortOpen) R.string.charge_port_close else R.string.charge_port_open
                                ),
                                color = TextPrimary,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                fontSize = 12.sp
                            )
                        }
                        OutlinedButton(
                            onClick = { onExecuteBleCommand("windows-vent", emptyMap()) },
                            enabled = activityStage == null,
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                            modifier = Modifier.weight(1f).height(42.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.windows_vent),
                                color = TextPrimary,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                fontSize = 12.sp
                            )
                        }
                        OutlinedButton(
                            onClick = { onExecuteBleCommand("windows-close", emptyMap()) },
                            enabled = activityStage == null,
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                            modifier = Modifier.weight(1f).height(42.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.windows_close),
                                color = TextPrimary,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                fontSize = 12.sp
                            )
                        }
                    }

                    // Wake, Flash, Honk, Sentry
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = onWakeVehicle,
                            enabled = activityStage == null,
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                            modifier = Modifier.weight(1f).height(40.dp)
                        ) {
                            Text(stringResource(R.string.wake_car), color = TextPrimary, maxLines = 1, softWrap = false, fontSize = 11.sp)
                        }
                        OutlinedButton(
                            onClick = { onExecuteBleCommand("flash-lights", emptyMap()) },
                            enabled = activityStage == null,
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                            modifier = Modifier.weight(1f).height(40.dp)
                        ) {
                            Text(stringResource(R.string.flash_lights), color = TextPrimary, maxLines = 1, softWrap = false, fontSize = 11.sp)
                        }
                        OutlinedButton(
                            onClick = { onExecuteBleCommand("honk", emptyMap()) },
                            enabled = activityStage == null,
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                            modifier = Modifier.weight(1f).height(40.dp)
                        ) {
                            Text(stringResource(R.string.honk_horn), color = TextPrimary, maxLines = 1, softWrap = false, fontSize = 11.sp)
                        }
                        val sentryOn = vehicleSnapshot.isSentryOn ?: telemetry?.sentry ?: false
                        OutlinedButton(
                            onClick = {
                                onExecuteBleCommand("sentry-mode", mapOf("STATE" to if (sentryOn) "off" else "on"))
                            },
                            enabled = activityStage == null,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, if (sentryOn) TeslaCrimson else HairlineBorder),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                            modifier = Modifier.weight(1f).height(40.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.sentry_short),
                                color = if (sentryOn) TeslaCrimson else TextPrimary,
                                maxLines = 1,
                                softWrap = false,
                                fontSize = 11.sp
                            )
                        }
                    }
                }
            }

            // 2. Full Climate Control Card
            val isClimateOn = vehicleSnapshot.isClimateOn == true
            val defrostOn = climate?.takeIf { it.hasIsFrontDefrosterOn() }?.isFrontDefrosterOn == true
            val wheelHeatOn = climate?.takeIf { it.hasSteeringWheelHeater() }?.steeringWheelHeater == true
            val leftSeatLvl = climate?.takeIf { it.hasSeatHeaterLeft() }?.seatHeaterLeft ?: 0
            val rightSeatLvl = climate?.takeIf { it.hasSeatHeaterRight() }?.seatHeaterRight ?: 0
            val activeKeeper = climate?.takeIf { it.hasClimateKeeperMode() }?.climateKeeperMode?.typeCase

            Surface(
                color = SurfaceCard,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, if (isClimateOn) EmeraldNominal.copy(alpha = 0.45f) else HairlineBorder)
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
                                imageVector = Icons.Rounded.AcUnit,
                                contentDescription = null,
                                tint = if (isClimateOn) EmeraldNominal else TextSecondary
                            )
                            Text(
                                text = stringResource(R.string.climate_control_title),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = TextPrimary
                            )
                        }
                        val insideStr = vehicleSnapshot.insideTempCelsius?.let { "%.1f°C".format(it) } ?: "—"
                        val outsideStr = vehicleSnapshot.outsideTempCelsius?.let { "%.1f°C".format(it) } ?: "—"
                        Text(
                            text = "${stringResource(R.string.cabin_temp_label)} $insideStr · ${stringResource(R.string.outside_temp_label)} $outsideStr",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = TextSecondary
                        )
                    }

                    // Power On / Off
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = { onExecuteBleCommand("climate-on", emptyMap()) },
                            enabled = activityStage == null,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isClimateOn) EmeraldNominal else SurfaceElevated
                            ),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f).height(42.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.climate_on),
                                color = if (isClimateOn) ObsidianBackground else TextPrimary,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                softWrap = false,
                                fontSize = 12.sp
                            )
                        }
                        OutlinedButton(
                            onClick = { onExecuteBleCommand("climate-off", emptyMap()) },
                            enabled = activityStage == null,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f).height(42.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.climate_off),
                                color = TextPrimary,
                                maxLines = 1,
                                softWrap = false,
                                fontSize = 12.sp
                            )
                        }
                    }

                    // Temperature Stepper + Apply
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.target_temp_label),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(
                                onClick = { targetTempC = (targetTempC - 0.5f).coerceAtLeast(15.0f) },
                                contentPadding = PaddingValues(0.dp),
                                modifier = Modifier.size(36.dp)
                            ) {
                                Text("−", color = TextPrimary, fontSize = 16.sp)
                            }
                            Text(
                                text = String.format(Locale.US, "%.1f°C", targetTempC),
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary,
                                modifier = Modifier.width(62.dp)
                            )
                            OutlinedButton(
                                onClick = { targetTempC = (targetTempC + 0.5f).coerceAtMost(28.0f) },
                                contentPadding = PaddingValues(0.dp),
                                modifier = Modifier.size(36.dp)
                            ) {
                                Text("+", color = TextPrimary, fontSize = 16.sp)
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
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.height(36.dp)
                            ) {
                                Text(stringResource(R.string.apply_action), fontSize = 11.sp, maxLines = 1)
                            }
                        }
                    }

                    // Defrost, Steering Wheel Heater, Driver & Passenger Seat Heaters
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                onExecuteBleCommand(
                                    "preconditioning-max",
                                    mapOf("STATE" to if (defrostOn) "off" else "on")
                                )
                            },
                            enabled = activityStage == null,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, if (defrostOn) TeslaCrimson else HairlineBorder),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                            modifier = Modifier.weight(1f).height(40.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.defrost_max),
                                color = if (defrostOn) TeslaCrimson else TextPrimary,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                onExecuteBleCommand(
                                    "steering-wheel-heater",
                                    mapOf("STATE" to if (wheelHeatOn) "off" else "on")
                                )
                            },
                            enabled = activityStage == null,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, if (wheelHeatOn) TeslaCrimson else HairlineBorder),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                            modifier = Modifier.weight(1f).height(40.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.wheel_heater),
                                color = if (wheelHeatOn) TeslaCrimson else TextPrimary,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                val nextLevel = nextSeatLevelName(leftSeatLvl)
                                onExecuteBleCommand(
                                    "seat-heater",
                                    mapOf("SEAT" to "front-left", "LEVEL" to nextLevel)
                                )
                            },
                            enabled = activityStage == null,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, if (leftSeatLvl > 0) TeslaCrimson else HairlineBorder),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                            modifier = Modifier.weight(1f).height(40.dp)
                        ) {
                            Text(
                                text = "${stringResource(R.string.seat_driver)}: ${seatLevelBadge(leftSeatLvl)}",
                                color = if (leftSeatLvl > 0) TeslaCrimson else TextPrimary,
                                fontSize = 11.sp,
                                maxLines = 1
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                val nextLevel = nextSeatLevelName(rightSeatLvl)
                                onExecuteBleCommand(
                                    "seat-heater",
                                    mapOf("SEAT" to "front-right", "LEVEL" to nextLevel)
                                )
                            },
                            enabled = activityStage == null,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, if (rightSeatLvl > 0) TeslaCrimson else HairlineBorder),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                            modifier = Modifier.weight(1f).height(40.dp)
                        ) {
                            Text(
                                text = "${stringResource(R.string.seat_passenger)}: ${seatLevelBadge(rightSeatLvl)}",
                                color = if (rightSeatLvl > 0) TeslaCrimson else TextPrimary,
                                fontSize = 11.sp,
                                maxLines = 1
                            )
                        }
                    }

                    // Climate Keeper Mode
                    Text(
                        text = stringResource(R.string.climate_keeper_label),
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                    val modes = listOf(
                        Triple("off", R.string.keeper_off, Vehicle.ClimateState.ClimateKeeperMode.TypeCase.OFF),
                        Triple("on", R.string.keeper_keep, Vehicle.ClimateState.ClimateKeeperMode.TypeCase.ON),
                        Triple("dog", R.string.keeper_dog, Vehicle.ClimateState.ClimateKeeperMode.TypeCase.DOG),
                        Triple("camp", R.string.keeper_camp, Vehicle.ClimateState.ClimateKeeperMode.TypeCase.PARTY)
                    )
                    modes.chunked(2).forEach { pair ->
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            pair.forEach { (cmdMode, labelRes, protoCase) ->
                                val selected = activeKeeper == protoCase
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        onExecuteBleCommand("climate-keeper", mapOf("MODE" to cmdMode))
                                    },
                                    label = {
                                        Text(
                                            text = stringResource(labelRes),
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = EmeraldNominal.copy(alpha = 0.22f),
                                        selectedLabelColor = TextPrimary
                                    ),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }

            // 3. Full Charging Control Card
            val isCharging = vehicleSnapshot.isCharging == true
            val isScheduled = charge?.takeIf { it.hasScheduledChargingPending() }?.scheduledChargingPending == true ||
                (charge?.takeIf { it.hasScheduledChargingMode() }?.scheduledChargingMode ==
                    Vehicle.ChargeState.ScheduledChargingMode.ScheduledChargingModeStartAt)

            Surface(
                color = SurfaceCard,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, if (isCharging) EmeraldNominal.copy(alpha = 0.45f) else HairlineBorder)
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
                                imageVector = Icons.Rounded.Bolt,
                                contentDescription = null,
                                tint = if (isCharging) EmeraldNominal else TextSecondary
                            )
                            Text(
                                text = stringResource(R.string.charging_control_title),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = TextPrimary
                            )
                        }
                        Text(
                            text = buildString {
                                append(telemetry?.charging?.state ?: "—")
                                val kw = telemetry?.charging?.powerKw ?: 0.0
                                if (kw > 0.0) append(" · $kw kW")
                            },
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = if (isCharging) EmeraldNominal else TextSecondary
                        )
                    }

                    // Start / Stop Charge
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = { onExecuteBleCommand("charging-start", emptyMap()) },
                            enabled = activityStage == null,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isCharging) EmeraldNominal else SurfaceElevated
                            ),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f).height(42.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.charge_start),
                                color = if (isCharging) ObsidianBackground else TextPrimary,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                softWrap = false,
                                fontSize = 12.sp
                            )
                        }
                        OutlinedButton(
                            onClick = { onExecuteBleCommand("charging-stop", emptyMap()) },
                            enabled = activityStage == null,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f).height(42.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.charge_stop),
                                color = TextPrimary,
                                maxLines = 1,
                                softWrap = false,
                                fontSize = 12.sp
                            )
                        }
                    }

                    // Charge Limit (%)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.charge_limit_label),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(
                                onClick = { chargeLimitPct = (chargeLimitPct - 5).coerceAtLeast(50) },
                                contentPadding = PaddingValues(0.dp),
                                modifier = Modifier.size(36.dp)
                            ) {
                                Text("−", color = TextPrimary, fontSize = 16.sp)
                            }
                            Text(
                                text = "$chargeLimitPct%",
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary,
                                modifier = Modifier.width(48.dp)
                            )
                            OutlinedButton(
                                onClick = { chargeLimitPct = (chargeLimitPct + 5).coerceAtMost(100) },
                                contentPadding = PaddingValues(0.dp),
                                modifier = Modifier.size(36.dp)
                            ) {
                                Text("+", color = TextPrimary, fontSize = 16.sp)
                            }
                            Button(
                                onClick = {
                                    onExecuteBleCommand("charging-set-limit", mapOf("PERCENT" to chargeLimitPct.toString()))
                                },
                                enabled = activityStage == null,
                                colors = ButtonDefaults.buttonColors(containerColor = TeslaCrimson),
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.height(36.dp)
                            ) {
                                Text(stringResource(R.string.apply_action), fontSize = 11.sp, maxLines = 1)
                            }
                        }
                    }

                    // Charge Amps (A)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.charge_amps_label),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(
                                onClick = { chargeAmps = (chargeAmps - 1).coerceAtLeast(5) },
                                contentPadding = PaddingValues(0.dp),
                                modifier = Modifier.size(36.dp)
                            ) {
                                Text("−", color = TextPrimary, fontSize = 16.sp)
                            }
                            Text(
                                text = "${chargeAmps}A",
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary,
                                modifier = Modifier.width(48.dp)
                            )
                            OutlinedButton(
                                onClick = { chargeAmps = (chargeAmps + 1).coerceAtMost(maxAmps) },
                                contentPadding = PaddingValues(0.dp),
                                modifier = Modifier.size(36.dp)
                            ) {
                                Text("+", color = TextPrimary, fontSize = 16.sp)
                            }
                            Button(
                                onClick = {
                                    onExecuteBleCommand("charging-set-amps", mapOf("AMPS" to chargeAmps.toString()))
                                },
                                enabled = activityStage == null,
                                colors = ButtonDefaults.buttonColors(containerColor = TeslaCrimson),
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.height(36.dp)
                            ) {
                                Text(stringResource(R.string.apply_action), fontSize = 11.sp, maxLines = 1)
                            }
                        }
                    }

                    // Scheduled Charging Time (HH:MM)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = stringResource(R.string.charge_schedule_label),
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                            if (isScheduled) {
                                Text(
                                    text = stringResource(R.string.state_on),
                                    fontSize = 10.sp,
                                    color = EmeraldNominal
                                )
                            }
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(
                                onClick = { scheduleHour = (scheduleHour + 23) % 24 },
                                contentPadding = PaddingValues(0.dp),
                                modifier = Modifier.size(32.dp)
                            ) {
                                Text("−", color = TextPrimary, fontSize = 14.sp)
                            }
                            Text(
                                text = String.format(Locale.US, "%02d:%02d", scheduleHour, scheduleMinute),
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary,
                                fontSize = 13.sp,
                                modifier = Modifier.padding(horizontal = 4.dp)
                            )
                            OutlinedButton(
                                onClick = { scheduleMinute = (scheduleMinute + 15) % 60 },
                                contentPadding = PaddingValues(0.dp),
                                modifier = Modifier.size(32.dp)
                            ) {
                                Text("+m", color = TextPrimary, fontSize = 10.sp)
                            }
                            OutlinedButton(
                                onClick = { scheduleHour = (scheduleHour + 1) % 24 },
                                contentPadding = PaddingValues(0.dp),
                                modifier = Modifier.size(32.dp)
                            ) {
                                Text("+h", color = TextPrimary, fontSize = 10.sp)
                            }
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = {
                                val timeStr = String.format(Locale.US, "%02d:%02d", scheduleHour, scheduleMinute)
                                onExecuteBleCommand("charging-schedule", mapOf("TIME" to timeStr))
                            },
                            enabled = activityStage == null,
                            colors = ButtonDefaults.buttonColors(containerColor = SurfaceElevated),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f).height(40.dp)
                        ) {
                            Text(stringResource(R.string.charge_schedule_set), color = TextPrimary, fontSize = 12.sp, maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { onExecuteBleCommand("charging-schedule-cancel", emptyMap()) },
                            enabled = activityStage == null,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f).height(40.dp)
                        ) {
                            Text(stringResource(R.string.charge_schedule_cancel), color = TextPrimary, fontSize = 12.sp, maxLines = 1)
                        }
                    }
                }
            }

            // 4. Passive Phone-Key Mode
            Surface(
                color = SurfaceCard,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, HairlineBorder)
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                            Text(
                                text = stringResource(R.string.passive_mode_title),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = TextPrimary
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = stringResource(R.string.passive_mode_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                        Switch(
                            checked = passivePhoneKeyEnabled,
                            onCheckedChange = onTogglePassivePhoneKey,
                            colors = SwitchDefaults.colors(checkedTrackColor = TeslaCrimson)
                        )
                    }
                    if (currentRssi != null || !proximityStatus.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = listOfNotNull(
                                currentRssi?.let { "RSSI: $it dBm" },
                                proximityStatus
                            ).joinToString(" · "),
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodySmall,
                            color = TeslaCrimson
                        )
                    }
                }
            }
        }
    }
}

private fun nextSeatLevelName(currentLevel: Int): String = when (currentLevel) {
    0 -> "low"
    1 -> "medium"
    2 -> "high"
    else -> "off"
}

private fun seatLevelBadge(level: Int): String = when (level) {
    1 -> "1"
    2 -> "2"
    3 -> "3"
    else -> "0"
}

@Composable
private fun KeyEnrollmentCard(
    connectionState: BleConnectionState,
    enrollmentState: EnrollmentState,
    usesWirelessChargerNfc: Boolean,
    onEnrollKey: () -> Unit,
    onRefreshSession: () -> Unit
) {
    Surface(
        color = SurfaceCard,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(
            width = if (enrollmentState == EnrollmentState.REQUEST_SENT_TAP_KEYCARD) 1.5.dp else 1.dp,
            color = when (enrollmentState) {
                EnrollmentState.REQUEST_SENT_TAP_KEYCARD -> TeslaCrimson
                EnrollmentState.ENROLLED -> EmeraldNominal.copy(alpha = 0.7f)
                else -> HairlineBorder
            }
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Key,
                    contentDescription = null,
                    tint = if (enrollmentState == EnrollmentState.ENROLLED) EmeraldNominal else TeslaCrimson
                )
                Text(
                    text = stringResource(R.string.enroll_key),
                    color = TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (enrollmentState == EnrollmentState.REQUEST_SENT_TAP_KEYCARD) {
                Surface(
                    color = TeslaCrimson.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, TeslaCrimson.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = stringResource(
                                if (usesWirelessChargerNfc) {
                                    R.string.enroll_instruction_charger
                                } else {
                                    R.string.enroll_instruction
                                }
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextPrimary
                        )
                        OutlinedButton(
                            onClick = onRefreshSession,
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.fillMaxWidth().height(40.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.verify_key_status),
                                color = TextPrimary,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                fontSize = 13.sp
                            )
                        }
                    }
                }
            } else if (enrollmentState == EnrollmentState.ENROLLED) {
                Surface(
                    color = EmeraldNominal.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, EmeraldNominal.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(R.string.enroll_success),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextPrimary,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            Button(
                onClick = onEnrollKey,
                enabled = connectionState != BleConnectionState.SCANNING,
                colors = ButtonDefaults.buttonColors(containerColor = SurfaceElevated),
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) {
                Text(
                    text = stringResource(R.string.enroll_key),
                    color = TextPrimary,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    fontSize = 14.sp
                )
            }
        }
    }
}
