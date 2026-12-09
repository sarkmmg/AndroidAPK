package com.teslakey.companion.ui

import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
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
import io.github.teslablecontrol.core.Stage
import io.github.teslablecontrol.core.VehicleSnapshot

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
    isLocationEnabled: Boolean,
    connectionState: BleConnectionState,
    discoveredCars: List<DiscoveredTesla>,
    enrollmentState: EnrollmentState,
    closureState: VehicleClosureState,
    activityStage: Stage?,
    vehicleSnapshot: VehicleSnapshot,
    bleTelemetry: FirebaseTelemetryPayload?,
    lastBleError: String?,
    currentRssi: Int?,
    proximityStatus: String?,
    sessionReady: Boolean,
    publicKeyPem: String?,
    currentLanguage: String,
    onChangeLanguage: (String) -> Unit,
    telemetry: FirebaseTelemetryPayload?,
    isVehicleAsleep: Boolean,
    isSyncingTelemetry: Boolean,
    telemetryError: String?,
    authError: String?,
    onVinChange: (String) -> Unit,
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
    onTogglePassivePhoneKey: (Boolean) -> Unit,
    onSyncTelemetryNow: (Boolean) -> Unit,
    onSaveConfig: (BridgeConfig) -> Unit,
    onGoogleSignIn: () -> Unit,
    onClearWebCache: () -> Unit,
    onResetBleKey: () -> Unit,
    onGoogleAuthTokenSynced: (String) -> Unit,
    onSignOut: () -> Unit
) {
    val isVehicleConfirmed = sessionReady || config.isKeyEnrolled
    val mergedTelemetry = bleTelemetry ?: telemetry
    val effectiveAsleep = vehicleSnapshot.isAsleep ?: isVehicleAsleep

    Scaffold(
        containerColor = ObsidianBackground,
        bottomBar = {
            if (isVehicleConfirmed) {
                NavigationBar(containerColor = SurfaceCard) {
                    NavigationBarItem(
                        selected = activeDestination == TeslaKeyDestination.KEY,
                        onClick = { onSelectDestination(TeslaKeyDestination.KEY) },
                        icon = { Icon(Icons.Rounded.Key, contentDescription = null) },
                        label = {
                            Text(
                                text = stringResource(R.string.nav_key),
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                fontSize = 9.sp
                            )
                        },
                        colors = navItemColors()
                    )
                    NavigationBarItem(
                        selected = activeDestination == TeslaKeyDestination.TELEMETRY,
                        onClick = { onSelectDestination(TeslaKeyDestination.TELEMETRY) },
                        icon = { Icon(Icons.Rounded.DirectionsCar, contentDescription = null) },
                        label = {
                            Text(
                                text = stringResource(R.string.nav_telemetry),
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                fontSize = 9.sp
                            )
                        },
                        colors = navItemColors()
                    )
                    NavigationBarItem(
                        selected = activeDestination == TeslaKeyDestination.WEBSHELL,
                        onClick = { onSelectDestination(TeslaKeyDestination.WEBSHELL) },
                        icon = { Icon(Icons.Rounded.Public, contentDescription = null) },
                        label = {
                            Text(
                                text = stringResource(R.string.nav_webshell),
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                fontSize = 9.sp
                            )
                        },
                        colors = navItemColors()
                    )
                    NavigationBarItem(
                        selected = activeDestination == TeslaKeyDestination.SETTINGS,
                        onClick = { onSelectDestination(TeslaKeyDestination.SETTINGS) },
                        icon = { Icon(Icons.Rounded.Settings, contentDescription = null) },
                        label = {
                            Text(
                                text = stringResource(R.string.nav_settings),
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                fontSize = 9.sp
                            )
                        },
                        colors = navItemColors()
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(modifier = Modifier.padding(innerPadding)) {
            val effectiveDestination = if (isVehicleConfirmed) activeDestination else TeslaKeyDestination.KEY
            when (effectiveDestination) {
                TeslaKeyDestination.KEY -> KeyControlScreen(
                    vin = config.vin,
                    onVinChange = onVinChange,
                    hasRequiredPermissions = hasRequiredPermissions,
                    isBluetoothEnabled = isBluetoothEnabled,
                    isLocationEnabled = isLocationEnabled,
                    connectionState = connectionState,
                    discoveredCars = discoveredCars,
                    enrollmentState = enrollmentState,
                    closureState = closureState,
                    activityStage = activityStage,
                    passivePhoneKeyEnabled = config.passivePhoneKeyEnabled,
                    lastError = lastBleError,
                    currentRssi = currentRssi,
                    proximityStatus = proximityStatus,
                    sessionReady = sessionReady,
                    isVehicleConfirmed = isVehicleConfirmed,
                    currentLanguage = currentLanguage,
                    onChangeLanguage = onChangeLanguage,
                    onRequestPermissions = onRequestPermissions,
                    onOpenAppSettings = onOpenAppSettings,
                    onOpenLocationSettings = onOpenLocationSettings,
                    onEnableBluetooth = onEnableBluetooth,
                    onStartScan = onStartScan,
                    onStopScan = onStopScan,
                    onConnectCar = onConnectCar,
                    onConfirmAndPairCar = onConfirmAndPairCar,
                    onConnectByMac = onConnectByMac,
                    onDisconnect = onDisconnect,
                    onRefreshSession = onRefreshSession,
                    onEnrollKey = onEnrollKey,
                    onLock = onLock,
                    onUnlockWithBiometric = onUnlockWithBiometric,
                    onTrunkWithBiometric = onTrunkWithBiometric,
                    onFrunkWithBiometric = onFrunkWithBiometric,
                    onWakeVehicle = onWakeVehicle,
                    onExecuteBleCommand = onExecuteBleCommand,
                    onTogglePassivePhoneKey = onTogglePassivePhoneKey
                )
                TeslaKeyDestination.TELEMETRY -> TelemetryScreen(
                    telemetry = mergedTelemetry,
                    snapshot = vehicleSnapshot,
                    isAsleep = effectiveAsleep,
                    isSyncing = isSyncingTelemetry,
                    errorMessage = telemetryError,
                    onSyncNow = onSyncTelemetryNow
                )
                TeslaKeyDestination.WEBSHELL -> WebShellScreen(
                    targetUrl = webShellUrl,
                    googleSession = config.toGoogleSession(),
                    shareLocationWithWebShell = config.shareLocationWithWebShell,
                    onGoogleSignInClick = onGoogleSignIn,
                    onGoogleAuthTokenSynced = onGoogleAuthTokenSynced
                )
                TeslaKeyDestination.SETTINGS -> SettingsScreen(
                    config = config,
                    currentLanguage = currentLanguage,
                    authError = authError,
                    publicKeyPem = publicKeyPem,
                    onChangeLanguage = onChangeLanguage,
                    onGoogleSignIn = onGoogleSignIn,
                    onClearWebCache = onClearWebCache,
                    onResetBleKey = onResetBleKey,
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
