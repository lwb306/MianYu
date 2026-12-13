package cn.mianyu.asmr.translation

import java.text.Normalizer

/** Presentation only. Parsing, filtering, search, media URLs, keys and export names use source data. */
internal object JapaneseText {
    private val kana=Regex("[ぁ-ゖゝ-ゟァ-ヺヽ-ヿｦ-ﾟ]")
    // Kana and Japanese-specific forms are strong indicators. Shared Han words like 小声
    // are deliberately left alone unless part of a Japanese phrase.
    private val forms=Regex("[両聴齢訳録読図髪気楽掻駅広沢鉄発営売続絵辺帰効覚伝働桜]")
    private val termForms=Regex("[編優囁環総語響間掃綿導誘側質験書終無業鼓寝]")
    private val boundary=Regex(
        """(?i:(?:CV|cast|illust|声優|出演)\s*[:：]\s*[^【】\[\]()（）「」|｜/／,，\n]{1,80})""" +
        """|(?:BGM|SE)(?:あり|なし|有り|無し)|[A-Za-zＡ-Ｚａ-ｚ0-9０-９]+(?:[._-][A-Za-zＡ-Ｚａ-ｚ0-9０-９]+)*""" +
        """|[\p{So}\p{Sk}\p{Sm}\uFE0F\u200D【】「」『』〈〉（）〔〕《》［］()\[\]{}<>＜＞#＃/／\\+＋＆&♡♥♪・_＿|｜～~〜:：,，=＝*＊－–—‐\r\n-]+"""
    )
    private val side=Regex("""^(両耳同時|左右交互|左右同時|左耳|右耳|両耳|左側|右側|左|右)(?:の|を|で|に|\s)*(.+)$""")
    private val whisper=Regex("""^(?:耳元|耳もと)で(.{1,25}?)と(?:囁|ささや)(?:く|きます|いてくれる)$""")
    private val speaking=Regex("""^(.{1,12})で過ごす二人の時間$""")
    private val salon=Regex("""^(美容室|美容院)で(.+)$""")
    private val earCleaning=Regex("耳かき|耳掻き|みみかき")
    private val pieces=Regex("""[、\s]+|と|の""")
    private val cjk=Regex("""[\u3400-\u9fff]""")
    private val spacedKanji=Regex("""(?<=[\u3400-\u9fff]) +(?=[\u3400-\u9fff])""")
    private val punctuation=Regex("""[.!。、！？?]$""")

    fun needs(text:String):Boolean {
        if (text.length !in 1..1024 || "://" in text) return false
        if (kana.containsMatchIn(text) || forms.containsMatchIn(text)) return true
        if (!termForms.containsMatchIn(text)) return false
        val key=text.trim()
        return JapaneseTerms.words[key]?.let { it!=key } == true ||
            boundary.split(key).any { part ->
                val word=part.trim()
                JapaneseTerms.words[word]?.let { it!=word } == true
            }
    }

    /** Short shared Han tags such as 心音 only have this meaning when the work is Japanese. */
    fun contextualTerm(raw:String):String? {
        if (raw.length !in 1..32) return null
        return JapaneseTerms.words[raw]?.takeIf { it!=raw }
    }

    private fun term(raw:String):String? {
        val s=Normalizer.normalize(raw,Normalizer.Form.NFKC)
        val words=JapaneseTerms.words
        words[s]?.let { return it }
        side.matchEntire(s)?.let { match ->
            val left=words[match.groupValues[1]] ?: return@let
            val right=words[match.groupValues[2]] ?: return@let
            return left+right
        }
        whisper.matchEntire(s)?.let { m -> words[m.groupValues[1]]?.let { return "在耳边轻声说"+it } }
        speaking.matchEntire(s)?.let { m -> words[m.groupValues[1]]?.let { return "两个人在"+it+"的时光" } }
        salon.matchEntire(s)?.let { m ->
            val service=m.groupValues[2]
            if (service in setOf("シャンプー","シャンプーとヘッドスパ","ヘッドスパ","ヘアカット"))
                return "在美发店"+term(service)
        }
        // Compose lists only if every entry is in the glossary. Preserve whole sentences for the model.
        val result=StringBuilder()
        var start=0
        for (separator in pieces.findAll(s)) {
            result.append(words[s.substring(start,separator.range.first)] ?: return null)
            result.append(when(separator.value) { "の" -> ""; "と" -> "和"; else -> separator.value })
            start=separator.range.last+1
        }
        if (start==0) return null
        return result.append(words[s.substring(start)] ?: return null).toString()
    }

    /** Missing, unfinished or malformed results fall back to the corresponding original span. */
    fun translate(raw:String, predict:(String)->String?):String {
        if (!needs(raw)) return raw
        var remaining=12
        fun part(chunk:String):String {
            val source=chunk.trim()
            if (source.isEmpty()) return chunk
            val known=if (needs(source)) term(source) else null
            if (known!=null) return chunk.replaceRange(chunk.indexOf(source),chunk.indexOf(source)+source.length,known)
            if ((!kana.containsMatchIn(source) && !forms.containsMatchIn(source)) || remaining-- <= 0) return chunk
            val result=predict(source)?.trim() ?: return chunk
            if (result.length !in 1..(source.length*3+8) || !cjk.containsMatchIn(result) ||
                result.any { it.isISOControl() || it=='\uFFFD' } || kana.containsMatchIn(result) ||
                result.contains("<unk>") || result.contains("://")) return chunk
            if (("右耳" in source) != ("右耳" in result) ||
                ("左耳" in source) != ("左耳" in result)) return chunk
            var clean=spacedKanji.replace(result,"").replace(',','，').replace('!','！').replace('?','？')
            if (earCleaning.containsMatchIn(source) && !source.contains("耳鳴"))
                clean=clean.replace("耳鸣","采耳").replace("耳鳴","采耳")
            if (("囁" in source || "ささや" in source) && "大声" in clean)
                clean=clean.replace("大声","轻声")
            if (!punctuation.containsMatchIn(source)) clean=clean.trimEnd('。','.')
            if (clean.isEmpty()) return chunk
            val start=chunk.indexOf(source)
            return chunk.replaceRange(start,start+source.length,clean)
        }
        return buildString {
            var start=0
            for (m in boundary.findAll(raw)) {
                append(part(raw.substring(start,m.range.first)))
                append(JapaneseTerms.words[m.value] ?: m.value)
                start=m.range.last+1
            }
            append(part(raw.substring(start)))
        }
    }
}
