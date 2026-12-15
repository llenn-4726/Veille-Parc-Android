package com.veilleparc.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
         "incidents":[{"key":"k","kind":"performance","deviceId":"pc-2","hostName":"salle-b-07","metric":"cpu","value":91.5,"threshold":85,"unit":"%","startedAt":700}],
         "profiles":{"local":{"group":"Admin office","owner":"IT"},"pc-2":{"group":" Room B ","owner":""}},
         "maintenance":{"pc-2":{"hostName":"salle-b-07","startedAt":900,"until":null,"reason":"new disk","startedBy":"admin"}},
         "agentBaseline":{"linux":"0.3.0","windows":"0.4.0","android":"1.1.0"}}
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
        assertEquals("Admin office", overview.admin.location)
        assertEquals("Room B", pc.location)
        assertTrue(pc.inMaintenance)
        assertEquals("", phone.location)
        assertFalse(phone.inMaintenance)
    }

    @Test
    fun olderConsolesWithoutProfilesStillParse() {
        val older = org.json.JSONObject(sample).apply { remove("profiles"); remove("maintenance"); remove("agentBaseline") }
        val overview = Api.parseOverview(older.toString())
        assertEquals("", overview.admin.location)
        assertFalse(overview.clients[1].inMaintenance)
    }

    @Test
    fun reportRoundTripKeepsPhoneFields() {
        val metrics = Api.parseOverview(sample).clients[0].metrics
        val report = Api.reportJson("Pixel-8-1a2b3c4d", metrics, "1.1.0")
        assertEquals("Pixel-8-1a2b3c4d", report.getString("deviceId"))
        assertEquals("android", report.getJSONObject("metrics").getString("agentKind"))
        assertEquals("1.1.0", report.getJSONObject("metrics").getString("agentVersion"))
        val again = Api.parseMetrics(report.getJSONObject("metrics"))
        assertEquals(metrics, again)
    }

    @Test
    fun computersDoNotSendPhoneFields() {
        val metrics = Api.parseOverview(sample).admin.metrics
        val body = Api.reportJson("pc", metrics).getJSONObject("metrics")
        assertFalse(body.has("batteryPercent"))
        assertFalse(body.has("deviceKind"))
        assertFalse(body.has("agentKind"))
    }

    @Test
    fun forbiddenAnswersNameTheirReason() {
        assertEquals(ApiError.Disabled, Api.forbidden("""{"error":"disabled"}"""))
        assertEquals(ApiError.LanOnly, Api.forbidden("""{"error":"lan-only"}"""))
        assertEquals(ApiError.HttpsRequired, Api.forbidden("""{"error":"https-required"}"""))
        assertEquals(ApiError.Disabled, Api.forbidden(null))
        assertEquals(ApiError.Disabled, Api.forbidden("Forbidden"))
    }

    @Test
    fun addressesAreParsed() {
        assertEquals(ParsedAddress("192.168.1.20", 38741, false), parseAddress("192.168.1.20"))
        assertEquals(ParsedAddress("192.168.1.20", 38741, false), parseAddress(" 192.168.1.20:38741 "))
        assertEquals(ParsedAddress("192.168.1.20", 8080, false), parseAddress("http://192.168.1.20:8080/"))
        assertEquals(ParsedAddress("admin-pc.local", 38741, false), parseAddress("admin-pc.local"))
        assertEquals(ParsedAddress("192.168.1.20", 38742, true), parseAddress("https://192.168.1.20:38742"))
        assertEquals(ParsedAddress("192.168.1.20", 38742, true), parseAddress("HTTPS://192.168.1.20"))
        assertEquals(ParsedAddress("192.168.1.20", 38742, true), parseAddress("192.168.1.20:38742"))
        assertEquals(ParsedAddress("vpn.example.org", 443, true), parseAddress("https://vpn.example.org:443/"))
        assertNull(parseAddress("https://"))
        assertNull(parseAddress(""))
        assertNull(parseAddress("192.168.1.300"))
        assertNull(parseAddress("192.168.1.20:0"))
        assertNull(parseAddress("192.168.1"))
        assertNull(parseAddress("bad host"))
    }

    @Test
    fun pinnedHttpsSettingsEncryptReports() {
        val secure = ServerSettings("192.168.1.20", 38742, "v", "p", secure = true, pin = "AB")
        assertEquals("https://192.168.1.20:38742", secure.baseUrl)
        assertTrue(secure.reportsEncrypted)
        assertFalse("nothing is encrypted before the certificate is trusted", secure.copy(pin = "").reportsEncrypted)
        assertEquals("http://192.168.1.20:38741", secure.plainReportUrl)
        assertEquals("https://192.168.1.20:38742", secure.displayAddress)
        assertEquals("192.168.1.20", secure.reportAddress)
        val plain = ServerSettings("192.168.1.20", 38741, "v", "p")
        assertEquals("http://192.168.1.20:38741", plain.baseUrl)
        assertEquals(plain.baseUrl, plain.plainReportUrl)
        assertFalse(plain.reportsEncrypted)
        assertTrue(secure.sameEndpoint(secure.copy(viewerCode = "other", pin = "")))
        assertFalse(secure.sameEndpoint(secure.copy(host = "192.168.1.21")))
        assertFalse(secure.sameEndpoint(plain.copy(port = 38742)))
    }

    @Test
    fun expiredCodesAreToldApart() {
        assertEquals(ApiError.Expired, Api.unauthorized("""{"error":"expired"}"""))
        assertEquals(ApiError.Unauthorized, Api.unauthorized("""{"error":"unauthorized"}"""))
        assertEquals(ApiError.Unauthorized, Api.unauthorized("Unauthorized"))
        assertEquals(ApiError.Unauthorized, Api.unauthorized(null))
    }

    private val fingerprintHex = "3A9FC2710B5ED418" + "00112233445566778899AABBCCDDEEFF" + "0123456789ABCDEF"

    @Test
    fun pairingLinksFromTheConsoleAreRead() {
        val link = parsePairingLink("veilleparc://pair?v=1&host=192.168.1.20&port=38741&tls=38742&fp=${fingerprintHex.lowercase()}&code=0123456789abcdef0123456789abcdef01234567&name=Pixel%20de%20L%C3%A9a")
        assertNotNull(link)
        link!!
        assertEquals("192.168.1.20", link.host)
        assertEquals(38742, link.tlsPort)
        assertEquals("Pixel de Léa", link.name)
        assertEquals(fingerprintHex.chunked(2).joinToString(":"), link.fingerprint)
        assertTrue(link.secure)
        assertEquals("https://192.168.1.20:38742", link.displayAddress)
        val previous = ServerSettings("192.168.1.20", 38741, "old", "pairing")
        val applied = link.applyTo(previous)
        assertEquals(ServerSettings("192.168.1.20", 38742, "0123456789abcdef0123456789abcdef01234567", "pairing", secure = true, pin = link.fingerprint), applied)
        assertTrue("the certificate is pinned at once", applied.reportsEncrypted)
        assertEquals("", link.applyTo(previous.copy(host = "10.0.0.5")).pairingCode)
    }

    @Test
    fun pairingLinksWithoutHttpsStayPlain() {
        val link = parsePairingLink("veilleparc://pair?v=1&host=admin-pc.local&port=38741&code=0123456789abcdef0123&name=")!!
        assertFalse(link.secure)
        assertEquals(ServerSettings("admin-pc.local", 38741, "0123456789abcdef0123", ""), link.applyTo(ServerSettings()))
    }

    @Test
    fun badPairingLinksAreRefused() {
        val good = "veilleparc://pair?v=1&host=192.168.1.20&port=38741&tls=38742&fp=$fingerprintHex&code=0123456789abcdef0123"
        assertNotNull(parsePairingLink(good))
        assertNull(parsePairingLink(good.replace("veilleparc://", "https://")))
        assertNull(parsePairingLink(good.replace("v=1", "v=2")))
        assertNull(parsePairingLink(good.replace("fp=3A", "fp=ZZ")))
        assertNull(parsePairingLink(good.replace("&tls=38742", "")))
        assertNull(parsePairingLink(good.replace("host=192.168.1.20", "host=https://evil.example:443")))
        assertNull(parsePairingLink(good.replace("code=0123456789abcdef0123", "code=short")))
        assertNull(parsePairingLink(good.replace("code=0123456789abcdef0123", "code=0123456789abcdef0123%0A")))
        assertNull(parsePairingLink(""))
        assertNull(parsePairingLink("not a link"))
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
        listOf(ApiError.Disabled, ApiError.LanOnly, ApiError.HttpsRequired, ApiError.NewCertificate("AB:CD"), ApiError.CertificateChanged("EF:01"),
            ApiError.Unauthorized, ApiError.Expired, ApiError.EncryptedReportsOnly, ApiError.Timeout, ApiError.BadData, ApiError.Http(404), ApiError.Network("refused"))
            .forEach { assertEquals(it, ApiError.decode(it.encode())) }
    }

    @Test
    fun percentIsBounded() {
        assertEquals(0, percent(5, 0))
        assertEquals(50, percent(5, 10))
        assertEquals(100, percent(20, 10))
    }
}
