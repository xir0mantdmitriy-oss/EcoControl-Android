package ua.ecoflowapp.cloud

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import ua.ecoflowapp.platform.MqttConnection
import ua.ecoflowapp.protocol.StationState
import kotlin.random.Random

/** Opens an MQTT connection; the real one is [ua.ecoflowapp.platform.mqttConnect]. */
typealias MqttConnector = suspend (host: String, port: Int, clientId: String, username: String, password: String) -> MqttConnection

/** Live MQTT session for one station. */
class CloudSession(
    private val account: CloudAccount,
    private val credentials: MqttCredentials,
    private val serial: String,
    private val connector: MqttConnector,
    private val log: (String) -> Unit = {},
) {
    private val _state = MutableStateFlow(StationState())
    val state: StateFlow<StationState> = _state.asStateFlow()

    private val _online = MutableStateFlow(false)
    val online: StateFlow<Boolean> = _online.asStateFlow()

    private var connection: MqttConnection? = null
    private val jobs = mutableListOf<Job>()

    private val uid get() = account.userId
    private val propertyTopic get() = "/app/device/property/$serial"
    private val getTopic get() = "/app/$uid/$serial/thing/property/get"
    private val getReplyTopic get() = "/app/$uid/$serial/thing/property/get_reply"
    private val setTopic get() = "/app/$uid/$serial/thing/property/set"
    private val setReplyTopic get() = "/app/$uid/$serial/thing/property/set_reply"

    suspend fun connect(scope: CoroutineScope) {
        val clientId = "ANDROID_${randomHex(32).uppercase()}_$uid"
        log("Підключення до ${credentials.host}:${credentials.port}")
        val conn = connector(credentials.host, credentials.port, clientId, credentials.username, credentials.password)
        connection = conn
        _online.value = true

        jobs += scope.launch {
            conn.messages.collect { msg ->
                try {
                    if (msg.topic == setReplyTopic) {
                        log("Станція підтвердила команду")
                    }
                    CloudCodec.decodeState(msg.payload)?.let { update ->
                        _state.value = _state.value.merge(update)
                    }
                } catch (e: Exception) {
                    log("Не вдалося розібрати повідомлення: ${e.message}")
                }
            }
        }
        jobs += scope.launch {
            conn.connected.collect { _online.value = it }
        }

        conn.subscribe(listOf(propertyTopic, getReplyTopic, setReplyTopic))
        log("Підписку оформлено")

        jobs += scope.launch {
            while (isActive) {
                try {
                    conn.publish(getTopic, CloudCodec.getAllRequest())
                } catch (e: Exception) {
                    log("Запит даних не надіслано: ${e.message}")
                }
                delay(30_000)
            }
        }
    }

    suspend fun sendConfig(configWrite: ByteArray) {
        val conn = connection ?: throw CloudException("Немає з'єднання з хмарою")
        conn.publish(setTopic, CloudCodec.setCommand(configWrite, serial))
        // Ask for a fresh snapshot shortly after the command so the UI reflects it.
        conn.publish(getTopic, CloudCodec.getAllRequest())
    }

    suspend fun close() {
        jobs.forEach { it.cancel() }
        jobs.clear()
        try {
            connection?.close()
        } catch (_: Exception) {
        }
        connection = null
        _online.value = false
    }

    private fun randomHex(length: Int): String {
        val chars = "0123456789abcdef"
        return buildString(length) { repeat(length) { append(chars[Random.nextInt(16)]) } }
    }
}
