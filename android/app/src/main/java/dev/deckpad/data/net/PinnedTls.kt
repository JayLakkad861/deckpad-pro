package dev.deckpad.data.net

import okhttp3.OkHttpClient
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

fun sha256Hex(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

/** "6fe9935aebe9..." -> "6FE9:935A:EBE9:BF2B:..." (same short form the PC pairing page shows). */
fun prettyFingerprint(hex: String, groups: Int = 8): String =
    hex.uppercase().take(groups * 4).chunked(4).joinToString(":")

/**
 * Trusts exactly one certificate: the PC's self-signed one, identified by its SHA-256
 * fingerprint from the QR code. No certificate authorities are involved.
 *
 * With [pinHex] == null (manual pairing without QR) the first certificate seen is accepted
 * and reported through [onSeen] so it can be pinned from then on (trust on first use).
 */
class PinnedTrustManager(
    private val pinHex: String?,
    private val onSeen: (String) -> Unit = {},
) : X509TrustManager {
    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        throw CertificateException("client certificates are not used")
    }

    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        val leaf = chain?.firstOrNull() ?: throw CertificateException("no server certificate")
        val fp = sha256Hex(leaf.encoded)
        if (pinHex == null) {
            onSeen(fp)
            return
        }
        if (!MessageDigest.isEqual(fp.toByteArray(), pinHex.lowercase().toByteArray())) {
            throw CertificateException("PC certificate does not match the paired fingerprint")
        }
    }

    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
}

object PinnedTls {
    fun client(pinHex: String?, onSeen: (String) -> Unit = {}): OkHttpClient {
        val tm = PinnedTrustManager(pinHex, onSeen)
        val ctx = SSLContext.getInstance("TLS").apply { init(null, arrayOf(tm), null) }
        return OkHttpClient.Builder()
            .sslSocketFactory(ctx.socketFactory, tm)
            // The hostname check is replaced by the fingerprint pin above: the same PC is
            // reached as 127.0.0.1 over USB and by its LAN address over Wi-Fi.
            .hostnameVerifier { _, _ -> true }
            .connectTimeout(2, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .build()
    }
}
