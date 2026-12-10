package ua.ecoflowapp.platform

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/** Dispatcher for blocking I/O (Dispatchers.IO on JVM/Android). */
expect val ioDispatcher: CoroutineDispatcher

class HttpResponse(val code: Int, val body: String)

/** Blocking-safe HTTPS request (runs on an IO dispatcher internally). */
expect suspend fun httpRequest(
    method: String,
    url: String,
    headers: Map<String, String>,
    body: String? = null,
): HttpResponse

class MqttMessage(val topic: String, val payload: ByteArray)

interface MqttConnection {
    val messages: Flow<MqttMessage>

    /** Emits false when the broker connection is lost. */
    val connected: Flow<Boolean>

    suspend fun subscribe(topics: List<String>)

    suspend fun publish(topic: String, payload: ByteArray, qos: Int = 1)

    suspend fun close()
}

/**
 * Adapts a callback-style blocking MQTT client (Paho) to [MqttConnection].
 * Platform code creates it, wires the client callbacks to [deliver]/[setConnected],
 * then calls [attach] once the client is connected.
 */
class BridgedMqttConnection : MqttConnection {
    private val _messages = MutableSharedFlow<MqttMessage>(extraBufferCapacity = 512)
    private val _connected = MutableStateFlow(false)
    override val messages: Flow<MqttMessage> = _messages.asSharedFlow()
    override val connected: Flow<Boolean> = _connected.asStateFlow()

    private var subscribeFn: (List<String>) -> Unit = { error("not attached") }
    private var publishFn: (String, ByteArray, Int) -> Unit = { _, _, _ -> error("not attached") }
    private var closeFn: () -> Unit = {}

    fun deliver(topic: String, payload: ByteArray) {
        _messages.tryEmit(MqttMessage(topic, payload))
    }

    fun setConnected(value: Boolean) {
        _connected.value = value
    }

    fun attach(
        subscribe: (List<String>) -> Unit,
        publish: (String, ByteArray, Int) -> Unit,
        close: () -> Unit,
    ) {
        subscribeFn = subscribe
        publishFn = publish
        closeFn = close
    }

    override suspend fun subscribe(topics: List<String>) = withContext(ioDispatcher) { subscribeFn(topics) }

    override suspend fun publish(topic: String, payload: ByteArray, qos: Int) =
        withContext(ioDispatcher) { publishFn(topic, payload, qos) }

    override suspend fun close() = withContext(ioDispatcher) { closeFn() }
}

/** Connects over TLS (`ssl://host:port`). Throws on failure. */
expect suspend fun mqttConnect(
    host: String,
    port: Int,
    clientId: String,
    username: String,
    password: String,
): MqttConnection
