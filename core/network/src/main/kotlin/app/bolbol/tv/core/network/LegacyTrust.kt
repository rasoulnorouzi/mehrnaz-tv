package app.bolbol.tv.core.network

import android.content.Context
import android.os.Build
import okhttp3.OkHttpClient
import java.io.InputStream
import java.security.KeyStore
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * Old Android boxes never got the root certificates most sites use today (Let's Encrypt's ISRG roots, Google Trust
 * Services), so every HTTPS call fails there. On those versions the client also accepts the four public roots in
 * `res/raw`; checking stays fully on. Newer Android has them and keeps the platform default.
 */
internal object LegacyTrust {

    /** Android 8.0 is the first version where every device we target ships ISRG Root X1. */
    private const val FIRST_API_WITH_CURRENT_ROOTS = Build.VERSION_CODES.O

    private val ROOTS = intArrayOf(R.raw.isrg_root_x1, R.raw.isrg_root_x2, R.raw.gts_root_r1, R.raw.gts_root_r4)

    fun apply(context: Context, builder: OkHttpClient.Builder) {
        if (Build.VERSION.SDK_INT >= FIRST_API_WITH_CURRENT_ROOTS) return
        val extra = trustManagerFor(ROOTS.map { id -> context.resources.openRawResource(id) })
        val trust = FallbackTrustManager(platform = trustManager(null), extra = extra)
        val ssl = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), null) }
        builder.sslSocketFactory(ssl.socketFactory, trust)
    }

    /** A trust manager that accepts exactly the given PEM/DER roots; closes the streams. */
    fun trustManagerFor(roots: List<InputStream>): X509TrustManager {
        val certificates = CertificateFactory.getInstance("X.509")
        val store = KeyStore.getInstance(KeyStore.getDefaultType()).apply { load(null, null) }
        roots.forEachIndexed { i, input ->
            store.setCertificateEntry("root$i", input.use(certificates::generateCertificate))
        }
        return trustManager(store)
    }

    /** null = the device's own root certificates. */
    private fun trustManager(store: KeyStore?): X509TrustManager =
        TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
            .apply { init(store) }
            .trustManagers.filterIsInstance<X509TrustManager>().first()
}

/** The device's own roots first, then [extra]. A server neither accepts is rejected with the device's reason. */
internal class FallbackTrustManager(
    private val platform: X509TrustManager,
    private val extra: X509TrustManager,
) : X509TrustManager {

    override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String) {
        try {
            platform.checkServerTrusted(chain, authType)
        } catch (e: CertificateException) {
            try {
                extra.checkServerTrusted(chain, authType)
            } catch (_: CertificateException) {
                throw e
            }
        }
    }

    override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String) =
        platform.checkClientTrusted(chain, authType)

    override fun getAcceptedIssuers(): Array<X509Certificate> = platform.acceptedIssuers + extra.acceptedIssuers
}
