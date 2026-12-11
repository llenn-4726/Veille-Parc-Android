package com.veilleparc.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ApiTest {
    // Shape returned by the console's GET /api/mobile/overview.
    private val sample = """
        {"generatedAt":1000,"appVersion":"0.2.0","offlineAfterSecs":15,
         "admin":{"hostName":"admin-pc","osName":"Linux","cpuPercent":23,"cpuCount":8,"ramTotalBytes":16000,"ramUsedBytes":8000,
                  "ramPercent":50,"uptimeSeconds":3600,"disks":[{"name":"nvme","mountPoint":"/","totalBytes":500,"usedBytes":250,"percent":50}],
                  "network":{"connected":true,"interfaces":[{"name":"enp3s0","ip":"192.168.1.20","netmask":"255.255.255.0","mac":"aa"}]}},
         "clients":[
           {"deviceId":"pixel-1","lastSeen":996,"online":true,"sourceIp":"192.168.1.57",
            "metrics":{"hostName":"Pixel 8","osName":"Android 15","cpuPercent":0,"cpuCount":8,"ramTotalBytes":8000,"ramUsedBytes":4000,
                       "ramPercent":50,"uptimeSeconds":60,"disks":[],"network":{"connected":true,"interfaces":[]},
                       "deviceKind":"phone","batteryPercent":76,"batteryCharging":true}},
           {"deviceId":"pc-2","lastSeen":100,"online":false,"sourceIp":"192.168.1.40",
            "metrics":{"hostName":"salle-b-07","osName":"Windows 11","cpuPercent":12,"cpuCount":4,"ramTotalBytes":1,"ramUsedBytes":1,
                       "ramPercent":100,"uptimeSeconds":1,"disks":[{"name":"","mountPoint":"C:\\","totalBytes":10,"usedBytes":9,"percent":90}],
                       "network":{"connected":false,"interfaces":[]}}}],
         "incidents":[{"key":"k","kind":"performance","deviceId":"pc-2","hostName":"salle-b-07","metric":"cpu","value":91.5,"threshold":85,"unit":"%","startedAt":700}]}
    """.trimIndent()

    @Test
    fun parsesTheConsoleOverview() {
        val overview = Api.parseOverview(sample)
        assertEquals(3, overview.devices.size)
        assertTrue(overview.admin.isAdmin)
        assertEquals("admin-pc", overview.admin.metrics.hostName)
        val phone = overview.clients[0]
        assertTrue(phone.metrics.isPhone)
        assertEquals(76, phone.metrics.batteryPercent)
        assertEquals(true, phone.metrics.batteryCharging)
        val pc = overview.clients[1]
        assertFalse(pc.online)
        assertNull(pc.metrics.batteryPercent)
        assertEquals("C:\\", pc.metrics.mainDisk?.mountPoint)
        assertEquals(91.5, overview.incidents.single().value, 0.0)
    }

    @Test
    fun reportRoundTripKeepsPhoneFields() {
        val metrics = Api.parseOverview(sample).clients[0].metrics
        val report = Api.reportJson("Pixel-8-1a2b3c4d", metrics)
        assertEquals("Pixel-8-1a2b3c4d", report.getString("deviceId"))
        val again = Api.parseMetrics(report.getJSONObject("metrics"))
        assertEquals(metrics, again)
    }

    @Test
    fun computersDoNotSendPhoneFields() {
        val metrics = Api.parseOverview(sample).admin.metrics
        val body = Api.reportJson("pc", metrics).getJSONObject("metrics")
        assertFalse(body.has("batteryPercent"))
        assertFalse(body.has("deviceKind"))
    }

    @Test
    fun addressesAreParsed() {
        assertEquals("192.168.1.20" to 38741, parseAddress("192.168.1.20"))
        assertEquals("192.168.1.20" to 38741, parseAddress(" 192.168.1.20:38741 "))
        assertEquals("192.168.1.20" to 8080, parseAddress("http://192.168.1.20:8080/"))
        assertEquals("admin-pc.local" to 38741, parseAddress("admin-pc.local"))
        assertNull(parseAddress(""))
        assertNull(parseAddress("192.168.1.300"))
        assertNull(parseAddress("192.168.1.20:0"))
        assertNull(parseAddress("192.168.1"))
        assertNull(parseAddress("bad host"))
    }

    @Test
    fun netmaskFromPrefix() {
        assertEquals("255.255.255.0", prefixToNetmask(24))
        assertEquals("255.255.240.0", prefixToNetmask(20))
        assertEquals("0.0.0.0", prefixToNetmask(0))
        assertEquals("255.255.255.255", prefixToNetmask(32))
    }

    @Test
    fun errorsSurviveStorage() {
        listOf(ApiError.Disabled, ApiError.Unauthorized, ApiError.Timeout, ApiError.BadData, ApiError.Http(404), ApiError.Network("refused"))
            .forEach { assertEquals(it, ApiError.decode(it.encode())) }
    }

    @Test
    fun percentIsBounded() {
        assertEquals(0, percent(5, 0))
        assertEquals(50, percent(5, 10))
        assertEquals(100, percent(20, 10))
    }
}
