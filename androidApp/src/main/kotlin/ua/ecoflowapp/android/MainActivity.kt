package ua.ecoflowapp.android

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CompletableDeferred
import ua.ecoflowapp.app.RealBackend
import ua.ecoflowapp.app.StationController
import ua.ecoflowapp.platform.AndroidPlatform
import ua.ecoflowapp.platform.createKeyValueStore
import ua.ecoflowapp.ui.App

class MainActivity : ComponentActivity() {
    private var permissionResult: CompletableDeferred<Boolean>? = null

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { granted ->
        permissionResult?.complete(granted.values.all { it })
        permissionResult = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val controller = controller(this)
        setContent {
            App(controller, requestBluetoothPermissions = ::ensureBluetoothPermissions)
        }
    }

    private suspend fun ensureBluetoothPermissions(): Boolean {
        val needed = bluetoothPermissions().filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (needed.isEmpty()) return true
        val result = CompletableDeferred<Boolean>()
        permissionResult = result
        permissionLauncher.launch(needed.toTypedArray())
        return result.await()
    }

    private fun bluetoothPermissions(): List<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            listOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }

    companion object {
        // One controller per process so a connection survives screen rotation.
        @Volatile
        private var instance: StationController? = null

        fun controller(activity: ComponentActivity): StationController =
            instance ?: synchronized(this) {
                instance ?: run {
                    AndroidPlatform.appContext = activity.applicationContext
                    StationController(RealBackend, createKeyValueStore()).also { instance = it }
                }
            }
    }
}
