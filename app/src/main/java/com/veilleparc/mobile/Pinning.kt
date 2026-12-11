package com.veilleparc.mobile

import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSession
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.X509TrustManager

/**
 * Certificate pinning for the console's HTTPS endpoint.
 *
 * The console creates its own self-signed certificate, so no certificate authority can vouch
 * for it. Instead the app trusts exactly one certificate, identified by its SHA-256
 * fingerprint: on the first connection the user compares the fingerprint with the one shown
 * in the console (Pair a client → Phone app) and accepts it; afterwards any other certificate
 * is refused, even one signed by a public authority.
 */
object Pinning {
    /** SHA-256 of the DER certificate, as "AB:CD:…" (the format the console shows). */
    fun fingerprint(der: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(der).joinToString(":") { "%02X".format(it) }

    /** Ignores case, spaces and colons, so a fingerprint typed or pasted by hand still matches. */
    fun matches(pin: String, fingerprint: String): Boolean {
        val wanted = normalize(pin)
        return wanted.length == 64 && wanted == normalize(fingerprint)
    }

    private fun normalize(text: String) = text.filter { it.isLetterOrDigit() }.uppercase()

    /** Shown on lines of 8 bytes, which fit a phone screen without wrapping in the middle of a byte. */
    fun display(fingerprint: String): String =
        fingerprint.split(':').chunked(8).joinToString("\n") { it.joinToString(":") }

    class Connection(val socketFactory: SSLSocketFactory, val trust: PinnedTrustManager, val hostnames: HostnameVerifier)

    /** Socket factory and checks for one request, pinned to [pin] (empty: nothing is trusted yet). */
    fun connection(pin: String): Connection {
        val trust = PinnedTrustManager(pin)
        val context = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), SecureRandom()) }
        // The certificate is pinned, so the host name it carries does not matter (the console is
        // reached by IP address). The check below still requires the pinned certificate.
        val hostnames = HostnameVerifier { _: String?, session: SSLSession? ->
            val leaf = runCatching { session?.peerCertificates?.firstOrNull() as? X509Certificate }.getOrNull()
            leaf != null && matches(pin, fingerprint(leaf.encoded))
        }
        return Connection(context.socketFactory, trust, hostnames)
    }
}

/** Accepts only the certificate whose fingerprint is [pin], and remembers what it was shown. */
class PinnedTrustManager(private val pin: String) : X509TrustManager {
    /** Fingerprint of the certificate the server presented, once the handshake has started. */
    @Volatile var presented: String? = null
        private set

    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        val leaf = chain?.firstOrNull() ?: throw CertificateException("No certificate")
        val fingerprint = Pinning.fingerprint(leaf.encoded)
        presented = fingerprint
        if (!Pinning.matches(pin, fingerprint)) throw CertificateException("Certificate not trusted")
    }

    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) =
        throw CertificateException("Client certificates are not used")

    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
}
