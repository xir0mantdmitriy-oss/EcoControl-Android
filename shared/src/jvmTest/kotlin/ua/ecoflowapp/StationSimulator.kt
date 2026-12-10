package ua.ecoflowapp

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import ua.ecoflowapp.ble.BleLink
import ua.ecoflowapp.platform.md5
import ua.ecoflowapp.platform.secp160r1GenerateKeyPair
import ua.ecoflowapp.platform.secp160r1SharedSecret
import ua.ecoflowapp.protocol.EncFrame
import ua.ecoflowapp.protocol.EncFrameAssembler
import ua.ecoflowapp.protocol.KeyData
import ua.ecoflowapp.protocol.Packet
import ua.ecoflowapp.protocol.ProtoWriter
import ua.ecoflowapp.protocol.Protobuf
import ua.ecoflowapp.protocol.SimpleFrameParser
import ua.ecoflowapp.protocol.Type7Cipher
import ua.ecoflowapp.protocol.toHex
import ua.ecoflowapp.protocol.u8

/**
 * Station side of the encrypt_type 7 BLE protocol, used to test [ua.ecoflowapp.ble.BleSession]
 * without hardware. Notifications are split into small chunks to exercise reassembly.
 */
class StationSimulator(
    private val serial: String,
    private val boundUserId: String,
    private val chunkSize: Int = 20,
    private val sendTimeRequest: Boolean = false,
) : BleLink {
    private val notifications = Channel<ByteArray>(Channel.UNLIMITED)
    override val incoming: ReceiveChannel<ByteArray> = notifications

    var acOn = false
        private set
    var dc12vOn = false
        private set
    var usbOn = false
        private set
    var authenticated = false
        private set
    val received = mutableListOf<Packet>()
    val writeTypes = mutableListOf<Boolean>()

    private val deviceKeys = secp160r1GenerateKeyPair()
    private var tempCipher: Type7Cipher? = null
    private var sessionAssembler: EncFrameAssembler? = null
    private val seed = byteArrayOf(0x03, 0x11)
    private val srand = ByteArray(16) { (0xA0 + it).toByte() }
    private var seqCounter = 0x41

    override suspend fun write(data: ByteArray, withResponse: Boolean) {
        writeTypes += withResponse
        val assembler = sessionAssembler
        if (assembler == null) {
            handleHandshake(data)
            return
        }
        for (raw in assembler.reassemble(data)) {
            val packet = Packet.parse(raw, xorPayload = false)
            received += packet
            handlePacket(packet)
        }
    }

    private fun handleHandshake(frame: ByteArray) {
        val payload = SimpleFrameParser().parse(frame) ?: error("Bad handshake frame ${frame.toHex()}")
        when (payload.u8(0)) {
            0x01 -> {
                val appPublic = payload.copyOfRange(2, 42)
                val shared = secp160r1SharedSecret(deviceKeys.privateKey, appPublic)
                tempCipher = Type7Cipher(shared.copyOfRange(0, 16), md5(shared))
                // [0]=type, [1]=status, [2]=ecdh type (0 -> 40-byte secp160r1 key)
                notify(EncFrame.simple(byteArrayOf(0x01, 0x00, 0x00) + deviceKeys.publicKey))
            }
            0x02 -> {
                val cipher = tempCipher ?: error("Key request before key exchange")
                val encrypted = cipher.encrypt(srand + seed)
                notify(EncFrame.simple(byteArrayOf(0x02) + encrypted))
                val pos = seed.u8(0) * 0x10 + ((seed.u8(1) - 1) and 0xFF) * 0x100
                val sessionKey = md5(KeyData.get8Bytes(pos) + KeyData.get8Bytes(pos + 8) + srand)
                sessionAssembler = EncFrameAssembler(Type7Cipher(sessionKey, cipher.iv))
            }
            else -> error("Unexpected handshake payload ${payload.toHex()}")
        }
    }

    private fun handlePacket(packet: Packet) {
        when {
            packet.cmdSet == 0x35 && packet.cmdId == 0x89 -> {
                sendToApp(Packet(0x35, 0x21, 0x35, 0x89, byteArrayOf(0x00), 1, 1, 3))
            }
            packet.cmdSet == 0x35 && packet.cmdId == 0x86 -> {
                val expected = md5((boundUserId + serial).encodeToByteArray()).toHex().uppercase()
                val ok = packet.payload.decodeToString() == expected
                sendToApp(Packet(0x35, 0x21, 0x35, 0x86, byteArrayOf(if (ok) 0x00 else 0x06), 1, 1, 3))
                if (ok) {
                    authenticated = true
                    sendDisplayUpload(full = true)
                    if (sendTimeRequest) sendToApp(Packet(0x35, 0x21, 0x01, 0x52, ByteArray(0), 1, 1, 3))
                }
            }
            packet.cmdSet == 0xFE && packet.cmdId == 0x11 -> {
                for (f in Protobuf.decode(packet.payload)) {
                    when (f.number) {
                        76 -> { acOn = f.asBool; dc12vOn = f.asBool; usbOn = f.asBool }
                        18 -> dc12vOn = f.asBool
                    }
                }
                sendDisplayUpload(full = false)
            }
        }
    }

    private fun sendDisplayUpload(full: Boolean) {
        val w = ProtoWriter()
        w.int(367, if (acOn) 0b10 else 0b01)
        w.int(33, if (dc12vOn) 0b11 else 0b00)
        w.int(13, if (usbOn) 0b11 else 0b00)
        if (full) {
            w.fixed32Float(262, 87.5f)
            w.fixed32Float(3, 230f)
            w.fixed32Float(4, -120f)
            w.fixed32Float(158, 110f)
            w.int(269, 42)
            w.int(259, 31)
        }
        val plain = w.toByteArray()
        val key = (seqCounter++ and 0x7F) or 0x01
        val xored = ByteArray(plain.size) { (plain[it].toInt() xor key).toByte() }
        sendToApp(Packet(0x02, 0x21, 0xFE, 0x15, xored, 1, 1, 0x13, seq = byteArrayOf(key.toByte(), 0, 0, 0)))
    }

    private fun sendToApp(packet: Packet) {
        notify(sessionAssembler!!.encode(packet))
    }

    private fun notify(frame: ByteArray) {
        var i = 0
        while (i < frame.size) {
            notifications.trySend(frame.copyOfRange(i, minOf(frame.size, i + chunkSize)))
            i += chunkSize
        }
    }

    fun disconnect() {
        notifications.close()
    }
}

/** Test helper: protobuf float (wire type 5). */
fun ProtoWriter.fixed32Float(number: Int, value: Float): ProtoWriter = fixed32(number, value.toRawBits())
