package vn.atbm.park.core.network

import android.content.Context
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * TrustManager CHỈ tin CA nội bộ của dự án (đóng gói trong res/raw/park_ca.pem).
 * Hệ quả: CA hệ thống hay CA do người dùng cài (công cụ MITM) đều không được chấp nhận cho API
 * → tương đương pin ở mức CA (skill tls-pinning, mitm-prevention). Hostname vẫn được OkHttp kiểm tra.
 */
internal object ParkTrust {
    private fun loadCa(context: Context): X509Certificate =
        context.resources.openRawResource(R.raw.park_ca).use {
            CertificateFactory.getInstance("X.509").generateCertificate(it) as X509Certificate
        }

    fun create(context: Context): Pair<SSLSocketFactory, X509TrustManager> {
        val ca = loadCa(context)
        val keyStore = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, null)
            setCertificateEntry("park_ca", ca)
        }
        val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply {
            init(keyStore)
        }
        val trustManager = tmf.trustManagers.filterIsInstance<X509TrustManager>().single()
        val sslContext = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trustManager), null) }
        return sslContext.socketFactory to trustManager
    }

    /** Dấu vân tay SHA-256 (64 ký tự hex thường) của chứng chỉ Root CA đóng gói trong APK. */
    fun caSha256(context: Context): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(loadCa(context).encoded)
        return digest.joinToString("") { "%02x".format(it) }
    }
}
