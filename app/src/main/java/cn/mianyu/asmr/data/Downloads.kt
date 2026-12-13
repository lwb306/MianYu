package cn.mianyu.asmr.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import androidx.core.content.edit
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.SystemClock
import android.os.StatFs
import androidx.core.app.NotificationCompat
import androidx.work.*
import cn.mianyu.asmr.MainActivity
import cn.mianyu.asmr.MianYuApp
import cn.mianyu.asmr.R
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString

@Serializable
enum class Phase(val label: String) {
    QUEUED("等待下载"), RUNNING("下载中"), PAUSED("已暂停"), FAILED("下载失败"), DONE("已下载")
}

@Serializable
data class Download(
    val work: Work, val index: Int, val requestId: String,
    val phase: Phase = Phase.QUEUED, val bytes: Long = 0, val total: Long = -1,
    val error: String = "", val createdAt: Long = System.currentTimeMillis(),
) {
    val key get() = work.key(index)
    val track get() = work.tracks[index]
    val percent get() = if (total <= 0L) 0 else (bytes*100/total).coerceIn(0,100).toInt()
    val busy get() = phase == Phase.RUNNING || phase == Phase.QUEUED
}

class Downloads(private val app: MianYuApp) {
    private val directory = File(app.filesDir, "offline")
    private val prefs = app.getSharedPreferences("transfers", Context.MODE_PRIVATE)
    private val jobs = WorkManager.getInstance(app)
    private val gates = ConcurrentHashMap<String,Mutex>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _items = MutableStateFlow(prefs.all.values.mapNotNull { value ->
        runCatching {
            val original = codec.decodeFromString<Download>(value as String)
            val saved=original.copy(work=original.work.migrated())
            val file = file(saved)
            when {
                file.length() > 0 -> saved.copy(phase=Phase.DONE,bytes=file.length(),total=file.length(),error="")
                saved.phase == Phase.DONE -> saved.copy(phase=Phase.FAILED,bytes=0,error="本机文件已丢失")
                else -> saved
            }
        }.getOrNull()
    }.sortedByDescending { it.createdAt })
    val items = _items.asStateFlow()
    val slots = Semaphore(2)
    private val siteSlot = Semaphore(1)
    suspend fun <T> withSlot(item: Download, run: suspend ()->T): T {
        return if (item.work.fromHentai) siteSlot.withPermit { slots.withPermit { run() } }
            else slots.withPermit { run() }
    }
    fun pauseSite() {
        items.value.filter { it.busy && it.work.fromHentai }.forEach(::pause)
    }

    init {
        // Repair entries if Android killed the process between writing our record and enqueueing.
        items.value.filter { it.busy && !it.work.eligible }.forEach(::pause)
        if (!app.sessionUnlocked) pauseSite()
        val pending = items.value.filter { it.busy && it.work.eligible }
        scope.launch {
            for (task in pending) {
                val info = runCatching { jobs.getWorkInfoById(java.util.UUID.fromString(task.requestId)).get() }.getOrNull()
                if (info == null || info.state.isFinished) {
                    update(task.copy(phase = Phase.PAUSED, error = "上次下载已中断"), onlyIfBusy = true)
                }
            }
        }
    }

    fun mutex(key: String) = gates.computeIfAbsent(key) { Mutex() }
    fun file(task: Download): File {
        require(task.key.matches(Regex("""[a-z0-9_]+""")))
        require(task.track.extension.matches(Regex("""[a-z0-9]{1,6}""")))
        return File(directory, "${task.key}.${task.track.extension}")
    }
    fun savedWork(workId: String): Work? = items.value.firstOrNull {
        it.work.id == workId && it.work.eligible && it.phase == Phase.DONE && file(it).length() > 0
    }?.work

    fun playable(work: Work, index: Int): File? {
        val saved = items.value.firstOrNull { it.key == work.key(index) && it.phase == Phase.DONE } ?: return null
        if (!work.allowed(app.sessionUnlocked) || !saved.work.allowed(app.sessionUnlocked)) return null
        return file(saved).takeIf { it.isFile && it.length() > 0 }
    }
    fun active(task: Download) = items.value.any { it.requestId == task.requestId && it.busy }

    @Synchronized
    private fun persist(value: Download) {
        _items.value = (listOf(value) + _items.value.filterNot { it.key == value.key }).sortedByDescending { it.createdAt }
        prefs.edit { putString(value.key,codec.encodeToString(value)) }
    }
    @Synchronized
    fun update(value: Download, onlyIfBusy: Boolean = true) {
        val previous = items.value.find { it.requestId == value.requestId } ?: return
        if (onlyIfBusy && !previous.busy) return
        // A worker can hold pre-refresh metadata. Only progress and phase may change.
        persist(value.copy(work=previous.work,index=previous.index))
    }

    @Synchronized
    fun applyCatalog(incoming: Catalog) {
        val fresh=incoming.works.associateBy { it.id }
        items.value.forEach { task ->
            val work=task.work
            val current=fresh[work.id]
            val slot=if (current?.fromHentai==true) current.tracks.indices.firstOrNull {
                current.key(it)==task.key
            } ?: -1 else task.index
            val sameFile=current!=null && slot>=0 && (current.fromHentai || current.tracks.getOrNull(slot)?.url==task.track.url)
            if (incoming.withdraws(work) && task.busy) pause(task)
            val stopped=items.value.firstOrNull { it.requestId==task.requestId } ?: return@forEach
            when {
                // Re-admit a verified file only when its recording and audio URL still match.
                sameFile -> persist(stopped.copy(work=current,index=slot))
                incoming.withdraws(work) -> persist(stopped.copy(work=work.copy(rating=Rating.UNKNOWN,labelVersion=0)))
            }
        }
    }

    @Synchronized
    fun clearExcluded() {
        items.value.filterNot { it.work.eligible }.forEach(::remove)
    }

    @Synchronized
    fun enqueue(work: Work, index: Int): Boolean {
        if (!work.online || !app.library.permitted(work) || !work.allowed(app.sessionUnlocked) || index !in work.tracks.indices || SiteLinks.media(work.tracks[index].url) == null)
            return false
        val key = work.key(index)
        val old = items.value.firstOrNull { it.key == key }
        if (old!=null && (!old.work.eligible || old.busy || old.phase==Phase.DONE && file(old).isFile)) return false
        val request = OneTimeWorkRequestBuilder<AudioWorker>()
            .setConstraints(app.transferConstraints())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 20, TimeUnit.SECONDS)
            .addTag("mianyu-transfer").build()
        val task = Download(work,index,request.id.toString(),bytes=old?.bytes ?: 0L,total=old?.total ?: -1)
        persist(task)
        val operation = jobs.enqueueUniqueWork("download-$key",ExistingWorkPolicy.REPLACE,request)
        scope.launch {
            try { operation.result.get() }
            catch (_: Exception) { update(task.copy(phase=Phase.FAILED,error="无法加入下载队列")) }
        }
        return true
    }

    @Synchronized
    fun pause(task: Download) {
        if (!active(task)) return
        update(task.copy(phase=Phase.PAUSED,error=""))
        jobs.cancelUniqueWork("download-${task.key}")
    }

    @Synchronized
    fun remove(task: Download) {
        if (items.value.none { it.requestId == task.requestId }) return
        _items.value = items.value.filterNot { it.key == task.key }
        prefs.edit { remove(task.key) }
        jobs.cancelUniqueWork("download-${task.key}")
        scope.launch {
            mutex(task.key).withLock {
                if (items.value.none { it.key == task.key }) {
                    val path = file(task).path
                    listOf("",".part",".validator").forEach { File(path+it).delete() }
                }
            }
        }
    }
}

class AudioWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context,params) {
    private val app = context.applicationContext as MianYuApp
    private val downloads = app.downloads

    private fun foreground(item: Download): ForegroundInfo {
        val channel = "offline"
        val manager = app.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(channel,"离线下载",NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(app, 2,
            Intent(app,MainActivity::class.java).putExtra("open_downloads",true),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification = NotificationCompat.Builder(app,channel)
            .setSmallIcon(R.drawable.ic_download)
            .setContentTitle(if (item.work.rating.restricted ||
                downloads.items.value.any { it.key==item.key && it.work.rating.restricted })
                    "眠屿 · 下载音轨" else item.work.title)
            .setContentText(if (item.total > 0) "${item.percent}%  ·  ${sizeText(item.total)}" else "正在下载")
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(open).setOnlyAlertOnce(true).setOngoing(true)
            .setProgress(100,item.percent,item.total <= 0).build()
        val notificationId = 10000 + (item.key.hashCode() and 0xFFFF)
        return if (Build.VERSION.SDK_INT >= 29) ForegroundInfo(notificationId,notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
                else ForegroundInfo(notificationId, notification)
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val task = downloads.items.value.firstOrNull { it.requestId == id.toString() && it.busy && it.work.eligible }
            ?: return@withContext Result.success()
        if (task.work.fromHentai && !app.sessionUnlocked) {
            downloads.update(task.copy(phase=Phase.PAUSED,error="确认年龄后可继续下载"))
            return@withContext Result.success()
        }
        downloads.withSlot(task) {
            downloads.mutex(task.key).withLock {
                if (!downloads.active(task)) return@withLock Result.success()
                var current = task.copy(phase=Phase.RUNNING,error="")
                downloads.update(current)
                try {
                    var inForeground = false
                    try {
                        setForeground(foreground(current))
                        inForeground = true
                    } catch (_: IllegalStateException) {
                        // Android may defer promotion when a background job resumes. WorkManager
                        // can still run a regular short transfer under its normal time limit.
                    }
                    var last = 0L
                    if (!task.work.online) throw SourceError("旧版任务已停用，已下载文件仍可播放")
                    val client=if (task.work.fromHentai) app.siteHttp else app.http
                    val site=task.work.takeIf { it.fromHentai }
                    val transfer = AudioTransfer(client,site?.page,site?.sitePostId) { directory ->
                        StatFs(directory.path).availableBytes
                    }
                    val bytes = transfer.download(task.track.url,downloads.file(task),
                        active = { isActive && !isStopped && downloads.active(task) && (!task.work.fromHentai || app.sessionUnlocked) }) { n,total ->
                        val now = SystemClock.elapsedRealtime()
                        if (now - last > 640L) {
                            last = now
                            current = current.copy(bytes=n,total=total)
                            downloads.update(current)
                            if (inForeground && !isStopped) setForegroundAsync(foreground(current))
                        }
                    }
                    downloads.update(current.copy(phase=Phase.DONE,bytes=bytes,total=bytes))
                    Result.success()
                } catch (e: CancellationException) {
                    downloads.update(current.copy(phase=Phase.QUEUED))
                    throw e
                } catch (e: Exception) {
                    val site=task.work.fromHentai
                    if (e is IOException && e !is SourceError && runAttemptCount < 2 &&
                        !(site && (e is SiteAddressFailure || e is javax.net.ssl.SSLException))) {
                        downloads.update(current.copy(phase=Phase.QUEUED,error="网络中断，等待重试"))
                        Result.retry()
                    } else {
                        val reason=if(site) e.siteMessage() ?: e.friendly() else e.friendly()
                        downloads.update(current.copy(phase=Phase.FAILED,error=reason))
                        Result.failure()
                    }
                }
            }
        }
    }
}
