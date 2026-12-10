package ua.ecoflowapp

import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import ua.ecoflowapp.app.ClosableBleLink
import ua.ecoflowapp.app.Connection
import ua.ecoflowapp.app.FoundDevice
import ua.ecoflowapp.app.Mode
import ua.ecoflowapp.app.Port
import ua.ecoflowapp.app.StationBackend
import ua.ecoflowapp.app.StationController
import ua.ecoflowapp.cloud.CloudAccount
import ua.ecoflowapp.cloud.CloudCodec
import ua.ecoflowapp.cloud.CloudRegion
import ua.ecoflowapp.cloud.MqttConnector
import ua.ecoflowapp.cloud.MqttCredentials
import ua.ecoflowapp.platform.KeyValueStore
import ua.ecoflowapp.platform.MqttConnection
import ua.ecoflowapp.platform.MqttMessage
import ua.ecoflowapp.protocol.ProtoWriter
import ua.ecoflowapp.protocol.Protobuf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ControllerTest {
    private val serial = "P321ZEB4ZE123456"
    private val userId = "1234567890"

    private class MemoryStore : KeyValueStore {
        val map = mutableMapOf<String, String>()
        override fun get(key: String) = map[key]
        override fun put(key: String, value: String?) {
            if (value == null) map.remove(key) else map[key] = value
        }
    }

    /** Fake cloud station: answers get-all and applies set commands. */
    private class FakeMqtt : MqttConnection {
        val acOn = MutableStateFlow(false)
        val published = mutableListOf<String>()
        private val incoming = MutableSharedFlow<MqttMessage>(extraBufferCapacity = 64)
        override val messages: Flow<MqttMessage> = incoming
        override val connected = MutableStateFlow(true)

        override suspend fun subscribe(topics: List<String>) = Unit

        override suspend fun publish(topic: String, payload: ByteArray, qos: Int) {
            published += topic
            if (topic.endsWith("/set")) {
                val header = CloudCodec.decodeHeaders(payload).single()
                Protobuf.decode(header.pdata).firstOrNull { it.number == 76 }?.let { acOn.value = it.asBool }
            }
            val display = ProtoWriter().fixed32Float(262, 64f).int(367, if (acOn.value) 2 else 1).toByteArray()
            val reply = ProtoWriter().message(1) {
                bytes(1, display); int(2, 2); int(3, 32); int(8, 254); int(9, 21); varint(14, 1)
            }.toByteArray()
            incoming.tryEmit(MqttMessage("/app/device/property/X", reply))
        }

        override suspend fun close() {
            connected.value = false
        }
    }

    private inner class FakeBackend(boundUser: String) : StationBackend {
        val sim = StationSimulator(serial, boundUser)
        val mqtt = FakeMqtt()

        override fun scan(): Flow<FoundDevice> = flowOf(FoundDevice("EF-P3123456", serial, 7, -60, Unit))

        override suspend fun openBle(device: FoundDevice, log: (String) -> Unit): ClosableBleLink = object : ClosableBleLink {
            override val incoming: ReceiveChannel<ByteArray> get() = sim.incoming
            override suspend fun write(data: ByteArray, withResponse: Boolean) = sim.write(data, withResponse)
            override suspend fun close() = sim.disconnect()
        }

        override suspend fun login(email: String, password: String, region: CloudRegion) =
            CloudAccount(email, userId, "token-1", region)

        override suspend fun mqttCredentials(account: CloudAccount) = MqttCredentials("mqtt.test", 8883, "u", "p")

        override val mqttConnector: MqttConnector = { _, _, _, _, _ -> mqtt }
    }

    @Test
    fun bluetoothFlowWithSimulator() = runBlocking {
        val backend = FakeBackend(userId)
        val c = StationController(backend, MemoryStore())
        c.setManualUserId(userId)
        c.startScan()
        val device = withTimeout(5_000) { c.ui.first { it.devices.isNotEmpty() } }.devices.single()
        c.connectBluetooth(device)
        withTimeout(10_000) { c.ui.first { it.connection is Connection.Online && it.station.batteryPercent != null } }
        assertEquals(88, c.ui.value.station.batteryPercent)
        assertEquals(false, c.ui.value.portOn(Port.AC))

        c.setPort(Port.AC, true)
        assertEquals(true, c.ui.value.portOn(Port.AC), "switch shows the requested state at once")
        withTimeout(5_000) { c.ui.first { it.pending.isEmpty() && it.station.acOutOn == true } }
        assertTrue(backend.sim.acOn)
        assertTrue(backend.sim.dc12vOn, "DC 12 V follows the AC master switch on DELTA 3 Classic")
        assertTrue(backend.sim.usbOn, "USB follows the AC master switch on DELTA 3 Classic")

        backend.sim.disconnect()
        val lost = withTimeout(5_000) { c.ui.first { it.connection is Connection.Lost } }
        assertEquals(88, lost.station.batteryPercent, "last data is kept after the link drops")
        c.shutdown()
    }

    @Test
    fun bluetoothWrongUserShowsReason() = runBlocking {
        val c = StationController(FakeBackend("other"), MemoryStore())
        c.setManualUserId(userId)
        c.connectBluetooth(FoundDevice("EF-P3", serial, 7, -50, Unit))
        val failed = withTimeout(10_000) { c.ui.first { it.connection is Connection.Failed } }.connection as Connection.Failed
        assertTrue(failed.reason.contains("User ID"), failed.reason)
        c.shutdown()
    }

    @Test
    fun cloudFlowWithFakeBroker() = runBlocking {
        val backend = FakeBackend(userId)
        val store = MemoryStore()
        val c = StationController(backend, store)
        c.login("me@example.com", "secret", CloudRegion.EUROPE)
        withTimeout(5_000) { c.ui.first { it.account?.canUseCloud == true } }
        assertTrue("secret" !in store.map.values, "password must never be stored")

        c.setMode(Mode.CLOUD)
        c.setCloudSerial(serial.lowercase())
        c.connectCloud()
        withTimeout(5_000) { c.ui.first { it.connection is Connection.Online && it.station.batteryPercent == 64 } }
        assertTrue(backend.mqtt.published.any { it == "/app/$userId/$serial/thing/property/get" })

        c.setPort(Port.AC, true)
        withTimeout(5_000) { c.ui.first { it.pending.isEmpty() && it.station.acOutOn == true } }
        assertTrue(backend.mqtt.published.any { it == "/app/$userId/$serial/thing/property/set" })

        c.disconnect().join()
        assertEquals(Connection.None, c.ui.value.connection)
        c.shutdown()
    }
}
