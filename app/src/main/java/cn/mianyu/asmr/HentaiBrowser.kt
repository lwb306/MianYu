package cn.mianyu.asmr

import android.content.Context
import android.widget.Toast
import androidx.compose.runtime.*
import androidx.core.content.edit
import cn.mianyu.asmr.data.*
import kotlinx.coroutines.*
import kotlinx.serialization.encodeToString

enum class SiteList(val label:String, val path:String, val chart:HentaiChart?=null) {
    ASMR("最新 ASMR","asmr"), CHINESE("中文","chinese"), ENGLISH("英语","english"), OTOME("女性向","otome"),
    WEEKLY(HentaiChart.WEEKLY), POPULAR(HentaiChart.POPULAR), VIEWS(HentaiChart.VIEWS),
    ASMR_VIEWS(HentaiChart.ASMR_VIEWS), LONGEST(HentaiChart.LONGEST);

    constructor(chart:HentaiChart):this(chart.title,"chart_"+chart.name,chart)
    val address get()=chart?.address ?: (HentaiLinks.ROOT+"category/"+path)

    companion object {
        val rankings=entries.filter { it.chart!=null }
    }
}

/** Browsing is opt-in. Each category and ranking has its own bounded card cache.
 * Search queries and results are never saved. A fresh session starts locked. */
class HentaiBrowser(
    private val app: MianYuApp, private val scope: CoroutineScope,
    private val inspect: (Work)->Unit,
    private val onWithdrawn: (String)->Unit,
) {
    private val prefs by lazy { app.getSharedPreferences("site_ha_1",Context.MODE_PRIVATE) }
    private val recent=linkedMapOf<String,Work>()
    var visible by mutableStateOf(false)
        private set
    var section by mutableStateOf(SiteList.ASMR)
        private set
    var lastRank by mutableStateOf(SiteList.WEEKLY)
        private set
    var input by mutableStateOf("")
        private set
    var query by mutableStateOf("")
        private set
    var shelf by mutableStateOf(HentaiShelf())
        private set
    var status by mutableStateOf("")
        private set
    var issue by mutableStateOf("")
        private set
    var listFailed by mutableStateOf(false)
        private set
    var canDiagnose by mutableStateOf(false)
        private set
    var detailId by mutableStateOf("")
        private set
    val busy get()=status.isNotEmpty()
    private var running: Job?=null
    private var probe: Job?=null
    private var retry by mutableStateOf<(() -> Unit)?>(null)
    val canRetry get()=retry!=null
    private fun notify(message:String) = Toast.makeText(app,message,Toast.LENGTH_SHORT).show()

    fun latest(work: Work): Work? = if(work.fromHentai && app.sessionUnlocked) recent[work.id] else null
    private fun cacheShelf() {
        if (query.isEmpty() && visible && app.sessionUnlocked)
            prefs.edit { putString("s_"+section.path,codec.encodeToString(shelf)) }
    }
    private fun cached(section: SiteList): HentaiShelf = runCatching {
        val data=prefs.getString("s_"+section.path,null) ?: return HentaiShelf()
        val value=codec.decodeFromString<HentaiShelf>(data)
        val next=value.next?.let { HentaiLinks.listing(it) }?.takeIf { HentaiLinks.chart(it)==section.chart }
        value.copy(cards=value.cards.filter { it.accepted && (it.rank>0)==(section.chart!=null) },next=next)
    }.getOrDefault(HentaiShelf())

    fun open(address: String?=null) {
        if (!app.sessionUnlocked) return
        visible=true
        input=""
        query=""
        section=SiteList.ASMR
        lastRank=SiteList.WEEKLY
        shelf=cached(section)
        if (address!=null) detail(address) else if (shelf.updated==0L) refresh()
    }

    fun back() {
        when {
            busy -> cancel()
            query.isNotEmpty() -> change(section)
            else -> close()
        }
    }
    fun close() {
        cancel()
        visible=false
        input=""; query=""
        shelf=HentaiShelf()
        if (!app.sessionUnlocked) recent.clear()
    }

    fun cancel() {
        running?.cancel()
        running=null
        probe?.cancel()
        probe=null
        status=""; detailId=""
        clearIssue()
    }
    private fun clearIssue() {
        issue=""
        listFailed=false; canDiagnose=false
        retry=null
    }
    fun retry()=retry?.invoke()

    private fun run(label:String, id:String="", again:()->Unit, block:suspend ()->Unit) {
        if (!app.sessionUnlocked) return
        cancel()
        status=label
        detailId=id
        val job=scope.launch(start=CoroutineStart.LAZY) {
            try {
                block()
            } catch (e:CancellationException) { throw e }
            catch (e:Exception) {
                if (isActive && app.sessionUnlocked) {
                    val stage=when {
                        id.isNotBlank() -> "作品详情"
                        query.isNotBlank() -> "站内搜索"
                        section.chart!=null -> section.label
                        else -> "站点列表"
                    }
                    issue=stage+" · "+failureReason(e)
                    listFailed=id.isBlank()
                    canDiagnose=e !is SiteExcluded
                    if (visible && canDiagnose) retry=again
                    if (!visible || id.isNotEmpty()) notify(issue)
                }
            } finally {
                if (running===coroutineContext[Job]) {
                    status=""; detailId=""; running=null
                }
            }
        }
        running=job
        job.start()
    }

    fun change(target:SiteList) {
        if (!app.sessionUnlocked) return
        cancel()
        section=target
        if (target.chart!=null) lastRank=target
        input=""; query=""
        shelf=cached(section)
        val stale=target.chart!=null && System.currentTimeMillis()-shelf.updated !in 0L until 60*60*1000L
        if (shelf.updated==0L || stale) refresh()
    }
    fun edit(text:String) { input=text.take(3072) }

    fun submit() {
        val term=input.trim()
        val link=HentaiLinks.shared(term) ?: HentaiLinks.work(term)
        when {
            term.isEmpty() -> change(section)
            link!=null -> detail(link)
            term.contains("://") || term.startsWith("/") || HentaiLinks.search(term)==null -> {
                cancel()
                issue="请输入站内作品链接、编号或不超过 80 字的关键词"
            }
            else -> {
                cancel()
                query=term
                shelf=HentaiShelf()
                refresh()
            }
        }
    }

    fun refresh(more:Boolean=false) {
        if (!visible || !app.sessionUnlocked) return
        val target=if (more) shelf.next ?: return
            else if (query.isNotEmpty()) HentaiLinks.search(query) ?: return else section.address
        val label=when {
            more -> "正在读取下一页"
            query.isEmpty() && section.chart!=null -> "正在读取"+section.label
            else -> "正在读取作品列表"
        }
        run(label,again={ refresh(more) }) {
            val value=app.hentai.list(target)
            currentCoroutineContext().ensureActive()
            if (!app.sessionUnlocked || !visible) return@run
            shelf=if (more) shelf.append(value) else value
            if (query.isEmpty()) {
                val current=shelf
                val raw=withContext(Dispatchers.Default) { codec.encodeToString(current) }
                prefs.edit { putString("s_"+section.path,raw) }
            }
        }
    }

    internal fun failureReason(e:Exception):String =
        if (e is java.io.IOException && e !is SourceError && app.siteNetwork()==SiteNetwork.OFFLINE)
            "当前没有网络连接，请联网后重试"
        else e.siteMessage() ?: e.friendly()

    /** Check the selected public list on tap. Weekly includes its public post metadata.
     * The user's search, favorites, and audio links are never part of the probe. */
    internal suspend fun checkCategory():Int = coroutineScope {
        if (!visible || !app.sessionUnlocked || busy || probe!=null) throw SourceError("请先结束当前请求")
        val origin=section
        val current=coroutineContext.job
        probe=current
        fun ensureCurrent() {
            ensureActive()
            if (probe!==current || !visible || !app.sessionUnlocked || origin!=section) throw CancellationException()
        }
        val value=try {
            app.hentai.list(origin.address).also { ensureCurrent() }
        } catch (e:Exception) {
            // Locking revokes network access before cancel() runs. A late I/O error from a
            // withdrawn probe must be treated as cancellation, not delivered to its old screen.
            ensureCurrent()
            throw e
        } finally {
            if (probe===current) probe=null
        }
        if (query.isEmpty() && !busy && listFailed && shelf.cards.isEmpty()) {
            clearIssue()
            shelf=value
            cacheShelf()
        }
        value.cards.size
    }

    fun inspectCard(card:HentaiCard) {
        if (!app.sessionUnlocked || !card.accepted) return
        val stored=recent[card.id] ?: app.downloads.savedWork(card.id)
            ?: app.library.favorites.value.firstOrNull { it.id==card.id }
            ?: app.library.history.value.firstOrNull { it.work.id==card.id }?.work
        if (stored!=null && stored.fromHentai && stored.page==card.page && stored.allowed(true) &&
            !(card.grade==Rating.ADULT && stored.rating!=Rating.ADULT) &&
            app.library.permitted(stored)) {
            cancel()
            inspect(stored)
        } else detail(card.page)
    }

    fun detail(address:String, replay:Boolean=false) {
        val code=HentaiLinks.id(address)
        if (code==null) { notify("请输入有效的站内链接或作品编号");return }
        val key="ha_"+code
        run("正在读取音轨",key,{ detail(address,replay) }) {
            val value=try { app.hentai.detail(address) }
                catch (e:SiteExcluded) {
                    currentCoroutineContext().ensureActive()
                    if (app.sessionUnlocked) {
                        if (app.playback.state.value.item?.work?.id==key) app.playback.close()
                        onWithdrawn(key)
                        recent.remove(key)
                        val removed=Catalog(observed=mapOf(key to Rating.UNKNOWN))
                        app.library.applyMetadata(removed)
                        app.downloads.applyCatalog(removed)
                        shelf=shelf.copy(cards=shelf.cards.filterNot { it.id==key })
                        cacheShelf()
                    }
                    throw e
                }
            currentCoroutineContext().ensureActive()
            if (!app.sessionUnlocked || !value.allowed(true)) return@run
            if (value.id!=key) throw SourceError("站点返回了其他作品")
            recent.remove(key)
            recent[key]=value
            // A detail can have stronger evidence than the compact list card.
            if (visible && shelf.cards.any { it.id==key }) {
                shelf=shelf.copy(cards=shelf.cards.map { card ->
                    if (card.id==key) card.copy(page=value.page,title=value.title,labels=value.itemLabels,
                        seconds=value.duration.takeIf { it>0 } ?: card.seconds)
                    else card
                })
                cacheShelf()
            }
            if (recent.size>24) recent.remove(recent.keys.first())
            val change=Catalog(works=listOf(value),observed=mapOf(key to value.rating))
            app.library.applyMetadata(change)
            app.downloads.applyCatalog(change)
            if (replay) {
                val current=app.playback.state.value.item ?: return@run
                if (current.work.id!=key) return@run
                val slot=value.tracks.indices.firstOrNull { value.key(it)==current.key }
                if (slot==null) {
                    app.playback.close()
                    inspect(value)
                    notify("音轨列表已变化，请重新选择")
                } else app.playback.play(value,slot,app.playback.position.value)
            } else inspect(value)
        }
    }
}
