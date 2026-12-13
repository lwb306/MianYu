package cn.mianyu.asmr

import android.content.Context
import android.os.SystemClock
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import cn.mianyu.asmr.data.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Entirely local fixture data, tagged requests to the same Media3 and WorkManager paths as release. */
@RunWith(AndroidJUnit4::class)
class HentaiDeviceTest {
    private val app get()=ApplicationProvider.getApplicationContext<DeviceApp>()
    private lateinit var vm:MainViewModel
    private fun await(label:String,seconds:Int=35,condition:()->Boolean) {
        val until=SystemClock.elapsedRealtime()+seconds*1000L
        while (!condition()) {
            if (SystemClock.elapsedRealtime()>until)
                fail("Timed out: $label. Status="+vm.site.status+" issue="+vm.site.issue+
                    " player="+app.playback.state.value.error+" transfer="+app.downloads.items.value.firstOrNull()?.error)
            SystemClock.sleep(100)
        }
    }
    private fun captureFixture(name:String) {
        if (androidx.test.platform.app.InstrumentationRegistry.getArguments().getString("fixtureScreens")!="yes") return
        val inst=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
        inst.waitForIdleSync()
        // Allow toasts from the preceding test to leave the screen before collecting evidence.
        SystemClock.sleep(if (name=="site") 8500 else 1000)
        val shot=requireNotNull(inst.uiAutomation.takeScreenshot())
        java.io.File(app.cacheDir,"fixture-$name.png").outputStream().use {
            assertTrue(shot.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it))
        }
        shot.recycle()
    }
    @Test fun siteFailuresManualProbeAndRecovery() {
        app.offline=false
        app.siteBlocked=false
        app.sessionUnlocked=false
        app.getSharedPreferences("site_ha_1",Context.MODE_PRIVATE).edit().clear().apply()
        app.library.update(Settings(checkUpdates=false))
        val initial=app.siteRequests.get()
        val media=app.siteMedia.get()
        try {
            app.siteFault=1
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity {
                    vm=ViewModelProvider(it)[MainViewModel::class.java]
                    vm.openSite()
                    vm.respondAge(true)
                }
                await("failed DNS") { !vm.site.busy && vm.site.issue.contains("域名解析失败") }
                assertTrue(vm.site.issue.startsWith("站点列表") && vm.site.canDiagnose && vm.site.canRetry)
                assertTrue(vm.site.listFailed && vm.site.shelf.cards.isEmpty())
                assertEquals(initial+1,app.siteRequests.get())

                app.siteFault=2
                scenario.onActivity { vm.site.retry() }
                await("access denied") { !vm.site.busy && vm.site.issue.contains("HTTP 403") }
                assertEquals(initial+2,app.siteRequests.get())

                app.siteFault=0
                assertEquals(1,runBlocking(Dispatchers.Main) { vm.site.checkCategory() })
                assertEquals(initial+3,app.siteRequests.get())
                assertEquals(1,vm.site.shelf.cards.size)
                assertTrue(vm.site.issue.isEmpty() && !vm.site.listFailed && !vm.site.canRetry)
                assertEquals(SiteList.ASMR.address,app.lastSiteUrl)

                app.siteFault=3
                scenario.onActivity { vm.site.edit("fixtureSecret"); vm.site.submit() }
                await("failed search") { !vm.site.busy && vm.site.issue.contains("安全连接") }
                assertTrue(vm.site.issue.startsWith("站内搜索") && !vm.site.issue.contains("fixtureSecret"))
                assertEquals(initial+4,app.siteRequests.get())
                app.siteFault=0
                assertEquals(1,runBlocking(Dispatchers.Main) { vm.site.checkCategory() })
                assertEquals(SiteList.ASMR.address,app.lastSiteUrl)
                assertTrue(vm.site.shelf.cards.isEmpty() && vm.site.canRetry)
                assertEquals("fixtureSecret",vm.site.query)
                assertEquals(media,app.siteMedia.get())
                lateinit var pending:Job
                scenario.onActivity {
                    pending=CoroutineScope(Dispatchers.Main).launch(start=CoroutineStart.UNDISPATCHED) {
                        vm.site.checkCategory()
                    }
                    vm.lock()
                }
                runBlocking { pending.join() }
                assertTrue(pending.isCancelled)
                assertTrue(runCatching { runBlocking(Dispatchers.Main) { vm.site.checkCategory() } }.exceptionOrNull() is SourceError)
                assertEquals(initial+5,app.siteRequests.get())

                // Exercise the reverse ordering too: revocation wins before explicit job cancellation.
                scenario.onActivity {
                    vm.openSite()
                    vm.respondAge(true)
                    assertTrue(app.sessionUnlocked && !vm.site.busy)
                }
                app.siteFault=4
                val stopped=runCatching { runBlocking(Dispatchers.Main) { vm.site.checkCategory() } }
                assertTrue(stopped.exceptionOrNull() is kotlinx.coroutines.CancellationException)
                assertEquals(initial+6,app.siteRequests.get())
                scenario.onActivity {
                    vm.lock()
                    assertFalse(vm.site.visible)
                    assertTrue(vm.site.issue.isEmpty())
                }
            }
        } finally {
            app.siteFault=0
            app.sessionUnlocked=false
            app.lastSiteUrl=""
        }
    }

    @Test fun agePagePlaybackReorderOfflineAndWithdrawal() {
        app.offline=false
        app.siteBlocked=false
        app.reverse=false
        app.withdrawn=false
        app.sessionUnlocked=false
        app.getSharedPreferences("site_ha_1",Context.MODE_PRIVATE).edit().clear().apply()
        app.library.update(Settings(checkUpdates=false))
        app.library.cache(Catalog())
        app.library.clearHistory()
        app.downloads.items.value.filter { it.work.fromHentai }.forEach { app.downloads.remove(it) }
        app.library.favorites.value.filter { it.fromHentai }.forEach { app.library.toggle(it) }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { vm=ViewModelProvider(it)[MainViewModel::class.java] }
            await("feed loaded") { !vm.loading && vm.catalog.works.isNotEmpty() }
            val rss=vm.catalog
            val mediaBefore=app.siteMedia.get()
            val before=app.siteRequests.get()
            scenario.onActivity {
                vm.openSite()
                assertTrue(vm.confirmAge && vm.forSite)
                assertFalse(vm.site.visible)
                vm.respondAge(false)
                assertFalse(vm.site.visible)
                vm.sharedText("分享 "+app.sitePage)
                assertTrue(vm.confirmAge)
                vm.respondAge(false)
                assertNull(vm.selected)
                assertEquals(before,app.siteRequests.get())
                vm.openSite()
                vm.respondAge(true)
            }
            await("one site listing") { vm.site.visible && !vm.site.busy && vm.site.shelf.cards.size==1 }
            assertEquals(1,app.siteRequests.get()-before)
            captureFixture("site")
            val card=vm.site.shelf.cards.single()
            assertEquals(Rating.SITE,card.grade)
            assertEquals(rss,vm.catalog)
            scenario.onActivity { vm.site.inspectCard(card) }
            await("two site tracks") { vm.selected?.tracks?.size==2 }
            captureFixture("detail")
            val w=vm.selected!!
            assertEquals("ha_rj714",w.id)
            assertTrue(w.fromHentai && w.allowed(true) && !w.allowed(false))
            assertEquals("木块 1",w.tracks[0].name)
            assertEquals("木块 2",w.tracks[1].name)
            assertEquals(2,app.siteRequests.get()-before)
            assertEquals(mediaBefore,app.siteMedia.get())
            // Pause before returning to the main looper so the queued work cannot finish first.
            scenario.onActivity {
                vm.enqueue(w,listOf(0,1))
                vm.lock()
                val pending=vm.downloads.items.value.filter { it.work.id==w.id }
                assertEquals(2,pending.size)
                assertTrue(pending.all { it.phase==Phase.PAUSED })
                assertTrue(pending.none { it.work.allowed(vm.unlocked) })
                vm.openSite()
                vm.respondAge(true)
                assertTrue(vm.unlocked)
                vm.inspect(w)
                if (app.library.favorites.value.none { it.id==w.id && it.eligible }) vm.toggleFavorite(w)
                assertTrue(app.library.favorites.value.any { it.id==w.id && it.eligible })
                vm.start(w,0,false)
            }
            await("dedicated streaming") { app.playback.state.value.playing && app.playback.position.value>400 }
            assertTrue(app.siteMedia.get()>mediaBefore)
            assertEquals(0,app.invalidReferrer.get())
            assertFalse(app.playback.state.value.offline)
            scenario.onActivity { app.playback.jump(1) }
            await("second online track") { app.playback.state.value.item?.index==1 &&
                app.playback.state.value.playing && app.playback.position.value>400 }
            scenario.onActivity {
                app.playback.seek(9000)
                app.playback.save()
                vm.enqueue(w,listOf(0,1))
            }
            await("two complete downloads",140) { (0..1).all { vm.downloads.playable(w,it)!=null } }
            for (i in 0..1) assertArrayEquals(app.bytes,vm.downloads.playable(w,i)!!.readBytes())
            assertEquals(0,app.invalidReferrer.get())
            scenario.onActivity {
                app.playback.close()
                vm.showPlayer=false
                app.reverse=true
                vm.site.detail(app.sitePage)
            }
            await("refreshed playlist") { vm.selected?.tracks?.firstOrNull()?.name=="木块 2" }
            val changed=vm.selected!!
            assertEquals(w.key(1),changed.key(0))
            assertEquals(w.key(0),changed.key(1))
            assertEquals(0,app.library.history.value.first { it.work.id==w.id }.index)
            assertEquals(0,vm.downloads.items.value.first { it.key==w.key(1) }.index)
            assertEquals(2,vm.downloads.items.value.count { it.work.id==w.id && it.phase==Phase.DONE })
            val count=app.siteMedia.get()
            app.offline=true
            scenario.onActivity {
                assertArrayEquals(app.bytes,vm.prepareExport(changed,0)!!.open().use { it.readBytes() })
                vm.start(changed,0,false)
            }
            await("reordered offline playback") { app.playback.state.value.offline && app.playback.position.value>500 }
            assertEquals(count,app.siteMedia.get())
            scenario.onActivity {
                vm.lock()
                assertNull(vm.selected)
                assertFalse(vm.site.visible)
                assertTrue(vm.site.shelf.cards.isEmpty())
                assertNull(vm.play.state.value.item)
                assertNull(vm.downloads.playable(changed,0))
                assertNull(vm.prepareExport(changed,0))
                assertTrue(app.library.favorites.value.none { it.fromHentai && it.allowed(false) })
                assertTrue(app.library.history.value.none { it.work.fromHentai && it.work.allowed(false) })
                vm.openSite()
                vm.respondAge(true)
                assertEquals(1,vm.site.shelf.cards.size)
                vm.site.inspectCard(card)
                assertEquals(w.id,vm.selected?.id)
                vm.start(changed,1,false)
            }
            await("cached detail after unlock") { app.playback.state.value.offline && app.playback.position.value>400 }
            assertEquals(count,app.siteMedia.get())
            app.offline=false
            app.siteBlocked=true
            scenario.onActivity { vm.site.detail(app.sitePage) }
            await("withdrawal") { !vm.site.busy && !app.library.permitted(changed) }
            assertNull(app.playback.state.value.item)
            assertNull(vm.selected)
            assertTrue(vm.downloads.items.value.filter { it.work.id==w.id }.all { !it.work.eligible })
            assertTrue(app.library.favorites.value.none { it.id==w.id && it.eligible })
            assertEquals(rss,vm.catalog)
            scenario.onActivity {
                vm.lock()
                app.downloads.items.value.filter { it.work.id==w.id }.forEach { app.downloads.remove(it) }
            }
            app.siteBlocked=false
        }
    }
}
