package com.teslakey.companion

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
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
import com.teslakey.companion.auth.GoogleAuthManager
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
    private val googleAuthManager = GoogleAuthManager()

    private var activeDestination by mutableStateOf(TeslaKeyDestination.KEY)
    private var webShellUrl by mutableStateOf(BASE_TESLAMEDIA_URL)
    private var bridgeConfig by mutableStateOf(BridgeConfig())
    private var hasPermissions by mutableStateOf(false)
    private var isBluetoothEnabled by mutableStateOf(false)
    private var isLocationEnabled by mutableStateOf(false)
    private var latestTelemetry by mutableStateOf<FirebaseTelemetryPayload?>(null)
    private var isAsleep by mutableStateOf(false)
    private var isSyncing by mutableStateOf(false)
    private var telemetryError by mutableStateOf<String?>(null)
    private var authError by mutableStateOf<String?>(null)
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

    private val googleAuthResolutionLauncher = registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { activityResult ->
        val authResult = googleAuthManager.extractResultFromIntent(this, activityResult.data)
        if (authResult != null) {
            completeGoogleAuthResult(authResult)
        } else {
            authError = "Google sign-in was cancelled or failed."
        }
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

        if (savedInstanceState == null && !hasPermissions) {
            runCatching {
                permissionLauncher.launch(allRequestedPermissions())
            }
        }

        setContent {
            val connectionState by bleEngine.connectionState.collectAsState()
            val discoveredCars by bleEngine.discoveredCars.collectAsState()
            val enrollmentState by bleEngine.enrollmentState.collectAsState()
            val closureState by bleEngine.closureState.collectAsState()
            val activityStage by bleEngine.activityStage.collectAsState()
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
                    activityStage = activityStage,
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
                    authError = authError,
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
                            bleEngine.executeCommand("trunk-move")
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
                    onGoogleSignIn = { triggerGoogleSignIn() },
                    onClearWebCache = { clearWebShellCache() },
                    onResetBleKey = {
                        bleEngine.resetKeyAndClearSessions()
                        bridgeConfig = bridgeConfig.copy(isKeyEnrolled = false)
                        prefsRepository.setKeyEnrolled(false)
                        activeDestination = TeslaKeyDestination.KEY
                    },
                    onGoogleAuthTokenSynced = { token ->
                        if (token.isNotBlank() && token != bridgeConfig.googleAccessToken) {
                            bridgeConfig = bridgeConfig.copy(googleAccessToken = token)
                            prefsRepository.saveGoogleAccessToken(token)
                        }
                    },
                    onSignOut = {
                        bleEngine.resetKeyAndClearSessions()
                        runCatching { stopService(Intent(this, TeslaBleForegroundService::class.java)) }
                        prefsRepository.clearAll()
                        clearWebShellCache()
                        bridgeConfig = BridgeConfig()
                        latestTelemetry = null
                        telemetryError = null
                        isAsleep = false
                        authError = null
                        activeDestination = TeslaKeyDestination.KEY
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
        val existingSession = bridgeConfig.toGoogleSession()
        if (bridgeConfig.googleTokenExpiresAt > 0L && existingSession != null && existingSession.isNearExpiry()) {
            triggerGoogleSignIn(silentOnly = true)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun triggerGoogleSignIn(silentOnly: Boolean = false) {
        authError = null
        googleAuthManager.requestAuthorization(
            activity = this,
            resolutionLauncher = if (silentOnly) null else googleAuthResolutionLauncher,
            onAuthorized = { result -> completeGoogleAuthResult(result) },
            onError = { err ->
                if (!silentOnly) {
                    authError = err
                }
            }
        )
    }

    private fun completeGoogleAuthResult(result: com.google.android.gms.auth.api.identity.AuthorizationResult) {
        lifecycleScope.launch {
            val session = googleAuthManager.completeSessionFromResult(result)
            if (session != null) {
                authError = null
                prefsRepository.saveGoogleAuthSession(session)
                bridgeConfig = bridgeConfig.copy(
                    googleAccessToken = session.accessToken,
                    googleTokenExpiresAt = session.expiresAt,
                    googleUserName = session.user.name,
                    googleUserEmail = session.user.email,
                    googleUserPicture = session.user.picture
                )
            } else {
                authError = "Failed to extract Google access token."
            }
        }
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
                    }
                    is CommandOutcome.Failure -> {
                        if (outcome.kind == FailureKind.ASLEEP) {
                            bleHandled = true
                            isAsleep = true
                        } else if (bridgeConfig.googleAccessToken.isBlank()) {
                            telemetryError = outcome.message
                        }
                    }
                    null -> Unit
                }
            }

            if (bridgeConfig.googleAccessToken.isNotBlank()) {
                val result = telemetryRepository.pollAndForward(bridgeConfig)
                if (!bleHandled) {
                    isAsleep = result.isAsleep
                    telemetryError = result.errorMessage
                }
                if (result.payload != null) {
                    latestTelemetry = result.payload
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

    private fun checkBlePermissions(): Boolean = BlePermissions.canScan(this)

    private fun hasBluetoothConnectPermission(): Boolean = BlePermissions.canConnect(this)

    companion object {
        private const val BASE_TESLAMEDIA_URL = "https://teslamedia.onrender.com"
    }
}
