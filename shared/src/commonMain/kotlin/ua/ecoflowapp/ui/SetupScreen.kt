package ua.ecoflowapp.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import ua.ecoflowapp.app.Connection
import ua.ecoflowapp.app.FoundDevice
import ua.ecoflowapp.app.Mode
import ua.ecoflowapp.app.StationController
import ua.ecoflowapp.app.UiState
import ua.ecoflowapp.cloud.CloudRegion
import ua.ecoflowapp.protocol.StationModel

@Composable
internal fun SetupScreen(
    state: UiState,
    controller: StationController,
    requestBluetoothPermissions: suspend () -> Boolean,
) {
    AccountCard(state, controller)

    Segmented(
        options = Mode.entries.map { it.title },
        selected = state.mode.ordinal,
        onSelect = { controller.setMode(Mode.entries[it]) },
    )

    when (val c = state.connection) {
        is Connection.Connecting -> SectionCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(12.dp))
                Text("Підключення до ${c.serial}…")
            }
        }
        is Connection.Failed -> SectionCard(container = MaterialTheme.colorScheme.errorContainer) {
            Text("Не вдалося підключитися", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onErrorContainer)
            Text(c.reason, color = MaterialTheme.colorScheme.onErrorContainer)
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = controller::retry) { Text("Спробувати ще") }
        }
        else -> Unit
    }

    when (state.mode) {
        Mode.BLUETOOTH -> BluetoothCard(state, controller, requestBluetoothPermissions)
        Mode.CLOUD -> CloudCard(state, controller)
    }
}

@Composable
private fun AccountCard(state: UiState, controller: StationController) {
    val account = state.account
    SectionCard {
        Text("Акаунт EcoFlow", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        if (account != null) {
            Row2("Користувач", account.email ?: "User ID введено вручну")
            Row2("User ID", account.userId)
            if (account.email != null) Row2("Регіон", account.region.title)
            Spacer(Modifier.height(6.dp))
            TextButton(onClick = controller::logout) { Text("Вийти") }
        } else {
            LoginForm(state, controller)
        }
    }
}

@Composable
private fun LoginForm(state: UiState, controller: StationController) {
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var region by remember { mutableStateOf(CloudRegion.EUROPE) }
    var manualId by remember { mutableStateOf("") }
    Text(
        "Потрібен для Bluetooth-авторизації (User ID) і для роботи через хмару. Пароль не зберігається.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(8.dp))
    OutlinedTextField(
        value = email,
        onValueChange = { email = it },
        label = { Text("E-mail") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        value = password,
        onValueChange = { password = it },
        label = { Text("Пароль") },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(8.dp))
    Text("Сервер", style = MaterialTheme.typography.labelMedium)
    Segmented(
        options = CloudRegion.entries.map { it.title },
        selected = region.ordinal,
        onSelect = { region = CloudRegion.entries[it] },
    )
    Spacer(Modifier.height(8.dp))
    Button(
        onClick = { controller.login(email, password, region) },
        enabled = !state.loginInProgress,
        modifier = Modifier.fillMaxWidth(),
    ) {
        if (state.loginInProgress) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
        } else {
            Text("Увійти")
        }
    }

    Spacer(Modifier.height(12.dp))
    HorizontalDivider()
    Spacer(Modifier.height(8.dp))
    Text("Або вкажіть User ID вручну (лише Bluetooth)", style = MaterialTheme.typography.labelMedium)
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = manualId,
            onValueChange = { v -> manualId = v.filter { it.isDigit() } },
            label = { Text("User ID") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        OutlinedButton(onClick = { controller.setManualUserId(manualId) }) { Text("Зберегти") }
    }
}

@Composable
private fun BluetoothCard(
    state: UiState,
    controller: StationController,
    requestBluetoothPermissions: suspend () -> Boolean,
) {
    val scope = rememberCoroutineScope()
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Станції поруч", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Закрийте офіційний застосунок EcoFlow: станція тримає лише одне Bluetooth-з'єднання.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(8.dp))
            if (state.scanning) {
                OutlinedButton(onClick = controller::stopScan) { Text("Стоп") }
            } else {
                Button(onClick = {
                    scope.launch {
                        if (requestBluetoothPermissions()) {
                            controller.startScan()
                        } else {
                            controller.log("Немає дозволу на Bluetooth")
                        }
                    }
                }) { Text("Шукати") }
            }
        }
        if (state.scanning) {
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        if (state.devices.isEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(
                if (state.scanning) "Шукаю станції EcoFlow…" else "Натисніть «Шукати». Станція має бути увімкнена й поруч.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        val busy = state.connection is Connection.Connecting
        for (device in state.devices) {
            DeviceRow(device, enabled = !busy) { controller.connectBluetooth(device) }
        }
    }
}

@Composable
private fun DeviceRow(device: FoundDevice, enabled: Boolean, onClick: () -> Unit) {
    val model = StationModel.fromSerial(device.serial)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(if (model != StationModel.UNKNOWN) model.title else device.name, fontWeight = FontWeight.Medium)
            Text(
                "${device.serial} · ${device.rssi} дБм",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(onClick = onClick, enabled = enabled) { Text("Підключитися") }
    }
}

@Composable
private fun CloudCard(state: UiState, controller: StationController) {
    SectionCard {
        Text("Підключення через хмару", style = MaterialTheme.typography.titleMedium)
        Text(
            "Працює звідусіль, якщо станція підключена до Wi-Fi і прив'язана до вашого акаунта.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = state.cloudSerial,
            onValueChange = controller::setCloudSerial,
            label = { Text("Серійний номер (P321…)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        val canUse = state.account?.canUseCloud == true
        Button(
            onClick = controller::connectCloud,
            enabled = canUse && state.connection !is Connection.Connecting,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Підключитися") }
        if (!canUse) {
            Spacer(Modifier.height(6.dp))
            Text(
                "Увійдіть через e-mail і пароль, щоб користуватися хмарою.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

@Composable
internal fun SectionCard(
    container: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.surface,
    content: @Composable () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = container),
    ) {
        Column(Modifier.padding(16.dp)) { content() }
    }
}

@Composable
internal fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEachIndexed { index, title ->
            if (index == selected) {
                Button(onClick = { onSelect(index) }, modifier = Modifier.weight(1f)) { Text(title, maxLines = 1) }
            } else {
                OutlinedButton(onClick = { onSelect(index) }, modifier = Modifier.weight(1f)) { Text(title, maxLines = 1) }
            }
        }
    }
}
