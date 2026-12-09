package com.teslakey.companion.ble

import android.bluetooth.BluetoothManager
import android.content.Context
import com.teslakey.companion.telemetry.FirebaseTelemetryPayload
import com.teslakey.companion.telemetry.VehicleSnapshotMapper
import io.github.teslablecontrol.ble.BleLinkFactory
import io.github.teslablecontrol.ble.BlePermissions
import io.github.teslablecontrol.ble.VehicleScanner
import io.github.teslablecontrol.core.Activity
import io.github.teslablecontrol.core.CommandOutcome
import io.github.teslablecontrol.core.ControllerState
import io.github.teslablecontrol.core.FailureKind
import io.github.teslablecontrol.core.LinkStatus
import io.github.teslablecontrol.core.RealVehicleController
import io.github.teslablecontrol.core.Stage
import io.github.teslablecontrol.core.VehicleSnapshot
import io.github.teslablecontrol.data.CarModel
import io.github.teslablecontrol.data.DiagnosticsLog
import io.github.teslablecontrol.data.FileSessionStore
import io.github.teslablecontrol.data.ProfileStore
import io.github.teslablecontrol.data.VehicleProfile
import io.github.teslablecontrol.keys.KeyManager
import io.github.teslablecontrol.protocol.transport.TeslaBle
import io.github.teslablecontrol.protocol.vehicle.StateCategory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

/**
 * Facade connecting TeslaKey Companion's Compose UI to StrajnarFilip/tesla-ble-control's
 * proven BLE link, VCSEC/Infotainment session crypto, and direct offline telemetry engine.
 */
class TeslaBleEngine(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val diagnosticsLog = DiagnosticsLog()
    val keyManager = KeyManager(context)
    val sessionStore = FileSessionStore(File(context.noBackupFilesDir, "sessions"))
    val profileStore = ProfileStore(context, scope)
    val scanner = VehicleScanner(context, diagnosticsLog)

    private val linkFactory = BleLinkFactory(
        context = context,
        profiles = profileStore,
        scanner = scanner,
        log = diagnosticsLog,
        rememberAddress = { vin, address ->
            rememberVehicleAddress(vin, address)
        }
    )

    private val controllerLock = Any()
    private var controller: RealVehicleController? = null
    private var controllerObserveJob: Job? = null
    private var scanJob: Job? = null
    private var activeVin: String = ""
    @Volatile
    private var autoTelemetrySyncedForLink: Boolean = false
    @Volatile
    private var autoConnectAttempted: Boolean = false

    private val _connectionState = MutableStateFlow(BleConnectionState.DISCONNECTED)
    val connectionState: StateFlow<BleConnectionState> = _connectionState.asStateFlow()

    private val _discoveredCars = MutableStateFlow<List<DiscoveredTesla>>(emptyList())
    val discoveredCars: StateFlow<List<DiscoveredTesla>> = _discoveredCars.asStateFlow()

    private val _enrollmentState = MutableStateFlow(EnrollmentState.NOT_ENROLLED)
    val enrollmentState: StateFlow<EnrollmentState> = _enrollmentState.asStateFlow()

    private val _closureState = MutableStateFlow(VehicleClosureState())
    val closureState: StateFlow<VehicleClosureState> = _closureState.asStateFlow()

    private val _sessionReady = MutableStateFlow(false)
    val sessionReady: StateFlow<Boolean> = _sessionReady.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    private val _currentRssi = MutableStateFlow<Int?>(null)
    val currentRssi: StateFlow<Int?> = _currentRssi.asStateFlow()

    private val _proximityStatus = MutableStateFlow<String?>(null)
    val proximityStatus: StateFlow<String?> = _proximityStatus.asStateFlow()

    private val _controllerState = MutableStateFlow(ControllerState())
    val controllerState: StateFlow<ControllerState> = _controllerState.asStateFlow()

    private val _bleTelemetry = MutableStateFlow<FirebaseTelemetryPayload?>(null)
    val bleTelemetry: StateFlow<FirebaseTelemetryPayload?> = _bleTelemetry.asStateFlow()

    private val _activityStage = MutableStateFlow<Activity?>(null)
    val activityStage: StateFlow<Activity?> = _activityStage.asStateFlow()

    private var passiveProximityEnabled: Boolean = false

    fun isBluetoothEnabled(): Boolean {
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
        return adapter?.isEnabled == true
    }

    fun setPassiveProximityEnabled(enabled: Boolean) {
        passiveProximityEnabled = enabled
    }

    fun setActiveVin(vin: String) {
        val normalized = vin.trim().uppercase(Locale.US)
        if (normalized == activeVin && controller != null) return
        activeVin = normalized

        // Re-evaluate expected VIN highlight on any already discovered BLE cards.
        val expected = expectedLocalName(normalized)
        _discoveredCars.update { current ->
            current.map { car ->
                car.copy(isExpectedVinMatch = expected != null && car.localName.equals(expected, ignoreCase = true))
            }.sortedWith(
                compareByDescending<DiscoveredTesla> { it.isExpectedVinMatch }
                    .thenByDescending { it.rssi }
            )
        }

        if (VinUtils.isValidVin(normalized)) {
            swapController(normalized)
        }
    }

    fun startScan(vin: String) {
        setActiveVin(vin)
        if (!BlePermissions.canScan(context)) {
            _lastError.value = "Bluetooth / Location permission is missing."
            return
        }
        if (!BlePermissions.isBluetoothOn(context)) {
            _lastError.value = "Bluetooth is turned off."
            return
        }
        if (!BlePermissions.isLocationOn(context)) {
            _lastError.value = "Location services must be enabled for BLE scan."
            return
        }

        scanJob?.cancel()
        _lastError.value = null
        _discoveredCars.value = emptyList()
        _connectionState.value = BleConnectionState.SCANNING

        val expected = expectedLocalName(activeVin)
        diagnosticsLog.info("Scanning for Tesla BLE devices${expected?.let { " (target $it)" } ?: ""}")

        scanJob = scope.launch {
            try {
                scanner.sightings(null).collect { sighting ->
                    val isMatch = expected != null && sighting.name.equals(expected, ignoreCase = true)
                    val entry = DiscoveredTesla(
                        device = sighting.device,
                        localName = sighting.name,
                        address = sighting.device.address,
                        rssi = sighting.rssi,
                        isExpectedVinMatch = isMatch,
                        isConnectable = sighting.connectable
                    )
                    if (isMatch) {
                        _currentRssi.value = sighting.rssi
                    }
                    _discoveredCars.update { list ->
                        val updated = list.filterNot { it.address.equals(entry.address, ignoreCase = true) } + entry
                        updated.sortedWith(
                            compareByDescending<DiscoveredTesla> { it.isExpectedVinMatch }
                                .thenByDescending { it.rssi }
                        )
                    }
                }
            } catch (t: Throwable) {
                _lastError.value = t.message ?: "Bluetooth scan failed"
                if (_connectionState.value == BleConnectionState.SCANNING) {
                    _connectionState.value = BleConnectionState.DISCONNECTED
                }
            }
        }
    }

    fun stopScan() {
        scanJob?.cancel()
        scanJob = null
        if (_connectionState.value == BleConnectionState.SCANNING) {
            _connectionState.value = BleConnectionState.DISCONNECTED
        }
    }

    fun connect(car: DiscoveredTesla, vin: String, autoEnroll: Boolean = false) {
        val targetVin = resolveVinForAction(vin) ?: return
        stopScan()
        _lastError.value = null
        scope.launch {
            rememberVehicleAddress(targetVin, car.address)
            val ctrl = ensureController(targetVin)
            if (autoEnroll) {
                keyManager.getOrCreateKey()
                when (val outcome = ctrl.requestPairing("owner")) {
                    is CommandOutcome.Success -> {
                        _enrollmentState.value = EnrollmentState.REQUEST_SENT_TAP_KEYCARD
                        _lastError.value = null
                    }
                    is CommandOutcome.Failure -> {
                        _lastError.value = outcome.message
                    }
                }
            } else {
                when (val outcome = ctrl.connect()) {
                    is CommandOutcome.Success -> {
                        _lastError.value = null
                        val paired = ctrl.checkPaired()
                        if (paired == true) {
                            _enrollmentState.value = EnrollmentState.ENROLLED
                            _sessionReady.value = true
                            autoTelemetrySyncedForLink = true
                            ctrl.refreshBodyState()
                            val refreshRes = ctrl.refresh(TELEMETRY_CATEGORIES, wake = false)
                            if (refreshRes is CommandOutcome.Failure && refreshRes.kind != FailureKind.ASLEEP) {
                                _lastError.value = refreshRes.message
                            }
                        }
                    }
                    is CommandOutcome.Failure -> {
                        _lastError.value = outcome.message
                    }
                }
            }
        }
    }

    fun autoConnectIfRemembered(vin: String) {
        if (autoConnectAttempted) return
        val normalized = vin.trim().uppercase(Locale.US)
        if (!VinUtils.isValidVin(normalized)) return
        if (!BlePermissions.canConnect(context) || !BlePermissions.isBluetoothOn(context)) return
        val savedAddress = profileStore.find(normalized)?.bleAddress ?: return
        if (_connectionState.value == BleConnectionState.CONNECTED || _connectionState.value == BleConnectionState.CONNECTING) {
            return
        }
        autoConnectAttempted = true
        setActiveVin(normalized)
        scope.launch {
            val ctrl = ensureController(normalized)
            diagnosticsLog.info("Auto-connecting to remembered vehicle $savedAddress")
            if (ctrl.connect() is CommandOutcome.Success) {
                if (ctrl.checkPaired() == true) {
                    _enrollmentState.value = EnrollmentState.ENROLLED
                    _sessionReady.value = true
                    autoTelemetrySyncedForLink = true
                    ctrl.refreshBodyState()
                    ctrl.refresh(TELEMETRY_CATEGORIES, wake = false)
                }
            }
        }
    }

    fun connectByMac(mac: String, vin: String, autoEnroll: Boolean = false) {
        val cleanMac = mac.trim().uppercase(Locale.US)
        if (!MAC_REGEX.matches(cleanMac)) {
            _lastError.value = "Invalid MAC address format (expected AA:BB:CC:DD:EE:FF)."
            return
        }
        val targetVin = resolveVinForAction(vin) ?: return
        stopScan()
        _lastError.value = null
        scope.launch {
            rememberVehicleAddress(targetVin, cleanMac)
            val ctrl = ensureController(targetVin)
            if (autoEnroll) {
                keyManager.getOrCreateKey()
                when (val outcome = ctrl.requestPairing("owner")) {
                    is CommandOutcome.Success -> {
                        _enrollmentState.value = EnrollmentState.REQUEST_SENT_TAP_KEYCARD
                    }
                    is CommandOutcome.Failure -> {
                        _lastError.value = outcome.message
                    }
                }
            } else {
                when (val outcome = ctrl.connect()) {
                    is CommandOutcome.Success -> {
                        val paired = ctrl.checkPaired()
                        if (paired == true) {
                            _enrollmentState.value = EnrollmentState.ENROLLED
                            _sessionReady.value = true
                            autoTelemetrySyncedForLink = true
                            ctrl.refreshBodyState()
                            ctrl.refresh(TELEMETRY_CATEGORIES, wake = false)
                        }
                    }
                    is CommandOutcome.Failure -> {
                        _lastError.value = outcome.message
                    }
                }
            }
        }
    }

    fun disconnect() {
        stopScan()
        synchronized(controllerLock) {
            controller?.disconnect()
        }
        _connectionState.value = BleConnectionState.DISCONNECTED
        _sessionReady.value = false
    }

    fun sendAddKeyToWhitelist() {
        val targetVin = resolveVinForAction(activeVin) ?: return
        _lastError.value = null
        scope.launch {
            keyManager.getOrCreateKey()
            val ctrl = ensureController(targetVin)
            when (val outcome = ctrl.requestPairing("owner")) {
                is CommandOutcome.Success -> {
                    _enrollmentState.value = EnrollmentState.REQUEST_SENT_TAP_KEYCARD
                    _lastError.value = null
                }
                is CommandOutcome.Failure -> {
                    _lastError.value = outcome.message
                }
            }
        }
    }

    fun refreshSession() {
        val targetVin = resolveVinForAction(activeVin) ?: return
        _lastError.value = null
        scope.launch {
            keyManager.getOrCreateKey()
            val ctrl = ensureController(targetVin)
            val paired = ctrl.checkPaired()
            when (paired) {
                true -> {
                    _enrollmentState.value = EnrollmentState.ENROLLED
                    _sessionReady.value = true
                    _lastError.value = null
                    ctrl.refreshBodyState()
                    ctrl.refresh(TELEMETRY_CATEGORIES, wake = false)
                }
                false -> {
                    _sessionReady.value = false
                    _lastError.value = "Key not confirmed yet. Hold NFC card on console and confirm on car screen."
                }
                null -> {
                    _lastError.value = ctrl.state.value.lastFailure?.message
                        ?: "Could not verify key status over BLE."
                }
            }
        }
    }

    fun executeCommand(commandId: String, args: Map<String, String> = emptyMap()) {
        val targetVin = resolveVinForAction(activeVin) ?: return
        _lastError.value = null
        scope.launch {
            val ctrl = ensureController(targetVin)
            when (val outcome = ctrl.execute(commandId, args)) {
                is CommandOutcome.Success -> {
                    _lastError.value = null
                }
                is CommandOutcome.Failure -> {
                    _lastError.value = outcome.message
                    if (outcome.kind == FailureKind.NOT_PAIRED) {
                        _sessionReady.value = false
                        _enrollmentState.value = EnrollmentState.NOT_ENROLLED
                    }
                }
            }
        }
    }

    suspend fun refreshTelemetryNow(wake: Boolean): CommandOutcome? {
        val targetVin = activeVin
        if (!VinUtils.isValidVin(targetVin)) {
            _lastError.value = "Enter a valid 17-character VIN first."
            return null
        }
        val ctrl = ensureController(targetVin)
        ctrl.refreshBodyState()
        val outcome = ctrl.refresh(TELEMETRY_CATEGORIES, wake = wake)
        if (outcome is CommandOutcome.Failure && outcome.kind != FailureKind.ASLEEP) {
            _lastError.value = outcome.message
        } else if (outcome is CommandOutcome.Success) {
            _lastError.value = null
        }
        return outcome
    }

    fun resetKeyAndClearSessions() {
        stopScan()
        synchronized(controllerLock) {
            controller?.resetKey()
        }
        keyManager.replaceWithNewKey()
        _enrollmentState.value = EnrollmentState.NOT_ENROLLED
        _sessionReady.value = false
        _connectionState.value = BleConnectionState.DISCONNECTED
        _bleTelemetry.value = null
        _lastError.value = null
    }

    fun exportPublicKeyPem(): String? = keyManager.publicKeyPem()

    private fun resolveVinForAction(vin: String): String? {
        val normalized = vin.trim().uppercase(Locale.US).ifEmpty { activeVin }
        if (!VinUtils.isValidVin(normalized)) {
            _lastError.value = "Enter a valid 17-character VIN first."
            return null
        }
        val info = VinUtils.parseVinInfo(normalized)
        if (info != null && !info.isBlePhoneKeySupported) {
            _lastError.value = "Pre-2021 Model S and Model X do not support Tesla BLE Phone Key."
            return null
        }
        setActiveVin(normalized)
        return normalized
    }

    private fun ensureController(vin: String): RealVehicleController {
        synchronized(controllerLock) {
            val current = controller
            if (current != null && current.vin == vin) return current
        }
        return swapController(vin)
    }

    private fun swapController(vin: String): RealVehicleController {
        val next = RealVehicleController(
            vin = vin,
            linkFactory = linkFactory,
            keyProvider = { keyManager.currentKey() },
            sessionStore = sessionStore,
            scope = scope,
            log = diagnosticsLog
        )
        val old: RealVehicleController?
        val prevJob: Job?
        synchronized(controllerLock) {
            old = controller
            prevJob = controllerObserveJob
            controller = next
            controllerObserveJob = scope.launch {
                next.state.collect { state ->
                    applyControllerState(state)
                }
            }
        }
        prevJob?.cancel()
        old?.disconnect()
        return next
    }

    private fun applyControllerState(state: ControllerState) {
        _controllerState.value = state
        _activityStage.value = state.activity

        if (scanJob == null) {
            _connectionState.value = when (state.link) {
                LinkStatus.DISCONNECTED -> BleConnectionState.DISCONNECTED
                LinkStatus.CONNECTING -> BleConnectionState.CONNECTING
                LinkStatus.CONNECTED -> BleConnectionState.CONNECTED
            }
        } else if (state.link != LinkStatus.DISCONNECTED) {
            _connectionState.value = when (state.link) {
                LinkStatus.CONNECTING -> BleConnectionState.CONNECTING
                LinkStatus.CONNECTED -> BleConnectionState.CONNECTED
                LinkStatus.DISCONNECTED -> BleConnectionState.SCANNING
            }
        }

        if (state.link == LinkStatus.DISCONNECTED) {
            autoTelemetrySyncedForLink = false
        }

        if (state.keyPaired == true) {
            _sessionReady.value = true
            _enrollmentState.value = EnrollmentState.ENROLLED
            if (!autoTelemetrySyncedForLink &&
                state.link == LinkStatus.CONNECTED &&
                (state.snapshot.charge == null || state.snapshot.climate == null)
            ) {
                autoTelemetrySyncedForLink = true
                val targetVin = activeVin
                if (VinUtils.isValidVin(targetVin)) {
                    scope.launch {
                        val ctrl = ensureController(targetVin)
                        ctrl.refresh(TELEMETRY_CATEGORIES, wake = false)
                    }
                }
            }
        } else if (state.keyPaired == false && _enrollmentState.value == EnrollmentState.ENROLLED) {
            _sessionReady.value = false
            _enrollmentState.value = EnrollmentState.NOT_ENROLLED
        }

        val snap: VehicleSnapshot = state.snapshot
        _closureState.value = VehicleClosureState(
            locked = snap.isLocked ?: _closureState.value.locked,
            frunkOpen = snap.isFrunkOpen ?: _closureState.value.frunkOpen,
            trunkOpen = snap.isTrunkOpen ?: _closureState.value.trunkOpen,
            chargePortOpen = snap.isChargePortOpen ?: _closureState.value.chargePortOpen,
            isAwake = snap.isAsleep == false
        )

        VehicleSnapshotMapper.toTelemetryPayload(snap, _bleTelemetry.value)?.let { mapped ->
            _bleTelemetry.value = mapped
        }
    }

    private suspend fun rememberVehicleAddress(vin: String, address: String) {
        val normalizedVin = vin.trim().uppercase(Locale.US)
        val existing = profileStore.find(normalizedVin)
        if (existing != null) {
            profileStore.update(normalizedVin) { it.copy(bleAddress = address) }
        } else {
            val info = VinUtils.parseVinInfo(normalizedVin)
            val model = when (info?.modelCode) {
                'Y' -> CarModel.MODEL_Y
                '3' -> CarModel.MODEL_3
                'S' -> CarModel.MODEL_S
                'X' -> CarModel.MODEL_X
                'C' -> CarModel.CYBERTRUCK
                else -> CarModel.OTHER
            }
            profileStore.upsert(
                VehicleProfile(
                    vin = normalizedVin,
                    name = info?.modelName ?: normalizedVin.takeLast(6),
                    model = model,
                    role = "owner",
                    bleAddress = address
                )
            )
        }
    }

    private fun expectedLocalName(vin: String): String? {
        if (!VinUtils.isValidVin(vin)) return null
        val info = VinUtils.parseVinInfo(vin)
        if (info != null && !info.isBlePhoneKeySupported) return null
        return TeslaBle.localName(vin)
    }

    companion object {
        private val MAC_REGEX = Regex("^([0-9A-F]{2}:){5}[0-9A-F]{2}$")

        val TELEMETRY_CATEGORIES = listOf(
            StateCategory.CHARGE,
            StateCategory.CLIMATE,
            StateCategory.CLOSURES,
            StateCategory.DRIVE,
            StateCategory.TIRE_PRESSURE,
            StateCategory.SOFTWARE_UPDATE,
            StateCategory.CHARGE_SCHEDULE
        )
    }
}
