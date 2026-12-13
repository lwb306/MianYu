package cn.mianyu.asmr

import cn.mianyu.asmr.data.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test

class ClassificationTest {
    private val address="https://example.org/audio.xml"
    private fun episode(id: Int, title: String, more: String="") =
        """<item><guid>$id</guid><title>$title</title>$more<enclosure type="audio/mpeg" url="https://cdn.example.org/$id.mp3"/></item>"""
    private fun feed(episodes: String) = """
        <rss version="2.0" xmlns:itunes="http://www.itunes.com/dtds/podcast-1.0.dtd">
        <channel><title>整档标题有 R18</title><itunes:explicit>true</itunes:explicit>
        <description>18+ only</description>$episodes</channel></rss>"""
    private fun parse(episodes: String) = Podcast.parse(address,feed(episodes))
    private fun library(episodes: String, cache: Catalog=Catalog()): Catalog {
        val client=OkHttpClient.Builder().addInterceptor {
            Response.Builder().request(it.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(feed(episodes).toResponseBody("application/rss+xml".toMediaType())).build()
        }.build()
        return runBlocking { Source(client).catalog(listOf(address),cache,true) }
    }

    @Test fun cannotPromoteAnOrdinaryOrUnratedRecording() {
        for (text in listOf("安睡", "ASMR 轻语", "Explicit", "NSFW", "R180", "2018+音乐","part18+", "School campus")) {
            for (flag in listOf("", "yes","1","true","explicit"))
                assertNotEquals(text,Rating.ADULT,Podcast.rating("true",flag,text))
        }
        assertFalse(parse(episode(1,"风声","<description>推广其他 [R18] 节目</description>")).single().eligible)
        assertFalse(parse(episode(2,"夜雨","<itunes:explicit>true</itunes:explicit>")).single().allowed(true))
    }
    @Test fun explicitEpisodeLabelRequiredEvenForAnAdultChannel() {
        for (s in listOf("【Ｒ１８】节目","18+ · 片段","R-18","[R18]","18禁","Adults only","成人限定","R18短篇")) {
            assertEquals(s,Rating.ADULT,Podcast.rating("true","",s))
        }
        for (s in listOf("非R18", "無 R18", "non-R18", "R18 なし", "全年龄 [R18]",
                "R18 [SFW]", "R18 [R15]","R18 公告","R18 未成年","R18 17歲","R18 预告 [清水版]"))
            assertNotEquals(s,Rating.ADULT,Podcast.rating("true","yes",s))
        assertFalse(parse(episode(1,"[R18] 剧情","<itunes:explicit>false</itunes:explicit>")).single().eligible)
    }
    @Test fun itemCategoriesFromDifferentRssNamespacesAreUsable() {
        val list=parse(episode(1,"ASMR 甲","<category>R18</category>")+
            episode(2,"ASMR 乙","""<itunes:category text="18+"/>""")+
            episode(3,"耳语","<itunes:keywords>ASMR, R18</itunes:keywords>"))
        assertTrue(list.all { it.eligible })
        assertEquals(listOf(Category.WHISPER),list.last().categories)
    }
    @Test fun staleAdultFlagsAreNotEvidence() {
        val old=codec.decodeFromString<Work>("""{"id":"old","title":"雨声","page":"","origin":"previous","rating":"ADULT"}""")
        assertFalse(old.allowed(true))
        val marked=parse(episode(1,"[R18] ASMR 片段")).single()
        val unrelated=listOf(old,marked.copy(id="unknown",rating=Rating.UNKNOWN),
            marked.copy(id="local",artwork=1),marked.copy(id="no_origin",origin=""))
        assertTrue(selectWorks(Feed.ADULT,unrelated+marked,false).isEmpty())
        assertEquals(listOf(marked),selectWorks(Feed.ADULT,unrelated+marked,true))
        for (feed in listOf(Feed.GENERAL,Feed.FOR_YOU)) {
            assertTrue(selectWorks(feed,unrelated+marked,false).isEmpty())
            assertTrue(selectWorks(feed,unrelated+marked,true).isEmpty())
        }
        assertEquals(listOf(marked),Recommendations(unrelated,emptyList(),true).rank(unrelated+marked))
    }
    @Test fun allNonMatchingEpisodesAreAValidEmptyResult() {
        val old=library(episode(1,"[R18] ASMR 测试"))
        assertEquals(1,old.works.size)
        val next=library(episode(1,"风铃")+episode(2,"花园"),old)
        assertTrue(next.works.isEmpty())
        assertTrue(next.withdraws(old.works.single()))
        assertTrue(next.checkedAt>0)
        assertFalse(codec.encodeToString(next).contains(old.works.single().id))
    }
    @Test fun filterBeforeLimitAndDedupe() {
        val input=(1..100).joinToString("") { episode(it,"雨声") }+
            (101..165).joinToString("") { episode(it,"[R18] ASMR 演出 #$it") }+episode(101,"[R18] ASMR 演出")
        val catalog=library(input)
        assertEquals(60,catalog.works.size)
        assertTrue(catalog.works.all { it.eligible })
        assertEquals(60,catalog.works.map { it.id }.toSet().size)
        assertEquals(100,catalog.observed.values.count { it!=Rating.ADULT })
    }
    @Test fun multipleCategoriesAndSimplifiedSearchAreConsistent() {
        val works=parse(episode(1,"[R18] ASMR 溫柔男友 · 第一人稱")+
            episode(2,"18禁 · 主管 · 耳語")+
            episode(3,"[R18] ASMR 倒数","<category>職場</category>")+
            episode(4,"R-18 ASMR 冬日"))
        val counts=works.counts()
        assertEquals(4,counts[Category.ALL])
        assertEquals(1,counts[Category.COMFORT])
        assertEquals(1,counts[Category.COUPLE])
        assertEquals(2,counts[Category.OFFICE])
        assertEquals(1,counts[Category.OTHER])
        assertTrue(works[0].matches("温柔"))
        assertTrue(works[0].matches("第一人称"))
        assertEquals(listOf(works[1]),works.filtered(Category.WHISPER,false))
        assertEquals(works,codec.decodeFromString<List<Work>>(codec.encodeToString(works)))
    }
    @Test fun samplesAreIndependentOfCategories() {
        val works=parse(episode(1,"【試聽】[R18] ASMR 電話")+
            episode(2,"R18 ASMR 远距")+
            episode(3,"R18 ASMR [Preview]")+
            episode(4,"R18 ASMR [試聽]","<category>角色扮演</category>"))
        assertEquals(3,works.count(Work::sample))
        assertEquals(2,works.filtered(Category.CALL,false).size)
        assertEquals(listOf(works[1]),works.filtered(Category.CALL,true))
        assertEquals(3,works.count { it.matches("试听") })
    }
    @Test fun userFeedsAndOtherPreferencesSurviveMigration() {
        val custom=Settings(feeds=listOf(address),checkUpdates=false,wifiOnly=true)
        assertEquals(custom,custom.migrateDefaults())
        val automatic=Settings(checkUpdates=false)
        assertEquals(automatic,automatic.migrateDefaults())
    }
    @Test fun independentSectionsNeverCrossEvenAfterUnlock() {
        val restricted=parse(episode(1,"R18 ASMR 职场")).single()
        val clean=Podcast.parse(address,"""<rss><channel><title>听雨</title><itunes:explicit>false</itunes:explicit>
            ${episode(2,"ASMR 雨声 · 山林 · 采耳")}</channel></rss>""").single()
        val unknown=parse(episode(3,"助眠")).single()
        assertEquals(Rating.ALL,clean.rating)
        assertTrue(clean.categories.contains(Category.EAR_CARE))
        val all=listOf(clean,unknown,restricted)+soundscapes
        assertEquals(6,soundscapes.size)
        assertTrue(soundscapes.all { it.allowed(false) && Category.LOCAL.accepts(it) })
        for (open in listOf(false,true)) for (feed in listOf(Feed.GENERAL,Feed.FOR_YOU))
            assertEquals(listOf(clean),selectWorks(feed,all,open))
        assertEquals(listOf(restricted),selectWorks(Feed.ADULT,all,true))
        assertTrue(selectWorks(Feed.ADULT,all,false).isEmpty())
    }
    @Test fun publicAsmrHistoryAndBundledSoundscapesSurviveUpgrade() {
        val prior=Work("old","ASMR 敲击木块","",rating=Rating.ALL,origin="old-rss")
        val saved=prior.migrated()
        assertTrue(saved.allowed(false))
        assertTrue(Category.TAPPING.accepts(saved))
        assertFalse(prior.copy(title="森林小溪").migrated().allowed(false))
        assertEquals(soundscapes[0],soundscapes[0].copy(labelVersion=0,categories=emptyList()).migrated())
        assertFalse(prior.copy(title="18+").migrated().allowed(true))
        assertFalse(prior.copy(rating=Rating.UNKNOWN).migrated().allowed(true))
        assertFalse(prior.copy(rating=Rating.ADULT).migrated().allowed(true))
    }
    @Test fun eachSectionPreservesTheOtherCacheAndRevocationWins() {
        val adult=library(episode(1,"R18 ASMR 第一人称")).copy(checkedAt=42L)
        val general=Work("public","ASMR 敲击","",origin="a",rating=Rating.ALL).migrated()
        val merged=Catalog(listOf(general),1,36L).mergeSection(true,adult)
        assertEquals(42L,merged.adultCheckedAt)
        assertEquals(36L,merged.checkedAt)
        assertEquals(1,merged.staleSources)
        assertEquals(listOf(general),merged.forSection(false).works)
        assertEquals(adult.works,merged.forSection(true).works)
        val restored=codec.decodeFromString<Catalog>(codec.encodeToString(merged))
        assertEquals(merged,restored)
        val next=restored.mergeSection(false,Catalog(checkedAt=38L))
        assertEquals(adult.works,next.works)
        val withdrawal=Catalog(observed=mapOf(adult.works.first().id to Rating.UNKNOWN))
        assertTrue(next.mergeSection(false,withdrawal).works.isEmpty())
    }
    @Test fun looseWarningsNeverLeakIntoPublicFeed() {
        for (name in listOf("NSFW", "explicit","成人内容","[R18]","18+","r15","非R18")) {
            assertEquals(Rating.UNKNOWN,Podcast.rating("false","false",name))
        }
        assertEquals(Rating.UNKNOWN,ContentLabels.rating("no","no","片段",publisher="R18 podcast"))
        assertEquals(Rating.UNKNOWN,Podcast.rating("yes","no","普通音频"))
        assertEquals(Rating.ALL,Podcast.rating("no","no","轻语"))
    }
    @Test fun customSubscriptionsAreSeparate() {
        val cfg=Settings(feeds=listOf("https://example.org/a"),adultFeeds=listOf("https://example.org/b"))
        assertNotEquals(cfg.feedsFor(true),cfg.feedsFor(false))
        assertEquals(cfg,codec.decodeFromString<Settings>(codec.encodeToString(cfg)))
    }
    @Test fun bilingualLocalSoundsAndOnlineCategories() {
        assertTrue(Category.WATER in ContentLabels.categories("Coastal waves",emptyList(),true,local=true))
        assertTrue(Category.NATURE in ContentLabels.categories("Mountain ambience",emptyList(),true,local=true))
        assertTrue(Category.WATER in ContentLabels.categories("Sierra Madre Springs",emptyList(),true,local=true))
        assertTrue(Category.TRIGGER in ContentLabels.categories("Cozy cabin fire",emptyList(),true,local=true))
        assertTrue(Category.GUIDED in ContentLabels.categories("[R18] 引導",emptyList()))
        assertTrue(Category.TWIST in ContentLabels.categories("[R18] 反轉",emptyList()))
    }
}
