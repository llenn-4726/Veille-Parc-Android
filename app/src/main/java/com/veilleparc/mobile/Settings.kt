package com.veilleparc.mobile

import android.content.Context
import java.util.UUID

const val DEFAULT_PORT = 38741

/** Connection to the admin console, as typed in the Settings tab. */
data class ServerSettings(
    val host: String = "",
    val port: Int = DEFAULT_PORT,
    /** Phone access code: opens the read-only fleet view. */
    val viewerCode: String = "",
    /** Pairing code: lets this phone send its own measurements. */
    val pairingCode: String = "",
) {
    val hasServer get() = host.isNotBlank()
    val canView get() = hasServer && viewerCode.isNotBlank()
    val canSend get() = hasServer && pairingCode.isNotBlank()
    val baseUrl get() = "http://$host:$port"
    val displayAddress get() = if (port == DEFAULT_PORT) host else "$host:$port"
}

/**
 * Reads "192.168.1.20" or "192.168.1.20:38741" (as shown by the console).
 * Returns null when the text is not an IPv4 address or a host name with an optional port.
 */
fun parseAddress(input: String): Pair<String, Int>? {
    val text = input.trim().removePrefix("http://").trimEnd('/')
    if (text.isEmpty()) return null
    val colon = text.lastIndexOf(':')
    val (host, port) = if (colon > 0 && text.count { it == ':' } == 1) {
        text.substring(0, colon) to (text.substring(colon + 1).toIntOrNull() ?: return null)
    } else {
        text to DEFAULT_PORT
    }
    if (port !in 1..65535) return null
    val ipv4 = host.split('.').let { parts -> parts.size == 4 && parts.all { it.toIntOrNull() in 0..255 && it.isNotEmpty() } }
    val hostName = host.matches(Regex("^[A-Za-z0-9]([A-Za-z0-9-]{0,62}[A-Za-z0-9])?(\\.[A-Za-z0-9]([A-Za-z0-9-]{0,62}[A-Za-z0-9])?)*$")) &&
        !host.all { it.isDigit() || it == '.' }
    return if (ipv4 || hostName) host to port else null
}

/** Result of the last report sent by [ReportService], shown in the "This phone" tab. */
sealed interface SendStatus {
    data object Never : SendStatus
    data class Ok(val at: Long) : SendStatus
    data class Failed(val at: Long, val error: ApiError) : SendStatus
}

class SettingsStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("veille-parc", Context.MODE_PRIVATE)

    fun load() = ServerSettings(
        host = prefs.getString("host", "") ?: "",
        port = prefs.getInt("port", DEFAULT_PORT),
        viewerCode = prefs.getString("viewerCode", "") ?: "",
        pairingCode = prefs.getString("pairingCode", "") ?: "",
    )

    fun save(settings: ServerSettings) {
        prefs.edit()
            .putString("host", settings.host.trim())
            .putInt("port", settings.port)
            .putString("viewerCode", settings.viewerCode.trim())
            .putString("pairingCode", settings.pairingCode.trim())
            .apply()
    }

    var sendEnabled: Boolean
        get() = prefs.getBoolean("sendEnabled", false)
        set(value) { prefs.edit().putBoolean("sendEnabled", value).apply() }

    /** Random part of the device ID, created once: two identical phone models stay separate. */
    fun deviceSuffix(): String {
        prefs.getString("deviceSuffix", null)?.let { return it }
        val suffix = UUID.randomUUID().toString().replace("-", "").take(8)
        prefs.edit().putString("deviceSuffix", suffix).apply()
        return suffix
    }

    fun recordSend(result: Result<Unit>) {
        val now = System.currentTimeMillis() / 1000
        val value = result.fold(
            onSuccess = { "ok|$now" },
            onFailure = { "error|$now|${(it as? ApiError ?: ApiError.Network(it.message ?: "")).encode()}" },
        )
        prefs.edit().putString("lastSend", value).apply()
    }

    fun lastSend(): SendStatus {
        val parts = prefs.getString("lastSend", null)?.split('|', limit = 3) ?: return SendStatus.Never
        val at = parts.getOrNull(1)?.toLongOrNull() ?: return SendStatus.Never
        return when (parts[0]) {
            "ok" -> SendStatus.Ok(at)
            "error" -> SendStatus.Failed(at, ApiError.decode(parts.getOrElse(2) { "" }))
            else -> SendStatus.Never
        }
    }

    fun clearLastSend() { prefs.edit().remove("lastSend").apply() }
}
