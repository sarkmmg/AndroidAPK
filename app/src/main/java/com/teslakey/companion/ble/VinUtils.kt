package com.teslakey.companion.ble

import java.security.MessageDigest

/**
 * Computes Tesla's BLE advertisement local name from a 17-character VIN.
 *
 * Verified against github.com/teslamotors/vehicle-command (pkg/protocol/protocol.md):
 * Tesla vehicles advertise: "S" + lowercase hex of first 8 bytes of SHA1(VIN) + "C".
 */
object VinUtils {
    private val VIN_REGEX = Regex("^[A-HJ-NPR-Z0-9]{17}$")
    val BLE_NAME_REGEX = Regex("^S[0-9a-fA-F]{16}[A-Z]$")
    val MODERN_BLE_NAME_REGEX = Regex("^Tesla\\s+[A-Z0-9]{6}$", RegexOption.IGNORE_CASE)

    fun isValidVin(vin: String): Boolean {
        return VIN_REGEX.matches(vin.trim().uppercase())
    }

    fun isTeslaBleName(localName: String?): Boolean {
        if (localName.isNullOrBlank()) return false
        val trimmed = localName.trim()
        return BLE_NAME_REGEX.matches(trimmed) || MODERN_BLE_NAME_REGEX.matches(trimmed)
    }

    fun vinToBleLocalName(vin: String): String {
        val normalized = vin.trim().uppercase()
        require(isValidVin(normalized)) {
            "Invalid VIN: must be 17 alphanumeric characters (excluding I, O, Q)."
        }
        val sha1Bytes = MessageDigest.getInstance("SHA-1")
            .digest(normalized.toByteArray(Charsets.US_ASCII))
        val hexPrefix = sha1Bytes.take(8)
            .joinToString(separator = "") { byte -> "%02x".format(byte) }
        return "S${hexPrefix}C"
    }
}
