package ua.ecoflowapp.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape
import ua.ecoflowapp.app.Connection
import ua.ecoflowapp.app.Port
import ua.ecoflowapp.app.StationController
import ua.ecoflowapp.app.UiState
import ua.ecoflowapp.protocol.StationModel
import ua.ecoflowapp.protocol.StationState

@Composable
internal fun Dashboard(state: UiState, controller: StationController) {
    StatusCard(state, controller)
    if (state.station.isEmpty) {
        SectionCard {
            Text("Очікування даних від станції…")
            Spacer(Modifier.height(10.dp))
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    } else {
        StationContent(state, controller)
    }
}

@Composable
private fun StationContent(state: UiState, controller: StationController) {
    val s = state.station
    BatteryHero(s)
    EnergyFlowCard(s)
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        PowerCard(
            title = "ВХІД",
            total = s.inputPowerW,
            lines = listOf("Мережа AC" to s.acInW, dcInputTitle(s.dcInType) to s.solarW),
            modifier = Modifier.weight(1f),
            accent = Mint,
        )
        PowerCard(
            title = "ВИХІД",
            total = s.outputPowerW,
            lines = listOf(
                "AC" to s.acOutW,
                "12 В" to s.dc12vW,
                "USB-A" to sum(s.usbA1W, s.usbA2W),
                "USB-C" to sum(s.usbC1W, s.usbC2W),
            ),
            modifier = Modifier.weight(1f),
            accent = Orange,
        )
    }
    PortsCard(state, controller)
    DetailsCard(s)
}

@Composable
private fun StatusCard(state: UiState, controller: StationController) {
    val c = state.connection
    val (statusText, statusColor) = when (c) {
        is Connection.Online -> "ПІДКЛЮЧЕНО · ${c.mode.title}" to Mint
        is Connection.Lost -> c.reason to Orange
        else -> "НЕ ПІДКЛЮЧЕНО" to Color.Gray
    }
    val pulse by rememberInfiniteTransition().animateFloat(
        initialValue = 0.55f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1100), repeatMode = RepeatMode.Reverse),
    )
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(42.dp).background(
                    Brush.linearGradient(listOf(Color(0xFF123E32), Color(0xFF1B2927))),
                    CircleShape,
                ),
                contentAlignment = Alignment.Center,
            ) { Text("E", color = Mint, fontWeight = FontWeight.Bold, fontSize = 22.sp) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                val model = state.model
                Text(
                    if (model != StationModel.UNKNOWN) model.title else "EcoFlow DELTA",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(state.serial ?: "Портативна електростанція", style = MaterialTheme.typography.bodySmall, color = Muted)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Canvas(Modifier.size(9.dp)) {
                        drawCircle(statusColor.copy(alpha = pulse), radius = size.minDimension * 0.48f)
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(statusText, style = MaterialTheme.typography.labelSmall, color = statusColor)
                }
            }
            if (c is Connection.Lost) {
                OutlinedButton(onClick = controller::retry) { Text("Повторити") }
            } else if (c is Connection.Online) {
                OutlinedButton(onClick = { controller.disconnect() }) { Text("Вийти") }
            }
        }
    }
}

@Composable
private fun BatteryHero(s: StationState) {
    val percent = (s.batteryPercent ?: 0).coerceIn(0, 100)
    val animatedPercent by animateFloatAsState(
        targetValue = percent.toFloat(),
        animationSpec = tween(durationMillis = 900),
        label = "battery-percent",
    )
    val ringColor = when {
        percent <= 15 -> Red
        percent <= 35 -> Orange
        else -> Mint
    }
    val battery = s.batteryPowerW ?: 0f
    val (title, minutes) = when {
        battery > 0.5f -> "ЗАРЯДЖАННЯ" to s.chargeMinutes
        battery < -0.5f -> "ЖИВЛЕННЯ" to s.dischargeMinutes
        else -> "ОЧІКУВАННЯ" to null
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF171D1C)),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 22.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(150.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(142.dp)) {
                    val stroke = Stroke(width = 13.dp.toPx(), cap = StrokeCap.Round)
                    drawArc(Color(0xFF303B38), 135f, 270f, false, style = stroke)
                    drawArc(
                        Brush.sweepGradient(listOf(Color(0xFF00B879), Color(0xFF5BEBAD), Color(0xFF00B879))),
                        135f, 270f * animatedPercent / 100f, false, style = stroke,
                    )
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("$percent%", fontSize = 34.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    Text("ЗАРЯД", fontSize = 10.sp, letterSpacing = 2.sp, color = Muted)
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, color = Mint, fontSize = 11.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(5.dp))
                Text(
                    when {
                        battery > 0.5f -> "+ ${watts(battery)}"
                        battery < -0.5f -> "− ${watts(battery)}"
                        else -> "Потоки зупинено"
                    },
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                duration(minutes)?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(if (battery > 0) "До 100%: $it" else "Залишилось: $it", color = Muted, style = MaterialTheme.typography.bodySmall)
                }
                if (s.acChargerPlugged == true) {
                    Spacer(Modifier.height(5.dp))
                    Text("Мережу підключено", color = Mint, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
private fun EnergyFlowCard(s: StationState) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text("ПОТІК ЕНЕРГІЇ", color = Muted, fontSize = 11.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                FlowNode("ВХІД", watts(s.inputPowerW), Mint)
                AnimatedEnergyLink(active = (s.inputPowerW ?: 0f) > 0.5f, reverse = false)
                FlowNode("DELTA 3", "${s.batteryPercent ?: 0}%", Mint, true)
                AnimatedEnergyLink(active = (s.outputPowerW ?: 0f) > 0.5f, reverse = false)
                FlowNode("ВИХІД", watts(s.outputPowerW), Orange)
            }
        }
    }
}

@Composable
private fun AnimatedEnergyLink(active: Boolean, reverse: Boolean) {
    val transition = rememberInfiniteTransition()
    val progress by transition.animateFloat(
        initialValue = if (reverse) 1f else 0f,
        targetValue = if (reverse) 0f else 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1250),
            repeatMode = RepeatMode.Restart,
        ),
    )
    Canvas(Modifier.width(24.dp).height(22.dp)) {
        val centerY = size.height / 2f
        val startX = 2.dp.toPx()
        val endX = size.width - 2.dp.toPx()
        drawLine(
            color = if (active) Mint.copy(alpha = 0.55f) else Color(0xFF3B4541),
            start = androidx.compose.ui.geometry.Offset(startX, centerY),
            end = androidx.compose.ui.geometry.Offset(endX, centerY),
            strokeWidth = 2.dp.toPx(),
            cap = StrokeCap.Round,
        )
        if (active) {
            val x = startX + (endX - startX) * progress
            drawCircle(
                color = Mint.copy(alpha = 0.22f),
                radius = 7.dp.toPx(),
                center = androidx.compose.ui.geometry.Offset(x, centerY),
            )
            drawCircle(
                color = Color(0xFF9CFFE0),
                radius = 3.dp.toPx(),
                center = androidx.compose.ui.geometry.Offset(x, centerY),
            )
        }
    }
}

@Composable
private fun FlowNode(label: String, value: String, color: Color, emphasis: Boolean = false) {
    Column(
        Modifier
            .background(if (emphasis) Color(0xFF12382E) else Color(0xFF202725), RoundedCornerShape(14.dp))
            .padding(horizontal = 10.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(label, color = Muted, fontSize = 9.sp, letterSpacing = 1.sp)
        Spacer(Modifier.height(4.dp))
        Text(value, color = color, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun PowerCard(
    title: String,
    total: Float?,
    lines: List<Pair<String, Float?>>,
    modifier: Modifier,
    accent: Color,
) {
    Card(
        modifier,
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(title, color = accent, fontSize = 11.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text(watts(total), fontSize = 25.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Spacer(Modifier.height(10.dp))
            lines.forEach { (label, value) ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(label, Modifier.weight(1f), color = Muted, fontSize = 11.sp)
                    Text(watts(value), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}

@Composable
private fun PortsCard(state: UiState, controller: StationController) {
    val online = state.connection is Connection.Online
    val ports = buildList {
        add(Triple(Port.AC, "AC · РОЗЕТКИ 230 В", state.station.acOutW))
        add(Triple(Port.DC12V, "DC · АВТОМОБІЛЬНИЙ 12 В", state.station.dc12vW))
        if (state.model.hasUsbSwitch) add(Triple(Port.USB, "USB · ПОРТИ", sum(state.station.usbA1W, state.station.usbC1W)))
    }
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("КЕРУВАННЯ ВИХОДАМИ", color = Muted, fontSize = 11.sp, letterSpacing = 1.3.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text("LIVE", color = Mint, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(8.dp))
        ports.forEach { (port, label, power) ->
            val checked = state.portOn(port)
            val pending = port in state.pending
            Row(
                Modifier.fillMaxWidth().padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(label, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    Text(
                        when {
                            pending -> "Надсилаю команду…"
                            checked == true -> "Увімкнено · ${watts(power)}"
                            checked == false -> "Вимкнено"
                            else -> "Стан невідомий"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = Muted,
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
            Text("USB-порти Delta 3 Classic завжди увімкнені: окремого перемикача немає.", style = MaterialTheme.typography.bodySmall, color = Muted)
        }
    }
}

@Composable
private fun DetailsCard(s: StationState) {
    SectionCard {
        Text("ПАРАМЕТРИ СТАНЦІЇ", color = Muted, fontSize = 11.sp, letterSpacing = 1.3.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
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

private val Mint = Color(0xFF20D995)
private val Orange = Color(0xFFFFB547)
private val Muted = Color(0xFF9AA7A2)
