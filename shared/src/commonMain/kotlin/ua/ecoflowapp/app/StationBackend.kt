package ua.ecoflowapp.app

import kotlinx.coroutines.flow.Flow
import ua.ecoflowapp.ble.BleLink
import ua.ecoflowapp.cloud.CloudAccount
import ua.ecoflowapp.cloud.CloudRegion
import ua.ecoflowapp.cloud.MqttConnector
import ua.ecoflowapp.cloud.MqttCredentials

/** A station seen during a Bluetooth scan. [handle] is the platform object needed to connect. */
class FoundDevice(
    val name: String,
    val serial: String,
    val encryptType: Int,
    val rssi: Int,
    val handle: Any,
)

interface ClosableBleLink : BleLink {
    suspend fun close()
}

/**
 * Everything that touches hardware or network. The real implementation is [RealBackend];
 * tests substitute a simulator.
 */
interface StationBackend {
    fun scan(): Flow<FoundDevice>

    suspend fun openBle(device: FoundDevice, log: (String) -> Unit): ClosableBleLink

    suspend fun login(email: String, password: String, region: CloudRegion): CloudAccount

    suspend fun mqttCredentials(account: CloudAccount): MqttCredentials

    val mqttConnector: MqttConnector
}
