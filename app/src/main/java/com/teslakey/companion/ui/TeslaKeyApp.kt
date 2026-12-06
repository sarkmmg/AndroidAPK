package com.teslakey.companion.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.teslakey.companion.R
import com.teslakey.companion.ble.BleConnectionState
import com.teslakey.companion.ble.DiscoveredTesla
import com.teslakey.companion.ble.EnrollmentState
import com.teslakey.companion.ble.VehicleClosureState
import com.teslakey.companion.data.BridgeConfig
import com.teslakey.companion.telemetry.FirebaseTelemetryPayload
import com.teslakey.companion.ui.screens.KeyControlScreen
import com.teslakey.companion.ui.screens.SettingsScreen
import com.teslakey.companion.ui.screens.TelemetryScreen
import com.teslakey.companion.ui.screens.WebShellScreen
import com.teslakey.companion.ui.theme.ObsidianBackground
import com.teslakey.companion.ui.theme.SurfaceCard
import com.teslakey.companion.ui.theme.TeslaCrimson
import com.teslakey.companion.ui.theme.TextPrimary
import com.teslakey.companion.ui.theme.TextSecondary

enum class TeslaKeyDestination {
    KEY,
    TELEMETRY,
    WEBSHELL,
    SETTINGS
}

@Composable
fun TeslaKeyApp(
    activeDestination: TeslaKeyDestination,
    onSelectDestination: (TeslaKeyDestination) -> Unit,
    webShellUrl: String,
    config: BridgeConfig,
    hasRequiredPermissions: Boolean,
    isBluetoothEnabled: Boolean,
    connectionState: BleConnectionState,
    discoveredCars: List<DiscoveredTesla>,
    enrollmentState: EnrollmentState,
    closureState: VehicleClosureState,
    lastBleError: String?,
    telemetry: FirebaseTelemetryPayload?,
    isVehicleAsleep: Boolean,
    isSyncingTelemetry: Boolean,
    telemetryError: String?,
    onVinChange: (String) -> Unit,
    onRequestPermissions: () -> Unit,
    onEnableBluetooth: () -> Unit,
    onStartScan: () -> Unit,
    onStopScan: () -> Unit,
    onConnectCar: (DiscoveredTesla) -> Unit,
    onDisconnect: () -> Unit,
    onEnrollKey: () -> Unit,
    onLock: () -> Unit,
    onUnlockWithBiometric: () -> Unit,
    onTrunkWithBiometric: () -> Unit,
    onFrunkWithBiometric: () -> Unit,
    onTogglePassivePhoneKey: (Boolean) -> Unit,
    onSyncTelemetryNow: () -> Unit,
    onSaveConfig: (BridgeConfig) -> Unit,
    onSignOut: () -> Unit
) {
    Scaffold(
        containerColor = ObsidianBackground,
        bottomBar = {
            NavigationBar(containerColor = SurfaceCard) {
                NavigationBarItem(
                    selected = activeDestination == TeslaKeyDestination.KEY,
                    onClick = { onSelectDestination(TeslaKeyDestination.KEY) },
                    icon = { Icon(Icons.Rounded.Key, contentDescription = null) },
                    label = { Text(stringResource(R.string.nav_key)) },
                    colors = navItemColors()
                )
                NavigationBarItem(
                    selected = activeDestination == TeslaKeyDestination.TELEMETRY,
                    onClick = { onSelectDestination(TeslaKeyDestination.TELEMETRY) },
                    icon = { Icon(Icons.Rounded.DirectionsCar, contentDescription = null) },
                    label = { Text(stringResource(R.string.nav_telemetry)) },
                    colors = navItemColors()
                )
                NavigationBarItem(
                    selected = activeDestination == TeslaKeyDestination.WEBSHELL,
                    onClick = { onSelectDestination(TeslaKeyDestination.WEBSHELL) },
                    icon = { Icon(Icons.Rounded.Public, contentDescription = null) },
                    label = { Text(stringResource(R.string.nav_webshell)) },
                    colors = navItemColors()
                )
                NavigationBarItem(
                    selected = activeDestination == TeslaKeyDestination.SETTINGS,
                    onClick = { onSelectDestination(TeslaKeyDestination.SETTINGS) },
                    icon = { Icon(Icons.Rounded.Settings, contentDescription = null) },
                    label = { Text(stringResource(R.string.nav_settings)) },
                    colors = navItemColors()
                )
            }
        }
    ) { innerPadding ->
        androidx.compose.foundation.layout.Box(modifier = Modifier.padding(innerPadding)) {
            when (activeDestination) {
                TeslaKeyDestination.KEY -> KeyControlScreen(
                    vin = config.vin,
                    onVinChange = onVinChange,
                    hasRequiredPermissions = hasRequiredPermissions,
                    isBluetoothEnabled = isBluetoothEnabled,
                    connectionState = connectionState,
                    discoveredCars = discoveredCars,
                    enrollmentState = enrollmentState,
                    closureState = closureState,
                    passivePhoneKeyEnabled = config.passivePhoneKeyEnabled,
                    lastError = lastBleError,
                    onRequestPermissions = onRequestPermissions,
                    onEnableBluetooth = onEnableBluetooth,
                    onStartScan = onStartScan,
                    onStopScan = onStopScan,
                    onConnectCar = onConnectCar,
                    onDisconnect = onDisconnect,
                    onEnrollKey = onEnrollKey,
                    onLock = onLock,
                    onUnlockWithBiometric = onUnlockWithBiometric,
                    onTrunkWithBiometric = onTrunkWithBiometric,
                    onFrunkWithBiometric = onFrunkWithBiometric,
                    onTogglePassivePhoneKey = onTogglePassivePhoneKey
                )
                TeslaKeyDestination.TELEMETRY -> TelemetryScreen(
                    telemetry = telemetry,
                    isAsleep = isVehicleAsleep,
                    isSyncing = isSyncingTelemetry,
                    errorMessage = telemetryError,
                    onSyncNow = onSyncTelemetryNow
                )
                TeslaKeyDestination.WEBSHELL -> WebShellScreen(targetUrl = webShellUrl)
                TeslaKeyDestination.SETTINGS -> SettingsScreen(
                    config = config,
                    onSaveConfig = onSaveConfig,
                    onSignOut = onSignOut
                )
            }
        }
    }
}

@Composable
private fun navItemColors() = NavigationBarItemDefaults.colors(
    selectedIconColor = TeslaCrimson,
    selectedTextColor = TextPrimary,
    unselectedIconColor = TextSecondary,
    unselectedTextColor = TextSecondary,
    indicatorColor = TeslaCrimson.copy(alpha = 0.14f)
)
