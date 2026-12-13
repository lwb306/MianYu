package cn.mianyu.asmr.data

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.CancellationException
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Only the pathname returned by a successful transfer is playable. Keep the adjacent .part file
 * and validator on an interrupted request so the next run can safely request the remaining bytes.
 */
class AudioTransfer(
    private val client: OkHttpClient,
    private val sitePage: String? = null,
    private val sitePostId: Long? = null,
    // Supplied by the Android worker. Only existing free space is used; an offline save should
    // not evict unrelated applications' caches just to make room.
    private val availableSpace: (File) -> Long = { Long.MAX_VALUE },
) {
    companion object {
        private val range = Regex("""bytes (\d+)-(\d+)/(\d+|\*)""", RegexOption.IGNORE_CASE)
    }

    fun download(
        source: String, target: File,
        active: () -> Boolean = { true }, progress: (Long, Long) -> Unit = { _,_ -> }
    ): Long {
        val url = SiteLinks.media(source) ?: throw SourceError("音频链接不受支持")
        val part = File(target.path + ".part")
        val validator = File(target.path + ".validator")
        target.parentFile?.mkdirs()
        if (target.length() > 0) return target.length()
        val lastTag = if (validator.isFile) validator.readText().take(512) else ""
        val resumed = part.length() > 0 && lastTag.isNotBlank()

        fun ensureActive() {
            if (!active()) throw CancellationException("任务已暂停")
        }
        for (i in 0..1) {
            ensureActive()
            val offset = if (resumed && i == 0) part.length() else 0L
            val request = Request.Builder().url(url)
                .header("Accept","audio/*,video/*,application/octet-stream;q=0.8")
                .header("Accept-Encoding","identity")
                .apply {
                    if (offset > 0) header("Range","bytes=$offset-").header("If-Range",lastTag)
                    if (sitePage!=null) tag(HentaiRequest::class.java,HentaiRequest(sitePage,sitePostId,active))
                }
                .build()
            client.newCall(request).execute().use { response ->
                if (response.code == 416 && offset > 0) return@use
                if (!response.isSuccessful) throw SourceError("音频请求失败（HTTP ${response.code}）")
                val body = response.body ?: throw SourceError("音频内容为空")
                val type = body.contentType()?.type
                if (type != null && type !in setOf("audio","video") &&
                    body.contentType()?.subtype !in setOf("octet-stream","ogg","binary","x-flac"))
                    throw SourceError("服务器没有返回音频文件")
                val tag = response.header("ETag")?.takeUnless { it.startsWith("W/") }
                    ?: response.header("Last-Modified").orEmpty()
                val partial = response.code == 206
                val bounds = range.matchEntire(response.header("Content-Range").orEmpty())?.groupValues
                val rangeEnd = bounds?.get(2)?.toLongOrNull()
                val rangeTotal = bounds?.get(3)?.toLongOrNull()
                val invalidRange = bounds?.get(1)?.toLongOrNull()!=offset || rangeEnd==null || rangeTotal==null ||
                    rangeEnd<offset || rangeEnd>=rangeTotal ||
                    (body.contentLength()>=0 && body.contentLength()!=rangeEnd-offset+1)
                if (partial && (invalidRange || (offset > 0 && tag.isNotBlank() && lastTag != tag))) {
                    if (offset > 0) return@use
                    throw SourceError("下载范围异常，请重试")
                }
                val start = if (partial) offset else 0L
                val total = if (partial) requireNotNull(rangeTotal) else body.contentLength()
                if (total > 0 && total-start > availableSpace(requireNotNull(target.parentFile)))
                    throw SourceError("本机可用空间不足")
                if (start == 0L) {
                    val peek = response.peekBody(128).bytes()
                    val prefix = String(peek, Charsets.US_ASCII).trimStart()
                    if (peek.isEmpty() || prefix.startsWith("<") || prefix.startsWith("{") || prefix.startsWith("#EXTM3U"))
                        throw SourceError("服务器没有返回音频文件")
                }
                ensureActive()
                if (start == 0L) validator.delete()
                var received = start
                FileOutputStream(part,start != 0L).use { file ->
                    if (tag.isNotBlank()) validator.writeText(tag)
                    val input = body.byteStream()
                    val buffer = ByteArray(64 * 1024)
                    progress(received,total)
                    while (true) {
                        ensureActive()
                        val read = input.read(buffer)
                        if (read == -1) break
                        file.write(buffer,0,read)
                        received += read
                        progress(received,total)
                    }
                    file.fd.sync()
                }
                if (received == 0L || (total >= 0L && received != total))
                    throw IOException("传输中断")
                ensureActive()
                Files.move(part.toPath(),target.toPath(),StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE)
                validator.delete()
                return received
            }
        }
        throw SourceError("音频暂不可下载")
    }
}
