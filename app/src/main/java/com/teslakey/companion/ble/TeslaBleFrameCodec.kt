package com.teslakey.companion.ble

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
        private var buffer = ByteArray(0)
        private var expectedLength: Int? = null

        @Synchronized
        fun appendChunk(chunk: ByteArray): List<ByteArray> {
            if (chunk.isEmpty()) return emptyList()
            val combined = ByteArray(buffer.size + chunk.size)
            System.arraycopy(buffer, 0, combined, 0, buffer.size)
            System.arraycopy(chunk, 0, combined, buffer.size, chunk.size)
            buffer = combined

            val completed = mutableListOf<ByteArray>()
            while (true) {
                if (expectedLength == null) {
                    if (buffer.size < 2) break
                    val len = ((buffer[0].toInt() and 0xFF) shl 8) or (buffer[1].toInt() and 0xFF)
                    if (len == 0) {
                        // Skip empty 2-byte keepalive/padding frame without corrupting alignment
                        buffer = buffer.copyOfRange(2, buffer.size)
                        continue
                    }
                    if (len > MAX_FRAME_BYTES) {
                        // Corrupt header: reset stream so subsequent indications re-align cleanly
                        reset()
                        break
                    }
                    expectedLength = len
                }

                val target = expectedLength ?: break
                if (buffer.size < 2 + target) break

                val payload = buffer.copyOfRange(2, 2 + target)
                buffer = buffer.copyOfRange(2 + target, buffer.size)
                expectedLength = null
                completed += payload
            }
            return completed
        }

        @Synchronized
        fun reset() {
            buffer = ByteArray(0)
            expectedLength = null
        }

        companion object {
            private const val MAX_FRAME_BYTES = 8192
        }
    }
}
