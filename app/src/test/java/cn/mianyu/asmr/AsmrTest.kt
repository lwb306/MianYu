package cn.mianyu.asmr

import cn.mianyu.asmr.data.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

class AsmrTest {
    private val url = "https://example.org/sounds.xml"
    private fun entry(id: Int, title: String, flag: String="false", tags: String="") = """
        <item><title>$title</title><guid>$id</guid><itunes:explicit>$flag</itunes:explicit>
        $tags<enclosure type="audio/mpeg" url="https://audio.example.org/$id.mp3"/></item>"""
    private fun xml(body: String) = """
        <rss version="2.0" xmlns:itunes="http://www.itunes.com/dtds/podcast-1.0.dtd">
          <channel><title>ASMR 声音频道</title><category>ASMR</category>
          <description>ASMR 耳语与采耳</description>$body</channel>
        </rss>"""
    private fun parse(body: String) = Podcast.parse(url, xml(body))
    private fun load(body: String, adult: Boolean=false, old: Catalog=Catalog()): Catalog {
        val http=OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .message("Fixture").code(200).body(xml(body).toResponseBody()).build()
        }.build()
        return runBlocking { Source(http).catalog(listOf(url),old,adult) }
    }

    @Test fun standaloneSoundEvidence() {
        for (title in listOf("【ＡＳＭＲ】泡沫音", "A.S.M.R. / No Talking", "ASMR•Typing", "敲击木块",
            "掏耳朵", "採耳與刷麥", "触发音合集", "低声耳语", "無人聲 手指敲擊", "耳朵按摩",
            "Whispering", "mic brushing", "耳かき", "Page turning", "ASMR · 雨声和玻璃敲击")) {
            assertTrue(title, Asmr.accepts(title))
        }
        for (title in listOf("音频", "3D 无人声", "雙耳佩戴耳機", "放松音乐", "自然声音", "白噪音", "R18 试听",
            "疗愈助眠", "温柔男友", "演出", "part 18+", "非ASMR 耳语", "Not ASMR", "ASMR-free", "NASMR", "asmradio",
            "R18 ASMR 雨声", "ASMR · 纯音乐", "ASMR - nature sounds", "Trigger warning", "ASMR 教程")) {
            assertFalse(title, Asmr.accepts(title))
        }
    }

    @Test fun explicitShowAndConversationMarkersOverrideTriggers() {
        for (v in listOf("播客","廣播劇","电台","聊天","闲聊","雜談","访谈","對談","故事会","有声书",
            "直播回放","通知","朗读","专访","听书","播客里聊聊采耳","采访","幕后","脱口秀",
            "Radio","podcast","interview","Podcasting podcast","q & a","Let's chat","ASMR explained",
            "audiobook","news","ラジオ","ポッドキャスト","雑談","팟캐스트")) {
            assertFalse(v, Asmr.accepts("ASMR $v 触发音"))
            assertFalse(v, Asmr.accepts("采耳",listOf(v)))
        }
        assertFalse(Asmr.accepts("什么是 ASMR？"))
        assertFalse(Asmr.accepts("ASMR 访谈",listOf("ASMR")))
        assertTrue(Asmr.accepts("ASMR NO TALKING · Brushes"))
    }

    @Test fun neverUseChannelNamesDescriptionsOrGeneralAgeAsPositiveEvidence() {
        val body=entry(1,"睡前故事",tags="<description>下期为您带来 ASMR 采耳</description>")+
            entry(2,"深度睡眠") + entry(3,"[R18] 第一人称","yes") +
            entry(4,"录音甲",tags="<category>ASMR</category>")+
            entry(5,"录音乙",tags="""<itunes:category text="触发音"/>""")+
            entry(6,"明确标题 ASMR",tags="<itunes:keywords>访谈</itunes:keywords>")
        val parsed=parse(body)
        assertEquals(listOf(false,false,false,true,true,false),parsed.map { it.eligible })
        assertEquals(listOf("录音甲","录音乙"), load(body).works.map { it.title })
        assertTrue(load(body,true).works.isEmpty())
        assertEquals(parsed,codec.decodeFromString<List<Work>>(codec.encodeToString(parsed)))
        assertEquals(parsed.map { it.eligible },codec.decodeFromString<List<Work>>(codec.encodeToString(parsed)).map { it.eligible })
    }

    @Test fun ageAndAudioTypeAreIndependent() {
        val body=entry(1,"ASMR | 耳語") + entry(2,"[R18] ASMR 试听","true") +
            entry(3,"[R18] 普通有声书","yes")+entry(4,"ASMR 轻敲","true")+
            entry(5,"ASMR 未分级","")+entry(6,"[R18] 触发音","false")+
            entry(7,"[R18] ASMR 访谈","yes")+entry(8,"ASMR 新版","yes","<category>18+</category>")
        val general=load(body)
        val adult=load(body,true)
        assertEquals(listOf("ASMR | 耳語"),general.works.map { it.title })
        assertEquals(listOf("[R18] ASMR 试听","ASMR 新版"),adult.works.map { it.title })
        assertEquals(1,adult.works.filtered(Category.ALL,true).size)
        val all=general.works+adult.works+soundscapes
        assertEquals(general.works,selectWorks(Feed.FOR_YOU,all,true))
        assertEquals(general.works,selectWorks(Feed.GENERAL,all,true))
        assertEquals(adult.works,selectWorks(Feed.ADULT,all,true))
        assertTrue(selectWorks(Feed.ADULT,all,false).isEmpty())
    }

    @Test fun upgradeRechecksOfflineTitlesAndForcesBothNewDefaultsToLoad() {
        fun old(name: String, adult: Boolean=false, version: Int=1) = Work(name,name,"",
            tags=listOf("ASMR"),publisher="ASMR频道",origin="old",labelVersion=version,
            rating=if (adult) Rating.ADULT else Rating.ALL)
        val retained=listOf(old("ASMR 触发音"),old("[R18] ASMR",true))
        val removed=listOf(old("小溪"),old("ASMR 对谈"),old("[R18] 告白",true),old("ASMR",true),
            old("ASMR 旧节目",true,0),old("[R18] ASMR",true,0),old("雨声",version=ContentLabels.VERSION))
        val mixed=retained+removed+soundscapes
        val migrated=Catalog(mixed,2,45L,56L,1).forAsmrLibrary(true)
        assertEquals(retained.map { it.title },migrated.works.map { it.title })
        assertEquals(0L,migrated.checkedAt)
        assertEquals(0L,migrated.adultCheckedAt)
        assertEquals(0,migrated.staleSources+migrated.adultStaleSources)
        assertTrue(removed.none { it.migrated().allowed(true) })
        assertEquals(6,soundscapes.map { it.migrated() }.count { it.allowed(false) })
        val fresh=migrated.copy(checkedAt=12,adultCheckedAt=34)
        assertEquals(fresh,fresh.forAsmrLibrary(false))
        assertTrue(Recommendations(removed,emptyList(),true).rank(removed.map { it.migrated() }).isEmpty())
    }

    @Test fun aChangedTypeWithdrawsEvenIfTheAgeFlagAndUrlStayIdentical() {
        for (adult in listOf(false,true)) {
            val marker=if (adult) "[R18] " else ""
            val flag=if (adult) "yes" else "no"
            val prior=load(entry(1,marker+"ASMR 耳语",flag),adult)
            val original=prior.works.single()
            val changed=load(entry(1,marker+"ASMR 播客访谈",flag),adult,prior)
            assertTrue(changed.works.isEmpty())
            assertTrue(changed.withdraws(original))
            assertTrue(prior.mergeSection(adult,changed).works.isEmpty())
            assertEquals(Rating.UNKNOWN,changed.observed[original.id])
        }
    }

    @Test fun filterBeforeQuotaAndTreatOrdinaryFeedsAsSuccessfulEmptyResults() {
        val episodes=(1..88).joinToString("") { entry(it,"ASMR 访谈 $it") }
        val result=load(episodes+entry(90,"采耳")+entry(91,"ASMR 无人声"))
        assertEquals(listOf("采耳","ASMR 无人声"),result.works.map { it.title })
        assertEquals(0,load(episodes).works.size)
        assertTrue(load(episodes).checkedAt>0)
    }

    @Test fun topicFiltersCoverTriggerFamiliesWithoutMixingAges() {
        val items=load(entry(1,"ASMR 采耳与敲击") + entry(2,"ASMR 刷麦 无人声") + entry(3,"耳语")).works
        val counts=items.counts()
        assertEquals(3,counts[Category.ALL])
        for (tag in listOf(Category.EAR_CARE,Category.TAPPING,Category.TEXTURE,Category.SILENT,Category.WHISPER)) {
            assertEquals(tag.name,1,counts[tag])
            assertEquals(1,items.filtered(tag,false).size)
        }
        assertTrue(items.all { it.matches("ASMR") || it.matches("耳语") })
        assertEquals(0,items.filtered(Category.LOCAL,false).size)
    }
    @Test fun inspectFullTitleAndRejectTrailersBeforeAdmission() {
        val label="ASMR "+"甲".repeat(150)
        val show=label+" 播客访谈"
        val good=label+" 采耳"
        val raw=entry(1,show)+entry(2,good)+
            entry(3,"ASMR 预览",tags="<itunes:episodeType>trailer</itunes:episodeType>")
        assertEquals(listOf(good),load(raw).works.map { it.title })
        assertFalse(Work("a",show.take(140),"",rating=Rating.ALL,origin="a",labelVersion=1,
            tracks=listOf(Track(show,"https://example.org/a.mp3"))).migrated().eligible)
        assertFalse(Asmr.accepts("ASMR 睡前故事"))
        assertFalse(Asmr.accepts("ASMR 一期闲聊"))
    }

    @Test fun searchUsesRecordingTagsAndDoesNotMatchBoilerplate() {
        val audio=parse(entry(1,"耳朵按摩",tags="<category>小木梳</category><description>本周播客访谈另见主页</description>")).single()
        assertTrue(audio.matches("ASMR"))
        assertTrue(audio.matches("小木梳"))
        assertTrue(audio.matches("采耳"))
        assertFalse(audio.matches("播客访谈"))
    }
    @Test fun promotionalKeywordsAloneAreNotAsmrEvidence() {
        val source=entry(1,"[R18] 第一人称","yes","<itunes:keywords>ASMR</itunes:keywords>")+
            entry(2,"睡前放松","false","<itunes:keywords>采耳, ASMR</itunes:keywords>")+
            entry(3,"ASMR","yes","<itunes:keywords>R18, 访谈</itunes:keywords>")+
            entry(4,"[R18] 音轨","yes","<category>ASMR</category>")+
            entry(5,"ASMR · 耳语","yes","<media:rating>R18</media:rating>")+
            entry(6,"ASMR 耳语","false","<itunes:keywords>播客</itunes:keywords>")
        assertTrue(load(source).works.isEmpty())
        val audio=load(source,true).works
        assertEquals(listOf("[R18] 音轨","ASMR · 耳语"),audio.map { it.title })
        val cached=codec.decodeFromString<List<Work>>(codec.encodeToString(parse(source)))
        assertEquals(audio,cached.filter { it.eligible })
    }
}
