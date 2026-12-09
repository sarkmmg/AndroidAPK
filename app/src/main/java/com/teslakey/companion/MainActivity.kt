package com.teslakey.companion

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.teslakey.companion.ble.TeslaBleEngine
import com.teslakey.companion.ble.TeslaBleForegroundService
import com.teslakey.companion.ble.VinUtils
import com.teslakey.companion.data.BridgeConfig
import com.teslakey.companion.data.LocaleHelper
import com.teslakey.companion.data.SecurePrefsRepository
import com.teslakey.companion.push.TeslaMediaMessagingService
import com.teslakey.companion.telemetry.FirebaseTelemetryPayload
import com.teslakey.companion.telemetry.TelemetryBridgeRepository
import com.teslakey.companion.ui.TeslaKeyApp
import com.teslakey.companion.ui.TeslaKeyDestination
import com.teslakey.companion.ui.theme.TeslaKeyTheme
import io.github.teslablecontrol.ble.BlePermissions
import io.github.teslablecontrol.core.CommandOutcome
import io.github.teslablecontrol.core.FailureKind
import kotlinx.coroutines.launch

class MainActivity : FragmentActivity() {

    private lateinit var prefsRepository: SecurePrefsRepository
    private lateinit var bleEngine: TeslaBleEngine
    private val telemetryRepository = TelemetryBridgeRepository()

    private var activeDestination by mutableStateOf(TeslaKeyDestination.OVERVIEW)
    private var webShellUrl by mutableStateOf(BASE_TESLAMEDIA_URL)
    private var bridgeConfig by mutableStateOf(BridgeConfig())
    private var hasPermissions by mutableStateOf(false)
    private var isBluetoothEnabled by mutableStateOf(false)
    private var isLocationEnabled by mutableStateOf(false)
    private var latestTelemetry by mutableStateOf<FirebaseTelemetryPayload?>(null)
    private var isAsleep by mutableStateOf(false)
    private var isSyncing by mutableStateOf(false)
    private var telemetryError by mutableStateOf<String?>(null)
    private var firebaseSyncStatus by mutableStateOf<String?>(null)
    private var lastFirebaseUploadMs by mutableStateOf(0L)
    private var currentLanguage by mutableStateOf(LocaleHelper.LANG_KA)

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleHelper.wrapContext(newBase))
    }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        hasPermissions = checkBlePermissions()
        isBluetoothEnabled = bleEngine.isBluetoothEnabled()
        isLocationEnabled = BlePermissions.isLocationOn(this)
    }

    private val enableBluetoothLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        isBluetoothEnabled = bleEngine.isBluetoothEnabled()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        currentLanguage = LocaleHelper.getLanguage(this)

        prefsRepository = SecurePrefsRepository(applicationContext)
        bleEngine = TeslaBleEngine(applicationContext)

        bridgeConfig = prefsRepository.loadBridgeConfig()
        bleEngine.setActiveVin(bridgeConfig.vin)
        bleEngine.setPassiveProximityEnabled(bridgeConfig.passivePhoneKeyEnabled)
        hasPermissions = checkBlePermissions()
        isBluetoothEnabled = bleEngine.isBluetoothEnabled()
        isLocationEnabled = BlePermissions.isLocationOn(this)

        TeslaMediaMessagingService.registerTokenSafely(applicationContext)
        handleIncomingIntent(intent)

        setContent {
            LaunchedEffect(Unit) {
                val missing = allMissingPermissions()
                if (missing.isNotEmpty()) {
                    kotlinx.coroutines.delay(250)
                    runCatching { permissionLauncher.launch(missing) }
                }
            }
            val connectionState by bleEngine.connectionState.collectAsState()
            val discoveredCars by bleEngine.discoveredCars.collectAsState()
            val enrollmentState by bleEngine.enrollmentState.collectAsState()
            val closureState by bleEngine.closureState.collectAsState()
            val activityState by bleEngine.activityStage.collectAsState()
            val controllerState by bleEngine.controllerState.collectAsState()
            val bleTelemetry by bleEngine.bleTelemetry.collectAsState()
            val lastBleError by bleEngine.lastError.collectAsState()
            val currentRssi by bleEngine.currentRssi.collectAsState()
            val proximityStatus by bleEngine.proximityStatus.collectAsState()
            val sessionReady by bleEngine.sessionReady.collectAsState()

            LaunchedEffect(sessionReady) {
                if (sessionReady && !bridgeConfig.isKeyEnrolled) {
                    bridgeConfig = bridgeConfig.copy(isKeyEnrolled = true)
                    prefsRepository.setKeyEnrolled(true)
                }
            }

            LaunchedEffect(hasPermissions, isBluetoothEnabled, bridgeConfig.isKeyEnrolled, bridgeConfig.vin) {
                if (hasPermissions && isBluetoothEnabled && bridgeConfig.isKeyEnrolled && VinUtils.isValidVin(bridgeConfig.vin)) {
                    bleEngine.autoConnectIfRemembered(bridgeConfig.vin)
                }
            }

            // Automatically upload fresh BLE telemetry to Firebase RTDB when configured
            LaunchedEffect(bleTelemetry, bridgeConfig.firebaseDatabaseUrl) {
                val payload = bleTelemetry ?: return@LaunchedEffect
                if (bridgeConfig.firebaseDatabaseUrl.isBlank()) return@LaunchedEffect
                val now = System.currentTimeMillis()
                if (now - lastFirebaseUploadMs >= 4_000L) {
                    lastFirebaseUploadMs = now
                    val pushResult = telemetryRepository.pushBleTelemetryToFirebase(bridgeConfig, payload)
                    firebaseSyncStatus = if (pushResult.success) {
                        getString(R.string.firebase_upload_ok)
                    } else {
                        pushResult.errorMessage
                    }
                }
            }

            TeslaKeyTheme {
                TeslaKeyApp(
                    activeDestination = activeDestination,
                    onSelectDestination = { activeDestination = it },
                    webShellUrl = webShellUrl,
                    config = bridgeConfig,
                    hasRequiredPermissions = hasPermissions,
                    isBluetoothEnabled = isBluetoothEnabled,
                    isLocationEnabled = isLocationEnabled,
                    connectionState = connectionState,
                    discoveredCars = discoveredCars,
                    enrollmentState = enrollmentState,
                    closureState = closureState,
                    activityStage = activityState?.stage,
                    vehicleSnapshot = controllerState.snapshot,
                    bleTelemetry = bleTelemetry,
                    lastBleError = lastBleError,
                    currentRssi = currentRssi,
                    proximityStatus = proximityStatus,
                    sessionReady = sessionReady,
                    publicKeyPem = bleEngine.exportPublicKeyPem(),
                    currentLanguage = currentLanguage,
                    onChangeLanguage = { lang ->
                        if (lang != currentLanguage) {
                            LocaleHelper.setLanguage(this, lang)
                            currentLanguage = lang
                            recreate()
                        }
                    },
                    telemetry = latestTelemetry,
                    isVehicleAsleep = isAsleep,
                    isSyncingTelemetry = isSyncing,
                    telemetryError = telemetryError,
                    firebaseSyncStatus = firebaseSyncStatus,
                    onVinChange = { updatedVin ->
                        bridgeConfig = bridgeConfig.copy(vin = updatedVin)
                        bleEngine.setActiveVin(updatedVin)
                        prefsRepository.saveBridgeConfig(bridgeConfig)
                    },
                    onRequestPermissions = {
                        runCatching {
                            permissionLauncher.launch(allRequestedPermissions())
                        }
                    },
                    onOpenAppSettings = {
                        openAppSettings()
                    },
                    onOpenLocationSettings = {
                        openLocationSettings()
                    },
                    onEnableBluetooth = {
                        if (hasBluetoothConnectPermission()) {
                            runCatching {
                                enableBluetoothLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
                            }
                        } else {
                            permissionLauncher.launch(allRequestedPermissions())
                        }
                    },
                    onStartScan = { bleEngine.startScan(bridgeConfig.vin) },
                    onStopScan = { bleEngine.stopScan() },
                    onConnectCar = { car -> bleEngine.connect(car, bridgeConfig.vin, autoEnroll = false) },
                    onConfirmAndPairCar = { car -> bleEngine.connect(car, bridgeConfig.vin, autoEnroll = true) },
                    onConnectByMac = { mac -> bleEngine.connectByMac(mac, bridgeConfig.vin, autoEnroll = false) },
                    onDisconnect = { bleEngine.disconnect() },
                    onRefreshSession = { bleEngine.refreshSession() },
                    onEnrollKey = { bleEngine.sendAddKeyToWhitelist() },
                    onLock = { bleEngine.executeCommand("lock") },
                    onUnlockWithBiometric = {
                        executeProtectedCommand {
                            bleEngine.executeCommand("unlock")
                        }
                    },
                    onTrunkWithBiometric = {
                        executeProtectedCommand {
                            bleEngine.executeCommand("trunk-open")
                        }
                    },
                    onFrunkWithBiometric = {
                        executeProtectedCommand {
                            bleEngine.executeCommand("frunk-open")
                        }
                    },
                    onWakeVehicle = { bleEngine.executeCommand("wake") },
                    onExecuteBleCommand = { cmd, args -> bleEngine.executeCommand(cmd, args) },
                    onTogglePassivePhoneKey = { enabled ->
                        bridgeConfig = bridgeConfig.copy(passivePhoneKeyEnabled = enabled)
                        prefsRepository.setPassivePhoneKey(enabled)
                        bleEngine.setPassiveProximityEnabled(enabled)
                        if (enabled && hasPermissions) {
                            startConnectedDeviceServiceSafely()
                        }
                    },
                    onSyncTelemetryNow = { wake -> syncTelemetryOnce(wake) },
                    onSaveConfig = { updated ->
                        bridgeConfig = updated
                        bleEngine.setActiveVin(updated.vin)
                        prefsRepository.saveBridgeConfig(updated)
                    },
                    onClearWebCache = { clearWebShellCache() },
                    onResetBleKey = {
                        bleEngine.resetKeyAndClearSessions()
                        bridgeConfig = bridgeConfig.copy(isKeyEnrolled = false)
                        prefsRepository.setKeyEnrolled(false)
                        activeDestination = TeslaKeyDestination.CONNECTION
                    },
                    onSignOut = {
                        bleEngine.resetKeyAndClearSessions()
                        runCatching { stopService(Intent(this, TeslaBleForegroundService::class.java)) }
                        prefsRepository.clearAll()
                        clearWebShellCache()
                        bridgeConfig = BridgeConfig()
                        latestTelemetry = null
                        telemetryError = null
                        firebaseSyncStatus = null
                        isAsleep = false
                        activeDestination = TeslaKeyDestination.CONNECTION
                    }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        hasPermissions = checkBlePermissions()
        isBluetoothEnabled = bleEngine.isBluetoothEnabled()
        isLocationEnabled = BlePermissions.isLocationOn(this)
        if (hasPermissions && bridgeConfig.passivePhoneKeyEnabled) {
            startConnectedDeviceServiceSafely()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun clearWebShellCache() {
        runCatching {
            WebView(this).clearCache(true)
            WebStorage.getInstance().deleteAllData()
            CookieManager.getInstance().removeAllCookies(null)
            CookieManager.getInstance().flush()
        }
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.action == Intent.ACTION_VIEW) {
            val dataUri = intent.data ?: return
            if (dataUri.scheme == "https" && dataUri.host == "teslamedia.onrender.com") {
                webShellUrl = dataUri.toString()
                activeDestination = TeslaKeyDestination.WEBSHELL
                return
            }
            if (dataUri.scheme == "teslamedia") {
                val hostPart = dataUri.host.orEmpty()
                val pathPart = dataUri.encodedPath.orEmpty()
                val queryPart = dataUri.encodedQuery?.let { "?$it" }.orEmpty()
                val normalizedPath = buildString {
                    if (hostPart.isNotEmpty()) append('/').append(hostPart)
                    append(pathPart)
                }.ifEmpty { "/" }
                webShellUrl = "$BASE_TESLAMEDIA_URL$normalizedPath$queryPart"
                activeDestination = TeslaKeyDestination.WEBSHELL
                return
            }
        }

        if (intent.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
            val detectedUrl = Regex("https?://\\S+").find(sharedText)?.value

            val uriBuilder = Uri.parse(BASE_TESLAMEDIA_URL).buildUpon()
            if (!subject.isNullOrBlank()) uriBuilder.appendQueryParameter("title", subject)
            uriBuilder.appendQueryParameter("text", sharedText)
            if (!detectedUrl.isNullOrBlank()) uriBuilder.appendQueryParameter("url", detectedUrl)

            webShellUrl = uriBuilder.build().toString()
            activeDestination = TeslaKeyDestination.WEBSHELL
        }
    }

    private fun executeProtectedCommand(onSuccess: () -> Unit) {
        if (!bridgeConfig.requireBiometricConfirmation) {
            onSuccess()
            return
        }
        requireBiometricVerification(onSuccess)
    }

    private fun requireBiometricVerification(onSuccess: () -> Unit) {
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL
        val canAuth = BiometricManager.from(this).canAuthenticate(authenticators)
        if (canAuth != BiometricManager.BIOMETRIC_SUCCESS) {
            onSuccess()
            return
        }

        val executor = ContextCompat.getMainExecutor(this)
        val prompt = BiometricPrompt(
            this,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    super.onAuthenticationSucceeded(result)
                    onSuccess()
                }
            }
        )
        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle(getString(R.string.biometric_unlock_title))
            .setSubtitle(getString(R.string.biometric_unlock_subtitle))
            .setAllowedAuthenticators(authenticators)
            .build()
        runCatching { prompt.authenticate(promptInfo) }
    }

    private fun syncTelemetryOnce(wake: Boolean) {
        lifecycleScope.launch {
            isSyncing = true
            telemetryError = null
            var bleHandled = false

            if (VinUtils.isValidVin(bridgeConfig.vin)) {
                when (val outcome = bleEngine.refreshTelemetryNow(wake)) {
                    is CommandOutcome.Success -> {
                        bleHandled = true
                        isAsleep = false
                        val payload = bleEngine.bleTelemetry.value
                        if (payload != null && bridgeConfig.firebaseDatabaseUrl.isNotBlank()) {
                            val pushRes = telemetryRepository.pushBleTelemetryToFirebase(bridgeConfig, payload)
                            firebaseSyncStatus = if (pushRes.success) {
                                getString(R.string.firebase_upload_ok)
                            } else {
                                pushRes.errorMessage
                            }
                        }
                    }
                    is CommandOutcome.Failure -> {
                        if (outcome.kind == FailureKind.ASLEEP) {
                            bleHandled = true
                            isAsleep = true
                        } else {
                            telemetryError = outcome.message
                        }
                    }
                    null -> Unit
                }
            }

            if (!bleHandled && bridgeConfig.firebaseDatabaseUrl.isNotBlank()) {
                val remote = telemetryRepository.fetchFromFirebaseRtdb(bridgeConfig)
                isAsleep = remote.isAsleep
                if (remote.payload != null) {
                    latestTelemetry = remote.payload
                    telemetryError = null
                } else if (remote.errorMessage != null) {
                    telemetryError = remote.errorMessage
                }
            }

            isSyncing = false
        }
    }

    private fun startConnectedDeviceServiceSafely() {
        runCatching {
            val serviceIntent = Intent(this, TeslaBleForegroundService::class.java)
            ContextCompat.startForegroundService(this, serviceIntent)
        }
    }

    private fun openAppSettings() {
        runCatching {
            val intent = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", packageName, null)
            )
            startActivity(intent)
        }
    }

    private fun openLocationSettings() {
        runCatching {
            startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
        }
    }

    private fun allRequestedPermissions(): Array<String> {
        val perms = BlePermissions.required.toMutableList()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms += Manifest.permission.POST_NOTIFICATIONS
        }
        return perms.toTypedArray()
    }

    private fun allMissingPermissions(): Array<String> {
        val missing = BlePermissions.missing(this).toMutableList()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !BlePermissions.granted(this, Manifest.permission.POST_NOTIFICATIONS)
        ) {
            missing += Manifest.permission.POST_NOTIFICATIONS
        }
        return missing.toTypedArray()
    }

    private fun checkBlePermissions(): Boolean = BlePermissions.canScan(this)

    private fun hasBluetoothConnectPermission(): Boolean = BlePermissions.canConnect(this)

    companion object {
        private const val BASE_TESLAMEDIA_URL = "https://teslamedia.onrender.com"
    }
}
