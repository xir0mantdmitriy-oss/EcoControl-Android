package ua.ecoflowapp.ble

/** EcoFlow BLE company identifier used in advertisement manufacturer data (0xB5B5). */
const val ECOFLOW_MANUFACTURER_ID = 0xB5B5

class EcoFlowAdvertData(val serial: String, val encryptType: Int)

/**
 * Parses manufacturer-specific data (without the 2 company-id bytes):
 * [0] protocol version, [1..16] serial number, [17] status, [18] product type, [22] capability flags.
 * encrypt_type = bits 3..5 of the capability flags (7 for Delta 3).
 */
fun parseEcoFlowManufacturerData(data: ByteArray): EcoFlowAdvertData? {
    if (data.size < 17) return null
    val serial = data.copyOfRange(1, 17).decodeToString().trim('\u0000', ' ')
    if (serial.isEmpty()) return null
    val flags = if (data.size > 22) data[22].toInt() and 0xFF else 0b0111000
    return EcoFlowAdvertData(serial, (flags and 0b0111000) shr 3)
}
