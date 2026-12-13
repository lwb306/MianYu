package cn.mianyu.asmr

import cn.mianyu.asmr.data.*
import java.io.File
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import org.junit.Assert.*
import org.junit.Test

class UpdateTrustTest {
    private val cert = File("src/main/res/raw/mianyu_updates.pem")
    private val expected = "ded3b0288dca50073f618bf336c2a541a539e006d9d83ed1a8f2900d7a48dd6c"
    private val endpoint = "https://frp-cat.com:22297/updates-android/mianyu/"

    @Test fun verifiedPublicCertificate() {
        val leaf=cert.inputStream().use { CertificateFactory.getInstance("X.509").generateCertificate(it) as X509Certificate }
        assertEquals(expected,MessageDigest.getInstance("SHA-256").digest(leaf.encoded).joinToString("") { "%02x".format(it) })
        assertTrue(leaf.subjectAlternativeNames.any { it.contains("frp-cat.com") })
        assertFalse(cert.readText().contains("PRIVATE KEY"))
    }

    @Test fun dedicatedUpdateClientKeepsPlatformHostnameVerification() {
        val rss = siteClient()
        val updates=updateClient(rss,endpoint) { cert.inputStream() }
        assertNotSame(rss.sslSocketFactory,updates.sslSocketFactory)
        assertSame(rss.hostnameVerifier,updates.hostnameVerifier)
        assertNotEquals(rss.certificatePinner,updates.certificatePinner)
        assertFalse(updates.followRedirects)
        assertNull(SiteLinks.resolve(endpoint+"test.mp3"))
    }

    @Test fun ordinaryHostsDoNotReadPrivateOriginCertificate() {
        val rss=siteClient()
        assertSame(rss,updateClient(rss,"https://other.example.org/") { error("unexpected custom trust") })
        assertSame(rss,updateClient(rss,"https://frp-cat.com/") { error("wrong port") })
        assertThrows(IllegalArgumentException::class.java) {
            updateClient(rss,"http://frp-cat.com:22297/") { cert.inputStream() }
        }
    }
}
