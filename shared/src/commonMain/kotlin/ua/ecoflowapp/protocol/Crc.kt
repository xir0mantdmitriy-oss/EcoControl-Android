package ua.ecoflowapp.protocol

/**
 * CRCs used by the EcoFlow wire format.
 *
 * - crc8:  width 8,  poly 0x07,   init 0x00, no reflection (CRC-8/SMBUS, "CCITT" in the `crc` package)
 * - crc16: width 16, poly 0x8005, init 0x0000, reflected in/out (CRC-16/ARC)
 */
object Crc {
    private val CRC8_TABLE = IntArray(256) { i ->
        var crc = i
        repeat(8) {
            crc = if (crc and 0x80 != 0) ((crc shl 1) xor 0x07) and 0xFF else (crc shl 1) and 0xFF
        }
        crc
    }

    private val CRC16_TABLE = IntArray(256) { i ->
        var crc = i
        repeat(8) {
            crc = if (crc and 1 != 0) (crc ushr 1) xor 0xA001 else crc ushr 1
        }
        crc
    }

    fun crc8(data: ByteArray, from: Int = 0, to: Int = data.size): Int {
        var crc = 0
        for (i in from until to) crc = CRC8_TABLE[crc xor (data[i].toInt() and 0xFF)]
        return crc
    }

    fun crc16(data: ByteArray, from: Int = 0, to: Int = data.size): Int {
        var crc = 0
        for (i in from until to) {
            crc = CRC16_TABLE[(crc xor (data[i].toInt() and 0xFF)) and 0xFF] xor (crc ushr 8)
        }
        return crc
    }
}
