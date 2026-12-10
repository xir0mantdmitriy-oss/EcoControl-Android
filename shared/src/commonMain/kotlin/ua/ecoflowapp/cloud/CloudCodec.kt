package ua.ecoflowapp.cloud

import ua.ecoflowapp.protocol.Base64Lite
import ua.ecoflowapp.protocol.Delta3Decoder
import ua.ecoflowapp.protocol.ProtoWriter
import ua.ecoflowapp.protocol.Protobuf
import ua.ecoflowapp.protocol.StationState
import kotlin.random.Random

/**
 * Protobuf envelope used by the EcoFlow app over MQTT for Delta 3 (ef_delta3.proto, Header):
 * pdata=1 src=2 dest=3 d_src=4 d_dest=5 enc_type=6 check_type=7 cmd_func=8 cmd_id=9
 * data_len=10 need_ack=11 is_ack=12 seq=14 product_id=15 version=16 payload_ver=17
 * time_snap=18 from=23 device_sn=25. HeaderMessage/SendHeaderMsg wrap headers as field 1.
 * Ported from tolwi/hassio-ecoflow-cloud (Apache-2.0).
 */
object CloudCodec {
    fun genSeq(random: Random = Random.Default): Long = 999_900_000L + random.nextInt(10_000, 100_000)

    /** "Send me everything" request; the reply arrives on `.../get_reply`. */
    fun getAllRequest(seq: Long = genSeq()): ByteArray = ProtoWriter()
        .message(1) {
            int(2, 32)
            int(3, 32)
            varint(14, seq)
            string(23, "Android")
        }
        .toByteArray()

    /** Wraps a ConfigWrite (see [ua.ecoflowapp.protocol.Delta3Commands]) into a set command. */
    fun setCommand(configWrite: ByteArray, serial: String, seq: Long = genSeq()): ByteArray = ProtoWriter()
        .message(1) {
            bytes(1, configWrite)
            int(2, 32)
            int(3, 2)
            int(4, 1)
            int(5, 1)
            int(8, 254)
            int(9, 17)
            int(10, configWrite.size)
            int(11, 1)
            varint(14, seq)
            int(15, 1)
            int(16, 19)
            int(17, 1)
            string(25, serial)
        }
        .toByteArray()

    class Header(
        val src: Int,
        val dest: Int,
        val encType: Int,
        val cmdFunc: Int,
        val cmdId: Int,
        val seq: Long,
        val pdata: ByteArray,
    )

    fun decodeHeaders(message: ByteArray): List<Header> {
        val raw = if (Base64Lite.looksLikeBase64(message)) {
            try {
                Base64Lite.decode(message.decodeToString())
            } catch (_: Exception) {
                message
            }
        } else {
            message
        }
        return Protobuf.decode(raw).filter { it.number == 1 && it.bytes != null }.map { field ->
            var src = 0
            var dest = 0
            var encType = 0
            var cmdFunc = 0
            var cmdId = 0
            var seq = 0L
            var pdata = ByteArray(0)
            for (f in Protobuf.decode(field.bytes!!)) {
                when (f.number) {
                    1 -> pdata = f.bytes ?: ByteArray(0)
                    2 -> src = f.asInt
                    3 -> dest = f.asInt
                    6 -> encType = f.asInt
                    8 -> cmdFunc = f.asInt
                    9 -> cmdId = f.asInt
                    14 -> seq = f.asLong
                }
            }
            if (encType == 1 && src != 32) {
                val key = (seq and 0xFF).toInt()
                pdata = ByteArray(pdata.size) { i -> (pdata[i].toInt() xor key).toByte() }
            }
            Header(src, dest, encType, cmdFunc, cmdId, seq, pdata)
        }
    }

    /** Extracts station state from any incoming MQTT message; returns null if it carries none. */
    fun decodeState(message: ByteArray): StationState? {
        var result: StationState? = null
        for (h in decodeHeaders(message)) {
            if (h.cmdFunc == 254 && h.cmdId == 21 && h.pdata.isNotEmpty()) {
                val update = Delta3Decoder.decodeDisplayUpload(h.pdata)
                result = result?.merge(update) ?: update
            }
        }
        return result
    }

    /** Set replies (cmd 18) carry ConfigWriteAck; field 255 is the action id we don't need. */
    fun isSetReply(message: ByteArray): Boolean =
        decodeHeaders(message).any { it.cmdFunc == 254 && it.cmdId == 18 }
}
