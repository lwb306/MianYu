package cn.mianyu.asmr.data

import java.util.Locale
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

val codec = Json { ignoreUnknownKeys = true; encodeDefaults = true }

@Serializable
enum class Rating(val label: String) {
    ALL("全年龄"), ADULT("R18"), SITE("分级未注明"), UNKNOWN("分级未标明");

    val restricted get() = this != ALL
}

@Serializable
data class Track(
    val name: String, val url: String, val seconds: Long = 0, val mirrors: List<String> = emptyList()
) {
    val extension get() = url.substringBefore('?').substringAfterLast('.').lowercase(Locale.ROOT)
}

@Serializable
data class Work(
    val id: String,
    val title: String,
    val page: String,
    val cover: String = "",
    val tags: List<String> = emptyList(),
    val seconds: Long = 0,
    val rating: Rating = Rating.UNKNOWN,
    val tracks: List<Track> = emptyList(),
    val artwork: Int = -1,
    val description: String = "",
    val publisher: String = "",
    val publishedAt: Long = 0,
    val origin: String = "",
    val labelVersion: Int = 0,
    val categories: List<Category> = emptyList(),
    val sample: Boolean = false,
    // Only these labels were supplied by the recording itself. "tags" may contain a channel name.
    val itemLabels: List<String> = emptyList(),
    val itemKeywords: List<String> = emptyList(),
    // Older saved works have no post ID. Never infer it from a media URL.
    val sitePostId: Long? = null,
) {
    val builtIn get() = artwork >= 0
    val fromHentai get() = origin==HentaiLinks.ORIGIN
    val online get() = origin.isNotBlank() && !builtIn
    val author get() = if (builtIn) "眠屿声景" else publisher.ifBlank { "在线音库" }
    val subtitle get() = (categories.take(2).map { it.title } + author).joinToString(" · ")
    val duration get() = seconds.takeIf { it > 0 } ?: tracks.sumOf { it.seconds }
    // A reordering must never associate a local file with another recording.
    @kotlinx.serialization.Transient private val siteKeys=if (fromHentai) tracks.map { id+"_"+HentaiLinks.identity(it.url).stableId() } else emptyList()
    fun key(index: Int) = if (fromHentai) siteKeys[index]
        else "${id}_$index"
    // The display name can be abbreviated. Older versions retained a longer title in Track.
    private val recordingTitle: String get() = tracks.singleOrNull()?.name
        ?.takeIf { title.length==140 && it.startsWith(title) }?.take(512) ?: title
    @kotlinx.serialization.Transient private val asmr = !builtIn && Asmr.accepts(recordingTitle,itemLabels,itemKeywords)
    @kotlinx.serialization.Transient private val validSite = fromHentai && HentaiParser.acceptsWork(this)
    val eligible get() = rating!=Rating.UNKNOWN && labelVersion==ContentLabels.VERSION && when {
        fromHentai -> validSite && asmr
        rating==Rating.SITE || id.startsWith("ha_") -> false
        else -> (online && asmr) || (builtIn && rating==Rating.ALL)
    }
    fun allowed(unlocked: Boolean) = eligible && (rating==Rating.ALL || unlocked)

    /** Before 1.3 no sound type was required. Recheck the actual title even when offline.
     * Only 1.2 and later verified item-level R18 markers. Never infer R18 from a legacy flag. */
    fun migrated(): Work {
        if (fromHentai) return this
        if (builtIn) return soundscapes.firstOrNull { it.id==id } ?: copy(labelVersion=0)
        if (labelVersion==ContentLabels.VERSION || !online || !asmr || rating==Rating.UNKNOWN) return this
        if (labelVersion !in 0 until ContentLabels.VERSION || (rating==Rating.ADULT && labelVersion==0)) return this
        val labels=itemLabels+itemKeywords
        val grade=ContentLabels.rating(if (rating==Rating.ALL) "false" else "true","",recordingTitle,labels,publisher)
        if (grade!=rating) return this
        return copy(labelVersion=ContentLabels.VERSION,
            categories=ContentLabels.categories(recordingTitle,labels,rating==Rating.ALL),
            sample=sample || ContentLabels.sample(recordingTitle,labels))
    }
    fun matches(keyword: String) =
        (listOf(recordingTitle, id, author, page) + itemLabels + tags + categories.map { it.title } +
            (if (asmr) listOf("ASMR") else emptyList()) +
            (if (sample) listOf("试听","試聽") else emptyList())).any { it.contains(keyword, true) }

}

@Serializable
data class Listening(val work: Work, val index: Int = 0, val ms: Long = 0, val savedAt: Long = 0)

@Serializable
data class Catalog(
    val works: List<Work> = emptyList(),
    val staleSources: Int = 0,
    val checkedAt: Long = 0,
    val adultCheckedAt: Long = 0,
    val adultStaleSources: Int = 0,
    @kotlinx.serialization.Transient val observed: Map<String,Rating> = emptyMap(),
) {
    /** Force one reload after a schema upgrade, independently for each section.
     * Only verified ASMR survives offline, including during the first load of the new defaults. */
    fun forAsmrLibrary(upgrading: Boolean): Catalog {
        val safe=works.map { it.migrated() }.filter { it.online && it.eligible && !it.fromHentai }.distinctBy { it.id }
        return if (upgrading) Catalog(works=safe) else copy(works=safe)
    }
    fun forSection(adult: Boolean): Catalog = Catalog(
        works=works.filter { !it.fromHentai && it.eligible && it.rating.restricted==adult },
        staleSources=if (adult) adultStaleSources else staleSources,
        checkedAt=if (adult) adultCheckedAt else checkedAt,
    )
    fun mergeSection(adult: Boolean, incoming: Catalog): Catalog {
        val other=works.filter { old ->
            !old.fromHentai && old.eligible && old.rating.restricted!=adult && !incoming.withdraws(old)
        }
        val next=incoming.works.filter { !it.fromHentai && it.eligible && it.rating.restricted==adult }
        return if (adult) copy(works=other+next,adultCheckedAt=incoming.checkedAt,adultStaleSources=incoming.staleSources)
            else copy(works=next+other,checkedAt=incoming.checkedAt,staleSources=incoming.staleSources)
    }
    fun withdraws(work: Work) = observed[work.id]?.let { it!=work.rating }==true
}

enum class Feed(val title: String) {
    FOR_YOU("推荐"), GENERAL("全年龄"), ADULT("R18")
}

enum class Order(val title: String, val key: String) {
    POPULAR("综合推荐", "popular"), LATEST("最近更新", "latest"), LONGEST("时长优先", "longest")
}

val soundscapes: List<Work> = buildList {
    fun addSound(key: String, title: String, tags: String, sec: Long, intro: String) {
        add(Work("local_$key", title, "", tags = tags.split(' '), seconds = sec, rating = Rating.ALL,
            labelVersion=ContentLabels.VERSION,
            categories=listOf(Category.LOCAL)+ContentLabels.categories(title,tags.split(' '),general=true,local=true).filterNot { it==Category.OTHER },
            tracks = listOf(Track(title, "asset:///sounds/$key.ogg", sec)), artwork = size, description = intro))
    }
    addSound("rain", "雨夜入眠", "窗边细雨 轻雷", 180, "雨点沿着玻璃滑落，远处偶尔滚过一声闷雷。在绵密的雨幕里，慢慢放松肩膀。")
    addSound("tide", "月光下的潮汐", "海浪 白噪音", 150, "听浪花从远处涌来，在身边散成细碎的泡沫。跟着潮汐，把呼吸放慢。")
    addSound("hearth", "猫咪与壁炉", "柴火 猫咪呼噜", 165, "炉火噼啪作响，蜷成一团的猫咪在左边打起了呼噜。")
    addSound("chime", "夏日风铃", "玻璃风铃 微风", 135, "风拂过树梢，檐下的玻璃风铃偶尔轻碰，留下一缕清亮的余韵。")
    addSound("pages", "黄昏书房", "翻书 轻写", 126, "纸面传来细小的笔触声，一页写满，轻轻翻过。")
    addSound("brook", "萤火森林", "溪流 虫鸣", 155, "山涧绕过青苔和石头，水珠在耳边跳动，草丛里响起稀疏的虫鸣。")
}

fun timeText(sec: Long): String {
    val n = sec.coerceAtLeast(0)
    return if (n >= 3600) String.format(Locale.ROOT, "%d:%02d:%02d", n/3600, n/60%60, n%60)
    else String.format(Locale.ROOT, "%02d:%02d", n/60, n%60)
}

fun sizeText(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1048576 -> "${bytes/1024} KB"
    bytes < 1073741824 -> String.format(Locale.ROOT, "%.1f MB", bytes/1048576.0)
    else -> String.format(Locale.ROOT, "%.2f GB", bytes/1073741824.0)
}

/** The six bundled soundscapes remain in Downloads, separate from the ASMR catalog. */
fun selectWorks(
    feed: Feed, web: List<Work>, unlocked: Boolean, rotation: Int = 0
): List<Work> {
    val adult=feed==Feed.ADULT
    if (adult && !unlocked) return emptyList()
    val visible=web.filter { !it.fromHentai && it.online && it.allowed(unlocked) && it.rating.restricted==adult }
        .distinctBy { it.id }
    if (visible.isEmpty() || feed!=Feed.FOR_YOU || rotation==0) return visible
    val split=Math.floorMod(rotation,visible.size)
    return visible.drop(split)+visible.take(split)
}
