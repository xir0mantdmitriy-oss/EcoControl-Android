package ua.ecoflowapp.protocol

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Snapshot of Delta 3 / Delta 3 Classic state.
 * Field numbers come from `pd335_sys.proto` (DisplayPropertyUpload); the station only
 * sends the fields that changed, so every value is nullable and [merge] keeps old values.
 */
data class StationState(
    val errorCode: Int? = null,
    val inputPowerW: Float? = null,
    val outputPowerW: Float? = null,
    val usbA1W: Float? = null,
    val usbA2W: Float? = null,
    val usbC1W: Float? = null,
    val usbC2W: Float? = null,
    val usbFlow: Int? = null,
    val fanLevel: Int? = null,
    val dc12vFlow: Int? = null,
    val dc12vW: Float? = null,
    val acInW: Float? = null,
    val batteryPowerW: Float? = null,
    val acChargerPlugged: Boolean? = null,
    val acChargeLimitW: Int? = null,
    val bmsSoc: Float? = null,
    val cellTempC: Int? = null,
    val soc: Float? = null,
    val dischargeMinutes: Int? = null,
    val chargeMinutes: Int? = null,
    val maxChargeSoc: Int? = null,
    val minDischargeSoc: Int? = null,
    val solarW: Float? = null,
    val dcInType: Int? = null,
    val acOutFlow: Int? = null,
    val acOutW: Float? = null,
    val backupReserveSoc: Int? = null,
    val wifiRssi: Float? = null,
) {
    val acOutOn: Boolean? get() = acOutFlow?.let(::flowIsOn)
    val dc12vOn: Boolean? get() = dc12vFlow?.let(::flowIsOn)
    val usbOn: Boolean? get() = usbFlow?.let(::flowIsOn)

    /** Battery level: CMS (overall) value is preferred, BMS (main pack) as fallback. */
    val batteryPercent: Int? get() = (soc ?: bmsSoc)?.roundToInt()

    /** Positive = charging, negative = discharging. */
    val isCharging: Boolean get() = (batteryPowerW ?: 0f) > 0.5f

    fun merge(other: StationState): StationState = StationState(
        errorCode = other.errorCode ?: errorCode,
        inputPowerW = other.inputPowerW ?: inputPowerW,
        outputPowerW = other.outputPowerW ?: outputPowerW,
        usbA1W = other.usbA1W ?: usbA1W,
        usbA2W = other.usbA2W ?: usbA2W,
        usbC1W = other.usbC1W ?: usbC1W,
        usbC2W = other.usbC2W ?: usbC2W,
        usbFlow = other.usbFlow ?: usbFlow,
        fanLevel = other.fanLevel ?: fanLevel,
        dc12vFlow = other.dc12vFlow ?: dc12vFlow,
        dc12vW = other.dc12vW ?: dc12vW,
        acInW = other.acInW ?: acInW,
        batteryPowerW = other.batteryPowerW ?: batteryPowerW,
        acChargerPlugged = other.acChargerPlugged ?: acChargerPlugged,
        acChargeLimitW = other.acChargeLimitW ?: acChargeLimitW,
        bmsSoc = other.bmsSoc ?: bmsSoc,
        cellTempC = other.cellTempC ?: cellTempC,
        soc = other.soc ?: soc,
        dischargeMinutes = other.dischargeMinutes ?: dischargeMinutes,
        chargeMinutes = other.chargeMinutes ?: chargeMinutes,
        maxChargeSoc = other.maxChargeSoc ?: maxChargeSoc,
        minDischargeSoc = other.minDischargeSoc ?: minDischargeSoc,
        solarW = other.solarW ?: solarW,
        dcInType = other.dcInType ?: dcInType,
        acOutFlow = other.acOutFlow ?: acOutFlow,
        acOutW = other.acOutW ?: acOutW,
        backupReserveSoc = other.backupReserveSoc ?: backupReserveSoc,
        wifiRssi = other.wifiRssi ?: wifiRssi,
    )

    val isEmpty: Boolean get() = this == StationState()

    companion object {
        fun flowIsOn(flow: Int): Boolean = (flow and 0b11) == 2 || (flow and 0b11) == 3

        /** Output powers are reported as negative numbers. */
        fun outPower(value: Float): Float = if (value == 0f) 0f else abs(value)
    }
}

/** Parser for DisplayPropertyUpload (pd335_sys.proto). Unknown fields are ignored. */
object Delta3Decoder {
    fun decodeDisplayUpload(payload: ByteArray): StationState {
        var s = StationState()
        for (f in Protobuf.decode(payload)) {
            s = when (f.number) {
                1 -> s.copy(errorCode = f.asInt)
                3 -> s.copy(inputPowerW = f.asFloat)
                4 -> s.copy(outputPowerW = StationState.outPower(f.asFloat))
                9 -> s.copy(usbA1W = StationState.outPower(f.asFloat))
                10 -> s.copy(usbA2W = StationState.outPower(f.asFloat))
                11 -> s.copy(usbC1W = StationState.outPower(f.asFloat))
                12 -> s.copy(usbC2W = StationState.outPower(f.asFloat))
                13 -> s.copy(usbFlow = f.asInt)
                30 -> s.copy(fanLevel = f.asInt)
                33 -> s.copy(dc12vFlow = f.asInt)
                37 -> s.copy(dc12vW = StationState.outPower(f.asFloat))
                54 -> s.copy(acInW = f.asFloat)
                158 -> s.copy(batteryPowerW = f.asFloat)
                202 -> s.copy(acChargerPlugged = f.asBool)
                209 -> s.copy(acChargeLimitW = f.asInt)
                242 -> s.copy(bmsSoc = f.asFloat)
                259 -> s.copy(cellTempC = f.asInt)
                262 -> s.copy(soc = f.asFloat)
                268 -> s.copy(dischargeMinutes = f.asInt)
                269 -> s.copy(chargeMinutes = f.asInt)
                270 -> s.copy(maxChargeSoc = f.asInt)
                271 -> s.copy(minDischargeSoc = f.asInt)
                361 -> s.copy(solarW = f.asFloat)
                363 -> s.copy(dcInType = f.asInt)
                367 -> s.copy(acOutFlow = f.asInt)
                368 -> s.copy(acOutW = StationState.outPower(f.asFloat))
                461 -> s.copy(backupReserveSoc = f.asInt)
                602 -> s.copy(wifiRssi = f.asFloat)
                else -> s
            }
        }
        return s
    }
}

/** ConfigWrite messages (pd335_sys.proto). */
object Delta3Commands {
    const val FIELD_AC_OUT_OPEN = 76
    const val FIELD_DC_12V_OPEN = 18
    const val FIELD_USB_OPEN = 19
    const val FIELD_MAX_CHG_SOC = 33
    const val FIELD_MIN_DSG_SOC = 34
    const val FIELD_AC_CHARGE_POWER = 54

    fun acOutput(on: Boolean): ByteArray = ProtoWriter().bool(FIELD_AC_OUT_OPEN, on).toByteArray()
    fun dc12vOutput(on: Boolean): ByteArray = ProtoWriter().bool(FIELD_DC_12V_OPEN, on).toByteArray()
    fun usbOutput(on: Boolean): ByteArray = ProtoWriter().bool(FIELD_USB_OPEN, on).toByteArray()
    fun maxChargeSoc(percent: Int): ByteArray = ProtoWriter().int(FIELD_MAX_CHG_SOC, percent).toByteArray()
    fun minDischargeSoc(percent: Int): ByteArray = ProtoWriter().int(FIELD_MIN_DSG_SOC, percent).toByteArray()
    fun acChargePower(watts: Int): ByteArray = ProtoWriter().int(FIELD_AC_CHARGE_POWER, watts).toByteArray()

    /** BLE command packet carrying a ConfigWrite. */
    fun blePacket(configWrite: ByteArray): Packet = Packet(
        src = 0x20, dst = 0x02, cmdSet = 0xFE, cmdId = 0x11,
        payload = configWrite, dsrc = 1, ddst = 1, version = 0x13,
    )
}

/** Device models known to speak this protocol. */
enum class StationModel(val title: String, val snPrefixes: List<String>, val hasUsbSwitch: Boolean) {
    DELTA3_CLASSIC("Delta 3 Classic", listOf("P321", "P322"), hasUsbSwitch = false),
    DELTA3("Delta 3", listOf("P231"), hasUsbSwitch = true),
    UNKNOWN("EcoFlow", emptyList(), hasUsbSwitch = false);

    companion object {
        fun fromSerial(sn: String?): StationModel {
            if (sn == null) return UNKNOWN
            return entries.firstOrNull { m -> m.snPrefixes.any { sn.startsWith(it) } } ?: UNKNOWN
        }
    }
}
