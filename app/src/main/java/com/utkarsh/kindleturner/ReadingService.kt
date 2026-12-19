package com.utkarsh.kindleturner

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.content.res.Resources
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.VolumeProvider
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.IBinder
import android.os.SystemClock

// The "Reading" session.
//
// While this service runs, the volume keys turn Kindle pages. It is a
// foreground service (so it keeps working with the screen off) that owns a
// MediaSession. Android sends volume key presses to the active media session,
// the same way your phone's volume keys control a Chromecast.
//
// Two ways to catch the keys:
//   Remote volume (clean): the session says "my volume is remote". Android then
//     calls onAdjustVolume() instead of changing the phone's volume.
//   Compatibility: some phones on Android 12-15 (e.g. Pixels) refuse to send
//     keys to a remote session. Then we play silence, let the key change the
//     media volume, notice the change, turn the page and put the volume back.
//
// When the service stops, the session is released and the keys go straight
// back to normal. If the app is killed, Android drops the session by itself.
// Nothing is left running: no accessibility service, no boot receiver.
class ReadingService : Service() {

    companion object {
        const val ACTION_START = "com.utkarsh.kindleturner.START"
        const val ACTION_STOP = "com.utkarsh.kindleturner.STOP"
        const val ACTION_NEXT = "com.utkarsh.kindleturner.NEXT"
        const val ACTION_PREV = "com.utkarsh.kindleturner.PREV"

        private const val CHANNEL_ID = "reading"
        private const val NOTIFICATION_ID = 1

        // Holding a key repeats it; this stops one long press flipping 10 pages
        private const val MIN_GAP_MS = 300L

        // System broadcast sent whenever a volume changes (works for all apps)
        private const val VOLUME_CHANGED = "android.media.VOLUME_CHANGED_ACTION"
        private const val EXTRA_STREAM = "android.media.EXTRA_VOLUME_STREAM_TYPE"
        private const val EXTRA_VALUE = "android.media.EXTRA_VOLUME_STREAM_VALUE"
        private const val EXTRA_PREV_VALUE = "android.media.EXTRA_PREV_VOLUME_STREAM_VALUE"

        const val MODE_REMOTE_TEXT = "Remote volume (phone volume untouched)"
        const val MODE_COMPAT_TEXT = "Compatibility (silent audio)"

        // Does this phone send volume keys to a "remote volume" media session?
        // Android 11 and older, and Android 16+, always do.
        // Android 12-15 only do if the system setting below is true
        // (Google turned it off on Pixels).
        fun phoneAllowsRemoteVolume(): Boolean {
            val sdk = Build.VERSION.SDK_INT
            if (sdk < 31 || sdk >= 36) return true
            val id = Resources.getSystem().getIdentifier(
                "config_volumeAdjustmentForRemoteGroupSessions", "bool", "android"
            )
            if (id == 0) return true
            return try {
                Resources.getSystem().getBoolean(id)
            } catch (e: Resources.NotFoundException) {
                true
            }
        }

        // What Auto mode will pick on this phone
        fun autoPicksCompat(context: Context): Boolean {
            return Prefs.learnedCompat(context) || !phoneAllowsRemoteVolume()
        }
    }

    private lateinit var audioManager: AudioManager
    private lateinit var sender: PageSender
    private var session: MediaSession? = null
    private val silentAudio = SilentAudio()

    private var started = false
    private var watcherRegistered = false
    private var compatMode = false
    private var originalVolume = -1   // media volume before we touched it
    private var baseVolume = -1       // volume we reset to after each press
    private var lastPressTime = 0L
    private var statusText = "Press a volume key"

    // Remote volume: Android calls this instead of changing the phone's volume
    private val volumeProvider = object : VolumeProvider(VOLUME_CONTROL_RELATIVE, 100, 50) {
        override fun onAdjustVolume(direction: Int) {
            if (direction > 0) {
                onVolumeKey(true)
            } else if (direction < 0) {
                onVolumeKey(false)
            }
            // direction 0 means "just show the volume" - ignore it
        }
    }

    // Watches the media volume. Used in Compatibility mode, and in Auto mode to
    // notice that a key changed the volume instead of reaching our session.
    private val volumeWatcher = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.getIntExtra(EXTRA_STREAM, -1) != AudioManager.STREAM_MUSIC) return
            val newValue = intent.getIntExtra(EXTRA_VALUE, -1)
            val oldValue = intent.getIntExtra(EXTRA_PREV_VALUE, -1)
            if (newValue < 0 || oldValue < 0 || newValue == oldValue) return
            val up = newValue > oldValue
            // A key press moves the volume by exactly one step. Bigger jumps come
            // from other things, e.g. plugging in headphones (each device has its own volume).
            val oneStep = Math.abs(newValue - oldValue) == 1

            if (compatMode) {
                if (newValue == baseVolume) return // this is our own reset
                if (!oneStep) {
                    rebase(newValue)
                    return
                }
                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, baseVolume, 0)
                onVolumeKey(up)
            } else {
                if (!oneStep) return
                // Auto mode: the key went to the media volume, so this phone
                // needs Compatibility mode. Remember it and switch now.
                Prefs.setLearnedCompat(this@ReadingService, true)
                enterCompatMode(oldValue)
                onVolumeKey(up)
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        sender = PageSender(this)
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> startReading()
            ACTION_NEXT -> if (started) turnPage(1, "Notification")
            ACTION_PREV -> if (started) turnPage(-1, "Notification")
            else -> stopReading() // ACTION_STOP, or anything unexpected
        }
        if (!started) stopSelf()
        // Never restart by itself after being killed
        return START_NOT_STICKY
    }

    // Swiped away from Recents: stop everything
    override fun onTaskRemoved(rootIntent: Intent?) {
        stopReading()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        cleanUp()
        sender.shutdown()
        super.onDestroy()
    }

    // ---------- start / stop ----------

    private fun startReading() {
        if (started) {
            // Already reading: Android still expects startForeground() after each Start
            goForeground()
            return
        }
        started = true
        statusText = "Press a volume key"
        goForeground() // must happen quickly after startForegroundService()

        createSession()

        val method = Prefs.method(this)
        val useCompat = when (method) {
            Prefs.METHOD_COMPAT -> true
            Prefs.METHOD_REMOTE -> false
            else -> autoPicksCompat(this)
        }
        if (useCompat) {
            enterCompatMode(audioManager.getStreamVolume(AudioManager.STREAM_MUSIC))
        } else {
            session?.setPlaybackToRemote(volumeProvider)
            ReaderStatus.mode = MODE_REMOTE_TEXT
        }
        if (method != Prefs.METHOD_REMOTE) {
            registerWatcher()
        }

        ReaderStatus.isReading = true
        ReaderStatus.lastEvent = "Reading started - press a volume key"
        ReaderStatus.changed()
        updateNotification()
    }

    private fun goForeground() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun stopReading() {
        cleanUp()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    // Puts the volume keys back to normal. Safe to call more than once.
    private fun cleanUp() {
        if (watcherRegistered) {
            unregisterReceiver(volumeWatcher)
            watcherRegistered = false
        }
        leaveCompatMode()
        session?.let {
            it.isActive = false
            it.release()
        }
        session = null

        if (started) {
            started = false
            ReaderStatus.isReading = false
            ReaderStatus.mode = ""
            ReaderStatus.lastEvent = "Reading stopped - volume keys are normal again"
            ReaderStatus.changed()
        }
    }

    // ---------- media session ----------

    private fun createSession() {
        val newSession = MediaSession(this, "KindleTurner")
        newSession.setCallback(object : MediaSession.Callback() {
            // Bonus: remotes or headsets that send media Next/Previous keys
            override fun onSkipToNext() {
                onMediaKey(1)
            }

            override fun onSkipToPrevious() {
                onMediaKey(-1)
            }
        })
        // "Playing" is what makes Android route the volume keys to this session
        val state = PlaybackState.Builder()
            .setActions(PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS)
            .setState(PlaybackState.STATE_PLAYING, 0L, 1f)
            .build()
        newSession.setPlaybackState(state)
        newSession.setSessionActivity(openAppIntent())
        newSession.isActive = true
        session = newSession
    }

    private fun enterCompatMode(currentVolume: Int) {
        if (compatMode) return
        compatMode = true
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        originalVolume = currentVolume
        // Keep one step of room on both sides so up and down are both noticed
        baseVolume = currentVolume.coerceIn(1, max - 1)
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, baseVolume, 0)

        silentAudio.start()
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
        session?.setPlaybackToLocal(attributes)

        ReaderStatus.mode = MODE_COMPAT_TEXT
        ReaderStatus.changed()
    }

    // The media volume jumped (e.g. headphones connected): use the new level as base
    private fun rebase(newVolume: Int) {
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        baseVolume = newVolume.coerceIn(1, max - 1)
        if (baseVolume != newVolume) {
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, baseVolume, 0)
        }
    }

    private fun leaveCompatMode() {
        if (!compatMode) return
        compatMode = false
        silentAudio.stop()
        if (originalVolume >= 0) {
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, originalVolume, 0)
        }
        originalVolume = -1
        baseVolume = -1
    }

    private fun registerWatcher() {
        val filter = IntentFilter(VOLUME_CHANGED)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(volumeWatcher, filter, Context.RECEIVER_EXPORTED)
        } else {
            registerReceiver(volumeWatcher, filter)
        }
        watcherRegistered = true
    }

    // ---------- key handling ----------

    private fun tooSoon(): Boolean {
        val now = SystemClock.uptimeMillis()
        if (now - lastPressTime < MIN_GAP_MS) return true
        lastPressTime = now
        return false
    }

    private fun onVolumeKey(up: Boolean) {
        if (!started || tooSoon()) return
        val keyName = if (up) "Volume Up" else "Volume Down"
        val action = if (up) Prefs.upAction(this) else Prefs.downAction(this)
        when (action) {
            Prefs.ACTION_NEXT -> turnPage(1, keyName)
            Prefs.ACTION_PREV -> turnPage(-1, keyName)
            else -> showStatus("$keyName: set to do nothing")
        }
    }

    private fun onMediaKey(delta: Int) {
        if (!started || tooSoon()) return
        turnPage(delta, "Media key")
    }

    private fun turnPage(delta: Int, source: String) {
        val pageName = if (delta > 0) "Next page" else "Previous page"
        if (Prefs.vibrateOnTurn(this)) Buzz.tick(this)
        sender.turnPage(delta) { ok, message ->
            if (!started) return@turnPage // reading was stopped meanwhile
            showStatus("$source -> $pageName: $message")
            if (!ok && Prefs.vibrateOnError(this)) Buzz.error(this)
        }
    }

    private fun showStatus(text: String) {
        statusText = text
        ReaderStatus.lastEvent = text
        ReaderStatus.changed()
        updateNotification()
    }

    // ---------- notification ----------

    private fun createChannel() {
        val channel = NotificationChannel(CHANNEL_ID, "Reading session", NotificationManager.IMPORTANCE_LOW)
        channel.description = "Shown while the volume keys turn Kindle pages"
        channel.setShowBadge(false)
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(channel)
    }

    private fun openAppIntent(): PendingIntent {
        val intent = Intent(this, MainActivity::class.java)
        return PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE)
    }

    private fun serviceIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(this, ReadingService::class.java).setAction(action)
        return PendingIntent.getService(
            this, requestCode, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private fun button(iconId: Int, title: String, action: String, requestCode: Int): Notification.Action {
        val icon = Icon.createWithResource(this, iconId)
        return Notification.Action.Builder(icon, title, serviceIntent(action, requestCode)).build()
    }

    private fun buildNotification(): Notification {
        val builder = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Reading: volume keys turn pages")
            .setContentText(statusText)
            .setContentIntent(openAppIntent())
            // On Android 14+ this notification can be swiped away: that also stops reading,
            // so the keys are never captured without a visible notification.
            .setDeleteIntent(serviceIntent(ACTION_STOP, 4))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setVisibility(Notification.VISIBILITY_PUBLIC) // Stop button on the lock screen
            .addAction(button(R.drawable.ic_prev, "Prev", ACTION_PREV, 1))
            .addAction(button(R.drawable.ic_next, "Next", ACTION_NEXT, 2))
            .addAction(button(R.drawable.ic_stop, "Stop", ACTION_STOP, 3))
        if (Build.VERSION.SDK_INT >= 31) {
            builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        }
        return builder.build()
    }

    private fun updateNotification() {
        if (!started) return
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(NOTIFICATION_ID, buildNotification())
    }
}
