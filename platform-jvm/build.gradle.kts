// JVM code shared by Android and desktop: crypto (MD5, AES, secp160r1 ECDH), HTTP, Paho MQTT.
plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin {
    jvmToolchain(libs.versions.jvm.toolchain.get().toInt())
}

dependencies {
    api(libs.paho.mqtt)
}
