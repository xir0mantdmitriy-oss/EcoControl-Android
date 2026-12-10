package com.ecocontrol.app

import android.Manifest
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat

class MainActivity : ComponentActivity() {
    private val handler = Handler(Looper.getMainLooper())
    private var scanCallback: ScanCallback? = null
    private var devicesCallback: ((List<String>) -> Unit)? = null
    private var statusCallback: ((String) -> Unit)? = null
    private val discovered = linkedMapOf<String, String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFFB5E48C),
                    secondary = Color(0xFF80CBC4),
                    background = Color(0xFF101412),
                    surface = Color(0xFF1B2420)
                )
            ) {
                EcoControlScreen(
                    startScan = { onDevices, onStatus ->
                        devicesCallback = onDevices
                        statusCallback = onStatus
                        beginBleScan()
                    },
                    stopScan = { finishBleScan("Пошук зупинено") }
                )
            }
        }
    }

    private fun permissionsGranted(): Boolean {
        val required = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            listOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        return required.all {
            ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun beginBleScan() {
        if (!permissionsGranted()) {
            statusCallback?.invoke("Не надано дозвіл Bluetooth")
            return
        }

        val manager = getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        val adapter = manager.adapter
        if (adapter == null) {
            statusCallback?.invoke("Цей телефон не підтримує Bluetooth")
            return
        }
        if (!adapter.isEnabled) {
            statusCallback?.invoke("Увімкни Bluetooth на телефоні")
            return
        }
        val scanner = adapter.bluetoothLeScanner
        if (scanner == null) {
            statusCallback?.invoke("BLE-сканер недоступний")
            return
        }

        discovered.clear()
        devicesCallback?.invoke(emptyList())
        statusCallback?.invoke("Сканування триває (15 секунд)…")

        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val device = result.device
                val name = try {
                    device.name ?: result.scanRecord?.deviceName ?: ""
                } catch (_: SecurityException) {
                    ""
                }
                val upper = name.uppercase()
                if (upper.contains("ECOFLOW") || upper.contains("DELTA") || upper.startsWith("EF-")) {
                    val address = try { device.address } catch (_: SecurityException) { name }
                    val maskedAddress = if (address.length >= 5) address.take(5) + "•••" else "BLE"
                    discovered[address] = "$name · $maskedAddress"
                    devicesCallback?.invoke(discovered.values.toList())
                }
            }

            override fun onScanFailed(errorCode: Int) {
                statusCallback?.invoke("Помилка BLE-сканування: $errorCode")
                scanCallback = null
            }
        }

        scanCallback = callback
        try {
            scanner.startScan(
                null,
                ScanSettings.Builder()
                    .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                    .build(),
                callback
            )
            handler.postDelayed({ finishBleScan("Пошук завершено") }, 15_000)
        } catch (_: SecurityException) {
            statusCallback?.invoke("Немає дозволу на Bluetooth")
        } catch (e: Exception) {
            statusCallback?.invoke("Не вдалося почати сканування: ${e.message ?: "невідома помилка"}")
        }
    }

    private fun finishBleScan(message: String) {
        val callback = scanCallback
        if (callback != null) {
            try {
                val manager = getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
                manager.adapter?.bluetoothLeScanner?.stopScan(callback)
            } catch (_: Exception) {
                // BLE may already be stopped.
            }
            scanCallback = null
        }
        statusCallback?.invoke(message)
    }

    override fun onDestroy() {
        finishBleScan("Застосунок закрито")
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}

@Composable
private fun EcoControlScreen(
    startScan: ((List<String>) -> Unit, (String) -> Unit) -> Unit,
    stopScan: () -> Unit
) {
    val context = LocalContext.current
    var devices by remember { mutableStateOf(emptyList<String>()) }
    var status by remember { mutableStateOf("Не підключено") }
    var scanning by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        if (result.values.all { it }) {
            scanning = true
            startScan({ devices = it }, {
                status = it
                if (!it.startsWith("Сканування триває")) scanning = false
            })
        } else {
            status = "Дозвіл Bluetooth не надано"
        }
    }

    val permissions = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    } else {
        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text("EcoControl", fontSize = 30.sp, fontWeight = FontWeight.Bold)
            Text("EcoFlow DELTA 3 Classic", color = MaterialTheme.colorScheme.secondary)

            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("ЗАРЯД АКУМУЛЯТОРА", fontWeight = FontWeight.SemiBold)
                    Text("— %", fontSize = 38.sp, fontWeight = FontWeight.Bold)
                    Text("Дані з'являться після перевіреного підключення", color = Color.LightGray, fontSize = 12.sp)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column {
                            Text("Вхідна потужність", color = Color.LightGray, fontSize = 12.sp)
                            Text("— W", fontWeight = FontWeight.Bold)
                        }
                        Column {
                            Text("Вихідна потужність", color = Color.LightGray, fontSize = 12.sp)
                            Text("— W", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Bluetooth LE", fontWeight = FontWeight.SemiBold)
                    Text(status, color = Color.LightGray, fontSize = 13.sp)
                    Button(
                        onClick = {
                            val missing = permissions.filter {
                                ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
                            }
                            if (missing.isEmpty()) {
                                scanning = true
                                startScan({ devices = it }, {
                                    status = it
                                    if (!it.startsWith("Сканування триває")) scanning = false
                                })
                            } else {
                                permissionLauncher.launch(missing.toTypedArray())
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Знайти EcoFlow")
                    }
                    if (scanning) {
                        OutlinedButton(
                            onClick = { stopScan(); scanning = false },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Зупинити пошук")
                        }
                    }
                    if (devices.isNotEmpty()) {
                        Text("Знайдені пристрої", fontWeight = FontWeight.SemiBold)
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(devices) { item ->
                                Text("•  $item", fontSize = 13.sp)
                            }
                        }
                    } else {
                        Text(
                            "Поки що пристроїв не знайдено. Увімкни Bluetooth і наблизь телефон до станції.",
                            color = Color.LightGray,
                            fontSize = 12.sp
                        )
                    }
                }
            }

            Spacer(Modifier.height(4.dp))
            Text(
                "Версія 0.1.0 · BLE-пошук без читання телеметрії та керування",
                color = Color.Gray,
                fontSize = 11.sp
            )
        }
    }
}
