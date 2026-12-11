package com.veilleparc.mobile

import android.app.ActivityManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.SystemClock
import android.provider.Settings
import java.net.Inet4Address

/**
 * This phone's measurements, in the console's report format.
 * Android does not let apps read the CPU usage (/proc/stat is blocked since Android 8),
 * so cpuPercent is always 0 and the console shows the battery instead.
 */
object PhoneMetrics {

    fun deviceName(context: Context): String {
        val named = Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)
        if (!named.isNullOrBlank()) return named
        val maker = Build.MANUFACTURER.replaceFirstChar { it.uppercase() }
        return if (Build.MODEL.startsWith(maker, ignoreCase = true)) Build.MODEL else "$maker ${Build.MODEL}"
    }

    /** Host name without spaces + random suffix, like the computer clients ("Pixel-8-1a2b3c4d"). */
    fun deviceId(context: Context, store: SettingsStore): String {
        val base = deviceName(context).replace(Regex("\\s+"), "-").filter { it.isLetterOrDigit() || it == '-' || it == '_' }.take(100).ifEmpty { "android" }
        return "$base-${store.deviceSuffix()}"
    }

    fun collect(context: Context): Metrics {
        val activityManager = context.getSystemService(ActivityManager::class.java)
        val memory = ActivityManager.MemoryInfo().also { activityManager.getMemoryInfo(it) }
        val ramUsed = (memory.totalMem - memory.availMem).coerceAtLeast(0)

        val stat = StatFs(Environment.getDataDirectory().path)
        val storageTotal = stat.totalBytes
        val storageUsed = (storageTotal - stat.availableBytes).coerceAtLeast(0)

        val battery = context.getSystemService(BatteryManager::class.java)
        val batteryPercent = battery?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf { it in 0..100 }

        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val network = connectivity.activeNetwork
        val capabilities = network?.let { connectivity.getNetworkCapabilities(it) }
        val link = network?.let { connectivity.getLinkProperties(it) }
        val interfaces = link?.linkAddresses.orEmpty()
            .filter { it.address is Inet4Address && !it.address.isLoopbackAddress }
            .map { NetAddress(link?.interfaceName ?: "wlan0", it.address.hostAddress ?: "", prefixToNetmask(it.prefixLength), "Unavailable") }

        return Metrics(
            hostName = deviceName(context),
            osName = "Android ${Build.VERSION.RELEASE}",
            cpuPercent = 0,
            cpuCount = Runtime.getRuntime().availableProcessors(),
            ramTotalBytes = memory.totalMem,
            ramUsedBytes = ramUsed,
            ramPercent = percent(ramUsed, memory.totalMem),
            uptimeSeconds = SystemClock.elapsedRealtime() / 1000,
            disks = listOf(Disk("Internal storage", "/data", storageTotal, storageUsed, percent(storageUsed, storageTotal))),
            connected = capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true,
            interfaces = interfaces,
            deviceKind = "phone",
            batteryPercent = batteryPercent,
            batteryCharging = battery?.isCharging,
        )
    }
}

fun percent(used: Long, total: Long): Int =
    if (total <= 0) 0 else ((used.toDouble() / total) * 100).let { Math.round(it).toInt() }.coerceIn(0, 100)

fun prefixToNetmask(prefix: Int): String {
    val bits = if (prefix <= 0) 0L else (0xFFFFFFFFL shl (32 - prefix.coerceAtMost(32))) and 0xFFFFFFFFL
    return listOf(24, 16, 8, 0).joinToString(".") { ((bits shr it) and 0xFF).toString() }
}
