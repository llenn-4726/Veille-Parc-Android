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

/** Why a request to the console failed; the UI turns each case into a message and a hint. */
sealed class ApiError : Exception() {
    /** 403: phone access is turned off in the console. */
    data object Disabled : ApiError()
    /** 401: the code was refused. */
    data object Unauthorized : ApiError()
    data object Timeout : ApiError()
    data class Network(val detail: String) : ApiError()
    data class Http(val code: Int) : ApiError()
    data object BadData : ApiError()

    fun encode(): String = when (this) {
        Disabled -> "disabled"
        Unauthorized -> "unauthorized"
        Timeout -> "timeout"
        BadData -> "baddata"
        is Http -> "http:$code"
        is Network -> "network:${detail.replace('|', '/')}"
    }

    companion object {
        fun decode(text: String): ApiError = when {
            text == "disabled" -> Disabled
            text == "unauthorized" -> Unauthorized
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
        val body = request(settings, "GET", "/api/mobile/overview", settings.viewerCode, null)
        return try { parseOverview(body) } catch (error: Exception) { throw ApiError.BadData }
    }

    /** `POST /api/report` with the pairing code, the same request as the computer clients. */
    fun sendReport(settings: ServerSettings, report: JSONObject) {
        request(settings, "POST", "/api/report", settings.pairingCode, report.toString())
    }

    private fun request(settings: ServerSettings, method: String, path: String, code: String, body: String?): String {
        val connection = try {
            URL(settings.baseUrl + path).openConnection() as HttpURLConnection
        } catch (error: Exception) {
            throw ApiError.Network(error.message ?: "invalid address")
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
                401 -> throw ApiError.Unauthorized
                403 -> throw ApiError.Disabled
                else -> throw ApiError.Http(status)
            }
        } catch (error: ApiError) {
            throw error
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

    fun parseOverview(text: String): Overview {
        val json = JSONObject(text)
        val admin = json.getJSONObject("admin")
        val generatedAt = json.optLong("generatedAt")
        return Overview(
            generatedAt = generatedAt,
            appVersion = json.optString("appVersion"),
            offlineAfterSecs = json.optLong("offlineAfterSecs", 15),
            admin = Device(id = "admin", metrics = parseMetrics(admin), lastSeen = generatedAt, online = true, sourceIp = "", isAdmin = true),
            clients = json.optJSONArray("clients").objects().map { client ->
                Device(
                    id = client.getString("deviceId"),
                    metrics = parseMetrics(client.getJSONObject("metrics")),
                    lastSeen = client.optLong("lastSeen"),
                    online = client.optBoolean("online"),
                    sourceIp = client.optString("sourceIp"),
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

    /** The report body expected by the console (`POST /api/report`). */
    fun reportJson(deviceId: String, metrics: Metrics): JSONObject {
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
        return JSONObject().put("deviceId", deviceId).put("metrics", body)
    }
}

private fun JSONArray?.objects(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

private fun JSONObject.optStringOrNull(name: String): String? =
    if (has(name) && !isNull(name)) optString(name) else null
