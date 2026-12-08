package com.teslakey.companion.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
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
import androidx.compose.runtime.getValue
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
import com.teslakey.companion.R
import com.teslakey.companion.ble.BleConnectionState
import com.teslakey.companion.ble.DiscoveredTesla
import com.teslakey.companion.ble.EnrollmentState
import com.teslakey.companion.ble.VehicleClosureState
import com.teslakey.companion.ble.VinUtils
import com.teslakey.companion.data.LocaleHelper
import com.teslakey.companion.ui.theme.EmeraldNominal
import com.teslakey.companion.ui.theme.HairlineBorder
import com.teslakey.companion.ui.theme.ObsidianBackground
import com.teslakey.companion.ui.theme.SurfaceCard
import com.teslakey.companion.ui.theme.SurfaceElevated
import com.teslakey.companion.ui.theme.TeslaCrimson
import com.teslakey.companion.ui.theme.TextPrimary
import com.teslakey.companion.ui.theme.TextSecondary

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
    onTogglePassivePhoneKey: (Boolean) -> Unit
) {
    val expectedBleName = if (VinUtils.isValidVin(vin)) VinUtils.vinToBleLocalName(vin) else null
    val hasMatchedDiscoveredCar = expectedBleName != null &&
        discoveredCars.any { it.localName.equals(expectedBleName, ignoreCase = true) }
    var selectedDeviceAddress by rememberSaveable { mutableStateOf<String?>(null) }
    var macInput by rememberSaveable { mutableStateOf("") }
    var showMacConnect by rememberSaveable { mutableStateOf(false) }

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
                fontSize = 19.sp,
                lineHeight = 24.sp,
                maxLines = 2,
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

        if (connectionState == BleConnectionState.CONNECTED) {
            val badgeAccent = if (sessionReady) EmeraldNominal else TextSecondary
            Surface(
                color = if (sessionReady) EmeraldNominal.copy(alpha = 0.14f) else SurfaceCard,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, badgeAccent.copy(alpha = if (sessionReady) 0.6f else 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(
                            if (sessionReady) R.string.session_status_ready else R.string.session_status_waiting
                        ),
                        color = if (sessionReady) TextPrimary else TextSecondary,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = if (sessionReady) FontWeight.SemiBold else FontWeight.Normal,
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    )
                    if (!sessionReady) {
                        OutlinedButton(
                            onClick = onRefreshSession,
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.height(34.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.verify_key_status),
                                color = TextPrimary,
                                fontSize = 11.sp,
                                maxLines = 1,
                                softWrap = false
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
                if (expectedBleName != null) {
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
                        enabled = hasRequiredPermissions && isBluetoothEnabled,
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
                                enabled = hasRequiredPermissions && isBluetoothEnabled,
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

        // Connecting & auto-sending add-key request indicator
        if (connectionState == BleConnectionState.CONNECTING) {
            Surface(
                color = EmeraldNominal.copy(alpha = 0.12f),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, EmeraldNominal.copy(alpha = 0.6f))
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
                        color = EmeraldNominal
                    )
                    Text(
                        text = stringResource(R.string.connecting_and_requesting),
                        style = MaterialTheme.typography.bodySmall,
                        color = TextPrimary
                    )
                }
            }
        }

        // Discovered Tesla BLE Devices (hide while actively connected so pairing/controls stay front and center)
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

        // Key Enrollment (only needed once BLE GATT connects to the car, or if already confirmed)
        if (connectionState == BleConnectionState.CONNECTED || isVehicleConfirmed) {
            Surface(
                color = SurfaceCard,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, HairlineBorder)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.Key, contentDescription = null, tint = TeslaCrimson)
                        Text(
                            text = stringResource(R.string.enroll_key),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                    }

                    if (enrollmentState == EnrollmentState.REQUEST_SENT_TAP_KEYCARD) {
                        Surface(
                            color = TeslaCrimson.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, TeslaCrimson),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.enroll_instruction),
                                    color = TextPrimary,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                OutlinedButton(
                                    onClick = onRefreshSession,
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    modifier = Modifier.fillMaxWidth().height(40.dp)
                                ) {
                                    Text(
                                        text = stringResource(R.string.verify_key_status),
                                        color = TextPrimary,
                                        fontSize = 13.sp,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    } else if (enrollmentState == EnrollmentState.ENROLLED) {
                        Surface(
                            color = EmeraldNominal.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, EmeraldNominal),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = stringResource(R.string.enroll_success),
                                color = TextPrimary,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(14.dp)
                            )
                        }
                    }

                    Button(
                        onClick = onEnrollKey,
                        enabled = connectionState == BleConnectionState.CONNECTED,
                        colors = ButtonDefaults.buttonColors(containerColor = TeslaCrimson),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.enroll_key),
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            fontSize = 14.sp
                        )
                    }
                }
            }
        }

        // Everything below remains hidden until vehicle connection + NFC key is confirmed
        if (isVehicleConfirmed) {
        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, HairlineBorder)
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
                            imageVector = if (closureState.locked) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                            contentDescription = null,
                            tint = if (closureState.locked) TextSecondary else TeslaCrimson
                        )
                        Text(
                            text = if (closureState.locked) stringResource(R.string.lock_car) else stringResource(R.string.unlock_car),
                            color = TextPrimary,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Icon(Icons.Rounded.DirectionsCar, contentDescription = null, tint = TextSecondary)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Button(
                        onClick = onLock,
                        enabled = connectionState == BleConnectionState.CONNECTED,
                        colors = ButtonDefaults.buttonColors(containerColor = SurfaceElevated),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                        modifier = Modifier.weight(1f).height(48.dp)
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
                        enabled = connectionState == BleConnectionState.CONNECTED,
                        colors = ButtonDefaults.buttonColors(containerColor = TeslaCrimson),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                        modifier = Modifier.weight(1f).height(48.dp)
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

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = onTrunkWithBiometric,
                        enabled = connectionState == BleConnectionState.CONNECTED,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                        modifier = Modifier.weight(1f).height(48.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.trunk_toggle),
                            color = TextPrimary,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            fontSize = 13.sp
                        )
                    }
                    OutlinedButton(
                        onClick = onFrunkWithBiometric,
                        enabled = connectionState == BleConnectionState.CONNECTED,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                        modifier = Modifier.weight(1f).height(48.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.frunk_open),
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

        // Passive Phone-Key Mode (Auto-Unlock on Approach & Auto-Lock on Walk-Away)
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
