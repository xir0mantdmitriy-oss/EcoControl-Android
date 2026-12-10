package ua.ecoflowapp

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import ua.ecoflowapp.ble.AuthError
import ua.ecoflowapp.ble.BleAuthException
import ua.ecoflowapp.ble.BleSession
import ua.ecoflowapp.cloud.CloudCodec
import ua.ecoflowapp.jvm.JvmCrypto
import ua.ecoflowapp.platform.md5
import ua.ecoflowapp.platform.secp160r1SharedSecret
import ua.ecoflowapp.protocol.Base64Lite
import ua.ecoflowapp.protocol.Crc
import ua.ecoflowapp.protocol.Delta3Commands
import ua.ecoflowapp.protocol.Delta3Decoder
import ua.ecoflowapp.protocol.EncFrame
import ua.ecoflowapp.protocol.EncFrameAssembler
import ua.ecoflowapp.protocol.KeyData
import ua.ecoflowapp.protocol.Packet
import ua.ecoflowapp.protocol.ProtoWriter
import ua.ecoflowapp.protocol.RawHeaderAssembler
import ua.ecoflowapp.protocol.SimpleFrameParser
import ua.ecoflowapp.protocol.StationModel
import ua.ecoflowapp.protocol.Type1Cipher
import ua.ecoflowapp.protocol.Type7Cipher
import ua.ecoflowapp.protocol.hexToBytes
import ua.ecoflowapp.protocol.toHex
import ua.ecoflowapp.ble.parseEcoFlowManufacturerData
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Reference vectors come from independent libraries (python-ecdsa, PyCryptodome, hashlib),
 * see README "Перевірка".
 */
class ProtocolTest {
    private val serial = "P321ZEB4ZE123456"
    private val userId = "1234567890"

    @Test
    fun crcCheckValues() {
        val check = "123456789".encodeToByteArray()
        assertEquals(0xF4, Crc.crc8(check))
        assertEquals(0xBB3D, Crc.crc16(check))
    }

    @Test
    fun keyTableMatchesReference() {
        val all = (0 until KeyData.size step 8).fold(ByteArray(0)) { acc, pos -> acc + KeyData.get8Bytes(pos) }
        assertEquals(65280, all.size)
        val sha = MessageDigest.getInstance("SHA-256").digest(all).toHex()
        assertEquals("3d1ba59b40c46bc86ba35fa231a3db196b448bbdfb1635c88ddd42f24abd4b2a", sha)
    }

    @Test
    fun ecdhMatchesPythonEcdsa() {
        val a = hexToBytes("1234567890abcdef1234567890abcdef12345678")
        val b = hexToBytes("0fedcba9876543210fedcba9876543210fedcba9")
        val pubA = JvmCrypto.publicKeyOf(a)
        val pubB = JvmCrypto.publicKeyOf(b)
        assertEquals(
            "d463026b5115d49f639b1bb411b9a9af37aa79bef17c1e630abccc30e297d91d00ac4522cbc1f0fa",
            pubA.toHex(),
        )
        assertEquals(
            "ee0138ce6e402dc3ae32d0e271f6a2e44d20037b27cf4e943c28a9b43f2f354c721f5c7d772d5505",
            pubB.toHex(),
        )
        val expected = "3ac2134e922b89ca7bb0dbb96e7c48a16539feed"
        assertEquals(expected, secp160r1SharedSecret(a, pubB).toHex())
        assertEquals(expected, secp160r1SharedSecret(b, pubA).toHex())
    }

    @Test
    fun ecdhRejectsPointOffCurve() {
        val bogus = ByteArray(40) { 1 }
        assertFailsWith<IllegalArgumentException> { secp160r1SharedSecret(ByteArray(20) { 5 }, bogus) }
    }

    @Test
    fun sessionKeyDerivation() {
        val key = BleSession.deriveSessionKey(hexToBytes("072a"), hexToBytes("101112131415161718191a1b1c1d1e1f"))
        assertEquals("c4cee369920c4e9a886f92e04131aa08", key.toHex())
    }

    @Test
    fun type7CipherMatchesPyCryptodome() {
        val cipher = Type7Cipher(hexToBytes("000102030405060708090a0b0c0d0e0f"), hexToBytes("6403b029ccff796f88ed6c80b94ffb80"))
        val plain = hexToBytes("aa0300009d0d000000000000213501013586")
        val ct = cipher.encrypt(plain)
        assertEquals("cdfb54e25ccfd7b3a2c1635bbe4c122f7d031076ab303178cf00a667872fa07c", ct.toHex())
        assertContentEquals(plain, cipher.decrypt(ct))
    }

    @Test
    fun authTokenIsUppercaseMd5() {
        assertEquals("C526F0C7671B5AFBF704A1E465FFEBBB", md5((userId + serial).encodeToByteArray()).toHex().uppercase())
    }

    @Test
    fun packetRoundTrip() {
        val p = Packet(0x21, 0x35, 0x35, 0x86, "ABC".encodeToByteArray(), 1, 1, 3)
        val bytes = p.toBytes()
        assertEquals(0xAA, bytes[0].toInt() and 0xFF)
        assertEquals(18 + 3 + 2, bytes.size)
        val back = Packet.parse(bytes, xorPayload = true)
        assertEquals(0x21, back.src)
        assertEquals(0x35, back.dst)
        assertEquals(0x86, back.cmdId)
        assertEquals("ABC", back.payload.decodeToString())

        val corrupted = bytes.copyOf().also { it[it.size - 1] = (it[it.size - 1] + 1).toByte() }
        assertFailsWith<ua.ecoflowapp.protocol.PacketException> { Packet.parse(corrupted, true) }
    }

    @Test
    fun packetXorPayload() {
        val plain = byteArrayOf(0x10, 0x20, 0x30)
        val key = 0x5A
        val xored = ByteArray(3) { (plain[it].toInt() xor key).toByte() }
        val bytes = Packet(2, 0x21, 0xFE, 0x15, xored, 1, 1, 0x13, seq = byteArrayOf(key.toByte(), 0, 0, 0)).toBytes()
        assertContentEquals(plain, Packet.parse(bytes, xorPayload = true).payload)
        assertContentEquals(xored, Packet.parse(bytes, xorPayload = false).payload)
    }

    @Test
    fun encFrameReassemblyAcrossChunks() {
        val cipher = Type7Cipher(ByteArray(16) { 7 }, ByteArray(16) { 9 })
        val a = EncFrameAssembler(cipher)
        val b = EncFrameAssembler(cipher)
        val p1 = Packet(0x02, 0x21, 0xFE, 0x15, ByteArray(70) { it.toByte() }, 1, 1, 0x13)
        val p2 = Packet(0x35, 0x21, 0x35, 0x86, byteArrayOf(0), 1, 1, 3)
        val stream = byteArrayOf(0x00, 0x13) + a.encode(p1) + a.encode(p2)
        val out = mutableListOf<ByteArray>()
        stream.toList().chunked(7).forEach { out += b.reassemble(it.toByteArray()) }
        assertEquals(2, out.size)
        assertEquals(0x15, Packet.parse(out[0], false).cmdId)
        assertEquals(0x86, Packet.parse(out[1], false).cmdId)
    }

    @Test
    fun rawHeaderAssemblerRoundTrip() {
        val sn = serial
        val cipher = Type1Cipher(md5(sn.encodeToByteArray()), md5(sn.reversed().encodeToByteArray()))
        val asm = RawHeaderAssembler(cipher)
        val p = Packet(0x02, 0x21, 0xFE, 0x15, ByteArray(33) { (it * 3).toByte() }, 1, 1, 3)
        val wire = asm.encode(p)
        val out = RawHeaderAssembler(cipher).reassemble(wire)
        assertEquals(1, out.size)
        assertContentEquals(p.payload, Packet.parse(out[0], false).payload)
    }

    @Test
    fun simpleFrameParser() {
        val frame = EncFrame.simple(byteArrayOf(1, 2, 3))
        assertEquals(11, frame.size)
        assertEquals("5a5a00010500010203", frame.toHex().substring(0, 18))
        assertEquals(Crc.crc16(frame, 0, 9), (frame[9].toInt() and 0xFF) or ((frame[10].toInt() and 0xFF) shl 8))
        val parser = SimpleFrameParser()
        assertNull(parser.parse(frame.copyOfRange(0, 5)))
        assertContentEquals(byteArrayOf(1, 2, 3), parser.parse(frame.copyOfRange(5, frame.size)))
    }

    @Test
    fun configWriteEncoding() {
        assertEquals("e00401", Delta3Commands.acOutput(true).toHex())
        assertEquals("e00400", Delta3Commands.acOutput(false).toHex())
        assertEquals("900101", Delta3Commands.dc12vOutput(true).toHex())
        assertEquals("980100", Delta3Commands.usbOutput(false).toHex())
        val packet = Delta3Commands.blePacket(Delta3Commands.acOutput(true))
        assertEquals(0x20, packet.src)
        assertEquals(0x02, packet.dst)
        assertEquals(0x13, packet.version)
    }

    @Test
    fun displayUploadDecoding() {
        val payload = ProtoWriter()
            .fixed32Float(262, 87.5f)
            .fixed32Float(4, -120f)
            .fixed32Float(158, -45f)
            .int(367, 2)
            .int(33, 1)
            .int(268, 300)
            .int(259, -3)
            .string(999, "ignored")
            .toByteArray()
        val s = Delta3Decoder.decodeDisplayUpload(payload)
        assertEquals(88, s.batteryPercent)
        assertEquals(120f, s.outputPowerW)
        assertEquals(true, s.acOutOn)
        assertEquals(false, s.dc12vOn)
        assertEquals(300, s.dischargeMinutes)
        assertEquals(-3, s.cellTempC)
        assertEquals(false, s.isCharging)

        val merged = s.merge(Delta3Decoder.decodeDisplayUpload(ProtoWriter().int(367, 1).toByteArray()))
        assertEquals(false, merged.acOutOn)
        assertEquals(88, merged.batteryPercent)
    }

    @Test
    fun cloudSetCommandRoundTrip() {
        val msg = CloudCodec.setCommand(Delta3Commands.acOutput(true), serial, seq = 999912345)
        val headers = CloudCodec.decodeHeaders(msg)
        assertEquals(1, headers.size)
        assertEquals(32, headers[0].src)
        assertEquals(2, headers[0].dest)
        assertEquals(254, headers[0].cmdFunc)
        assertEquals(17, headers[0].cmdId)
        assertEquals("e00401", headers[0].pdata.toHex())
    }

    @Test
    fun cloudIncomingXorAndBase64() {
        val display = ProtoWriter().fixed32Float(262, 55f).int(367, 2).toByteArray()
        val seq = 0x12345677L
        val key = (seq and 0xFF).toInt()
        val xored = ByteArray(display.size) { (display[it].toInt() xor key).toByte() }
        val message = ProtoWriter().message(1) {
            bytes(1, xored)
            int(2, 2)
            int(3, 32)
            int(6, 1)
            int(8, 254)
            int(9, 21)
            varint(14, seq)
        }.toByteArray()
        assertEquals(55, CloudCodec.decodeState(message)?.batteryPercent)
        val b64 = Base64Lite.encode(message).encodeToByteArray()
        assertEquals(true, CloudCodec.decodeState(b64)?.acOutOn)
        assertNull(CloudCodec.decodeState(CloudCodec.getAllRequest()))
    }

    @Test
    fun base64MatchesJdk() {
        for (len in 0..40) {
            val data = ByteArray(len) { (it * 37 + len).toByte() }
            val jdk = java.util.Base64.getEncoder().encodeToString(data)
            assertEquals(jdk, Base64Lite.encode(data))
            assertContentEquals(data, Base64Lite.decode(jdk))
        }
    }

    @Test
    fun manufacturerDataParsing() {
        val man = byteArrayOf(0x05) + serial.encodeToByteArray() + ByteArray(5) + byteArrayOf(0b0111000)
        val adv = parseEcoFlowManufacturerData(man)!!
        assertEquals(serial, adv.serial)
        assertEquals(7, adv.encryptType)
        assertEquals(StationModel.DELTA3_CLASSIC, StationModel.fromSerial(adv.serial))
        assertEquals(StationModel.DELTA3, StationModel.fromSerial("P231XXXX"))
    }

    @Test
    fun rtcPayload() {
        assertEquals("78563412" + "02" + "00", BleSession.rtcPayload(0x12345678, 7200).toHex())
        assertEquals("78563412" + "05" + "32", BleSession.rtcPayload(0x12345678, 19800).toHex())
        assertEquals("78563412" + "fd" + "ce", BleSession.rtcPayload(0x12345678, -12600).toHex())
    }

    // ---- end-to-end against the simulator -------------------------------------------------

    @Test
    fun handshakeAndControlEndToEnd() = runBlocking {
        val sim = StationSimulator(serial, boundUserId = userId, sendTimeRequest = true)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val logs = mutableListOf<String>()
        val session = BleSession(sim, serial, userId, encryptType = 7, log = { synchronized(logs) { logs += it } }, stepTimeoutMs = 5_000)
        try {
            withTimeout(10_000) { session.connect(scope) }
            assertTrue(sim.authenticated)
            assertTrue(sim.writeTypes.all { it }, "type 7 must write with response")

            val state = withTimeout(5_000) { session.state.first { it.batteryPercent != null } }
            assertEquals(88, state.batteryPercent)
            assertEquals(false, state.acOutOn)
            assertEquals(false, state.dc12vOn)
            assertEquals(false, state.usbOn)
            assertEquals(120f, state.outputPowerW)
            assertTrue(state.isCharging)

            session.sendConfig(Delta3Commands.acOutput(true))
            val afterAc = withTimeout(5_000) { session.state.first { it.acOutOn == true } }
            assertTrue(sim.acOn)
            assertTrue(sim.dc12vOn, "DC 12 V follows the AC master switch on DELTA 3 Classic")
            assertTrue(sim.usbOn, "USB follows the AC master switch on DELTA 3 Classic")
            assertEquals(true, afterAc.dc12vOn)
            assertEquals(true, afterAc.usbOn)
            assertEquals(88, afterAc.batteryPercent, "merge must keep earlier values")

            session.sendConfig(Delta3Commands.acOutput(false))
            val afterOff = withTimeout(5_000) { session.state.first { it.acOutOn == false && it.dc12vOn == false && it.usbOn == false } }
            assertEquals(false, sim.acOn)
            assertEquals(false, sim.dc12vOn)
            assertEquals(false, sim.usbOn)
            assertEquals(false, afterOff.dc12vOn)
            assertEquals(false, afterOff.usbOn)

            // The station asked for the time: UTC sync + RTC respond + RTC check.
            withTimeout(5_000) {
                while (sim.received.none { it.cmdSet == 0x01 && it.cmdId == 0x53 }) delay(20)
            }
            assertTrue(sim.received.any { it.dst == 0x0B && it.cmdId == 0x55 })
            assertTrue(sim.received.any { it.cmdSet == 0x01 && it.cmdId == 0x52 })
        } finally {
            session.close()
            sim.disconnect()
            scope.cancel()
        }
    }

    @Test
    fun wrongUserIdIsReported() = runBlocking {
        val sim = StationSimulator(serial, boundUserId = "someone-else")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val session = BleSession(sim, serial, userId, encryptType = 7, stepTimeoutMs = 5_000)
        try {
            val e = assertFailsWith<BleAuthException> { withTimeout(10_000) { session.connect(scope) } }
            assertEquals(AuthError.WRONG_KEY, e.error)
        } finally {
            session.close()
            sim.disconnect()
            scope.cancel()
        }
    }
}
