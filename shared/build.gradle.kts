import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.compose)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.kotlin.multiplatform)
}

kotlin {
    jvmToolchain(libs.versions.jvm.toolchain.get().toInt())

    android {
        namespace = "ua.ecoflowapp.shared"
        compileSdk {
            version = release(libs.versions.android.compile.major.get().toInt()) {
                minorApiLevel = libs.versions.android.compile.minor.get().toInt()
            }
        }
        minSdk = libs.versions.android.min.get().toInt()
    }

    jvm()

    sourceSets {
        all {
            languageSettings.optIn("kotlin.uuid.ExperimentalUuidApi")
            languageSettings.optIn("com.juul.kable.ExperimentalKableApi")
        }

        commonMain.dependencies {
            api(compose.runtime)
            api(compose.foundation)
            api(compose.material3)
            api(compose.ui)
            api(libs.kotlinx.coroutines)
            implementation(libs.kotlinx.serialization.json)
            implementation(libs.kable)
        }

        androidMain.dependencies {
            implementation(projects.platformJvm)
            implementation(libs.kotlinx.coroutines.android)
        }

        jvmMain.dependencies {
            implementation(projects.platformJvm)
            implementation(compose.desktop.currentOs)
            implementation(libs.kotlinx.coroutines.swing)
        }

        jvmTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}

compose.desktop {
    application {
        mainClass = "ua.ecoflowapp.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Dmg, TargetFormat.Deb)
            packageName = "EcoFlowStation"
            packageVersion = "1.0.0"
            // java.prefs: settings; jdk.crypto.ec: TLS to the EcoFlow cloud; jdk.unsupported: JNA (Bluetooth).
            modules("java.prefs", "java.logging", "java.naming", "jdk.crypto.ec", "jdk.unsupported")
        }
    }
}
