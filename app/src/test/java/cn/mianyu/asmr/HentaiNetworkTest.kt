package cn.mianyu.asmr

import cn.mianyu.asmr.data.*
import java.io.EOFException
import java.io.IOException
import java.net.*
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException
import kotlinx.coroutines.*
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

class HentaiNetworkTest {
    private val host=HentaiLinks.ORIGIN
    private fun ip(s:String)=InetAddress.getByName(s)
    private fun resolver(vararg address:String, vpn:Boolean=false) =
        FixedHostDns(object: Dns {
            override fun lookup(hostname:String) = address.map(::ip)
        },HentaiLinks::networkHost) { vpn }
    private val v6="2606:4700:4700::1111"
    private val v4="1.1.1.1"

    @Test fun dualStackInterleavesFamiliesWithoutOverridingFirstChoice() {
        val more="2606:4700:4700::1001"
        val v4b="8.8.8.8"
        assertEquals(listOf(v6,v4,more,v4b).map(::ip),
            resolver(v6,more,v4,v4b,v6,"127.0.0.1").lookup(host))
        assertEquals(listOf(v4,v6,v4b).map(::ip),resolver(v4,v4b,v6).lookup(host))
        assertEquals(listOf(ip(v6)),resolver(v6,v6).lookup(host))
        assertEquals(listOf(ip(v4b),ip(v4)),resolver(v4b,v4).lookup(host))
    }
    @Test fun nat64OnlyCarriesPublicDestinations() {
        val addr="64:ff9b::808:808"
        assertEquals(listOf(ip(addr)),resolver(addr).lookup("cdn.hentaiasmr.moe"))
        assertFalse(PublicDns.allowed(ip(addr)))
        for (bad in listOf("64:ff9b::7f00:1","64:ff9b::a00:1","64:ff9b::a9fe:a9fe",
            "64:ff9b::c0a8:101","64:ff9b::6440:1","64:ff9b::c612:3","64:ff9b:1::808:808",
            "64:ff9b::","::1","fd00::1","fe80::10","192.168.1.1","127.0.0.1")) {
            assertThrows(bad,SiteAddressFailure::class.java) {resolver(bad,vpn=true).lookup(host)}
        }
    }
    @Test fun systemVpnMappingRequiresAnActiveVpnAndAnExactSiteHost() {
        val mapped="198.18.0.42"
        val via=resolver(mapped,vpn=true)
        for(h in listOf(host,"www."+host,"cdn."+host,"cdn-otome."+host,
            "cdn3."+host,"cdn16."+host,"raw.kiko-play-niptan.one"))
            assertEquals(listOf(ip(mapped)),via.lookup(h))
        for(h in listOf("example.org","mirror."+host,"cdn4."+host,host+".example.org","cdn."+host+".","frp-cat.com"))
            assertThrows(UnknownHostException::class.java) { via.lookup(h) }
        assertFalse(PublicDns.allowed(ip(mapped)))
        val e=assertThrows(SiteAddressFailure::class.java) {resolver(mapped).lookup(host)}
        assertTrue(e.virtual)
        assertTrue(e.siteMessage()!!.contains("VPN"))
        assertThrows(SiteAddressFailure::class.java) {resolver(mapped,"10.0.0.1",vpn=true).lookup(host)}
        assertEquals(listOf(ip(v4)), resolver(mapped,v4,vpn=true).lookup(host))
    }
    @Test fun restrictedHttpClientKeepsTrustAndRedirectControls() {
        val base=siteClient()
        val dedicated=base.forHentai()
        assertSame(PublicDns,base.dns)
        assertTrue(dedicated.dns is FixedHostDns)
        assertSame(base.hostnameVerifier,dedicated.hostnameVerifier)
        assertSame(base.sslSocketFactory,dedicated.sslSocketFactory)
        assertSame(base.proxySelector,dedicated.proxySelector)
        assertFalse(dedicated.followRedirects || dedicated.followSslRedirects)
        assertNull(dedicated.cache)
        assertEquals(base.interceptors,dedicated.interceptors)
    }
    @Test fun errorsDistinguishDnsConnectionTlsAndTimeoutWithoutLoggingRequestDetails() {
        val raw="https://example.org/private?q=secret"
        val reasons=listOf(UnknownHostException(raw),SiteAddressFailure(false),SiteAddressFailure(true),
            SocketTimeoutException(raw),ConnectException(raw),SocketException(raw),
            SSLHandshakeException(raw),SSLPeerUnverifiedException(raw),NoRouteToHostException(raw))
        val messages=reasons.map { requireNotNull(IOException(raw,it).siteMessage()) }
        assertEquals(reasons.size,messages.distinct().size)
        assertTrue(messages.none { "secret" in it || "example.org" in it })
        assertTrue(requireNotNull(IOException(SiteHttpFailure(403,"HTTP 403")).siteMessage()).contains("403"))
    }

    private fun reply(req:Request,code:Int=200,body:String?=null) = Response.Builder()
        .request(req).protocol(Protocol.HTTP_1_1).code(code).message("Test")
        .body((body ?: """<article class="loop-video"><a href="/rj714.html" title="ASMR wood tapping"></a></article>""")
            .toResponseBody("text/html".toMediaType())).build()

    @Test fun resetRetriesOnceInTheSamePacedAndLockedPath()=runBlocking {
        for (fault in listOf(SocketException("reset"),EOFException())) {
            val calls=mutableListOf<Long>()
            val http=siteClient().newBuilder().addInterceptor {
                calls.add(System.nanoTime())
                if(calls.size==1) throw fault
                reply(it.request())
            }.build()
            val shelf=HentaiSource(http,{true},80).list(HentaiLinks.DEFAULT)
            assertEquals(1,shelf.cards.size)
            assertEquals(2,calls.size)
            assertTrue(calls.last()-calls.first()>60_000_000L)
        }
    }
    @Test fun noRetryAfterCancellationLockOrExplicitFailure() {
        for(fault in listOf(SSLHandshakeException("tls"),SocketTimeoutException(),UnknownHostException(),ConnectException(),
            SiteAddressFailure(true),SourceError("stop"),NoRouteToHostException(),SocketException("reset"))) {
            val calls=AtomicInteger()
            val http=siteClient().newBuilder().addInterceptor { calls.incrementAndGet();throw fault }.build()
            val src=HentaiSource(http,{true},0)
            assertThrows(IOException::class.java) {runBlocking {src.list(HentaiLinks.DEFAULT)}}
            assertEquals(if(fault.javaClass==SocketException::class.java) 2 else 1,calls.get())
        }
        var unlocked=true
        val calls=AtomicInteger()
        val http=siteClient().newBuilder().addInterceptor {
            calls.incrementAndGet()
            unlocked=false
            throw SocketException("reset")
        }.build()
        assertThrows(IOException::class.java) {runBlocking {HentaiSource(http,{unlocked},0).list(HentaiLinks.DEFAULT)}}
        assertEquals(1,calls.get())
    }
    @Test fun userCancelDuringRetryDelayStopsAllNetworkWork()=runBlocking {
        val hit=CompletableDeferred<Unit>()
        val calls=AtomicInteger()
        val http=siteClient().newBuilder().addInterceptor {
            calls.incrementAndGet()
            hit.complete(Unit)
            throw SocketException("reset")
        }.build()
        val job=launch { HentaiSource(http,{true},200).list(HentaiLinks.DEFAULT) }
        withTimeout(1500) { hit.await() }
        delay(25)
        job.cancelAndJoin()
        assertEquals(1,calls.get())
    }
    @Test fun httpDenialsRateLimitsAndChallengesNeverTriggerAnAutomaticSecondRequest() {
        for(status in listOf(200,401,403,404,429,500,503)) {
            val counter=AtomicInteger()
            val http=siteClient().newBuilder().addInterceptor {
                counter.incrementAndGet()
                reply(it.request(),status,"<title>Just a moment...</title>")
            }.build()
            val e=assertThrows(SourceError::class.java) {runBlocking {
                HentaiSource(http,{true},0).list(HentaiLinks.DEFAULT)
            }}
            if(status!=200) {
                assertEquals(status,(e as SiteHttpFailure).status)
                assertTrue(e.message!!.contains(status.toString()))
            }
            assertEquals(1,counter.get())
        }
    }
}
