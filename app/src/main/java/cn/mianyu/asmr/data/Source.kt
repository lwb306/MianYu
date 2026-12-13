package cn.mianyu.asmr.data

import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import kotlinx.serialization.Serializable
import okhttp3.*
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser

fun siteClient(): OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(10,TimeUnit.SECONDS)
    .readTimeout(25,TimeUnit.SECONDS)
    .followRedirects(false).followSslRedirects(false)
    .dns(PublicDns).addInterceptor(SourceInterceptor()).build()

@Serializable
data class Subscriptions(val feeds: List<String>,val adultFeeds: List<String> = emptyList())

private val published = DateTimeFormatter.RFC_1123_DATE_TIME

/** The same feed URL and GUID always yield the same ID as long as an episode keeps the same GUID. */
object Podcast {
    fun rating(show: String, item: String, title: String) = ContentLabels.rating(show,item,title)

    private val categories=setOf("category","itunes:category","media:category")
    private val metadata=setOf("itunes:keywords","media:rating","rating")
    private fun Element.fields(names: Set<String>) = children().asSequence().filter {
        it.tagName().lowercase() in names
    }.take(16).map { it.text().ifBlank { it.attr("text") }.trim().take(128) }.filter(String::isNotEmpty).toList()

    private fun duration(raw: String): Long {
        if (!Regex("""\d{1,6}(:\d{1,2}){0,2}""").matches(raw)) return 0
        return raw.split(':').fold(0L) { total,part -> total*60+part.toLong() }.takeIf { it in 0..604800 } ?: 0
    }

    private fun Element.childTag(key: String) = children().firstOrNull { it.tagName().equals(key,true) }
    private fun Element.field(key: String) = childTag(key)?.text()?.trim().orEmpty()
    private fun Element.image() = childTag("itunes:image")?.attr("href")?.takeIf(String::isNotBlank)
        ?: childTag("image")?.field("url").orEmpty()

    fun parse(url: String, xml: String): List<Work> {
        if (xml.length > 4194304 || xml.contains("<!DOCTYPE",true) || xml.contains("<!ENTITY",true))
            throw SourceError("不支持的订阅格式")
        val channel = Jsoup.parse(xml,"",Parser.xmlParser()).childTag("rss")?.childTag("channel")
            ?: throw SourceError("请填写包含音频的 RSS 2.0 订阅地址")
        val publisher = channel.field("title").take(80).ifBlank { "ASMR 音库" }
        val art = channel.image()
        val explicit = channel.field("itunes:explicit")
        val origin = url.stableId()
        val works = channel.children().asSequence().filter { it.tagName()=="item" }.mapNotNull { item ->
            val name = item.field("title").trim()
            if (name.isEmpty() || name.length>512) return@mapNotNull null
            val topics=item.fields(categories)
            val keywords=item.fields(metadata)
            val labels=topics+keywords
            val trailer=item.field("itunes:episodeType").equals("trailer",ignoreCase=true)
            val grade=if (trailer) Rating.UNKNOWN
                else ContentLabels.rating(explicit,item.field("itunes:explicit"),name,labels,publisher)
            val audio = item.children().asSequence().filter { it.tagName()=="enclosure" &&
                it.attr("type").startsWith("audio/",true) }.mapNotNull { SiteLinks.media(it.attr("url")) }
                .firstOrNull() ?: return@mapNotNull null
            val guid = item.field("guid").ifBlank { audio.substringBefore('?') }
            val id = "rss_" + (url+"\n"+guid).stableId()
            val date = runCatching { ZonedDateTime.parse(item.field("pubDate"),published).toEpochSecond() }
                .getOrDefault(0L).coerceAtLeast(0)
            val seconds = duration(item.field("itunes:duration"))
            Work(id, name, SiteLinks.resolve(item.field("link")) ?: url,
                labelVersion=ContentLabels.VERSION, categories=ContentLabels.categories(name,labels,grade==Rating.ALL),
                sample=ContentLabels.sample(name,labels), itemLabels=topics, itemKeywords=keywords,
                cover=SiteLinks.resolve(item.image().ifBlank { art }).orEmpty(), tags=listOf(publisher),
                seconds=seconds, rating=grade,
                tracks=listOf(Track(name,audio,seconds)), publisher=publisher, origin=origin,
                description=Jsoup.parseBodyFragment(item.field("description").take(3000)).text().take(480),
                publishedAt=date)
        }.distinctBy { it.id }.take(1000).toList()
        if (works.isEmpty()) throw SourceError("订阅里没有支持的 HTTPS 音频")
        return works
    }
}

class Source(private val client: OkHttpClient) {
    private fun request(url: String): String {
        val address = SiteLinks.resolve(url) ?: throw SourceError("请填写有效的 HTTPS 地址")
        val req = Request.Builder().url(address)
            .header("Accept","application/rss+xml,application/xml,text/xml").build()
        val call = client.newCall(req)
        call.timeout().timeout(24,TimeUnit.SECONDS)
        call.execute().use { response ->
            if (response.code!=200) throw SourceError("目录请求失败（HTTP ${response.code}）")
            val body = response.body ?: throw SourceError("没有返回目录")
            val max = 4194304L
            if (body.contentLength()>max || body.source().request(max+1)) throw SourceError("目录超过 4 MB")
            return body.string()
        }
    }

    suspend fun catalog(feeds: List<String>, old: Catalog, adult: Boolean=false): Catalog = withContext(Dispatchers.IO) {
        val urls = feeds.distinct()
        if (urls.size !in 1..8) throw SourceError("请设置 1 到 8 条订阅")
        val groups = urls.map { url -> async {
            try { Podcast.parse(url,request(url)) to null }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { old.works.filter { it.eligible && it.origin==url.stableId() } to e }
        } }.awaitAll()
        if (groups.all { it.second!=null }) throw requireNotNull(groups.first().second)
        // Apply the limit after filtering so mixed feeds cannot crowd out qualifying episodes.
        val eligible = groups.map { (entries,_) -> entries.filter { it.eligible && it.rating.restricted==adult }.take(60) }
        // Losing ASMR evidence must revoke bookmarks, downloads and playback even when age is unchanged.
        val observed = groups.filter { it.second==null }.flatMap { it.first }.associate {
            it.id to if (it.eligible) it.rating else Rating.UNKNOWN
        }
        val works = (0 until eligible.maxOf { it.size }).flatMap { i ->
            eligible.mapNotNull { it.getOrNull(i) }
        }.distinctBy { it.tracks.first().url }.distinctBy { it.id }
        Catalog(works=works, staleSources=groups.count { it.second!=null }, checkedAt=Instant.now().toEpochMilli(),
            observed=observed)
    }
}

fun Throwable.friendly(): String = when (this) {
    is SourceError -> message ?: "请稍后重试"
    is javax.net.ssl.SSLException -> "无法验证服务器证书，请检查设备时间或稍后重试"
    is SocketTimeoutException -> "连接超时，请稍后重试"
    is UnknownHostException -> "无法连接，请检查网络或订阅地址"
    is IOException -> "连接失败，请检查网络后重试"
    else -> "数据格式异常，请检查来源"
}
