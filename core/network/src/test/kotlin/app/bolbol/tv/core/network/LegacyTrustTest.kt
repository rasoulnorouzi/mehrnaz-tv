package app.bolbol.tv.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.Date
import javax.net.ssl.X509TrustManager

class LegacyTrustTest {

    @Test
    fun theBundledRootsLoadAndAreValidForYears() {
        val files = File("src/main/res/raw").listFiles { f -> f.extension == "pem" }!!
        val roots = LegacyTrust.trustManagerFor(files.map { it.inputStream() }).acceptedIssuers
        assertEquals(4, roots.size)
        roots.forEach { assertTrue(it.notAfter > Date(2_051_222_400_000)) } // 2035-01-01
        assertTrue(roots.any { "ISRG Root X1" in it.subjectX500Principal.name })
    }

    @Test
    fun extraRootsAreOnlyAskedWhenTheDeviceRejects() {
        val extra = Fake(null)
        FallbackTrustManager(Fake(null), extra).checkServerTrusted(emptyArray(), "RSA")
        assertEquals(0, extra.calls)
        FallbackTrustManager(Fake(CertificateException("old device")), extra).checkServerTrusted(emptyArray(), "RSA")
        assertEquals(1, extra.calls)
    }

    @Test
    fun aServerNobodyTrustsIsStillRejected() {
        val reason = CertificateException("unknown root")
        val trust = FallbackTrustManager(Fake(reason), Fake(CertificateException("not ours either")))
        assertSame(reason, assertThrows(CertificateException::class.java) { trust.checkServerTrusted(emptyArray(), "RSA") })
    }

    private class Fake(private val error: CertificateException?) : X509TrustManager {
        var calls = 0
        override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String) {
            calls++
            error?.let { throw it }
        }
        override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String) = Unit
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }
}
