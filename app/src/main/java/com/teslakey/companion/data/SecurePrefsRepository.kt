package com.teslakey.companion.data

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * Stores vehicle configuration and optional Firebase RTDB telemetry sync settings
 * inside EncryptedSharedPreferences backed by Android Keystore AES-256-GCM MasterKey.
 *
 * Security rules:
 * - No Google OAuth sign-in is required on the Android client.
 * - Telemetry is read directly offline from the car via BLE GATT and optionally uploaded
 *   to the user's configured Firebase RTDB URL.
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
        val cleanServerUrl = sanitizeWebUrl(config.serverBaseUrl)
        val cleanFirebaseUrl = sanitizeFirebaseUrl(config.firebaseDatabaseUrl)
        prefs.edit()
            .putString(KEY_SERVER_URL, cleanServerUrl)
            .putString(KEY_FIREBASE_URL, cleanFirebaseUrl)
            .putString(KEY_FIREBASE_AUTH, config.firebaseAuthToken.trim())
            .putString(KEY_VEHICLE_ID, config.vehicleId.trim())
            .putString(KEY_VIN, config.vin.trim().uppercase())
            .putBoolean(KEY_PASSIVE_PHONE_KEY, config.passivePhoneKeyEnabled)
            .putBoolean(KEY_ENROLLED, config.isKeyEnrolled)
            .putBoolean(KEY_REQUIRE_BIOMETRIC, config.requireBiometricConfirmation)
            .putBoolean(KEY_SHARE_LOCATION_WEB, config.shareLocationWithWebShell)
            .remove(LEGACY_KEY_GOOGLE_TOKEN)
            .remove(LEGACY_KEY_GOOGLE_EXPIRES)
            .remove(LEGACY_KEY_GOOGLE_NAME)
            .remove(LEGACY_KEY_GOOGLE_EMAIL)
            .remove(LEGACY_KEY_GOOGLE_PICTURE)
            .apply()
    }

    fun loadBridgeConfig(): BridgeConfig {
        return BridgeConfig(
            serverBaseUrl = sanitizeWebUrl(prefs.getString(KEY_SERVER_URL, BridgeConfig.DEFAULT_SERVER_URL) ?: ""),
            firebaseDatabaseUrl = sanitizeFirebaseUrl(prefs.getString(KEY_FIREBASE_URL, "") ?: ""),
            firebaseAuthToken = prefs.getString(KEY_FIREBASE_AUTH, "") ?: "",
            vehicleId = prefs.getString(KEY_VEHICLE_ID, "") ?: "",
            vin = prefs.getString(KEY_VIN, "") ?: "",
            passivePhoneKeyEnabled = prefs.getBoolean(KEY_PASSIVE_PHONE_KEY, true),
            isKeyEnrolled = prefs.getBoolean(KEY_ENROLLED, false),
            requireBiometricConfirmation = prefs.getBoolean(KEY_REQUIRE_BIOMETRIC, false),
            shareLocationWithWebShell = prefs.getBoolean(KEY_SHARE_LOCATION_WEB, false)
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

    fun clearAll() {
        prefs.edit().clear().apply()
    }

    companion object {
        private const val PREFS_NAME = "teslakey_secure_prefs"
        private const val KEY_SERVER_URL = "server_base_url"
        private const val KEY_FIREBASE_URL = "firebase_rtdb_url"
        private const val KEY_FIREBASE_AUTH = "firebase_rtdb_auth"
        private const val KEY_VEHICLE_ID = "vehicle_id"
        private const val KEY_VIN = "vehicle_vin"
        private const val KEY_PASSIVE_PHONE_KEY = "passive_phone_key"
        private const val KEY_ENROLLED = "key_enrolled"
        private const val KEY_REQUIRE_BIOMETRIC = "require_biometric"
        private const val KEY_SHARE_LOCATION_WEB = "share_location_web"

        private const val LEGACY_KEY_GOOGLE_TOKEN = "google_access_token"
        private const val LEGACY_KEY_GOOGLE_EXPIRES = "google_expires_at"
        private const val LEGACY_KEY_GOOGLE_NAME = "google_user_name"
        private const val LEGACY_KEY_GOOGLE_EMAIL = "google_user_email"
        private const val LEGACY_KEY_GOOGLE_PICTURE = "google_user_picture"

        fun sanitizeWebUrl(raw: String): String {
            val trimmed = raw.trim().trimEnd('/')
            return if (trimmed.startsWith("https://")) trimmed else BridgeConfig.DEFAULT_SERVER_URL
        }

        fun sanitizeFirebaseUrl(raw: String): String {
            val trimmed = raw.trim().trimEnd('/')
            if (trimmed.isEmpty()) return ""
            return if (trimmed.startsWith("https://")) trimmed else ""
        }
    }
}

data class BridgeConfig(
    val serverBaseUrl: String = DEFAULT_SERVER_URL,
    val firebaseDatabaseUrl: String = "",
    val firebaseAuthToken: String = "",
    val vehicleId: String = "",
    val vin: String = "",
    val passivePhoneKeyEnabled: Boolean = true,
    val isKeyEnrolled: Boolean = false,
    val requireBiometricConfirmation: Boolean = false,
    val shareLocationWithWebShell: Boolean = false
) {
    companion object {
        const val DEFAULT_SERVER_URL = "https://teslamedia.onrender.com"
    }
}
