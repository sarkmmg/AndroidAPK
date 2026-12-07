package com.teslakey.companion.ble

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.math.BigInteger
import java.security.AlgorithmParameters
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import javax.crypto.KeyAgreement

/**
 * Manages the EC P-256 (secp256r1) vehicle phone key pair in Android Keystore.
 * Uses StrongBox hardware backing when available, falling back to standard TEE Keystore.
 * Supports ECDH shared-secret derivation on API 31+ via AndroidKeyStore KeyAgreement.
 */
class TeslaKeystoreManager(private val context: Context) {

    private val keyStore: KeyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    fun hasKeyPair(): Boolean = keyStore.containsAlias(KEY_ALIAS)

    /**
     * Generates a fresh EC P-256 key pair if none exists and returns the uncompressed 65-byte
     * SEC1 public key (0x04 || X[32] || Y[32]) expected by Tesla VCSEC WhitelistOperation.
     */
    fun getOrCreatePublicKeyBytes(): ByteArray {
        if (!hasKeyPair()) {
            generateKeyPair()
        }
        val cert = keyStore.getCertificate(KEY_ALIAS)
            ?: error("Keystore certificate missing after key generation")
        val ecPub = cert.publicKey as? ECPublicKey
            ?: error("Keystore public key is not an ECPublicKey")

        val x = toFixed32Bytes(ecPub.w.affineX.toByteArray())
        val y = toFixed32Bytes(ecPub.w.affineY.toByteArray())
        return byteArrayOf(0x04) + x + y
    }

    /**
     * Performs ECDH P-256 key agreement with the vehicle's 65-byte uncompressed SEC1 public key
     * and returns the big-endian 32-byte X coordinate S_x.
     */
    fun computeEcdhSharedSecretX(vehiclePublicKeyBytes: ByteArray): ByteArray {
        require(vehiclePublicKeyBytes.size == 65 && vehiclePublicKeyBytes[0] == 0x04.toByte()) {
            "Vehicle public key must be 65-byte uncompressed SEC1 point (0x04 || X || Y)"
        }
        if (!hasKeyPair()) {
            generateKeyPair()
        }
        val privateKey = keyStore.getKey(KEY_ALIAS, null)
            ?: error("AndroidKeyStore private key unavailable")

        val x = BigInteger(1, vehiclePublicKeyBytes.copyOfRange(1, 33))
        val y = BigInteger(1, vehiclePublicKeyBytes.copyOfRange(33, 65))
        val params = AlgorithmParameters.getInstance("EC").apply {
            init(ECGenParameterSpec("secp256r1"))
        }.getParameterSpec(ECParameterSpec::class.java)
        val peerPublicKey = KeyFactory.getInstance("EC")
            .generatePublic(ECPublicKeySpec(ECPoint(x, y), params))

        val keyAgreement = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            KeyAgreement.getInstance("ECDH", ANDROID_KEYSTORE)
        } else {
            // Note: AndroidKeyStore ECDH KeyAgreement requires API 31+; on API 26-30 an app-level
            // software/EncryptedSharedPreferences agreement key or Fleet API key is required.
            KeyAgreement.getInstance("ECDH")
        }
        keyAgreement.init(privateKey)
        keyAgreement.doPhase(peerPublicKey, true)
        return toFixed32Bytes(keyAgreement.generateSecret())
    }

    fun isStrongBoxSupported(): Boolean {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_STRONGBOX_KEYSTORE)
    }

    fun deleteKeyPair() {
        if (hasKeyPair()) {
            keyStore.deleteEntry(KEY_ALIAS)
        }
    }

    private fun generateKeyPair() {
        val generator = KeyPairGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_EC,
            ANDROID_KEYSTORE
        )
        val purposes = KeyProperties.PURPOSE_SIGN or
            KeyProperties.PURPOSE_VERIFY or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) KeyProperties.PURPOSE_AGREE_KEY else 0

        val builder = KeyGenParameterSpec.Builder(KEY_ALIAS, purposes)
            .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
            .setDigests(KeyProperties.DIGEST_SHA256)

        if (isStrongBoxSupported() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                builder.setIsStrongBoxBacked(true)
                generator.initialize(builder.build())
                generator.generateKeyPair()
                return
            } catch (_: Exception) {
                builder.setIsStrongBoxBacked(false)
            }
        }

        generator.initialize(builder.build())
        generator.generateKeyPair()
    }

    private fun toFixed32Bytes(input: ByteArray): ByteArray {
        return when {
            input.size == 32 -> input
            input.size > 32 -> input.copyOfRange(input.size - 32, input.size)
            else -> ByteArray(32 - input.size) + input
        }
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "teslakey_vehicle_ec_p256"
    }
}
