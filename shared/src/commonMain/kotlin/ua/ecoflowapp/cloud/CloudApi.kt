package ua.ecoflowapp.cloud

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import ua.ecoflowapp.platform.httpRequest
import ua.ecoflowapp.protocol.Base64Lite

/**
 * Private EcoFlow app API (the same one the official app uses): e-mail/password login,
 * MQTT credentials, then protobuf messages over MQTT.
 */
object CloudApi {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun login(email: String, password: String, region: CloudRegion): CloudAccount {
        val body = buildJsonObject {
            put("email", email.trim())
            put("password", Base64Lite.encode(password.encodeToByteArray()))
            put("scene", "IOT_APP")
            put("userType", "ECOFLOW")
        }.toString()
        val response = httpRequest(
            method = "POST",
            url = "https://${region.host}/auth/login",
            headers = mapOf("lang" to "en_US", "Content-Type" to "application/json"),
            body = body,
        )
        val data = parse(response.code, response.body)
        val token = data["token"]?.jsonPrimitive?.content
            ?: throw CloudException("У відповіді немає токена")
        val user = data["user"]?.jsonObject ?: throw CloudException("У відповіді немає користувача")
        val userId = user["userId"]?.jsonPrimitive?.content
            ?: throw CloudException("У відповіді немає User ID")
        return CloudAccount(email.trim(), userId, token, region)
    }

    suspend fun mqttCredentials(account: CloudAccount): MqttCredentials {
        val response = httpRequest(
            method = "GET",
            url = "https://${account.region.host}/iot-auth/app/certification?userId=${account.userId}",
            headers = mapOf(
                "lang" to "en_US",
                "Authorization" to "Bearer ${account.token}",
                "Content-Type" to "application/json",
            ),
        )
        val data = parse(response.code, response.body)
        fun field(name: String) = data[name]?.jsonPrimitive?.content
            ?: throw CloudException("У відповіді немає поля $name")
        return MqttCredentials(
            host = field("url"),
            port = field("port").toIntOrNull() ?: throw CloudException("Некоректний порт MQTT"),
            username = field("certificateAccount"),
            password = field("certificatePassword"),
        )
    }

    private fun parse(code: Int, body: String): JsonObject {
        if (code != 200) throw CloudException("Сервер EcoFlow відповів кодом HTTP $code")
        val root = try {
            json.parseToJsonElement(body).jsonObject
        } catch (e: Exception) {
            throw CloudException("Не вдалося прочитати відповідь сервера")
        }
        val message = root["message"]?.jsonPrimitive?.content ?: ""
        val apiCode = root["code"]?.jsonPrimitive?.content
        if (!message.equals("success", ignoreCase = true) && apiCode != "0") {
            throw CloudException(if (message.isNotBlank()) "EcoFlow: $message" else "EcoFlow: помилка $apiCode")
        }
        return root["data"]?.jsonObject ?: throw CloudException("У відповіді немає даних")
    }
}
