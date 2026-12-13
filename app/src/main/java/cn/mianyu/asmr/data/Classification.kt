package cn.mianyu.asmr.data

import java.text.Normalizer
import java.util.Locale

/** A general "explicit" flag can also mean strong language. Only item-level age labels count.
 * Do not inherit a channel label, a show description, an ad or the previous app's ADULT flag. */
object ContentLabels {
    const val VERSION = 2
    private val age = Regex("""(?<![a-z0-9])(?:r[\s‐‑–-]*18(?!\d)|18\s*(?:禁|\+|歳以上限定|岁以上限定|歲以上限定)|adults?[ -]only(?![a-z]))|成人限定|限成人收[听聽]|仅限成人|僅限成人|成人向け|成人向(?!け)|成人专享|成人專享""")
    private val negative = Regex("""(?:非|无|無|不是|沒有|没有|不含|不屬於|不属于|not|no|without|non)\s*[-:/]?\s*(?:r[\s-]*18|18\s*[禁+]|成人)|r[ -]?18\s*(?:なし|無し|除外|未満|以下|未满)|全年[龄齡]|全年[齢令]|全[年]?龄向|普[级級]|清水版|健全向|非限制[级級]|(?<![a-z])(?:sfw|all[- ]ages|r[- ]?(?:12|13|15|16|17))(?![a-z0-9])""")
    private val unsuitable = Regex("""未成年|未[满滿満]\s*(?:18|十八)|小[学學]生|[初国國高]中生|中[学學]生|高校生|少[男女]|幼[女儿兒]|[萝蘿]莉|正太|未成[年人]|[校学學]園|校[园服]|[学學]生|(?<!\d)(?:1[0-7]|[0-9])\s*[岁歲歳]|(?<![a-z])(?:minor[s]?|underage|schoolgirl|schoolboy|teen(?:s|ager|agers)?|loli|shota|jk|jc|child|children)(?![a-z])""")
    private val notices = Regex("""停更|更新通知|公告|抽[奖獎]|招募|[问問]答|[访訪][谈談]|[闲閒]聊|幕[后後]花絮|直播回[放顧]|(?<![a-z])q\s*&\s*a(?![a-z])""")
    private val sample = Regex("""[试試][听聽]|[试試][阅閱]|先[听聽]版|[预預]告|精[选選]片段|[节節][选選]|体験版|サンプル|(?<![a-z])(?:preview|trailer|teaser|sample|promo)(?![a-z])""")
    private val generalWarning = Regex("""nsfw|explicit|[限分]制[级級]|成人|(?:未[满滿]|[限滿满])(?:18|十八)|18[岁歲歳]|(?<![a-z])r[ -]?1[5-8](?![0-9])""")
    private val marked = setOf("yes","true","1","explicit")
    private val clean = setOf("no","false","0","clean","notexplicit")
    private fun normalize(text: String) = Normalizer.normalize(text,Normalizer.Form.NFKC).lowercase(Locale.ROOT)

    fun rating(show: String, item: String, title: String, labels: List<String> = emptyList(), publisher: String=""): Rating {
        val text=normalize((listOf(title)+labels).joinToString(" "))
        val episode=item.trim().lowercase(Locale.ROOT)
        val channel=show.trim().lowercase(Locale.ROOT)
        val blocked=negative.containsMatchIn(text) || unsuitable.containsMatchIn(text) || notices.containsMatchIn(text)
        if (age.containsMatchIn(text)) {
            return if (blocked || episode in clean || (episode.isEmpty() && channel in clean))
                Rating.UNKNOWN else Rating.ADULT
        }
        // Neither a coarse explicit flag nor missing data grants admission to either section.
        val showName=normalize(publisher)
        if (channel in marked || episode in marked || generalWarning.containsMatchIn(text) ||
            age.containsMatchIn(showName) || generalWarning.containsMatchIn(showName)) return Rating.UNKNOWN
        return if (episode.ifBlank { channel } in clean) Rating.ALL else Rating.UNKNOWN
    }

    // Site metadata is never an RSS age certificate. Missing evidence stays marked as such.
    private val unsafeSite = Regex(
        """幼[児兒少]|児童|幼[な子女]|幼い|未就学|学[生園校童]|小[学學]|中[学學]|高校|女子校|女子高|園児|ロリ|ろり|ショタ|しょた|ジュニア|セーラー服|ランドセル|小孩|未[达達]18|[未不]足18|[子こ]ども|子供|[少青]年向|制服|女児""" +
        """|(?<!\d)(?:[0-9]|1[0-7])[\s-]*(?:years?[\s-]*old|yo\b|才)|(?<![a-z])(?:loli\w*|shota\w*|preteen|school[\s-]?(?:girl|boy|uniform|student)|high[\s-]?school|middle[\s-]?school|student|teen\w*|under[\s-]?18|children?|child|juvenile|js|jk|jc|kids?|young[\s-]?(?:girl|boy))(?![a-z])"""
    )
    fun siteRating(title: String, labels: List<String>): Rating {
        val text=normalize((listOf(title)+labels).joinToString(" "))
        if (unsuitable.containsMatchIn(text) || notices.containsMatchIn(text) ||
            negative.containsMatchIn(text) || unsafeSite.containsMatchIn(text)) return Rating.UNKNOWN
        return if (age.containsMatchIn(text)) Rating.ADULT else Rating.SITE
    }

    fun sample(title: String, labels: List<String>) = sample.containsMatchIn(normalize((labels+title).joinToString(" ")))

    fun categories(title: String, labels: List<String>, general: Boolean=false, local: Boolean=false): List<Category> {
        val text=normalize((labels+title).joinToString(" "))
        val options=when { local -> Category.local; general -> Category.general; else -> Category.adult }
        return options.filter { it.pattern?.containsMatchIn(text)==true }
            .ifEmpty { listOf(Category.OTHER) }
    }
}

/** A title can have several topics. ALL is a filter and never a stored tag. */
enum class Category(val title: String, val pattern: Regex? = null) {
    ALL("全部"),
    EAR_CARE("采耳",Asmr.ear),
    TAPPING("敲击打字",Asmr.tap),
    TEXTURE("摩擦刷麦",Asmr.texture),
    WHISPER("耳语轻声",Asmr.voice),
    SILENT("无人声",Asmr.noVoice),
    RAIN("雨声",Regex("""雨|雷声|雷聲|rain|storm|thunder""")),
    WATER("溪流海浪",Regex("""[溪河江湖海潮瀑泉浪]|\b(?:water|waves?|beach|ocean|creeks?|streams?|rivers?|brooks?|waterfalls?|sea|lakes?|springs|coast(?:al)?|shore|cove|wetlands?|underwater|whales?|thermal bath)\b""")),
    NATURE("山林自然",Regex("""山|森林|林[间間]|[鸟鳥虫蟲]|微[风風]|自然|田野|原野|[风風][声聲]|nature|forest|jungle|bird|wind|cricket|wildlife|mountain|wetland|canopy|wildflower|sunflower|night chorus|mangrove|garden|cicada|field of|summer evening|sunrise""")),
    NOISE("白噪音",Regex("""噪[音声聲]|白[噪躁]|noise|ambien[tc]|fan\b|airplane""")),
    TRIGGER("触发音",Regex("""[触觸][发發][词詞音声聲]|口腔[声聲音]|mouth sounds?|finger flutter|tingle|[风風][铃鈴]|翻[书書頁页]|敲|壁炉|呼噜|[纸紙]|摩擦|刷|打字|火车|火車|trigger|tapping|typing|fireplace|campfire|bon ?fire|cabin fire|chime""")),
    SLEEP("助眠",Regex("""助眠|哄睡|睡前|催眠|深睡|relax|sleep""")),
    LOCAL("内置声景"),
    COUPLE("恋人",Regex("""[男女]友|[男女]朋友|情[侣侶人]|[恋戀]人|夫妻|老公|老婆|[约約][会會]|同居|伴[侣侶]|爱人|愛人|彼氏|彼女|\b(?:boyfriend|girlfriend|couple|date)\b""")),
    ROMANCE("暧昧告白",Regex("""[暧曖]昧|告白|表白|[单單]相思|暗[恋戀]|心[动動]|青梅竹[马馬]|[挚摯]友|crush|confession|flirt""")),
    COMFORT("温柔陪伴",Regex("""[温溫]柔|安慰|哄睡|陪伴|晚安|甜蜜|治[愈癒]|[拥擁]抱|撒[娇嬌]|安[抚撫]|慰め|comfort|gentle|reassurance""")),
    OFFICE("职场",Regex("""[职職][场場]|上司|同事|主管|[办辦]公|[总總]裁|秘[书書]|加班|老[板闆]|下[属屬]|[经經]理|社長|会社|office|boss|coworker""")),
    ROLE("角色扮演",Regex("""角色|扮演|情[景境]|[剧劇]情|[剧劇][场場]|[剧劇]本|[医醫]生|[护護]士|店[员員]|[执執]事|女[仆僕]|[骑騎]士|魔法|幻想|吸血鬼|シチュエーション|role[ -]?play|drama|fantasy""")),
    POV("第一人称",Regex("""第一人[称稱]|代入[感向]|沉浸|(?<![a-z])pov(?![a-z])""")),
    GUIDED("引导互动",Regex("""引[导導]|互[动動]|指令|控制|催眠|支配|[练練][习習]|guided|interactive|hypnosis""")),
    TWIST("反差反转",Regex("""反差|反[转轉]|[双雙]面|[转轉][变變]|[伪偽][装裝]|意外|twist|reversal""")),
    CALL("远距通话",Regex("""[电電][话話]|[语語]音|通[话話]|[远遠]距|[异異]地|[视視][讯訊]|phone|long.distance""")),
    OTHER("其他");

    fun accepts(work: Work) = this==ALL || this in work.categories
    companion object {
        private val sounds=listOf(EAR_CARE,TAPPING,TEXTURE,WHISPER,SILENT,TRIGGER)
        val general=sounds+listOf(SLEEP,ROLE)
        val adult=sounds+listOf(COUPLE,ROMANCE,COMFORT,OFFICE,ROLE,POV,GUIDED,TWIST,CALL)
        val local=listOf(RAIN,WATER,NATURE,NOISE,TRIGGER,WHISPER,SLEEP,TAPPING,TEXTURE)
    }
}

fun List<Work>.filtered(category: Category, hideSamples: Boolean) =
    filter { category.accepts(it) && (!hideSamples || !it.sample) }

fun List<Work>.counts(): Map<Category,Int> = buildMap {
    put(Category.ALL,this@counts.size)
    for (work in this@counts) for (category in work.categories.distinct()) {
        if (category!=Category.ALL) put(category,(get(category) ?: 0)+1)
    }
}
