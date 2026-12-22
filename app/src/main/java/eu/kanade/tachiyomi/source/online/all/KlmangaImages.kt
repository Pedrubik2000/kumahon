package eu.kanade.tachiyomi.source.online.all

import okhttp3.OkHttpClient
import java.security.KeyStore
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

internal fun OkHttpClient.klmangaImages(): OkHttpClient {
    val issuer = requireNotNull(Klmanga::class.java.getResourceAsStream("/klmanga/gcc-r6-alphassl-2025.pem")).use {
        CertificateFactory.getInstance("X.509").generateCertificate(it) as X509Certificate
    }
    val platform = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply {
        init(null as KeyStore?)
    }.trustManagers.filterIsInstance<X509TrustManager>().single()
    val manager = object : X509TrustManager by platform {
        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
            val missing = chain.size == 1 && chain.first().issuerX500Principal == issuer.subjectX500Principal
            platform.checkServerTrusted(if (missing) chain + issuer else chain, authType)
        }
    }
    val context = SSLContext.getInstance("TLS").apply { init(null, arrayOf(manager), null) }
    return newBuilder().sslSocketFactory(context.socketFactory, manager).build()
}
