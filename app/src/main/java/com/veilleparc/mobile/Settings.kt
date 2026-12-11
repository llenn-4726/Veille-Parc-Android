package com.veilleparc.mobile

import android.content.Context
import java.util.UUID

/** Plain HTTP port of the console: reports, and the fleet view on the local network. */
const val DEFAULT_PORT = 38741
/** HTTPS port of the console (0.3.0 and later): the fleet view, encrypted. */
const val DEFAULT_TLS_PORT = 38742

/** Connection to the admin console, as typed in the Settings tab. */
data class ServerSettings(
    val host: String = "",
    val port: Int = DEFAULT_PORT,
    /** Phone access code: opens the read-only fleet view. */
    val viewerCode: String = "",
    /** Pairing code: lets this phone send its own measurements. */
    val pairingCode: String = "",
    /** True when the address is the console's HTTPS endpoint (https://…:38742). */
    val secure: Boolean = false,
    /** SHA-256 fingerprint of the console certificate the user accepted; empty until then. */
    val pin: String = "",
) {
    val hasServer get() = host.isNotBlank()
    val canView get() = hasServer && viewerCode.isNotBlank()
    val canSend get() = hasServer && pairingCode.isNotBlank()
    /** Where the fleet view is read. */
    val baseUrl get() = if (secure) "https://$host:$port" else "http://$host:$port"
    /** Reports always go to the plain HTTP port: the console does not accept them over HTTPS yet. */
    val reportUrl get() = if (secure) "http://$host:$DEFAULT_PORT" else "http://$host:$port"
    /** Where reports go, as shown in the notification and the "This phone" tab. */
    val reportAddress get() = if (secure) host else displayAddress
    val displayAddress get() = when {
        secure -> "https://$host:$port"
        port == DEFAULT_PORT -> host
        else -> "$host:$port"
    }

    /** Same console endpoint: an accepted certificate stays valid only for the same address. */
    fun sameEndpoint(other: ServerSettings) = host.equals(other.host, ignoreCase = true) && port == other.port && secure == other.secure
}

data class ParsedAddress(val host: String, val port: Int, val secure: Boolean)

/**
 * Reads the addresses the console shows: "192.168.1.20", "192.168.1.20:38741" or
 * "https://192.168.1.20:38742". Port 38742 without a scheme also means HTTPS.
 * Returns null when the text is not an IPv4 address or a host name with an optional port.
 */
fun parseAddress(input: String): ParsedAddress? {
    var text = input.trim().trimEnd('/')
    val scheme = when {
        text.startsWith("https://", ignoreCase = true) -> { text = text.substring(8); "https" }
        text.startsWith("http://", ignoreCase = true) -> { text = text.substring(7); "http" }
        else -> null
    }
    if (text.isEmpty()) return null
    val colon = text.lastIndexOf(':')
    val explicitPort = if (colon > 0 && text.count { it == ':' } == 1) (text.substring(colon + 1).toIntOrNull() ?: return null) else null
    val host = if (explicitPort != null) text.substring(0, colon) else text
    val secure = scheme == "https" || (scheme == null && explicitPort == DEFAULT_TLS_PORT)
    val port = explicitPort ?: if (secure) DEFAULT_TLS_PORT else DEFAULT_PORT
    if (port !in 1..65535) return null
    val ipv4 = host.split('.').let { parts -> parts.size == 4 && parts.all { it.toIntOrNull() in 0..255 && it.isNotEmpty() } }
    val hostName = host.matches(Regex("^[A-Za-z0-9]([A-Za-z0-9-]{0,62}[A-Za-z0-9])?(\\.[A-Za-z0-9]([A-Za-z0-9-]{0,62}[A-Za-z0-9])?)*$")) &&
        !host.all { it.isDigit() || it == '.' }
    return if (ipv4 || hostName) ParsedAddress(host, port, secure) else null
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
        secure = prefs.getBoolean("secure", false),
        pin = prefs.getString("pin", "") ?: "",
    )

    fun save(settings: ServerSettings) {
        prefs.edit()
            .putString("host", settings.host.trim())
            .putInt("port", settings.port)
            .putString("viewerCode", settings.viewerCode.trim())
            .putString("pairingCode", settings.pairingCode.trim())
            .putBoolean("secure", settings.secure)
            .putString("pin", settings.pin)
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
