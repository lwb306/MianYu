package cn.mianyu.asmr

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import cn.mianyu.asmr.data.*
import java.io.File
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Local, neutral chart examples. No real works, site traffic, images or audio. */
internal object RankingFixture {
    const val singleUrl="https://cdn-otome.hentaiasmr.moe/pack1/RJ1714.wav"
    private fun row(n:Int,title:String,views:String,time:String,tag:String="") =
        """<article class="loop-video $tag" data-post-id="$n">
            <a href="/rj$n-soft.html" title="$title"><span class="views">$views</span>
            <span class="duration">$time</span></a></article>"""
    private val first=row(1714,"榉木轻敲 ASMR","12K","01:00")
    private val skipped=row(1715,"访谈节目","9K","15:00")
    private val next=row(1716,"【ASMR】雨の日の小さな約束","8K","20:00")
    private val extra=row(1717,"手工纸的细语","6K","38:12")
    private val other=row(1718,"夜间书房 · 轻柔翻页","5K","26:04")
    private val weekly="""<div class="popular-container"><div id="pop-list" data-pages="2" data-current="1">
            $first$skipped$next</div><template class="pop-tpl" data-page="2">$extra$other</template></div>"""
    private val posts=(1718 downTo 1714).joinToString(",","[","]") { id ->
        val tags=when (id) {
            1716 -> ",\"tag-耳かき\",\"tag-囁き\""
            1717 -> ",\"tag-r18\""
            else -> ""
        }
        """{"id":$id,"link":"https://hentaiasmr.moe/rj$id-soft.html","class_list":["category-asmr"$tags]}"""
    }
    fun reply(url:HttpUrl):ResponseBody? {
        // Use a distinct work from the withdrawal and language tests, including its media identity.
        if (url.encodedPath=="/rj1714-soft.html") return """
            <h2 class="entry-title">榉木轻敲 ASMR</h2>
            <article id="post-1714" class="category-asmr">
                <meta itemprop="duration" content="PT1M">
                <meta itemprop="contentURL" content="$singleUrl">
                <script>jwplayer("player").setup({file:"$singleUrl",title:"木块轻敲"});</script>
            </article>""".toResponseBody("text/html; charset=utf-8".toMediaType())
        if (url.toString()==HentaiLinks.weeklyMetadata((1714L..1718L).toList()))
            return posts.toResponseBody("application/json; charset=utf-8".toMediaType())
        val type=HentaiLinks.chart(url.toString()) ?: return null
        if (type==HentaiChart.WEEKLY) return weekly.toResponseBody("text/html; charset=utf-8".toMediaType())
        val second=url.encodedPath.endsWith("/page/2")
        val rows=when {
            second -> first+row(1719,"玻璃杯敲击","8K","25:00","category-asmr")
            type==HentaiChart.POPULAR -> skipped+first
            type==HentaiChart.LONGEST -> row(1720,"旅途 · 轻声耳语","10K","05:42:00","category-asmr")
            else -> row(1721,"双耳采耳 · 午夜慢调","1.2M","52:18","category-asmr")+
                row(1722,"森林小屋 · 轻敲木盒","486K","28:13","category-asmr")+skipped+
                row(1723,"绒毛刷与轻声耳语","305K","01:15:30","category-asmr")+first
        }
        val link=if (second) "" else {
            val path=if (type==HentaiChart.ASMR_VIEWS) "/category/asmr" else ""
            val filter=url.encodedQuery
            """<link rel="next" href="$path/page/2"><a href="$path/page/2?$filter">2</a>"""
        }
        return """<main><div class="videos-list">$rows</div>$link</main>"""
            .toResponseBody("text/html; charset=utf-8".toMediaType())
    }
}

@RunWith(AndroidJUnit4::class)
class HentaiRankingDeviceTest {
    @get:Rule val ui=createEmptyComposeRule()
    private val app get()=ApplicationProvider.getApplicationContext<DeviceApp>()
    private fun expect(value:String) {
        ui.waitUntil(timeoutMillis=25000) { ui.onAllNodesWithText(value).fetchSemanticsNodes().isNotEmpty() }
    }
    private fun click(value:String) {
        expect(value)
        ui.onNodeWithText(value).performClick()
    }
    private fun capture(name:String) {
        if (InstrumentationRegistry.getArguments().getString("fixtureScreens")!="yes") return
        ui.waitForIdle()
        SystemClock.sleep(700)
        val image=requireNotNull(InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot())
        try {
            File(app.cacheDir,"fixture-ranking-$name.png").outputStream().use {
                assertTrue(image.compress(Bitmap.CompressFormat.PNG,100,it))
            }
        } finally { image.recycle() }
    }
    @Test fun rankingSwitchPagingCacheDetailsAndLock() {
        val prefs=app.getSharedPreferences("site_ha_1",Context.MODE_PRIVATE)
        val prior=app.library.settings.value
        prefs.edit().clear().apply()
        app.sessionUnlocked=false
        app.siteBlocked=false
        app.siteFault=0
        app.offline=false
        app.rankingFixture=true
        app.library.update(Settings(checkUpdates=false))
        app.library.cache(Catalog())
        app.library.clearHistory()
        val before=app.siteRequests.get()
        val media=app.siteMedia.get()
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                lateinit var vm:MainViewModel
                scenario.onActivity {
                    vm=ViewModelProvider(it)[MainViewModel::class.java]
                    vm.openSite()
                    assertTrue(vm.confirmAge && !vm.unlocked)
                    assertEquals(before,app.siteRequests.get())
                    vm.respondAge(true)
                }
                expect("共 1 部")
                assertEquals(before+1,app.siteRequests.get())
                click("排行榜")
                expect("本周人气")
                expect("12K 浏览")
                expect("【ASMR】雨天的小约定")
                assertEquals(before+3,app.siteRequests.get())
                assertEquals(listOf(1,3,4,5),vm.site.shelf.cards.map { it.rank })
                assertEquals(Rating.ADULT,vm.site.shelf.cards[2].grade)
                capture("weekly")
                click("原文")
                expect("【ASMR】雨の日の小さな約束")
                click("译文")
                click("本周人气")
                expect("切换榜单")
                expect("长音频")
                capture("picker")
                click("站点热门")
                expect("#2")
                assertEquals("12K",vm.site.shelf.cards.single().views)
                assertEquals(HentaiChart.POPULAR.address,app.lastSiteUrl)
                ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("加载下一页"))
                click("加载下一页")
                ui.waitUntil(timeoutMillis=15000) { vm.site.shelf.pages==2 && !vm.site.busy }
                assertEquals(listOf(2,4),vm.site.shelf.cards.map { it.rank })
                assertEquals(HentaiLinks.ROOT+"page/2?filter=popular",app.lastSiteUrl)
                click("排行榜")
                click("ASMR 浏览")
                expect("1.2M 浏览")
                assertEquals(HentaiChart.ASMR_VIEWS.address,app.lastSiteUrl)
                capture("views")
                val requests=app.siteRequests.get()
                click("ASMR 浏览")
                click("本周人气")
                expect("#1")
                assertEquals(requests,app.siteRequests.get())
                click("榉木轻敲 ASMR")
                ui.waitUntil(timeoutMillis=15000) { vm.selected!=null && !vm.site.busy }
                assertEquals(requests+1,app.siteRequests.get())
                assertEquals("ha_rj1714",vm.selected?.id)
                assertEquals("榉木轻敲 ASMR",vm.selected?.title)
                val item=requireNotNull(vm.selected)
                assertEquals(RankingFixture.singleUrl,item.tracks.single().url)
                assertEquals(media,app.siteMedia.get())
                click("开始播放")
                ui.waitUntil(timeoutMillis=20000) {
                    app.playback.state.value.playing && app.playback.position.value>500
                }
                assertTrue(app.siteMedia.get()>media)
                assertFalse(app.playback.state.value.offline)
                assertEquals(0,app.invalidReferrer.get())
                assertTrue(app.downloads.items.value.none { it.work.id==item.id })
                capture("single")
                scenario.onActivity { app.playback.close(); vm.showPlayer=false }
                val afterMedia=app.siteMedia.get()
                expect("12K 浏览")
                assertEquals(1,vm.site.shelf.cards.first().rank)
                app.siteFault=2
                scenario.onActivity { vm.site.refresh() }
                expect("当前显示上次读取的列表")
                assertTrue(vm.site.issue.startsWith("本周人气"))
                assertEquals(4,vm.site.shelf.cards.size)
                app.siteFault=0
                click("重试")
                ui.waitUntil(timeoutMillis=20000) { !vm.site.busy && vm.site.issue.isEmpty() }
                assertEquals(4,vm.site.shelf.cards.size)
                val last=app.siteRequests.get()
                scenario.onActivity { vm.site.refresh() }
                ui.waitUntil(timeoutMillis=10000) { app.siteRequests.get()>last }
                scenario.onActivity { vm.lock() }
                SystemClock.sleep(2400)
                assertEquals(last+1,app.siteRequests.get())
                assertEquals(afterMedia,app.siteMedia.get())
                assertFalse(vm.site.visible)
                assertTrue(vm.site.shelf.cards.isEmpty())
                ui.onNodeWithText("排行榜").assertDoesNotExist()
            }
        } finally {
            InstrumentationRegistry.getInstrumentation().runOnMainSync { app.playback.close() }
            app.rankingFixture=false
            app.siteFault=0
            app.sessionUnlocked=false
            prefs.edit().clear().apply()
            app.library.update(prior)
            app.library.clearHistory()
        }
    }
}
