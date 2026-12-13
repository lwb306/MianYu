package cn.mianyu.asmr

import cn.mianyu.asmr.data.*
import cn.mianyu.asmr.translation.JapanesePieces
import cn.mianyu.asmr.translation.JapaneseText
import cn.mianyu.asmr.translation.TranslationCache
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.*
import kotlinx.serialization.encodeToString
import org.junit.Assert.*
import org.junit.Test

class JapaneseTranslationTest {
    private fun glossary(raw:String)=JapaneseText.translate(raw) { error("Unexpected inference for $it") }

    @Test fun terminologyBeforeModel() {
        assertEquals("【ASMR】右耳采耳・温柔耳语",glossary("【ASMR】右耳の耳かき・優しい囁き"))
        assertEquals("采耳和温柔耳语",glossary("耳かきと優しい囁き"))
        assertEquals("双耳同时按摩",glossary("両耳同時のマッサージ"))
        assertEquals("附赠音轨 02",glossary("おまけトラック 02"))
        assertEquals("01 右耳采耳",glossary("01 右耳の耳かき"))
        assertEquals("02 左耳采耳",glossary("02 左耳の耳かき"))
        assertEquals("精油按摩",glossary("オイルマッサージ"))
        assertEquals("在耳边轻声说早安",glossary("耳元でおはようと囁きます"))
        assertEquals("在美发店洗发和头皮护理",glossary("美容室でシャンプーとヘッドスパ"))
    }

    @Test fun shortTagsAndHalfWidth() {
        assertEquals("耳语",glossary("囁き"))
        assertEquals("敲击",glossary("ﾀｯﾋﾟﾝｸﾞ"))
        assertEquals("清洁耳朵",glossary("耳掃除"))
        assertEquals("助眠",glossary("睡眠導入"))
        assertEquals("试听版",glossary("試聴版"))
        assertEquals("高音质",glossary("高音質"))
        assertEquals("双耳录音",glossary("バイノーラル録音"))
        assertEquals("日语",glossary("日本語"))
    }

    @Test fun identifiersCreditsAndMixVariantsArePreserved() {
        assertEquals("RJ001-2【ASMR】采耳 / 无背景音乐 (CV：しずく) ✨",
            glossary("RJ001-2【ASMR】耳かき / BGMなし (CV：しずく) ✨"))
        assertEquals("R18 | ０７_耳语（无音效）.wav",glossary("R18 | ０７_ささやき（SE無し）.wav"))
        assertEquals("【声優：さくら】双耳同时",glossary("【声優：さくら】両耳同時"))
    }

    @Test fun unrelatedTitlesAndUrlsAreUnchanged() {
        for (s in listOf("ASMR 夜雨助眠","咖啡店里的轻声细语","小声","睡眠用","R18 · Rain 02","",
                "中文标签","https://example.org/おやすみ","い".repeat(1025))) {
            assertFalse(s,JapaneseText.needs(s))
            assertEquals(s,glossary(s))
        }
    }

    @Test fun ambiguousTermsCanUseWorkContextWithoutChangingChineseTitles() {
        assertFalse(JapaneseText.needs("心音"))
        assertEquals("心音",glossary("心音"))
        assertEquals("心跳声",JapaneseText.contextualTerm("心音"))
        assertEquals("绒毛耳扫",JapaneseText.contextualTerm("梵天"))
        assertNull(JapaneseText.contextualTerm("右耳"))
        assertNull(JapaneseText.contextualTerm("普通的中文标题"))
    }

    @Test fun modelSeesOnlyJapaneseSpans() {
        val calls=mutableListOf<String>()
        val phrase="雨の日の小さな約束"
        val result=JapaneseText.translate("【ASMR】$phrase / 02_耳かき [CV: ゆき]") {
            calls+=it
            " 雨天 的小约定。 "
        }
        assertEquals(listOf(phrase),calls)
        assertEquals("【ASMR】雨天的小约定 / 02_采耳 [CV: ゆき]",result)
    }

    @Test fun badOrMissingPredictionsFallbackPerSpan() {
        val phrase="森の奥にある小さなお店"
        for (bad in listOf(null,"","??","你好<unk>","原文だ","换\n行","中文\uFFFD","商店".repeat(50),"https://商店")) {
            assertEquals("采耳 / $phrase",JapaneseText.translate("耳かき / $phrase") { bad })
        }
        assertEquals("右耳の音が聞こえる",JapaneseText.translate("右耳の音が聞こえる") { "能听见左耳的声音" })
        assertEquals("今晚采耳",JapaneseText.translate("今夜は耳かき") { "今晚耳鸣。" })
        assertEquals("这就是耳鸣",JapaneseText.translate("これが耳鳴り") { "这就是耳鸣。" })
    }

    @Test fun theModelIsBoundedEvenForManyFragments() {
        var calls=0
        val input=List(25) { "今日は何をしようか" }.joinToString("／")
        val parts=JapaneseText.translate(input) { calls++; "今天做什么" }.split("／")
        assertEquals(12,calls)
        assertEquals(25,parts.size)
        assertEquals("今日は何をしようか",parts.last())
    }

    @Test fun sourceAndIdentityNeverDependOnPresentation() {
        val work=Work(id="test",title="【ASMR】耳かき",page="https://example.org/item",
            rating=Rating.ALL,origin="https://example.org",
            tracks=listOf(Track("左耳の耳かき","https://example.org/1.mp3")),
            itemLabels=listOf("囁き"),labelVersion=ContentLabels.VERSION)
        val source=codec.encodeToString(work)
        val key=work.key(0)
        assertTrue(work.eligible)
        assertEquals("【ASMR】采耳",glossary(work.title))
        assertEquals("左耳采耳",glossary(work.tracks[0].name))
        assertEquals("耳语",glossary(work.itemLabels.first()))
        assertEquals(source,codec.encodeToString(work))
        assertEquals(key,work.key(0))
        assertTrue(work.matches("耳かき"))
        assertTrue(work.eligible)
    }

    @Test fun oldSettingsKeepPreferencesAndNewSelectionRoundTrips() {
        val old=codec.decodeFromString<Settings>("""{"wifiOnly":true,"checkUpdates":false,"speed":1.25}""")
        assertTrue(old.translateJapanese && old.wifiOnly && !old.checkUpdates)
        assertEquals(1.25f,old.speed,0f)
        val original=old.copy(translateJapanese=false)
        assertEquals(original,codec.decodeFromString<Settings>(codec.encodeToString(original)))
    }

    @Test fun tokenizerMatchesCheckpointSentencePieceExamples() {
        val pairs=mapOf(
            "はじめまして" to intArrayOf(25327,11720,0),
            "右耳の耳かき" to intArrayOf(3355,55041,53810,55041,22514,0),
            "耳かきと優しい囁き" to intArrayOf(12663,22514,53823,9297,58783,53868,0),
            "眠れない夜に、そっと寄り添います" to intArrayOf(20352,587,11291,53812,42439,38250,293,0),
            "森の奥にある小さなお店" to intArrayOf(7420,31871,478,1850,9929,0))
        pairs.forEach { (text,tokens) ->
            assertArrayEquals(text,tokens,pieces.encode(text))
            assertEquals(text,pieces.decode(tokens.copyOf(tokens.size-1)))
        }
    }

    @Test fun tokenizerRejectsSpecialIdsAndOverlongInput() {
        assertNull(pieces.encode("   "))
        assertNull(pieces.encode("あ".repeat(513)))
        assertNull(pieces.encode("猫犬".repeat(250)))
        for (id in listOf(0,1,-1,65000,65001)) assertNull(pieces.decode(intArrayOf(id)))
        assertNull(pieces.decode(intArrayOf()))
    }

    @Test fun cacheDeduplicatesConcurrentLookupsAndRespectsGate() = runBlocking {
        val calls=AtomicInteger()
        var unlocked=false
        val cache=TranslationCache({ !it || unlocked }) { _,_ -> calls.incrementAndGet(); "小店" }
        val raw="小さな店に入ります"
        assertEquals(raw,cache.translate(raw,true))
        assertEquals(0,calls.get())
        unlocked=true
        val combined=List(10) { async(Dispatchers.Default) { cache.translate(raw,true) } }.awaitAll()
        assertEquals(setOf("小店"),combined.toSet())
        assertEquals(1,calls.get())
        unlocked=false
        assertNull(cache.cached(raw,true))
        assertEquals(raw,cache.translate(raw,true))
        cache.clear()
        unlocked=true
        assertNull(cache.cached(raw,true))
    }

    @Test fun invalidationDuringDecodeCannotRefillCache() = runBlocking {
        val started=CountDownLatch(1)
        val finish=CountDownLatch(1)
        val raw="庭に花が咲いた"
        val cache=TranslationCache({ true }) { _,stopped ->
            started.countDown()
            assertTrue(finish.await(3,TimeUnit.SECONDS))
            assertTrue(stopped())
            "开花了"
        }
        val result=async(Dispatchers.Default) { cache.translate(raw,true) }
        assertTrue(started.await(3,TimeUnit.SECONDS))
        cache.clear()
        finish.countDown()
        assertEquals(raw,result.await())
        assertNull(cache.cached(raw,true))
    }

    @Test fun cacheHasAnUpperBound() = runBlocking {
        val cache=TranslationCache({ true }) { _,_ -> error("Expected dictionary path") }
        repeat(481) { cache.translate("耳かき $it",false) }
        assertNull(cache.cached("耳かき 0",false))
        assertEquals("采耳 480",cache.cached("耳かき 480",false))
    }

    companion object {
        private val pieces by lazy { JapanesePieces(File("src/main/assets/ja_zh.vocab").readLines()) }
    }
}
