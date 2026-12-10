package ua.ecoflowapp.app

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.ClosedReceiveChannelException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import ua.ecoflowapp.ble.BleAuthException
import ua.ecoflowapp.ble.BleProtocolException
import ua.ecoflowapp.ble.BleSession
import ua.ecoflowapp.cloud.CloudAccount
import ua.ecoflowapp.cloud.CloudException
import ua.ecoflowapp.cloud.CloudRegion
import ua.ecoflowapp.cloud.CloudSession
import ua.ecoflowapp.platform.KeyValueStore
import ua.ecoflowapp.platform.currentTimeMillis
import ua.ecoflowapp.platform.timezoneOffsetSeconds
import ua.ecoflowapp.protocol.Delta3Commands
import ua.ecoflowapp.protocol.StationModel
import ua.ecoflowapp.protocol.StationState

enum class Mode(val title: String) { BLUETOOTH("Bluetooth"), CLOUD("Хмара") }

enum class Port(val title: String) { AC("AC-розетки"), DC12V("12 В"), USB("USB") }

sealed interface Connection {
    data object None : Connection
    data class Connecting(val mode: Mode, val serial: String) : Connection
    data class Online(val mode: Mode, val serial: String) : Connection
    /** Could not connect; the selection screen shows [reason]. */
    data class Failed(val mode: Mode, val serial: String, val reason: String) : Connection
    /** Was online, link dropped; the dashboard keeps the last data. */
    data class Lost(val mode: Mode, val serial: String, val reason: String) : Connection
}

/** [email]/[token] are null when the User ID was typed in manually (Bluetooth only). */
data class AccountInfo(
    val userId: String,
    val email: String?,
    val token: String?,
    val region: CloudRegion,
) {
    val canUseCloud: Boolean get() = token != null
}

data class UiState(
    val account: AccountInfo? = null,
    val loginInProgress: Boolean = false,
    val mode: Mode = Mode.BLUETOOTH,
    val scanning: Boolean = false,
    val devices: List<FoundDevice> = emptyList(),
    val cloudSerial: String = "",
    val connection: Connection = Connection.None,
    val station: StationState = StationState(),
    val pending: Map<Port, Boolean> = emptyMap(),
    val message: String? = null,
    val log: List<String> = emptyList(),
) {
    val serial: String?
        get() = when (val c = connection) {
            is Connection.Connecting -> c.serial
            is Connection.Online -> c.serial
            is Connection.Lost -> c.serial
            else -> null
        }

    val model: StationModel get() = StationModel.fromSerial(serial)

    val showDashboard: Boolean
        get() = connection is Connection.Online || connection is Connection.Lost

    /** Switch position: the requested value while a command is in flight, otherwise reported. */
    fun portOn(port: Port): Boolean? = pending[port] ?: reported(station, port)

    companion object {
        fun reported(s: StationState, port: Port): Boolean? = when (port) {
            Port.AC -> s.acOutOn
            Port.DC12V -> s.dc12vOn
            Port.USB -> s.usbOn
        }
    }
}

/**
 * App logic shared by Android and desktop: account, scanning, one active connection
 * (Bluetooth or cloud), port commands with confirmation.
 */
class StationController(
    private val backend: StationBackend,
    private val store: KeyValueStore,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val commandTimeoutMs: Long = 10_000,
) {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val _ui = MutableStateFlow(loadInitialState())
    val ui: StateFlow<UiState> = _ui.asStateFlow()

    private class Active(
        val id: Long,
        val send: suspend (ByteArray) -> Unit,
        val close: suspend () -> Unit,
        val scope: CoroutineScope,
    )

    private val connectMutex = Mutex()
    private var active: Active? = null
    private var nextId = 1L
    private var scanJob: Job? = null
    private var lastDevice: FoundDevice? = null

    // ---- account -----------------------------------------------------------------------

    fun login(email: String, password: String, region: CloudRegion) {
        if (email.isBlank() || password.isEmpty()) {
            showMessage("Вкажіть e-mail і пароль від застосунку EcoFlow")
            return
        }
        scope.launch {
            _ui.update { it.copy(loginInProgress = true, message = null) }
            try {
                val acc = backend.login(email, password, region)
                saveAccount(AccountInfo(acc.userId, acc.email, acc.token, acc.region))
                log("Вхід виконано, User ID ${acc.userId}")
                _ui.update { it.copy(message = "Вхід виконано") }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                showMessage("Не вдалося увійти: ${describe(e)}")
            } finally {
                _ui.update { it.copy(loginInProgress = false) }
            }
        }
    }

    fun setManualUserId(userId: String) {
        val id = userId.trim()
        if (id.isEmpty() || !id.all { it.isDigit() }) {
            showMessage("User ID складається лише з цифр")
            return
        }
        saveAccount(AccountInfo(id, null, null, _ui.value.account?.region ?: CloudRegion.EUROPE))
    }

    fun logout() {
        scope.launch {
            if (_ui.value.connection.let { it is Connection.Online || it is Connection.Lost }) disconnect().join()
            for (key in listOf(KEY_USER_ID, KEY_EMAIL, KEY_TOKEN)) store.put(key, null)
            _ui.update { it.copy(account = null) }
        }
    }

    private fun saveAccount(info: AccountInfo) {
        store.put(KEY_USER_ID, info.userId)
        store.put(KEY_EMAIL, info.email)
        store.put(KEY_TOKEN, info.token)
        store.put(KEY_REGION, info.region.name)
        _ui.update { it.copy(account = info) }
    }

    // ---- selection ---------------------------------------------------------------------

    fun setMode(mode: Mode) {
        store.put(KEY_MODE, mode.name)
        if (mode == Mode.CLOUD) stopScan()
        _ui.update { it.copy(mode = mode) }
    }

    fun setCloudSerial(serial: String) {
        _ui.update { it.copy(cloudSerial = serial.trim().uppercase()) }
    }

    fun dismissMessage() {
        _ui.update { it.copy(message = null) }
    }

    fun startScan(durationMs: Long = 20_000) {
        if (scanJob?.isActive == true) return
        _ui.update { it.copy(scanning = true, devices = emptyList(), message = null) }
        scanJob = scope.launch {
            try {
                withTimeoutOrNull(durationMs) {
                    backend.scan().collect { d ->
                        _ui.update { s ->
                            s.copy(devices = (s.devices.filter { it.serial != d.serial } + d).sortedByDescending { it.rssi })
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                showMessage("Пошук не вдався: ${describe(e)}")
            } finally {
                _ui.update { it.copy(scanning = false) }
            }
        }
    }

    fun stopScan() {
        scanJob?.cancel()
        scanJob = null
    }

    // ---- connections -------------------------------------------------------------------

    fun connectBluetooth(device: FoundDevice) {
        lastDevice = device
        val userId = _ui.value.account?.userId
        if (userId == null) {
            showMessage("Спершу увійдіть в акаунт EcoFlow або вкажіть User ID")
            return
        }
        stopScan()
        launchConnect(Mode.BLUETOOTH, device.serial) { id, linkScope ->
            val link = backend.openBle(device, ::log)
            try {
                val session = BleSession(link, device.serial, userId, device.encryptType, ::log)
                session.connect(linkScope)
                linkScope.launch { session.state.collect { st -> onStation(id, st) } }
                linkScope.launch {
                    session.closed.await()
                    onLost(id, "Зв'язок Bluetooth розірвано")
                }
                Active(id, session::sendConfig, { session.close(); link.close() }, linkScope)
            } catch (e: Throwable) {
                runCatching { link.close() }
                throw e
            }
        }
    }

    fun connectCloud() {
        val serial = _ui.value.cloudSerial.trim().uppercase()
        val account = _ui.value.account
        if (serial.length < 8) {
            showMessage("Вкажіть серійний номер станції (наклейка на корпусі або застосунок EcoFlow)")
            return
        }
        if (account?.token == null || account.email == null) {
            showMessage("Для хмари потрібен вхід через e-mail і пароль")
            return
        }
        store.put(KEY_CLOUD_SERIAL, serial)
        val cloudAccount = CloudAccount(account.email, account.userId, account.token, account.region)
        launchConnect(Mode.CLOUD, serial) { id, linkScope ->
            val credentials = try {
                backend.mqttCredentials(cloudAccount)
            } catch (e: CloudException) {
                throw CloudException("${e.message}. Можливо, сесія застаріла: увійдіть знову")
            }
            val session = CloudSession(cloudAccount, credentials, serial, backend.mqttConnector, ::log)
            try {
                session.connect(linkScope)
            } catch (e: Throwable) {
                runCatching { session.close() }
                throw e
            }
            linkScope.launch { session.state.collect { st -> onStation(id, st) } }
            linkScope.launch {
                session.online.drop(1).collect { online ->
                    if (active?.id != id) return@collect
                    if (online) {
                        _ui.update { it.copy(connection = Connection.Online(Mode.CLOUD, serial)) }
                    } else {
                        _ui.update { it.copy(connection = Connection.Lost(Mode.CLOUD, serial, "Немає з'єднання з хмарою, перепідключення…")) }
                    }
                }
            }
            linkScope.launch {
                delay(20_000)
                if (active?.id == id && _ui.value.station.isEmpty) {
                    showMessage("Станція не надсилає даних. Перевірте, що вона підключена до Wi-Fi і серійний номер правильний")
                }
            }
            Active(id, session::sendConfig, { session.close() }, linkScope)
        }
    }

    /** Reconnect after a failure or a lost link, using the same mode and station. */
    fun retry() {
        val s = _ui.value
        val mode = when (val c = s.connection) {
            is Connection.Failed -> c.mode
            is Connection.Lost -> c.mode
            else -> return
        }
        if (mode == Mode.CLOUD) {
            connectCloud()
        } else {
            val device = lastDevice
            if (device != null) connectBluetooth(device) else startScan()
        }
    }

    fun disconnect(): Job = scope.launch {
        connectMutex.withLock { closeActive() }
        _ui.update { it.copy(connection = Connection.None, station = StationState(), pending = emptyMap()) }
    }

    suspend fun shutdown() {
        stopScan()
        connectMutex.withLock { closeActive() }
        scope.cancel()
    }

    private fun launchConnect(mode: Mode, serial: String, open: suspend (Long, CoroutineScope) -> Active) {
        scope.launch {
            connectMutex.withLock {
                closeActive()
                val id = nextId++
                _ui.update {
                    it.copy(connection = Connection.Connecting(mode, serial), station = StationState(), pending = emptyMap(), message = null)
                }
                val linkScope = CoroutineScope(SupervisorJob() + dispatcher)
                try {
                    val opened = open(id, linkScope)
                    active = opened
                    _ui.update { it.copy(connection = Connection.Online(mode, serial)) }
                    log("Підключено до $serial (${mode.title})")
                } catch (e: CancellationException) {
                    linkScope.cancel()
                    throw e
                } catch (e: Throwable) {
                    linkScope.cancel()
                    log("Помилка підключення: ${describe(e)}")
                    _ui.update { it.copy(connection = Connection.Failed(mode, serial, describe(e))) }
                }
            }
        }
    }

    private suspend fun closeActive() {
        val a = active ?: return
        active = null
        try {
            withTimeoutOrNull(5_000) { a.close() }
        } catch (e: Throwable) {
            log("Помилка під час відключення: ${describe(e)}")
        }
        a.scope.cancel()
    }

    private fun onStation(id: Long, state: StationState) {
        if (active != null && active?.id != id) return
        _ui.update { it.copy(station = state) }
    }

    private fun onLost(id: Long, reason: String) {
        scope.launch {
            connectMutex.withLock {
                val a = active
                if (a == null || a.id != id) return@withLock
                closeActive()
                log(reason)
                _ui.update { s ->
                    val serial = s.serial ?: ""
                    val mode = (s.connection as? Connection.Online)?.mode ?: Mode.BLUETOOTH
                    s.copy(connection = Connection.Lost(mode, serial, reason), pending = emptyMap())
                }
            }
        }
    }

    // ---- commands ----------------------------------------------------------------------

    fun setPort(port: Port, on: Boolean) {
        // DELTA 3 Classic links AC, 12 V DC and USB outputs to the AC master switch.
        // Never send independent DC/USB commands for this model.
        if (_ui.value.model == StationModel.DELTA3_CLASSIC && port != Port.AC) {
            showMessage("На DELTA 3 Classic виходи DC та USB керуються спільно перемикачем AC")
            return
        }
        val a = active
        if (a == null || _ui.value.connection !is Connection.Online) {
            showMessage("Немає з'єднання зі станцією")
            return
        }
        val payload = when (port) {
            Port.AC -> Delta3Commands.acOutput(on)
            Port.DC12V -> Delta3Commands.dc12vOutput(on)
            Port.USB -> Delta3Commands.usbOutput(on)
        }
        _ui.update { it.copy(pending = it.pending + (port to on)) }
        scope.launch {
            try {
                a.send(payload)
                log("${port.title}: ${if (on) "увімкнути" else "вимкнути"}")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                clearPending(port, on)
                showMessage("Команду не надіслано: ${describe(e)}")
                return@launch
            }
            val confirmed = withTimeoutOrNull(commandTimeoutMs) {
                _ui.first { UiState.reported(it.station, port) == on }
            } != null
            clearPending(port, on)
            if (!confirmed && active?.id == a.id) {
                showMessage("Станція не підтвердила зміну: ${port.title}")
            }
        }
    }

    private fun clearPending(port: Port, value: Boolean) {
        _ui.update { s -> if (s.pending[port] == value) s.copy(pending = s.pending - port) else s }
    }

    // ---- helpers -----------------------------------------------------------------------

    private fun showMessage(text: String) {
        log(text)
        _ui.update { it.copy(message = text) }
    }

    fun log(line: String) {
        val stamped = "${clock()} $line"
        _ui.update { s -> s.copy(log = (s.log + stamped).takeLast(200)) }
    }

    private fun clock(): String {
        val sec = ((currentTimeMillis() / 1000 + timezoneOffsetSeconds()) % 86_400 + 86_400) % 86_400
        fun two(v: Long) = v.toString().padStart(2, '0')
        return "${two(sec / 3600)}:${two(sec / 60 % 60)}:${two(sec % 60)}"
    }

    private fun loadInitialState(): UiState {
        val region = store.get(KEY_REGION)?.let { r -> CloudRegion.entries.firstOrNull { it.name == r } } ?: CloudRegion.EUROPE
        val account = store.get(KEY_USER_ID)?.let { AccountInfo(it, store.get(KEY_EMAIL), store.get(KEY_TOKEN), region) }
        val mode = store.get(KEY_MODE)?.let { m -> Mode.entries.firstOrNull { it.name == m } } ?: Mode.BLUETOOTH
        return UiState(account = account, mode = mode, cloudSerial = store.get(KEY_CLOUD_SERIAL) ?: "")
    }

    companion object {
        private const val KEY_USER_ID = "userId"
        private const val KEY_EMAIL = "email"
        private const val KEY_TOKEN = "token"
        private const val KEY_REGION = "region"
        private const val KEY_MODE = "mode"
        private const val KEY_CLOUD_SERIAL = "cloudSerial"

        fun describe(e: Throwable): String = when {
            e is BleAuthException -> e.error.message
            e is CloudException || e is BleProtocolException -> e.message ?: "помилка"
            e is TimeoutCancellationException -> "станція не відповіла вчасно"
            e is ClosedReceiveChannelException -> "з'єднання розірвано"
            e::class.simpleName == "UnmetRequirementException" -> "Bluetooth вимкнено або немає дозволів"
            e::class.simpleName == "NotConnectedException" -> "станція відключилася"
            e::class.simpleName?.contains("MqttSecurityException") == true -> "хмара відхилила облікові дані MQTT, увійдіть знову"
            else -> e.message ?: e::class.simpleName ?: "невідома помилка"
        }
    }
}
