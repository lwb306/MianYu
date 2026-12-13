package cn.mianyu.asmr

import cn.mianyu.asmr.data.*
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class HentaiTransferTest {
    @get:Rule val folder=TemporaryFolder()
    private val page=HentaiLinks.ROOT+"rj451-soft.html"
    private val url="https://cdn.hentaiasmr.moe/mf/82/1.mp3"
    private val file get()=File(folder.root,"save.mp3")
    private val data=ByteArray(165000) { (it%125).toByte() }.apply { "ID3".toByteArray().copyInto(this) }
    private fun client(action:(Request)->Response)=siteClient().newBuilder()
        .addInterceptor { action(it.request()) }.build()
    private fun Request.reply(bytes:ByteArray, code:Int=200, type:String="audio/mpeg",
                              range:String?=null, to:String?=null, tag:String="\"old\"")=
        Response.Builder().request(this).message("Response").protocol(Protocol.HTTP_1_1).code(code)
            .apply {
                if (range!=null) header("Content-Range",range)
                if (to!=null) header("Location",to)
                header("ETag",tag)
            }.body(bytes.toResponseBody(type.toMediaType())).build()
    private fun Request.html(body:String,code:Int=200,to:String?=null) =
        reply(body.toByteArray(),code,"text/html; charset=utf-8",to=to)
    private fun tagged(active:Boolean=true)=Request.Builder().url(url)
        .tag(HentaiRequest::class.java,HentaiRequest(page) { active }).build()

    @Test fun siteRequestIsPrivateAndUsesTheExactWorkPage() {
        val count=AtomicInteger()
        val http=client { r ->
            assertEquals(page,r.header("Referer"))
            assertNull(r.header("Authorization"))
            assertNull(r.header("Cookie"))
            assertEquals("identity",r.header("Accept-Encoding"))
            count.incrementAndGet()
            r.reply(data)
        }
        val req=tagged().newBuilder().header("Cookie","test").header("Authorization","test").build()
        http.newCall(req).execute().use { assertTrue(it.body!!.bytes().contentEquals(data)) }
        assertEquals(1,count.get())
    }
    @Test fun verifiedStandaloneMp3CanSeekAndCannotRedirectToAnotherCode() {
        val direct="https://cdn-otome.hentaiasmr.moe/pack1/RJ451.mp3"
        val seen=AtomicInteger()
        val http=client { req ->
            assertEquals(page,req.header("Referer"))
            assertEquals("bytes=1024-",req.header("Range"))
            assertEquals("identity",req.header("Accept-Encoding"))
            if (seen.incrementAndGet()==1) {
                req.reply(data.copyOfRange(1024,data.size),206,range="bytes 1024-164999/165000")
            } else req.reply(data,302,to=direct.replace("451.mp3","4510.mp3"))
        }
        val get=tagged().newBuilder().url(direct).header("Range","bytes=1024-").build()
        http.newCall(get).execute().use { reply ->
            assertEquals(206,reply.code)
            assertArrayEquals(data.copyOfRange(1024,data.size),reply.body!!.bytes())
        }
        assertThrows(SourceError::class.java) { http.newCall(get).execute().close() }
        assertEquals(2,seen.get())
    }
    @Test fun postBoundTrackSurvivesStreamingAndExplicitSaveWithoutAcceptingOtherEntries() {
        val fileUrl="https://cdn16.hentaiasmr.moe/audio/82.mp3"
        val calls=AtomicInteger()
        val http=client { req ->
            calls.incrementAndGet()
            assertEquals(page,req.header("Referer"))
            assertEquals(fileUrl,req.url.toString())
            assertNull(req.header("Cookie"))
            req.reply(data)
        }
        fun request(post:Long?)=Request.Builder().url(fileUrl)
            .tag(HentaiRequest::class.java,HentaiRequest(page,post) { true }).build()
        for (bad in listOf(null,83L)) {
            assertThrows(SourceError::class.java) { http.newCall(request(bad)).execute().close() }
            assertThrows(SourceError::class.java) { AudioTransfer(http,page,bad).download(fileUrl,file) }
        }
        assertThrows(SourceError::class.java) { http.newCall(Request.Builder().url(fileUrl).build()).execute().close() }
        assertEquals(0,calls.get())
        http.newCall(request(82)).execute().use { assertArrayEquals(data,it.body!!.bytes()) }
        assertFalse(file.exists())
        assertEquals(data.size.toLong(),AudioTransfer(http,page,82).download(fileUrl,file))
        assertArrayEquals(data,file.readBytes())
        assertEquals(2,calls.get())
    }

    @Test fun languagePartnerSeesOnlyTheSiteOriginAndCannotChangeWork() {
        val file="https://raw.kiko-play-niptan.one/media/stream/hvdb/400-499/RJ451/mp3/01.mp3"
        val count=AtomicInteger()
        val http=client { req ->
            count.incrementAndGet()
            assertEquals(HentaiLinks.ROOT,req.header("Referer"))
            assertNull(req.header("Cookie"))
            req.reply(data)
        }
        http.newCall(tagged().newBuilder().url(file).build()).execute().close()
        assertThrows(SourceError::class.java) { http.newCall(Request.Builder().url(file).build()).execute().close() }
        assertThrows(SourceError::class.java) {
            http.newCall(tagged().newBuilder().url(file.replace("RJ451","RJ999")).build()).execute().close()
        }
        assertEquals(1,count.get())
    }
    @Test fun rejectsGenericFeedsAndUnrelatedRedirects() {
        val count=AtomicInteger()
        val http=client { req -> count.incrementAndGet(); req.reply(data,302,to="https://other.example.org/a.mp3") }
        assertThrows(SourceError::class.java) { http.newCall(Request.Builder().url(url).build()).execute().close() }
        assertThrows(SourceError::class.java) { http.newCall(tagged(false)).execute().close() }
        assertThrows(SourceError::class.java) { http.newCall(tagged().newBuilder().url("https://example.org/x.mp3").build()).execute().close() }
        assertEquals(0,count.get())
        assertThrows(SourceError::class.java) { http.newCall(tagged()).execute().close() }
        assertEquals(1,count.get())
    }
    @Test fun allowlistedCdnRedirectPreservesSeekAndValidator() {
        val count=AtomicInteger()
        val http=client { req ->
            assertEquals(page,req.header("Referer"))
            assertEquals("bytes=100-199",req.header("Range"))
            assertEquals("\"old\"",req.header("If-Range"))
            if (count.incrementAndGet()==1) req.reply(data,302,to=url.replace("cdn.","cdn-otome."))
            else req.reply(data.copyOfRange(100,200),206,range="bytes 100-199/165000")
        }
        val r=tagged().newBuilder().header("Range","bytes=100-199").header("If-Range","\"old\"").build()
        http.newCall(r).execute().use { assertEquals(100,it.body!!.bytes().size) }
        assertEquals(2,count.get())
    }
    @Test fun seekDoesNotAcceptAnUnrelatedPartialRange() {
        val bytes=data.copyOfRange(210,310)
        val http=client { it.reply(bytes,206,range="bytes 210-309/165000") }
        val req=tagged().newBuilder().header("Range","bytes=100-199").build()
        assertThrows(SourceError::class.java) { http.newCall(req).execute().close() }
    }
    @Test fun refuseVerificationPagesAndFalselyLabelledBodies() {
        for (bad in listOf("<html>verification</html>","{\"error\":true}","#EXTM3U\n","  gateway busy","")) {
            for (type in listOf("audio/mpeg","text/html","application/octet-stream")) {
                val x=AudioTransfer(client { it.reply(bad.toByteArray(),type=type) },page)
                assertThrows(SourceError::class.java) { x.download(url,file) }
                assertFalse(file.exists())
                assertFalse(File(file.path+".part").exists())
            }
        }
        for (status in listOf(401,403,404,410,429,503)) {
            val count=AtomicInteger()
            val x=AudioTransfer(client { count.incrementAndGet();it.reply(data,status) },page)
            assertThrows(SourceError::class.java) { x.download(url,file) }
            assertEquals(1,count.get())
        }
    }
    @Test fun interruptAndResumeThroughTheSameSiteTransport() {
        var active=true
        val calls=mutableListOf<Request>()
        val x=AudioTransfer(client { req ->
            calls.add(req)
            assertEquals(page,req.header("Referer"))
            if (calls.size==1) req.reply(data) else {
                val start=req.header("Range")!!.substringAfter("bytes=").substringBefore('-').toInt()
                assertEquals("\"old\"",req.header("If-Range"))
                req.reply(data.copyOfRange(start,data.size),206,range="bytes $start-164999/165000")
            }
        },page)
        assertThrows(CancellationException::class.java) {
            x.download(url,file,{ active }) {done,_-> if(done>0) active=false}
        }
        assertFalse(file.exists())
        assertTrue(File(file.path+".part").length() in 1..164999)
        assertEquals(data.size.toLong(),x.download(url,file))
        assertArrayEquals(data,file.readBytes())
        assertEquals(2,calls.size)
    }
    @Test fun changedEntityRestartsWithoutMixingContent() {
        val before=File(file.path+".part")
        before.writeBytes(ByteArray(1024) { 7 })
        File(file.path+".validator").writeText("\"old\"")
        val counter=AtomicInteger()
        val x=AudioTransfer(client {
            if(counter.incrementAndGet()==1) it.reply(data.copyOfRange(1024,data.size),206,
                range="bytes 1024-164999/165000",tag="\"new\"")
            else { assertNull(it.header("Range"));it.reply(data,tag="\"new\"") }
        },page)
        assertEquals(165000L,x.download(url,file))
        assertArrayEquals(data,file.readBytes())
        assertEquals(2,counter.get())
    }
    @Test fun blockedAndLockedListsDoNotCauseSecondaryRequests() {
        var unlocked=false
        val calls=AtomicInteger()
        val source=HentaiSource(client { req ->
            calls.incrementAndGet()
            req.html("<title>Verification</title>",403)
        },{unlocked},0)
        assertThrows(SourceError::class.java) { runBlocking { source.list(HentaiLinks.DEFAULT) } }
        assertEquals(0,calls.get())
        unlocked=true
        assertThrows(SourceError::class.java) { runBlocking { source.list(HentaiLinks.DEFAULT) } }
        assertEquals(1,calls.get())
    }
    @Test fun pageLimiterAndRedirectIdentityAreEnforced() {
        val seen=mutableListOf<Long>()
        val source=HentaiSource(client { req ->
            seen.add(System.nanoTime())
            when (seen.size) {
                1 -> req.html("",301,to=page)
                else -> req.html("""<main><h2 class="entry-title">ASMR 轻敲</h2><audio src="$url"></audio></main>""")
            }
        },{true},100)
        val w=runBlocking { source.detail("RJ451") }
        assertEquals("ha_rj451",w.id)
        assertEquals(2,seen.size)
        assertTrue(seen[1]-seen[0]>=75000000)
    }
    @Test fun rateLimitCooldownIsLocalAndImmediate() {
        val counter=AtomicInteger()
        val source=HentaiSource(client {
            counter.incrementAndGet()
            it.html("slow down",429).newBuilder().header("Retry-After","10").build()
        },{true},0)
        repeat(2) {
            assertThrows(SourceError::class.java) {runBlocking { source.list(HentaiLinks.DEFAULT) }}
        }
        assertEquals(1,counter.get())
    }
}
