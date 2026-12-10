package ua.ecoflowapp

import androidx.compose.runtime.remember
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import ua.ecoflowapp.app.RealBackend
import ua.ecoflowapp.app.StationController
import ua.ecoflowapp.platform.createKeyValueStore
import ua.ecoflowapp.ui.App

/** Desktop entry point (Windows, macOS, Linux). Run with `./gradlew :shared:run`. */
fun main() = application {
    val controller = remember { StationController(RealBackend, createKeyValueStore()) }
    Window(
        onCloseRequest = {
            runBlocking { withTimeoutOrNull(3_000) { controller.shutdown() } }
            exitApplication()
        },
        title = "EcoFlow Station",
        state = rememberWindowState(size = DpSize(520.dp, 900.dp)),
    ) {
        App(controller)
    }
}
