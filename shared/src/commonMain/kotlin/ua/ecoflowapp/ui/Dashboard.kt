package ua.ecoflowapp.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import ua.ecoflowapp.app.Connection
import ua.ecoflowapp.app.Port
import ua.ecoflowapp.app.StationController
import ua.ecoflowapp.app.UiState
import ua.ecoflowapp.protocol.StationState

private val Neon = Color(0xFF19E6A0)
private val NeonSoft = Color(0xFF70FFD0)
private val EcoAmberAccent = Color(0xFFFFB43F)
private val Muted = Color(0xFF9AA7A2)
private val Panel = Color(0xFF151B1A)
private val Panel2 = Color(0xFF1B2221)
private val Line = Color(0xFF28584A)

@Composable
internal fun Dashboard(state: UiState, controller: StationController) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        DeviceHero(state, controller)
        if (state.station.isEmpty) {
            SectionCard {
                Text("Очікування даних від станції…", color = Color.White)
                Spacer(Modifier.height(10.dp))
                CircularProgressIndicator(color = Neon, modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
            }
        } else {
            StationDashboard(state, controller)
        }
    }
}

@Composable
private fun DeviceHero(state: UiState, controller: StationController) {
    val connection = state.connection
    val online = connection is Connection.Online
    val status = when (connection) {
        is Connection.Online -> "ПІДКЛЮЧЕНО · ${connection.mode.title}"
        is Connection.Lost -> "ЗВ'ЯЗОК ВТРАЧЕНО"
        is Connection.Connecting -> "ПІДКЛЮЧЕННЯ…"
        else -> "НЕ ПІДКЛЮЧЕНО"
    }
    val statusColor = if (online) Neon else EcoAmberAccent
    val pulse by rememberInfiniteTransition().animateFloat(
        initialValue = 0.5f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1000), repeatMode = RepeatMode.Reverse),
        label = "connection-pulse",
    )
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = Panel),
    ) {
        Column(
            Modifier
                .background(Brush.linearGradient(listOf(Color(0xFF182B26), Panel, Color(0xFF101514))))
                .padding(18.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Text("⚡", color = Neon, fontSize = 26.sp)
                    Spacer(Modifier.width(8.dp))
                    Text("EcoControl", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                }
                Text("◉", color = if (online) Neon else Muted, fontSize = 20.sp)
                Spacer(Modifier.width(16.dp))
                Text("⚙", color = Color.White, fontSize = 22.sp)
            }
            Spacer(Modifier.height(18.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        state.model.title.ifBlank { "DELTA 3 Classic" },
                        color = Color.White,
                        fontSize = 23.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(state.serial ?: "Портативна електростанція", color = Muted, fontSize = 13.sp)
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Canvas(Modifier.size(8.dp)) {
                            drawCircle(statusColor.copy(alpha = pulse))
                        }
                        Spacer(Modifier.width(7.dp))
                        Text(status, color = statusColor, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                StationSilhouette(Modifier.width(118.dp).height(112.dp))
            }
            if (connection is Connection.Lost) {
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = controller::retry) { Text("Повторити підключення") }
            } else if (online) {
                Spacer(Modifier.height(4.dp))
                OutlinedButton(onClick = { controller.disconnect() }) { Text("Відключитися") }
            }
        }
    }
}

@Composable
private fun StationSilhouette(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val body = Path().apply {
            moveTo(w * .12f, h * .28f)
            lineTo(w * .28f, h * .08f)
            lineTo(w * .78f, h * .08f)
            lineTo(w * .94f, h * .26f)
            lineTo(w * .94f, h * .88f)
            lineTo(w * .12f, h * .88f)
            close()
        }
        drawPath(body, Brush.linearGradient(listOf(Color(0xFF65716E), Color(0xFF171D1D), Color(0xFF394441))))
        drawRoundRect(
            color = Color(0xFF090D0C),
            topLeft = Offset(w * .23f, h * .18f),
            size = androidx.compose.ui.geometry.Size(w * .32f, h * .25f),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(9f, 9f),
        )
        drawRoundRect(
            color = Neon.copy(alpha = .18f),
            topLeft = Offset(w * .27f, h * .22f),
            size = androidx.compose.ui.geometry.Size(w * .24f, h * .16f),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(5f, 5f),
        )
        drawCircle(Neon.copy(alpha = .7f), radius = 2.dp.toPx(), center = Offset(w * .39f, h * .30f))
        drawRoundRect(
            color = Color(0xFF111716),
            topLeft = Offset(w * .62f, h * .22f),
            size = androidx.compose.ui.geometry.Size(w * .22f, h * .56f),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(5f, 5f),
        )
        repeat(3) { i ->
            drawCircle(Color(0xFF77827F), radius = 3.dp.toPx(), center = Offset(w * .68f + i * 7.dp.toPx(), h * .35f))
        }
    }
}

@Composable
private fun StationDashboard(state: UiState, controller: StationController) {
    val s = state.station
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        TotalPowerCard("ВХІД", watts(s.inputPowerW), Neon, Modifier.weight(1f))
        TotalPowerCard("ВИХІД", watts(s.outputPowerW), EcoAmberAccent, Modifier.weight(1f))
    }
    SourceCards(s)
    EnergyFlowNetwork(
        top = true,
        inputActive = (s.inputPowerW ?: 0f) > 0.5f,
        outputActive = false,
    )
    BatteryCore(s)
    EnergyFlowNetwork(
        top = false,
        inputActive = false,
        outputActive = (s.outputPowerW ?: 0f) > 0.5f,
    )
    OutputCards(state, controller)
    DetailsCard(s)
}

@Composable
private fun TotalPowerCard(title: String, value: String, accent: Color, modifier: Modifier) {
    Card(modifier, shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = Panel)) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 13.dp)) {
            Text(title, color = accent, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
            Text(value, color = Color.White, fontSize = 29.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun SourceCards(s: StationState) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SourceCard("Мережа AC", watts(s.acInW), "⌁", Modifier.weight(1f), (s.acInW ?: 0f) > .5f)
        SourceCard("Сонячна", watts(s.solarW), "☼", Modifier.weight(1f), (s.solarW ?: 0f) > .5f)
    }
}

@Composable
private fun SourceCard(title: String, value: String, glyph: String, modifier: Modifier, active: Boolean) {
    Card(modifier, shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = Panel2)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(glyph, color = if (active) Neon else Muted, fontSize = 26.sp)
            Spacer(Modifier.width(10.dp))
            Column {
                Text(title, color = Color.White, fontSize = 13.sp)
                Text(value, color = if (active) NeonSoft else Muted, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun BatteryCore(s: StationState) {
    val raw = s.batteryPercent
    val percent = raw?.coerceIn(0, 100) ?: 0
    // Used for the animated highlight on the battery ring.
    val inputActive = (s.inputPowerW ?: 0f) > 0.5f
    val outputActive = (s.outputPowerW ?: 0f) > 0.5f
    val progress by animateFloatAsState(
        targetValue = percent / 100f,
        animationSpec = tween(950),
        label = "battery-ring",
    )
    val batteryPower = s.batteryPowerW
    val status = when {
        batteryPower == null -> "ОЧІКУВАННЯ ДАНИХ"
        batteryPower > .5f -> "ЗАРЯДЖАННЯ"
        batteryPower < -.5f -> "РОЗРЯДЖАННЯ"
        else -> "ОЧІКУВАННЯ"
    }
    val minutes = if (batteryPower != null && batteryPower > .5f) s.chargeMinutes else s.dischargeMinutes
    val pulse by rememberInfiniteTransition().animateFloat(
        initialValue = .28f, targetValue = .62f,
        animationSpec = infiniteRepeatable(tween(1700), repeatMode = RepeatMode.Reverse),
        label = "battery-glow",
    )
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .size(270.dp)
                .shadow(18.dp, CircleShape, ambientColor = Neon.copy(alpha = pulse), spotColor = Neon.copy(alpha = pulse)),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxWidth().aspectRatio(1f).padding(8.dp)) {
                val stroke = Stroke(15.dp.toPx(), cap = StrokeCap.Round)
                drawArc(Color(0xFF27322F), 135f, 270f, false, style = stroke)
                drawArc(
                    Brush.sweepGradient(listOf(Color(0xFF00B97B), NeonSoft, Neon, Color(0xFF00B97B))),
                    135f, 270f * progress, false, style = stroke,
                )
                if (inputActive || outputActive) {
                    val angle = (135.0 + 270.0 * progress) * PI / 180.0
                    val radius = size.minDimension * .5f
                    val point = Offset(
                        size.width / 2f + cos(angle).toFloat() * radius,
                        size.height / 2f + sin(angle).toFloat() * radius,
                    )
                    drawCircle(Neon.copy(alpha = .28f), radius = 12.dp.toPx(), center = point)
                    drawCircle(NeonSoft, radius = 4.dp.toPx(), center = point)
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("ϟ", color = Neon, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                Text(if (raw == null) "—" else "$percent%", color = Color.White, fontSize = 54.sp, fontWeight = FontWeight.Bold)
                Text("ЗАРЯД", color = Muted, fontSize = 11.sp, letterSpacing = 2.sp)
                Spacer(Modifier.height(9.dp))
                Text(duration(minutes) ?: "Час роботи уточнюється", color = Color.White, fontSize = 12.sp,
                    modifier = Modifier.clip(CircleShape).background(Color(0xFF12372D)).padding(horizontal = 13.dp, vertical = 6.dp))
            }
        }
    }
}

@Composable
private fun EnergyFlowNetwork(
    top: Boolean,
    inputActive: Boolean,
    outputActive: Boolean,
) {
    val active = if (top) inputActive else outputActive
    val transition = rememberInfiniteTransition()
    val travel by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1450), repeatMode = RepeatMode.Restart),
        label = if (top) "input-flow" else "output-flow",
    )
    Canvas(Modifier.fillMaxWidth().height(52.dp)) {
        val w = size.width
        val h = size.height
        val mid = w / 2f
        val left = w * 0.18f
        val right = w * 0.82f
        val stroke = 2.dp.toPx()
        val pathLeft = androidx.compose.ui.graphics.Path().apply {
            if (top) {
                moveTo(left, 0f)
                cubicTo(left, h * .72f, mid, h * .12f, mid, h)
            } else {
                moveTo(mid, 0f)
                cubicTo(mid, h * .82f, left, h * .12f, left, h)
            }
        }
        val pathRight = androidx.compose.ui.graphics.Path().apply {
            if (top) {
                moveTo(right, 0f)
                cubicTo(right, h * .72f, mid, h * .12f, mid, h)
            } else {
                moveTo(mid, 0f)
                cubicTo(mid, h * .82f, right, h * .12f, right, h)
            }
        }
        drawPath(pathLeft, Line, style = Stroke(stroke, cap = StrokeCap.Round))
        drawPath(pathRight, Line, style = Stroke(stroke, cap = StrokeCap.Round))
        drawCircle(Line, 3.dp.toPx(), Offset(mid, if (top) h else 0f))
        if (active) {
            val t = travel
            val y = if (top) h * t else h * (1f - t)
            val xLeft = if (top) left + (mid - left) * t else mid + (left - mid) * t
            val xRight = if (top) right + (mid - right) * t else mid + (right - mid) * t
            drawCircle(Neon.copy(alpha = .25f), 8.dp.toPx(), Offset(xLeft, y))
            drawCircle(NeonSoft, 3.dp.toPx(), Offset(xLeft, y))
            drawCircle(Neon.copy(alpha = .25f), 8.dp.toPx(), Offset(xRight, y))
            drawCircle(NeonSoft, 3.dp.toPx(), Offset(xRight, y))
        }
    }
}

@Composable
private fun OutputCards(state: UiState, controller: StationController) {
    val s = state.station
    val acOn = state.portOn(Port.AC)
    val pending = Port.AC in state.pending
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("ВИХОДИ СТАНЦІЇ", color = Muted, fontSize = 11.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            OutputCard("AC", "230 В", watts(s.acOutW), acOn, true, pending, Modifier.weight(1f)) {
                if (acOn != null) controller.setPort(Port.AC, !acOn)
            }
            OutputCard("DC", "12 В", watts(s.dc12vW), state.portOn(Port.DC12V), false, false, Modifier.weight(1f), null)
            OutputCard("USB", "A / C", watts(sumNullableWatts(s.usbA1W, s.usbA2W, s.usbC1W, s.usbC2W)), state.portOn(Port.USB), false, false, Modifier.weight(1f), null)
        }
        if (pending) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(14.dp), color = Neon, strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text("Застосовуємо спільний режим AC + DC + USB…", color = Muted, fontSize = 11.sp)
            }
        } else {
            Text("AC керує спільним увімкненням і вимкненням AC, DC 12 В та USB.", color = Muted, fontSize = 11.sp)
        }
    }
}

@Composable
private fun OutputCard(
    title: String,
    subtitle: String,
    power: String,
    state: Boolean?,
    master: Boolean,
    pending: Boolean,
    modifier: Modifier,
    onToggle: (() -> Unit)?,
) {
    Card(modifier, shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = Panel2)) {
        Column(
            Modifier.fillMaxWidth().height(166.dp).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Text(title, color = if (master) Neon else Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Text(subtitle, color = Muted, fontSize = 11.sp)
            Text(power, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            if (master) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (state == null) "Очікування" else if (state) "Увімкнено" else "Вимкнено",
                        color = Muted,
                        fontSize = 10.sp,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = state == true,
                        onCheckedChange = { onToggle?.invoke() },
                        enabled = state != null && onToggle != null && !pending,
                    )
                }
            } else {
                Text(
                    when (state) {
                        true -> "● Увімкнено"
                        false -> "○ Вимкнено"
                        null -> "Стан невідомий"
                    },
                    color = when (state) { true -> Neon; false -> Muted; null -> EcoAmberAccent },
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
    }
}

@Composable
private fun DetailsCard(s: StationState) {
    Card(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = Panel),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            Text("НАЛАШТУВАННЯ СТАНЦІЇ", color = Muted, fontSize = 11.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            s.cellTempC?.let { SettingRow("Температура батареї", "$it °C", "♨") }
            s.maxChargeSoc?.let { SettingRow("Заряджати до", "$it%", "▣") }
            s.minDischargeSoc?.let { SettingRow("Розряджати до", "$it%", "▣") }
            s.backupReserveSoc?.let { if (it > 0) SettingRow("Резерв", "$it%", "⬡") }
            s.acChargeLimitW?.let { SettingRow("Швидкість заряджання від мережі", "$it Вт", "ϟ") }
        }
    }
}

@Composable
private fun SettingRow(label: String, value: String, icon: String) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(icon, color = Muted, fontSize = 20.sp, modifier = Modifier.width(34.dp))
        Text(label, color = Color(0xFFD0D7D4), fontSize = 13.sp, modifier = Modifier.weight(1f))
        Text(value, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.width(8.dp))
        Text("›", color = Muted, fontSize = 21.sp)
    }
}

private fun sumNullableWatts(vararg values: Float?): Float? =
    if (values.all { it == null }) null else values.sumOf { (it ?: 0f).toDouble() }.toFloat()
