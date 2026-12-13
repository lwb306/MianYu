package cn.mianyu.asmr

import cn.mianyu.asmr.data.*
import kotlinx.serialization.encodeToString
import org.junit.Assert.*
import org.junit.Test

class HentaiParserTest {
    private val base=HentaiLinks.ROOT
    private val list=HentaiLinks.DEFAULT
    private val page=base+"rj452-voice.html"
    private val mp3="https://cdn.hentaiasmr.moe/mf/71/1.mp3"
    private val second="https://cdn.hentaiasmr.moe/mf/71/2.mp3"
    private fun card(id:String="rj452-voice",name:String="ASMR 轻敲",css:String="category-asmr",extra:String="") =
        """<article class="loop-video type-post $css"><a href="/$id.html" title="$name">
        <span class="duration">01:13:24</span><header class="entry-header"><span>$name</span>
        <span class="rjcodes">编号</span></header></a>$extra</article>"""
    private fun detail(player:String, extra:String="",title:String="轻敲", css:String="category-asmr") =
        """<html><head><link rel="canonical" href="$page"><meta name="description" content="Adult only"></head>
        <body><nav>ASMR R18</nav><header class="entry-header"><h2 class="entry-title">$title</h2></header>
        <article id="post-71" class="$css"><meta itemprop="duration" content="PT1H10M2S">
        $player $extra</article><aside><article class="loop-video" data-age="R18"></article></aside></body></html>"""
    private fun script(vararg links: String) = """<script>const playlist = [];
        ~REPLACE
        jwplayer("player").setup({playlist: playlist});</script>""".replace("~REPLACE", links.mapIndexed { i,url ->
            "playlist.push({ file: '$url', image: 'https://else.invalid/1.png', title: 'Track "+(i+1)+"' });"
        }.joinToString("\n"))

    @Test fun canonicalLinksLegacyLinksAndShares() {
        assertEquals(page,HentaiLinks.work(page+"?ignored=1#part"))
        assertEquals(page,HentaiLinks.shared("分享："+page+"。"))
        assertEquals("rj452",HentaiLinks.id(page))
        assertEquals(base+"rj452.html",HentaiLinks.work("RJ452"))
        assertEquals(page,HentaiLinks.permittedRedirect(base+"rj452.html",page,false))
        assertNull(HentaiLinks.permittedRedirect(page,"/rj453.html",false))
        assertNull(HentaiLinks.permittedRedirect(page,"https://example.net/rj452.html",false))
        assertEquals("d_987",HentaiLinks.id(base+"d_987-%E8%BD%BB.html"))
        assertEquals("bj456",HentaiLinks.id("BJ456"))
    }
    @Test fun noCrossOriginPathsOrArbitraryDownloads() {
        for (u in listOf("http://hentaiasmr.moe/rj1.html","https://user@hentaiasmr.moe/rj1.html",
            "https://hentaiasmr.moe.example.com/rj1.html",base+"rj1-%2fabc.html",base+"rj1-%5Cevil.html",
            "https://hentaiasmr.moe:444/rj99.html","https://127.0.0.1/rj1.html","javascript:void(0)",
            base+"video-unrelated.html",base+"wp-admin/rj123.html",base+"rj1-/p.html")) assertNull(u,HentaiLinks.work(u))
        for (u in listOf("https://evil.hentaiasmr.moe/mf/1/1.mp3","https://example.org/mf/1/1.mp3",page,
            "https://cdn.hentaiasmr.moe/mf/71/1.m3u8","https://cdn.hentaiasmr.moe/mf/71/1.mp4",
            "https://cdn.hentaiasmr.moe/mf/71/1.exe","https://cdn.hentaiasmr.moe/x/%2e%2e/a.mp3")) assertNull(HentaiLinks.media(u))
        assertNotNull(HentaiLinks.media(mp3))
        assertNotNull(HentaiLinks.media(mp3.replace("cdn.","cdn-otome.")))
        assertNull(HentaiLinks.permittedRedirect(mp3,page,true))
    }

    @Test fun paginationOnlyFollowsOnePageInSameCategory() {
        val p=HentaiParser.list(list,card()+card()+card("rj453","ASMR 采耳","tag-asmr","<span class=age>R18</span>")+
            """<a rel="next" href="/category/otome/page/2"></a><a href="/category/asmr/page/4">4</a>
            <a href="/category/asmr/page/2">2</a>""")
        assertEquals(2,p.cards.size)
        assertEquals(list+"/page/2",p.next)
        assertEquals(Rating.SITE,p.cards[0].grade)
        assertEquals(Rating.ADULT,p.cards[1].grade)
        assertEquals(4404L,p.cards[0].seconds)
        assertEquals(2,p.append(p).cards.size)
        assertNull(HentaiLinks.next(list,list+"/page/99"))
        assertNull(HentaiLinks.listing(list+"?filter=popular"))
        assertNull(HentaiLinks.listing(base+"wp-admin/admin-ajax.php"))
        val q=HentaiLinks.search("轻敲 & 放松")!!
        assertEquals(q,HentaiLinks.listing(q))
        assertNull(HentaiLinks.next(q,base+"page/2/?s=other"))
        assertNull(HentaiLinks.listing(base+"?s=x&s=y"))
    }

    @Test fun labelsComeFromTheWorkNotFromMenusOrDescription() {
        val data=card("rj1","安静录音","tag-asmr")+card("rj2","访谈 ASMR")+card("rj3","耳かき","tag-binaural")+
            card("rj4","普通音频","tag-binaural")+card("rj5","ASMR","category-asmr tag-underage")+
            card("rj6","ASMR","tag-asmr tag-schoolgirl")+card("rj7","ASMR 播客")+
            card("rj8","ASMR 海浪")+card("rj9","ASMR","tag-asmr tag-all-ages")+
            card("rj10","ASMR","tag-asmr tag-ロリ")
        val s=HentaiParser.list(list,"<nav>ASMR R18</nav>"+data)
        assertEquals(listOf("rj1","rj3"),s.cards.map { it.code })
        assertTrue(s.cards.all { it.grade==Rating.SITE })
        val w=HentaiParser.detail(page,detail(script(mp3)))
        assertEquals(Rating.SITE,w.rating)
        assertFalse(w.allowed(false))
        assertTrue(w.allowed(true))
        assertEquals("分级未注明",w.rating.label)
    }

    @Test fun livePlayerOrderDedupAndNoRelatedOrTrackingLinks() {
        val extra="""<meta itemprop="contentURL" content="$mp3">
         <a href="https://cdn.hentaiasmr.moe/mf/71/33.mp3">ad</a>
         <img src="https://example.org/t"><div class="related">~MARK</div>
         <script>var file="https://cdn.hentaiasmr.moe/mf/71/42.mp3"</script>""".replace("~MARK",script(mp3.replace("1.mp3","12.mp3")))
        val w=HentaiParser.detail(page,detail(script(second,mp3,second,mp3.replace("/71/","/321/"),
            "https://evil.example.org/mf/71/5.mp3"),extra))
        assertEquals(listOf(second,mp3),w.tracks.map { it.url })
        assertEquals(listOf("音轨 01","音轨 02"),w.tracks.map { it.name })
        assertEquals(4202L,w.duration)
        assertEquals(0L,w.tracks.first().seconds)
        assertEquals(w,codec.decodeFromString<Work>(codec.encodeToString(w)))
        assertTrue(w.cover.isEmpty())
    }

    @Test fun legacyArrayAndEscapedJavascriptWithoutExecution() {
        val js="""<script>jwplayer("player").setup({"playlist":[
          {"file":"https:\/\/cdn.hentaiasmr.moe\/mf\/71\/1.mp3?a=1\u0026b=2","title":"\u8F7B\u6572","duration":16},
          {"file":"$second","title":"Two &amp; Three","duration":"1:20"}
        ]});</script>"""
        val w=HentaiParser.detail(page,detail(js))
        assertEquals(listOf("轻敲","Two & Three"),w.tracks.map {it.name})
        assertEquals(listOf(16L,80L),w.tracks.map {it.seconds})
        assertTrue(w.tracks[0].url.endsWith("?a=1&b=2"))
        assertThrows(SourceError::class.java) {
            HentaiParser.detail(page,detail("""<script>jwplayer();playlist.push({file:'$mp3'+hook()});</script>"""))
        }
    }

    @Test fun singleAudioMetadataAndDirectSourceAreSupported() {
        val a=HentaiParser.detail(page,detail("""<audio><source src="$mp3"/></audio>"""))
        assertEquals(4202L,a.tracks.single().seconds)
        val b=HentaiParser.detail(page,detail("""<meta itemprop="contentURL" content="$mp3">"""))
        assertEquals(mp3,b.tracks.single().url)
        assertThrows(SourceError::class.java) { HentaiParser.detail(page,detail("""<a href="$mp3">ad</a>""")) }
    }
    @Test fun standaloneCodeFileUsesTheWorkIdWithoutTheExtension() {
        for (cdn in listOf("cdn","cdn-otome")) {
            val dir="https://"+cdn+".hentaiasmr.moe/"+if (cdn=="cdn") "mf/71/audio/" else "pack1/"
            val audio=dir+"RJ452.mp3"
            val html="""<meta itemprop="contentURL" content="$audio">
                <script>jwplayer("player").setup({file:"$audio",image:"cover.jpg"});</script>
                <a id="tracking-url" class="button-track" href="/download/redirect">Download</a>"""
            val work=HentaiParser.detail(page,detail(html))
            assertEquals(audio,work.tracks.single().url)
            assertEquals(4202L,work.tracks.single().seconds)
            assertTrue(work.eligible && work.allowed(true) && !work.allowed(false))
            assertEquals(audio,HentaiLinks.permittedRedirect(mp3,audio,true,page))
            assertEquals(audio,HentaiParser.detail(page,detail(script(audio))).tracks.single().url)
            assertEquals(audio,HentaiParser.detail(page,detail("""<audio src="$audio"></audio>""")).tracks.single().url)
            assertEquals(audio,HentaiParser.detail(page,detail("""<meta itemprop="contentURL" content="$audio">""")).tracks.single().url)
            val url=dir+"rJ452.MP3?v=1"
            assertEquals(url,HentaiLinks.media(url,page))
        }
    }
    @Test fun standaloneCodeIsCheckedExactlyIncludingZerosAlternateCodesAndRedirects() {
        val dir="https://cdn-otome.hentaiasmr.moe/pack1/"
        for (code in listOf("RJ00452","BJ452","VJ452","D_452")) {
            val address=base+code.lowercase()+".html"
            assertEquals(dir+code+".mp3",HentaiLinks.media(dir+code+".mp3",address))
            assertNull(HentaiLinks.media(dir+code+".mp3",page))
        }
        for (bad in listOf("RJ45.mp3","RJ4520.mp3","RJ0452.mp3","RJ999-1.m4a","RJ452.txt.mp3","RJ452_extra.mp3",
            "RJ452.mp3.exe","RJ452.mp4","RJ452%2F1.mp3","RJ452.html")) {
            assertNull(bad,HentaiLinks.media(dir+bad,page))
            assertNull(bad,HentaiLinks.permittedRedirect(mp3,dir+bad,true,page))
        }
        assertThrows(SourceError::class.java) { HentaiParser.detail(page,detail(script(dir+"RJ454.mp3"))) }
        assertThrows(SourceError::class.java) { HentaiParser.detail(page,detail(script(mp3.replace("71/1","72/RJ452")))) }
    }

    @Test fun legacyPostFileRequiresItsOwnArticleEvenUnderMainAndAfterRestoring() {
        val audio="https://cdn16.hentaiasmr.moe/audio/71.mp3"
        val html=detail("""<meta itemprop="contentURL" content="$audio">
            <script>jwplayer("player").setup({file:"$audio"});</script>
            <div class="related"><article id="post-90"><audio src="$second"></audio></article></div>""")
            .replace("<body>","<body><div id=primary><main>")
            .replace("</body>","</main></div></body>")
        val work=HentaiParser.detail(page,html)
        assertEquals(71L,work.sitePostId)
        assertEquals(audio,work.tracks.single().url)
        val restored=codec.decodeFromString<Work>(codec.encodeToString(work))
        assertEquals(work,restored)
        assertTrue(restored.eligible)
        assertFalse(restored.copy(sitePostId=null).eligible)
        assertFalse(restored.copy(sitePostId=72).eligible)
        assertFalse(restored.copy(tracks=listOf(Track("",audio.replace("71.","72.")))).eligible)
        for (change in listOf("post-72","post-071","post-0","post-","section"))
            assertThrows(SourceError::class.java) { HentaiParser.detail(page,html.replace("post-71",change)) }
        assertThrows(SourceError::class.java) { HentaiParser.detail(page,html.replace("71.mp3","710.mp3")) }
        val old=HentaiParser.detail(page,detail(script(mp3)))
        val json=codec.encodeToString(old).replace(",\"sitePostId\":71","")
        assertFalse("sitePostId" in json)
        val previous=codec.decodeFromString<Work>(json)
        assertNull(previous.sitePostId)
        assertTrue(previous.eligible)
        assertEquals(old.key(0),previous.key(0))
    }

    @Test fun numberedCdnsOnlyServeVerifiedDirectPlayerFormats() {
        val codeFile="https://cdn3.hentaiasmr.moe/asmr/RJ452.mp3"
        val postFile="https://cdn16.hentaiasmr.moe/audio/71.mp3"
        for (file in listOf(codeFile,postFile)) {
            val w=HentaiParser.detail(page,detail("""<script>jwplayer("p").setup({file:"$file"});</script>"""))
            assertTrue(w.eligible)
            assertEquals(file,w.tracks.single().url)
            assertNull(HentaiLinks.media(file))
            assertNull(HentaiLinks.media(file+"?x=1",page,71))
            assertNull(HentaiLinks.media(file.replace(".mp3",".wav"),page,71))
            assertNull(HentaiLinks.media(file.replace(".moe/",".moe.evil.test/"),page,71))
            assertNull(HentaiLinks.permittedRedirect(mp3,file,true,page,71))
            assertNull(HentaiLinks.permittedRedirect(file,mp3,true,page,71))
        }
        assertNull(HentaiLinks.media(postFile,page))
        assertNull(HentaiLinks.media(postFile,page,7))
        assertNull(HentaiLinks.media(postFile.replace("audio/","asmr/"),page,71))
        assertNull(HentaiLinks.media(codeFile.replace("RJ452","RJ4520"),page,71))
        assertNull(HentaiLinks.media(codeFile.replace("cdn3.","cdn4."),page,71))
        assertNull(HentaiLinks.media(codeFile.replace("asmr/","audio/"),page,71))
        assertNull(HentaiLinks.media(codeFile.replace("RJ452","71"),page,71))
    }

    @Test fun distinguishesEmptyPlayerFromRejectedSourceWithoutExposingUrls() {
        val empty=assertThrows(SourceError::class.java) {
            HentaiParser.detail(page,detail("""<a id="tracking-url" class="button-track" href="/download">Save</a>"""))
        }
        assertTrue(empty.message.orEmpty().contains("未在作品页找到公开音轨"))
        val unsupported="https://other.example.org/audio/71.mp3"
        for (source in listOf(script(unsupported),"""<audio src="$unsupported"></audio>""",
            """<meta itemprop="contentURL" content="$unsupported">""",
            """<script>jwplayer("p").setup({file:"$unsupported"});</script>""")) {
            val error=assertThrows(SourceError::class.java) { HentaiParser.detail(page,detail(source)) }
            assertTrue(error.message.orEmpty().contains("音轨地址暂不支持"))
            assertFalse(error.message.orEmpty().contains("example.org"))
        }
        assertEquals(mp3,HentaiParser.detail(page,detail(script(unsupported,mp3))).tracks.single().url)
    }

    @Test fun singleM4aPlayerIgnoresHtmlDownloadManagerWithDuplicateId() {
        val m4a="https://cdn.hentaiasmr.moe/oto/71/RJ452-1.m4a"
        val html="""<meta itemprop="contentURL" content="$m4a">
            <script>jwplayer("player").setup({file: "$m4a", image: "poster.webp",autostart:false});</script>
            <a id="tracking-url" class="button-track" href="/download/index.html?tracks=bad">Download</a>
            <a id="tracking-url" class="button-track" href="$m4a">Listen</a>"""
        val audio=HentaiParser.detail(page,detail(html)).tracks.single()
        assertEquals(m4a,audio.url)
        assertEquals("m4a",audio.extension)
        val direct=HentaiParser.detail(page,detail("""<script>jwplayer("p").setup({file:"$m4a"});</script>"""))
        assertEquals(m4a,direct.tracks.single().url)
        assertNull(HentaiLinks.media(m4a.replace("RJ452","RJ999"),page))
    }
    @Test fun partnerRequiresTheSameWorkIdAndExactPlayerDirectory() {
        val prefix="https://raw.kiko-play-niptan.one/media/stream/"
        val valid=prefix+"daily/2024-01-01/RJ452/mp3/01%20file.mp3"
        val validAlt=prefix+"hvdb/501-999/RJ452/part1/sample.mp3"
        assertEquals(valid,HentaiLinks.media(valid,page))
        assertEquals(validAlt,HentaiLinks.media(validAlt,page))
        for (url in listOf(valid.replace("RJ452","RJ128"),valid.replace("daily","external"),
            valid+"?other=1",valid.replace("raw.","cdn."),valid.replace("01%20","01%2f"),valid.replace("2024-01-01","x")))
            assertNull(HentaiLinks.media(url,page))
        assertNull(HentaiLinks.media(valid))
        assertNull(HentaiLinks.permittedRedirect(valid,validAlt,true,page))
    }
    @Test fun conflictingAgePolicyAndAlbumIdentityFailClosed() {
        for (title in listOf("ASMR 未成年","ASMR 播客","ASMR 访谈","R18 ASMR 全年龄","ASMR 17歳","ASMR schoolgirl")) {
            assertThrows(SiteExcluded::class.java) { HentaiParser.detail(page,detail(script(mp3),title=title)) }
        }
        assertThrows(SiteExcluded::class.java) { HentaiParser.detail(page,detail(script(mp3),title="音乐",css="tag-stereo")) }
        assertThrows(SourceError::class.java) { HentaiParser.detail(page,detail(script(mp3)).replace("rj452","rj123")) }
        assertThrows(SourceError::class.java) { HentaiParser.detail(page,"<title>Just a moment...</title>") }
        assertThrows(SourceError::class.java) { HentaiParser.list(list,"<title>not our layout</title>") }
        assertTrue(HentaiParser.list(list,"<section class='no-results'></section>").cards.isEmpty())
    }
    @Test fun siteNeverEntersFeedSearchOrRecommendationEvenWhenRated() {
        val ungraded=HentaiParser.detail(page,detail(script(mp3)))
        val rated=HentaiParser.detail(page,detail(script(mp3),title="R18 ASMR"))
        assertEquals(Rating.ADULT,rated.rating)
        for (w in listOf(ungraded,rated)) {
            assertTrue(w.eligible)
            assertFalse(w.allowed(false))
            assertFalse(w.copy(rating=Rating.ALL).eligible)
            assertFalse(w.copy(origin="random").eligible)
            assertFalse(w.copy(tracks=listOf(Track("other","https://example.org/song.mp3"))).eligible)
            for (feed in Feed.entries) assertTrue(selectWorks(feed,listOf(w),true).isEmpty())
            assertTrue(Catalog(works=listOf(w)).forSection(true).works.isEmpty())
            assertTrue(Catalog(works=listOf(w)).forAsmrLibrary(false).works.isEmpty())
        }
    }
    @Test fun fileKeysSurviveReorderingButNeverAliasAnotherRecording() {
        val original=HentaiParser.detail(page,detail(script(mp3,second)))
        val revised=HentaiParser.detail(page,detail(script(second,mp3+"?v=2")))
        assertEquals(original.key(0),revised.key(1))
        assertNotEquals(original.key(0),revised.key(0))
        assertTrue(original.key(0).matches(Regex("[a-z0-9_]+")))
    }
}
