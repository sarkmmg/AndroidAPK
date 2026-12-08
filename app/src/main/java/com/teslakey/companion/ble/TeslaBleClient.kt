package com.teslakey.companion.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import com.google.protobuf.ByteString
import com.teslakey.companion.proto.KeysProto
import com.teslakey.companion.proto.SignaturesProto
import com.teslakey.companion.proto.UniversalMessageProto
import com.teslakey.companion.proto.VcsecProto
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.SecureRandom
import java.util.UUID

data class DiscoveredTesla(
    val address: String,
    val localName: String,
    val rssi: Int,
    val device: BluetoothDevice? = null
)

enum class BleConnectionState {
    DISCONNECTED,
    SCANNING,
    CONNECTING,
    CONNECTED,
    ERROR
}

enum class EnrollmentState {
    IDLE,
    REQUEST_SENT_TAP_KEYCARD,
    ENROLLED,
    FAILED
}

data class VehicleClosureState(
    val locked: Boolean = true,
    val rearTrunkOpen: Boolean = false,
    val frontTrunkOpen: Boolean = false,
    val chargePortOpen: Boolean = false
)

private data class ActiveVehicleSession(
    val sessionKey: ByteArray,
    val epoch: ByteArray,
    var counter: Int,
    val baseClockSeconds: Int,
    val establishedAtSystemMs: Long
)

/**
 * Tesla Vehicle Command BLE GATT Client.
 *
 * Verified UUIDs from github.com/teslamotors/vehicle-command (pkg/protocol/protocol.md):
 * - Service UUID:               00000211-b2d1-43f0-9b88-960cebf8b91e
 * - Write Characteristic:       00000212-b2d1-43f0-9b88-960cebf8b91e (Write with response)
 * - Read/Indicate Characteristic: 00000213-b2d1-43f0-9b88-960cebf8b91e
 */
class TeslaBleClient(
    private val context: Context,
    private val keystoreManager: TeslaKeystoreManager
) {
    private val bluetoothManager =
        context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
    private val adapter: BluetoothAdapter? get() = bluetoothManager.adapter
    private val secureRandom = SecureRandom()

    private val _connectionState = MutableStateFlow(BleConnectionState.DISCONNECTED)
    val connectionState: StateFlow<BleConnectionState> = _connectionState.asStateFlow()

    private val _discoveredCars = MutableStateFlow<List<DiscoveredTesla>>(emptyList())
    val discoveredCars: StateFlow<List<DiscoveredTesla>> = _discoveredCars.asStateFlow()

    private val _enrollmentState = MutableStateFlow(EnrollmentState.IDLE)
    val enrollmentState: StateFlow<EnrollmentState> = _enrollmentState.asStateFlow()

    private val _closureState = MutableStateFlow(VehicleClosureState())
    val closureState: StateFlow<VehicleClosureState> = _closureState.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    private val _currentRssi = MutableStateFlow<Int?>(null)
    val currentRssi: StateFlow<Int?> = _currentRssi.asStateFlow()

    private val _proximityStatus = MutableStateFlow<String?>(null)
    val proximityStatus: StateFlow<String?> = _proximityStatus.asStateFlow()

    private val _sessionReady = MutableStateFlow(false)
    val sessionReady: StateFlow<Boolean> = _sessionReady.asStateFlow()

    private val mainHandler = Handler(Looper.getMainLooper())
    private var activeGatt: BluetoothGatt? = null
    private var writeCharacteristic: BluetoothGattCharacteristic? = null
    private var indicateCharacteristic: BluetoothGattCharacteristic? = null
    private var negotiatedMtu: Int = 23
    private val reassembler = TeslaBleFrameCodec.StreamReassembler()
    private val writeQueue = ArrayDeque<ByteArray>()
    private var isWriting = false

    private var activeVin: String = ""
    private var lastSessionChallenge: ByteArray = ByteArray(16)
    private var clientRoutingAddress: ByteArray = ByteArray(16).also { secureRandom.nextBytes(it) }
    private var activeSession: ActiveVehicleSession? = null

    private var passiveProximityEnabled: Boolean = true
    private var smoothedRssi: Int? = null
    private var nearSamplesCount = 0
    private var farSamplesCount = 0
    private var lastAutoCommandAtMs = 0L
    private var enrollmentVerifyAttempts = 0
    private var pendingAutoEnrollAfterConnect = false

    private val writeWatchdogRunnable = Runnable {
        if (isWriting) {
            isWriting = false
            val char = writeCharacteristic
            if (char != null && writeQueue.isNotEmpty() && _connectionState.value == BleConnectionState.CONNECTED) {
                drainWriteQueue(char)
            }
        }
    }

    private val enrollmentVerifyRunnable = object : Runnable {
        override fun run() {
            if (_connectionState.value != BleConnectionState.CONNECTED ||
                _enrollmentState.value != EnrollmentState.REQUEST_SENT_TAP_KEYCARD ||
                _sessionReady.value
            ) {
                return
            }
            if (enrollmentVerifyAttempts >= MAX_ENROLLMENT_VERIFY_ATTEMPTS) {
                return
            }
            enrollmentVerifyAttempts += 1
            requestSessionInfo()
            mainHandler.postDelayed(this, ENROLLMENT_VERIFY_INTERVAL_MS)
        }
    }

    private val rssiPollRunnable = object : Runnable {
        @SuppressLint("MissingPermission")
        override fun run() {
            if (!passiveProximityEnabled || _connectionState.value != BleConnectionState.CONNECTED) {
                return
            }
            val gatt = activeGatt
            if (gatt != null && !isWriting && writeQueue.isEmpty()) {
                runCatching { gatt.readRemoteRssi() }
            }
            mainHandler.postDelayed(this, RSSI_POLL_INTERVAL_MS)
        }
    }

    fun isBluetoothEnabled(): Boolean = adapter?.isEnabled == true

    fun setActiveVin(vin: String) {
        activeVin = vin.trim().uppercase()
    }

    fun setPassiveProximityEnabled(enabled: Boolean) {
        passiveProximityEnabled = enabled
        if (enabled && _connectionState.value == BleConnectionState.CONNECTED) {
            startRssiPolling()
        } else if (!enabled) {
            stopRssiPolling()
            _proximityStatus.value = null
        }
    }

    private val scanCallback = object : ScanCallback() {
        @SuppressLint("MissingPermission")
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val deviceName = runCatching { result.device.name }.getOrNull()
            val name = result.scanRecord?.deviceName ?: deviceName
            val hasTeslaService = result.scanRecord?.serviceUuids?.contains(ParcelUuid(TESLA_BLE_SERVICE_UUID)) == true
            if (!VinUtils.isTeslaBleName(name) && !hasTeslaService) return

            val expectedName = if (VinUtils.isValidVin(activeVin)) VinUtils.vinToBleLocalName(activeVin) else null
            val displayName = name?.takeIf { it.isNotBlank() } ?: "Tesla BLE (${result.device.address})"
            val entry = DiscoveredTesla(
                address = result.device.address,
                localName = displayName,
                rssi = result.rssi,
                device = result.device
            )
            val current = _discoveredCars.value.toMutableList()
            val idx = current.indexOfFirst { it.address == entry.address }
            if (idx >= 0) current[idx] = entry else current.add(entry)
            _discoveredCars.value = current.sortedWith(
                compareByDescending<DiscoveredTesla> { expectedName != null && it.localName.equals(expectedName, ignoreCase = true) }
                    .thenByDescending { VinUtils.isTeslaBleName(it.localName) }
                    .thenByDescending { it.rssi }
            )
        }

        override fun onScanFailed(errorCode: Int) {
            _lastError.value = "BLE scan failed (code $errorCode)"
            _connectionState.value = BleConnectionState.ERROR
        }
    }

    @SuppressLint("MissingPermission")
    fun startScan(vin: String = activeVin) {
        if (vin.isNotBlank()) setActiveVin(vin)
        if (!isBluetoothEnabled()) {
            _lastError.value = "Bluetooth is turned off"
            _connectionState.value = BleConnectionState.ERROR
            return
        }
        val scanner = adapter?.bluetoothLeScanner ?: run {
            _lastError.value = "BLE scanner unavailable"
            _connectionState.value = BleConnectionState.ERROR
            return
        }
        _lastError.value = null
        val bondedMatches = runCatching {
            adapter?.bondedDevices
                .orEmpty()
                .filter { device ->
                    val name = runCatching { device.name }.getOrNull()
                    VinUtils.isTeslaBleName(name)
                }
                .map { device ->
                    DiscoveredTesla(
                        address = device.address,
                        localName = runCatching { device.name }.getOrNull() ?: device.address,
                        rssi = 0,
                        device = device
                    )
                }
        }.getOrDefault(emptyList())
        _discoveredCars.value = bondedMatches
        _connectionState.value = BleConnectionState.SCANNING

        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()
        try {
            scanner.startScan(null, settings, scanCallback)
        } catch (se: SecurityException) {
            _lastError.value = "Nearby devices & Location permissions are required to scan Tesla BLE"
            _connectionState.value = BleConnectionState.ERROR
        } catch (e: Exception) {
            _lastError.value = "BLE scan failed: ${e.message ?: "unknown error"}"
            _connectionState.value = BleConnectionState.ERROR
        }
    }

    @SuppressLint("MissingPermission")
    fun stopScan() {
        runCatching { adapter?.bluetoothLeScanner?.stopScan(scanCallback) }
        if (_connectionState.value == BleConnectionState.SCANNING) {
            _connectionState.value = BleConnectionState.DISCONNECTED
        }
    }

    @SuppressLint("MissingPermission")
    fun connectByMac(macAddress: String, vin: String = activeVin, autoEnroll: Boolean = false) {
        val normalized = macAddress.trim().uppercase()
        if (!BluetoothAdapter.checkBluetoothAddress(normalized)) {
            _lastError.value = "Invalid BLE MAC address (expected format 04:EE:03:EF:95:2C)"
            return
        }
        val remoteDevice = runCatching { adapter?.getRemoteDevice(normalized) }.getOrNull()
        if (remoteDevice == null) {
            _lastError.value = "Bluetooth adapter unavailable"
            return
        }
        connect(remoteDevice, vin, autoEnroll)
    }

    @SuppressLint("MissingPermission")
    fun connect(device: BluetoothDevice, vin: String = activeVin, autoEnroll: Boolean = false) {
        if (vin.isNotBlank()) setActiveVin(vin)
        stopScan()
        stopRssiPolling()
        mainHandler.removeCallbacksAndMessages(null)
        runCatching {
            activeGatt?.disconnect()
            activeGatt?.close()
        }
        activeGatt = null
        writeCharacteristic = null
        indicateCharacteristic = null
        activeSession = null
        _sessionReady.value = false
        _enrollmentState.value = EnrollmentState.IDLE
        pendingAutoEnrollAfterConnect = autoEnroll
        writeQueue.clear()
        isWriting = false
        negotiatedMtu = 23
        reassembler.reset()
        clientRoutingAddress = ByteArray(16).also { secureRandom.nextBytes(it) }
        _connectionState.value = BleConnectionState.CONNECTING
        _lastError.value = null
        runCatching {
            activeGatt = device.connectGatt(context, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
        }.onFailure { err ->
            pendingAutoEnrollAfterConnect = false
            _lastError.value = "BLE connect failed: ${err.message}"
            _connectionState.value = BleConnectionState.ERROR
        }
    }

    @SuppressLint("MissingPermission")
    fun disconnect() {
        stopRssiPolling()
        mainHandler.removeCallbacksAndMessages(null)
        runCatching {
            activeGatt?.disconnect()
            activeGatt?.close()
        }
        activeGatt = null
        writeCharacteristic = null
        indicateCharacteristic = null
        writeQueue.clear()
        isWriting = false
        pendingAutoEnrollAfterConnect = false
        negotiatedMtu = 23
        reassembler.reset()
        activeSession = null
        _sessionReady.value = false
        _enrollmentState.value = EnrollmentState.IDLE
        _currentRssi.value = null
        _proximityStatus.value = null
        _connectionState.value = BleConnectionState.DISCONNECTED
    }

    fun refreshSession(): Boolean {
        _lastError.value = null
        return requestSessionInfo()
    }

    /**
     * Requests ephemeral session info (vehicle public key, epoch, counter, clock_time)
     * from DOMAIN_VEHICLE_SECURITY so subsequent commands can be HMAC-SHA256 authenticated.
     */
    fun requestSessionInfo(): Boolean {
        val publicKeyBytes = keystoreManager.getOrCreatePublicKeyBytes()
        lastSessionChallenge = ByteArray(16).also { secureRandom.nextBytes(it) }
        val req = UniversalMessageProto.SessionInfoRequest.newBuilder()
            .setPublicKey(ByteString.copyFrom(publicKeyBytes))
            .build()

        val routable = UniversalMessageProto.RoutableMessage.newBuilder()
            .setToDestination(
                UniversalMessageProto.Destination.newBuilder()
                    .setDomain(UniversalMessageProto.Domain.DOMAIN_VEHICLE_SECURITY)
                    .build()
            )
            .setFromDestination(
                UniversalMessageProto.Destination.newBuilder()
                    .setRoutingAddress(ByteString.copyFrom(clientRoutingAddress))
                    .build()
            )
            .setSessionInfoRequest(req)
            .setUuid(ByteString.copyFrom(lastSessionChallenge))
            .build()

        return enqueueBleFrame(routable.toByteArray())
    }

    /**
     * Initiates key enrollment: generates EC P-256 key in Android Keystore (StrongBox if supported)
     * and transmits VCSEC ToVCSECMessage(SignedMessage(SIGNATURE_TYPE_PRESENT_KEY,
     * UnsignedMessage(WhitelistOperation))) directly over BLE (unwrapped, per vehicle-command
     * SendAddKeyRequestWithRole). Approved by tapping NFC key card on center console.
     */
    fun sendAddKeyToWhitelist(): Boolean {
        _lastError.value = null
        mainHandler.removeCallbacks(enrollmentVerifyRunnable)
        enrollmentVerifyAttempts = 0
        val publicKeyBytes = keystoreManager.getOrCreatePublicKeyBytes()
        val whitelistOp = VcsecProto.WhitelistOperation.newBuilder()
            .setAddKeyToWhitelistAndAddPermissions(
                VcsecProto.PermissionChange.newBuilder()
                    .setKey(
                        VcsecProto.PublicKey.newBuilder()
                            .setPublicKeyRaw(ByteString.copyFrom(publicKeyBytes))
                            .build()
                    )
                    .setKeyRole(KeysProto.Role.ROLE_OWNER)
                    .build()
            )
            .setMetadataForKey(
                VcsecProto.KeyMetadata.newBuilder()
                    .setKeyFormFactor(VcsecProto.KeyFormFactor.KEY_FORM_FACTOR_ANDROID_DEVICE)
                    .build()
            )
            .build()

        val unsigned = VcsecProto.UnsignedMessage.newBuilder()
            .setWhitelistOperation(whitelistOp)
            .build()

        val vcsecMsg = VcsecProto.ToVCSECMessage.newBuilder()
            .setSignedMessage(
                VcsecProto.SignedMessage.newBuilder()
                    .setProtobufMessageAsBytes(unsigned.toByteString())
                    .setSignatureType(VcsecProto.SignatureType.SIGNATURE_TYPE_PRESENT_KEY)
                    .build()
            )
            .build()

        // Send ToVCSECMessage directly over BLE (NOT wrapped in RoutableMessage)
        val sent = enqueueBleFrame(vcsecMsg.toByteArray())
        _enrollmentState.value = if (sent) {
            mainHandler.postDelayed(enrollmentVerifyRunnable, ENROLLMENT_VERIFY_INTERVAL_MS)
            EnrollmentState.REQUEST_SENT_TAP_KEYCARD
        } else {
            EnrollmentState.FAILED
        }
        return sent
    }

    fun sendRkeAction(action: VcsecProto.RKEAction_E): Boolean {
        val unsigned = VcsecProto.UnsignedMessage.newBuilder()
            .setRKEAction(action)
            .build()
        return sendAuthenticatedVcsecCommand(unsigned.toByteArray())
    }

    fun sendRearTrunkMove(moveType: VcsecProto.ClosureMoveType_E): Boolean {
        val closure = VcsecProto.ClosureMoveRequest.newBuilder()
            .setRearTrunk(moveType)
            .build()
        val unsigned = VcsecProto.UnsignedMessage.newBuilder()
            .setClosureMoveRequest(closure)
            .build()
        return sendAuthenticatedVcsecCommand(unsigned.toByteArray())
    }

    fun sendFrunkOpen(): Boolean {
        val closure = VcsecProto.ClosureMoveRequest.newBuilder()
            .setFrontTrunk(VcsecProto.ClosureMoveType_E.CLOSURE_MOVE_TYPE_OPEN)
            .build()
        val unsigned = VcsecProto.UnsignedMessage.newBuilder()
            .setClosureMoveRequest(closure)
            .build()
        return sendAuthenticatedVcsecCommand(unsigned.toByteArray())
    }

    fun requestVehicleStatus(): Boolean {
        val infoReq = VcsecProto.InformationRequest.newBuilder()
            .setInformationRequestType(VcsecProto.InformationRequestType.INFORMATION_REQUEST_TYPE_GET_STATUS)
            .build()
        val unsigned = VcsecProto.UnsignedMessage.newBuilder()
            .setInformationRequest(infoReq)
            .build()
        return sendAuthenticatedVcsecCommand(unsigned.toByteArray())
    }

    // Removed unused sendUnsignedOrPresentKeyVcsec: add-key uses direct ToVCSECMessage,
    // while RKE/closure/info commands use sendAuthenticatedVcsecCommand.

    private fun sendAuthenticatedVcsecCommand(vcsecBytes: ByteArray): Boolean {
        val session = activeSession
        if (session == null) {
            requestSessionInfo()
            _lastError.value = "Session handshake requested; retry command once SessionInfo completes."
            return false
        }

        val publicKeyBytes = keystoreManager.getOrCreatePublicKeyBytes()
        session.counter += 1
        val elapsedSeconds = ((System.currentTimeMillis() - session.establishedAtSystemMs) / 1000L).toInt()
        val expiresAt = session.baseClockSeconds + elapsedSeconds + COMMAND_TTL_SECONDS

        val authKey = TeslaSessionCrypto.deriveCommandAuthKey(session.sessionKey)
        val metadata = TeslaSessionCrypto.encodeCommandMetadataTlv(
            signatureType = SignaturesProto.SignatureType.SIGNATURE_TYPE_HMAC_PERSONALIZED,
            domain = UniversalMessageProto.Domain.DOMAIN_VEHICLE_SECURITY,
            vin = activeVin,
            epoch = session.epoch,
            expiresAtSeconds = expiresAt,
            counter = session.counter
        )
        val tag = TeslaSessionCrypto.computeHmacTag(authKey, metadata, vcsecBytes)

        val signatureData = SignaturesProto.SignatureData.newBuilder()
            .setSignerIdentity(
                SignaturesProto.KeyIdentity.newBuilder()
                    .setPublicKey(ByteString.copyFrom(publicKeyBytes))
                    .build()
            )
            .setHMACPersonalizedData(
                SignaturesProto.HMAC_Personalized_Signature_Data.newBuilder()
                    .setEpoch(ByteString.copyFrom(session.epoch))
                    .setCounter(session.counter)
                    .setExpiresAt(expiresAt)
                    .setTag(ByteString.copyFrom(tag))
                    .build()
            )
            .build()

        val messageUuid = ByteArray(16).also { secureRandom.nextBytes(it) }
        val routable = UniversalMessageProto.RoutableMessage.newBuilder()
            .setToDestination(
                UniversalMessageProto.Destination.newBuilder()
                    .setDomain(UniversalMessageProto.Domain.DOMAIN_VEHICLE_SECURITY)
                    .build()
            )
            .setFromDestination(
                UniversalMessageProto.Destination.newBuilder()
                    .setRoutingAddress(ByteString.copyFrom(clientRoutingAddress))
                    .build()
            )
            .setProtobufMessageAsBytes(ByteString.copyFrom(vcsecBytes))
            .setSignatureData(signatureData)
            .setUuid(ByteString.copyFrom(messageUuid))
            .build()

        return enqueueBleFrame(routable.toByteArray())
    }

    private fun enqueueBleFrame(payloadBytes: ByteArray): Boolean {
        val char = writeCharacteristic ?: run {
            _lastError.value = "Tesla BLE write characteristic not ready yet"
            return false
        }
        val framed = TeslaBleFrameCodec.encodeFrame(payloadBytes)
        val chunks = TeslaBleFrameCodec.fragmentForMtu(framed, negotiatedMtu)
        chunks.forEach { writeQueue.addLast(it) }
        return drainWriteQueue(char)
    }

    @SuppressLint("MissingPermission")
    private fun drainWriteQueue(characteristic: BluetoothGattCharacteristic, retryCount: Int = 0): Boolean {
        if (isWriting || writeQueue.isEmpty()) return true
        val gatt = activeGatt ?: return false
        val nextChunk = writeQueue.removeFirst()
        isWriting = true

        val supportsWrite = (characteristic.properties and BluetoothGattCharacteristic.PROPERTY_WRITE) != 0
        val supportsNoResponse = (characteristic.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0
        val primaryWriteType = if (supportsWrite || !supportsNoResponse) {
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        } else {
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        }

        var statusCode = executeGattWrite(gatt, characteristic, nextChunk, primaryWriteType)
        if (statusCode != 0 && supportsNoResponse && primaryWriteType != BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE) {
            statusCode = executeGattWrite(
                gatt,
                characteristic,
                nextChunk,
                BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
            )
        }

        if (statusCode == 0) {
            mainHandler.removeCallbacks(writeWatchdogRunnable)
            mainHandler.postDelayed(writeWatchdogRunnable, WRITE_WATCHDOG_MS)
            return true
        }

        isWriting = false
        mainHandler.removeCallbacks(writeWatchdogRunnable)
        if (retryCount < MAX_WRITE_RETRIES) {
            writeQueue.addFirst(nextChunk)
            mainHandler.postDelayed({ drainWriteQueue(characteristic, retryCount + 1) }, WRITE_RETRY_DELAY_MS)
            return true
        }

        writeQueue.clear()
        _lastError.value = "BLE write rejected (code=$statusCode, props=${characteristic.properties})"
        return false
    }

    @SuppressLint("MissingPermission")
    private fun executeGattWrite(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        chunk: ByteArray,
        writeType: Int
    ): Int {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                gatt.writeCharacteristic(characteristic, chunk, writeType)
            } else {
                @Suppress("DEPRECATION")
                characteristic.writeType = writeType
                @Suppress("DEPRECATION")
                characteristic.value = chunk
                @Suppress("DEPRECATION")
                if (gatt.writeCharacteristic(characteristic)) 0 else -1
            }
        }.getOrElse { -2 }
    }

    private fun startRssiPolling() {
        stopRssiPolling()
        mainHandler.postDelayed(rssiPollRunnable, RSSI_POLL_INTERVAL_MS)
    }

    private fun stopRssiPolling() {
        mainHandler.removeCallbacks(rssiPollRunnable)
        smoothedRssi = null
        nearSamplesCount = 0
        farSamplesCount = 0
    }

    private val gattCallback = object : BluetoothGattCallback() {
        @SuppressLint("MissingPermission")
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            mainHandler.post {
                if (gatt != activeGatt) {
                    if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                        runCatching { gatt.close() }
                    }
                    return@post
                }
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    mainHandler.postDelayed({
                        if (gatt != activeGatt) return@postDelayed
                        runCatching { gatt.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH) }
                        val mtuRequested = runCatching { gatt.requestMtu(512) }.getOrElse { false }
                        if (!mtuRequested) {
                            runCatching { gatt.discoverServices() }
                        }
                    }, 120L)
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    stopRssiPolling()
                    mainHandler.removeCallbacks(writeWatchdogRunnable)
                    mainHandler.removeCallbacks(enrollmentVerifyRunnable)
                    _connectionState.value = BleConnectionState.DISCONNECTED
                    writeQueue.clear()
                    isWriting = false
                    negotiatedMtu = 23
                    reassembler.reset()
                    activeSession = null
                    _sessionReady.value = false
                    _currentRssi.value = null
                    writeCharacteristic = null
                    indicateCharacteristic = null
                    runCatching { gatt.close() }
                    activeGatt = null
                    if (status != BluetoothGatt.GATT_SUCCESS && _lastError.value == null) {
                        _lastError.value = "BLE disconnected (status $status)"
                    }
                }
            }
        }

        @SuppressLint("MissingPermission")
        override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
            mainHandler.post {
                if (gatt != activeGatt) return@post
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    negotiatedMtu = mtu
                }
                mainHandler.postDelayed({
                    if (gatt != activeGatt) return@postDelayed
                    runCatching { gatt.discoverServices() }
                }, 100L)
            }
        }

        @SuppressLint("MissingPermission")
        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            mainHandler.post {
                if (gatt != activeGatt) return@post
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    _lastError.value = "GATT service discovery failed ($status)"
                    _connectionState.value = BleConnectionState.ERROR
                    return@post
                }
                val service = gatt.getService(TESLA_BLE_SERVICE_UUID)
                if (service == null) {
                    _lastError.value = "Tesla BLE service 00000211 not found"
                    _connectionState.value = BleConnectionState.ERROR
                    return@post
                }
                writeCharacteristic = service.getCharacteristic(TESLA_WRITE_CHAR_UUID)
                indicateCharacteristic = service.getCharacteristic(TESLA_INDICATE_CHAR_UUID)
                if (writeCharacteristic == null) {
                    _lastError.value = "Tesla BLE write characteristic 00000212 not found"
                    _connectionState.value = BleConnectionState.ERROR
                    return@post
                }

                val indChar = indicateCharacteristic
                val cccd = indChar?.getDescriptor(CCCD_UUID)
                if (indChar != null && cccd != null) {
                    runCatching { gatt.setCharacteristicNotification(indChar, true) }
                    val cccdValue = if ((indChar.properties and BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0) {
                        BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
                    } else {
                        BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                    }
                    val startedDescriptorWrite = runCatching {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            gatt.writeDescriptor(cccd, cccdValue) == BluetoothStatusCodes.SUCCESS
                        } else {
                            @Suppress("DEPRECATION")
                            cccd.value = cccdValue
                            @Suppress("DEPRECATION")
                            gatt.writeDescriptor(cccd)
                        }
                    }.getOrElse { false }

                    if (startedDescriptorWrite) {
                        // Wait for onDescriptorWrite before sending SessionInfoRequest
                        return@post
                    }
                }

                _connectionState.value = BleConnectionState.CONNECTED
                val shouldAutoEnroll = pendingAutoEnrollAfterConnect
                pendingAutoEnrollAfterConnect = false
                mainHandler.postDelayed({
                    if (gatt != activeGatt) return@postDelayed
                    requestSessionInfo()
                    if (passiveProximityEnabled) startRssiPolling()
                    if (shouldAutoEnroll) {
                        mainHandler.postDelayed({
                            if (gatt == activeGatt && _connectionState.value == BleConnectionState.CONNECTED && !_sessionReady.value) {
                                sendAddKeyToWhitelist()
                            }
                        }, 360L)
                    }
                }, 180L)
            }
        }

        override fun onDescriptorWrite(
            gatt: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            status: Int
        ) {
            mainHandler.post {
                if (gatt != activeGatt) return@post
                if (descriptor.uuid == CCCD_UUID) {
                    if (status != BluetoothGatt.GATT_SUCCESS) {
                        _lastError.value = "BLE indication subscribe failed (status $status)"
                    }
                    _connectionState.value = BleConnectionState.CONNECTED
                    val shouldAutoEnroll = pendingAutoEnrollAfterConnect
                    pendingAutoEnrollAfterConnect = false
                    mainHandler.postDelayed({
                        if (gatt != activeGatt) return@postDelayed
                        requestSessionInfo()
                        if (passiveProximityEnabled) startRssiPolling()
                        if (shouldAutoEnroll) {
                            mainHandler.postDelayed({
                                if (gatt == activeGatt && _connectionState.value == BleConnectionState.CONNECTED && !_sessionReady.value) {
                                    sendAddKeyToWhitelist()
                                }
                            }, 360L)
                        }
                    }, 180L)
                }
            }
        }

        override fun onReadRemoteRssi(gatt: BluetoothGatt, rssi: Int, status: Int) {
            mainHandler.post {
                if (gatt != activeGatt) return@post
                if (status != BluetoothGatt.GATT_SUCCESS || !passiveProximityEnabled) return@post
                val nextSmoothed = smoothedRssi?.let { (it * 2 + rssi) / 3 } ?: rssi
                smoothedRssi = nextSmoothed
                _currentRssi.value = nextSmoothed

                val now = System.currentTimeMillis()
                val cooldownReady = (now - lastAutoCommandAtMs) > AUTO_PROXIMITY_COOLDOWN_MS
                if (nextSmoothed >= APPROACH_RSSI_THRESHOLD) {
                    nearSamplesCount += 1
                    farSamplesCount = 0
                    if (nearSamplesCount >= 2 && cooldownReady && activeSession != null && _closureState.value.locked) {
                        lastAutoCommandAtMs = now
                        nearSamplesCount = 0
                        if (sendRkeAction(VcsecProto.RKEAction_E.RKE_ACTION_UNLOCK)) {
                            _closureState.value = _closureState.value.copy(locked = false)
                            _proximityStatus.value = "Approached ($nextSmoothed dBm) → Unlocked"
                        }
                    }
                } else if (nextSmoothed <= WALK_AWAY_RSSI_THRESHOLD) {
                    farSamplesCount += 1
                    nearSamplesCount = 0
                    if (farSamplesCount >= 3 && cooldownReady && activeSession != null && !_closureState.value.locked) {
                        lastAutoCommandAtMs = now
                        farSamplesCount = 0
                        if (sendRkeAction(VcsecProto.RKEAction_E.RKE_ACTION_LOCK)) {
                            _closureState.value = _closureState.value.copy(locked = true)
                            _proximityStatus.value = "Walked away ($nextSmoothed dBm) → Locked"
                        }
                    }
                } else {
                    nearSamplesCount = 0
                    farSamplesCount = 0
                }
            }
        }

        override fun onCharacteristicWrite(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int
        ) {
            mainHandler.post {
                if (gatt != activeGatt) return@post
                isWriting = false
                mainHandler.removeCallbacks(writeWatchdogRunnable)
                if (status == BluetoothGatt.GATT_SUCCESS && writeQueue.isNotEmpty()) {
                    drainWriteQueue(characteristic)
                } else if (status != BluetoothGatt.GATT_SUCCESS) {
                    writeQueue.clear()
                    _lastError.value = "BLE write failed (GATT status $status)"
                }
            }
        }

        @Deprecated("Deprecated in API 33")
        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic
        ) {
            if (characteristic.uuid != TESLA_INDICATE_CHAR_UUID) return
            @Suppress("DEPRECATION")
            val raw = characteristic.value ?: return
            val bytesCopy = raw.copyOf()
            mainHandler.post {
                if (gatt != activeGatt) return@post
                handleIncomingFragment(bytesCopy)
            }
        }

        override fun onCharacteristicChanged(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        ) {
            if (characteristic.uuid != TESLA_INDICATE_CHAR_UUID) return
            val bytesCopy = value.copyOf()
            mainHandler.post {
                if (gatt != activeGatt) return@post
                handleIncomingFragment(bytesCopy)
            }
        }
    }

    private fun handleIncomingFragment(bytes: ByteArray) {
        val frames = reassembler.appendChunk(bytes)
        for (fullMessage in frames) {
            decodeFullMessage(fullMessage)
        }
    }

    private fun decodeFullMessage(fullMessage: ByteArray) {
        if (fullMessage.isEmpty()) return

        // 1. Direct FromVCSECMessage (uses unique field numbers 1, 4, 46)
        val directVcsec = runCatching { VcsecProto.FromVCSECMessage.parseFrom(fullMessage) }.getOrNull()
        if (directVcsec != null &&
            directVcsec.subMessageCase != VcsecProto.FromVCSECMessage.SubMessageCase.SUBMESSAGE_NOT_SET
        ) {
            handleParsedVcsecMessage(directVcsec)
            return
        }

        // 2. UniversalMessage RoutableMessage envelope (uses fields 6, 7, 10, 12, 13, 14, 15, 50, 51)
        val routableResult = runCatching {
            UniversalMessageProto.RoutableMessage.parseFrom(fullMessage)
        }
        val routable = routableResult.getOrNull()
        val isRoutableEnvelope = routable != null && (
            routable.payloadCase != UniversalMessageProto.RoutableMessage.PayloadCase.PAYLOAD_NOT_SET ||
                routable.hasSignedMessageStatus() ||
                routable.hasToDestination() ||
                routable.hasFromDestination() ||
                routable.hasSignatureData() ||
                !routable.requestUuid.isEmpty ||
                !routable.uuid.isEmpty
            )
        if (isRoutableEnvelope && routable != null) {
            if (routable.hasSignedMessageStatus() &&
                routable.signedMessageStatus.operationStatus == UniversalMessageProto.OperationStatus_E.OPERATIONSTATUS_ERROR
            ) {
                val fault = routable.signedMessageStatus.signedMessageFault
                if (fault == UniversalMessageProto.MessageFault_E.MESSAGEFAULT_ERROR_UNKNOWN_KEY_ID ||
                    fault == UniversalMessageProto.MessageFault_E.MESSAGEFAULT_ERROR_NOT_PROVISIONED_WITH_IDENTITY ||
                    fault == UniversalMessageProto.MessageFault_E.MESSAGEFAULT_ERROR_INACTIVE_KEY
                ) {
                    activeSession = null
                    _sessionReady.value = false
                } else {
                    _lastError.value = "Vehicle rejected message: $fault"
                }
            }
            when (routable.payloadCase) {
                UniversalMessageProto.RoutableMessage.PayloadCase.SESSION_INFO -> {
                    runCatching { handleSessionInfoResponse(routable) }.onFailure { err ->
                        _lastError.value = "SessionInfo decode: ${err.message} [${hexPreview(routable.sessionInfo.toByteArray())}]"
                    }
                }
                UniversalMessageProto.RoutableMessage.PayloadCase.PROTOBUF_MESSAGE_AS_BYTES -> {
                    val vcsecBytes = routable.protobufMessageAsBytes.toByteArray()
                    if (vcsecBytes.isNotEmpty()) {
                        runCatching { handleVcsecResponse(vcsecBytes) }.onFailure { err ->
                            _lastError.value = "VCSEC decode: ${err.message} [${hexPreview(vcsecBytes)}]"
                        }
                    }
                }
                else -> Unit
            }
            return
        }

        reassembler.reset()
        val cause = routableResult.exceptionOrNull()?.message ?: "Empty or unrecognized vehicle frame"
        _lastError.value = "BLE decode error: $cause [len=${fullMessage.size}, hex=${hexPreview(fullMessage)}]"
    }

    private fun hexPreview(bytes: ByteArray): String {
        return bytes.take(12).joinToString("") { "%02x".format(it) }
    }

    private fun handleSessionInfoResponse(routable: UniversalMessageProto.RoutableMessage) {
        val rawSessionBytes = routable.sessionInfo.toByteArray()
        val info = SignaturesProto.SessionInfo.parseFrom(rawSessionBytes)
        val vehiclePubBytes = info.publicKey.toByteArray()
        if (vehiclePubBytes.size != 65) return

        val sharedX = keystoreManager.computeEcdhSharedSecretX(vehiclePubBytes)
        val sessionKey = TeslaSessionCrypto.deriveSessionKey(sharedX)

        if (activeVin.isNotBlank() && routable.hasSignatureData() && routable.signatureData.hasSessionInfoTag()) {
            val validTag = TeslaSessionCrypto.verifySessionInfoTag(
                sessionKey = sessionKey,
                vin = activeVin,
                challengeUuid = lastSessionChallenge,
                rawSessionInfoBytes = rawSessionBytes,
                receivedTag = routable.signatureData.sessionInfoTag.tag.toByteArray()
            )
            if (!validTag) {
                _lastError.value = "SessionInfo HMAC verification failed (possible MITM or wrong VIN)"
                return
            }
        }

        activeSession = ActiveVehicleSession(
            sessionKey = sessionKey,
            epoch = info.epoch.toByteArray(),
            counter = info.counter,
            baseClockSeconds = info.clockTime,
            establishedAtSystemMs = System.currentTimeMillis()
        )
        if (info.status == SignaturesProto.Session_Info_Status.SESSION_INFO_STATUS_OK) {
            mainHandler.removeCallbacks(enrollmentVerifyRunnable)
            _sessionReady.value = true
            _enrollmentState.value = EnrollmentState.ENROLLED
            mainHandler.postDelayed({ requestVehicleStatus() }, 120L)
        } else {
            _sessionReady.value = false
        }
    }

    private fun handleVcsecResponse(vcsecBytes: ByteArray) {
        val fromVcsec = VcsecProto.FromVCSECMessage.parseFrom(vcsecBytes)
        handleParsedVcsecMessage(fromVcsec)
    }

    private fun handleParsedVcsecMessage(fromVcsec: VcsecProto.FromVCSECMessage) {
        when (fromVcsec.subMessageCase) {
            VcsecProto.FromVCSECMessage.SubMessageCase.VEHICLESTATUS -> {
                val status = fromVcsec.vehicleStatus
                val locked = status.vehicleLockState == VcsecProto.VehicleLockState_E.VEHICLELOCKSTATE_LOCKED ||
                    status.vehicleLockState == VcsecProto.VehicleLockState_E.VEHICLELOCKSTATE_INTERNAL_LOCKED
                val closures = status.closureStatuses
                _closureState.value = VehicleClosureState(
                    locked = locked,
                    rearTrunkOpen = closures.rearTrunk == VcsecProto.ClosureState_E.CLOSURESTATE_OPEN,
                    frontTrunkOpen = closures.frontTrunk == VcsecProto.ClosureState_E.CLOSURESTATE_OPEN,
                    chargePortOpen = closures.chargePort == VcsecProto.ClosureState_E.CLOSURESTATE_OPEN
                )
            }
            VcsecProto.FromVCSECMessage.SubMessageCase.COMMANDSTATUS -> {
                val cmdStatus = fromVcsec.commandStatus
                if (cmdStatus.hasWhitelistOperationStatus()) {
                    when (cmdStatus.whitelistOperationStatus.operationStatus) {
                        VcsecProto.OperationStatus_E.OPERATIONSTATUS_OK -> {
                            _enrollmentState.value = EnrollmentState.ENROLLED
                            mainHandler.postDelayed({ requestSessionInfo() }, 200L)
                        }
                        VcsecProto.OperationStatus_E.OPERATIONSTATUS_WAIT -> {
                            _enrollmentState.value = EnrollmentState.REQUEST_SENT_TAP_KEYCARD
                        }
                        VcsecProto.OperationStatus_E.OPERATIONSTATUS_ERROR -> {
                            _enrollmentState.value = EnrollmentState.FAILED
                            _lastError.value = "Whitelist error: ${cmdStatus.whitelistOperationStatus.whitelistOperationInformation}"
                        }
                        else -> Unit
                    }
                } else if (cmdStatus.operationStatus == VcsecProto.OperationStatus_E.OPERATIONSTATUS_ERROR) {
                    _lastError.value = "Vehicle command error (status=${cmdStatus.operationStatus})"
                }
            }
            VcsecProto.FromVCSECMessage.SubMessageCase.NOMINALERROR -> {
                _lastError.value = "Vehicle error: ${fromVcsec.nominalError.genericError}"
            }
            else -> Unit
        }
    }

    companion object {
        private const val COMMAND_TTL_SECONDS = 15
        private const val MAX_WRITE_RETRIES = 8
        private const val WRITE_RETRY_DELAY_MS = 160L
        private const val WRITE_WATCHDOG_MS = 2500L
        private const val ENROLLMENT_VERIFY_INTERVAL_MS = 5000L
        private const val MAX_ENROLLMENT_VERIFY_ATTEMPTS = 12
        private const val RSSI_POLL_INTERVAL_MS = 1800L
        private const val APPROACH_RSSI_THRESHOLD = -66
        private const val WALK_AWAY_RSSI_THRESHOLD = -84
        private const val AUTO_PROXIMITY_COOLDOWN_MS = 12_000L
        val TESLA_BLE_SERVICE_UUID: UUID =
            UUID.fromString("00000211-b2d1-43f0-9b88-960cebf8b91e")
        val TESLA_WRITE_CHAR_UUID: UUID =
            UUID.fromString("00000212-b2d1-43f0-9b88-960cebf8b91e")
        val TESLA_INDICATE_CHAR_UUID: UUID =
            UUID.fromString("00000213-b2d1-43f0-9b88-960cebf8b91e")
        val CCCD_UUID: UUID =
            UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    }
}
