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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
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

private val Neon = Color(0xFF16E6A0)
private val NeonLight = Color(0xFF73FFD1)
private val Amber = Color(0xFFFFB43F)
private val Muted = Color(0xFF98A39F)
private val Panel = Color(0xFF151B1A)
private val PanelRaised = Color(0xFF1B2321)
private val Track = Color(0xFF26332F)
private val BackgroundGlow = Color(0xFF06251C)

@Composable
internal fun Dashboard(state: UiState, controller: StationController) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        DeviceHeader(state, controller)
        if (state.station.isEmpty) {
            PanelCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        color = Neon,
                        strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text("Очікування телеметрії", color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text("Підключення активне. Чекаємо дані станції.", color = Muted, fontSize = 12.sp)
                    }
                }
            }
        } else {
            StationOverview(state, controller)
        }
    }
}

@Composable
private fun DeviceHeader(state: UiState, controller: StationController) {
    val online = state.connection is Connection.Online
    val status = when (val c = state.connection) {
        is Connection.Online -> "ПІДКЛЮЧЕНО · ${c.mode.title}"
        is Connection.Lost -> "ЗВ’ЯЗОК ВТРАЧЕНО"
        is Connection.Connecting -> "ПІДКЛЮЧЕННЯ…"
        else -> "НЕ ПІДКЛЮЧЕНО"
    }
    val pulse by rememberInfiniteTransition().animateFloat(
        initialValue = .45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1100), repeatMode = RepeatMode.Reverse),
        label = "connection-pulse",
    )
    PanelCard {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(38.dp).clip(CircleShape).background(Color(0xFF0C382B)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("⚡", color = Neon, fontSize = 23.sp)
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("EcoControl", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text("ENERGY MANAGEMENT", color = Muted, fontSize = 9.sp, letterSpacing = 1.7.sp)
                }
                Canvas(Modifier.size(10.dp)) {
                    drawCircle(if (online) Neon.copy(alpha = pulse) else Amber)
                }
                Spacer(Modifier.width(12.dp))
                Text("⚙", color = Color.White, fontSize = 21.sp)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(state.model.title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Text(state.serial ?: "Портативна електростанція", color = Muted, fontSize = 12.sp)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Canvas(Modifier.size(7.dp)) {
                            drawCircle(if (online) Neon else Amber)
                        }
                        Spacer(Modifier.width(6.dp))
                        Text(status, color = if (online) Neon else Amber, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                StationGlyph(Modifier.width(104.dp).height(88.dp))
            }
            if (state.connection is Connection.Lost) {
                OutlinedButton(onClick = controller::retry) { Text("Повторити підключення") }
            } else if (online) {
                OutlinedButton(onClick = { controller.disconnect() }) { Text("Відключитися") }
            }
        }
    }
}

@Composable
private fun StationGlyph(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val body = Path().apply {
            moveTo(w * .08f, h * .27f)
            lineTo(w * .25f, h * .06f)
            lineTo(w * .82f, h * .06f)
            lineTo(w * .96f, h * .23f)
            lineTo(w * .96f, h * .91f)
            lineTo(w * .08f, h * .91f)
            close()
        }
        drawPath(body, Brush.linearGradient(listOf(Color(0xFF66716E), Color(0xFF111817), Color(0xFF3C4945))))
        drawRoundRect(Color(0xFF070B0A), Offset(w * .20f, h * .17f), androidx.compose.ui.geometry.Size(w * .36f, h * .28f), androidx.compose.ui.geometry.CornerRadius(7.dp.toPx()))
        drawRoundRect(Color(0xFF063D2E), Offset(w * .24f, h * .21f), androidx.compose.ui.geometry.Size(w * .28f, h * .20f), androidx.compose.ui.geometry.CornerRadius(4.dp.toPx()))
        drawCircle(Neon, 2.5.dp.toPx(), Offset(w * .38f, h * .31f))
        drawRoundRect(Color(0xFF101615), Offset(w * .65f, h * .19f), androidx.compose.ui.geometry.Size(w * .19f, h * .59f), androidx.compose.ui.geometry.CornerRadius(4.dp.toPx()))
        repeat(3) { i -> drawCircle(Color(0xFF75807C), 2.5.dp.toPx(), Offset(w * (.69f + i * .055f), h * .31f)) }
    }
}

@Composable
private fun StationOverview(state: UiState, controller: StationController) {
    val s = state.station
    PowerSummary(s)
    SourceNodes(s)
    EnergyFlow(top = true, active = (s.inputPowerW ?: 0f) > .5f)
    BatteryGauge(s)
    EnergyFlow(top = false, active = (s.outputPowerW ?: 0f) > .5f)
    OutputSection(state, controller)
    SettingsPanel(s)
}

@Composable
private fun PowerSummary(s: StationState) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        PowerTile("ВХІД", watts(s.inputPowerW), Neon, Modifier.weight(1f))
        PowerTile("ВИХІД", watts(s.outputPowerW), Amber, Modifier.weight(1f))
    }
}

@Composable
private fun PowerTile(title: String, value: String, accent: Color, modifier: Modifier) {
    PanelCard(modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, color = accent, fontSize = 11.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.Bold)
            Text(value, color = Color.White, fontSize = 29.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun SourceNodes(s: StationState) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SourceTile("Мережа AC", watts(s.acInW), "⌁", (s.acInW ?: 0f) > .5f, Modifier.weight(1f))
        SourceTile("Сонячна", watts(s.solarW), "☼", (s.solarW ?: 0f) > .5f, Modifier.weight(1f))
    }
}

@Composable
private fun SourceTile(label: String, value: String, glyph: String, active: Boolean, modifier: Modifier) {
    PanelCard(modifier, raised = true) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(glyph, color = if (active) Neon else Muted, fontSize = 25.sp)
            Spacer(Modifier.width(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(label, color = Color.White, fontSize = 12.sp)
                Text(value, color = if (active) NeonLight else Muted, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun EnergyFlow(top: Boolean, active: Boolean) {
    val transition = rememberInfiniteTransition()
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1500), repeatMode = RepeatMode.Restart),
        label = if (top) "in-flow" else "out-flow",
    )
    Canvas(Modifier.fillMaxWidth().height(48.dp)) {
        val w = size.width
        val h = size.height
        val center = w / 2f
        val left = w * .19f
        val right = w * .81f
        val stroke = Stroke(2.dp.toPx(), cap = StrokeCap.Round)
        val leftPath = Path().apply {
            if (top) {
                moveTo(left, 0f)
                cubicTo(left, h * .72f, center, h * .15f, center, h)
            } else {
                moveTo(center, 0f)
                cubicTo(center, h * .85f, left, h * .15f, left, h)
            }
        }
        val rightPath = Path().apply {
            if (top) {
                moveTo(right, 0f)
                cubicTo(right, h * .72f, center, h * .15f, center, h)
            } else {
                moveTo(center, 0f)
                cubicTo(center, h * .85f, right, h * .15f, right, h)
            }
        }
        drawPath(leftPath, Track, style = stroke)
        drawPath(rightPath, Track, style = stroke)
        if (active) {
            val y = if (top) h * phase else h * (1f - phase)
            val lx = if (top) left + (center - left) * phase else center + (left - center) * phase
            val rx = if (top) right + (center - right) * phase else center + (right - center) * phase
            listOf(lx, rx).forEach { x ->
                drawCircle(Neon.copy(alpha = .24f), 8.dp.toPx(), Offset(x, y))
                drawCircle(NeonLight, 3.dp.toPx(), Offset(x, y))
            }
        }
        drawCircle(Track, 3.dp.toPx(), Offset(center, if (top) h else 0f))
    }
}

@Composable
private fun BatteryGauge(s: StationState) {
    val raw = s.batteryPercent
    val percent = raw?.coerceIn(0, 100) ?: 0
    val progress by animateFloatAsState(percent / 100f, animationSpec = tween(900), label = "soc-progress")
    val pulse by rememberInfiniteTransition().animateFloat(
        initialValue = .10f,
        targetValue = .30f,
        animationSpec = infiniteRepeatable(tween(1800), repeatMode = RepeatMode.Reverse),
        label = "soc-glow",
    )
    val batteryPower = s.batteryPowerW
    val remaining = if (batteryPower != null && batteryPower > .5f) s.chargeMinutes else s.dischargeMinutes
    val stateLabel = when {
        batteryPower == null -> "СТАН ЗАРЯДУ"
        batteryPower > .5f -> "ЗАРЯДЖАННЯ"
        batteryPower < -.5f -> "ЖИВЛЕННЯ"
        else -> "ОЧІКУВАННЯ"
    }
    Box(
        Modifier.fillMaxWidth().padding(vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(286.dp).shadow(24.dp, CircleShape, ambientColor = Neon.copy(alpha = pulse), spotColor = Neon.copy(alpha = pulse)),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxWidth().aspectRatio(1f).padding(7.dp)) {
                val stroke = Stroke(16.dp.toPx(), cap = StrokeCap.Round)
                drawArc(Track, 135f, 270f, false, style = stroke)
                drawArc(
                    Brush.sweepGradient(listOf(Color(0xFF00B97B), NeonLight, Neon, Color(0xFF00B97B))),
                    135f, 270f * progress, false, style = stroke,
                )
                if (progress > 0f) {
                    val angle = (135.0 + 270.0 * progress) * PI / 180.0
                    val r = size.minDimension / 2f
                    val point = Offset(size.width / 2f + cos(angle).toFloat() * r, size.height / 2f + sin(angle).toFloat() * r)
                    drawCircle(Neon.copy(alpha = .30f), 11.dp.toPx(), point)
                    drawCircle(NeonLight, 4.dp.toPx(), point)
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("ϟ", color = Neon, fontSize = 31.sp, fontWeight = FontWeight.Bold)
                Text(if (raw == null) "—" else "$percent%", color = Color.White, fontSize = 55.sp, fontWeight = FontWeight.Bold)
                Text(stateLabel, color = Muted, fontSize = 10.sp, letterSpacing = 2.sp)
                Spacer(Modifier.height(5.dp))
                Text(
                    duration(remaining) ?: "Час роботи уточнюється",
                    color = Color.White,
                    fontSize = 12.sp,
                    modifier = Modifier.clip(CircleShape).background(Color(0xFF10382C)).padding(horizontal = 14.dp, vertical = 7.dp),
                )
            }
        }
    }
}

@Composable
private fun OutputSection(state: UiState, controller: StationController) {
    val s = state.station
    val acState = state.portOn(Port.AC)
    val pending = Port.AC in state.pending
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("ВИХОДИ СТАНЦІЇ", color = Muted, fontSize = 11.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutputTile(
                title = "AC",
                subtitle = "230 В",
                power = watts(s.acOutW),
                isOn = acState,
                isMaster = true,
                pending = pending,
                modifier = Modifier.weight(1f),
                onToggle = { if (acState != null) controller.setPort(Port.AC, !acState) },
            )
            OutputTile("DC", "12 В", watts(s.dc12vW), state.portOn(Port.DC12V), false, false, Modifier.weight(1f), null)
            OutputTile(
                "USB", "A / C",
                watts(sumWatts(s.usbA1W, s.usbA2W, s.usbC1W, s.usbC2W)),
                state.portOn(Port.USB), false, false, Modifier.weight(1f), null,
            )
        }
        Text(
            "AC — головний перемикач. На DELTA 3 Classic разом із ним вмикаються та вимикаються DC 12 В і USB.",
            color = Muted,
            fontSize = 11.sp,
            lineHeight = 15.sp,
        )
        if (pending) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(14.dp), color = Neon, strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text("Очікуємо підтвердження станції…", color = Muted, fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun OutputTile(
    title: String,
    subtitle: String,
    power: String,
    isOn: Boolean?,
    isMaster: Boolean,
    pending: Boolean,
    modifier: Modifier,
    onToggle: (() -> Unit)?,
) {
    PanelCard(modifier, raised = true) {
        Column(
            Modifier.fillMaxWidth().height(142.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Text(title, color = if (isOn == true) Neon else Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Text(subtitle, color = Muted, fontSize = 10.sp)
            Text(power, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            if (isMaster) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        when (isOn) { true -> "Увімкнено"; false -> "Вимкнено"; null -> "Немає даних" },
                        color = if (isOn == true) Neon else Muted,
                        fontSize = 9.sp,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = isOn == true,
                        onCheckedChange = { onToggle?.invoke() },
                        enabled = isOn != null && onToggle != null && !pending,
                    )
                }
            } else {
                Text(
                    when (isOn) { true -> "● Увімкнено"; false -> "○ Вимкнено"; null -> "Стан невідомий" },
                    color = when (isOn) { true -> Neon; false -> Muted; null -> Amber },
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
    }
}

@Composable
private fun SettingsPanel(s: StationState) {
    PanelCard {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("НАЛАШТУВАННЯ СТАНЦІЇ", color = Muted, fontSize = 11.sp, letterSpacing = 1.5.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            var count = 0
            s.cellTempC?.let { SettingLine("♨", "Температура батареї", "$it °C"); count++ }
            s.maxChargeSoc?.let { SettingLine("▣", "Заряджати до", "$it%"); count++ }
            s.minDischargeSoc?.let { SettingLine("▣", "Розряджати до", "$it%"); count++ }
            s.backupReserveSoc?.let { if (it > 0) { SettingLine("⬡", "Резерв", "$it%"); count++ } }
            s.acChargeLimitW?.let { SettingLine("ϟ", "Швидкість заряджання від мережі", "$it Вт"); count++ }
            if (count == 0) {
                Text("Дані налаштувань ще не отримані від станції.", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(vertical = 10.dp))
            }
        }
    }
}

@Composable
private fun SettingLine(icon: String, label: String, value: String) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(icon, color = Muted, fontSize = 18.sp, modifier = Modifier.width(30.dp))
        Text(label, color = Color(0xFFD2D9D6), fontSize = 12.sp, modifier = Modifier.weight(1f))
        Text(value, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.width(6.dp))
        Text("›", color = Muted, fontSize = 19.sp)
    }
}

@Composable
private fun PanelCard(
    modifier: Modifier = Modifier,
    raised: Boolean = false,
    content: @Composable () -> Unit,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = if (raised) PanelRaised else Panel),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 15.dp)) {
            content()
        }
    }
}

private fun sumWatts(vararg values: Float?): Float? =
    if (values.all { it == null }) null else values.sumOf { (it ?: 0f).toDouble() }.toFloat()
