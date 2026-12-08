package com.teslakey.companion.data

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.teslakey.companion.auth.GoogleAuthSession
import com.teslakey.companion.auth.GoogleUserProfile

/**
 * Stores user session tokens and vehicle configuration inside EncryptedSharedPreferences
 * backed by Android Keystore AES-256-GCM MasterKey.
 *
 * Security rules (TeslaMedia architecture):
 * - NEVER store Teslemetry API tokens locally; Teslemetry runs server-side via /api/tesla/data.
 * - NEVER connect directly to Firebase RTDB; all server persistence goes through https://teslamedia.onrender.com/api/...
 * - NEVER log Google access tokens or private keys.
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
        val cleanServerUrl = sanitizeServerUrl(config.serverBaseUrl)
        prefs.edit()
            .putString(KEY_SERVER_URL, cleanServerUrl)
            .putString(KEY_GOOGLE_TOKEN, config.googleAccessToken.trim())
            .putLong(KEY_GOOGLE_EXPIRES_AT, config.googleTokenExpiresAt)
            .putString(KEY_GOOGLE_USER_NAME, config.googleUserName)
            .putString(KEY_GOOGLE_USER_EMAIL, config.googleUserEmail)
            .putString(KEY_GOOGLE_USER_PICTURE, config.googleUserPicture)
            .putString(KEY_VEHICLE_ID, config.vehicleId.trim())
            .putString(KEY_VIN, config.vin.trim().uppercase())
            .putBoolean(KEY_PASSIVE_PHONE_KEY, config.passivePhoneKeyEnabled)
            .putBoolean(KEY_ENROLLED, config.isKeyEnrolled)
            .putBoolean(KEY_REQUIRE_BIOMETRIC, config.requireBiometricConfirmation)
            .putBoolean(KEY_SHARE_LOCATION_WEB, config.shareLocationWithWebShell)
            .remove(LEGACY_KEY_PROVIDER)
            .remove(LEGACY_KEY_API_TOKEN)
            .remove(LEGACY_KEY_FIREBASE_URL)
            .apply()
    }

    fun loadBridgeConfig(): BridgeConfig {
        if (prefs.contains(LEGACY_KEY_API_TOKEN) || prefs.contains(LEGACY_KEY_FIREBASE_URL)) {
            prefs.edit()
                .remove(LEGACY_KEY_PROVIDER)
                .remove(LEGACY_KEY_API_TOKEN)
                .remove(LEGACY_KEY_FIREBASE_URL)
                .apply()
        }

        return BridgeConfig(
            serverBaseUrl = sanitizeServerUrl(prefs.getString(KEY_SERVER_URL, BridgeConfig.DEFAULT_SERVER_URL) ?: ""),
            googleAccessToken = prefs.getString(KEY_GOOGLE_TOKEN, "") ?: "",
            googleTokenExpiresAt = prefs.getLong(KEY_GOOGLE_EXPIRES_AT, 0L),
            googleUserName = prefs.getString(KEY_GOOGLE_USER_NAME, "") ?: "",
            googleUserEmail = prefs.getString(KEY_GOOGLE_USER_EMAIL, "") ?: "",
            googleUserPicture = prefs.getString(KEY_GOOGLE_USER_PICTURE, "") ?: "",
            vehicleId = prefs.getString(KEY_VEHICLE_ID, "") ?: "",
            vin = prefs.getString(KEY_VIN, "") ?: "",
            passivePhoneKeyEnabled = prefs.getBoolean(KEY_PASSIVE_PHONE_KEY, true),
            isKeyEnrolled = prefs.getBoolean(KEY_ENROLLED, false),
            requireBiometricConfirmation = prefs.getBoolean(KEY_REQUIRE_BIOMETRIC, false),
            shareLocationWithWebShell = prefs.getBoolean(KEY_SHARE_LOCATION_WEB, false)
        )
    }

    fun saveGoogleAuthSession(session: GoogleAuthSession) {
        prefs.edit()
            .putString(KEY_GOOGLE_TOKEN, session.accessToken.trim())
            .putLong(KEY_GOOGLE_EXPIRES_AT, session.expiresAt)
            .putString(KEY_GOOGLE_USER_NAME, session.user.name)
            .putString(KEY_GOOGLE_USER_EMAIL, session.user.email)
            .putString(KEY_GOOGLE_USER_PICTURE, session.user.picture)
            .apply()
    }

    fun saveGoogleAccessToken(token: String) {
        val clean = token.trim()
        if (clean.isNotEmpty()) {
            prefs.edit().putString(KEY_GOOGLE_TOKEN, clean).apply()
        }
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
     * Clears all stored session tokens, VIN, and enrollment flags on Sign Out.
     */
    fun clearAll() {
        prefs.edit().clear().apply()
    }

    private fun sanitizeServerUrl(raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        return if (trimmed.startsWith("https://")) trimmed else BridgeConfig.DEFAULT_SERVER_URL
    }

    companion object {
        private const val PREFS_NAME = "teslakey_secure_prefs"
        private const val KEY_SERVER_URL = "server_base_url"
        private const val KEY_GOOGLE_TOKEN = "google_access_token"
        private const val KEY_GOOGLE_EXPIRES_AT = "google_expires_at"
        private const val KEY_GOOGLE_USER_NAME = "google_user_name"
        private const val KEY_GOOGLE_USER_EMAIL = "google_user_email"
        private const val KEY_GOOGLE_USER_PICTURE = "google_user_picture"
        private const val KEY_VEHICLE_ID = "vehicle_id"
        private const val KEY_VIN = "vehicle_vin"
        private const val KEY_PASSIVE_PHONE_KEY = "passive_phone_key"
        private const val KEY_ENROLLED = "key_enrolled"
        private const val KEY_REQUIRE_BIOMETRIC = "require_biometric"
        private const val KEY_SHARE_LOCATION_WEB = "share_location_web"

        private const val LEGACY_KEY_PROVIDER = "telemetry_provider"
        private const val LEGACY_KEY_API_TOKEN = "api_token"
        private const val LEGACY_KEY_FIREBASE_URL = "firebase_rtdb_url"
    }
}

data class BridgeConfig(
    val serverBaseUrl: String = DEFAULT_SERVER_URL,
    val googleAccessToken: String = "",
    val googleTokenExpiresAt: Long = 0L,
    val googleUserName: String = "",
    val googleUserEmail: String = "",
    val googleUserPicture: String = "",
    val vehicleId: String = "",
    val vin: String = "",
    val passivePhoneKeyEnabled: Boolean = true,
    val isKeyEnrolled: Boolean = false,
    val requireBiometricConfirmation: Boolean = false,
    val shareLocationWithWebShell: Boolean = false
) {
    fun toGoogleSession(): GoogleAuthSession? {
        if (googleAccessToken.isBlank()) return null
        val fallbackExpiry = if (googleTokenExpiresAt > 0L) googleTokenExpiresAt else System.currentTimeMillis() + 50 * 60 * 1000L
        return GoogleAuthSession(
            accessToken = googleAccessToken,
            expiresAt = fallbackExpiry,
            user = GoogleUserProfile(
                name = googleUserName,
                email = googleUserEmail,
                picture = googleUserPicture
            )
        )
    }

    companion object {
        const val DEFAULT_SERVER_URL = "https://teslamedia.onrender.com"
    }
}
