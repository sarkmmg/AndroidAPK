package com.teslakey.companion.ble

import com.teslakey.companion.proto.SignaturesProto
import com.teslakey.companion.proto.UniversalMessageProto
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Cryptographic session derivation, TLV metadata serialization, and HMAC-SHA256
 * command authentication implementing Tesla's Vehicle Command specification:
 * github.com/teslamotors/vehicle-command/pkg/protocol/protocol.md
 */
object TeslaSessionCrypto {

    /**
     * Derives the 16-byte shared key K = SHA1(BIG_ENDIAN(S_x, 32))[0..15].
     */
    fun deriveSessionKey(sharedSecretX32: ByteArray): ByteArray {
        require(sharedSecretX32.size == 32) { "ECDH shared secret S_x must be 32 bytes" }
        val sha1 = MessageDigest.getInstance("SHA-1").digest(sharedSecretX32)
        return sha1.copyOfRange(0, 16)
    }

    /**
     * SESSION_INFO_KEY = HMAC-SHA256(K, "session info")
     */
    fun deriveSessionInfoKey(sessionKey: ByteArray): ByteArray {
        return hmacSha256(sessionKey, "session info".toByteArray(Charsets.US_ASCII))
    }

    /**
     * K' = HMAC-SHA256(K, "authenticated command")
     */
    fun deriveCommandAuthKey(sessionKey: ByteArray): ByteArray {
        return hmacSha256(sessionKey, "authenticated command".toByteArray(Charsets.US_ASCII))
    }

    /**
     * Serializes TLV metadata for HMAC_Personalized command authentication:
     * TAG_SIGNATURE_TYPE (0), TAG_DOMAIN (1), TAG_PERSONALIZATION (2, VIN),
     * TAG_EPOCH (3), TAG_EXPIRES_AT (4), TAG_COUNTER (5), TAG_END (255).
     */
    fun encodeCommandMetadataTlv(
        signatureType: SignaturesProto.SignatureType,
        domain: UniversalMessageProto.Domain,
        vin: String,
        epoch: ByteArray,
        expiresAtSeconds: Int,
        counter: Int,
        flags: Int = 0
    ): ByteArray {
        val out = ByteArrayOutputStream()
        writeTlv(out, SignaturesProto.Tag.TAG_SIGNATURE_TYPE_VALUE, byteArrayOf(signatureType.number.toByte()))
        writeTlv(out, SignaturesProto.Tag.TAG_DOMAIN_VALUE, byteArrayOf(domain.number.toByte()))
        if (vin.isNotBlank()) {
            writeTlv(
                out,
                SignaturesProto.Tag.TAG_PERSONALIZATION_VALUE,
                vin.trim().uppercase().toByteArray(Charsets.US_ASCII)
            )
        }
        writeTlv(out, SignaturesProto.Tag.TAG_EPOCH_VALUE, epoch)
        writeTlv(out, SignaturesProto.Tag.TAG_EXPIRES_AT_VALUE, intToBigEndian4(expiresAtSeconds))
        writeTlv(out, SignaturesProto.Tag.TAG_COUNTER_VALUE, intToBigEndian4(counter))
        if (flags != 0) {
            writeTlv(out, SignaturesProto.Tag.TAG_FLAGS_VALUE, intToBigEndian4(flags))
        }
        out.write(SignaturesProto.Tag.TAG_END_VALUE and 0xFF)
        return out.toByteArray()
    }

    /**
     * Serializes TLV metadata for authenticating a vehicle SessionInfo response:
     * TAG_SIGNATURE_TYPE (SIGNATURE_TYPE_HMAC), TAG_PERSONALIZATION (VIN), TAG_CHALLENGE (UUID), TAG_END.
     */
    fun encodeSessionInfoMetadataTlv(
        vin: String,
        challengeUuid: ByteArray
    ): ByteArray {
        val out = ByteArrayOutputStream()
        writeTlv(
            out,
            SignaturesProto.Tag.TAG_SIGNATURE_TYPE_VALUE,
            byteArrayOf(SignaturesProto.SignatureType.SIGNATURE_TYPE_HMAC_VALUE.toByte())
        )
        if (vin.isNotBlank()) {
            writeTlv(
                out,
                SignaturesProto.Tag.TAG_PERSONALIZATION_VALUE,
                vin.trim().uppercase().toByteArray(Charsets.US_ASCII)
            )
        }
        writeTlv(out, SignaturesProto.Tag.TAG_CHALLENGE_VALUE, challengeUuid)
        out.write(SignaturesProto.Tag.TAG_END_VALUE and 0xFF)
        return out.toByteArray()
    }

    /**
     * Computes HMAC-SHA256(key, metadataTlv || payloadBytes).
     */
    fun computeHmacTag(key: ByteArray, metadataTlv: ByteArray, payloadBytes: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        mac.update(metadataTlv)
        mac.update(payloadBytes)
        return mac.doFinal()
    }

    fun verifySessionInfoTag(
        sessionKey: ByteArray,
        vin: String,
        challengeUuid: ByteArray,
        rawSessionInfoBytes: ByteArray,
        receivedTag: ByteArray
    ): Boolean {
        val infoKey = deriveSessionInfoKey(sessionKey)
        val metadata = encodeSessionInfoMetadataTlv(vin = vin, challengeUuid = challengeUuid)
        val expectedTag = computeHmacTag(infoKey, metadata, rawSessionInfoBytes)
        return MessageDigest.isEqual(expectedTag, receivedTag)
    }

    private fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(data)
    }

    private fun writeTlv(out: ByteArrayOutputStream, tag: Int, value: ByteArray) {
        require(value.size <= 255) { "TLV value exceeds 255 bytes" }
        out.write(tag and 0xFF)
        out.write(value.size and 0xFF)
        out.write(value)
    }

    private fun intToBigEndian4(value: Int): ByteArray {
        return ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(value).array()
    }
}
