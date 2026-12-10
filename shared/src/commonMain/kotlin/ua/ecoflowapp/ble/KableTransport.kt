package ua.ecoflowapp.ble

import com.juul.kable.Advertisement
import com.juul.kable.Characteristic
import com.juul.kable.Peripheral
import com.juul.kable.Scanner
import com.juul.kable.State
import com.juul.kable.WriteType
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlin.uuid.Uuid

/** Station found during a scan. */
class FoundStation(
    val advertisement: Advertisement,
    val name: String,
    val serial: String,
    val encryptType: Int,
    val rssi: Int,
)

/** Scans for EcoFlow stations (BLE name "EF-..." and EcoFlow manufacturer data). */
object StationScanner {
    fun scan(): Flow<FoundStation> = Scanner().advertisements.mapNotNull { adv ->
        val man = adv.manufacturerData(ECOFLOW_MANUFACTURER_ID) ?: return@mapNotNull null
        val record = parseEcoFlowManufacturerData(man) ?: return@mapNotNull null
        val name = adv.name ?: adv.peripheralName ?: "EF-${record.serial.takeLast(4)}"
        FoundStation(adv, name, record.serial, record.encryptType, adv.rssi)
    }
}

/**
 * GATT link over Kable. EcoFlow stations expose either the legacy "RFCOMM" style
 * characteristics (0x0002 write / 0x0003 notify) or Nordic UART; the service UUID varies,
 * so the characteristics are looked up in the discovered profile.
 */
class KableLink private constructor(
    private val peripheral: Peripheral,
    private val writeCharacteristic: Characteristic,
    private val channel: Channel<ByteArray>,
) : BleLink {
    override val incoming: ReceiveChannel<ByteArray> get() = channel

    override suspend fun write(data: ByteArray, withResponse: Boolean) {
        peripheral.write(
            writeCharacteristic,
            data,
            if (withResponse) WriteType.WithResponse else WriteType.WithoutResponse,
        )
    }

    suspend fun disconnect() {
        channel.close()
        try {
            peripheral.disconnect()
        } finally {
            peripheral.close()
        }
    }

    companion object {
        private val CHARACTERISTIC_PAIRS = listOf(
            // write to notify
            Uuid.parse("00000002-0000-1000-8000-00805f9b34fb") to Uuid.parse("00000003-0000-1000-8000-00805f9b34fb"),
            Uuid.parse("6e400002-b5a3-f393-e0a9-e50e24dcca9e") to Uuid.parse("6e400003-b5a3-f393-e0a9-e50e24dcca9e"),
        )

        /** Connects, finds the characteristics and subscribes to notifications. */
        suspend fun open(advertisement: Advertisement, log: (String) -> Unit): KableLink {
            val peripheral = Peripheral(advertisement) {
                observationExceptionHandler { cause -> log("Помилка підписки: ${cause.message}") }
            }
            try {
                log("Підключення до ${advertisement.name ?: "станції"}…")
                val connectionScope: CoroutineScope = withTimeout(30_000) { peripheral.connect() }

                val characteristics: List<Characteristic> =
                    peripheral.services.value.orEmpty().flatMap { it.characteristics }
                val pair: Pair<Characteristic, Characteristic> = CHARACTERISTIC_PAIRS.firstNotNullOfOrNull { (w, n) ->
                    val wc = characteristics.firstOrNull { it.characteristicUuid == w }
                    val nc = characteristics.firstOrNull { it.characteristicUuid == n }
                    if (wc != null && nc != null) wc to nc else null
                } ?: run {
                    val found = characteristics.joinToString { it.characteristicUuid.toString() }
                    throw BleProtocolException("Станція не має відомих характеристик EcoFlow. Знайдено: $found")
                }
                val write = pair.first
                val notify = pair.second

                val channel = Channel<ByteArray>(Channel.UNLIMITED)
                val subscribed = CompletableDeferred<Unit>()
                connectionScope.launch {
                    try {
                        peripheral.observe(notify, onSubscription = { subscribed.complete(Unit) })
                            .collect { channel.send(it) }
                    } finally {
                        channel.close()
                    }
                }
                connectionScope.launch {
                    peripheral.state.first { it is State.Disconnected }
                    channel.close()
                }
                withTimeout(15_000) { subscribed.await() }
                log("Bluetooth-з'єднання встановлено")
                return KableLink(peripheral, write, channel)
            } catch (e: Throwable) {
                try {
                    peripheral.disconnect()
                } catch (_: Throwable) {
                }
                peripheral.close()
                throw e
            }
        }
    }
}
