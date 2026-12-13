package cn.mianyu.asmr

import android.app.Application
import android.net.Uri
import android.widget.Toast
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import cn.mianyu.asmr.data.*
import cn.mianyu.asmr.translation.NativeJapanese
import cn.mianyu.asmr.translation.TranslationCache
import java.io.InputStream
import kotlinx.coroutines.*

enum class Tab(val label: String) { HOME("首页"), DOWNLOADS("下载"), FAVORITES("收藏"), PROFILE("我的") }
data class SiteIssue(val message: String)
data class ExportFile(val name: String, val work: Work, val open: () -> InputStream)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    val app = application as MianYuApp
    val library = app.library
    internal val translator=NativeJapanese(app.assets)
    internal val translations=TranslationCache(
        { restricted -> library.settings.value.translateJapanese && (!restricted || app.sessionUnlocked) },
        translator::predict
    )
    val downloads = app.downloads
    val play = app.playback
    val site = HentaiBrowser(app,viewModelScope,::inspect) { key ->
        if (selected?.id==key) selected=null
        if (play.state.value.item==null) showPlayer=false
        if (pendingExport?.work?.id==key) pendingExport=null
    }
    var forSite by mutableStateOf(false)
        private set
    var tab by mutableStateOf(Tab.HOME)
        private set
    var feed by mutableStateOf(Feed.FOR_YOU)
        private set
    var category by mutableStateOf(Category.ALL)
        private set
    var order by mutableStateOf(Order.POPULAR)
        private set
    var catalog by mutableStateOf(library.cache.value)
        private set
    var homeRevision by mutableIntStateOf(0)
        private set
    val adultSection get()=feed==Feed.ADULT
    val currentCatalog get()=catalog.forSection(adultSection)
    private val jobs=mutableStateMapOf<Boolean,Job>()
    private val issues=mutableStateMapOf<Boolean,SiteIssue>()
    fun loadingSection(adult: Boolean) = jobs.containsKey(adult)
    val loading get()=loadingSection(adultSection)
    val siteIssue get()=issues[adultSection]
    var editingAdult by mutableStateOf(false)
        private set
    var unlocked by mutableStateOf(app.sessionUnlocked)
        private set
    var confirmAge by mutableStateOf(false)
        private set
    var rotation by mutableIntStateOf(0)
        private set
    var showPlayer by mutableStateOf(false)
    var showTimer by mutableStateOf(false)
    var showSettings by mutableStateOf(false)
    var searchOpen by mutableStateOf(false)
    var keyword by mutableStateOf("")
    var selected by mutableStateOf<Work?>(null)
        private set
    var editingSources by mutableStateOf(false)
    var sourceError by mutableStateOf<String?>(null)
        private set
    val updates = UpdateController(app,viewModelScope)
    var pendingDelete by mutableStateOf<Download?>(null)
    var pendingExport by mutableStateOf<ExportFile?>(null)
    private var pendingAgeAction: (() -> Unit)? = null
    private var resumeAfterSync: String? = null

    init {
        viewModelScope.launch {
            library.cache.collect { data ->
                catalog=data
                selected?.let { current ->
                    val fresh=data.works.firstOrNull { it.id==current.id }
                    selected=(fresh ?: current).takeIf { it.allowed(unlocked) && library.permitted(it) }
                }
                if (play.state.value.item==null) showPlayer=false
            }
        }
        if (catalog.checkedAt==0L) refresh()
    }

    fun checkOnResume() {
        if (library.settings.value.checkUpdates) updates.check()
    }

    fun message(text: String) = Toast.makeText(app,text,Toast.LENGTH_SHORT).show()

    fun openSite(address:String?=null) {
        if (!unlocked) {
            requestAge { openSite(address) }
            forSite=true
            return
        }
        showSettings=false
        searchOpen=false
        showPlayer=false
        dismissDetail()
        site.close()
        site.open(address)
    }

    fun navigate(destination: Tab) {
        site.close()
        tab = destination
        searchOpen = false
        showPlayer = false
        showSettings = false
        dismissDetail()
    }

    fun requestAge(action: () -> Unit) {
        if (unlocked) { action(); return }
        forSite=false
        pendingAgeAction = action
        confirmAge = true
    }

    fun respondAge(yes: Boolean) {
        confirmAge = false
        forSite=false
        val action = pendingAgeAction
        pendingAgeAction = null
        if (yes) {
            unlocked = true
            app.sessionUnlocked = true
            action?.invoke()
        }
    }

    fun lock() {
        unlocked=false
        app.sessionUnlocked=false
        translations.clear()
        forSite=false
        site.close()
        downloads.pauseSite()
        jobs.remove(true)?.cancel()
        confirmAge=false
        pendingAgeAction=null
        resumeAfterSync=null
        if (pendingDelete?.work?.rating?.restricted==true) pendingDelete=null
        if (pendingExport?.work?.rating?.restricted==true) pendingExport=null
        if (editingAdult) editingSources=false
        if (selected?.rating?.restricted==true) dismissDetail()
        if (play.state.value.item?.work?.rating?.restricted==true) {
            play.close()
            showPlayer=false
        }
        if (adultSection) {
            searchOpen=false
            keyword=""
            changeFeed(Feed.FOR_YOU)
        }
        message("已锁定 R18 分区")
    }

    fun changeFeed(value: Feed) {
        if (value==Feed.ADULT && !unlocked) { requestAge { changeFeed(value) }; return }
        if (feed!=value) {
            rotation=0
            category=Category.ALL
            order=Order.POPULAR
            feed=value
        }
        if (adultSection && catalog.adultCheckedAt==0L && !loading) refresh(adult=true)
    }

    fun chooseCategory(value: Category, adult: Boolean=adultSection) {
        if (adult && !unlocked) { requestAge { chooseCategory(value,true) }; return }
        navigate(Tab.HOME)
        changeFeed(if (adult) Feed.ADULT else Feed.GENERAL)
        category=value
    }

    fun translateJapanese(enabled:Boolean) {
        val current=library.settings.value
        if (current.translateJapanese==enabled) return
        library.update(current.copy(translateJapanese=enabled))
        if (!enabled) translations.clear()
    }

    override fun onCleared() {
        translations.clear()
        super.onCleared()
    }

    fun hideSamples(enabled: Boolean) {
        library.update(library.settings.value.copy(hideSamples=enabled))
        rotation=0
    }

    fun setOrderTo(value: Order) { order=value }
    fun rotate() { rotation++ }
    fun recommendations() = Recommendations(library.favorites.value.filter { !it.fromHentai && it.online && it.rating.restricted==adultSection },
        library.history.value.filter { !it.work.fromHentai && it.work.online && it.work.rating.restricted==adultSection },unlocked)

    fun automatic(enabled: Boolean) {
        library.update(library.settings.value.copy(checkUpdates=enabled))
        if (enabled) updates.check(manual=true)
    }

    fun editSources(adult: Boolean=adultSection) {
        if (adult && !unlocked) { requestAge { editSources(true) }; return }
        editingAdult=adult
        sourceError=null
        editingSources=true
    }

    fun saveSources(input: String) {
        val feeds=input.lines().map(String::trim).filter(String::isNotBlank).distinct()
        if (feeds.size !in 1..8 || feeds.any { SiteLinks.resolve(it)==null }) {
            sourceError="每行填写一个 HTTPS 订阅地址，最多 8 条"
            return
        }
        refresh(feeds,adult=editingAdult)
    }

    fun refresh(feeds: List<String>? = null, retryWork: Work? = null,
                adult: Boolean=retryWork?.rating?.restricted ?: adultSection) {
        if (retryWork?.fromHentai==true) {
            if (unlocked) site.detail(retryWork.page,replay=true)
            return
        }
        if (adult && !unlocked) { requestAge { refresh(feeds,retryWork,true) }; return }
        jobs.remove(adult)?.cancel()
        if (feeds!=null) sourceError=null
        issues.remove(adult)
        val job=viewModelScope.launch(start=CoroutineStart.LAZY) {
            try {
                app.sync.refresh(feeds,adult)
                ensureActive()
                catalog=library.cache.value
                if (adult==adultSection && category!=Category.ALL &&
                    currentCatalog.works.none { category.accepts(it) })
                    category=Category.ALL
                homeRevision++
                if (feeds!=null) {
                    editingSources=false
                    rotation=0
                    message(if(adult) "已切换 R18 音源" else "已切换全年龄音源")
                }
                if (retryWork!=null) {
                    val fresh=catalog.works.firstOrNull { it.id==retryWork.id }
                    if (fresh!=null) start(fresh,play.state.value.item?.index) else message("目录中已找不到这部作品")
                }
                if (adult==adultSection) {
                    val shared=resumeAfterSync
                    resumeAfterSync=null
                    shared?.let { sharedText(it) }
                    resumeAfterSync=null
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (feeds==null) issues[adult]=SiteIssue(e.friendly()) else sourceError=e.friendly()
            } finally { if (jobs[adult]===coroutineContext[Job]) jobs.remove(adult) }
        }
        jobs[adult]=job
        job.start()
    }

    fun searchEditing(text: String) { keyword=text.take(500) }

    private fun latest(work: Work): Work = if (work.fromHentai) site.latest(work) ?: work
        else library.cache.value.works.firstOrNull { it.id==work.id } ?: downloads.savedWork(work.id) ?: work

    fun inspect(input: Work) {
        val work=latest(input)
        if (!library.permitted(work)) { message("作品不符合 ASMR 或分级要求"); return }
        if (!work.allowed(unlocked)) { requestAge { inspect(input) }; return }
        selected=work
    }

    fun dismissDetail() {
        if (selected?.fromHentai==true && site.detailId==selected?.id) site.cancel()
        selected=null
    }

    fun start(input: Work, index: Int? = null, resume: Boolean = true) {
        val savedSite=input.fromHentai && index!=null && index in input.tracks.indices && downloads.playable(input,index)!=null
        val work=if (savedSite) input else latest(input)
        if (!library.permitted(work)) { message("作品不符合 ASMR 或分级要求"); return }
        if (!work.allowed(unlocked)) { requestAge { start(input,index,resume) }; return }
        if (work.tracks.isEmpty()) { message("这部旧版作品没有本地音轨"); return }
        val last=library.history.value.firstOrNull { it.work.id==work.id }
        val requested=if (work.fromHentai && work!==input && index!=null && index in input.tracks.indices) {
            work.tracks.indices.firstOrNull { work.key(it)==input.key(index) } ?: run {
                message("音轨列表已更改，请重新选择")
                inspect(work)
                return
            }
        } else index
        val preferred=requested?.takeIf { it in work.tracks.indices } ?: last?.index?.takeIf { it in work.tracks.indices } ?: 0
        val track=if (index==null && downloads.playable(work,preferred)==null)
            work.tracks.indices.firstOrNull { downloads.playable(work,it)!=null } ?: preferred else preferred
        val current=play.state.value
        val same=current.item?.key==work.key(track)
        val hasNewFile=same && !current.offline && downloads.playable(work,track)!=null
        if (same && resume && current.error.isBlank() && !hasNewFile) {
            if (!current.playing) play.toggle()
        } else {
            val position=if (same && resume) play.position.value
                else last?.takeIf { resume && it.index in it.work.tracks.indices && it.work.key(it.index)==work.key(track) }?.ms ?: 0L
            play.play(work,track,position)
        }
        dismissDetail()
        showPlayer=true
    }

    fun toggleFavorite(work: Work) {
        if (!work.allowed(unlocked) || !library.permitted(work)) return
        if (library.toggle(work)) message("已加入收藏") else message("已取消收藏")
    }

    fun enqueue(input: Work, indices: List<Int>) {
        val work=latest(input)
        if (!library.permitted(work)) { message("作品不符合 ASMR 或分级要求"); return }
        if (!work.allowed(unlocked)) { requestAge { enqueue(input,indices) }; return }
        if (!work.online) { message("当前作品无法在线下载"); return }
        val chosen=if (work.fromHentai && work!==input) indices.mapNotNull { slot ->
            if (slot in input.tracks.indices) work.tracks.indices.firstOrNull { work.key(it)==input.key(slot) } else null
        } else indices
        if (chosen.size!=indices.size) { message("音轨列表已更改，请重新选择"); inspect(work); return }
        val count=chosen.count { downloads.enqueue(work,it) }
        message(when (count) {
            0 -> "音轨已下载或正在下载"
            1 -> "已加入下载队列"
            else -> "已加入 $count 条下载任务"
        })
    }

    fun sharedText(raw: String) {
        val shared=HentaiLinks.shared(raw)
        if (shared!=null) { openSite(shared); return }
        val text=raw.trim().take(500)
        if (text.isEmpty()) return
        val found=(catalog.works + soundscapes + downloads.items.value.map { it.work }).filter { it.eligible }.firstOrNull {
            it.id==text || it.page.isNotBlank() && it.page in text || it.tracks.any { t -> t.url==text }
        }
        navigate(Tab.HOME)
        if (found!=null) { inspect(found); return }
        if (loading && currentCatalog.works.isEmpty() && resumeAfterSync==null) resumeAfterSync=text
        searchEditing(text)
        searchOpen=true
    }

    fun prepareExport(work: Work, index: Int): ExportFile? {
        if (!library.permitted(work) || !work.allowed(unlocked) || index !in work.tracks.indices) return null
        val track=work.tracks[index]
        val name=(if (work.tracks.size>1) "${work.title} - ${track.name}" else work.title)
            .replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""),"_").take(100)+"."+track.extension
        if (work.builtIn) return ExportFile(name,work) { app.assets.open(track.url.removePrefix("asset:///")) }
        val file=downloads.playable(work,index) ?: return null
        return ExportFile(name,work) { file.inputStream() }
    }

    fun exportTo(uri: Uri?) {
        val pending=pendingExport ?: return
        pendingExport=null
        if (uri == null || !pending.work.allowed(unlocked) || !library.permitted(pending.work)) return
        viewModelScope.launch {
            val ok=withContext(Dispatchers.IO) {
                runCatching {
                    pending.open().use { input ->
                        requireNotNull(app.contentResolver.openOutputStream(uri,"wt")).use { output -> input.copyTo(output) }
                    }
                }.isSuccess
            }
            message(if (ok) "音频已保存" else "保存失败，请检查剩余空间")
        }
    }
}
