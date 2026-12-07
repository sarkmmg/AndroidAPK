package com.teslakey.companion.ble

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Encodes and fragments Tesla Vehicle Command BLE payloads.
 *
 * Verified against github.com/teslamotors/vehicle-command (pkg/protocol/protocol.md):
 * - Wire format: 2-byte big-endian payload length followed by serialized RoutableMessage protobuf.
 * - Fragmentation: Split into chunks <= (negotiatedMtu - 3) bytes for ATT Write Value limits.
 */
object TeslaBleFrameCodec {

    private const val ATT_HEADER_BYTES = 3
    private const val MIN_CHUNK_SIZE = 20

    fun encodeFrame(protobufBytes: ByteArray): ByteArray {
        require(protobufBytes.size <= 65535) { "Protobuf payload exceeds 2-byte frame limit" }
        val framed = ByteArray(2 + protobufBytes.size)
        framed[0] = ((protobufBytes.size ushr 8) and 0xFF).toByte()
        framed[1] = (protobufBytes.size and 0xFF).toByte()
        System.arraycopy(protobufBytes, 0, framed, 2, protobufBytes.size)
        return framed
    }

    fun fragmentForMtu(framedBytes: ByteArray, negotiatedMtu: Int): List<ByteArray> {
        val maxChunk = (negotiatedMtu - ATT_HEADER_BYTES).coerceAtLeast(MIN_CHUNK_SIZE)
        val chunks = mutableListOf<ByteArray>()
        var offset = 0
        while (offset < framedBytes.size) {
            val end = (offset + maxChunk).coerceAtMost(framedBytes.size)
            chunks += framedBytes.copyOfRange(offset, end)
            offset = end
        }
        return chunks
    }

    class StreamReassembler {
        private val buffer = ByteArrayOutputStream()
        private var expectedLength: Int? = null

        fun appendChunk(chunk: ByteArray): ByteArray? {
            buffer.write(chunk)
            val current = buffer.toByteArray()
            if (expectedLength == null && current.size >= 2) {
                expectedLength = ByteBuffer.wrap(current, 0, 2)
                    .order(ByteOrder.BIG_ENDIAN)
                    .short.toInt() and 0xFFFF
            }
            val target = expectedLength ?: return null
            if (current.size >= 2 + target) {
                val payload = current.copyOfRange(2, 2 + target)
                reset()
                return payload
            }
            return null
        }

        fun reset() {
            buffer.reset()
            expectedLength = null
        }
    }
}
