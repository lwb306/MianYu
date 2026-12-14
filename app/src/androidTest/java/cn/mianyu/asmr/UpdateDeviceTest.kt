package cn.mianyu.asmr

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import cn.mianyu.asmr.data.*
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.serialization.encodeToString
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith

/** Reuse a sound from the installed APK. Synthetic update bytes can never be installed.
 * Includes an exact SHA match with a deliberately invalid Android package. */
@RunWith(AndroidJUnit4::class)
class UpdateDeviceTest {
    @get:Rule val ui=createEmptyComposeRule()
    private val app get()=ApplicationProvider.getApplicationContext<DeviceApp>()
    private val ranges=CopyOnWriteArrayList<String>()
    private val waiting=CountDownLatch(1)
    private val go=CountDownLatch(1)
    private val version=BuildConfig.VERSION_CODE+1L
    private val prefix=ByteArray(15_231) { 3 }
    private val suffix=ByteArray(21_000) { 9 }
    private val sound by lazy { app.assets.open("sounds/chime.ogg").use { it.readBytes() } }
    private val file by lazy { prefix+sound+suffix }
    private val start get()=prefix.size+sound.size
    private fun digest(data:ByteArray)=MessageDigest.getInstance("SHA-256").digest(data)
        .joinToString("") { "%02x".format(it) }
    private val release by lazy {
        Release(BuildConfig.APPLICATION_ID,version,"1.7.2-preview","sample.apk",file.size.toLong(),
            digest(file),"断点续传和安装确认测试",listOf(
                ReusableEntry("assets/sounds/chime.ogg",prefix.size.toLong(),sound.size.toLong(),digest(sound))))
    }

    private fun reply(req:Request,pause:Boolean):Response {
        val result=Response.Builder().request(req).protocol(Protocol.HTTP_1_1).message("Update fixture")
        if (req.url.encodedPath.endsWith(".json"))
            return result.code(200).body(codec.encodeToString(release).toResponseBody()).build()
        val range=req.header("Range")
        ranges+=range ?: "full"
        if (range==null || !pause) return result.code(200).body(file.toResponseBody()).build()
        val (from,to)=range.substringAfter('=').split('-').map { it.toInt() }
        if (from==start && waiting.count>0L) {
            waiting.countDown()
            check(go.await(30,TimeUnit.SECONDS))
        }
        return result.code(206).header("Content-Range","bytes "+from+"-"+to+"/"+file.size)
            .body(file.copyOfRange(from,to+1).toResponseBody()).build()
    }

    private fun runUpdate(pause:Boolean, block:(MainViewModel)->Unit) {
        val offline=app.offline
        val prefs=app.library.settings.value
        app.offline=false
        app.library.update(Settings(checkUpdates=false))
        val folder=File(app.cacheDir,"updates")
        fun removeFixture() {
            for (ext in listOf(".part",".apk")) File(folder,"apk-"+version+"-"+release.sha256+ext).delete()
        }
        removeFixture()
        app.updateReply={ reply(it,pause) }
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                lateinit var vm:MainViewModel
                scenario.onActivity {
                    vm=ViewModelProvider(it)[MainViewModel::class.java]
                    vm.updates.check(manual=true)
                }
                expect("增量更新")
                expect("本次下载 "+sizeText((prefix.size+suffix.size).toLong()))
                assertTrue(ranges.isEmpty())
                block(vm)
            }
        } finally {
            go.countDown()
            app.updateReply=null
            app.library.update(prefs)
            app.offline=offline
            removeFixture()
        }
    }

    private fun expect(text:String) {
        ui.waitUntil(20000) { ui.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }
    private fun tap(text:String) { ui.onNodeWithText(text).performScrollTo().performClick() }

    @Test fun rangeRefusalNeedsNewConfirmationAndInvalidApkIsNeverInstalled() = runUpdate(false) { vm ->
        tap("下载更新")
        expect("服务器未返回正确的更新片段")
        assertEquals(listOf("bytes=0-15230"),ranges.toList())
        tap("改用完整包 · "+sizeText(release.size))
        expect("完整更新")
        assertEquals(1,ranges.size)
        tap("下载更新")
        expect("安装包无效")
        assertEquals(listOf("bytes=0-15230","full"),ranges.toList())
        assertTrue(vm.updates.prompt)
        assertFalse(requireNotNull(vm.updates.plan).cached)
        tap("稍后")
    }

    @Test fun pauseAndRecheckReuseTheEntireCompletedPrefix() = runUpdate(true) { vm ->
        tap("下载更新")
        assertTrue(waiting.await(15,TimeUnit.SECONDS))
        tap("暂停下载")
        go.countDown()
        ui.waitUntil(20000) { vm.updates.progress<0 && !vm.updates.prompt }
        ui.runOnIdle { vm.updates.check(manual=true) }
        expect("断点续传")
        expect("本次下载 "+sizeText(suffix.size.toLong()))
        assertEquals(2,ranges.size)
        tap("继续下载")
        expect("安装包无效")
        val last="bytes="+start+"-"+file.lastIndex
        assertEquals(listOf("bytes=0-15230",last,last),ranges.toList())
        tap("稍后")
    }
}
