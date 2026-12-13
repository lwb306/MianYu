package cn.mianyu.asmr.data

import cn.mianyu.asmr.BuildConfig
import java.io.IOException
import java.net.InetAddress
import java.net.UnknownHostException
import java.security.MessageDigest
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Response

open class SourceError(message: String) : IOException(message)

fun String.stableId(): String = MessageDigest.getInstance("SHA-256").digest(toByteArray())
    .take(12).joinToString("") { "%02x".format(it) }

object SiteLinks {
    private val host = Regex("""[a-z0-9.-]+\.[a-z]{2,63}""")
    private val mediaPath = Regex("""\.(mp3|m4a|mp4|aac|ogg|opus|wav|flac|webm|mka)$""",RegexOption.IGNORE_CASE)
    fun valid(url: HttpUrl) = url.isHttps && url.port == 443 && url.username.isEmpty() &&
        url.password.isEmpty() && url.fragment == null && url.host.matches(host) &&
        listOf(".local",".internal",".localhost").none(url.host::endsWith) && ".." !in url.host

    fun resolve(input: String): String? {
        if (input.length !in 10..4096 || !input.startsWith("https://") ||
            input.any { it.code <= 32 || it == '\\' } || '@' in input.substringAfter("://").substringBefore('/')) return null
        return input.toHttpUrlOrNull()?.takeIf(::valid)?.toString()
    }

    fun base(input: String): String? {
        val url = resolve(input.trim())?.toHttpUrlOrNull() ?: return null
        if (url.query != null) return null
        return url.toString().trimEnd('/') + "/"
    }

    fun media(input: String): String? = resolve(input)?.takeIf {
        mediaPath.containsMatchIn(it.substringBefore('?'))
    }
}

/** The HTTP client connects only to the addresses validated here, including after redirects. */
object PublicDns : Dns {
    fun allowed(ip: InetAddress): Boolean {
        if (ip.isAnyLocalAddress || ip.isLoopbackAddress || ip.isLinkLocalAddress ||
            ip.isSiteLocalAddress || ip.isMulticastAddress) return false
        val b = ip.address.map { it.toInt() and 255 }
        return if (b.size == 16) b[0] in 32..63 && !(b[0]==32 && b[1]==2)
        else b[0] in 1..223 && !(b[0]==100 && b[1] in 64..127) &&
            !(b[0]==198 && b[1] in 18..19) && !(b[0]==192 && b[1]==0 && b[2]==0)
    }
    override fun lookup(hostname: String): List<InetAddress> =
        Dns.SYSTEM.lookup(hostname).filter(::allowed).ifEmpty { throw UnknownHostException("非公共地址") }
}

class SourceInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        chain.request().tag(HentaiRequest::class.java)?.let { return it.execute(chain) }
        var next = chain.request().newBuilder().removeHeader("Referer").removeHeader("Authorization")
            .removeHeader("Cookie").header("User-Agent","MianYu/1.4 ASMR").build()
        for (i in 0..6) {
            val update = next.tag(NoRedirect::class.java)!=null
            if (update) {
                if (!trustedUpdate(next.url)) throw SourceError("无效的更新地址")
            } else if (!SiteLinks.valid(next.url)) throw SourceError("仅支持公共 HTTPS 地址")
            if (HentaiLinks.isCdn(next.url) || next.url.host==HentaiLinks.ORIGIN || next.url.host.endsWith("."+HentaiLinks.ORIGIN))
                throw SourceError("请从独立站点入口访问")
            val result = chain.proceed(next)
            if (!result.isRedirect) return result
            val to = result.use { it.header("Location")?.let(next.url::resolve) }
            if (to == null || !SiteLinks.valid(to) || next.tag(NoRedirect::class.java) != null)
                throw SourceError("不支持的跳转地址")
            next = next.newBuilder().url(to).removeHeader("If-None-Match").build()
        }
        throw SourceError("链接跳转过多")
    }
}

/** Only the APK updater may use the dedicated server port. Feed URLs cannot opt in. */
internal fun trustedUpdate(url: HttpUrl): Boolean {
    val base = BuildConfig.UPDATE_BASE
    if (!url.isHttps || url.query!=null || url.fragment!=null || !url.toString().startsWith(base)) return false
    val name=url.toString().removePrefix(base)
    return name=="update-"+BuildConfig.APPLICATION_ID+".json" ||
        name.matches(Regex("""[a-zA-Z0-9_-][a-zA-Z0-9._-]{0,120}\.apk"""))
}

object NoRedirect
