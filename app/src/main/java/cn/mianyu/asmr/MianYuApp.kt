package cn.mianyu.asmr

import android.app.Application
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.work.Constraints
import androidx.work.NetworkType
import cn.mianyu.asmr.data.*
import cn.mianyu.asmr.player.Playback
import coil.ImageLoader
import coil.ImageLoaderFactory
import okhttp3.OkHttpClient

internal enum class SiteNetwork(val label:String) {
    OFFLINE("未联网"), VPN("系统 VPN"), WIFI("Wi-Fi"), MOBILE("移动网络"), OTHER("系统网络")
}

open class MianYuApp : Application(), ImageLoaderFactory {
    open val http: OkHttpClient by lazy { siteClient() }
    val source by lazy { Source(http) }
    internal fun siteNetwork(): SiteNetwork = runCatching {
        val cm=getSystemService(ConnectivityManager::class.java)
        val active=cm.activeNetwork ?: return@runCatching SiteNetwork.OFFLINE
        val state=cm.getNetworkCapabilities(active) ?: return@runCatching SiteNetwork.OTHER
        when {
            state.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> SiteNetwork.VPN
            state.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> SiteNetwork.WIFI
            state.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> SiteNetwork.MOBILE
            else -> SiteNetwork.OTHER
        }
    }.getOrDefault(SiteNetwork.OTHER)

    internal val siteHttp by lazy { http.forHentai { siteNetwork()==SiteNetwork.VPN } }
    val hentai by lazy { HentaiSource(siteHttp, { sessionUnlocked }) }
    // Media3 performs new calls for seeking, pre-buffering and subsequent tracks.
    // Bind each one to an actual track of the current queue, not a global referrer.
    val playbackCalls = okhttp3.Call.Factory { request ->
        val tagged=if (HentaiLinks.isCdn(request.url)) {
            val work=playback.state.value.queue.firstOrNull {
                it.work.fromHentai && it.work.allowed(sessionUnlocked) && it.track.url==request.url.toString()
            }?.work
            if (work==null) request else request.newBuilder()
                .tag(HentaiRequest::class.java,HentaiRequest(work.page,work.sitePostId) { sessionUnlocked }).build()
        } else request
        if (tagged.tag(HentaiRequest::class.java)!=null) siteHttp.newCall(tagged) else http.newCall(tagged)
    }
    private val config by lazy {
        val text = assets.open("sources.json").bufferedReader().use { it.readText() }
        codec.decodeFromString<Subscriptions>(text)
    }
    val defaults get()=config.feeds
    fun defaultsFor(adult: Boolean) = if (adult) config.adultFeeds else config.feeds
    val library by lazy { Library(this) }
    val sync by lazy { CatalogSync(this) }
    val downloads by lazy { Downloads(this) }
    val playback by lazy { Playback(this) }
    @Volatile var sessionUnlocked = false

    open fun transferConstraints(): Constraints {
        val network = if (library.settings.value.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
        return Constraints.Builder().setRequiredNetworkType(network).build()
    }

    override fun newImageLoader() = ImageLoader.Builder(this)
        .okHttpClient(http)
        .respectCacheHeaders(false)
        .crossfade(200)
        .build()
}
