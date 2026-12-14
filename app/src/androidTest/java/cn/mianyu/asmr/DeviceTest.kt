package cn.mianyu.asmr

import android.app.Application
import android.content.Context
import android.net.Uri
import android.os.SystemClock
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.runner.AndroidJUnitRunner
import cn.mianyu.asmr.data.*
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.*
import org.junit.runner.RunWith

class DeviceRunner : AndroidJUnitRunner() {
    override fun newApplication(cl: ClassLoader?, className: String?, context: Context?): Application =
        super.newApplication(cl, DeviceApp::class.java.name,context)
}

/** Local RSS fixture and a silent PCM stream. The test never contacts a third-party host. */
class DeviceApp : MianYuApp() {
    // Responses come from local assets, so a validated external network is unnecessary.
    override fun transferConstraints() = androidx.work.Constraints.NONE
    @Volatile var withdrawn = false
    @Volatile var updateReply: ((Request)->Response)? = null
    val hits = AtomicInteger()
    val siteRequests = AtomicInteger()
    val siteMedia = AtomicInteger()
    val invalidReferrer = AtomicInteger()
    @Volatile var siteBlocked = false
    @Volatile var siteFault = 0
    @Volatile var lastSiteUrl = ""
    @Volatile var reverse = false
    val sitePage = HentaiLinks.ROOT+"rj714-soft.html"
    @Volatile var japaneseFixture = false
    @Volatile var rankingFixture = false
    private fun siteDocument(path: String): String {
        if (japaneseFixture) {
            val title="【ASMR】雨の日の小さな約束"
            val tags="""<span class="tag">耳かき</span><span class="tag">囁き</span><span class="tag">睡眠導入</span>"""
            if (!path.endsWith(".html")) return """
                <main><article class="loop-video category-asmr">
                <a href="/rj714-soft.html" title="$title">ASMR</a>$tags
                <span class="duration">01:30</span></article></main>"""
            return """<link rel="canonical" href="$sitePage"><h2 class="entry-title">$title</h2>
                <article id="post-714" class="category-asmr"><meta itemprop="duration" content="PT1M30S">$tags
                <script>const playlist=[];
                    playlist.push({file:"https://cdn.hentaiasmr.moe/mf/714/1.wav", title:"右耳の耳かき"});
                    playlist.push({file:"https://cdn.hentaiasmr.moe/mf/714/2.wav", title:"左耳の耳かき"});
                    playlist.push({file:"https://cdn.hentaiasmr.moe/mf/714/3.wav", title:"おまけトラック"});
                    jwplayer("player").setup({playlist:playlist});
                </script></article>"""
        }
        if (!path.endsWith(".html")) return """
            <main><article class="loop-video category-asmr"><a href="/rj714-soft.html"
                title="木块轻敲 ASMR">轻敲</a><span class="duration">01:00</span></article>
            <article class="loop-video category-asmr"><a href="/rj715.html"
                title="ASMR 访谈">访谈</a></article></main>
        """
        val first=if (reverse) 2 else 1
        val last=3-first
        val title=if (siteBlocked) "ASMR 访谈" else "木块轻敲 ASMR"
        return """<link rel="canonical" href="$sitePage"><h2 class="entry-title">$title</h2>
            <article id="post-714" class="category-asmr"><meta itemprop="duration" content="PT1M">
            <script>const playlist=[];
                playlist.push({file:"https://cdn.hentaiasmr.moe/mf/714/$first.wav", title:"木块 $first"});
                playlist.push({file:"https://cdn.hentaiasmr.moe/mf/714/$last.wav", title:"木块 $last"});
                jwplayer("player").setup({playlist:playlist});
            </script></article>"""
    }
    val requests = AtomicInteger()
    @Volatile var offline = false
    val bytes by lazy {
        val length=30*16000
        ByteBuffer.allocate(44+length).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()).putInt(36+length).put("WAVEfmt ".toByteArray())
            putInt(16).putShort(1).putShort(1).putInt(8000).putInt(16000)
            putShort(2).putShort(16).put("data".toByteArray()).putInt(length)
        }.array()
    }
    override val http: OkHttpClient by lazy {
        siteClient().newBuilder().addInterceptor { chain ->
            requests.incrementAndGet()
            val req = chain.request()
            val path = req.url.encodedPath
            val builder = Response.Builder().request(req).protocol(Protocol.HTTP_1_1).message("Fixture")
            if (offline) throw IOException("Offline")
            if (req.tag(UpdateRequest::class.java)!=null)
                return@addInterceptor updateReply?.invoke(req) ?: throw IOException("Missing update fixture")
            if (req.url.host==HentaiLinks.ORIGIN) {
                lastSiteUrl=req.url.toString()
                siteRequests.incrementAndGet()
                when (siteFault) {
                    1 -> throw java.net.UnknownHostException("fixture")
                    2 -> return@addInterceptor builder.code(403)
                        .body("Denied".toResponseBody("text/html".toMediaType())).build()
                    3 -> throw javax.net.ssl.SSLHandshakeException("fixture")
                    4 -> {
                        // Simulate the network session being revoked just before probe cancellation.
                        sessionUnlocked=false
                        throw IOException("Session ended")
                    }
                }
                if (rankingFixture) {
                    val fixture=RankingFixture.reply(req.url)
                    if (fixture!=null) return@addInterceptor builder.code(200).body(fixture).build()
                }
                return@addInterceptor builder.code(200).body(siteDocument(path)
                    .toResponseBody("text/html; charset=utf-8".toMediaType())).build()
            }
            if (path.endsWith(".wav")) {
                if (HentaiLinks.isCdn(req.url)) {
                    siteMedia.incrementAndGet()
                    val expected=if (rankingFixture && req.url.toString()==RankingFixture.singleUrl)
                        HentaiLinks.ROOT+"rj1714-soft.html" else sitePage
                    if (req.header("Referer")!=expected || req.header("Cookie")!=null ||
                        req.header("Accept-Encoding")!="identity") invalidReferrer.incrementAndGet()
                }
                hits.incrementAndGet()
                val start = req.header("Range")?.substringAfter("bytes=")?.substringBefore('-')?.toIntOrNull() ?: 0
                val chunk = bytes.copyOfRange(start,bytes.size)
                if (start>0) builder.header("Content-Range","bytes $start-${bytes.size-1}/${bytes.size}")
                builder.header("ETag","\"sample\"").header("Accept-Ranges","bytes")
                    .code(if (start==0) 200 else 206)
                    .header("Content-Type","audio/wav").header("Content-Length",chunk.size.toString())
                    .body(chunk.toResponseBody("audio/wav".toMediaType())).build()
            } else {
                val doc="""<rss version="2.0" xmlns:itunes="http://www.itunes.com/dtds/podcast-1.0.dtd">
                <channel><title>音库测试</title>
                <item><title>${if(withdrawn) "[R18] ASMR 访谈" else "[R18] ASMR 温柔耳语"}</title><guid>735</guid><link>https://example.org/735</link>
                  <itunes:explicit>true</itunes:explicit><enclosure type="audio/wav" url="https://example.org/audio.wav"/></item>
                <item><title>普通节目</title><guid>736</guid><itunes:explicit>true</itunes:explicit>
                  <enclosure type="audio/wav" url="https://example.org/other.wav"/></item>
                <item><title>全年龄 ASMR 敲击</title><guid>737</guid><itunes:explicit>false</itunes:explicit>
                  <enclosure type="audio/wav" url="https://example.org/public.wav"/></item>
                <item><title>未分级</title><guid>738</guid>
                  <enclosure type="audio/wav" url="https://example.org/unrated.wav"/></item>
                <item><title>【试听】职场 ASMR</title><category>18+</category><guid>739</guid>
                  <enclosure type="audio/wav" url="https://example.org/preview.wav"/></item>
                <item><title>ASMR 播客访谈</title><guid>740</guid><itunes:explicit>false</itunes:explicit>
                  <enclosure type="audio/wav" url="https://example.org/talk.wav"/></item>
                <item><title>[R18] ASMR 闲聊</title><guid>741</guid><itunes:explicit>true</itunes:explicit>
                  <enclosure type="audio/wav" url="https://example.org/chat.wav"/></item>
                </channel></rss>"""
                builder.code(200).body(doc.toResponseBody("application/rss+xml".toMediaType())).build()
            }
        }.build()
    }
}

@RunWith(AndroidJUnit4::class)
class DeviceTest {
    private val app get() = ApplicationProvider.getApplicationContext<DeviceApp>()

    private fun await(label: String, seconds: Int = 180, predicate: ()->Boolean) {
        val end=SystemClock.elapsedRealtime()+1000L*seconds
        while (!predicate()) {
            if (SystemClock.elapsedRealtime()>=end)
                Assert.fail("Timed out: $label. Player error=${app.playback.state.value.error}, download=${app.downloads.items.value.firstOrNull()?.error}")
            SystemClock.sleep(200L)
        }
    }

    @Test fun admissionPlaybackOfflineAndWithdrawal() {
        app.offline=false
        app.withdrawn=false
        app.sessionUnlocked=false
        app.library.update(Settings(feeds=listOf("https://example.org/regular.xml"),adultFeeds=listOf("https://example.org/feed.xml"),checkUpdates=false))
        app.downloads.items.value.filter { it.work.id=="rss_5610b962ed11726926eff54a" }.forEach { app.downloads.remove(it) }
        app.library.favorites.value.firstOrNull { it.id=="rss_5610b962ed11726926eff54a" }?.let { app.library.toggle(it) }
        app.library.clearHistory()
        app.library.cache(Catalog())
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var vm: MainViewModel
            scenario.onActivity { activity ->
                vm=ViewModelProvider(activity)[MainViewModel::class.java]
                Assert.assertFalse(vm.unlocked)
            }
            await("public ready") { !vm.loading && vm.catalog.works.size==1 }
            Assert.assertEquals(Rating.ALL,vm.catalog.works.single().rating)
            val before=app.requests.get()
            scenario.onActivity {
                vm.changeFeed(Feed.ADULT)
                Assert.assertTrue(vm.confirmAge)
                vm.respondAge(false)
                Assert.assertFalse(vm.unlocked)
                Assert.assertEquals(before,app.requests.get())
                vm.changeFeed(Feed.ADULT)
                vm.respondAge(true)
            }
            await("catalog") { !vm.loading && vm.catalog.works.size==3 }
            val works=vm.currentCatalog.works
            Assert.assertEquals(2,works.size)
            Assert.assertTrue(works.all { it.rating==Rating.ADULT })
            Assert.assertEquals(1,selectWorks(Feed.GENERAL,vm.catalog.works,true).size)
            val target=works.single { it.id=="rss_5610b962ed11726926eff54a" }
            Assert.assertTrue(works.all { it.eligible })
            Assert.assertTrue(selectWorks(Feed.ADULT,works,false).isEmpty())
            Assert.assertEquals(1,works.filtered(Category.OFFICE,false).size)
            Assert.assertTrue(works.filtered(Category.OFFICE,true).isEmpty())
            scenario.onActivity {
                vm.chooseCategory(Category.WHISPER)
                Assert.assertEquals(target,works.filtered(vm.category,false).single())
                vm.hideSamples(true)
                Assert.assertTrue(app.library.settings.value.hideSamples)
                vm.lock()
                vm.inspect(target)
                Assert.assertTrue(vm.confirmAge)
                vm.respondAge(false)
                Assert.assertNull(vm.selected)
                // The live classification takes priority over a stale cached copy of the same ID.
                vm.inspect(target.copy(rating=Rating.ALL))
                Assert.assertTrue(vm.confirmAge)
                vm.respondAge(false)
                vm.inspect(target.copy(id="unknown",rating=Rating.UNKNOWN))
                Assert.assertFalse(vm.confirmAge)
                Assert.assertNull(vm.selected)
                vm.inspect(target)
                vm.respondAge(true)
            }
            await("real parser on device") { vm.selected?.tracks?.size==1 }
            val work=vm.selected!!
            scenario.onActivity { vm.start(work,0,false) }
            await("Media3 streaming") { app.playback.state.value.playing && app.playback.position.value>1000L }
            Assert.assertTrue(app.hits.get()>0)
            Assert.assertFalse(app.playback.state.value.offline)
            scenario.onActivity {
                app.playback.toggle()
                app.playback.save()
                vm.enqueue(work,listOf(0))
            }
            await("WorkManager saved audio",200) { app.downloads.playable(work,0)!=null }
            val file=app.downloads.playable(work,0)!!
            Assert.assertArrayEquals(app.bytes, file.readBytes())
            app.offline=true
            val requests=app.requests.get()
            val restored=app.library.cache.value.works.single { it.id==work.id }
            val exported=File(app.cacheDir,"exported.wav").apply { delete() }
            scenario.onActivity {
                vm.inspect(restored)
                Assert.assertEquals(work,vm.selected)
                vm.dismissDetail()
                vm.sharedText("分享 https://example.org/735")
                Assert.assertEquals(work,vm.selected)
                vm.pendingExport=vm.prepareExport(work,0)
                vm.exportTo(Uri.fromFile(exported))
                vm.start(restored)
                app.playback.seek(19000L)
                app.playback.changeSpeed(1.25f)
            }
            await("audio export") { exported.length()==app.bytes.size.toLong() }
            Assert.assertArrayEquals(app.bytes,exported.readBytes())
            exported.delete()
            await("local seek and play") {
                app.playback.state.value.playing && app.playback.state.value.offline &&
                    app.playback.position.value>19200L
            }
            Assert.assertEquals(requests,app.requests.get())
            scenario.onActivity {
                app.playback.sleepTimer(-1)
                Assert.assertEquals(-1L,app.playback.timeLeft.value)
                app.playback.seek(28000L)
            }
            await("end of track timer") { app.playback.timeLeft.value==0L && !app.playback.state.value.playing }
            app.offline=false
            app.withdrawn=true
            scenario.onActivity {
                app.playback.changeSpeed(1f)
                vm.inspect(work)
                if (app.library.favorites.value.none { it.id==restored.id }) app.library.toggle(restored)
                vm.refresh(adult=true)
            }
            await("withdrawal") { !vm.loadingSection(true) && vm.catalog.works.none { it.id==work.id } }
            scenario.onActivity {
                Assert.assertNull(vm.selected)
                Assert.assertNull(app.playback.state.value.item)
                Assert.assertNull(app.downloads.playable(work,0))
                Assert.assertTrue(file.exists())
                val retained=listOf(app.library.favorites.value,app.library.history.value.map { it.work },
                    app.downloads.items.value.map { it.work })
                retained.forEach { entries ->
                    Assert.assertFalse(entries.first { it.id==work.id }.allowed(true))
                }
                vm.inspect(restored)
                Assert.assertNull(vm.selected)
                Assert.assertFalse(vm.confirmAge)
                vm.start(restored)
                Assert.assertNull(app.playback.state.value.item)
                Assert.assertNull(vm.prepareExport(restored,0))
                app.downloads.clearExcluded()
                app.library.clearHistory()
                app.library.cache(Catalog())
                vm.lock()
                Assert.assertFalse(vm.unlocked)
                vm.start(soundscapes.first())
                vm.lock()
                Assert.assertTrue(app.playback.state.value.item?.work?.builtIn==true)
                app.playback.close()
            }
            await("file removal") { !file.exists() }
            // Exercise closing during service startup before starting an actual local recording.
            SystemClock.sleep(600)
            scenario.onActivity { vm.start(soundscapes.first()) }
            await("bundled audio playback",15) { app.playback.state.value.playing && app.playback.position.value>500 }
            scenario.onActivity {
                vm.requestAge {}
                vm.respondAge(true)
                vm.lock()
                Assert.assertTrue(app.playback.state.value.playing)
                app.playback.close()
            }
            app.offline=false
        }
    }
}
