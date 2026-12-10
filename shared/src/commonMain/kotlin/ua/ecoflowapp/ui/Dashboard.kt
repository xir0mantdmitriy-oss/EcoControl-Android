package ua.ecoflowapp.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ua.ecoflowapp.app.Connection
import ua.ecoflowapp.app.Port
import ua.ecoflowapp.app.StationController
import ua.ecoflowapp.app.UiState
import ua.ecoflowapp.protocol.StationModel
import ua.ecoflowapp.protocol.StationState

@Composable
internal fun Dashboard(state: UiState, controller: StationController) {
    val s = state.station
    StatusCard(state, controller)

    if (s.isEmpty) {
        SectionCard {
            Text("Очікування даних від станції…")
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    } else {
        StationContent(state, controller)
    }
}

@Composable
private fun StationContent(state: UiState, controller: StationController) {
    val s = state.station
    BatteryCard(s)

    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        PowerCard(
            title = "Вхід",
            total = s.inputPowerW,
            lines = listOf(
                "Мережа AC" to s.acInW,
                dcInputTitle(s.dcInType) to s.solarW,
            ),
            modifier = Modifier.weight(1f),
        )
        PowerCard(
            title = "Вихід",
            total = s.outputPowerW,
            lines = listOf(
                "AC" to s.acOutW,
                "12 В" to s.dc12vW,
                "USB-A" to sum(s.usbA1W, s.usbA2W),
                "USB-C" to sum(s.usbC1W, s.usbC2W),
            ),
            modifier = Modifier.weight(1f),
        )
    }

    PortsCard(state, controller)
    DetailsCard(s)
}

@Composable
private fun StatusCard(state: UiState, controller: StationController) {
    val c = state.connection
    val (statusText, statusColor) = when (c) {
        is Connection.Online -> "Підключено · ${c.mode.title}" to Green
        is Connection.Lost -> c.reason to Amber
        else -> "" to Color.Gray
    }
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                val model = state.model
                Text(
                    if (model != StationModel.UNKNOWN) model.title else "Станція EcoFlow",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    state.serial ?: "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Canvas(Modifier.size(8.dp)) { drawCircle(statusColor) }
                    Spacer(Modifier.width(6.dp))
                    Text(statusText, style = MaterialTheme.typography.bodySmall)
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                if (c is Connection.Lost) {
                    OutlinedButton(onClick = controller::retry) { Text("Перепідключити") }
                }
                OutlinedButton(onClick = { controller.disconnect() }) { Text("Відключитися") }
            }
        }
    }
}

@Composable
private fun BatteryCard(s: StationState) {
    val percent = s.batteryPercent ?: 0
    val ringColor = when {
        percent <= 15 -> Red
        percent <= 35 -> Amber
        else -> Green
    }
    val track = MaterialTheme.colorScheme.surfaceVariant
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(132.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(132.dp)) {
                    val stroke = Stroke(width = 14.dp.toPx(), cap = StrokeCap.Round)
                    drawArc(track, startAngle = 135f, sweepAngle = 270f, useCenter = false, style = stroke)
                    drawArc(ringColor, startAngle = 135f, sweepAngle = 270f * percent / 100f, useCenter = false, style = stroke)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("$percent%", fontSize = 32.sp, fontWeight = FontWeight.Bold)
                    Text("заряд", style = MaterialTheme.typography.bodySmall)
                }
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                val battery = s.batteryPowerW ?: 0f
                val (title, minutes) = when {
                    battery > 0.5f -> "Заряджається · ${watts(battery)}" to s.chargeMinutes
                    battery < -0.5f -> "Розряджається · ${watts(battery)}" to s.dischargeMinutes
                    else -> "Очікування" to null
                }
                Text(title, style = MaterialTheme.typography.titleMedium)
                duration(minutes)?.let {
                    Text(
                        if (battery > 0) "До повного: $it" else "Залишилось: $it",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (s.acChargerPlugged == true) {
                    Text("Мережевий кабель під'єднано", style = MaterialTheme.typography.bodySmall, color = Green)
                }
            }
        }
    }
}

@Composable
private fun PowerCard(title: String, total: Float?, lines: List<Pair<String, Float?>>, modifier: Modifier) {
    Card(modifier, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(16.dp)) {
            Text(title, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(watts(total), fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            for ((label, value) in lines) {
                if (value != null) Row2(label, watts(value))
            }
        }
    }
}

@Composable
private fun PortsCard(state: UiState, controller: StationController) {
    val online = state.connection is Connection.Online
    val ports = buildList {
        add(Triple(Port.AC, "AC-розетки 230 В", state.station.acOutW))
        add(Triple(Port.DC12V, "Автомобільний 12 В", state.station.dc12vW))
        if (state.model.hasUsbSwitch) add(Triple(Port.USB, "USB", sum(state.station.usbA1W, state.station.usbC1W)))
    }
    SectionCard {
        Text("Керування виходами", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        for ((port, label, power) in ports) {
            val checked = state.portOn(port)
            val pending = port in state.pending
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(label, fontWeight = FontWeight.Medium)
                    Text(
                        when {
                            pending -> "Надсилаю команду…"
                            checked == true -> "Увімкнено · ${watts(power)}"
                            checked == false -> "Вимкнено"
                            else -> "Стан невідомий"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (pending) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                }
                Switch(
                    checked = checked == true,
                    onCheckedChange = { controller.setPort(port, it) },
                    enabled = online && !pending && checked != null,
                )
            }
        }
        if (!state.model.hasUsbSwitch) {
            Text(
                "USB-порти Delta 3 Classic завжди увімкнені: окремого перемикача немає.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun DetailsCard(s: StationState) {
    SectionCard {
        Text("Подробиці", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        s.cellTempC?.let { Row2("Температура батареї", "$it °C") }
        s.maxChargeSoc?.let { Row2("Заряджати до", "$it%") }
        s.minDischargeSoc?.let { Row2("Розряджати до", "$it%") }
        s.backupReserveSoc?.let { if (it > 0) Row2("Резерв", "$it%") }
        s.acChargeLimitW?.let { Row2("Швидкість заряду від мережі", "$it Вт") }
        s.fanLevel?.let { Row2("Вентилятор", if (it == 0) "вимкнено" else "рівень $it") }
        s.wifiRssi?.let { Row2("Сигнал Wi-Fi", "${it.toInt()} дБм") }
        Row2("Помилки", if ((s.errorCode ?: 0) == 0) "немає" else "код ${s.errorCode}")
    }
}
