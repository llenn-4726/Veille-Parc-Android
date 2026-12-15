package com.veilleparc.mobile

import android.content.Context
import java.net.URI
import java.net.URLDecoder
import java.util.UUID

/** Plain HTTP port of the console: reports, and the fleet view on the local network. */
const val DEFAULT_PORT = 38741
/** HTTPS port of the console: the fleet view (0.3.0 and later) and reports (0.4.0 and later), encrypted. */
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
    /**
     * Reports go over HTTPS once the console's certificate is accepted (console 0.4.0 and later
     * accept them there). [plainReportUrl] is for older consoles and plain HTTP addresses.
     */
    val reportsEncrypted get() = secure && pin.isNotBlank()
    val plainReportUrl get() = if (secure) "http://$host:$DEFAULT_PORT" else "http://$host:$port"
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
 * A pairing link made by the console (Pair a client → Add a phone), opened from its QR code or
 * pasted: `veilleparc://pair?v=1&host=…&port=38741&tls=38742&fp=<64 hex>&code=<code>&name=<name>`.
 * `tls` and `fp` are missing when the console's HTTPS endpoint is off.
 */
data class PairingLink(val host: String, val port: Int, val tlsPort: Int?, val fingerprint: String, val code: String, val name: String) {
    val secure get() = tlsPort != null && fingerprint.isNotEmpty()
    val displayAddress get() = if (secure) "https://$host:$tlsPort" else if (port == DEFAULT_PORT) host else "$host:$port"

    /**
     * Settings for this console: HTTPS with the certificate already pinned (the fingerprint came
     * with the code, from the console's own screen). The pairing code is kept for the same host.
     */
    fun applyTo(previous: ServerSettings) = ServerSettings(
        host = host,
        port = if (secure) tlsPort!! else port,
        viewerCode = code,
        pairingCode = if (previous.host.equals(host, ignoreCase = true)) previous.pairingCode else "",
        secure = secure,
        pin = fingerprint,
    )
}

/** Reads a pairing link; null when it is not one, or when a value is missing or invalid. */
fun parsePairingLink(text: String): PairingLink? {
    val uri = runCatching { URI(text.trim()) }.getOrNull() ?: return null
    if (!uri.scheme.equals("veilleparc", ignoreCase = true) || !uri.host.equals("pair", ignoreCase = true)) return null
    val values = (uri.rawQuery ?: return null).split('&').mapNotNull { pair ->
        val (key, value) = pair.split('=', limit = 2).takeIf { it.size == 2 } ?: return@mapNotNull null
        runCatching { key to URLDecoder.decode(value, "UTF-8") }.getOrNull()
    }.toMap()
    if (values["v"] != "1") return null
    val host = values["host"]?.let { parseAddress(it) }?.takeIf { it.port == DEFAULT_PORT && !it.secure }?.host ?: return null
    val port = values["port"]?.toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
    val tlsPort = values["tls"]?.let { value -> value.toIntOrNull()?.takeIf { it in 1..65535 } ?: return null }
    val hex = values["fp"].orEmpty()
    if (hex.isNotEmpty() && !(hex.length == 64 && hex.all { it.isDigit() || it.uppercaseChar() in 'A'..'F' })) return null
    if ((tlsPort == null) != hex.isEmpty()) return null
    val code = values["code"]?.takeIf { it.length in 16..128 && it.all { c -> c.isLetterOrDigit() } } ?: return null
    val name = values["name"].orEmpty().filter { !it.isISOControl() }.take(40)
    val fingerprint = hex.uppercase().chunked(2).joinToString(":")
    return PairingLink(host, port, tlsPort, fingerprint, code, name)
}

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
    /** [encrypted]: sent over HTTPS to the pinned console. */
    data class Ok(val at: Long, val encrypted: Boolean) : SendStatus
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

    /** [result] holds whether the report went over HTTPS. */
    fun recordSend(result: Result<Boolean>) {
        val now = System.currentTimeMillis() / 1000
        val value = result.fold(
            onSuccess = { encrypted -> "ok|$now|${if (encrypted) "https" else "http"}" },
            onFailure = { "error|$now|${(it as? ApiError ?: ApiError.Network(it.message ?: "")).encode()}" },
        )
        prefs.edit().putString("lastSend", value).apply()
    }

    fun lastSend(): SendStatus {
        val parts = prefs.getString("lastSend", null)?.split('|', limit = 3) ?: return SendStatus.Never
        val at = parts.getOrNull(1)?.toLongOrNull() ?: return SendStatus.Never
        return when (parts[0]) {
            "ok" -> SendStatus.Ok(at, parts.getOrNull(2) == "https")
            "error" -> SendStatus.Failed(at, ApiError.decode(parts.getOrElse(2) { "" }))
            else -> SendStatus.Never
        }
    }

    fun clearLastSend() { prefs.edit().remove("lastSend").apply() }
}
