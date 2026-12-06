package com.teslakey.companion

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.teslakey.companion.ble.TeslaBleClient
import com.teslakey.companion.ble.TeslaBleForegroundService
import com.teslakey.companion.ble.TeslaKeystoreManager
import com.teslakey.companion.ble.VinUtils
import com.teslakey.companion.data.BridgeConfig
import com.teslakey.companion.data.SecurePrefsRepository
import com.teslakey.companion.proto.VcsecProto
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

    private var activeDestination by mutableStateOf(TeslaKeyDestination.KEY)
    private var webShellUrl by mutableStateOf(BASE_TESLAMEDIA_URL)
    private var bridgeConfig by mutableStateOf(BridgeConfig())
    private var hasPermissions by mutableStateOf(false)
    private var latestTelemetry by mutableStateOf<FirebaseTelemetryPayload?>(null)
    private var isAsleep by mutableStateOf(false)
    private var isSyncing by mutableStateOf(false)
    private var telemetryError by mutableStateOf<String?>(null)

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        hasPermissions = checkAllBlePermissions()
        if (hasPermissions) {
            startConnectedDeviceService()
        }
    }

    private val enableBluetoothLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        // State refreshes automatically when Activity resumes
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        prefsRepository = SecurePrefsRepository(applicationContext)
        keystoreManager = TeslaKeystoreManager(applicationContext)
        bleClient = TeslaBleClient(applicationContext, keystoreManager)

        bridgeConfig = prefsRepository.loadBridgeConfig()
        bleClient.setActiveVin(bridgeConfig.vin)
        hasPermissions = checkAllBlePermissions()
        if (hasPermissions) {
            startConnectedDeviceService()
        }

        handleShareIntent(intent)

        setContent {
            val connectionState by bleClient.connectionState.collectAsState()
            val discoveredCars by bleClient.discoveredCars.collectAsState()
            val enrollmentState by bleClient.enrollmentState.collectAsState()
            val closureState by bleClient.closureState.collectAsState()
            val lastBleError by bleClient.lastError.collectAsState()

            TeslaKeyTheme {
                TeslaKeyApp(
                    activeDestination = activeDestination,
                    onSelectDestination = { activeDestination = it },
                    webShellUrl = webShellUrl,
                    config = bridgeConfig,
                    hasRequiredPermissions = hasPermissions,
                    isBluetoothEnabled = bleClient.isBluetoothEnabled(),
                    connectionState = connectionState,
                    discoveredCars = discoveredCars,
                    enrollmentState = enrollmentState,
                    closureState = closureState,
                    lastBleError = lastBleError,
                    telemetry = latestTelemetry,
                    isVehicleAsleep = isAsleep,
                    isSyncingTelemetry = isSyncing,
                    telemetryError = telemetryError,
                    onVinChange = { updatedVin ->
                        bridgeConfig = bridgeConfig.copy(vin = updatedVin)
                        bleClient.setActiveVin(updatedVin)
                        prefsRepository.saveBridgeConfig(bridgeConfig)
                    },
                    onRequestPermissions = {
                        permissionLauncher.launch(requiredPermissions())
                    },
                    onEnableBluetooth = {
                        enableBluetoothLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
                    },
                    onStartScan = {
                        bleClient.startScan(bridgeConfig.vin)
                    },
                    onStopScan = { bleClient.stopScan() },
                    onConnectCar = { car -> car.device?.let { bleClient.connect(it, bridgeConfig.vin) } },
                    onDisconnect = { bleClient.disconnect() },
                    onEnrollKey = { bleClient.sendAddKeyToWhitelist() },
                    onLock = { bleClient.sendRkeAction(VcsecProto.RKEAction_E.RKE_ACTION_LOCK) },
                    onUnlockWithBiometric = {
                        requireBiometricVerification {
                            bleClient.sendRkeAction(VcsecProto.RKEAction_E.RKE_ACTION_UNLOCK)
                        }
                    },
                    onTrunkWithBiometric = {
                        requireBiometricVerification {
                            bleClient.sendRearTrunkMove(VcsecProto.ClosureMoveType_E.CLOSURE_MOVE_TYPE_MOVE)
                        }
                    },
                    onFrunkWithBiometric = {
                        requireBiometricVerification {
                            bleClient.sendFrunkOpen()
                        }
                    },
                    onTogglePassivePhoneKey = { enabled ->
                        bridgeConfig = bridgeConfig.copy(passivePhoneKeyEnabled = enabled)
                        prefsRepository.setPassivePhoneKey(enabled)
                    },
                    onSyncTelemetryNow = { syncTelemetryOnce() },
                    onSaveConfig = { updated ->
                        bridgeConfig = updated
                        prefsRepository.saveBridgeConfig(updated)
                    },
                    onSignOut = {
                        bleClient.disconnect()
                        stopService(Intent(this, TeslaBleForegroundService::class.java))
                        keystoreManager.deleteKeyPair()
                        prefsRepository.clearAll()
                        bridgeConfig = BridgeConfig()
                        latestTelemetry = null
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShareIntent(intent)
    }

    private fun handleShareIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND || intent.type != "text/plain") return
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

    private fun requireBiometricVerification(onSuccess: () -> Unit) {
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
            .setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL
            )
            .build()
        prompt.authenticate(promptInfo)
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

    private fun startConnectedDeviceService() {
        val serviceIntent = Intent(this, TeslaBleForegroundService::class.java)
        ContextCompat.startForegroundService(this, serviceIntent)
    }

    private fun requiredPermissions(): Array<String> {
        val perms = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            perms += Manifest.permission.BLUETOOTH_SCAN
            perms += Manifest.permission.BLUETOOTH_CONNECT
        } else {
            perms += Manifest.permission.ACCESS_FINE_LOCATION
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms += Manifest.permission.POST_NOTIFICATIONS
        }
        return perms.toTypedArray()
    }

    private fun checkAllBlePermissions(): Boolean {
        return requiredPermissions().all {
            ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
        }
    }

    companion object {
        private const val BASE_TESLAMEDIA_URL = "https://teslamedia.onrender.com"
    }
}
