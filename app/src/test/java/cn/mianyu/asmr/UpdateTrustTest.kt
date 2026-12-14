package cn.mianyu.asmr

import cn.mianyu.asmr.data.*
import java.net.InetAddress
import java.net.UnknownHostException
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class UpdateTrustTest {
    private val base = UpdateOrigin.LATEST
    private val manifest = UpdateOrigin.manifest
    private val tag = "https://github.com/lwb306/MianYu/releases/download/v1.7.1-preview/"
    private val cdn = "https://release-assets.githubusercontent.com/github-production-release-asset/1494766838/" +
        "12345678-1234-abcd-abcd-123456789abc?ticket=example"
    private val release = Release(BuildConfig.APPLICATION_ID,13,"1.7.1-preview","update-13.apk",10000,"a".repeat(64))

    private fun response(req: Request, code: Int, location: String?=null) = Response.Builder()
        .request(req).protocol(Protocol.HTTP_1_1).code(code).message("fixture")
        .apply { if (location!=null) header("Location",location) }
        .body("payload".toResponseBody()).build()

    private fun client(handler: (Request)->Response): OkHttpClient {
        assumeTrue(BuildConfig.UPDATE_BASE==base)
        return siteClient().forUpdates(base) { false }.newBuilder()
            .addInterceptor { chain -> handler(chain.request()) }.build()
    }

    private fun fetch(c:OkHttpClient,url:String,range:String?=null):Int {
        val r=Request.Builder().url(url).tag(UpdateRequest::class.java,UpdateRequest)
            .header("Authorization","removed").header("Cookie","removed")
            .header("Proxy-Authorization","removed").header("Referer","removed")
            .header("Accept-Encoding","identity")
            .apply { if (range!=null) header("Range",range) }.build()
        return c.newCall(r).execute().use {
            assertEquals(url,it.request.url.toString())
            assertEquals("payload",it.body!!.string())
            it.code
        }
    }

    @Test fun updatesKeepSystemTlsAndSeparateDns() {
        val rss=siteClient()
        val updates=rss.forUpdates(base) { false }
        assertSame(rss.sslSocketFactory,updates.sslSocketFactory)
        assertSame(rss.hostnameVerifier,updates.hostnameVerifier)
        assertEquals(rss.certificatePinner,updates.certificatePinner)
        assertFalse(updates.followRedirects)
        assertFalse(updates.followSslRedirects)
        assertSame(PublicDns,rss.dns)
        assertSame(rss,rss.forUpdates("https://updates.example.org/mianyu/") { true })
        val ip=InetAddress.getByName("198.18.0.2")
        fun dns(vpn:Boolean)=FixedHostDns(object : Dns {
            override fun lookup(hostname:String)=listOf(ip)
        },UpdateOrigin::fixedHost) { vpn }
        for (h in listOf("github.com","release-assets.githubusercontent.com")) {
            assertEquals(listOf(ip),dns(true).lookup(h))
            assertThrows(UnknownHostException::class.java) { dns(false).lookup(h) }
        }
        for (h in listOf("github.com.example.org","example.org","api.github.com"))
            assertThrows(UnknownHostException::class.java) { dns(true).lookup(h) }
    }

    @Test fun latestCheckAlwaysResolvesCurrentReleaseWithoutCredentialsOrCache() {
        val trace=mutableListOf<String>()
        val http=client { req ->
            for (h in listOf("Cookie","Referer","Authorization","Proxy-Authorization")) assertNull(req.header(h))
            val current=req.url.toString()
            trace+=current
            when (current) {
                base+manifest -> response(req,302,tag+manifest)
                tag+manifest -> response(req,302,cdn)
                cdn -> response(req,200)
                else -> error("unexpected route")
            }
        }
        repeat(2) { assertEquals(200,fetch(http,base+manifest)) }
        val route=listOf(base+manifest,tag+manifest,cdn)
        assertEquals(route+route,trace)
    }

    @Test fun versionPinnedRangesReuseOneTicketAndRefreshOnExpiry() {
        val original=UpdateOrigin.apkUrl(base,release)
        assertEquals(tag+release.file,original)
        val trace=mutableListOf<Pair<String,String?>>()
        var expired=false
        val http=client { req ->
            assertEquals("identity",req.header("Accept-Encoding"))
            trace+=req.url.toString() to req.header("Range")
            when(req.url.toString()) {
                original -> response(req,302,if (expired) cdn+"2" else cdn)
                cdn -> response(req,if (expired) 403 else 206)
                cdn+"2" -> response(req,206)
                else -> error("unexpected route")
            }
        }
        val one="bytes=0-9"
        val two="bytes=55-99"
        val three="bytes=200-300"
        assertEquals(206,fetch(http,original,one))
        assertEquals(206,fetch(http,original,two))
        expired=true
        assertEquals(206,fetch(http,original,three))
        assertEquals(listOf(original to one,cdn to one,cdn to two,cdn to three,original to three,cdn+"2" to three),trace)
    }

    @Test fun ticketsNeverApplyToDifferentApksOrManifests() {
        val first=tag+release.file
        val second=tag+"second.apk"
        val trace=mutableListOf<String>()
        val http=client { req ->
            val url=req.url.toString()
            trace+=url
            when(url) {
                first -> response(req,302,cdn)
                second -> response(req,302,cdn+"2")
                base+manifest -> response(req,302,cdn+"3")
                else -> response(req,200)
            }
        }
        for (url in listOf(first,second,base+manifest)) assertEquals(200,fetch(http,url))
        assertEquals(listOf(first,cdn,second,cdn+"2",base+manifest,cdn+"3"),trace)
    }

    @Test fun rejectRepoSwitchFilenameSwitchDowngradeAndNestedRedirects() {
        val invalid=listOf(
            cdn.replace("1494766838","12345"),cdn.replace("https:","http:"),
            cdn.replace(".com/",".com.attacker.example/"),cdn.replace(".com/",".com:8443/"),
            cdn.replace("https://","https://user@"),cdn+"#fragment",cdn.substringBefore('?'),
            cdn.replace("github-production-release-asset","unrelated"),tag+"wrong.json",
            tag.replace("lwb306","someone")+manifest,tag.replace("1.7.1-preview","test")+manifest,
            tag+manifest+"?q=1",base+manifest,"https://other.example.org/"+manifest
        )
        for (url in invalid) {
            var n=0
            val http=client { req -> n++; response(req,302,url) }
            assertThrows(SourceError::class.java) { fetch(http,base+manifest) }
            assertEquals(url,1,n)
        }
        val loop=client { req -> response(req,302,cdn) }
        assertThrows(SourceError::class.java) { fetch(loop,base+manifest) }
        val switch=client { req -> response(req,302,tag.replace("1.7.1","1.7.2")+release.file) }
        assertThrows(SourceError::class.java) { fetch(switch,tag+release.file) }
    }

    @Test fun initialUrlsAreBoundToChannelAndSafeVersionTags() {
        for (bad in listOf("../outside","1.7.1/xyz","old","1.7.1-preview#q","1.7.1?path")) {
            assertThrows(SourceError::class.java) { UpdateOrigin.apkUrl(base,release.copy(versionName=bad)) }
        }
        for (bad in listOf(cdn,base+"wrong.json",tag+manifest,tag+"other/path.apk",base+release.file))
            assertFalse(UpdateOrigin.initial(bad.toHttpUrl(),base))
        assertTrue(UpdateOrigin.initial((tag+release.file).toHttpUrl(),base))
        val custom="https://other.example.org/mianyu/"
        assertEquals(custom+release.file,UpdateOrigin.apkUrl(custom,release))
        assertFalse(UpdateOrigin.initial((base+manifest).toHttpUrl(),custom))
    }
}
