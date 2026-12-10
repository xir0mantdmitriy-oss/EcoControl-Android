package ua.ecoflowapp.protocol

/**
 * Minimal protobuf wire-format reader/writer. The EcoFlow messages we need are
 * small, so a generic field list is simpler than generated code.
 */
class ProtoField(
    val number: Int,
    val wireType: Int,
    /** varint value (wire type 0) or raw fixed32/fixed64 bits (wire types 5/1). */
    val numeric: Long,
    /** length-delimited content (wire type 2). */
    val bytes: ByteArray?,
) {
    val asInt: Int get() = numeric.toInt()
    val asLong: Long get() = numeric
    val asBool: Boolean get() = numeric != 0L
    val asFloat: Float get() = Float.fromBits(numeric.toInt())
    val asString: String get() = bytes?.decodeToString() ?: ""
}

object Protobuf {
    const val VARINT = 0
    const val FIXED64 = 1
    const val LENGTH_DELIMITED = 2
    const val FIXED32 = 5

    /** Decodes all top-level fields of a message. Throws on malformed data. */
    fun decode(data: ByteArray): List<ProtoField> {
        val fields = mutableListOf<ProtoField>()
        var pos = 0
        fun readVarint(): Long {
            var result = 0L
            var shift = 0
            while (true) {
                if (pos >= data.size) throw PacketException("protobuf: truncated varint")
                val b = data[pos++].toInt() and 0xFF
                result = result or ((b and 0x7F).toLong() shl shift)
                if (b and 0x80 == 0) return result
                shift += 7
                if (shift >= 64) throw PacketException("protobuf: varint too long")
            }
        }
        while (pos < data.size) {
            val tag = readVarint()
            val number = (tag ushr 3).toInt()
            val wireType = (tag and 0x7).toInt()
            if (number <= 0) throw PacketException("protobuf: bad field number")
            when (wireType) {
                VARINT -> fields += ProtoField(number, wireType, readVarint(), null)
                FIXED64 -> {
                    if (pos + 8 > data.size) throw PacketException("protobuf: truncated fixed64")
                    var v = 0L
                    for (i in 0 until 8) v = v or ((data[pos + i].toLong() and 0xFF) shl (8 * i))
                    pos += 8
                    fields += ProtoField(number, wireType, v, null)
                }
                LENGTH_DELIMITED -> {
                    val len = readVarint().toInt()
                    if (len < 0 || pos + len > data.size) throw PacketException("protobuf: truncated bytes")
                    fields += ProtoField(number, wireType, 0, data.copyOfRange(pos, pos + len))
                    pos += len
                }
                FIXED32 -> {
                    if (pos + 4 > data.size) throw PacketException("protobuf: truncated fixed32")
                    val v = data.u32le(pos)
                    pos += 4
                    fields += ProtoField(number, wireType, v, null)
                }
                else -> throw PacketException("protobuf: unsupported wire type $wireType")
            }
        }
        return fields
    }
}

class ProtoWriter {
    private val out = ByteWriter()

    private fun rawVarint(value: Long) {
        var v = value
        while (true) {
            if (v and 0x7FL.inv() == 0L) {
                out.u8(v.toInt())
                return
            }
            out.u8(((v and 0x7F) or 0x80).toInt())
            v = v ushr 7
        }
    }

    private fun tag(number: Int, wireType: Int) = rawVarint(((number shl 3) or wireType).toLong())

    /** uint32 / int32 / uint64 / enum / bool. Negative int32 values are sign-extended (10 bytes). */
    fun varint(number: Int, value: Long): ProtoWriter {
        tag(number, Protobuf.VARINT)
        rawVarint(value)
        return this
    }

    fun int(number: Int, value: Int): ProtoWriter = varint(number, value.toLong())

    fun bool(number: Int, value: Boolean): ProtoWriter = varint(number, if (value) 1 else 0)

    /** fixed32 / float (pass `value.toRawBits()` for floats). */
    fun fixed32(number: Int, bits: Int): ProtoWriter {
        tag(number, Protobuf.FIXED32)
        out.u32le(bits.toLong() and 0xFFFFFFFFL)
        return this
    }

    fun bytes(number: Int, value: ByteArray): ProtoWriter {
        tag(number, Protobuf.LENGTH_DELIMITED)
        rawVarint(value.size.toLong())
        out.bytes(value)
        return this
    }

    fun string(number: Int, value: String): ProtoWriter = bytes(number, value.encodeToByteArray())

    fun message(number: Int, build: ProtoWriter.() -> Unit): ProtoWriter =
        bytes(number, ProtoWriter().apply(build).toByteArray())

    fun toByteArray(): ByteArray = out.toByteArray()
}
