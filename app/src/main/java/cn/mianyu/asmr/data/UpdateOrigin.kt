package cn.mianyu.asmr.data

import cn.mianyu.asmr.BuildConfig
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.util.concurrent.TimeUnit

/** Only the updater can request the repository's release assets. */
internal object UpdateRequest

internal object UpdateOrigin {
    private const val RELEASES = "https://github.com/lwb306/MianYu/releases/"
    const val LATEST = RELEASES + "latest/download/"
    private const val DOWNLOAD = RELEASES + "download/"
    private const val CDN = "release-assets.githubusercontent.com"
    private val cdnPath = Regex("""/github-production-release-asset/1494766838/[a-fA-F0-9]{8}-(?:[a-fA-F0-9]{4}-){3}[a-fA-F0-9]{12}""")
    private val version = Regex("""[0-9]{1,9}(?:\.[0-9]{1,9}){2}(?:-preview)?""")
    private val apk = Regex("""[a-zA-Z0-9_-][a-zA-Z0-9._-]{0,120}\.apk""")
    val manifest get() = "update-" + BuildConfig.APPLICATION_ID + ".json"

    fun fixedHost(host: String) = host == "github.com" || host == CDN

    /** An upgrade offered just before a second release must still request the original APK. */
    fun apkUrl(base: String, release: Release): String {
        if (base != LATEST) return base + release.file
        if (!version.matches(release.versionName) || !apk.matches(release.file))
            throw SourceError("GitHub 版本或文件名无效")
        return DOWNLOAD + "v" + release.versionName + "/" + release.file
    }

    fun validTagUrl(url: HttpUrl, file: String): Boolean {
        val raw = url.toString()
        if (!raw.startsWith(DOWNLOAD + "v") || !raw.endsWith("/" + file)) return false
        return version.matches(raw.removePrefix(DOWNLOAD + "v").removeSuffix("/" + file))
    }

    fun initial(url: HttpUrl, base: String = BuildConfig.UPDATE_BASE): Boolean {
        if (!url.isHttps || url.username.isNotEmpty() || url.password.isNotEmpty() ||
            url.query != null || url.fragment != null) return false
        if (url.toString() == base + manifest) return true
        val filename = url.pathSegments.last()
        if (!apk.matches(filename)) return false
        return if (base == LATEST) validTagUrl(url, filename) else url.toString() == base + filename
    }

    fun asset(url: HttpUrl) = SiteLinks.valid(url) && url.host == CDN &&
        cdnPath.matches(url.encodedPath) && !url.encodedQuery.isNullOrBlank()
}

/** Keep release checks on platform TLS. Support system VPN DNS only for the two fixed hosts. */
internal fun OkHttpClient.forUpdates(base: String, vpn: () -> Boolean): OkHttpClient =
    if (base != UpdateOrigin.LATEST) this
    else newBuilder().dns(FixedHostDns(Dns.SYSTEM, UpdateOrigin::fixedHost, vpn)).build()

/** Resolve GitHub's latest -> version -> short-lived asset links explicitly. No automatic
 * redirects, credentials, persistent signed URLs, or reuse across filenames. */
internal class ReleaseRequests(private val now: () -> Long = System::nanoTime) {
    private data class Ticket(val file: HttpUrl, val url: HttpUrl, val issued: Long)
    @Volatile private var cached: Ticket? = null

    fun execute(chain: Interceptor.Chain, start: Request): Response {
        val origin = start.url
        if (start.method != "GET" || !UpdateOrigin.initial(origin))
            throw SourceError("无效的更新地址")
        val github = BuildConfig.UPDATE_BASE == UpdateOrigin.LATEST
        val filename = origin.pathSegments.last()
        val packageFile = filename.endsWith(".apk")
        val ticket = cached?.takeIf {
            github && packageFile && it.file == origin &&
                now() - it.issued in 0 until TimeUnit.MINUTES.toNanos(5)
        }
        var next = ticket?.url ?: origin
        var retry = ticket != null
        repeat(4) {
            val response = chain.proceed(start.newBuilder().url(next).build())
            if (response.request.url != next) {
                response.close()
                throw SourceError("更新请求地址异常")
            }
            if (retry && response.code in setOf(401, 403, 404, 410, 618)) {
                response.close()
                cached = null
                retry = false
                next = origin
                return@repeat
            }
            if (!response.isRedirect) {
                if (packageFile && !retry && response.isSuccessful && UpdateOrigin.asset(next))
                    cached = Ticket(origin, next, now())
                // Do not expose a temporary URL to the UI or store it in the update plan.
                return response.newBuilder().request(start).build()
            }
            val to = response.use { it.header("Location")?.let(next::resolve) }
            val tagged = !packageFile && next == origin && to != null && UpdateOrigin.validTagUrl(to, filename)
            if (!github || next.host != "github.com" || to == null ||
                !(tagged || UpdateOrigin.asset(to)))
                throw SourceError("更新链接跳转异常")
            next = to
        }
        throw SourceError("更新链接跳转过多")
    }
}
