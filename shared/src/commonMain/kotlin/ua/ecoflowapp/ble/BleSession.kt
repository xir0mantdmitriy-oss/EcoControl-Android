package ua.ecoflowapp.ble

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import ua.ecoflowapp.platform.currentTimeMillis
import ua.ecoflowapp.platform.md5
import ua.ecoflowapp.platform.secp160r1GenerateKeyPair
import ua.ecoflowapp.platform.secp160r1SharedSecret
import ua.ecoflowapp.platform.timezoneOffsetSeconds
import ua.ecoflowapp.protocol.Delta3Commands
import ua.ecoflowapp.protocol.Delta3Decoder
import ua.ecoflowapp.protocol.EncFrame
import ua.ecoflowapp.protocol.EncFrameAssembler
import ua.ecoflowapp.protocol.FrameAssembler
import ua.ecoflowapp.protocol.KeyData
import ua.ecoflowapp.protocol.Packet
import ua.ecoflowapp.protocol.PacketException
import ua.ecoflowapp.protocol.PassthroughAssembler
import ua.ecoflowapp.protocol.ProtoWriter
import ua.ecoflowapp.protocol.RawHeaderAssembler
import ua.ecoflowapp.protocol.SimpleFrameParser
import ua.ecoflowapp.protocol.StationState
import ua.ecoflowapp.protocol.Type1Cipher
import ua.ecoflowapp.protocol.Type7Cipher
import ua.ecoflowapp.protocol.ByteWriter
import ua.ecoflowapp.protocol.slice
import ua.ecoflowapp.protocol.toHex
import ua.ecoflowapp.protocol.u8

/** Raw GATT link: notifications in, writes out. Implemented with Kable and by the test simulator. */
interface BleLink {
    /** Notification chunks from the device, in order. Closed when the link drops. */
    val incoming: ReceiveChannel<ByteArray>

    suspend fun write(data: ByteArray, withResponse: Boolean)
}

enum class AuthError(val code: Int, val message: String) {
    NEED_REFRESH_TOKEN(1, "Станція просить оновити токен: перевірте User ID"),
    DEVICE_INTERNAL(2, "Внутрішня помилка станції"),
    ALREADY_BOUND(3, "Станція прив'язана до іншого облікового запису EcoFlow"),
    NEED_BIND_FIRST(4, "Спершу прив'яжіть станцію в офіційному застосунку EcoFlow"),
    APP_SEND_DATA(5, "Станція не прийняла дані авторизації"),
    WRONG_KEY(6, "Неправильний ключ: перевірте User ID і серійний номер"),
    MAX_DEVICES(7, "Досягнуто ліміту підключених пристроїв"),
    UNKNOWN(-1, "Невідома помилка авторизації");

    companion object {
        fun fromPayload(payload: ByteArray): AuthError? {
            if (payload.size == 1 && payload[0].toInt() == 0) return null
            if (payload.size == 1) return entries.firstOrNull { it.code == payload.u8(0) } ?: UNKNOWN
            return UNKNOWN
        }
    }
}

class BleAuthException(val error: AuthError, payload: ByteArray) :
    Exception("${error.message} (відповідь станції: ${payload.toHex()})")

class BleProtocolException(message: String) : Exception(message)

/**
 * EcoFlow BLE session for Delta 3 family: handshake, authentication, data pump, commands.
 * Ported from ha-ef-ble `eflib/connection.py` and `devices/_delta3_base.py` (Apache-2.0).
 */
class BleSession(
    private val link: BleLink,
    private val serial: String,
    private val userId: String,
    private val encryptType: Int,
    private val log: (String) -> Unit = {},
    private val stepTimeoutMs: Long = 20_000,
) {
    private val _state = MutableStateFlow(StationState())
    val state: StateFlow<StationState> = _state.asStateFlow()

    private var assembler: FrameAssembler = PassthroughAssembler()
    private val writeMutex = Mutex()
    private var authResult = CompletableDeferred<Unit>()
    private var authSent = false
    private var lastTimeSyncMs = 0L
    private var pumpJob: Job? = null

    /** Completes when the link closes (station out of range, Bluetooth off, disconnect). */
    val closed = CompletableDeferred<Unit>()

    /**
     * Runs the full handshake; returns once the station accepted the user id.
     * The data pump keeps running in [scope] until the link closes or the scope is cancelled.
     */
    suspend fun connect(scope: CoroutineScope) {
        when (encryptType) {
            0 -> {
                log("Шифрування: немає (тип 0)")
                assembler = PassthroughAssembler()
                sendPacket(authStatusPacket())
            }
            1 -> {
                log("Шифрування: тип 1")
                val key = md5(serial.encodeToByteArray())
                val iv = md5(serial.reversed().encodeToByteArray())
                assembler = RawHeaderAssembler(Type1Cipher(key, iv))
                sendPacket(authStatusPacket())
            }
            else -> {
                log("Шифрування: тип $encryptType (ECDH)")
                initSessionKey()
            }
        }

        pumpJob = scope.launch { pump() }

        authSent = true
        sendPacket(authPacket())
        withTimeout(stepTimeoutMs) { authResult.await() }
        log("Авторизацію пройдено")
    }

    fun close() {
        pumpJob?.cancel()
    }

    suspend fun sendConfig(configWrite: ByteArray) {
        sendPacket(Delta3Commands.blePacket(configWrite))
    }

    // ---- handshake (encrypt_type 7) -------------------------------------------------------

    private suspend fun initSessionKey() {
        // 1. Public key exchange.
        val keyPair = secp160r1GenerateKeyPair()
        writeRaw(EncFrame.simple(byteArrayOf(0x01, 0x00) + keyPair.publicKey), withResponse = true)
        val pubReply = readSimple(expectedType = 0x01, minLength = 43)
        val size = ecdhTypeSize(pubReply.u8(2))
        if (pubReply.size < size + 3) throw BleProtocolException("Короткий публічний ключ станції: ${pubReply.toHex()}")
        if (size != 40) throw BleProtocolException("Непідтримувана крива ECDH (розмір ключа $size)")
        val devicePublicKey = pubReply.copyOfRange(3, 3 + size)
        val shared = secp160r1SharedSecret(keyPair.privateKey, devicePublicKey)
        val iv = md5(shared)
        val tempCipher = Type7Cipher(shared.copyOfRange(0, 16), iv)
        log("Обмін ключами виконано")

        // 2. Session key request.
        writeRaw(EncFrame.simple(byteArrayOf(0x02)), withResponse = true)
        val keyReply = readSimple(expectedType = 0x02, minLength = 33)
        val decrypted = tempCipher.decrypt(keyReply.slice(1))
        if (decrypted.size < 18) throw BleProtocolException("Коротка відповідь із ключем сесії")
        val sessionKey = deriveSessionKey(seed = decrypted.copyOfRange(16, 18), srand = decrypted.copyOfRange(0, 16))
        assembler = EncFrameAssembler(Type7Cipher(sessionKey, iv))
        log("Ключ сесії отримано")

        // 3. Auth status.
        sendPacket(authStatusPacket())
        withTimeout(stepTimeoutMs) {
            while (true) {
                val chunk = link.incoming.receive()
                val packets = decode(chunk)
                val replies = packets.filter { isAuthExchange(it) }
                packets.filterNot { isAuthExchange(it) }.forEach { handlePacket(it) }
                if (replies.isNotEmpty()) break
            }
        }
    }

    /** Each stage uses its own parser so a stray fragment is never spliced into key material. */
    private suspend fun readSimple(expectedType: Int, minLength: Int): ByteArray {
        val parser = SimpleFrameParser()
        return withTimeout(stepTimeoutMs) {
            var result: ByteArray? = null
            while (result == null) {
                val payload = parser.parse(link.incoming.receive()) ?: continue
                if (payload.isNotEmpty() && payload.u8(0) == expectedType && payload.size >= minLength) {
                    result = payload
                } else {
                    log("Пропущено службовий кадр: ${payload.toHex()}")
                }
            }
            result
        }
    }

    // ---- data path ------------------------------------------------------------------------

    private suspend fun pump() {
        try {
            for (chunk in link.incoming) {
                for (packet in decode(chunk)) handlePacket(packet)
            }
        } finally {
            closed.complete(Unit)
            if (!authResult.isCompleted) {
                authResult.completeExceptionally(BleProtocolException("Зв'язок зі станцією втрачено під час авторизації"))
            }
        }
    }

    private fun decode(chunk: ByteArray): List<Packet> {
        val out = mutableListOf<Packet>()
        val raws = try {
            assembler.reassemble(chunk)
        } catch (e: Exception) {
            log("Не вдалося розібрати кадр: ${e.message}")
            return out
        }
        for (raw in raws) {
            try {
                out += Packet.parse(raw, xorPayload = true)
            } catch (e: PacketException) {
                log("Пропущено пакет: ${e.message}")
            }
        }
        return out
    }

    private suspend fun handlePacket(packet: Packet) {
        val isAuthReply = packet.src == AUTH_DST && packet.cmdSet == 0x35 && packet.cmdId == 0x86
        if (authSent && !authResult.isCompleted) {
            if (isAuthReply) {
                val error = AuthError.fromPayload(packet.payload)
                if (error == null) authResult.complete(Unit)
                else authResult.completeExceptionally(BleAuthException(error, packet.payload))
                return
            }
            if (!isAuthExchange(packet)) authResult.complete(Unit)
        }

        when {
            packet.src == 0x02 && packet.cmdSet == 0xFE && packet.cmdId == 0x15 -> {
                try {
                    val update = Delta3Decoder.decodeDisplayUpload(packet.payload)
                    _state.value = _state.value.merge(update)
                } catch (e: Exception) {
                    log("Не вдалося розібрати дані станції: ${e.message}")
                }
            }
            packet.src == 0x35 && packet.cmdSet == 0x01 && packet.cmdId == Packet.CMD_SET_RET_TIME -> {
                if (packet.payload.isEmpty()) sendTime()
            }
        }
    }

    private suspend fun sendTime() {
        val now = currentTimeMillis()
        if (now - lastTimeSyncMs < 30_000) return
        lastTimeSyncMs = now
        val seconds = now / 1000
        val utc = ProtoWriter().varint(1, seconds).toByteArray()
        sendPacket(Packet(0x21, 0x0B, 0x01, 0x55, utc, 1, 1, 0x13))
        val rtc = rtcPayload(seconds, timezoneOffsetSeconds())
        sendPacket(Packet(0x21, 0x35, 0x01, Packet.CMD_SET_RET_TIME, rtc, 1, 1, 0x03))
        sendPacket(Packet(0x21, 0x35, 0x01, Packet.CMD_CHECK_RET_TIME, rtc, 1, 1, 0x03))
        log("Час станції синхронізовано")
    }

    // ---- packets --------------------------------------------------------------------------

    private fun authStatusPacket() = Packet(0x21, AUTH_DST, 0x35, 0x89, ByteArray(0), 1, 1, 3)

    private fun authPacket(): Packet {
        val digest = md5((userId + serial).encodeToByteArray())
        val token = digest.toHex().uppercase().encodeToByteArray()
        return Packet(0x21, AUTH_DST, 0x35, 0x86, token, 1, 1, 3)
    }

    private fun isAuthExchange(packet: Packet) = packet.src == AUTH_DST && packet.cmdSet == 0x35

    private suspend fun sendPacket(packet: Packet) {
        writeRaw(assembler.encode(packet), assembler.writeWithResponse)
    }

    private suspend fun writeRaw(data: ByteArray, withResponse: Boolean) {
        writeMutex.withLock { link.write(data, withResponse) }
    }

    companion object {
        private const val AUTH_DST = 0x35

        fun ecdhTypeSize(type: Int): Int = when (type) {
            1 -> 52
            2 -> 56
            else -> 40
        }

        fun deriveSessionKey(seed: ByteArray, srand: ByteArray): ByteArray {
            val pos = seed.u8(0) * 0x10 + ((seed.u8(1) - 1) and 0xFF) * 0x100
            if (pos + 16 > KeyData.size) throw BleProtocolException("Станція надіслала некоректне зерно ключа")
            val material = KeyData.get8Bytes(pos) + KeyData.get8Bytes(pos + 8) + srand.copyOfRange(0, 16)
            return md5(material)
        }

        /** LE32 seconds + int8 hours + int8 "minutes" (fraction of hour * 100), as in ha-ef-ble. */
        fun rtcPayload(seconds: Long, tzOffsetSeconds: Int): ByteArray {
            val hours = tzOffsetSeconds / 3600.0
            val major = hours.toInt()
            val minor = ((hours - major) * 100).toInt()
            return ByteWriter().u32le(seconds).u8(major and 0xFF).u8(minor and 0xFF).toByteArray()
        }
    }
}
