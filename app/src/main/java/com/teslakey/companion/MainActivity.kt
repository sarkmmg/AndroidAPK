package com.teslakey.companion

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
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
import androidx.core.location.LocationManagerCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.teslakey.companion.auth.GoogleAuthManager
import com.teslakey.companion.ble.TeslaBleClient
import com.teslakey.companion.ble.TeslaBleForegroundService
import com.teslakey.companion.ble.TeslaKeystoreManager
import com.teslakey.companion.data.BridgeConfig
import com.teslakey.companion.data.LocaleHelper
import com.teslakey.companion.data.SecurePrefsRepository
import com.teslakey.companion.proto.VcsecProto
import com.teslakey.companion.push.TeslaMediaMessagingService
import com.teslakey.companion.telemetry.FirebaseTelemetryPayload
import com.teslakey.companion.telemetry.TelemetryBridgeRepository
import com.teslakey.companion.ui.TeslaKeyApp
import com.teslakey.companion.ui.TeslaKeyDestination
import com.teslakey.companion.ui.theme.TeslaKeyTheme
import kotlinx.coroutines.launch

class MainActivity : FragmentActivity() {

    private lateinit var prefsRepository: SecurePrefsRepository
    private lateinit var keystoreManager: TeslaKeystoreManager
    private lateinit var bleClient: TeslaBleClient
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
        isBluetoothEnabled = bleClient.isBluetoothEnabled()
        isLocationEnabled = checkLocationServicesEnabled()
    }

    private val enableBluetoothLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        isBluetoothEnabled = bleClient.isBluetoothEnabled()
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
        keystoreManager = TeslaKeystoreManager(applicationContext)
        bleClient = TeslaBleClient(applicationContext, keystoreManager)

        bridgeConfig = prefsRepository.loadBridgeConfig()
        bleClient.setActiveVin(bridgeConfig.vin)
        bleClient.setPassiveProximityEnabled(bridgeConfig.passivePhoneKeyEnabled)
        hasPermissions = checkBlePermissions()
        isBluetoothEnabled = bleClient.isBluetoothEnabled()
        isLocationEnabled = checkLocationServicesEnabled()

        TeslaMediaMessagingService.registerTokenSafely(applicationContext)
        handleIncomingIntent(intent)

        if (savedInstanceState == null && !hasPermissions) {
            runCatching {
                permissionLauncher.launch(allRequestedPermissions())
            }
        }

        setContent {
            val connectionState by bleClient.connectionState.collectAsState()
            val discoveredCars by bleClient.discoveredCars.collectAsState()
            val enrollmentState by bleClient.enrollmentState.collectAsState()
            val closureState by bleClient.closureState.collectAsState()
            val lastBleError by bleClient.lastError.collectAsState()
            val currentRssi by bleClient.currentRssi.collectAsState()
            val proximityStatus by bleClient.proximityStatus.collectAsState()
            val sessionReady by bleClient.sessionReady.collectAsState()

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
                    lastBleError = lastBleError,
                    currentRssi = currentRssi,
                    proximityStatus = proximityStatus,
                    sessionReady = sessionReady,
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
                        bleClient.setActiveVin(updatedVin)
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
                    onStartScan = {
                        bleClient.startScan(bridgeConfig.vin)
                    },
                    onStopScan = { bleClient.stopScan() },
                    onConnectCar = { car -> car.device?.let { bleClient.connect(it, bridgeConfig.vin) } },
                    onConfirmAndPairCar = { car -> car.device?.let { bleClient.connect(it, bridgeConfig.vin, autoEnroll = true) } },
                    onConnectByMac = { mac -> bleClient.connectByMac(mac, bridgeConfig.vin) },
                    onDisconnect = { bleClient.disconnect() },
                    onRefreshSession = { bleClient.refreshSession() },
                    onEnrollKey = { bleClient.sendAddKeyToWhitelist() },
                    onLock = { bleClient.sendRkeAction(VcsecProto.RKEAction_E.RKE_ACTION_LOCK) },
                    onUnlockWithBiometric = {
                        executeProtectedCommand {
                            bleClient.sendRkeAction(VcsecProto.RKEAction_E.RKE_ACTION_UNLOCK)
                        }
                    },
                    onTrunkWithBiometric = {
                        executeProtectedCommand {
                            bleClient.sendRearTrunkMove(VcsecProto.ClosureMoveType_E.CLOSURE_MOVE_TYPE_MOVE)
                        }
                    },
                    onFrunkWithBiometric = {
                        executeProtectedCommand {
                            bleClient.sendFrunkOpen()
                        }
                    },
                    onTogglePassivePhoneKey = { enabled ->
                        bridgeConfig = bridgeConfig.copy(passivePhoneKeyEnabled = enabled)
                        prefsRepository.setPassivePhoneKey(enabled)
                        bleClient.setPassiveProximityEnabled(enabled)
                        if (enabled && hasPermissions) {
                            startConnectedDeviceServiceSafely()
                        }
                    },
                    onSyncTelemetryNow = { syncTelemetryOnce() },
                    onSaveConfig = { updated ->
                        bridgeConfig = updated
                        bleClient.setActiveVin(updated.vin)
                        prefsRepository.saveBridgeConfig(updated)
                    },
                    onGoogleSignIn = { triggerGoogleSignIn() },
                    onClearWebCache = { clearWebShellCache() },
                    onGoogleAuthTokenSynced = { token ->
                        if (token.isNotBlank() && token != bridgeConfig.googleAccessToken) {
                            bridgeConfig = bridgeConfig.copy(googleAccessToken = token)
                            prefsRepository.saveGoogleAccessToken(token)
                        }
                    },
                    onSignOut = {
                        bleClient.disconnect()
                        runCatching { stopService(Intent(this, TeslaBleForegroundService::class.java)) }
                        keystoreManager.deleteKeyPair()
                        prefsRepository.clearAll()
                        clearWebShellCache()
                        bridgeConfig = BridgeConfig()
                        latestTelemetry = null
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
        isBluetoothEnabled = bleClient.isBluetoothEnabled()
        isLocationEnabled = checkLocationServicesEnabled()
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
            // Device has no PIN/biometric configured; allow fallback or inform user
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

    private fun syncTelemetryOnce() {
        lifecycleScope.launch {
            isSyncing = true
            telemetryError = null
            val result = telemetryRepository.pollAndForward(bridgeConfig)
            isSyncing = false
            isAsleep = result.isAsleep
            if (result.payload != null) {
                latestTelemetry = result.payload
            }
            telemetryError = result.errorMessage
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

    private fun checkLocationServicesEnabled(): Boolean {
        val manager = getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return true
        return LocationManagerCompat.isLocationEnabled(manager)
    }

    /**
     * Permissions strictly required for BLE scanning and connecting to Tesla iBeacons.
     * On Android 12+ (API 31+), BLUETOOTH_SCAN + BLUETOOTH_CONNECT appear under "Nearby devices",
     * and ACCESS_FINE_LOCATION is required because neverForLocation drops Tesla's iBeacon packets.
     */
    private fun requiredBlePermissions(): Array<String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.ACCESS_FINE_LOCATION
            )
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }

    private fun allRequestedPermissions(): Array<String> {
        val perms = requiredBlePermissions().toMutableList()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            perms += Manifest.permission.ACCESS_COARSE_LOCATION
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms += Manifest.permission.POST_NOTIFICATIONS
        }
        return perms.toTypedArray()
    }

    private fun checkBlePermissions(): Boolean {
        return requiredBlePermissions().all {
            ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun hasBluetoothConnectPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    companion object {
        private const val BASE_TESLAMEDIA_URL = "https://teslamedia.onrender.com"
    }
}
