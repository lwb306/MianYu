package cn.mianyu.asmr.data

import cn.mianyu.asmr.BuildConfig
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import kotlinx.serialization.Serializable
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request

/** Offsets refer to the target APK after signing. Never extract an entry to a path. */
@Serializable
data class ReusableEntry(val entry:String, val offset:Long, val size:Long, val sha256:String) {
    companion object {
        private val path=Regex("""(?:assets|res|lib)/[a-zA-Z0-9._/-]{1,144}""")
        private val digest=Regex("[a-f0-9]{64}")

        fun validate(entries:List<ReusableEntry>, size:Long) {
            val seen=mutableSetOf<String>()
            var boundary=0L
            if (entries.size>48) throw SourceError("增量清单过长")
            for (e in entries) {
                if (!path.matches(e.entry) || e.entry.split('/').any { it.isEmpty() || it=="." || it==".." } ||
                    !seen.add(e.entry) || !digest.matches(e.sha256) || e.size !in 65536L..size ||
                    e.offset<boundary || e.offset>size-e.size)
                    throw SourceError("增量清单校验不通过")
                boundary=e.offset+e.size
            }
        }
    }
}

internal data class ApkSpan(val start:Long, val end:Long, val local:ReusableEntry?=null) {
    val length get()=end-start // end is exclusive
}

internal data class ApkPlan(val update:Release, val entries:List<ReusableEntry>,
                            val resume:Long=0, val cached:Boolean=false) {
    init {
        require(resume in 0L..update.size && entries==update.reuse.filter { it in entries })
    }
    val spans=buildList {
        var cursor=if (cached) update.size else resume
        for (e in entries) {
            if (e.offset+e.size<=cursor) continue
            if (cursor<e.offset) add(ApkSpan(cursor,e.offset))
            cursor=maxOf(cursor,e.offset)
            add(ApkSpan(cursor,e.offset+e.size,e))
            cursor=e.offset+e.size
        }
        if (cursor<update.size) add(ApkSpan(cursor,update.size))
    }
    val transferBytes=spans.filter { it.local==null }.sumOf { it.length }
    val incremental get()=entries.isNotEmpty()
}

/** Work on private cache files only. A local match is never a substitute for verifying
 * the complete APK and checking the installed package's signing identity. */
internal class ApkTransfer(
    private val installed:File,
    private val dir:File,
    private val client:OkHttpClient,
    private val base:String=BuildConfig.UPDATE_BASE,
    private val packageName:String=BuildConfig.APPLICATION_ID,
    private val availableBytes:(File)->Long
) {
    @Volatile private var pending:Call?=null
    fun cancel() { pending?.cancel() }

    private fun path(update:Release, suffix:String) =
        File(dir,"apk-"+update.versionCode+"-"+update.sha256+suffix)

    companion object {
        private val owned=Regex("""apk-([1-9]\d{0,18})-[a-f0-9]{64}\.(?:part|apk)""")
        fun cleanup(dir:File, installedCode:Long) {
            for (f in dir.listFiles().orEmpty()) {
                val code=owned.matchEntire(f.name)?.groupValues?.get(1)?.toLongOrNull()
                if (f.isFile && (f.name=="next.apk" || f.name=="next.part" ||
                    code!=null && code<=installedCode)) f.delete()
            }
        }
    }

    private fun matches(input:InputStream, expected:String, active:()->Unit):Boolean {
        val md=MessageDigest.getInstance("SHA-256")
        val bytes=ByteArray(65536)
        while (true) {
            active()
            val n=input.read(bytes)
            if (n<0) break
            md.update(bytes,0,n)
        }
        return md.digest().joinToString("") { "%02x".format(it) }==expected
    }

    private fun verified(file:File, update:Release, active:()->Unit) = try {
        file.isFile && file.length()==update.size &&
            file.inputStream().use { matches(it,update.sha256,active) }
    } catch (_:IOException) { false } // Android may evict a cache file at any time.

    /** Only read the installed base APK when the server actually has a newer release. */
    fun plan(update:Release, active:()->Unit={}):ApkPlan {
        update.validate(packageName)
        active()
        cleanup(dir,update.versionCode-1)
        val output=path(update,".apk")
        if (verified(output,update,active)) return ApkPlan(update,emptyList(),cached=true)
        if (output.isFile) output.delete()
        val part=path(update,".part")
        val resume=when {
            !part.isFile -> 0L
            part.length()<update.size -> part.length()
            verified(part,update,active) -> update.size
            else -> { part.delete(); 0L }
        }
        val candidates=update.reuse.filter { it.offset+it.size>resume }
        val matched=if (candidates.isEmpty() || !installed.isFile) emptyList() else try {
            ZipFile(installed).use { apk ->
                candidates.filter { block ->
                    active()
                    try {
                        val item=apk.getEntry(block.entry)
                        item!=null && item.method==ZipEntry.STORED && item.size==block.size &&
                            apk.getInputStream(item).use { matches(it,block.sha256,active) }
                    } catch (_:IOException) { false }
                }
            }
        } catch (_:IOException) { emptyList() }
        return ApkPlan(update,matched,resume)
    }

    /** If a prefix is lost, include matches it used to cover. Never start extra requests here. */
    fun remaining(previous:ApkPlan, active:()->Unit={}):ApkPlan {
        val update=previous.update
        val offset=path(update,".part").length().takeIf { it in 0L..update.size } ?: 0L
        if (previous.cached || offset<previous.resume || offset==update.size || path(update,".apk").exists())
            return plan(update,active)
        return previous.copy(resume=offset)
    }

    private fun network(update:Release, span:ApkSpan, active:()->Unit, use:(InputStream)->Unit) {
        val first=span.start
        val last=span.end-1
        val range=span.length!=update.size
        val request=Request.Builder().url(UpdateOrigin.apkUrl(base,update)).tag(UpdateRequest::class.java,UpdateRequest)
            .header("Accept-Encoding","identity")
            .apply { if (range) header("Range","bytes="+first+"-"+last) }.build()
        val call=client.newCall(request)
        pending=call
        try {
            active()
            call.timeout().timeout(10,TimeUnit.MINUTES)
            call.execute().use { response ->
                val body=response.body ?: throw SourceError("安装包响应为空")
                if (response.isRedirect || response.request.url!=request.url ||
                    !response.header("Content-Encoding","identity").equals("identity",true))
                    throw SourceError("更新服务器响应异常")
                if (range) {
                    val expected="bytes "+first+"-"+last+"/"+update.size
                    if (response.code!=206 || !expected.equals(response.header("Content-Range"),true))
                        throw SourceError("服务器未返回正确的更新片段")
                } else if (response.code!=200) throw SourceError("完整安装包下载失败")
                if (body.contentLength()>=0 && body.contentLength()!=span.length)
                    throw SourceError("更新片段大小不匹配")
                use(body.byteStream())
            }
        } finally { pending=null }
    }

    private fun local(apk:ZipFile, block:ReusableEntry, skip:Long, active:()->Unit, use:(InputStream)->Unit) {
        val item=apk.getEntry(block.entry) ?: throw SourceError("本机资源已变化")
        if (item.method!=ZipEntry.STORED || item.size!=block.size) throw SourceError("本机资源大小有误")
        apk.getInputStream(item).use { input ->
            var rest=skip
            while (rest>0) {
                active()
                val n=input.skip(rest)
                if (n<=0 || n>rest) throw SourceError("无法读取本机资源")
                rest-=n
            }
            use(input)
        }
    }

    /** A single sequential output. Only missing ranges cross the network. Interrupted
     * writes can be resumed, keyed by the target SHA-256, including inside an entry. */
    fun assemble(plan:ApkPlan, active:()->Unit={}, progress:(Long)->Unit={}):File {
        val update=plan.update
        update.validate(packageName)
        active()
        val output=path(update,".apk")
        if (plan.cached) {
            if (verified(output,update,active)) return output
            if (output.isFile) output.delete()
            throw SourceError("已缓存的安装包失效，请重试")
        }
        if (!dir.isDirectory && !dir.mkdirs()) throw SourceError("无法创建更新目录")
        val part=path(update,".part")
        if (plan.resume>0 && (!part.isFile || part.length()!=plan.resume))
            throw SourceError("更新缓存有变化，请重新确认下载大小")
        // Keep the confirmed prefix and allow a little overhead. No need to reclaim unrelated caches.
        val needed=update.size-plan.resume
        if (needed>0 && availableBytes(dir)<needed+1048576L) throw SourceError("安装包保存空间不足")
        val buffer=ByteArray(65536)
        var received=0L
        val source=if (plan.incremental) ZipFile(installed) else null
        source.use { apk ->
            FileOutputStream(part,plan.resume>0).use { out ->
                for (span in plan.spans) {
                    active()
                    fun append(input:InputStream) {
                        var left=span.length
                        while (left>0) {
                            active()
                            val n=input.read(buffer,0,minOf(buffer.size.toLong(),left).toInt())
                            if (n<=0) throw SourceError("更新传输中断，请继续下载")
                            out.write(buffer,0,n)
                            left-=n
                            if (span.local==null) {
                                received+=n
                                progress(received)
                            }
                        }
                        if (input.read()!=-1) throw SourceError("更新片段超出预期长度")
                    }
                    if (span.local==null) network(update,span,active,::append)
                    else local(requireNotNull(apk),span.local,span.start-span.local.offset,active,::append)
                }
                out.fd.sync()
            }
        }
        active()
        if (received!=plan.transferBytes || !verified(part,update,active)) {
            part.delete()
            throw SourceError("安装包校验失败，已丢弃本次文件")
        }
        active()
        if (output.exists() && !output.delete()) throw SourceError("无法替换已失效的安装包")
        if (!part.renameTo(output)) throw SourceError("保存安装包失败")
        return output
    }
}
