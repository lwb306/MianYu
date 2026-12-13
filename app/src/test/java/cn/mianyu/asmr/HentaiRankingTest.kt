package cn.mianyu.asmr

import cn.mianyu.asmr.data.*
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

class HentaiRankingTest {
    private val base=HentaiLinks.ROOT
    private val weekly=HentaiChart.WEEKLY.address
    private val popular=HentaiChart.POPULAR.address
    private val views=HentaiChart.ASMR_VIEWS.address
    private fun row(id:Int,name:String="静静的夜晚",css:String="",count:String="4K") =
        """<article class="loop-video $css" data-post-id="$id">
        <a href="/rj$id-soft.html" title="$name"><span class="views"><i></i>$count</span>
        <span class="duration">02:22:58</span><header class="entry-header"><span>$name</span></header></a></article>"""
    private val raw="""<div class="popular-container"><nav class="pop-pager"><a href="?pg=2">Next</a></nav>
        <div id="pop-list" data-current="1" data-pages="2">""" +
        row(1)+row(2)+row(3,"ASMR 播客访谈")+
        """</div><template class="pop-tpl" data-page="2">"""+
        row(4,"耳かき",count="1.2M")+row(5,"ASMR",count="invalid")+row(6,"ASMR")+
        """</template><template>"""+row(7,"ASMR")+"</template></div><aside>"+row(8,"ASMR")+"</aside>"
    private fun post(id:Int,css:String="category-asmr",url:String=base+"rj$id-soft.html") =
        """{"id":$id,"link":"$url","class_list":["type-post","$css"]}"""
    private val json=listOf(post(6,"tag-school-uniform"),post(5,url=base+"rj5-other.html"),post(4,"tag-r18"),
        post(3),post(2),post(1,"tag-sound")).joinToString(",","[","]")
    private fun html(rows:String,extra:String="") =
        """<main class="site-main"><div class="videos-list">$rows</div>$extra</main>"""

    private fun HentaiParser.WeeklyPage.finish(body:String)=finish(listOf(body))

    @Test fun knownPagesOnlyAndNoCrossChartNavigation() {
        assertEquals(5,SiteList.rankings.map { it.path }.distinct().size)
        HentaiChart.entries.forEach {
            assertEquals(it.address,HentaiLinks.listing(it.address))
            assertEquals(it,HentaiLinks.chart(it.address))
        }
        assertEquals(weekly,HentaiLinks.listing("/今週人気の"))
        assertEquals(weekly+"/",HentaiLinks.permittedRedirect(weekly,"/今週人気の/",false))
        assertEquals(base+"page/2?filter=popular",HentaiLinks.next(popular,"/page/2?filter=popular"))
        assertEquals(HentaiLinks.DEFAULT+"/page/2?filter=most-viewed",
            HentaiLinks.next(views,"/category/asmr/page/2?filter=most-viewed"))
        for (bad in listOf("page/0?filter=popular","page/10000?filter=popular","?filter=random",
            "?s=term&filter=popular","?filter=popular&filter=longest","?filter=popular&","?pg=2",
            "今週人気の/page/2","category/asmr?filter=popular","category/english?filter=most-viewed",
            "other?filter=popular","wp-json/wp/v2/posts","?filter=popular%00")) {
            assertNull(bad,HentaiLinks.listing(base+bad))
        }
        for (bad in listOf("/page/2","/page/3?filter=popular","/page/2?filter=most-viewed",
            "https://else.invalid/page/2?filter=popular","/page/2?s=popular")) assertNull(HentaiLinks.next(popular,bad))
        assertNull(HentaiLinks.next(views,"/category/asmr/page/2"))
        assertNull(HentaiLinks.next(HentaiLinks.DEFAULT,"/category/asmr/page/2?filter=most-viewed"))
        assertNull(HentaiLinks.permittedRedirect(views,HentaiLinks.DEFAULT,false))
        assertNull(HentaiLinks.permittedRedirect(popular,HentaiChart.VIEWS.address,false))
    }
    @Test fun metadataIsNotAUserListAndAcceptsOnlyOneBoundedShape() {
        val url=requireNotNull(HentaiLinks.weeklyMetadata(listOf(2L,8L)))
        assertTrue(HentaiLinks.isWeeklyMetadata(url))
        assertNull(HentaiLinks.listing(url))
        assertNull(HentaiLinks.work(url))
        assertNull(HentaiLinks.permittedRedirect(url,weekly,false))
        assertNull(HentaiLinks.permittedRedirect(weekly,url,false))
        for (bad in listOf(emptyList(),listOf(0L),listOf(-1L),listOf(1L,1L),listOf(Long.MAX_VALUE),(1L..101).toList()))
            assertNull(HentaiLinks.weeklyMetadata(bad))
        for (bad in listOf(url+"&page=1",url.replace("2,8","2,2"),url.replace("2,8","02,8"),
            url.replace("2,8","2%2C8"),url.replace("per_page=2","per_page=1"),url.replace("class_list","content"),
            url.replace("hentaiasmr.moe","example.org"))) assertFalse(HentaiLinks.isWeeklyMetadata(bad))
    }
    @Test fun weeklyJoinsAllTemplatesByIdentityKeepsOriginalRanksAndAppliesExistingRules() {
        val parsed=HentaiParser.weekly(raw)
        assertEquals(HentaiLinks.weeklyMetadata((1L..6L).toList()),parsed.metadataUrls.single())
        val shelf=parsed.finish(json)
        assertEquals(6,shelf.sourceRows)
        assertEquals(listOf(2,4),shelf.cards.map { it.rank })
        assertEquals(listOf("rj2","rj4"),shelf.cards.map { it.code })
        assertEquals(listOf("4K","1.2M"),shelf.cards.map { it.views })
        assertEquals(listOf(Rating.SITE,Rating.ADULT),shelf.cards.map { it.grade })
        assertEquals(8578L,shelf.cards.last().seconds)
        assertNull(shelf.next)
        assertEquals(shelf,codec.decodeFromString<HentaiShelf>(codec.encodeToString(shelf)))
        assertThrows(SourceError::class.java) { HentaiParser.list(weekly,raw) }
    }
    @Test fun partialWrongOrChangedMetadataCannotGrantAdmission() {
        val parsed=HentaiParser.weekly(raw)
        assertEquals(listOf("rj4"),parsed.finish("["+post(2,url="https://example.org/rj2-soft.html")+","+post(4)+"]")
            .cards.map { it.code })
        assertTrue(parsed.finish("["+post(1,"tag-sound")+"]").cards.isEmpty())
        for (bad in listOf("not json","[]","[{}]","["+post(999)+"]","["+post(1)+","+post(1)+"]",
            "["+post(2,url=base+"rj3-soft.html")+"]","["+post(2,url=base+"rj2-other.html")+"]")) {
            assertThrows(SourceError::class.java) { parsed.finish(bad) }
        }
    }
    @Test fun weeklyMissingPagesAndMalformedMarkupAreNotEmptySuccesses() {
        for (bad in listOf("<div>none</div>",raw.replace("pop-tpl","ad"),raw.replace("data-page=\"2\"","data-page=\"1\""),
            raw.replace("data-pages=\"2\"","data-pages=\"3\""),raw.replace("data-post-id","other"),
            raw.replace("data-current=\"1\"","data-current=\"0\""),raw.replace(row(1),row(1).repeat(361)))) {
            assertThrows(SourceError::class.java) { HentaiParser.weekly(bad) }
        }
    }
    @Test fun longWeeklyEditionUsesBoundedBatchesAndCannotMixTheirMetadata() {
        val large=raw.replace(row(1),(1..101).joinToString("") { row(it) })
        val parsed=HentaiParser.weekly(large)
        val first=(1..100).joinToString(",","[","]") { post(it) }
        val second="["+post(101)+"]"
        assertEquals(listOf(HentaiLinks.weeklyMetadata((1L..100L).toList()),HentaiLinks.weeklyMetadata(listOf(101L))),
            parsed.metadataUrls)
        assertEquals(101,parsed.finish(listOf(first,second)).cards.last().rank)
        assertThrows(SourceError::class.java) { parsed.finish(listOf(first)) }
        assertThrows(SourceError::class.java) { parsed.finish(listOf(second,first)) }
        assertThrows(SourceError::class.java) { parsed.finish(listOf(first,"["+post(2)+"]")) }
    }
    @Test fun pagesKeepTheirFiltersOriginalPositionsAndViewTokens() {
        val links="""<link rel=next href="/page/2"><a href="/page/2?filter=longest">bad</a>
            <a href="/page/2?filter=popular">next</a>"""
        val first=HentaiParser.list(popular,html(row(1)+row(2,css="category-asmr",count="1,200")+
            row(3,"ASMR 访谈")+row(4,"ASMR").replace("rj4-soft","other"),links)+row(9,"ASMR"))
        assertEquals(base+"page/2?filter=popular",first.next)
        assertEquals(listOf(2),first.cards.map { it.rank })
        assertEquals("1,200",first.cards.single().views)
        val second=HentaiParser.list(requireNotNull(first.next),html(row(2,"ASMR")+row(5,"ASMR",count="invalid")+
            row(6,"敲击",count="21K")))
        val combined=first.append(second)
        assertEquals(7,combined.sourceRows)
        assertEquals(2,combined.pages)
        assertEquals(first.updated,combined.updated)
        assertEquals(listOf(2,6,7),combined.cards.map { it.rank })
        assertEquals(listOf("1,200","","21K"),combined.cards.map { it.views })
        assertEquals(listOf("rj2","rj5","rj6"),combined.cards.map { it.code })
    }
    @Test fun emptyFilteredPageCanContinueAndRegularCategoriesStayUnranked() {
        val first=HentaiParser.list(views,html(row(1),"""<a href="/category/asmr/page/2?filter=most-viewed">2</a>"""))
        assertTrue(first.cards.isEmpty())
        val second=HentaiParser.list(requireNotNull(first.next),html(row(2,css="tag-asmr")))
        assertEquals(2,first.append(second).cards.single().rank)
        val plain=HentaiParser.list(HentaiLinks.DEFAULT,html(row(1,"ASMR")))
        assertEquals(0,plain.cards.single().rank)
        assertEquals("",plain.cards.single().views)
        assertEquals(plain.cards.single(),codec.decodeFromString<HentaiCard>(
            """{"page":"https://hentaiasmr.moe/rj1-soft.html","title":"ASMR","labels":[],"seconds":8578}"""))
    }

    private fun client(block:(Request)->Response)=siteClient().newBuilder().addInterceptor { block(it.request()) }.build()
    private fun Request.reply(body:String,mime:String="text/html",redirect:String?=null)=Response.Builder()
        .protocol(Protocol.HTTP_1_1).request(this).code(if (redirect==null) 200 else 302).message("Test")
        .apply { if (redirect!=null) header("Location",redirect) }.body(body.toResponseBody(mime.toMediaType())).build()
    @Test fun weeklyIsExactlyTwoGatedRequestsAndNeverFetchesIndividualPagesOrAudio() {
        val seen=CopyOnWriteArrayList<Request>()
        var unlocked=false
        val source=HentaiSource(client { req ->
            seen.add(req)
            if (req.url.toString()==weekly) req.reply(raw) else req.reply(json,"application/json; charset=UTF-8")
        },{ unlocked },0)
        assertThrows(SourceError::class.java) { runBlocking { source.list(weekly) } }
        assertTrue(seen.isEmpty())
        unlocked=true
        assertEquals(2,runBlocking { source.list(weekly) }.cards.size)
        assertEquals(listOf(weekly,HentaiParser.weekly(raw).metadataUrls.single()),seen.map { it.url.toString() })
        assertEquals("application/json",seen.last().header("Accept"))
        assertTrue(seen.all { it.header("Referer")==base && it.header("Cookie")==null && it.header("Authorization")==null })
    }
    @Test fun reLockWrongMimeRedirectAndOversizeAllStopTheWeeklyRequest() {
        for (mode in listOf("lock","html","redirect","oversize")) {
            var active=true
            val seen=CopyOnWriteArrayList<Request>()
            val source=HentaiSource(client { req ->
                seen.add(req)
                when {
                    req.url.toString()==weekly -> { if (mode=="lock") active=false; req.reply(raw) }
                    mode=="html" -> req.reply(json)
                    mode=="redirect" -> req.reply("","application/json",popular)
                    else -> req.reply(" ".repeat(1024*1024+1),"application/json")
                }
            },{ active },0)
            assertThrows(SourceError::class.java) { runBlocking { source.list(weekly) } }
            assertEquals(if (mode=="lock") 1 else 2,seen.size)
        }
    }
}
