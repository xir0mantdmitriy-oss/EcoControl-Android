package ua.ecoflowapp.protocol

/**
 * Outer BLE frame ("EncPacket"):
 * ```
 * 5A 5A | frame_type<<4 | 01 | len(payload)+2 LE16 | payload | crc16 LE
 * ```
 * Ported from ha-ef-ble `eflib/encpacket.py` and `eflib/frame_assembler.py` (Apache-2.0).
 */
object EncFrame {
    val PREFIX = byteArrayOf(0x5A, 0x5A)
    const val FRAME_TYPE_COMMAND = 0x00
    const val FRAME_TYPE_PROTOCOL = 0x01

    fun build(frameType: Int, payload: ByteArray): ByteArray {
        val w = ByteWriter(payload.size + 8)
        w.bytes(PREFIX).u8(frameType shl 4).u8(0x01).u16le(payload.size + 2).bytes(payload)
        val body = w.toByteArray()
        w.u16le(Crc.crc16(body))
        return w.toByteArray()
    }

    /** Plain (unencrypted) handshake command frame. */
    fun simple(payload: ByteArray): ByteArray = build(FRAME_TYPE_COMMAND, payload)
}

/** Parser for the unencrypted handshake replies. Returns one payload per call or null. */
class SimpleFrameParser {
    private var buffer = ByteArray(0)

    fun parse(chunk: ByteArray): ByteArray? {
        var data = if (buffer.isNotEmpty()) buffer + chunk else chunk
        buffer = ByteArray(0)

        while (data.isNotEmpty()) {
            val start = data.indexOf(EncFrame.PREFIX)
            if (start < 0) return null
            if (start > 0) data = data.slice(start)

            if (data.size < 8) {
                buffer = data
                return null
            }

            val end = 6 + data.u16le(4)
            if (end > data.size) {
                val next = data.indexOf(EncFrame.PREFIX, 2)
                if (next >= 0) {
                    data = data.slice(next)
                    continue
                }
                buffer = data
                return null
            }

            val payload = data.copyOfRange(6, end - 2)
            val crc = data.u16le(end - 2)
            if (Crc.crc16(data.copyOfRange(0, 6) + payload) != crc) {
                data = data.slice(2)
                continue
            }
            return payload
        }
        return null
    }
}

/** Wire-level framing + session encryption for a negotiated session. */
sealed class FrameAssembler {
    protected var buffer = ByteArray(0)

    abstract val writeWithResponse: Boolean

    abstract fun encode(packet: Packet): ByteArray

    /** Feeds one BLE notification, returns decrypted inner packets ready for [Packet.parse]. */
    abstract fun reassemble(chunk: ByteArray): List<ByteArray>

    fun reset() {
        buffer = ByteArray(0)
    }
}

/** encrypt_type 7: EncFrame wrapper (0x5A5A) with AES-CBC payload. */
class EncFrameAssembler(private val cipher: SessionCipher) : FrameAssembler() {
    override val writeWithResponse: Boolean = true

    override fun encode(packet: Packet): ByteArray =
        EncFrame.build(EncFrame.FRAME_TYPE_PROTOCOL, cipher.encrypt(packet.toBytes()))

    override fun reassemble(chunk: ByteArray): List<ByteArray> {
        var data = if (buffer.isNotEmpty()) buffer + chunk else chunk
        buffer = ByteArray(0)
        val out = mutableListOf<ByteArray>()

        while (data.isNotEmpty()) {
            val start = data.indexOf(EncFrame.PREFIX)
            if (start < 0) {
                data = ByteArray(0)
                break
            }
            if (start > 0) data = data.slice(start)
            if (data.size < 8) break

            val payloadLen = data.u16le(4)
            if (payloadLen > 10_000) {
                data = data.slice(2)
                continue
            }
            val end = 6 + payloadLen
            if (end > data.size) {
                val next = data.indexOf(EncFrame.PREFIX, 2)
                if (next >= 0) {
                    data = data.slice(next)
                    continue
                }
                break
            }

            val header = data.copyOfRange(0, 6)
            val payload = data.copyOfRange(6, end - 2)
            if (Crc.crc16(header + payload) != data.u16le(end - 2)) {
                data = data.slice(2)
                continue
            }
            data = data.slice(end)

            // Plaintext handshake frames repeated by some firmwares - not device data.
            if ((header.u8(2) ushr 4) == EncFrame.FRAME_TYPE_COMMAND) continue

            out += cipher.decrypt(payload)
        }
        buffer = data
        return out
    }
}

/** encrypt_type 1: 5-byte plaintext header (0xAA...) followed by AES body. */
class RawHeaderAssembler(private val cipher: SessionCipher) : FrameAssembler() {
    override val writeWithResponse: Boolean = false

    override fun encode(packet: Packet): ByteArray {
        val raw = packet.toBytes()
        return raw.copyOfRange(0, 5) + cipher.encrypt(raw.copyOfRange(5, raw.size))
    }

    override fun reassemble(chunk: ByteArray): List<ByteArray> {
        var data = if (buffer.isNotEmpty()) buffer + chunk else chunk
        buffer = ByteArray(0)
        val out = mutableListOf<ByteArray>()

        while (data.isNotEmpty()) {
            val start = data.indexOf(byteArrayOf(Packet.PREFIX.toByte()))
            if (start < 0) {
                data = ByteArray(0)
                break
            }
            if (start > 0) data = data.slice(start)
            if (data.size < 5) break
            if (Crc.crc8(data, 0, 4) != data.u8(4)) {
                data = data.slice(1)
                continue
            }

            val payloadLength = data.u16le(2)
            val version = data.u8(1)
            val innerOverhead = when {
                version == 4 -> 5
                version >= 3 -> 15
                else -> 13
            }
            val innerLen = innerOverhead + payloadLength
            val encryptedLen = (innerLen + 15) / 16 * 16
            val frameLen = 5 + encryptedLen
            if (data.size < frameLen) break

            val header = data.copyOfRange(0, 5)
            val body = data.copyOfRange(5, frameLen)
            data = data.slice(frameLen)
            out += header + cipher.decrypt(body).slice(0, innerLen)
        }
        buffer = data
        return out
    }
}

/** encrypt_type 0: plain V3 packets. */
class PassthroughAssembler : FrameAssembler() {
    override val writeWithResponse: Boolean = false

    override fun encode(packet: Packet): ByteArray = packet.toBytes()

    override fun reassemble(chunk: ByteArray): List<ByteArray> {
        var data = if (buffer.isNotEmpty()) buffer + chunk else chunk
        buffer = ByteArray(0)
        val out = mutableListOf<ByteArray>()

        while (data.isNotEmpty()) {
            val start = data.indexOf(byteArrayOf(Packet.PREFIX.toByte()))
            if (start < 0) {
                data = ByteArray(0)
                break
            }
            if (start > 0) data = data.slice(start)
            if (data.size < 5) break
            if (Crc.crc8(data, 0, 4) != data.u8(4)) {
                data = data.slice(1)
                continue
            }
            val payloadLength = data.u16le(2)
            val version = data.u8(1)
            val frameLen = if (version == 4) {
                8 + payloadLength + 2
            } else {
                5 + (if ((version and 0x0F) >= 3) 15 else 13) + payloadLength
            }
            if (data.size < frameLen) break
            out += data.copyOfRange(0, frameLen)
            data = data.slice(frameLen)
        }
        buffer = data
        return out
    }
}
