package cn.mianyu.asmr.data

import java.time.Duration
import java.util.Locale
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser

@Serializable
data class HentaiCard(val page: String, val title: String, val labels: List<String>, val seconds: Long = 0) {
    @kotlinx.serialization.Transient val code: String=HentaiLinks.id(page).orEmpty()
    @kotlinx.serialization.Transient val id: String="ha_"+code
    @kotlinx.serialization.Transient val grade: Rating=ContentLabels.siteRating(title,labels)
    @kotlinx.serialization.Transient val accepted: Boolean=code.isNotBlank() && title.isNotBlank() && grade!=Rating.UNKNOWN && Asmr.accepts(title,labels)
}

@Serializable
data class HentaiShelf(val cards: List<HentaiCard> = emptyList(), val next: String? = null,
    val updated: Long = 0L, val pages: Int = 0) {
    fun append(page: HentaiShelf): HentaiShelf {
        val combined=(cards+page.cards).distinctBy { it.id }.take(360)
        return copy(cards=combined,next=page.next.takeIf { combined.size<360 && pages<29 },
            updated=page.updated,pages=pages+1)
    }
}

/** Parse static HTML and literal track objects only. Never run scripts, load frames or follow ads. */
object HentaiParser {
    private val space=Regex("""\s+""")
    private val prefix=Regex("""(?i)^\s*[\[【(]?(?:rj|bj|vj|d_)\d+[]】)]?\s*[-–—:：|]?\s*""")
    private val suffix=Regex("""(?i)\s+[-–—|·]\s*hentai\s*asmr(?:\.moe)?.*$""")
    private val postId=Regex("post-(\\d+)")
    private val push=Regex("""(?i)\bplaylist\s*\.\s*push\s*\(\s*\{""")
    private val single=Regex("""(?i)\bjwplayer\s*\([^)]{0,128}\)\s*\.\s*setup\s*\(\s*\{""")
    private val playArray=Regex("""(?i)["']?\bplaylist["']?\s*[:=]\s*\[""")
    private val defaultTitle=Regex("""(?i)(?:track|audio|音轨|トラック)[ _-]*\d+""")
    private val field=Regex("""(?i)(?:^|[,{])\s*['"]?(file|src|title|label|duration)['"]?\s*:\s*(['"])""")
    private val fieldNumber=Regex("""(?i)(?:^|[,{])\s*['"]?duration['"]?\s*:\s*(\d{1,6})""")
    private fun plain(input: String) = input.replace(space," ").trim()
    private fun title(raw: String) = plain(raw).replace(prefix,"").replace(suffix,"").trim()
    private fun time(raw: String): Long {
        val value=raw.trim()
        if (value.startsWith("PT",true)) return runCatching { Duration.parse(value).seconds }.getOrDefault(0).coerceIn(0,604800)
        if (value.length !in 1..12) return 0
        val parts=value.split(':')
        if (parts.size>3) return 0
        var secs=0L
        for ((i,part) in parts.withIndex()) {
            val n=part.toLongOrNull() ?: return 0
            if (n<0 || n>604800 || (i>0 && n>59)) return 0
            secs=secs*60+n
        }
        return secs.coerceIn(0,604800)
    }
    private fun doc(page: String,html: String): Document {
        if (html.length !in 1..4*1024*1024) throw SourceError("站点页面为空或过大")
        if (html.contains("cf-chl-",true) || html.contains("cf_chl_opt") ||
            html.contains("Just a moment...",true) || html.contains("Attention Required! | Cloudflare",true))
            throw SourceError("站点要求浏览器验证，已停止读取")
        val doc=Jsoup.parse(html,page)
        doc.select("base,iframe,form,template,noscript,aside,nav.menu,footer,script[src],.related-posts,.advertisement,.comments-area").remove()
        return doc
    }
    private fun labels(node: Element, doc: Document?=null): List<String> {
        val result=linkedSetOf<String>()
        fun add(raw: String) {
            val v=plain(raw)
            if (v.length in 1..120) result.add(v)
        }
        for (v in node.classNames()) {
            if (v.startsWith("tag-") || v.startsWith("category-")) {
                val tag=v.substringAfter('-')
                add(tag.toHttpUrlPart().replace('-',' '))
            }
            if (v in setOf("r18","all-ages","sfw","nsfw")) add(v)
        }
        for (item in node.select("a[rel~=tag],a[href*=/tag/],a[href*=/category/],.age,.age-rating,.rating-label,[itemprop=genre],[itemprop=contentRating],.tag")) {
            add(item.attr("content").ifBlank { item.text() })
            val u=node.baseUri().toHttpUrlOrNull()?.resolve(item.attr("href"))
            if (u!=null && u.host in setOf(HentaiLinks.ORIGIN,"www."+HentaiLinks.ORIGIN) &&
                u.pathSegments.firstOrNull() in setOf("category","tag"))
                u.pathSegments.getOrNull(1)?.let { add(it.replace('-',' ')) }
        }
        node.select("[data-rating],[data-age]").forEach { add(it.attr("data-rating"));add(it.attr("data-age")) }
        add(node.attr("data-age")); add(node.attr("data-rating"))
        doc?.select("meta[property=article:tag],meta[property=article:section],meta[itemprop=contentRating],meta[name=rating]")?.forEach {
            add(it.attr("content"))
        }
        if (result.size>100) throw SourceError("标签数量超过站点解析限制")
        return result.toList()
    }
    private fun String.toHttpUrlPart() = if ('%' in this) runCatching {
        java.net.URLDecoder.decode(replace("+","%2B"),"UTF-8")
    }.getOrDefault(this) else this

    fun list(page: String,html: String): HentaiShelf {
        val address=HentaiLinks.listing(page) ?: throw SourceError("不是支持的站内列表")
        val document=doc(address,html)
        val rows=document.select("article.loop-video, article.type-post, .work-card, .post-item")
        if (rows.isEmpty() && document.select(".no-results,.nothing-found,.not-found").isEmpty())
            throw SourceError("暂时无法识别站点列表，已保留上次结果")
        val found=linkedMapOf<String,HentaiCard>()
        for (row in rows.take(120)) {
            val link=row.select("a[href]").firstOrNull { HentaiLinks.work(it.attr("href"))!=null } ?: continue
            val url=HentaiLinks.work(link.attr("href")) ?: continue
            val raw=link.attr("title").ifBlank {
                row.selectFirst(".entry-title, .entry-header span:not(.rjcodes), h2,h3")?.text().orEmpty()
                    .ifBlank { row.selectFirst("img")?.attr("alt").orEmpty().ifBlank { link.text() } }
            }
            val name=title(raw)
            if (name.length !in 1..360) continue
            val seconds=time(row.selectFirst(".duration,[itemprop=duration]")?.let { it.attr("content").ifBlank { it.text() } }.orEmpty())
            val card=HentaiCard(url,name,labels(row),seconds)
            if (card.accepted) found.putIfAbsent(card.id,card)
        }
        val next=document.select("a[href*=/page/],link[rel=next]").asSequence()
            .mapNotNull { HentaiLinks.next(address,it.attr("href")) }.firstOrNull()
        return HentaiShelf(found.values.toList(),next,System.currentTimeMillis(),1)
    }

    /** Consume a bounded JS string literal. No eval, interpolation, calls, or string concatenation. */
    private fun literal(raw: String,at: Int): Pair<String,Int>? {
        val quote=raw[at]
        val text=StringBuilder()
        var i=at+1
        while (i<raw.length && i-at<=4096) {
            val c=raw[i++]
            if (c==quote) return Parser.unescapeEntities(text.toString(),false) to i
            if (c.code<32) return null
            if (c!='\\') { text.append(c); continue }
            val escaped=raw.getOrNull(i++) ?: return null
            when (escaped) {
                '\\','/','\'','"' -> text.append(escaped)
                'u','x' -> {
                    val count=if(escaped=='u') 4 else 2
                    if (i+count>raw.length) return null
                    val value=raw.substring(i,i+count).toIntOrNull(16) ?: return null
                    text.append(value.toChar())
                    i+=count
                }
                't','n','r' -> text.append(' ')
                else -> return null
            }
        }
        return null
    }
    private fun trackObject(raw: String): Track? {
        val values=mutableMapOf<String,String>()
        var after=0
        for (m in field.findAll(raw)) {
            if (m.range.first<after) continue
            val (value,end)=literal(raw,m.range.last) ?: return null
            val separator=raw.substring(end).trimStart().firstOrNull()
            if (separator!=null && separator !in listOf(',', '}')) return null
            after=end
            values[m.groupValues[1].lowercase(Locale.ROOT)]=value
        }
        val file=values["file"] ?: values["src"] ?: return null
        val name=values["title"] ?: values["label"] ?: ""
        val duration=values["duration"] ?: fieldNumber.find(raw)?.groupValues?.get(1).orEmpty()
        return Track(plain(name),file,time(duration))
    }
    // Current player uses playlist.push({file, image, title}). Older themes use a literal array.
    private fun objects(script: String): Sequence<String> = sequence {
        if (script.length>512*1024 || !script.contains("playlist",true)) return@sequence
        val starts=push.findAll(script).take(121).map { it.range.last }
        for (start in starts) {
            val end=script.indexOf('}',start)
            if (end in (start+1)..(start+8192)) yield(script.substring(start,end+1))
        }
        if (!script.contains("jwplayer",true)) return@sequence
        for (m in playArray.findAll(script).take(3)) {
            var next=m.range.last+1
            for (i in 0..120) {
                while (next<script.length && (script[next].isWhitespace() || script[next]==',')) next++
                if (script.getOrNull(next)!='{') break
                val end=script.indexOf('}',next)
                if (end !in (next+1)..(next+8192)) break
                yield(script.substring(next,end+1))
                next=end+1
            }
        }
    }

    fun detail(page: String,html: String): Work {
        val address=HentaiLinks.work(page) ?: throw SourceError("请使用作品页的 HTTPS 链接或作品编号")
        val document=doc(address,html)
        val code=HentaiLinks.id(address) ?: throw SourceError("缺少作品编号")
        val canonical=document.selectFirst("link[rel=canonical]")?.let {
            HentaiLinks.work(it.attr("href"))?.takeIf { url -> HentaiLinks.id(url)==code }
                ?: throw SourceError("作品页编号与请求不一致")
        } ?: address
        val main=document.selectFirst("article[id^=post-]:not(.loop-video), article.single, main, #primary")
            ?: throw SourceError("无法识别作品正文")
        main.select(".loop-video,.related,.related-videos,.comments,.post-navigation").remove()
        val name=title(document.selectFirst(".entry-header .entry-title, h2.entry-title, h1.entry-title")?.text().orEmpty()
            .ifBlank { document.selectFirst("meta[property=og:title]")?.attr("content").orEmpty() })
        if (name.length !in 1..360) throw SourceError("没有可识别的作品标题")
        val tags=labels(main,document)
        val rating=ContentLabels.siteRating(name,tags)
        if (rating==Rating.UNKNOWN || !Asmr.accepts(name,tags)) throw SiteExcluded()
        val post=postId.matchEntire(main.id())?.groupValues?.get(1)
        val tracks=linkedMapOf<String,Track>()
        fun add(t: Track) {
            val media=HentaiLinks.media(t.url,canonical) ?: return
            val pieces=media.toHttpUrlOrNull()?.pathSegments.orEmpty()
            if (post!=null && pieces.size>=3 && pieces[1].all { it.isDigit() } && pieces[1]!=post) return
            val identity=HentaiLinks.identity(media)
            if (identity in tracks) return
            if (tracks.size>=120) throw SourceError("此作品音轨过多，请在原站查看")
            val label=plain(t.name)
            if (label.length>300 || ContentLabels.siteRating(label,emptyList())==Rating.UNKNOWN) throw SiteExcluded()
            val display=if (label.isBlank() || defaultTitle.matches(label))
                "音轨 "+(tracks.size+1).toString().padStart(2,'0') else label
            tracks[identity]=Track(display,media,t.seconds)
        }
        for (node in main.select("script:not([src])")) {
            val script=node.data()
            if (!script.contains("jwplayer",true) && !script.contains("track-list",true)) continue
            for (raw in objects(script)) trackObject(raw)?.let(::add)
        }
        if (tracks.isEmpty()) {
            for (node in main.select("audio[src],audio source[src],.track[data-audio],#track-list [data-file]")) {
                add(Track(node.attr("data-title").ifBlank { node.attr("title") },
                    node.attr("src").ifBlank { node.attr("data-audio").ifBlank { node.attr("data-file") } },
                    time(node.attr("data-duration"))))
            }
        }
        if (tracks.isEmpty()) {
            // Single-track pages use setup({ file, ... }) and repeat id=tracking-url on both
            // an HTML download manager and the actual file. Do not open the wrapper.
            val first=main.selectFirst("meta[itemprop=contentURL]")?.attr("content")
                ?.let { HentaiLinks.media(it,canonical) }
            val direct=main.select("a[id=tracking-url].button-track[href]").mapNotNull {
                HentaiLinks.media(it.attr("href"),canonical)
            }.toSet()
            for (node in main.select("script:not([src])")) {
                val script=node.data()
                if (script.length>512*1024) continue
                for (match in single.findAll(script).take(3)) {
                    val start=match.range.last
                    val end=script.indexOf('}',start)
                    if (end !in (start+1)..(start+8192)) continue
                    val candidate=trackObject(script.substring(start,end+1)) ?: continue
                    val url=HentaiLinks.media(candidate.url,canonical) ?: continue
                    if (first!=null && first!=url || direct.isNotEmpty() && url !in direct) continue
                    add(candidate)
                }
            }
            if (tracks.isEmpty() && first!=null && (direct.isEmpty() || first in direct)) add(Track("",first))
        }
        if (tracks.isEmpty()) throw SourceError("作品页没有可用的公开音轨")
        val total=time(main.selectFirst("meta[itemprop=duration]")?.attr("content").orEmpty())
        val list=tracks.values.map { if (tracks.size==1 && it.seconds==0L) it.copy(seconds=total) else it }
        val work=Work("ha_"+code,name,canonical, tags=tags, seconds=total, rating=rating, tracks=list,
            publisher="HentaiASMR",origin=HentaiLinks.ORIGIN,labelVersion=ContentLabels.VERSION,
            categories=ContentLabels.categories(name,tags),sample=ContentLabels.sample(name,tags),itemLabels=tags)
        if (!work.eligible) throw SiteExcluded()
        return work
    }
    fun acceptsWork(work: Work): Boolean = !work.builtIn && work.fromHentai &&
        work.rating in setOf(Rating.ADULT, Rating.SITE) && work.tracks.size in 1..120 &&
        HentaiLinks.work(work.page)==work.page && work.id=="ha_"+HentaiLinks.id(work.page) &&
        ContentLabels.siteRating(work.title,work.itemLabels)==work.rating &&
        work.tracks.all { HentaiLinks.media(it.url,work.page)==it.url && ContentLabels.siteRating(it.name,emptyList())!=Rating.UNKNOWN } &&
        work.tracks.distinctBy { HentaiLinks.identity(it.url) }.size==work.tracks.size
}

class SiteExcluded : SourceError("这部作品未通过 ASMR 类型或年龄检查")
