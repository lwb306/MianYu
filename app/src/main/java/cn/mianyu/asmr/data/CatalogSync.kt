package cn.mianyu.asmr.data

import cn.mianyu.asmr.MianYuApp
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class CatalogSync(private val app: MianYuApp) {
    private val gate = Mutex()
    private val library get() = app.library

    /** Fetch each section independently. Serialize just the commit so concurrent loads cannot
     * overwrite one another or change the other section's selected subscriptions. */
    suspend fun refresh(feeds: List<String>? = null, adult: Boolean=false) {
        if (adult && !app.sessionUnlocked) throw SourceError("请先解锁 R18 分区")
        val defaults=app.defaultsFor(adult)
        val subscriptions=feeds ?: library.settings.value.feedsFor(adult)
        val incoming=app.source.catalog(subscriptions.ifEmpty { defaults },library.cache.value.forSection(adult),adult)
        if (feeds!=null && incoming.staleSources>0)
            throw SourceError("有 ${incoming.staleSources} 个地址无法读取，仍在使用原订阅")
        if (feeds!=null && incoming.works.isEmpty())
            throw SourceError(if (adult) "没有同时符合 R18 和 ASMR 要求的音频，已保留原订阅" else "没有符合条件的全年龄 ASMR，已保留原订阅")
        withContext(Dispatchers.Main.immediate) {
            gate.withLock {
                ensureActive()
                if (adult && !app.sessionUnlocked) return@withLock
                val playing=app.playback.state.value.item?.work
                if (playing!=null && incoming.withdraws(playing)) app.playback.close()
                library.applyCatalog(incoming,adult)
                app.downloads.applyCatalog(incoming)
                if (feeds!=null) {
                    val saved=if (feeds==defaults) emptyList() else feeds
                    val now=library.settings.value
                    library.update(if (adult) now.copy(adultFeeds=saved) else now.copy(feeds=saved))
                }
            }
        }
    }
}
