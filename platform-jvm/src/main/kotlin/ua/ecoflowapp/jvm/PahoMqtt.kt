package ua.ecoflowapp.jvm

import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken
import org.eclipse.paho.client.mqttv3.MqttCallbackExtended
import org.eclipse.paho.client.mqttv3.MqttClient
import org.eclipse.paho.client.mqttv3.MqttConnectOptions
import org.eclipse.paho.client.mqttv3.MqttMessage
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence

/**
 * Thin blocking wrapper around Eclipse Paho (pure Java, works on Android and desktop).
 * Calls must be made off the main thread. Subscriptions are restored after auto-reconnect.
 */
class PahoMqtt(
    private val onMessage: (topic: String, payload: ByteArray) -> Unit,
    private val onConnectionChanged: (connected: Boolean) -> Unit,
) {
    private var client: MqttClient? = null
    private val topics = linkedSetOf<String>()

    fun connect(host: String, port: Int, clientId: String, username: String, password: String) {
        val c = MqttClient("ssl://$host:$port", clientId, MemoryPersistence())
        c.setCallback(object : MqttCallbackExtended {
            override fun connectComplete(reconnect: Boolean, serverURI: String?) {
                onConnectionChanged(true)
                if (reconnect) {
                    val snapshot = synchronized(topics) { topics.toTypedArray() }
                    if (snapshot.isNotEmpty()) {
                        runCatching { c.subscribe(snapshot, IntArray(snapshot.size) { 1 }) }
                    }
                }
            }

            override fun connectionLost(cause: Throwable?) = onConnectionChanged(false)

            override fun messageArrived(topic: String, message: MqttMessage) = onMessage(topic, message.payload)

            override fun deliveryComplete(token: IMqttDeliveryToken?) = Unit
        })
        val options = MqttConnectOptions().apply {
            userName = username
            this.password = password.toCharArray()
            isCleanSession = true
            keepAliveInterval = 15
            connectionTimeout = 20
            isAutomaticReconnect = true
            mqttVersion = MqttConnectOptions.MQTT_VERSION_3_1_1
        }
        c.connect(options)
        client = c
        onConnectionChanged(true)
    }

    fun subscribe(newTopics: List<String>) {
        val c = client ?: error("MQTT is not connected")
        synchronized(topics) { topics.addAll(newTopics) }
        c.subscribe(newTopics.toTypedArray(), IntArray(newTopics.size) { 1 })
    }

    fun publish(topic: String, payload: ByteArray, qos: Int) {
        val c = client ?: error("MQTT is not connected")
        c.publish(topic, payload, qos, false)
    }

    fun close() {
        val c = client ?: return
        client = null
        runCatching { if (c.isConnected) c.disconnect(2_000) }
        runCatching { c.close() }
        onConnectionChanged(false)
    }
}
