package cn.mianyu.asmr

import cn.mianyu.asmr.data.*
import java.net.InetAddress
import kotlinx.coroutines.runBlocking
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

class SourceTest {
    private val feed = "https://pod.example.org/show.xml"
    private val audio = "https://files.example.org/night.m4a?f=2&order=1"
    private val server = "https://lib.example.org/mianyu/"
    private fun client(handler: (Request) -> Pair<Int,String>): OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(SourceInterceptor()).addInterceptor {
            val (code,body)=handler(it.request())
            Response.Builder().request(it.request()).protocol(Protocol.HTTP_1_1).code(code).message("fixture")
                .header("ETag","\"v1\"").body(body.toResponseBody("application/json".toMediaType())).build()
        }.followRedirects(false).build()

    private fun feedBody(explicit: String="false", entry: String="", link: String=audio) = """
        <rss version="2.0" xmlns:itunes="http://www.itunes.com/dtds/podcast-1.0.dtd"><channel>
        <title>安睡播客</title><itunes:explicit>$explicit</itunes:explicit>
        <item><title>溪流 &amp; 雨声</title><guid>dream</guid><itunes:duration>01:02:03</itunes:duration>
        <pubDate>Fri, 07 Aug 2026 06:46:23 GMT</pubDate><itunes:explicit>$entry</itunes:explicit>
        <description><![CDATA[<p>林间 <b>雨声</b></p>]]></description>
        <enclosure type="audio/x-m4a" url="${link.replace("&","&amp;")}"/></item>
        <item><title>重复</title><guid>dream</guid><enclosure type="audio/mpeg" url="https://files.example.org/2.mp3"/></item>
        <item><title>其他</title><enclosure type="text/html" url="https://files.example.org/fail.mp3"/></item>
        </channel></rss>"""

    @Test fun rssParsingAndIdentity() {
        val work=Podcast.parse(feed,feedBody()).single()
        assertEquals("溪流 & 雨声",work.title)
        assertEquals("林间 雨声",work.description)
        assertEquals(audio,work.tracks.single().url)
        assertEquals("安睡播客",work.author)
        assertEquals(3723L,work.duration)
        assertEquals(1786085183L,work.publishedAt)
        assertTrue(work.online)
        assertFalse(work.eligible)
        assertTrue(work.matches("雨声"))
        assertEquals("rss_"+(feed+"\ndream").stableId(),work.id)
        assertEquals(work.id,Podcast.parse(feed,feedBody(link=audio+"2")).single().id)
        assertNotEquals(work.id,Podcast.parse(feed+"?other=1",feedBody()).single().id)
    }

    @Test fun conservativeRating() {
        assertEquals(Rating.UNKNOWN,Podcast.rating("true","false",""))
        assertEquals(Rating.UNKNOWN,Podcast.rating("false","Yes",""))
        assertEquals(Rating.UNKNOWN,Podcast.rating("false","no","R18 ASMR"))
        assertEquals(Rating.ALL,Podcast.rating("no","","A"))
        assertEquals(Rating.UNKNOWN,Podcast.rating("","unspecified",""))
        assertEquals(Rating.UNKNOWN,Podcast.rating("","",""))
        assertFalse(Podcast.parse(feed,feedBody("yes")).single().allowed(false))
    }

    @Test fun webAndEntityDocumentsAreNotFeeds() {
        for (doc in listOf("<html>blocked</html>","<!DOCTYPE rss [<!ENTITY bad 'x'>]>"+feedBody(),"<rss/>")) {
            assertThrows(SourceError::class.java) { Podcast.parse(feed,doc) }
        }
    }

    @Test fun rejectsUnsafeAddresses() {
        assertEquals(server,SiteLinks.base(server.dropLast(1)))
        for (url in listOf("http://example.org/","https://u:p@example.org/","https://localhost/","https://127.0.0.1/",
                "https://local.lan:8443/","https://[::1]/","file:///dir","https://example.org/#frag","https://foo.local/"))
            assertNull(url,SiteLinks.resolve(url))
        for (ip in listOf("10.1.0.1","192.168.1.3","169.254.169.254","127.0.0.1","::1","fc00::1","100.64.0.12"))
            assertFalse(ip,PublicDns.allowed(InetAddress.getByName(ip)))
        assertTrue(PublicDns.allowed(InetAddress.getByName("8.8.8.8")))
        assertNull(SiteLinks.media("https://example.org/file.html?name=.mp3"))
        assertNull(SiteLinks.base("https://example.org/?token=123"))
    }

    @Test fun aFailedFeedKeepsOnlyItsOwnCache() {
        val other="https://pod.example.org/other.rss"
        fun qualified(media: String) = feedBody("false","no",media).replace("溪流 &amp; 雨声","ASMR 轻敲")
        val cache=Catalog(Podcast.parse(other,qualified("https://example.org/2.ogg")))
        val site=Source(client { if(it.url.toString()==other) 503 to "" else 200 to qualified(audio) })
        val catalog=runBlocking { site.catalog(listOf(feed,other),cache) }
        assertEquals(1,catalog.staleSources)
        assertEquals(2,catalog.works.size)
        assertEquals(cache.works.first(), catalog.works.last())
        val changed=runBlocking { site.catalog(listOf(feed),catalog) }
        assertEquals(1,changed.works.size)
        assertThrows(SourceError::class.java) { runBlocking { site.catalog(listOf(other),catalog) } }
    }

    @Test fun aForbiddenServerDoesNotRetryAnotherOrigin() {
        var requests=0
        val site=Source(client { requests++; 403 to "denied" })
        assertThrows(SourceError::class.java) { runBlocking { site.catalog(listOf(feed),Catalog()) } }
        assertEquals(1,requests)
    }

    @Test fun onlyUpdaterMayUseReleaseOrigin() {
        val base=BuildConfig.UPDATE_BASE
        val url=base+"update-"+BuildConfig.APPLICATION_ID+".json"
        assertTrue(UpdateOrigin.initial(url.toHttpUrl()))
        assertTrue(UpdateOrigin.initial(UpdateOrigin.apkUrl(base,Release(BuildConfig.APPLICATION_ID,2,"1.2.3","mianyu-v1.apk",10,"a".repeat(64))).toHttpUrl()))
        for (ref in listOf(base+"../other.apk",base+"test.apk?path=x",base+"test.apk#f",base+"e/a.apk",
            base+"other.json",base+"%2e%2e%2fother.apk","https://other.example.org/mianyu.apk"))
            assertFalse(UpdateOrigin.initial(ref.toHttpUrl()))
    }

    @Test fun updaterRefusesUnrelatedHttpsRedirects() {
        val req=Request.Builder().url(BuildConfig.UPDATE_BASE+UpdateOrigin.manifest).tag(UpdateRequest::class.java,UpdateRequest).build()
        val client=OkHttpClient.Builder().followRedirects(false).addInterceptor(SourceInterceptor()).addInterceptor {
            Response.Builder().request(it.request()).protocol(Protocol.HTTP_1_1).code(302).message("redirect")
                .header("Location","https://other.example.org/stolen.apk").body("".toResponseBody()).build()
        }.build()
        assertThrows(SourceError::class.java) { client.newCall(req).execute().close() }
    }

    @Test fun updateManifestIsBoundToAppAndSafeFile() {
        val v=Release("cn.mianyu.asmr",3,"1.2","mianyu-3.apk",123,"b".repeat(64))
        v.validate(v.packageName)
        assertTrue(v.newerThan(2))
        assertFalse(v.newerThan(3))
        assertFalse(v.newerThan(10))
        assertThrows(SourceError::class.java) { v.validate("cn.mianyu.asmr.debug") }
        for (invalid in listOf(v.copy(size=0),v.copy(sha256="xyz"),v.copy(file="../anything.apk"),
            v.copy(file="https://foo.example.org/m.apk"),v.copy(file="out.html"),v.copy(versionCode=-1)))
            assertThrows(SourceError::class.java) { invalid.validate(v.packageName) }
    }
}
