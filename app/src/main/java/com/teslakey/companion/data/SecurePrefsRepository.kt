package com.teslakey.companion.data

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.teslakey.companion.telemetry.TelemetryProvider

/**
 * Stores sensitive user tokens and vehicle configuration inside EncryptedSharedPreferences
 * backed by Android Keystore AES-256-GCM MasterKey.
 *
 * Security rule: NEVER log tokens, database URLs, or private keys.
 */
class SecurePrefsRepository(context: Context) {

    private val masterKey = MasterKey.Builder(context)
        .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
        .build()

    private val prefs = EncryptedSharedPreferences.create(
        context,
        PREFS_NAME,
        masterKey,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    fun saveBridgeConfig(config: BridgeConfig) {
        prefs.edit()
            .putString(KEY_PROVIDER, config.provider.name)
            .putString(KEY_API_TOKEN, config.apiToken.trim())
            .putString(KEY_VEHICLE_ID, config.vehicleId.trim())
            .putString(KEY_FIREBASE_URL, config.firebaseDatabaseUrl.trim().trimEnd('/'))
            .putString(KEY_VIN, config.vin.trim().uppercase())
            .putBoolean(KEY_PASSIVE_PHONE_KEY, config.passivePhoneKeyEnabled)
            .putBoolean(KEY_ENROLLED, config.isKeyEnrolled)
            .putBoolean(KEY_REQUIRE_BIOMETRIC, config.requireBiometricConfirmation)
            .apply()
    }

    fun loadBridgeConfig(): BridgeConfig {
        val providerRaw = prefs.getString(KEY_PROVIDER, TelemetryProvider.TESLEMETRY.name)
        val provider = runCatching {
            TelemetryProvider.valueOf(providerRaw ?: TelemetryProvider.TESLEMETRY.name)
        }.getOrDefault(TelemetryProvider.TESLEMETRY)

        return BridgeConfig(
            provider = provider,
            apiToken = prefs.getString(KEY_API_TOKEN, "") ?: "",
            vehicleId = prefs.getString(KEY_VEHICLE_ID, "") ?: "",
            firebaseDatabaseUrl = prefs.getString(KEY_FIREBASE_URL, "") ?: "",
            vin = prefs.getString(KEY_VIN, "") ?: "",
            passivePhoneKeyEnabled = prefs.getBoolean(KEY_PASSIVE_PHONE_KEY, true),
            isKeyEnrolled = prefs.getBoolean(KEY_ENROLLED, false),
            requireBiometricConfirmation = prefs.getBoolean(KEY_REQUIRE_BIOMETRIC, false)
        )
    }

    fun saveRequireBiometric(required: Boolean) {
        prefs.edit().putBoolean(KEY_REQUIRE_BIOMETRIC, required).apply()
    }

    fun setKeyEnrolled(enrolled: Boolean) {
        prefs.edit().putBoolean(KEY_ENROLLED, enrolled).apply()
    }

    fun setPassivePhoneKey(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_PASSIVE_PHONE_KEY, enabled).apply()
    }

    /**
     * Clears all stored credentials, tokens, VIN, and enrollment flags on Sign Out.
     */
    fun clearAll() {
        prefs.edit().clear().apply()
    }

    companion object {
        private const val PREFS_NAME = "teslakey_secure_prefs"
        private const val KEY_PROVIDER = "telemetry_provider"
        private const val KEY_API_TOKEN = "api_token"
        private const val KEY_VEHICLE_ID = "vehicle_id"
        private const val KEY_FIREBASE_URL = "firebase_rtdb_url"
        private const val KEY_VIN = "vehicle_vin"
        private const val KEY_PASSIVE_PHONE_KEY = "passive_phone_key"
        private const val KEY_ENROLLED = "key_enrolled"
        private const val KEY_REQUIRE_BIOMETRIC = "require_biometric"
    }
}

data class BridgeConfig(
    val provider: TelemetryProvider = TelemetryProvider.TESLEMETRY,
    val apiToken: String = "",
    val vehicleId: String = "",
    val firebaseDatabaseUrl: String = "",
    val vin: String = "",
    val passivePhoneKeyEnabled: Boolean = true,
    val isKeyEnrolled: Boolean = false,
    val requireBiometricConfirmation: Boolean = false
)
