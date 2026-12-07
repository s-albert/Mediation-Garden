package at.koan.meditationgarden

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.AudioManager.OnAudioFocusChangeListener
import android.media.MediaPlayer
import android.media.MediaPlayer.OnCompletionListener
import android.media.MediaPlayer.OnPreparedListener
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.PowerManager.WakeLock
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.widget.Toast
import org.json.JSONArray
import java.time.Duration
import java.time.ZonedDateTime
import java.util.ArrayDeque
import java.util.Locale
import java.util.function.LongSupplier
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Owns sessions independently of Activity recreation, navigation, and screen locking.  */
class MeditationService : Service(), SensorEventListener {
    private val handler = Handler(Looper.getMainLooper())
    private val bells = ArrayDeque<Int?>()
    private val routines: MutableList<Routine> = ArrayList<Routine>()
    private var engine: SessionEngine? = null
    private var store: Store? = null
    private var wakeLock: WakeLock? = null
    private var bellPlayer: MediaPlayer? = null
    private var background: MediaPlayer? = null
    private var audioManager: AudioManager? = null
    private var focus: AudioFocusRequest? = null
    private var sensors: SensorManager? = null
    private var stepStart: Long = 0
    private var checkpointAt: Long = 0
    private var lastShake: Long = 0
    private var lastWakeRenew: Long = 0
    private var closing = false
    private var playingBell = false
    private var backgroundReady = false
    private var hasFocus = true
    private var error = ""
    private val pulse: Runnable = object : Runnable {
        override fun run() {
            if (engine == null || closing) return
            engine!!.tick()
            if (engine!!.active()) {
                val now = SystemClock.elapsedRealtime()
                if (engine!!.state() != SessionEngine.State.PAUSED && (now - lastWakeRenew >= 300000 || !wakeLock!!.isHeld())) {
                    wakeLock!!.acquire(600000)
                    lastWakeRenew = now
                }
                if (now - checkpointAt >= 15000 && engine!!.elapsed() > 0) {
                    store!!.checkpoint(routine()!!.name, stepStart, engine!!.elapsed())
                    checkpointAt = now
                }
                updateNotification()
                handler.postDelayed(this, 500)
            } else finishWhenQuiet()
        }
    }

    override fun onCreate() {
        super.onCreate()
        current = this
        store = Store(this)
        store!!.recover()
        val channel =
            NotificationChannel(CHANNEL, "Meditation timer", NotificationManager.IMPORTANCE_LOW)
        channel.setSound(null, null)
        channel.enableVibration(false)
        getSystemService<NotificationManager?>(NotificationManager::class.java).createNotificationChannel(
            channel
        )
        audioManager = getSystemService<AudioManager>(AudioManager::class.java)
        sensors = getSystemService<SensorManager?>(SensorManager::class.java)
        wakeLock = getSystemService<PowerManager?>(PowerManager::class.java).newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "MeditationGarden:session"
        )
        wakeLock!!.setReferenceCounted(false)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        val action = intent.getAction()
        if (START == action && engine == null) {
            startForeground(NOTIFICATION, notification())
            try {
                val array = JSONArray(intent.getStringExtra("profiles"))
                for (i in 0..<array.length()) routines.add(Routine.from(array.getJSONObject(i)))
                require(!routines.isEmpty()) { "No routines selected" }
                val steps: MutableList<SessionEngine.Step> = ArrayList<SessionEngine.Step>()
                for (p in routines) {
                    var duration = if (p.mode == 1) 0 else p.minutes * 60000L
                    if (p.mode == 2) {
                        val now = ZonedDateTime.now()
                        var until =
                            now.withHour(p.untilHour).withMinute(p.untilMinute).withSecond(0)
                                .withNano(0)
                        if (!until.isAfter(now.plusSeconds(p.delaySeconds.toLong()))) until =
                            until.plusDays(1)
                        duration = Duration.between(now, until).toMillis() - p.delaySeconds * 1000L
                    }
                    require(!(routines.size > 1 && p.mode != 0)) { "Sequences require duration routines" }
                    steps.add(
                        SessionEngine.Step(
                            duration,
                            p.delaySeconds * 1000L,
                            if (p.intervalCount > 0) p.intervalMinutes * 60000L else 0
                        )
                    )
                }
                wakeLock!!.acquire(600000)
                lastWakeRenew = SystemClock.elapsedRealtime()
                requestFocus()
                val sensor = sensors!!.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
                if (sensor != null) sensors!!.registerListener(
                    this,
                    sensor,
                    SensorManager.SENSOR_DELAY_NORMAL
                )
                engine = SessionEngine(
                    steps,
                    LongSupplier { SystemClock.elapsedRealtime() },
                    object : SessionEngine.Listener {
                        override fun onStart(index: Int) {
                            stepStart = System.currentTimeMillis()
                            checkpointAt = 0
                            val p = routines.get(index)
                            signal(p, p.startSound, p.startCount)
                            startBackground(p)
                        }

                        override fun onInterval(index: Int) {
                            val p = routines.get(index)
                            signal(p, p.intervalSound, p.intervalCount)
                        }

                        override fun onEnd(index: Int, elapsed: Long, completed: Boolean) {
                            val p = routines.get(index)
                            store!!.finishSession(p.name, stepStart, elapsed, completed)
                            signal(p, p.endSound, p.endCount)
                            releaseBackground()
                        }
                    })
                engine!!.start()
                handler.post(pulse)
            } catch (e: Exception) {
                error = "Cannot start: " + e.message
                Toast.makeText(this, error, Toast.LENGTH_LONG).show()
                stopSelf()
            }
        } else if (PAUSE == action && engine != null && engine!!.active()) {
            if (engine!!.state() == SessionEngine.State.PAUSED) {
                requestFocus()
                engine!!.resume()
                wakeLock!!.acquire(600000)
                lastWakeRenew = SystemClock.elapsedRealtime()
                if (background != null && backgroundReady && hasFocus) background!!.start()
            } else {
                engine!!.pause()
                if (wakeLock!!.isHeld()) wakeLock!!.release()
                if (background != null && backgroundReady && background!!.isPlaying()) background!!.pause()
            }
            updateNotification()
        } else if (STOP == action) {
            if (engine != null) engine!!.stop()
            finishWhenQuiet()
        } else if (BELL == action && engine != null && engine!!.active()) {
            signal(routine()!!, intent.getIntExtra("sound", 0), 1)
        } else if (engine == null) stopSelf()
        return START_NOT_STICKY
    }

    private fun requestFocus() {
        if (focus != null) audioManager!!.abandonAudioFocusRequest(focus!!)
        focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attributes()!!)
            .setOnAudioFocusChangeListener(OnAudioFocusChangeListener { change: Int ->
                hasFocus = change == AudioManager.AUDIOFOCUS_GAIN
                if (!hasFocus && engine != null && engine!!.active()) {
                    engine!!.pause()
                    if (wakeLock!!.isHeld()) wakeLock!!.release()
                    if (background != null && backgroundReady && background!!.isPlaying()) background!!.pause()
                    bells.clear()
                    if (bellPlayer != null) {
                        bellPlayer!!.release()
                        bellPlayer = null
                    }
                    playingBell = false
                    if (closing) stopSelf()
                }
            }).build()
        hasFocus =
            audioManager!!.requestAudioFocus(focus!!) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun attributes(): AudioAttributes? {
        return AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
    }

    fun routine(): Routine? {
        return routines.get(if (engine == null) 0 else engine!!.index())
    }

    fun state(): SessionEngine.State? {
        return if (engine == null) SessionEngine.State.IDLE else engine!!.state()
    }

    fun active(): Boolean {
        return engine != null && engine!!.active()
    }

    fun isFinishing(): Boolean {
        return closing
    }

    fun elapsed(): Long {
        return if (engine == null) 0 else engine!!.elapsed()
    }

    fun delayRemaining(): Long {
        return if (engine == null) 0 else engine!!.delayRemaining()
    }

    fun displayedTime(): Long {
        if (engine == null) return 0
        if (engine!!.delayRemaining() > 0) return engine!!.delayRemaining()
        return if (routine()!!.mode == 1) engine!!.elapsed() else engine!!.remaining()
    }

    fun status(): String {
        if (!error.isEmpty()) return error
        if (engine == null) return "Preparing..."
        if (closing) return "Finishing..."
        if (state() == SessionEngine.State.PAUSED) return "Paused"
        if (engine!!.delayRemaining() > 0) return "Settling in"
        return "Step " + (engine!!.index() + 1) + " of " + routines.size + " · " + routine()!!.name
    }

    private fun signal(p: Routine, sound: Int, count: Int) {
        if (count <= 0) return
        if (p.vibration) {
            val vibrator = getSystemService<Vibrator?>(Vibrator::class.java)
            if (vibrator != null && vibrator.hasVibrator()) vibrator.vibrate(
                VibrationEffect.createOneShot(
                    500,
                    VibrationEffect.DEFAULT_AMPLITUDE
                )
            )
        }
        if (p.sound && hasFocus) {
            // A bounded queue prevents shake gestures from accumulating minutes of sound.
            var i = 0
            while (i < count && bells.size < 20) {
                bells.add(max(0, min(4, sound)))
                i++
            }
            if (!playingBell) playNext()
        }
    }

    private fun playNext() {
        if (bellPlayer != null) {
            bellPlayer!!.release()
            bellPlayer = null
        }
        if (bells.isEmpty()) {
            playingBell = false
            if (closing) stopSelf()
            return
        }
        playingBell = true
        val sound = bells.removeFirst()!!
        try {
            bellPlayer = MediaPlayer()
            bellPlayer!!.setAudioAttributes(attributes())
            getAssets().openFd(Routine.FILES[sound]).use { asset ->
                bellPlayer!!.setDataSource(
                    asset.getFileDescriptor(),
                    asset.getStartOffset(),
                    asset.getLength()
                )
            }
            val v = if (routines.isEmpty()) 0.8f else routine()!!.volume / 100f
            bellPlayer!!.setVolume(v, v)
            bellPlayer!!.setOnCompletionListener(OnCompletionListener { player: MediaPlayer? ->
                handler.postDelayed(
                    Runnable { this.playNext() }, 500
                )
            })
            bellPlayer!!.setOnErrorListener(MediaPlayer.OnErrorListener { player: MediaPlayer?, what: Int, extra: Int ->
                handler.post(Runnable { this.playNext() })
                true
            })
            bellPlayer!!.prepare()
            bellPlayer!!.start()
        } catch (e: Exception) {
            error = "Sound unavailable: " + e.message
            handler.post(Runnable { this.playNext() })
        }
    }

    private fun startBackground(p: Routine) {
        releaseBackground()
        if (p.audio.isEmpty() || !hasFocus) return
        try {
            background = MediaPlayer()
            background!!.setAudioAttributes(attributes())
            background!!.setDataSource(this, Uri.parse(p.audio))
            background!!.setLooping(p.loop)
            background!!.setVolume(p.volume / 100f, p.volume / 100f)
            background!!.setOnPreparedListener(OnPreparedListener { player: MediaPlayer? ->
                backgroundReady = true
                if (engine != null && engine!!.state() == SessionEngine.State.RUNNING && hasFocus) player!!.start()
            })
            background!!.setOnErrorListener(MediaPlayer.OnErrorListener { player: MediaPlayer?, what: Int, extra: Int ->
                error = "Background audio unavailable. Select the file again in the routine."
                releaseBackground()
                true
            })
            background!!.prepareAsync()
        } catch (e: Exception) {
            error = "Background audio unavailable. Select the file again in the routine."
            releaseBackground()
        }
    }

    private fun releaseBackground() {
        backgroundReady = false
        if (background != null) {
            background!!.release()
            background = null
        }
    }

    private fun finishWhenQuiet() {
        if (closing) return
        closing = true
        handler.removeCallbacks(pulse)
        releaseBackground()
        store!!.clearCheckpoint()
        updateNotification()
        if (!playingBell && bells.isEmpty()) stopSelf()
    }

    private fun updateNotification() {
        if (Build.VERSION.SDK_INT < 33 || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) getSystemService<NotificationManager?>(
            NotificationManager::class.java
        ).notify(
            NOTIFICATION, notification()
        )
    }

    private fun notification(): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val b = Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_meditation)
            .setContentTitle("Meditation Garden").setContentText(
                if (engine == null) "Starting meditation" else status() + " · " + format(
                    displayedTime()
                )
            )
            .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_PROGRESS)
        if (!closing) {
            b.addAction(
                Notification.Action.Builder(
                    null, if (state() == SessionEngine.State.PAUSED) "Resume" else "Pause", action(
                        PAUSE, 1
                    )
                ).build()
            )
            b.addAction(Notification.Action.Builder(null, "Stop", action(STOP, 2)).build())
        }
        return b.build()
    }

    private fun action(action: String?, request: Int): PendingIntent? {
        return PendingIntent.getService(
            this,
            request,
            Intent(this, MeditationService::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (engine == null || state() != SessionEngine.State.RUNNING || !routine()!!.shake) return
        val magnitude =
            sqrt((event.values[0] * event.values[0] + event.values[1] * event.values[1] + event.values[2] * event.values[2]).toDouble())
        val now = SystemClock.elapsedRealtime()
        if (magnitude > 24 && now - lastShake > 1500) {
            lastShake = now
            signal(routine()!!, 3, 1)
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    override fun onBind(intent: Intent?): IBinder? {
        return null
    }

    override fun onDestroy() {
        if (engine != null && engine!!.active()) engine!!.stop()
        handler.removeCallbacksAndMessages(null)
        if (bellPlayer != null) bellPlayer!!.release()
        releaseBackground()
        if (focus != null) audioManager!!.abandonAudioFocusRequest(focus!!)
        if (sensors != null) sensors!!.unregisterListener(this)
        if (wakeLock != null && wakeLock!!.isHeld()) wakeLock!!.release()
        current = null
        super.onDestroy()
    }

    companion object {
        const val START: String = "start"
        const val PAUSE: String = "pause"
        const val STOP: String = "stop"
        const val BELL: String = "bell"
        @JvmField
        var current: MeditationService? = null
        private const val CHANNEL = "meditation"
        private const val NOTIFICATION = 1
        fun format(millis: Long): String {
            val seconds = max(0, millis) / 1000
            val totalMinutes = seconds / 60
            return String.format(
                Locale.getDefault(),
                "%02d:%02d",
                totalMinutes / 60,
                totalMinutes % 60
            )
        }
    }
}
