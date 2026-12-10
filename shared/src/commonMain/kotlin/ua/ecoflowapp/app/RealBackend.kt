package ua.ecoflowapp.app

import com.juul.kable.Advertisement
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import ua.ecoflowapp.ble.KableLink
import ua.ecoflowapp.ble.StationScanner
import ua.ecoflowapp.cloud.CloudAccount
import ua.ecoflowapp.cloud.CloudApi
import ua.ecoflowapp.cloud.CloudRegion
import ua.ecoflowapp.cloud.MqttConnector
import ua.ecoflowapp.cloud.MqttCredentials
import ua.ecoflowapp.platform.mqttConnect

/** Production backend: Kable for Bluetooth, EcoFlow HTTP API + Paho MQTT for the cloud. */
object RealBackend : StationBackend {
    override fun scan(): Flow<FoundDevice> = StationScanner.scan().map {
        FoundDevice(it.name, it.serial, it.encryptType, it.rssi, it.advertisement)
    }

    override suspend fun openBle(device: FoundDevice, log: (String) -> Unit): ClosableBleLink {
        val link = KableLink.open(device.handle as Advertisement, log)
        return object : ClosableBleLink {
            override val incoming: ReceiveChannel<ByteArray> get() = link.incoming
            override suspend fun write(data: ByteArray, withResponse: Boolean) = link.write(data, withResponse)
            override suspend fun close() = link.disconnect()
        }
    }

    override suspend fun login(email: String, password: String, region: CloudRegion): CloudAccount =
        CloudApi.login(email, password, region)

    override suspend fun mqttCredentials(account: CloudAccount): MqttCredentials = CloudApi.mqttCredentials(account)

    override val mqttConnector: MqttConnector = { host, port, clientId, user, password ->
        mqttConnect(host, port, clientId, user, password)
    }
}
