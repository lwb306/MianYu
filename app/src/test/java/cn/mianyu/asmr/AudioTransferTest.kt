package cn.mianyu.asmr

import cn.mianyu.asmr.data.*
import java.io.File
import kotlinx.coroutines.CancellationException
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AudioTransferTest {
    @get:Rule val dir = TemporaryFolder()
    private val target get() = File(dir.root,"song.ogg")
    private val source = "https://cdn.example.org/song.ogg"
    private val data = ByteArray(202000) { ((it*7+11)%255).toByte() }
    private fun client(respond: (Request)-> Response) = OkHttpClient.Builder()
        .addInterceptor(SourceInterceptor()).addInterceptor { respond(it.request()) }.build()
    private fun Request.reply(code: Int, body: ByteArray, type: String = "audio/ogg", range: String = "") =
        Response.Builder().request(this).protocol(Protocol.HTTP_1_1).code(code).message("Response")
            .header("ETag","\"unchanged\"")
            .apply { if (range.isNotEmpty()) header("Content-Range", range) }
            .body(body.toResponseBody(type.toMediaType())).build()

    @Test fun interruptionAndResume() {
        var active = true
        val calls = mutableListOf<Request>()
        val xfer = AudioTransfer(client {
            calls.add(it)
            if (calls.size == 1) it.reply(200,data) else {
                val n = it.header("Range")!!.substringAfter('=').substringBefore('-').toInt()
                assertEquals("\"unchanged\"",it.header("If-Range"))
                assertEquals("identity",it.header("Accept-Encoding"))
                it.reply(206,data.copyOfRange(n,data.size),range="bytes $n-${data.size-1}/${data.size}")
            }
        })
        assertThrows(CancellationException::class.java) {
            xfer.download(source,target, { active }) { n,_ -> if (n>0) active = false }
        }
        assertFalse(target.exists())
        assertTrue(File(target.path+".part").length() in 1L until data.size)
        assertEquals(data.size.toLong(),xfer.download(source,target))
        assertTrue(target.readBytes().contentEquals(data))
        assertFalse(File(target.path+".part").exists())
        xfer.download(source,target)
        assertEquals(2,calls.size)
    }

    @Test fun serverIgnoringRangeRestartsInsteadOfAppending() {
        File(target.path+".part").writeText("old data")
        File(target.path+".validator").writeText("\"old\"")
        AudioTransfer(client { it.reply(200,data) }).download(source,target)
        assertArrayEquals(data,target.readBytes())
    }

    @Test fun invalidRangeOnResumeRestartsSafely() {
        File(target.path+".part").writeText("old")
        File(target.path+".validator").writeText("\"unchanged\"")
        var count=0
        AudioTransfer(client {
            if (count++ == 0) it.reply(206,data,range="bytes 1-999/1000") else it.reply(200,data)
        }).download(source,target)
        assertEquals(2,count)
        assertArrayEquals(data,target.readBytes())
    }

    @Test fun htmlMasqueradingAsAudioIsNeverSaved() {
        assertThrows(SourceError::class.java) {
            AudioTransfer(client { it.reply(200,"<!DOCTYPE html> verification".toByteArray()) }).download(source,target)
        }
        assertFalse(target.exists())
    }

    @Test fun untrustedRedirectRejectedBeforeFollowingIt() {
        var calls=0
        val download = AudioTransfer(client {
            calls++
            it.reply(302,ByteArray(0)).newBuilder().header("Location","http://other.invalid/song.ogg").build()
        })
        assertThrows(SourceError::class.java) { download.download(source,target) }
        assertEquals(1,calls)
    }

    @Test fun cdnRedirectKeepsRangeWithoutForwardingPrivateHeaders() {
        val hosts=mutableListOf<String>()
        val client=client { req ->
            hosts.add(req.url.host)
            assertNull(req.header("Referer"))
            assertNull(req.header("Cookie"))
            assertEquals("bytes=512-",req.header("Range"))
            if (hosts.size==1) req.reply(302,ByteArray(0)).newBuilder()
                .header("Location","https://audio.example.net/test.ogg").build()
            else req.reply(206,data.copyOfRange(512,data.size),range="bytes 512-${data.size-1}/${data.size}")
        }
        File(target.path+".part").writeBytes(data.copyOfRange(0,512))
        File(target.path+".validator").writeText("\"unchanged\"")
        AudioTransfer(client).download(source,target)
        assertEquals(listOf("cdn.example.org","audio.example.net"), hosts)
        assertArrayEquals(data,target.readBytes())
    }

    @Test fun rejectedAudioNeverPromoted() {
        for (status in listOf(403,429,404,500)) {
            var calls=0
            val blocked=client { calls++; it.reply(status,ByteArray(0)) }
            assertThrows(SourceError::class.java) { AudioTransfer(blocked).download(source,target) }
            assertEquals(1,calls)
            assertFalse(target.exists())
        }
    }

    @Test fun insufficientSpaceDoesNotOverwritePartialOrPromoteFile() {
        val partial=File(target.path+".part").apply { writeText("partial") }
        val xfer=AudioTransfer(client { it.reply(200,data) }) { 100L }
        assertThrows(SourceError::class.java) { xfer.download(source,target) }
        assertEquals("partial",partial.readText())
        assertFalse(target.exists())
    }

    @Test fun rejectsInconsistentContentRange() {
        val xfer=AudioTransfer(client { it.reply(206,data,range="bytes 0-87/88") })
        assertThrows(SourceError::class.java) { xfer.download(source,target) }
        assertFalse(target.exists())
    }

    @Test fun rangeNoLongerAvailableRestartsOnce() {
        File(target.path+".part").writeText("old data")
        File(target.path+".validator").writeText("\"old\"")
        var calls=0
        val xfer=AudioTransfer(client {
            if (calls++==0) it.reply(416,byteArrayOf()) else {
                assertNull(it.header("Range"))
                it.reply(200,data)
            }
        })
        xfer.download(source,target)
        assertEquals(2,calls)
        assertArrayEquals(data,target.readBytes())
    }
}
