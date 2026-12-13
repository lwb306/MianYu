package cn.mianyu.asmr.data

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl

/** Only internal requests can carry this tag. A URL in a custom feed cannot grant itself
 * the playback headers of a site work or make arbitrary requests with its referrer. */
internal data class HentaiRequest(
    val page: String? = null, val post: Long? = null, val active: () -> Boolean
) {
    private val stream get() = page!=null
    fun execute(chain: Interceptor.Chain): Response {
        val original=chain.request()
        var address=original.url.toString()
        val metadata=!stream && HentaiLinks.isWeeklyMetadata(address)
        if (original.method!="GET" || (if (stream) HentaiLinks.media(address,page,post)!=address || HentaiLinks.work(page!!)!=page
            else !metadata && HentaiLinks.listing(address)!=address && HentaiLinks.work(address)!=address))
            throw SourceError("站点地址无效")
        repeat(4) {
            if (!active()) throw SourceError("本次站点访问已结束")
            val request=Request.Builder().url(address)
                .header("User-Agent","MianYu/1.6 (Android; ASMR player)")
                .header("Referer",HentaiLinks.referrer(address.toHttpUrl(),page))
                .header("Accept",when {
                    stream -> "audio/*,application/octet-stream;q=0.8"
                    metadata -> "application/json"
                    else -> "text/html,application/xhtml+xml"
                })
                .apply {
                    if (stream) {
                        header("Accept-Encoding","identity")
                        for (field in listOf("Range","If-Range")) original.header(field)?.let { header(field,it) }
                    }
                }.build()
            val reply=chain.proceed(request)
            if (!stream) return reply // Page redirects pass through the same pacing as every other page.
            if (reply.isRedirect) {
                val target=reply.use { it.header("Location")?.let { loc -> HentaiLinks.permittedRedirect(address,loc,true,page,post) } }
                address=target ?: throw SourceError("音频跳转到了不支持的站点")
            } else {
                try {
                    if (!active()) throw SourceError("本次站点访问已结束")
                    if (reply.code==416) return reply // The downloader can explicitly restart at zero.
                    checkCode(reply)
                    checkMedia(reply,request)
                    return reply
                } catch (e: Exception) {
                    reply.close()
                    throw e
                }
            }
        }
        throw SourceError("音轨跳转次数过多")
    }

    private fun checkMedia(reply: Response,request: Request) {
        val type=reply.body?.contentType()
        val valid=type!=null && (type.type=="audio" || type.toString().substringBefore(';') in
            setOf("application/octet-stream","application/ogg","application/x-flac","binary/octet-stream"))
        if (!valid || reply.code !in setOf(200,206) || reply.body?.contentLength()==0L ||
            !reply.header("Content-Encoding","identity").equals("identity",true))
            throw SourceError("站点没有返回可播放的音频")
        val offset=request.header("Range")?.substringAfter("bytes=")?.substringBefore('-')?.toLongOrNull() ?: 0L
        if (reply.code==206) {
            val bounds=range.matchEntire(reply.header("Content-Range").orEmpty())?.groupValues
            val begin=bounds?.get(1)?.toLongOrNull()
            val end=bounds?.get(2)?.toLongOrNull()
            val total=bounds?.get(3)?.toLongOrNull()
            val length=reply.body?.contentLength() ?: -1L
            if (begin!=offset || end==null || total==null || end<begin || end>=total || (length>=0 && end-begin+1!=length))
                throw SourceError("站点返回了错误的音频范围")
        }
        if (reply.code==200 || offset==0L) {
            val data=reply.peekBody(16).bytes()
            val start=String(data,Charsets.ISO_8859_1)
            val signature=listOf("ID3","RIFF","OggS","fLaC").any(start::startsWith) ||
                start.startsWith("ftyp",4) || (data.size>=2 && data[0].toInt() and 255==255 && data[1].toInt() and 224==224)
            if (!signature) throw SourceError("未识别到音频文件，请刷新音轨")
        }
    }

    companion object {
        private val range=Regex("""bytes (\d+)-(\d+)/(\d+)""",RegexOption.IGNORE_CASE)
        fun checkCode(reply: Response) {
            when {
                reply.header("cf-mitigated")=="challenge" ->
                    throw SiteHttpFailure(reply.code,"站点要求浏览器验证，已停止请求")
                reply.code in listOf(401,403) ->
                    throw SiteHttpFailure(reply.code,"站点限制访问或需要验证（HTTP "+reply.code+"）")
                reply.code==429 -> throw SiteHttpFailure(429,"请求过于频繁（HTTP 429），请稍后再试")
                reply.code in listOf(404,410) -> throw SiteHttpFailure(reply.code,"站点地址已失效（HTTP "+reply.code+"），请刷新列表或音轨")
                !reply.isSuccessful -> throw SiteHttpFailure(reply.code,"站点暂不可用（HTTP "+reply.code+"）")
            }
        }
    }
}

/** One bounded list/detail request at a time. Never fetch detail pages for a whole list. */
class HentaiSource(
    private val client: OkHttpClient,
    private val unlocked: () -> Boolean,
    private val intervalMs: Long = 2100L,
) {
    init {
        require(!client.followRedirects && !client.followSslRedirects)
    }
    private data class Page(val address:String, val html: String?=null)
    private val gate=Mutex()
    @Volatile private var nextNanos=0L
    private suspend fun request(url:String): Page {
        if (!unlocked()) throw SourceError("请先确认年龄")
        val req=Request.Builder().url(url).tag(HentaiRequest::class.java,HentaiRequest(active=unlocked)).build()
        val call=client.newCall(req)
        call.timeout().timeout(30,TimeUnit.SECONDS)
        return suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object: Callback {
                override fun onFailure(call: Call,e:IOException) = continuation.resumeWith(Result.failure(e))
                override fun onResponse(call: Call,response: Response) {
                    val result=runCatching {
                        response.use { reply ->
                            if (reply.isRedirect) {
                                val target=reply.header("Location")?.let { HentaiLinks.permittedRedirect(url,it,false) }
                                    ?: throw SourceError("站点跳转不匹配，已停止")
                                return@use Page(target)
                            }
                            if (reply.code==429) {
                                val seconds=reply.header("Retry-After")?.toLongOrNull()?.coerceIn(3,3600) ?: 60
                                nextNanos=System.nanoTime()+TimeUnit.SECONDS.toNanos(seconds)
                            }
                            HentaiRequest.checkCode(reply)
                            val body=reply.body ?: throw SourceError("站点响应为空")
                            val metadata=HentaiLinks.isWeeklyMetadata(url)
                            if (metadata) {
                                if (body.contentType()?.let { it.type=="application" && it.subtype=="json" }!=true)
                                    throw SourceError("站点未返回周榜分类信息")
                            } else if (body.contentType()?.subtype !in setOf("html","xhtml+xml"))
                                throw SourceError("站点未返回网页")
                            val max=if (metadata) 1024L*1024 else 4L*1024*1024
                            if (body.contentLength()>max || body.source().request(max+1)) throw SourceError("网页超过大小限制")
                            Page(url,body.string())
                        }
                    }
                    continuation.resumeWith(result)
                }
            })
        }
    }
    private suspend fun get(url:String): Page = gate.withLock {
        var address=url
        var redirects=0
        var canRetry=true
        val started=System.nanoTime()
        while (redirects<4) {
            currentCoroutineContext().ensureActive()
            if (!unlocked()) throw SourceError("本次站点访问已结束")
            val wait=TimeUnit.NANOSECONDS.toMillis(nextNanos-System.nanoTime())
            if (wait>intervalMs+1) throw SourceError("站点正在限流，请稍后再试")
            if (wait>=0) delay(wait+1)
            nextNanos=System.nanoTime()+TimeUnit.MILLISECONDS.toNanos(intervalMs)
            val page=try { request(address) } catch (e:IOException) {
                currentCoroutineContext().ensureActive()
                // One paced retry for a dropped socket, never replay HTTP errors or challenges.
                if (!canRetry || !unlocked() || !e.siteRetryable() ||
                    System.nanoTime()-started > TimeUnit.SECONDS.toNanos(8)) throw e
                canRetry=false
                continue
            }
            if (!unlocked()) throw SourceError("请先确认年龄")
            if (page.html!=null) return@withLock page
            address=page.address
            redirects++
        }
        throw SourceError("网页跳转次数过多")
    }
    suspend fun list(address:String): HentaiShelf = withContext(Dispatchers.IO) {
        val page=get(HentaiLinks.listing(address) ?: throw SourceError("不支持的站内列表"))
        val html=requireNotNull(page.html)
        if (HentaiLinks.chart(page.address)==HentaiChart.WEEKLY) {
            val weekly=HentaiParser.weekly(html)
            val batches=weekly.metadataUrls.map { url -> requireNotNull(get(url).html) }
            weekly.finish(batches)
        } else HentaiParser.list(page.address,html)
    }
    suspend fun detail(address:String): Work = withContext(Dispatchers.IO) {
        val page=get(HentaiLinks.work(address) ?: throw SourceError("请输入有效的作品地址或编号"))
        HentaiParser.detail(page.address,requireNotNull(page.html))
    }
}
