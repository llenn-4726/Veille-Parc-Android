package com.veilleparc.mobile

import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.BeforeClass
import org.junit.Test
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import java.util.Date
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import kotlin.concurrent.thread

/**
 * HTTPS with certificate pinning, against a local TLS server that presents a self-signed
 * ECDSA certificate like the console's. The certificate is created for each test run.
 */
class PinningTest {
    companion object {
        private lateinit var certificate: X509Certificate
        private lateinit var server: SSLServerSocket
        private val requests = mutableListOf<String>()

        @BeforeClass @JvmStatic
        fun startServer() {
            val keys = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
            val name = X500Name("CN=veille-parc")
            val now = System.currentTimeMillis()
            val holder = JcaX509v3CertificateBuilder(name, BigInteger.ONE, Date(now - 60_000), Date(now + 86_400_000), name, keys.public)
                .build(JcaContentSignerBuilder("SHA256withECDSA").build(keys.private))
            certificate = JcaX509CertificateConverter().getCertificate(holder)

            val store = KeyStore.getInstance("PKCS12").apply { load(null, null); setKeyEntry("console", keys.private, CharArray(0), arrayOf(certificate)) }
            val keyManagers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(store, CharArray(0)) }.keyManagers
            val context = SSLContext.getInstance("TLS").apply { init(keyManagers, null, null) }
            server = context.serverSocketFactory.createServerSocket(0, 10, java.net.InetAddress.getLoopbackAddress()) as SSLServerSocket
            thread(isDaemon = true) {
                while (!server.isClosed) {
                    val socket = runCatching { server.accept() }.getOrNull() ?: break
                    runCatching {
                        socket.use {
                            val head = StringBuilder()
                            val input = it.getInputStream()
                            while (!head.endsWith("\r\n\r\n")) { val byte = input.read(); if (byte < 0) break; head.append(byte.toChar()) }
                            // Read the body too: closing with unread data would reset the connection.
                            val length = Regex("Content-Length: (\\d+)", RegexOption.IGNORE_CASE).find(head)?.groupValues?.get(1)?.toInt() ?: 0
                            repeat(length) { input.read() }
                            synchronized(requests) { requests += head.toString() }
                            val body = """{"generatedAt":1,"appVersion":"0.3.0","offlineAfterSecs":15,"admin":{"hostName":"admin-pc","network":{"connected":true,"interfaces":[]},"disks":[]},"clients":[],"incidents":[]}"""
                            it.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body".toByteArray())
                        }
                    }
                }
            }
        }

        @AfterClass @JvmStatic
        fun stopServer() { server.close() }
    }

    private fun settings(pin: String) = ServerSettings("127.0.0.1", server.localPort, viewerCode = "phone-code", secure = true, pin = pin)

    @Test
    fun theFirstConnectionAsksToCheckTheFingerprint() {
        try {
            Api.fetchOverview(settings(pin = ""))
            fail("an unknown certificate must not be trusted")
        } catch (error: ApiError.NewCertificate) {
            assertEquals(Pinning.fingerprint(certificate.encoded), error.fingerprint)
        }
    }

    @Test
    fun thePinnedCertificateIsAccepted() {
        val overview = Api.fetchOverview(settings(pin = Pinning.fingerprint(certificate.encoded)))
        assertEquals("admin-pc", overview.admin.metrics.hostName)
        assertTrue(synchronized(requests) { requests.any { it.contains("Authorization: Bearer phone-code") } })
    }

    @Test
    fun aDifferentCertificateIsRefused() {
        val other = "00:".repeat(31) + "00"
        try {
            Api.fetchOverview(settings(pin = other))
            fail("a certificate other than the pinned one must be refused")
        } catch (error: ApiError.CertificateChanged) {
            assertEquals(Pinning.fingerprint(certificate.encoded), error.fingerprint)
        }
    }

    @Test
    fun fingerprintsCompareLikeTheConsoleShowsThem() {
        val fingerprint = Pinning.fingerprint(certificate.encoded)
        assertEquals(95, fingerprint.length)
        assertTrue(fingerprint.matches(Regex("([0-9A-F]{2}:){31}[0-9A-F]{2}")))
        assertTrue(Pinning.matches(fingerprint.lowercase().replace(":", " "), fingerprint))
        assertFalse(Pinning.matches("", fingerprint))
        assertFalse(Pinning.matches(fingerprint.take(40), fingerprint))
        assertEquals(4, Pinning.display(fingerprint).lines().size)
        assertEquals(fingerprint, Pinning.display(fingerprint).replace("\n", ":"))
    }

    @Test
    fun theTrustManagerRemembersWhatItWasShown() {
        val trust = PinnedTrustManager("")
        try { trust.checkServerTrusted(arrayOf(certificate), "ECDHE_ECDSA"); fail() } catch (_: CertificateException) {}
        assertEquals(Pinning.fingerprint(certificate.encoded), trust.presented)
        PinnedTrustManager(Pinning.fingerprint(certificate.encoded)).checkServerTrusted(arrayOf(certificate), "ECDHE_ECDSA")
    }

    @Test
    fun reportsGoOverHttpsToThePinnedConsole() {
        val pinned = settings(Pinning.fingerprint(certificate.encoded)).copy(pairingCode = "pairing-code")
        val before = synchronized(requests) { requests.size }
        val report = Api.reportJson("phone-1", Api.parseMetrics(org.json.JSONObject("""{"hostName":"phone"}""")), "1.2.0")
        assertTrue(Api.sendReport(pinned, report))
        val request = synchronized(requests) { requests.drop(before).single() }
        assertTrue(request.startsWith("POST /api/report "))
        assertTrue(request.contains("Authorization: Bearer pairing-code"))
    }
}
