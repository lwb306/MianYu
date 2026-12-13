package cn.mianyu.asmr.data

import java.text.Normalizer
import java.util.Locale

/** Only the recording title and its own structured labels can establish a sound type.
 * Channel names, descriptions, web links, age flags and the RSS container are not evidence. */
object Asmr {
    private val marker = Regex("""(?<![a-z])a[\s.·_-]*s[\s.·_-]*m[\s.·_-]*r(?![a-z])|自[发發]性知[觉覺][经經][络絡]反[应應]""")
    private val negative = Regex("""(?:非|不是|[无無]|不含|[没沒]有|(?<![a-z])(?:not|no|non|without)(?![a-z]))[\s\-:]*a[\s.·_-]*s[\s.·_-]*m[\s.·_-]*r|asmr(?:-free|\s*(?:なし|無し))""")
    // A talk show about ASMR is still a talk show. Negative evidence takes precedence.
    private val shows = listOf(
        """播客|[电電][台臺]|[廣广]播[剧劇]|小[说説說]|有[声聲][书書]|[听聽][书書]|[说說讲講读讀]故事|故事[会會]|[讲講]古|睡前故事|深夜故事|[书書][评評]|[读讀]后感|朗[读讀]|[诵誦][读讀]|[读讀][书書]""",
        """[访訪][谈談]|[专專][访訪]|[采採][访訪]|[对對][谈談]|[閑閒闲雜杂尬]聊|聊天|聊聊|陪聊|[谈談][话話]|[杂雜][谈談]|[问問]答|答疑|[访訪][问問]|[谈談]心|[谈談][谈談]|吐槽|[座圓圆]桌|[听聽]友[来來]信|座[谈談]|[对對][话話]集""",
        """[评評][测測]|[评評][论論]|[解讲講][说說]|[小短]故事|[剧劇][评評]|[说說]唱|科普|[讨討][论論]|[试試][听聽][会會]|[节節]目介[绍紹]|[教课課]程|[讲講]座|[频頻]道介[绍紹]|[广廣]告|新[闻聞]|[资資][讯訊]|聊一聊|[闲閒]扯|[节節]目[预預][告覽览]|[讨討][论論][区區]""",
        """公告|通知|抽[奖獎]|花絮|[预預]告|直播|[动動][态態]更新|幕[后後]|制作[过過]程|招募|工商|[启啟]事|音[乐樂]欣[赏賞]|[专專][辑輯]介[绍紹]|[脱脫]口秀|相[声聲]""",
        """拉片|[开開]箱|[导導][读讀]|[周週][报報]|[复復][盘盤]|[盘盤][点點]|[热熱][点點]|[辩辯][论論]|日常分享|[长長]篇故事|[说說][书書]|知[识識]分享""",
        """ラジオ|ポッドキャスト|雑談|朗読|インタビュー|토크쇼|팟캐스트""",
        """(?<![a-z])(?:pod[\s-]?cast(?:s|ing)?|talk\s*show|radio|chit[\s-]?chat|chat(?:ting)?|interviews?|talking\s+(?:about|with|to)|let['’]?s\s+(?:chat|talk)|discussions?|conversations?|commentary|news|q\s*(?:&|and)\s*a|behind\s+the\s+scenes|announcements?|channel\s+update)(?![a-z])""",
        """(?<![a-z])(?:audio[\s-]?books?|(?:bedtime|sleep)\s+stor(?:y|ies)|story[\s-]?time|book\s+reading|reviews?|tutorials?|explained|what\s+is\s+asmr|the\s+science\s+of|commentaries|narration|interviewing|trailer|live[\s-]?stream|vlog|recap|unboxing|trigger\s+warning|mic\s+test)(?![a-z])""",
        """什[么麼]是\s*asmr|[关關][于於](?:我的)?\s*asmr|聊\s*asmr|asmr\s*(?:入[门門]|入坑指南|[简簡]介|科普|分享[会會])"""
    ).joinToString("|").toRegex()
    private val ambient = Regex(
        """[纯純]音[乐樂]|[白粉棕]色?噪[声聲音]|大自然的[声聲]音|自然[环環]境音|自然[声聲]音|自然音[实實][录錄]|[环環]境[声聲音]|[风風]景音|雨[声聲]|海浪|雷[声聲]|溪流水[声聲]|冥想音[乐樂]|[轻輕]音[乐樂]|钢琴曲|鋼琴曲""" +
        """|(?<![a-z])(?:(?:white|pink|brown|green)\s+noise|ambien(?:t|ce)|nature\s+sounds?|ocean\s+waves?|rain\s+sounds?|lo[\s-]?fi|instrumental|soundscape|relaxing\s+music)(?![a-z])"""
    )
    // Generic words such as sleep, headphones, soothing, binaural, "3D" and drama do not qualify.
    internal val ear = Regex("""[掏采採挖抠摳搔]耳|耳[部朵道]?(?:清[洁潔]|按摩|清理|[护護]理)|耳勺|耳かき|耳[掻掃]き|耳そうじ|귀청소|(?<![a-z])ear[\s-]?(?:cleaning|picking|massage|brushing|scratching)(?![a-z])""")
    internal val tap = Regex("""敲[击擊打]|敲[木玻杯瓶桌键鍵]|指甲[轻輕]?敲|[轻輕]敲|[键鍵][盘盤][声聲音]|[键鍵][帽轴軸][声聲音]|打字[声聲音]|タッピング|タイピング|(?<![a-z])(?:finger\s+)?(?:tapping|typing|keyboard\s+sounds?|keycaps?)(?![a-z])""")
    internal val texture = Regex("""[摩磨]擦[声聲音]|刷[麦麥耳子]|[轻輕]刷|[抓刮挠撓揉搓][麦麥耳纸紙]|[捏揉搓][纸紙]|[翻揉捏搓][书書页頁纸紙][声聲音]|[麦麥]克[风風][抓刮]|スクラッチ|(?<![a-z])(?:brushing|scratching|crinkling|rubbing|paper\s+sounds?|page[\s-]?turning|mic(?:rophone)?\s+(?:brush|rub|scratch)\w*)(?![a-z])""")
    internal val voice = Regex("""耳[语語]|[贴貼]耳[轻輕低细細呢]|[双雙]耳[低轻輕细細私][语語]|耳[边邊]低[语語]|耳[元辺]で|囁き|ささやき|속삭임|(?<![a-z])whisper(?:ing|ed|s)?(?![a-z])""")
    internal val effects = Regex("""[触觸][发發][词詞音声聲]|口腔[声聲音]|咀嚼[声聲音]|指[尖甲]音|吹耳|耳吹|[双雙]耳[声聲]控|[声聲]控助眠|[轻輕][声聲][细細][语語]|理[发髮][声聲音]|(?<![a-z])(?:tingle\s+triggers?|triggers|trigger\s+(?:sounds?|assortment)|mouth\s+sounds?|scalp\s+massage|ear\s+blowing|binaural\s+haircut|finger\s+flutters?)(?![a-z])""")
    internal val noVoice = Regex("""[无無]人[声聲]|[无無][语語]音|[无無][说說][话話]|ノートーキング|(?<![a-z])(?:no[n]?[\s-]*talking|no\s+voice|without\s+talking)(?![a-z])""")

    private fun normalize(value: String) = Normalizer.normalize(value,Normalizer.Form.NFKC).lowercase(Locale.ROOT)

    fun accepts(title: String, labels: List<String> = emptyList(), keywords: List<String> = emptyList()): Boolean {
        // A promotional keyword can flag an interview but cannot turn it into ASMR.
        val text=normalize((listOf(title)+labels).joinToString(" "))
        val warnings=if (keywords.isEmpty()) text else text+" "+normalize(keywords.joinToString(" "))
        if (text.isBlank() || negative.containsMatchIn(warnings) || shows.containsMatchIn(warnings)) return false
        val trigger=ear.containsMatchIn(text) || tap.containsMatchIn(text) ||
            texture.containsMatchIn(text) || voice.containsMatchIn(text) || effects.containsMatchIn(text)
        return trigger || (marker.containsMatchIn(text) && !ambient.containsMatchIn(text))
    }
}
