package com.veilleparc.mobile

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLException

/** Why a request to the console failed; the UI turns each case into a message and a hint. */
sealed class ApiError : Exception() {
    /** 403: phone access is turned off in the console. */
    data object Disabled : ApiError()
    /** 403: the console only answers phones on its local network or a VPN. */
    data object LanOnly : ApiError()
    /** 403: from outside the local network, the console only answers over HTTPS. */
    data object HttpsRequired : ApiError()
    /** First HTTPS connection: the user must compare and accept this certificate fingerprint. */
    data class NewCertificate(val fingerprint: String) : ApiError()
    /** The console presented another certificate than the one accepted before. */
    data class CertificateChanged(val fingerprint: String) : ApiError()
    /** 401: the code was refused. */
    data object Unauthorized : ApiError()
    /** 401 `{"error":"expired"}`: this phone's code has passed its expiry date (console 0.4.0+). */
    data object Expired : ApiError()
    /** 403 on a report over plain HTTP: the console only accepts encrypted reports. */
    data object EncryptedReportsOnly : ApiError()
    data object Timeout : ApiError()
    data class Network(val detail: String) : ApiError()
    data class Http(val code: Int) : ApiError()
    data object BadData : ApiError()

    fun encode(): String = when (this) {
        Disabled -> "disabled"
        LanOnly -> "lan-only"
        HttpsRequired -> "https-required"
        is NewCertificate -> "new-cert:$fingerprint"
        is CertificateChanged -> "changed-cert:$fingerprint"
        Unauthorized -> "unauthorized"
        Expired -> "expired"
        EncryptedReportsOnly -> "encrypted-only"
        Timeout -> "timeout"
        BadData -> "baddata"
        is Http -> "http:$code"
        is Network -> "network:${detail.replace('|', '/')}"
    }

    companion object {
        fun decode(text: String): ApiError = when {
            text == "disabled" -> Disabled
            text == "lan-only" -> LanOnly
            text == "https-required" -> HttpsRequired
            text.startsWith("new-cert:") -> NewCertificate(text.removePrefix("new-cert:"))
            text.startsWith("changed-cert:") -> CertificateChanged(text.removePrefix("changed-cert:"))
            text == "unauthorized" -> Unauthorized
            text == "expired" -> Expired
            text == "encrypted-only" -> EncryptedReportsOnly
            text == "timeout" -> Timeout
            text == "baddata" -> BadData
            text.startsWith("http:") -> Http(text.removePrefix("http:").toIntOrNull() ?: 0)
            else -> Network(text.removePrefix("network:"))
        }
    }
}

data class Disk(val name: String, val mountPoint: String, val totalBytes: Long, val usedBytes: Long, val percent: Int)
data class NetAddress(val name: String, val ip: String, val netmask: String, val mac: String)

data class Metrics(
    val hostName: String,
    val osName: String,
    val cpuPercent: Int,
    val cpuCount: Int,
    val ramTotalBytes: Long,
    val ramUsedBytes: Long,
    val ramPercent: Int,
    val uptimeSeconds: Long,
    val disks: List<Disk>,
    val connected: Boolean,
    val interfaces: List<NetAddress>,
    val deviceKind: String? = null,
    val batteryPercent: Int? = null,
    val batteryCharging: Boolean? = null,
) {
    val isPhone get() = deviceKind == "phone"
    /** The volume shown on the card: the system one when it can be found, else the largest. */
    val mainDisk: Disk? get() = disks.firstOrNull { it.mountPoint == "/" || it.mountPoint.equals("C:\\", true) || it.mountPoint == "/data" }
        ?: disks.maxByOrNull { it.totalBytes }
}

data class Device(
    val id: String,
    val metrics: Metrics,
    val lastSeen: Long,
    val online: Boolean,
    val sourceIp: String,
    val isAdmin: Boolean = false,
    /** Location or group set in the console's inventory sheet; empty when none. */
    val location: String = "",
    /** In planned maintenance: the console suspends its outage alerts. */
    val inMaintenance: Boolean = false,
)

data class Incident(
    val key: String,
    val deviceId: String,
    val hostName: String,
    val metric: String,
    val value: Double,
    val threshold: Double,
    val unit: String,
    val startedAt: Long,
)

data class Overview(
    val generatedAt: Long,
    val appVersion: String,
    val offlineAfterSecs: Long,
    val admin: Device,
    val clients: List<Device>,
    val incidents: List<Incident>,
) {
    val devices get() = listOf(admin) + clients
}

object Api {
    private const val CONNECT_TIMEOUT_MS = 4000
    private const val READ_TIMEOUT_MS = 8000

    /** `GET /api/mobile/overview` with the phone access code. Blocking: call from a background thread. */
    fun fetchOverview(settings: ServerSettings): Overview {
        val pinning = if (settings.secure) Pinning.connection(settings.pin) else null
        val body = request(settings.baseUrl + "/api/mobile/overview", "GET", settings.viewerCode, null, pinning, settings.pin)
        return try { parseOverview(body) } catch (error: Exception) { throw ApiError.BadData }
    }

    /**
     * `POST /api/report` with the pairing code, the same request as the computer clients. Goes
     * over HTTPS to the pinned console; only a 404 from that console (before 0.4.0, no report
     * endpoint there) makes it fall back to plain HTTP. Returns true when the report was encrypted.
     */
    fun sendReport(settings: ServerSettings, report: JSONObject): Boolean {
        if (settings.reportsEncrypted) {
            try {
                request(settings.baseUrl + "/api/report", "POST", settings.pairingCode, report.toString(), Pinning.connection(settings.pin), settings.pin)
                return true
            } catch (error: ApiError.Http) {
                if (error.code != 404) throw error
            }
        }
        try {
            request(settings.plainReportUrl + "/api/report", "POST", settings.pairingCode, report.toString(), null, "")
        } catch (error: ApiError.Disabled) {
            // A report gets 403 only when the console refuses plain HTTP reports.
            throw ApiError.EncryptedReportsOnly
        }
        return false
    }

    private fun request(url: String, method: String, code: String, body: String?, pinning: Pinning.Connection?, pin: String): String {
        val connection = try {
            URL(url).openConnection() as HttpURLConnection
        } catch (error: Exception) {
            throw ApiError.Network(error.message ?: "invalid address")
        }
        if (connection is HttpsURLConnection && pinning != null) {
            connection.sslSocketFactory = pinning.socketFactory
            connection.hostnameVerifier = pinning.hostnames
        }
        try {
            connection.requestMethod = method
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.useCaches = false
            connection.setRequestProperty("Authorization", "Bearer $code")
            connection.setRequestProperty("Accept", "application/json")
            if (body != null) {
                val bytes = body.toByteArray(Charsets.UTF_8)
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.setFixedLengthStreamingMode(bytes.size)
                connection.outputStream.use { it.write(bytes) }
            }
            val status = connection.responseCode
            when (status) {
                200 -> return connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                401 -> throw unauthorized(connection.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() })
                403 -> throw forbidden(connection.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() })
                else -> throw ApiError.Http(status)
            }
        } catch (error: ApiError) {
            throw error
        } catch (error: SSLException) {
            // The trust manager saw the certificate: either it is new, or it is not the pinned one.
            val presented = pinning?.trust?.presented
            throw when {
                presented == null -> ApiError.Network(error.message ?: "TLS error")
                Pinning.matches(pin, presented) -> ApiError.Network(error.message ?: "TLS error")
                pin.isBlank() -> ApiError.NewCertificate(presented)
                else -> ApiError.CertificateChanged(presented)
            }
        } catch (error: SocketTimeoutException) {
            throw ApiError.Timeout
        } catch (error: ConnectException) {
            throw ApiError.Network(error.message ?: "connection refused")
        } catch (error: NoRouteToHostException) {
            throw ApiError.Network(error.message ?: "no route to host")
        } catch (error: UnknownHostException) {
            throw ApiError.Network(error.message ?: "unknown host")
        } catch (error: IOException) {
            throw ApiError.Network(error.message ?: "network error")
        } finally {
            connection.disconnect()
        }
    }

    /** A 401 body says `expired` when this phone's code has passed its date (console 0.4.0+). */
    fun unauthorized(body: String?): ApiError =
        if (runCatching { JSONObject(body ?: "").optString("error") }.getOrDefault("") == "expired") ApiError.Expired else ApiError.Unauthorized

    /** A 403 body names the reason: `disabled`, `lan-only` or `https-required` (console 0.3.0+). */
    fun forbidden(body: String?): ApiError =
        when (runCatching { JSONObject(body ?: "").optString("error") }.getOrDefault("")) {
            "lan-only" -> ApiError.LanOnly
            "https-required" -> ApiError.HttpsRequired
            else -> ApiError.Disabled
        }

    fun parseOverview(text: String): Overview {
        val json = JSONObject(text)
        val admin = json.getJSONObject("admin")
        val generatedAt = json.optLong("generatedAt")
        // Console 0.3.0 and later: inventory sheets ("local" is the admin computer) and maintenance windows.
        val profiles = json.optJSONObject("profiles")
        fun location(id: String) = profiles?.optJSONObject(id)?.optString("group").orEmpty().trim()
        val maintenance = json.optJSONObject("maintenance")?.keys()?.asSequence()?.toSet().orEmpty()
        return Overview(
            generatedAt = generatedAt,
            appVersion = json.optString("appVersion"),
            offlineAfterSecs = json.optLong("offlineAfterSecs", 15),
            admin = Device(id = "admin", metrics = parseMetrics(admin), lastSeen = generatedAt, online = true, sourceIp = "", isAdmin = true, location = location("local")),
            clients = json.optJSONArray("clients").objects().map { client ->
                Device(
                    id = client.getString("deviceId"),
                    metrics = parseMetrics(client.getJSONObject("metrics")),
                    lastSeen = client.optLong("lastSeen"),
                    online = client.optBoolean("online"),
                    sourceIp = client.optString("sourceIp"),
                    location = location(client.getString("deviceId")),
                    inMaintenance = client.getString("deviceId") in maintenance,
                )
            },
            incidents = json.optJSONArray("incidents").objects().map { incident ->
                Incident(
                    key = incident.optString("key"),
                    deviceId = incident.optString("deviceId"),
                    hostName = incident.optString("hostName"),
                    metric = incident.optString("metric"),
                    value = incident.optDouble("value", 0.0),
                    threshold = incident.optDouble("threshold", 0.0),
                    unit = incident.optString("unit"),
                    startedAt = incident.optLong("startedAt"),
                )
            },
        )
    }

    fun parseMetrics(json: JSONObject): Metrics {
        val network = json.optJSONObject("network")
        return Metrics(
            hostName = json.optString("hostName", "?"),
            osName = json.optString("osName"),
            cpuPercent = json.optInt("cpuPercent"),
            cpuCount = json.optInt("cpuCount"),
            ramTotalBytes = json.optLong("ramTotalBytes"),
            ramUsedBytes = json.optLong("ramUsedBytes"),
            ramPercent = json.optInt("ramPercent"),
            uptimeSeconds = json.optLong("uptimeSeconds"),
            disks = json.optJSONArray("disks").objects().map { disk ->
                Disk(disk.optString("name"), disk.optString("mountPoint"), disk.optLong("totalBytes"), disk.optLong("usedBytes"), disk.optInt("percent"))
            },
            connected = network?.optBoolean("connected") ?: false,
            interfaces = network?.optJSONArray("interfaces").objects().map { address ->
                NetAddress(address.optString("name"), address.optString("ip"), address.optString("netmask"), address.optString("mac"))
            },
            deviceKind = json.optStringOrNull("deviceKind"),
            batteryPercent = if (json.has("batteryPercent") && !json.isNull("batteryPercent")) json.optInt("batteryPercent") else null,
            batteryCharging = if (json.has("batteryCharging") && !json.isNull("batteryCharging")) json.optBoolean("batteryCharging") else null,
        )
    }

    /**
     * The report body expected by the console (`POST /api/report`). [agentVersion] is this app's
     * version: with `agentKind` it lets the console flag outdated apps (older consoles ignore both).
     */
    fun reportJson(deviceId: String, metrics: Metrics, agentVersion: String? = null): JSONObject {
        val disks = JSONArray()
        metrics.disks.forEach { disk ->
            disks.put(JSONObject().put("name", disk.name).put("mountPoint", disk.mountPoint).put("totalBytes", disk.totalBytes).put("usedBytes", disk.usedBytes).put("percent", disk.percent))
        }
        val interfaces = JSONArray()
        metrics.interfaces.forEach { address ->
            interfaces.put(JSONObject().put("name", address.name).put("ip", address.ip).put("netmask", address.netmask).put("mac", address.mac))
        }
        val body = JSONObject()
            .put("hostName", metrics.hostName)
            .put("osName", metrics.osName)
            .put("cpuPercent", metrics.cpuPercent)
            .put("cpuCount", metrics.cpuCount)
            .put("ramTotalBytes", metrics.ramTotalBytes)
            .put("ramUsedBytes", metrics.ramUsedBytes)
            .put("ramPercent", metrics.ramPercent)
            .put("uptimeSeconds", metrics.uptimeSeconds)
            .put("disks", disks)
            .put("network", JSONObject().put("connected", metrics.connected).put("interfaces", interfaces))
        metrics.deviceKind?.let { body.put("deviceKind", it) }
        metrics.batteryPercent?.let { body.put("batteryPercent", it) }
        metrics.batteryCharging?.let { body.put("batteryCharging", it) }
        if (agentVersion != null) body.put("agentKind", "android").put("agentVersion", agentVersion)
        return JSONObject().put("deviceId", deviceId).put("metrics", body)
    }
}

private fun JSONArray?.objects(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

private fun JSONObject.optStringOrNull(name: String): String? =
    if (has(name) && !isNull(name)) optString(name) else null
