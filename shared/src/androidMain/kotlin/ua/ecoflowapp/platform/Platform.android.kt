package ua.ecoflowapp.platform

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ua.ecoflowapp.jvm.JvmCrypto
import ua.ecoflowapp.jvm.JvmHttp
import ua.ecoflowapp.jvm.PahoMqtt
import java.util.TimeZone

// Android actuals: thin delegates to the shared `platform-jvm` module.

actual fun md5(data: ByteArray): ByteArray = JvmCrypto.md5(data)

actual fun aesCbcEncryptNoPadding(key: ByteArray, iv: ByteArray, data: ByteArray): ByteArray =
    JvmCrypto.aesCbc(true, key, iv, data)

actual fun aesCbcDecryptNoPadding(key: ByteArray, iv: ByteArray, data: ByteArray): ByteArray =
    JvmCrypto.aesCbc(false, key, iv, data)

actual fun secureRandomBytes(count: Int): ByteArray = JvmCrypto.randomBytes(count)

actual fun secp160r1GenerateKeyPair(): EcKeyPair =
    JvmCrypto.generateKeyPair().let { (priv, pub) -> EcKeyPair(priv, pub) }

actual fun secp160r1SharedSecret(privateKey: ByteArray, peerPublicKey: ByteArray): ByteArray =
    JvmCrypto.sharedSecret(privateKey, peerPublicKey)

actual fun currentTimeMillis(): Long = System.currentTimeMillis()

actual fun timezoneOffsetSeconds(): Int = TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 1000

actual fun logLine(tag: String, message: String) {
    android.util.Log.i(tag, message)
}

actual val ioDispatcher: CoroutineDispatcher get() = Dispatchers.IO

actual suspend fun httpRequest(
    method: String,
    url: String,
    headers: Map<String, String>,
    body: String?,
): HttpResponse = withContext(Dispatchers.IO) {
    val (code, text) = JvmHttp.request(method, url, headers, body)
    HttpResponse(code, text)
}

actual suspend fun mqttConnect(
    host: String,
    port: Int,
    clientId: String,
    username: String,
    password: String,
): MqttConnection = withContext(Dispatchers.IO) {
    val bridge = BridgedMqttConnection()
    val paho = PahoMqtt(onMessage = bridge::deliver, onConnectionChanged = bridge::setConnected)
    paho.connect(host, port, clientId, username, password)
    bridge.attach(subscribe = paho::subscribe, publish = paho::publish, close = paho::close)
    bridge
}

/** Set from MainActivity before the controller is created. */
object AndroidPlatform {
    lateinit var appContext: android.content.Context
}

actual fun createKeyValueStore(): KeyValueStore = object : KeyValueStore {
    private val prefs = AndroidPlatform.appContext.getSharedPreferences("ecoflow_station", android.content.Context.MODE_PRIVATE)

    override fun get(key: String): String? = prefs.getString(key, null)

    override fun put(key: String, value: String?) {
        prefs.edit().apply { if (value == null) remove(key) else putString(key, value) }.apply()
    }
}
