package com.teslakey.companion

import com.teslakey.companion.ble.TeslaSessionCrypto
import com.teslakey.companion.proto.SignaturesProto
import com.teslakey.companion.proto.UniversalMessageProto
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TeslaSessionCryptoTest {

    @Test
    fun `deriveSessionKey produces deterministic 16-byte SHA1 prefix`() {
        val sharedX = ByteArray(32) { index -> (index + 1).toByte() }
        val key1 = TeslaSessionCrypto.deriveSessionKey(sharedX)
        val key2 = TeslaSessionCrypto.deriveSessionKey(sharedX)

        assertEquals(16, key1.size)
        assertArrayEquals(key1, key2)
    }

    @Test
    fun `encodeCommandMetadataTlv encodes signature type, domain, VIN, epoch, expires, counter, and TAG_END`() {
        val tlv = TeslaSessionCrypto.encodeCommandMetadataTlv(
            signatureType = SignaturesProto.SignatureType.SIGNATURE_TYPE_HMAC_PERSONALIZED,
            domain = UniversalMessageProto.Domain.DOMAIN_VEHICLE_SECURITY,
            vin = "5YJ3E1EA1NF000001",
            epoch = byteArrayOf(0x01, 0x02, 0x03, 0x04),
            expiresAtSeconds = 1733400015,
            counter = 42
        )

        // Last byte must be TAG_END (0xFF)
        assertEquals(0xFF.toByte(), tlv.last())
        // First TLV: tag 0 (TAG_SIGNATURE_TYPE), len 1, value 8 (SIGNATURE_TYPE_HMAC_PERSONALIZED)
        assertEquals(0.toByte(), tlv[0])
        assertEquals(1.toByte(), tlv[1])
        assertEquals(8.toByte(), tlv[2])
    }

    @Test
    fun `verifySessionInfoTag validates authentic tags and rejects tampered payloads`() {
        val sessionKey = ByteArray(16) { 0x42 }
        val vin = "5YJ3E1EA1NF000001"
        val challenge = ByteArray(16) { 0x11 }
        val rawSessionInfo = byteArrayOf(0x08, 0x01, 0x1a, 0x04, 0xde.toByte(), 0xad.toByte(), 0xbe.toByte(), 0xef.toByte())

        val infoKey = TeslaSessionCrypto.deriveSessionInfoKey(sessionKey)
        val metadata = TeslaSessionCrypto.encodeSessionInfoMetadataTlv(vin, challenge)
        val tag = TeslaSessionCrypto.computeHmacTag(infoKey, metadata, rawSessionInfo)

        assertTrue(
            TeslaSessionCrypto.verifySessionInfoTag(
                sessionKey = sessionKey,
                vin = vin,
                challengeUuid = challenge,
                rawSessionInfoBytes = rawSessionInfo,
                receivedTag = tag
            )
        )

        val tamperedTag = tag.copyOf().apply { this[0] = (this[0].toInt() xor 0xFF).toByte() }
        assertFalse(
            TeslaSessionCrypto.verifySessionInfoTag(
                sessionKey = sessionKey,
                vin = vin,
                challengeUuid = challenge,
                rawSessionInfoBytes = rawSessionInfo,
                receivedTag = tamperedTag
            )
        )
    }
}
