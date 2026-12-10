package ua.ecoflowapp.protocol

/** Small byte helpers shared by the protocol code. Everything here is pure Kotlin. */

fun ByteArray.u8(index: Int): Int = this[index].toInt() and 0xFF

fun ByteArray.u16le(index: Int): Int = u8(index) or (u8(index + 1) shl 8)

fun ByteArray.u32le(index: Int): Long =
    (u8(index).toLong()) or
        (u8(index + 1).toLong() shl 8) or
        (u8(index + 2).toLong() shl 16) or
        (u8(index + 3).toLong() shl 24)

fun ByteArray.toHex(): String = buildString(size * 2) {
    for (b in this@toHex) {
        val v = b.toInt() and 0xFF
        append(HEX[v ushr 4])
        append(HEX[v and 0x0F])
    }
}

fun hexToBytes(hex: String): ByteArray {
    val clean = hex.filter { !it.isWhitespace() }
    require(clean.length % 2 == 0) { "Hex string has odd length" }
    return ByteArray(clean.length / 2) { i ->
        clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
    }
}

/** Index of [pattern] inside this array starting at [from], or -1. */
fun ByteArray.indexOf(pattern: ByteArray, from: Int = 0): Int {
    if (pattern.isEmpty()) return from
    var i = maxOf(from, 0)
    val last = size - pattern.size
    while (i <= last) {
        var match = true
        for (j in pattern.indices) {
            if (this[i + j] != pattern[j]) {
                match = false
                break
            }
        }
        if (match) return i
        i++
    }
    return -1
}

fun ByteArray.endsWith(suffix: ByteArray): Boolean {
    if (suffix.size > size) return false
    val offset = size - suffix.size
    for (i in suffix.indices) if (this[offset + i] != suffix[i]) return false
    return true
}

/** Python-like slice that clamps the bounds instead of throwing. */
fun ByteArray.slice(from: Int, to: Int = size): ByteArray {
    val start = from.coerceIn(0, size)
    val end = to.coerceIn(start, size)
    return copyOfRange(start, end)
}

/** Growable byte buffer. */
class ByteWriter(initialCapacity: Int = 64) {
    private var buf = ByteArray(initialCapacity)
    var size: Int = 0
        private set

    private fun ensure(extra: Int) {
        if (size + extra <= buf.size) return
        var newSize = buf.size * 2
        while (newSize < size + extra) newSize *= 2
        buf = buf.copyOf(newSize)
    }

    fun u8(value: Int): ByteWriter {
        ensure(1)
        buf[size++] = value.toByte()
        return this
    }

    fun u16le(value: Int): ByteWriter = u8(value and 0xFF).u8((value ushr 8) and 0xFF)

    fun u32le(value: Long): ByteWriter =
        u8((value and 0xFF).toInt())
            .u8(((value ushr 8) and 0xFF).toInt())
            .u8(((value ushr 16) and 0xFF).toInt())
            .u8(((value ushr 24) and 0xFF).toInt())

    fun bytes(data: ByteArray): ByteWriter {
        ensure(data.size)
        data.copyInto(buf, size)
        size += data.size
        return this
    }

    fun toByteArray(): ByteArray = buf.copyOf(size)
}

private const val HEX = "0123456789abcdef"
