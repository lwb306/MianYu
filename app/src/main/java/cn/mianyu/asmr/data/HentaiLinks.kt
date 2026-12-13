package cn.mianyu.asmr.data

import java.util.Locale
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Only the site's observed rankings are valid. Weekly navigation lives inside one HTML page. */
enum class HentaiChart(val title:String, internal val filter:String?=null, internal val asmrOnly:Boolean=false) {
    WEEKLY("本周人气"),
    POPULAR("站点热门","popular"),
    VIEWS("全站浏览","most-viewed"),
    ASMR_VIEWS("ASMR 浏览","most-viewed",true),
    LONGEST("长音频","longest");

    val address = if (filter==null) (HentaiLinks.ROOT+"今週人気の").toHttpUrl().toString()
        else (if (asmrOnly) HentaiLinks.DEFAULT else HentaiLinks.ROOT)+"?filter="+filter
}

/** Separate from RSS. Site pages may never redirect into arbitrary public media, or vice versa. */
object HentaiLinks {
    const val ROOT = "https://hentaiasmr.moe/"
    const val ORIGIN = "hentaiasmr.moe"
    const val DEFAULT = ROOT+"category/asmr"
    private val root = ROOT.toHttpUrl()
    private val pages = setOf(ORIGIN, "www.$ORIGIN")
    private const val PARTNER = "raw.kiko-play-niptan.one"
    private val calendar = Regex("""\d{4}-\d{2}-\d{2}""")
    private val bucket = Regex("""\d{1,10}-\d{1,10}""")
    private const val CODE_CDN = "cdn3.$ORIGIN"
    private const val POST_CDN = "cdn16.$ORIGIN"
    private val audio = setOf("cdn.$ORIGIN", "cdn-otome.$ORIGIN", CODE_CDN, POST_CDN)
    private val directOnly = setOf(PARTNER, CODE_CDN, POST_CDN)
    private const val CODE = """(?:rj|bj|vj|d_)[0-9]{1,12}"""
    private val number=Regex(CODE,RegexOption.IGNORE_CASE)
    private val detail=Regex("""/($CODE)(?:-[^/?#\\]+)?\.html/?""", RegexOption.IGNORE_CASE)
    private val lists=Regex("""/(?:category/(?:asmr|chinese|english|otome)|tag/asmr)(?:/page/[1-9]\d{0,3})?/?""")
    private val searchPath=Regex("""/(?:page/[1-9]\d{0,3}/?)?""")
    private val share=Regex("""https://(?:www\.)?hentaiasmr\.moe/$CODE(?:-[^\s?#/\\]{1,2048}?)?\.html/?(?=[?#\s，。；、）)》】"'<>]|$)""",RegexOption.IGNORE_CASE)
    private val encodedDot=Regex("""(?i)%2e""")
    private val invalid=Regex("""(?i)%(?:00|2f|5c|0d|0a|23|3f|25)|%(?![0-9a-f]{2})""")
    private val audioPath=Regex("""(?i)/(?:[a-z0-9._-]+/){1,6}[a-z0-9_().-]+\.(?:mp3|m4a|aac|ogg|flac|wav|opus)""")
    private fun resolve(raw: String,base: String=ROOT): HttpUrl? {
        val input=raw.trim()
        if (input.length !in 1..3072 || input.any { it.code<32 || it=='\\' } ||
            input.startsWith("///") || input.startsWith("http:",true) || '@' in input.substringBefore('?') ||
            input.contains("/../") || encodedDot.containsMatchIn(input.substringBefore('?'))) return null
        val parent=if (base==ROOT) root else base.toHttpUrlOrNull() ?: return null
        val url=parent.resolve(input)?.newBuilder()?.fragment(null)?.build() ?: return null
        if (!SiteLinks.valid(url) || invalid.containsMatchIn(url.encodedPath) || "//" in url.encodedPath ||
            url.pathSegments.any { s -> s.any { it.code < 32 } }) return null
        return url
    }
    fun work(value: String): String? {
        val raw=value.trim()
        val url=resolve(if (number.matches(raw)) "/"+raw.lowercase(Locale.ROOT)+".html" else raw) ?: return null
        if (url.host !in pages || !detail.matches(url.encodedPath)) return null
        // Title-bearing slugs are canonical, not interchangeable with a guessed /RJ.html.
        return url.newBuilder().query(null).build().toString()
    }
    fun shared(text: String): String? = share.find(text.take(4096))?.value?.let(::work)
    fun id(page: String): String? = work(page)?.toHttpUrlOrNull()?.let {
        detail.matchEntire(it.encodedPath)?.groupValues?.get(1)?.lowercase(Locale.ROOT)
    }
    fun search(term: String): String? {
        val q=term.trim()
        if (q.length !in 1..80 || q.any { it.code < 32 }) return null
        return root.newBuilder().addQueryParameter("s",q).build().toString()
    }
    private val weeklyPath=HentaiChart.WEEKLY.address.toHttpUrl().encodedPath
    private val pageSuffix=Regex("""/page/[1-9]\d{0,3}$""")
    private fun chart(url:HttpUrl):HentaiChart? {
        if (url.host !in pages) return null
        val path=url.encodedPath.trimEnd('/')
        if (path==weeklyPath && url.query==null) return HentaiChart.WEEKLY
        val section=path.replace(pageSuffix,"")
        if (section!="" && section!="/category/asmr") return null
        return HentaiChart.entries.firstOrNull {
            it.filter!=null && it.asmrOnly==section.isNotEmpty() && url.encodedQuery=="filter="+it.filter
        }
    }
    internal fun chart(address:String):HentaiChart? = resolve(address)?.let { chart(it) }

    // Not a general API client. Build bounded public metadata URLs only from IDs on the weekly page.
    private const val metadataPrefix=ROOT+"wp-json/wp/v2/posts?include="
    internal fun weeklyMetadata(ids:List<Long>):String? {
        if (ids.size !in 1..100 || ids.any { it !in 1..999999999999L } || ids.distinct().size!=ids.size)
            return null
        return metadataPrefix+ids.joinToString(",")+"&per_page="+ids.size+"&_fields=id,link,class_list"
    }
    internal fun isWeeklyMetadata(address:String):Boolean {
        if (address.length>1600 || !address.startsWith(metadataPrefix)) return false
        val ids=address.removePrefix(metadataPrefix).substringBefore('&').split(',').map {
            it.toLongOrNull() ?: return false
        }
        return weeklyMetadata(ids)==address
    }
    fun listing(value: String,base: String=ROOT): String? {
        val url=resolve(value,base) ?: return null
        if (url.host !in pages) return null
        if (chart(url)!=null || url.query==null && lists.matches(url.encodedPath)) return url.toString()
        if (url.querySize!=1 || url.queryParameterName(0)!="s" || !searchPath.matches(url.encodedPath)) return null
        val term=url.queryParameter("s") ?: return null
        return url.toString().takeIf { search(term)!=null }
    }
    fun next(from: String, link: String): String? {
        val prior=listing(from)?.toHttpUrlOrNull() ?: return null
        val url=listing(link,from)?.toHttpUrlOrNull() ?: return null
        fun HttpUrl.section()=encodedPath.substringBefore("/page/").trimEnd('/')
        fun HttpUrl.page()=encodedPath.trimEnd('/').substringAfterLast("/page/","1").toIntOrNull() ?: 1
        return url.toString().takeIf {
            url.section()==prior.section() && chart(url)==chart(prior) &&
                url.queryParameter("s")==prior.queryParameter("s") &&
                url.page()==prior.page()+1
        }
    }
    /** Only accept published player layouts. The post number and the RJ code are distinct. */
    fun media(value: String, page: String?=null, post: Long?=null): String? {
        val url=resolve(value) ?: return null
        if (url.host==POST_CDN) {
            if (page?.let(::id)==null || post==null || post !in 1..999999999999L ||
                url.query!=null || url.encodedPath!="/audio/$post.mp3") return null
        } else if (url.host==CODE_CDN) {
            val code=page?.let(::id) ?: return null
            if (!code.startsWith("rj") || url.query!=null ||
                !url.encodedPath.equals("/asmr/$code.mp3",true)) return null
        } else if (url.host==PARTNER) {
            val code=page?.let(::id) ?: return null
            val pieces=url.pathSegments
            if (pieces.size !in 6..11 || pieces[0]!="media" || pieces[1]!="stream" ||
                !pieces[4].equals(code,true) || !code.startsWith("rj") || url.query!=null ||
                pieces.any { it.isBlank() || it=="." || it==".." || it.length>255 } ||
                !pieces.last().endsWith(".mp3",true)) return null
            if (when(pieces[2]) {
                    "daily" -> !calendar.matches(pieces[3])
                    "hvdb" -> !bucket.matches(pieces[3])
                    else -> true
                }) return null
        } else {
            if (url.host !in audio || !audioPath.matches(url.encodedPath)) return null
            val pieces=url.pathSegments
            if (post!=null && pieces.size>=3 && pieces[1].all { it.isDigit() } &&
                pieces[1]!=post.toString()) return null
            // Both RJ123.mp3 and RJ123-1.m4a must match the full code, including leading zeros.
            val stem=pieces.last().substringBeforeLast('.')
            val claimed=stem.substringBefore('-')
            if (page!=null && (claimed.startsWith("RJ",true) || number.matches(claimed)) &&
                !claimed.equals(id(page),true)) return null
        }
        return SiteLinks.media(url.toString())
    }
    internal fun networkHost(host:String) = host in pages || host in audio || host==PARTNER
    fun isCdn(url: HttpUrl) = url.host in audio || url.host==PARTNER
    fun referrer(url: HttpUrl,page: String?) = if (url.host==PARTNER) ROOT else page ?: ROOT
    fun identity(url: String) = url.substringBefore('?')
    fun permittedRedirect(old: String, target: String, stream: Boolean, page: String?=null, post: Long?=null): String? {
        val link=resolve(target,old)?.toString() ?: return null
        if (stream) {
            if (old.toHttpUrlOrNull()?.host in directOnly || link.toHttpUrlOrNull()?.host in directOnly) return null
            return media(link,page,post)
        }
        val code=id(old)
        if (code!=null) return work(link)?.takeIf { id(it)==code }
        val previous=listing(old)?.toHttpUrlOrNull() ?: return null
        val next=listing(link)?.toHttpUrlOrNull() ?: return null
        return next.toString().takeIf { previous.encodedPath.trimEnd('/')==next.encodedPath.trimEnd('/') &&
            chart(previous)==chart(next) && previous.queryParameter("s")==next.queryParameter("s") }
    }
}
