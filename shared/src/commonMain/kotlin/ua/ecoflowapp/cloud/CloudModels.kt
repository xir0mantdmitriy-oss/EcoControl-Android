package ua.ecoflowapp.cloud

enum class CloudRegion(val host: String, val title: String) {
    EUROPE("api-e.ecoflow.com", "Європа"),
    GLOBAL("api.ecoflow.com", "Глобальний"),
    AMERICA("api-a.ecoflow.com", "Америка"),
}

class CloudException(message: String) : Exception(message)

/** Result of a successful login. The password itself is never stored. */
data class CloudAccount(
    val email: String,
    val userId: String,
    val token: String,
    val region: CloudRegion,
)

data class MqttCredentials(val host: String, val port: Int, val username: String, val password: String)
