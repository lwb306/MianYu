package cn.mianyu.asmr.player

import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.media3.common.*
import cn.mianyu.asmr.MianYuApp
import cn.mianyu.asmr.data.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class QueueItem(val work: Work, val index: Int) {
    val track get() = work.tracks[index]
    val key get() = work.key(index)
    val title get() = if (work.tracks.size > 1) track.name else work.title
}

data class PlayState(
    val queue: List<QueueItem> = emptyList(),
    val cursor: Int = 0,
    val playing: Boolean = false,
    val loading: Boolean = false,
    val duration: Long = 0L,
    val speed: Float = 1f,
    val repeat: Int = Player.REPEAT_MODE_ALL,
    val offline: Boolean = false,
    val error: String = "",
) {
    val item get() = queue.getOrNull(cursor)
}

/** All calls that touch the Media3 player run on the main looper, including notification events. */
class Playback(private val app: MianYuApp) {
    private val serviceIntent = Intent(app,PlaybackService::class.java)
    private val _state = MutableStateFlow(PlayState(speed=app.library.settings.value.speed))
    val state = _state.asStateFlow()
    private val _position = MutableStateFlow(0L)
    val position = _position.asStateFlow()
    private val _timeLeft = MutableStateFlow(0L)
    val timeLeft = _timeLeft.asStateFlow()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var player: Player? = null
    private var clock: Job? = null
    private var deadline = 0L
    private var endOfTrack = false
    private var nextSave = 0L
    private var starting = false
    private var connecting = false
    private var pending: (() -> Unit)? = null

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (starting) return
            sync()
            if (events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION) ||
                events.contains(Player.EVENT_IS_PLAYING_CHANGED) ||
                events.contains(Player.EVENT_POSITION_DISCONTINUITY)) save()
        }

        override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
            if (!starting && endOfTrack && (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
                        reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT)) {
                player?.pause()
                sleepTimer(0)
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val siteMessage=if (state.value.item?.work?.fromHentai==true) {
                generateSequence<Throwable>(error) { it.cause }.take(8).filterIsInstance<SourceError>().firstOrNull()?.message
            } else null
            val message = siteMessage ?: when (error.errorCode) {
                PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
                PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE -> "音频暂不可用，请刷新音库后重试"
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "连接失败，请检查网络后重试"
                else -> "暂时无法播放此音轨，请重试"
            }
            _state.value = state.value.copy(error=message,loading=false,playing=false)
        }
    }

    fun attach(engine: Player) {
        connecting=false
        player = engine
        engine.addListener(listener)
        clock?.cancel()
        clock = scope.launch {
            while (isActive) {
                delay(400)
                if (engine.isPlaying) {
                    if (deadline==0L && _timeLeft.value>0) deadline=SystemClock.elapsedRealtime()+_timeLeft.value*1000L
                    _position.value = engine.currentPosition.coerceAtLeast(0)
                    if (SystemClock.elapsedRealtime() >= nextSave) save()
                }
                if (deadline > 0L) {
                    val left = (deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0)
                    _timeLeft.value = (left+999L)/1000L
                    if (left == 0L) {
                        engine.pause()
                        sleepTimer(0)
                    }
                }
            }
        }
    }

    fun detach(engine: Player) {
        if (engine !== player) return
        save()
        clock?.cancel()
        player?.removeListener(listener)
        player = null
        sleepTimer(0)
        _state.value = state.value.copy(playing=false, loading=false)
    }

    fun startPending() {
        val action = pending
        pending = null
        action?.invoke()
    }

    private fun connect(play: () -> Unit) {
        if (player != null) { play(); return }
        pending = play
        if (!connecting) {
            connecting=true
            try {
                ContextCompat.startForegroundService(app,serviceIntent)
            } catch (_: IllegalStateException) {
                connecting=false
                pending = null
                _state.value = state.value.copy(error="请在应用前台启动播放",loading=false)
            }
        }
    }

    private fun sync() {
        val engine = player ?: return
        val old = state.value
        val index = engine.currentMediaItemIndex
        val entry = old.queue.getOrNull(index) ?: return
        val duration = engine.duration.takeIf { it > 0 } ?: (entry.track.seconds * 1000)
        _position.value = engine.currentPosition.coerceAtLeast(0)
        if (engine.playbackState == Player.STATE_ENDED && endOfTrack) sleepTimer(0)
        _state.value = old.copy(
            cursor = index, duration = duration,
            playing = engine.isPlaying || (engine.playWhenReady && engine.playbackState == Player.STATE_BUFFERING),
            loading = engine.playbackState == Player.STATE_BUFFERING,
            repeat = engine.repeatMode, speed = engine.playbackParameters.speed,
            offline = engine.currentMediaItem?.localConfiguration?.uri?.scheme in listOf("asset","file"),
            error = if (engine.playbackState == Player.STATE_READY) "" else old.error,
        )
    }

    fun save() {
        val engine = player ?: return
        val entry = state.value.item ?: return
        if (entry.key != engine.currentMediaItem?.mediaId) return
        val pos = if (engine.playbackState == Player.STATE_ENDED) 0L else engine.currentPosition.coerceAtLeast(0)
        app.library.record(Listening(entry.work,entry.index,pos))
        nextSave = SystemClock.elapsedRealtime()+8000L
    }

    private fun media(entry: QueueItem): MediaItem {
        val file = app.downloads.playable(entry.work,entry.index)
        val uri = if (file != null) Uri.fromFile(file) else entry.track.url.toUri()
        val displayTitle = if (entry.work.rating.restricted) "眠屿 · 私密播放" else entry.title
        return MediaItem.Builder().setUri(uri).setMediaId(entry.key)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(displayTitle)
                .setArtist(if (entry.work.rating.restricted) "眠屿" else entry.work.author)
                .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC).build())
            .build()
    }

    fun play(work: Work, index: Int = 0, positionMs: Long = 0L) {
        if (!app.library.permitted(work) || !work.allowed(app.sessionUnlocked) || index !in work.tracks.indices) return
        save()
        val queue = if (work.builtIn) soundscapes.filter { it.allowed(false) }.map { QueueItem(it,0) }
            else work.tracks.indices.filter { work.online || app.downloads.playable(work,it)!=null }
                .map { QueueItem(work,it) }
        if (queue.none { it.index==index }) return
        val cursor = queue.indexOfFirst { it.key == work.key(index) }.coerceAtLeast(0)
        _position.value = positionMs
        _state.value = state.value.copy(queue=queue,cursor=cursor,playing=false,loading=true,error="",
            duration=work.tracks[index].seconds*1000,offline=work.builtIn || app.downloads.playable(work,index) != null)
        connect {
            val engine = player ?: return@connect
            if (!app.library.permitted(work) || !work.allowed(app.sessionUnlocked)) return@connect
            starting = true
            try {
                engine.repeatMode = state.value.repeat
                engine.setPlaybackSpeed(state.value.speed)
                engine.setMediaItems(queue.map(::media),cursor,positionMs)
                engine.prepare()
                engine.play()
            } finally { starting = false }
            sync()
            save()
        }
    }

    fun toggle() {
        val current = state.value
        val engine = player
        if (engine == null || engine.playerError != null) {
            current.item?.let { play(it.work,it.index,position.value) }
        } else if (engine.playWhenReady && engine.playbackState != Player.STATE_ENDED) engine.pause()
        else {
            if (engine.playbackState == Player.STATE_ENDED) engine.seekToDefaultPosition(0)
            if (engine.playbackState == Player.STATE_IDLE) engine.prepare()
            engine.play()
        }
    }

    fun seek(ms: Long) {
        val target = ms.coerceIn(0L,state.value.duration.takeIf { it > 0 } ?: Long.MAX_VALUE)
        player?.seekTo(target)
        _position.value = target
    }

    fun skip(amount: Int) {
        val size = state.value.queue.size
        if (size > 0) jump((state.value.cursor+amount+size)%size)
    }

    fun jump(to: Int) {
        val entry = state.value.queue.getOrNull(to) ?: return
        // Re-resolve the local file on explicit selection in case a download just finished.
        play(entry.work,entry.index,0)
    }

    fun changeSpeed(speed: Float) {
        player?.setPlaybackSpeed(speed)
        _state.value = state.value.copy(speed=speed)
        app.library.update(app.library.settings.value.copy(speed=speed))
    }

    fun cycleRepeat() {
        val mode = when (state.value.repeat) {
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            Player.REPEAT_MODE_ONE -> Player.REPEAT_MODE_OFF
            else -> Player.REPEAT_MODE_ALL
        }
        player?.repeatMode = mode
        _state.value = state.value.copy(repeat=mode)
    }

    fun sleepTimer(minutes: Int) {
        endOfTrack = minutes == -1
        deadline = if (minutes > 0 && player?.isPlaying==true) SystemClock.elapsedRealtime()+minutes*60000L else 0L
        _timeLeft.value = if (endOfTrack) -1L else minutes*60L
    }

    fun close() {
        save()
        pending = null
        sleepTimer(0)
        _state.value = PlayState(speed=app.library.settings.value.speed)
        _position.value = 0
        // When a track is closed (or locked) before onCreate, let the pending service enter
        // foreground and stop itself in onStartCommand. Stopping it early can crash Android.
        val engine=player ?: return
        detach(engine)
        engine.stop()
        engine.clearMediaItems()
        app.stopService(serviceIntent)
    }
}
