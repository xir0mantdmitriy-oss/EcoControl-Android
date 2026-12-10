package ua.ecoflowapp.protocol

class PacketException(message: String) : Exception(message)

/**
 * Inner EcoFlow packet (wire versions V2, V3 and V19 = 0x13).
 *
 * Layout (V3):
 * ```
 * [0]      0xAA
 * [1]      version
 * [2..3]   payload length, LE
 * [4]      crc8 of bytes 0..3
 * [5]      product byte (0x0D)
 * [6..9]   seq
 * [10..11] zeroes
 * [12]     src            [13] dst
 * [14]     dsrc           [15] ddst      (V3+ only)
 * [16]     cmd_set        [17] cmd_id
 * [18..]   payload
 * [-2..]   crc16 of everything before, LE
 * ```
 * Ported from ha-ef-ble `eflib/packet.py` (Apache-2.0).
 */
class Packet(
    val src: Int,
    val dst: Int,
    val cmdSet: Int,
    val cmdId: Int,
    val payload: ByteArray = ByteArray(0),
    val dsrc: Int = 1,
    val ddst: Int = 1,
    val version: Int = 3,
    val seq: ByteArray = ByteArray(4),
    val productId: Int = 0,
) {
    fun toBytes(): ByteArray {
        val w = ByteWriter(payload.size + 24)
        w.u8(PREFIX).u8(version).u16le(payload.size)
        val header = w.toByteArray()
        w.u8(Crc.crc8(header))
        w.u8(if (productId >= 0) 0x0D else 0x0C)
        w.bytes(seq)
        w.u8(0).u8(0)
        w.u8(src).u8(dst)
        if (version >= 0x03) w.u8(dsrc).u8(ddst)
        w.u8(cmdSet).u8(cmdId)
        w.bytes(payload)
        val body = w.toByteArray()
        w.u16le(Crc.crc16(body))
        return w.toByteArray()
    }

    override fun toString(): String =
        "Packet(src=${hex2(src)} dst=${hex2(dst)} cmdSet=${hex2(cmdSet)} cmdId=${hex2(cmdId)} " +
            "ver=${hex2(version)} payload=${payload.toHex()})"

    companion object {
        const val PREFIX = 0xAA
        const val CMD_CHECK_RET_TIME = 0x53
        const val CMD_SET_RET_TIME = 0x52

        private val SENTINEL = byteArrayOf(0xBB.toByte(), 0xBB.toByte())

        /**
         * Parses a decrypted packet. [xorPayload]: Delta 3 family XORs the payload with seq[0].
         * @throws PacketException when the frame is malformed.
         */
        fun parse(data: ByteArray, xorPayload: Boolean): Packet {
            if (data.isEmpty() || data.u8(0) != PREFIX) {
                throw PacketException("bad prefix: ${data.toHex()}")
            }
            if (data.size < 5) throw PacketException("too small: ${data.toHex()}")
            val versionByte = data.u8(1)
            if (versionByte == 4) throw PacketException("V4 packets are not supported: ${data.toHex()}")

            val version = versionByte and 0x0F
            val sentinelFormat = (versionByte and 0x10) != 0

            if ((version == 2 && data.size < 18) || (version == 3 && data.size < 20) || data.size < 18) {
                throw PacketException("too small: ${data.toHex()}")
            }

            val payloadLength = data.u16le(2)

            if ((version == 2 || version == 3) && !sentinelFormat && !data.endsWith(SENTINEL)) {
                val expected = data.u16le(data.size - 2)
                if (Crc.crc16(data, 0, data.size - 2) != expected) {
                    throw PacketException("bad crc16: ${data.toHex()}")
                }
            }

            if (Crc.crc8(data, 0, 4) != data.u8(4)) {
                throw PacketException("bad header crc8: ${data.toHex()}")
            }

            val seq = data.copyOfRange(6, 10)
            val src = data.u8(12)
            val dst = data.u8(13)

            var dsrc = 0
            var ddst = 0
            val cmdSet: Int
            val cmdId: Int
            val payloadStart: Int
            if (version == 2) {
                cmdSet = data.u8(14)
                cmdId = data.u8(15)
                payloadStart = 16
            } else {
                dsrc = data.u8(14)
                ddst = data.u8(15)
                cmdSet = data.u8(16)
                cmdId = data.u8(17)
                payloadStart = 18
            }

            var payload = ByteArray(0)
            if (payloadLength > 0) {
                payload = data.slice(payloadStart, payloadStart + payloadLength)
                val key = seq[0]
                if (xorPayload && key.toInt() != 0) {
                    payload = ByteArray(payload.size) { i -> (payload[i].toInt() xor key.toInt()).toByte() }
                }
                if (sentinelFormat && payload.endsWith(SENTINEL)) {
                    payload = payload.copyOf(payload.size - 2)
                }
            }

            return Packet(
                src = src,
                dst = dst,
                cmdSet = cmdSet,
                cmdId = cmdId,
                payload = payload,
                dsrc = dsrc,
                ddst = ddst,
                version = versionByte,
                seq = seq,
            )
        }
    }
}

internal fun hex2(v: Int): String = "0x" + v.toString(16).uppercase().padStart(2, '0')
