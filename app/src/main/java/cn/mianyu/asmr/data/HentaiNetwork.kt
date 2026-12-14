package cn.mianyu.asmr.data

import java.io.EOFException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.InetAddress
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import javax.net.ssl.SSLPeerUnverifiedException
import java.security.cert.CertificateException
import okhttp3.Dns
import okhttp3.OkHttpClient

/** A separate resolver per client. Only its fixed hosts can use synthetic DNS on an active VPN. */
internal class FixedHostDns(
    private val system: Dns = Dns.SYSTEM,
    private val fixedHost: (String) -> Boolean,
    private val vpnActive: () -> Boolean = { false }
) : Dns {
    override fun lookup(hostname: String): List<InetAddress> {
        val addresses=system.lookup(hostname).distinct()
        if (addresses.isEmpty()) throw UnknownHostException()
        if (!fixedHost(hostname))
            return addresses.filter(PublicDns::allowed).ifEmpty { throw UnknownHostException() }

        val normal=addresses.filter { PublicDns.allowed(it) || publicNat64(it.address) }
        if (normal.isEmpty()) {
            // Some system VPNs supply synthetic DNS answers. Never use the benchmark range
            // off VPN, as a fallback from a real address, or for a user-supplied host.
            val virtual=addresses.filter { synthetic(it.address) }
            if (virtual.size==addresses.size && vpnActive()) return virtual
            throw SiteAddressFailure(virtual.isNotEmpty())
        }
        // Avoid spending the whole page timeout on one unreachable address family.
        val (first,other)=normal.partition { it.address.size==normal.first().address.size }
        if (other.isEmpty()) return normal
        return buildList {
            for (i in 0 until maxOf(first.size,other.size)) {
                first.getOrNull(i)?.let(::add)
                other.getOrNull(i)?.let(::add)
            }
        }
    }

    private fun synthetic(b:ByteArray) = b.size==4 && (b[0].toInt() and 255)==198 &&
        (b[1].toInt() and 255) in 18..19

    private fun publicNat64(b:ByteArray):Boolean {
        // RFC 6052 well-known prefix 64:ff9b::/96. Check the embedded IPv4 as well.
        if (b.size!=16 || b[0].toInt()!=0 || b[1].toInt()!=0x64 ||
            (b[2].toInt() and 255)!=0xff || (b[3].toInt() and 255)!=0x9b || (4..11).any { b[it].toInt()!=0 }) return false
        return PublicDns.allowed(InetAddress.getByAddress(b.copyOfRange(12,16)))
    }
}

internal class SiteAddressFailure(val virtual:Boolean) : UnknownHostException()
internal class SiteHttpFailure(val status:Int, hint:String) : SourceError(hint)

/** Keep the OS resolver, proxy and certificate verification. Leave RSS and updates alone. */
internal fun OkHttpClient.forHentai(vpnActive:()->Boolean = { false }):OkHttpClient =
    newBuilder().dns(FixedHostDns(Dns.SYSTEM,HentaiLinks::networkHost,vpnActive)).build()

internal fun IOException.siteRetryable():Boolean =
    (this is EOFException || this is SocketException) && this !is NoRouteToHostException &&
        this !is ConnectException && cause !is SSLException

/** These messages are also used by the media player. Never expose a URL, IP or search term. */
internal fun Throwable.siteMessage():String? {
    val chain=generateSequence(this) { it.cause }.take(10).toList()
    chain.filterIsInstance<SourceError>().firstOrNull()?.let { return it.friendly() }
    chain.filterIsInstance<SiteAddressFailure>().firstOrNull()?.let {
        return if (it.virtual) "DNS 返回了虚拟地址，请检查系统 VPN 是否已连接且包含眠屿"
        else "DNS 没有返回可用的公网地址，请检查当前网络的 DNS 设置"
    }
    return when {
        chain.any { it is CertificateException || it is SSLPeerUnverifiedException } ->
            "证书校验失败，请检查设备时间和网络证书"
        chain.any { it is SSLException } ->
            "无法建立安全连接，请检查设备时间或换个网络重试"
        chain.any { it is UnknownHostException } -> "域名解析失败，请检查系统 DNS 和代理软件对眠屿的联网设置"
        chain.any { it is InterruptedIOException } -> "请求超时，请检查网络后重试"
        chain.any { it is NoRouteToHostException } -> "当前网络没有可用的连接路径，请切换网络重试"
        chain.any { it is ConnectException } -> "无法连接到服务器，请检查应用联网权限或切换网络"
        chain.any { it is SocketException || it is EOFException } -> "连接中断，请稍后重试"
        else -> null
    }
}
