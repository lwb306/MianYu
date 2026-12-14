package cn.mianyu.asmr

import cn.mianyu.asmr.data.*
import java.io.File
import java.security.MessageDigest
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.encodeToString
import okhttp3.*
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ApkTransferTest {
    @get:Rule val tmp=TemporaryFolder()
    private val installed get()=File(tmp.root,"base.apk")
    private val dir get()=File(tmp.root,"updates")
    private val head=ByteArray(140_001) { (it%97).toByte() }
    private val model=ByteArray(180_003) { (it%127).toByte() }
    private val gap=ByteArray(41) { 45 }
    private val sound=ByteArray(72_007) { (it%43).toByte() }
    private val end=ByteArray(9003) { (it%7).toByte() }
    private val target=head+model+gap+sound+end
    private fun sha(bytes:ByteArray)=MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { "%02x".format(it) }
    private val a=ReusableEntry("assets/model.mymz",head.size.toLong(),model.size.toLong(),sha(model))
    private val b=ReusableEntry("assets/sounds/rain.ogg",a.offset+a.size+gap.size,sound.size.toLong(),sha(sound))
    private val release=Release(BuildConfig.APPLICATION_ID,123,"1.2.3","new.apk",
        target.size.toLong(),sha(target),reuse=listOf(a,b))
    private val calls=mutableListOf<String?>()
    private var transferred=0L
    private var bad=""
    private var free=Long.MAX_VALUE

    @Before fun setup() { zip() }

    private fun zip(first:ByteArray=model, compress:Boolean=false) {
        ZipOutputStream(installed.outputStream()).use { zip ->
            for ((path,bytes) in listOf(b.entry to sound,a.entry to first)) {
                val e=ZipEntry(path)
                if (!compress) {
                    e.method=ZipEntry.STORED
                    e.size=bytes.size.toLong()
                    e.compressedSize=e.size
                    e.crc=CRC32().apply { update(bytes) }.value
                }
                zip.putNextEntry(e)
                zip.write(bytes)
                zip.closeEntry()
            }
        }
    }

    private fun transfer():ApkTransfer {
        val client=siteClient().newBuilder().addInterceptor { chain ->
            val req=chain.request()
            assertSame(UpdateRequest,req.tag(UpdateRequest::class.java))
            assertEquals(UpdateOrigin.apkUrl(BuildConfig.UPDATE_BASE,release),req.url.toString())
            assertEquals("identity",req.header("Accept-Encoding"))
            val range=req.header("Range")
            calls+=range
            val bounds=range?.removePrefix("bytes=")?.split('-')?.map { it.toInt() } ?: listOf(0,target.lastIndex)
            val (lo,hi)=bounds
            val data=target.copyOfRange(lo,hi+1)
            val payload=when (bad) {
                "ignored" -> target
                "short" -> data.copyOf(data.size-1)
                "long" -> data.copyOf(data.size+1)
                "corrupt" -> data.apply { this[0]=11 }
                else -> data
            }
            transferred+=payload.size
            val code=when {
                bad=="redirect" -> 302
                range==null || bad=="ignored" -> 200
                else -> 206
            }
            Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(code).message("Test")
                .apply {
                    if (bad=="redirect") header("Location","https://other.example.org/test.apk")
                    if (bad=="encoded") header("Content-Encoding","gzip")
                    if (code==206 && bad!="missing") {
                        val start=if (bad=="wrong") lo+1 else lo
                        val total=if (bad=="total") target.size+1 else target.size
                        header("Content-Range","bytes "+start+"-"+hi+"/"+total)
                    }
                }.body(payload.toResponseBody()).build()
        }.build()
        return ApkTransfer(installed,dir,client) { free }
    }

    @Test fun exactGapsOnlyEvenAfterOffsetsAndOrderChange() {
        val worker=transfer()
        val plan=worker.plan(codec.decodeFromString<Release>(codec.encodeToString(release)))
        assertTrue(calls.isEmpty())
        assertEquals(listOf(a,b),plan.entries)
        assertEquals((head.size+gap.size+end.size).toLong(),plan.transferBytes)
        val counts=mutableListOf<Long>()
        val file=worker.assemble(plan) { counts+=it }
        assertArrayEquals(target,file.readBytes())
        assertEquals(plan.transferBytes,transferred)
        assertEquals(transferred,counts.last())
        assertTrue(counts.zipWithNext().all { (x,y) -> x<y })
        assertEquals(listOf("bytes=0-140000","bytes=320004-320044","bytes=392052-401054"),calls)
        val cached=worker.plan(release)
        assertTrue(cached.cached)
        assertEquals(0L,cached.transferBytes)
        assertEquals(file,worker.assemble(cached))
        assertEquals(3,calls.size)
    }

    @Test fun changedResourceWithSameNameAndLengthIsDownloaded() {
        zip(model.copyOf().apply { this[12]=29 })
        val worker=transfer()
        val plan=worker.plan(release)
        assertEquals(listOf(b),plan.entries)
        assertEquals(release.size-sound.size,plan.transferBytes)
        assertArrayEquals(target,worker.assemble(plan).readBytes())
        assertEquals(2,calls.size)
        assertEquals(plan.transferBytes,transferred)
    }

    @Test fun oldManifestAndUnusableBasePermitConfirmedFullDownload() {
        val worker=transfer()
        zip(compress=true)
        assertFalse(worker.plan(release).incremental)
        installed.writeText("invalid")
        assertFalse(worker.plan(release).incremental)
        zip()
        val json=codec.encodeToString(release).substringBefore(",\"reuse\"")+"}"
        val plan=worker.plan(codec.decodeFromString<Release>(json))
        assertEquals(release.size,plan.transferBytes)
        assertArrayEquals(target,worker.assemble(plan).readBytes())
        assertEquals(listOf<String?>(null),calls)
    }

    @Test fun invalidRangeNeverFallsBackOrHandsOffAnApk() {
        val worker=transfer()
        val plan=worker.plan(release)
        for (mode in listOf("ignored","short","long","missing","wrong","total","encoded","redirect")) {
            bad=mode
            val before=calls.size
            assertThrows(SourceError::class.java) { worker.assemble(plan) }
            assertEquals(before+1,calls.size)
            assertNotNull(calls.last())
            assertFalse(dir.listFiles().orEmpty().any { it.extension=="apk" })
        }
        bad=""
        assertArrayEquals(target,worker.assemble(ApkPlan(release,emptyList())).readBytes())
        assertNull(calls.last())
    }

    @Test fun corruptedGapOrCacheCannotPassTheTargetHash() {
        val worker=transfer()
        bad="corrupt"
        val plan=worker.plan(release)
        assertThrows(SourceError::class.java) { worker.assemble(plan) }
        assertTrue(dir.listFiles().orEmpty().isEmpty())
        bad=""
        val file=worker.assemble(plan)
        val cached=worker.plan(release)
        file.writeBytes(target.copyOf().apply { this[42]=0 })
        assertThrows(SourceError::class.java) { worker.assemble(cached) }
        assertFalse(file.exists())
        assertFalse(worker.plan(release).cached)
    }

    @Test fun interruptedNetworkTransferResumesAtFirstMissingByteAcrossRestarts() {
        val worker=transfer()
        val initial=worker.plan(release)
        var received=0L
        assertThrows(CancellationException::class.java) {
            worker.assemble(initial) {
                received=it
                throw CancellationException("pause")
            }
        }
        val next=transfer()
        val resumed=next.plan(release)
        assertTrue(received in 1L until a.offset)
        assertEquals(received,resumed.resume)
        assertEquals(initial.transferBytes-resumed.resume,resumed.transferBytes)
        assertEquals(worker.remaining(initial),resumed)
        assertEquals(0L,next.plan(release.copy(sha256="7".repeat(64))).resume)
        assertArrayEquals(target,next.assemble(resumed).readBytes())
        assertEquals("bytes="+received+"-140000",calls[1])
    }

    @Test fun interruptedInsideLocalAssetOrAfterLastByteDoesNotRepeatDownloads() {
        val worker=transfer()
        val part=File(dir,"apk-123-"+release.sha256+".part")
        dir.mkdirs()
        part.writeBytes(target.copyOf(head.size+3210))
        val resumed=worker.plan(release)
        assertEquals((gap.size+end.size).toLong(),resumed.transferBytes)
        assertEquals(3210L,resumed.spans.first().start-a.offset)
        assertArrayEquals(target,worker.assemble(resumed).readBytes())
        assertEquals(2,calls.size)
        dir.listFiles()!!.single().renameTo(part)
        val done=worker.plan(release)
        assertEquals(0L,done.transferBytes)
        assertArrayEquals(target,worker.assemble(done).readBytes())
        assertEquals(2,calls.size)
    }

    @Test fun vanishedPartialDoesNotIncreaseAnApprovedDownload() {
        val worker=transfer()
        val plan=worker.plan(release)
        assertThrows(CancellationException::class.java) {
            worker.assemble(plan) { throw CancellationException() }
        }
        val resumed=worker.plan(release)
        dir.listFiles()!!.single().delete()
        assertThrows(SourceError::class.java) { worker.assemble(resumed) }
        assertEquals(1,calls.size)
        assertEquals(plan.transferBytes,worker.remaining(resumed).transferBytes)
    }

    @Test fun damagedResumedTailRechecksLocalEntriesBeforeOfferingAnotherDownload() {
        val worker=transfer()
        dir.mkdirs()
        val part=File(dir,"apk-123-"+release.sha256+".part")
        part.writeBytes(target.copyOf((b.offset+b.size).toInt()).apply { this[512]=100 })
        val resumed=worker.plan(release)
        assertEquals(end.size.toLong(),resumed.transferBytes)
        assertFalse(resumed.incremental)
        assertThrows(SourceError::class.java) { worker.assemble(resumed) }
        val retry=worker.remaining(resumed)
        assertEquals(0L,retry.resume)
        assertEquals(listOf(a,b),retry.entries)
        assertEquals(1,calls.size)
        assertArrayEquals(target,worker.assemble(retry).readBytes())
    }

    @Test fun manifestValidationHappensBeforeUsingPathsOrNetwork() {
        val worker=transfer()
        val badBlocks=listOf(
            listOf(b,a),listOf(a,b.copy(offset=a.offset+1)),listOf(a,b.copy(entry=a.entry)),
            listOf(a.copy(offset=Long.MAX_VALUE)),listOf(a.copy(size=Long.MAX_VALUE)),
            listOf(a.copy(size=0L)),listOf(a.copy(offset=-1)),listOf(b.copy(offset=release.size)),
            listOf(a.copy(entry="assets/../x")),listOf(a.copy(entry="assets//x")),
            listOf(a.copy(entry="/lib/name.so")),listOf(a.copy(entry="classes.dex")),
            listOf(a.copy(sha256="A".repeat(64))), List(49) { a }
        )
        for (blocks in badBlocks) assertThrows(SourceError::class.java) {
            worker.plan(release.copy(reuse=blocks))
        }
        assertThrows(SourceError::class.java) { worker.plan(release.copy(sha256="../abc")) }
        assertTrue(calls.isEmpty())
        assertFalse(dir.exists())
    }

    @Test fun checksRebuiltSpaceBeforeNetworkAndOnlyReservesTheUnwrittenTail() {
        val worker=transfer()
        val plan=worker.plan(release)
        free=plan.transferBytes+1048576L
        val error=assertThrows(SourceError::class.java) { worker.assemble(plan) }
        assertEquals("安装包保存空间不足",error.message)
        assertTrue(calls.isEmpty())
        val partial=File(dir,"apk-123-"+release.sha256+".part")
        val prefix=target.size-end.size
        partial.writeBytes(target.copyOf(prefix))
        free=end.size+1048576L
        val resumed=worker.plan(release)
        assertEquals(end.size.toLong(),resumed.transferBytes)
        assertArrayEquals(target,worker.assemble(resumed).readBytes())
        assertEquals(1,calls.size)
        free=0L
        assertArrayEquals(target,worker.assemble(worker.plan(release)).readBytes())
        assertEquals(1,calls.size)
    }

    @Test fun completeButCorruptPartialIsNotReportedAsReady() {
        val worker=transfer()
        dir.mkdirs()
        val partial=File(dir,"apk-123-"+release.sha256+".part")
        partial.writeBytes(target.copyOf().apply { this[55]=76 })
        val plan=worker.plan(release)
        assertEquals(0L,plan.resume)
        assertTrue(plan.transferBytes>0 && plan.incremental)
        assertFalse(partial.exists())
        assertTrue(calls.isEmpty())
    }

    @Test fun cleanupOnlyTouchesObsoleteOwnedUpdates() {
        dir.mkdirs()
        fun cache(name:String)=File(dir,name).apply { writeText("example") }
        val keep=cache("other.apk")
        val old=cache("apk-122-"+release.sha256+".apk")
        val part=cache("apk-122-"+release.sha256+".part")
        val current=cache("apk-123-"+release.sha256+".part")
        val legacy=cache("next.apk")
        ApkTransfer.cleanup(dir,122)
        assertTrue(keep.exists() && current.exists())
        assertFalse(old.exists() || part.exists() || legacy.exists())
    }
}
