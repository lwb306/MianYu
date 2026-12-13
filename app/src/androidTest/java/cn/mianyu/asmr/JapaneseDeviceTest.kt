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
import cn.mianyu.asmr.translation.NativeJapanese
import cn.mianyu.asmr.translation.JapaneseWeights
import java.security.MessageDigest
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** All pages, metadata and sound are local fixtures. No translator service or site is required. */
@RunWith(AndroidJUnit4::class)
class JapaneseDeviceTest {
    @get:Rule val ui=createEmptyComposeRule()
    private val app get()=ApplicationProvider.getApplicationContext<DeviceApp>()

    @Test fun legacyTranslationMappingRestoresEveryWeightAndLeavesNoScratchFile() {
        val restored=JapaneseWeights.fileMapping(app)
        assertTrue(restored.isDirect && restored.isReadOnly)
        assertEquals(JapaneseWeights.SIZE,restored.remaining())
        val md=MessageDigest.getInstance("SHA-256")
        md.update(restored)
        assertEquals("62ffe15ac269883606c41787b725463b41888ecc724d7ed89a6883910144d654",
            md.digest().joinToString("") { "%02x".format(it) })
        assertFalse(app.cacheDir.listFiles().orEmpty().any { it.name.startsWith("weights-") })
    }

    @Test fun directOfflineInferenceAndCancellation() {
        val prior=app.offline
        app.offline=true
        try {
            val model=NativeJapanese(app)
            val requests=app.requests.get()
            assertNull(model.predict("耳かき") { true })
            val forest=model.predict("森の奥にある小さなお店") { false }.orEmpty()
            assertFalse("Unable to load native model", model.unavailable.value)
            assertTrue(forest, "森林" in forest && "店" in forest)
            val rest=model.predict("今夜はゆっくり休んでね") { false }.orEmpty()
            assertTrue(rest, "晚" in rest && "休息" in rest)
            var checked=0
            assertNull(model.predict("静かな図書館で本を読む音") { ++checked>3 })
            assertTrue(checked>3)
            val library=model.predict("静かな図書館で本を読む音") { false }.orEmpty()
            assertTrue(library, "图书馆" in library && "声音" in library)
            assertEquals(requests,app.requests.get())
        } finally {
            app.offline=prior
        }
    }

    private fun expect(text:String) {
        ui.waitUntil(timeoutMillis=20000) {
            ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun capture(name:String) {
        if (InstrumentationRegistry.getArguments().getString("fixtureScreens")!="yes") return
        ui.waitForIdle()
        SystemClock.sleep(650)
        val shot=requireNotNull(InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot())
        try {
            File(app.cacheDir,"fixture-$name.png").outputStream().use {
                assertTrue(shot.compress(Bitmap.CompressFormat.PNG,100,it))
            }
        } finally { shot.recycle() }
    }

    @Test fun siteDetailTagsTracksAndPlayingSwitchWithoutChangingTheSource() {
        val original="【ASMR】雨の日の小さな約束"
        val translated="【ASMR】雨天的小约定"
        app.offline=false
        app.siteBlocked=false
        app.siteFault=0
        app.sessionUnlocked=false
        val prior=app.library.settings.value
        val prefs=app.getSharedPreferences("site_ha_1",Context.MODE_PRIVATE)
        prefs.edit().clear().apply()
        app.library.update(Settings(checkUpdates=false))
        app.library.cache(Catalog())
        app.library.clearHistory()
        app.japaneseFixture=true
        val initial=app.siteRequests.get()
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                lateinit var vm:MainViewModel
                scenario.onActivity {
                    vm=ViewModelProvider(it)[MainViewModel::class.java]
                    vm.openSite()
                    assertTrue(vm.confirmAge && !vm.unlocked)
                    assertNull(vm.translations.cached(original,true))
                    assertEquals(initial,app.siteRequests.get())
                    vm.respondAge(true)
                }
                expect(translated)
                assertEquals(original,vm.site.shelf.cards.single().title)
                assertEquals(initial+1,app.siteRequests.get())
                capture("japanese-list")
                ui.onNodeWithText("原文").performClick()
                expect(original)
                assertFalse(Library(app).settings.value.translateJapanese)
                assertNull(vm.translations.cached(original,true))
                assertEquals(initial+1,app.siteRequests.get())
                ui.onNodeWithText(original).performClick()
                expect("日语标签")
                expect("耳かき")
                expect("右耳の耳かき")
                val work=requireNotNull(vm.selected)
                assertEquals(original,work.title)
                assertEquals(Rating.SITE,work.rating)
                assertTrue(work.itemLabels.contains("睡眠導入"))
                assertEquals(3,work.tracks.size)
                val requests=app.siteRequests.get()
                capture("japanese-original")
                val inDetail=hasAnyAncestor(hasTestTag("detail-language"))
                ui.onNode(hasText("译文") and inDetail).performClick()
                expect("右耳采耳")
                expect("左耳采耳")
                expect("助眠")
                expect(translated)
                assertTrue(Library(app).settings.value.translateJapanese)
                assertEquals(work,vm.selected)
                assertEquals(requests,app.siteRequests.get())
                capture("japanese-chinese")
                ui.onNodeWithText("右耳采耳").performClick()
                ui.waitUntil(timeoutMillis=20000) { app.playback.state.value.playing && app.playback.position.value>600 }
                val before=app.playback.position.value
                val media=app.siteMedia.get()
                val inPlayer=hasAnyAncestor(hasTestTag("player-language"))
                ui.onNode(hasText("原文") and inPlayer).performClick()
                expect("右耳の耳かき")
                ui.waitUntil(timeoutMillis=10000) { app.playback.position.value>before+400 }
                assertEquals(work.key(0),app.playback.state.value.item?.key)
                assertTrue(app.playback.state.value.playing)
                ui.onNode(hasText("译文") and inPlayer).performClick()
                expect("右耳采耳")
                assertEquals(media,app.siteMedia.get())
                assertFalse(app.playback.state.value.offline)
                assertEquals("右耳の耳かき",app.playback.state.value.item?.track?.name)
                ui.waitUntil(timeoutMillis=20000) {
                    ui.onAllNodes(hasText(translated) and hasTestTag("player-work")).fetchSemanticsNodes().isNotEmpty()
                }
                capture("japanese-player")
                ui.onNodeWithText("播放列表").performScrollTo().performClick()
                expect("附赠音轨")
                expect("左耳采耳")
                ui.onNodeWithText("左耳采耳").performClick()
                ui.waitUntil(timeoutMillis=10000) { app.playback.state.value.item?.key==work.key(1) }
                assertTrue(app.downloads.items.value.none { it.work.id==work.id })
                scenario.onActivity {
                    vm.lock()
                    assertFalse(vm.unlocked)
                    assertNull(vm.translations.cached(original,true))
                    assertNull(vm.selected)
                    assertNull(app.playback.state.value.item)
                    assertFalse(vm.site.visible)
                }
            }
        } finally {
            InstrumentationRegistry.getInstrumentation().runOnMainSync { app.playback.close() }
            app.japaneseFixture=false
            app.sessionUnlocked=false
            prefs.edit().clear().apply()
            app.library.update(prior)
            app.library.clearHistory()
        }
    }
}
