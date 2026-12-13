package cn.mianyu.asmr.player

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import cn.mianyu.asmr.MainActivity
import cn.mianyu.asmr.MianYuApp
import cn.mianyu.asmr.R

/**
 * Android 8+ supports native media sessions. Framework controls never need a calling package
 * name, including on Android 9 where a system media-key event may have an empty one.
 */
@OptIn(UnstableApi::class)
class PlaybackService : Service() {
    private val app get() = application as MianYuApp
    private val hub get() = app.playback
    private lateinit var session: MediaSession
    private lateinit var player: ExoPlayer
    private lateinit var open: PendingIntent
    private var foreground = false
    private var lastNotice: Triple<String, String, Boolean>? = null
    private var lastMetadata: Triple<String, String, Long>? = null

    private val commands = object : MediaSession.Callback() {
        override fun onPlay() { resume() }
        override fun onPause() { player.pause() }
        override fun onStop() = hub.close()
        override fun onSeekTo(pos: Long) = hub.seek(pos)
        override fun onSkipToNext() = hub.skip(1)
        override fun onSkipToPrevious() = hub.skip(-1)
        override fun onFastForward() = hub.seek(player.currentPosition+15000L)
        override fun onRewind() = hub.seek(player.currentPosition-15000L)
    }

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL,"音频播放",NotificationManager.IMPORTANCE_LOW))
        open = PendingIntent.getActivity(this,1,
            Intent(this,MainActivity::class.java).putExtra("open_player",true),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        session = MediaSession(this,"MianYu").apply {
            setSessionActivity(open)
            setCallback(commands)
        }
        // Post immediately, before codec and storage initialization on slow devices.
        publish("眠屿","正在准备音频",true)
        val streaming = OkHttpDataSource.Factory(app.playbackCalls)
        val sources = DefaultMediaSourceFactory(DefaultDataSource.Factory(this,streaming))
        player = ExoPlayer.Builder(this).setMediaSourceFactory(sources)
            .setAudioAttributes(AudioAttributes.DEFAULT, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO,true).build()
        hub.attach(player)
        player.addListener(object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) { updateSession() }
        })
        session.isActive = true
    }

    private fun resume() {
        if (!player.playWhenReady || player.playbackState in listOf(Player.STATE_ENDED,Player.STATE_IDLE)) hub.toggle()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            PLAY -> resume()
            PAUSE -> player.pause()
            NEXT -> hub.skip(1)
            PREVIOUS -> hub.skip(-1)
            STOP -> hub.close()
            else -> hub.startPending()
        }
        if (hub.state.value.item==null) stopSelfResult(startId)
        else updateSession()
        return START_NOT_STICKY
    }

    private fun updateSession() {
        val item = player.currentMediaItem ?: return
        val meta = item.mediaMetadata
        val title = meta.title?.toString() ?: "眠屿"
        val artist = meta.artist?.toString() ?: "ASMR"
        val duration = player.duration.coerceAtLeast(0)
        val metadataKey = Triple(title,artist,duration)
        if (lastMetadata!=metadataKey) {
            lastMetadata=metadataKey
            session.setMetadata(MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE,title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST,artist)
                .putLong(MediaMetadata.METADATA_KEY_DURATION,duration).build())
        }
        val state = when {
            player.playerError!=null -> PlaybackState.STATE_ERROR
            player.playbackState==Player.STATE_ENDED -> PlaybackState.STATE_STOPPED
            !player.playWhenReady -> PlaybackState.STATE_PAUSED
            player.isPlaying -> PlaybackState.STATE_PLAYING
            else -> PlaybackState.STATE_BUFFERING
        }
        val playing = state==PlaybackState.STATE_PLAYING || state==PlaybackState.STATE_BUFFERING
        session.setPlaybackState(PlaybackState.Builder()
            .setState(state,player.currentPosition.coerceAtLeast(0),
                if (player.isPlaying) player.playbackParameters.speed else 0f, SystemClock.elapsedRealtime())
            .setBufferedPosition(player.bufferedPosition.coerceAtLeast(0))
            .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
                PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_SKIP_TO_NEXT or
                PlaybackState.ACTION_FAST_FORWARD or PlaybackState.ACTION_REWIND or
                PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_STOP).build())
        publish(title,artist,playing)
    }

    private fun command(action: String): PendingIntent {
        val intent = Intent(this,PlaybackService::class.java).setAction(action)
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        return if (action==PLAY) PendingIntent.getForegroundService(this,action.hashCode(),intent,flags)
            else PendingIntent.getService(this,action.hashCode(),intent,flags)
    }

    private fun publish(title: String, artist: String, playing: Boolean) {
        val key=Triple(title,artist,playing)
        if (lastNotice==key) return
        lastNotice=key
        val toggle=if (playing) PAUSE else PLAY
        fun action(icon: Int, label: String, name: String) = Notification.Action.Builder(
            android.graphics.drawable.Icon.createWithResource(this,icon),label,command(name)).build()
        val notice=Notification.Builder(this,CHANNEL)
            .setSmallIcon(R.drawable.ic_headphones)
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .setContentTitle(title).setContentText(artist).setContentIntent(open)
            .setShowWhen(false).setOngoing(playing).setOnlyAlertOnce(true)
            .setDeleteIntent(command(STOP))
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(action(R.drawable.ic_skip_back,"上一首",PREVIOUS))
            .addAction(action(if(playing) R.drawable.ic_pause else R.drawable.ic_play,
                if(playing) "暂停" else "播放",toggle))
            .addAction(action(R.drawable.ic_skip_forward,"下一首",NEXT))
            .addAction(action(R.drawable.ic_x,"关闭",STOP))
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0,1,2))
            .build()
        if (playing) {
            if (Build.VERSION.SDK_INT>=29) startForeground(ID,notice,ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            else startForeground(ID,notice)
            foreground=true
        } else {
            if (foreground) stopForeground(STOP_FOREGROUND_DETACH)
            foreground=false
            // Android exempts active media-session notifications from POST_NOTIFICATIONS.
            try { getSystemService(NotificationManager::class.java).notify(ID,notice) } catch (_: SecurityException) {}
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!player.playWhenReady || player.playbackState==Player.STATE_ENDED) stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    override fun onBind(intent: Intent?) = null

    override fun onDestroy() {
        hub.detach(player)
        session.isActive=false
        session.release()
        player.release()
        stopForeground(STOP_FOREGROUND_REMOVE)
        getSystemService(NotificationManager::class.java).cancel(ID)
        super.onDestroy()
    }

    private companion object {
        const val CHANNEL = "playback"
        const val ID = 208
        const val PLAY = "cn.mianyu.play"
        const val PAUSE = "cn.mianyu.pause"
        const val NEXT = "cn.mianyu.next"
        const val PREVIOUS = "cn.mianyu.previous"
        const val STOP = "cn.mianyu.stop"
    }
}
