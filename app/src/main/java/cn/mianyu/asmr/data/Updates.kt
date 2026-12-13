package cn.mianyu.asmr.data

import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.StatFs
import android.widget.Toast
import androidx.compose.runtime.*
import androidx.core.content.FileProvider
import androidx.core.content.edit
import cn.mianyu.asmr.BuildConfig
import cn.mianyu.asmr.MianYuApp
import cn.mianyu.asmr.R
import java.io.InputStream
import java.security.KeyStore
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import okhttp3.CertificatePinner
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import kotlinx.serialization.Serializable
import okhttp3.Request

/** The update origin uses a self-signed leaf. This client has a single verified trust
 * anchor and public-key pin. Keep platform hostname checks, and never change RSS trust. */
internal fun updateClient(source: OkHttpClient, base: String, certificate: () -> InputStream): OkHttpClient {
    val origin=base.toHttpUrl()
    require(origin.isHttps)
    if (origin.host!="frp-cat.com" || origin.port!=22297) return source
    val leaf=certificate().use { CertificateFactory.getInstance("X.509").generateCertificate(it) as X509Certificate }
    leaf.checkValidity()
    val store=KeyStore.getInstance(KeyStore.getDefaultType()).apply {
        load(null,null)
        setCertificateEntry("mianyu-updates",leaf)
    }
    val factory=TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(store) }
    val trust=factory.trustManagers.filterIsInstance<X509TrustManager>().single()
    val ssl=SSLContext.getInstance("TLS").apply { init(null,arrayOf(trust),null) }
    val pins=CertificatePinner.Builder().add(origin.host,CertificatePinner.pin(leaf)).build()
    return source.newBuilder().sslSocketFactory(ssl.socketFactory,trust).certificatePinner(pins).build()
}

@Serializable
data class Release(
    val packageName: String,
    val versionCode: Long,
    val versionName: String,
    val file: String,
    val size: Long,
    val sha256: String,
    val notes: String = "",
) {
    fun newerThan(current: Int) = versionCode > current.toLong()

    fun validate(expected: String) {
        if (packageName!=expected || versionCode<1 || versionName.length !in 1..64 ||
            !file.matches(Regex("""[a-zA-Z0-9_-][a-zA-Z0-9._-]{0,120}\.apk""")) ||
            !sha256.matches(Regex("[a-f0-9]{64}")) || size !in 1..268435456L || notes.length>1500)
            throw SourceError("版本清单校验不通过")
    }
}

class UpdateController(private val app: MianYuApp,private val scope: CoroutineScope) {
    private val base = BuildConfig.UPDATE_BASE
    private val client by lazy { updateClient(app.http,base) { app.resources.openRawResource(R.raw.mianyu_updates) } }
    var status by mutableStateOf("当前版本 ${BuildConfig.VERSION_NAME}")
        private set
    var prompt by mutableStateOf(false)
    var release by mutableStateOf<Release?>(null)
        private set
    var progress by mutableIntStateOf(-1)
        private set
    private var job: Job? = null
    private var attemptedAt = 0L
    @Volatile private var download: okhttp3.Call? = null

    fun cancelDownload() {
        if (progress < 0) return
        job?.cancel()
        download?.cancel()
        status="已取消下载"
        prompt=false
    }

    fun check(manual: Boolean=false) {
        if (BuildConfig.DEBUG && !manual) return
        if (job?.isActive==true) return
        val prefs = app.getSharedPreferences("update_checks",0)
        val key = base.stableId() + "_" + BuildConfig.VERSION_CODE
        if (!manual && System.currentTimeMillis()-attemptedAt in 0L..600000L) return
        if (!manual && System.currentTimeMillis()-prefs.getLong(key,0L) in 0L..21600000L) return
        attemptedAt=System.currentTimeMillis()
        status="正在检查版本…"
        job=scope.launch {
            try {
                val candidate=withContext(Dispatchers.IO) {
                    val url=base+"update-"+BuildConfig.APPLICATION_ID+".json"
                    val call=client.newCall(Request.Builder().url(url).tag(NoRedirect::class.java,NoRedirect).build())
                    call.timeout().timeout(20,TimeUnit.SECONDS)
                    call.execute().use { res ->
                        if (res.code==404) throw SourceError("此服务器尚未发布当前渠道的版本")
                        val body=res.body ?: throw SourceError("版本清单为空")
                        if (res.code!=200 || body.source().request(16385)) throw SourceError("无法读取版本清单")
                        codec.decodeFromString<Release>(body.string()).also { it.validate(BuildConfig.APPLICATION_ID) }
                    }
                }
                prefs.edit { putLong(key,System.currentTimeMillis()) }
                if (candidate.newerThan(BuildConfig.VERSION_CODE)) {
                    release=candidate
                    status="发现 ${candidate.versionName}"
                    prompt=true
                } else status="已是最新版本 · ${BuildConfig.VERSION_NAME}"
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                status=e.friendly()
                if (manual) Toast.makeText(app,status,Toast.LENGTH_SHORT).show()
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun verifyPackage(file: File, info: Release) {
        val pm=app.packageManager
        val flags=if (Build.VERSION.SDK_INT>=28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val update=pm.getPackageArchiveInfo(file.path,flags) ?: throw SourceError("安装包无效")
        val current=pm.getPackageInfo(app.packageName,flags)
        fun certs(pkg: PackageInfo) = (if (Build.VERSION.SDK_INT>=28) pkg.signingInfo?.apkContentsSigners
            else pkg.signatures)?.toSet().orEmpty()
        val code=if (Build.VERSION.SDK_INT>=28) update.longVersionCode else update.versionCode.toLong()
        if (update.packageName!=app.packageName || code!=info.versionCode || code<=BuildConfig.VERSION_CODE ||
            update.versionName!=info.versionName || certs(current).isEmpty() || certs(update)!=certs(current))
            throw SourceError("包名、版本或签名不匹配，已停止安装")
    }

    fun install() {
        val update=release ?: return
        if (job?.isActive==true) return
        progress=0
        status="正在下载安装包…"
        job=scope.launch {
            try {
                val file=withContext(Dispatchers.IO) {
                    val dir=File(app.cacheDir,"updates").apply { mkdirs() }
                    if (StatFs(dir.path).availableBytes < update.size + 1048576) throw SourceError("安装包保存空间不足")
                    val part=File(dir,"next.part")
                    val output=File(dir,"next.apk")
                    try {
                        val req=Request.Builder().url(base+update.file).tag(NoRedirect::class.java,NoRedirect).build()
                        val digest=MessageDigest.getInstance("SHA-256")
                        val call=client.newCall(req)
                        download=call
                        ensureActive()
                        call.timeout().timeout(10,TimeUnit.MINUTES)
                        call.execute().use { response ->
                            if (response.code!=200) throw IOException("download")
                            val input=requireNotNull(response.body).byteStream()
                            val buf=ByteArray(65536)
                            var written=0L
                            part.outputStream().use { stream ->
                                while (true) {
                                    ensureActive()
                                    val count=input.read(buf)
                                    if (count<0) break
                                    written+=count
                                    if (written>update.size) throw SourceError("安装包大小不匹配")
                                    digest.update(buf,0,count)
                                    stream.write(buf,0,count)
                                    progress=(written*100/update.size).toInt()
                                }
                                stream.fd.sync()
                            }
                            if (written!=update.size || digest.digest().joinToString("") { "%02x".format(it) }!=update.sha256)
                                throw SourceError("安装包校验失败")
                        }
                        if (!part.renameTo(output)) throw SourceError("保存安装包失败")
                        verifyPackage(output,update)
                        output
                    } catch (e: Exception) {
                        part.delete()
                        output.delete()
                        throw e
                    }
                }
                val uri=FileProvider.getUriForFile(app,app.packageName+".updates",file)
                val intent=Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri,"application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                app.startActivity(intent)
                prompt=false
                status="已交给系统安装器，请按系统提示确认"
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { if (isActive) status=e.friendly() }
            finally { download=null; progress=-1 }
        }
    }
}
