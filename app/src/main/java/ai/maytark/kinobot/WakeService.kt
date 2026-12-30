package ai.maytark.kinobot

import android.Manifest
import android.media.AudioManager
import android.media.ToneGenerator
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.speech.tts.TextToSpeech
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Listens for the wake word in the background, silently. Nothing else runs until the
 * name is heard: the recognizer, the parser and the network all start afterwards.
 *
 * A safe command runs right here. A sensitive one is handed to the app as a notification,
 * because only an activity can show the «موافق / إلغاء» dialog.
 */
class WakeService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var engine: WakeEngine? = null
    private var speaker: Speaker? = null
    private var voice: VoiceInput? = null
    private var busy = false
    private var paused = false
    private var commandJob: Job? = null
    private var followUpUntil = 0L
    private var lastHeard = ""
    private var silentSince = 0L

    private val screenReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> if (Settings.get(this@WakeService).pauseOnScreenOff) pause(getString(R.string.ws_screen_off))
                Intent.ACTION_SCREEN_ON -> resumeIfAllowed()
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        registerReceiver(screenReceiver, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        })
        speaker = Speaker(this)
        speaker?.setLanguage(Settings.get(this).speechLang)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        startInForeground()
        running = true
        if (intent?.action == ACTION_START_CONTINUOUS) {
            beginContinuous()
        } else {
            startEngine()
        }
        return START_STICKY
    }

    /**
     * Continuous conversation: the mic stays open and each command buys another three
     * minutes. When those run out it falls back to waiting for the name, exactly like a
     * normal turn.
     */
    private fun beginContinuous() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notifyProblem(getString(R.string.ws_no_mic))
            return
        }
        if (busy) return
        busy = true
        paused = false
        engine?.stop()
        engine = null
        followUpUntil = System.currentTimeMillis() + FOLLOW_UP_MS
        updateNotification(getString(R.string.wake_state_continuous))
        listenForCommand(1f)
    }

    private fun startInForeground() {
        val open = PendingIntent.getActivity(
            this,
            1,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(
            this,
            2,
            Intent(this, WakeService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif: Notification = NotificationCompat.Builder(this, CHANNEL)
            .setContentTitle(getString(R.string.wake_notification_title))
            .setContentText(getString(R.string.wake_notification_text))
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(0, getString(R.string.ws_stop_action), stop)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }

    private fun createChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(CHANNEL, getString(R.string.wake_channel_name), NotificationManager.IMPORTANCE_LOW)
            ch.setShowBadge(false)
            nm.createNotificationChannel(ch)
            val gate = NotificationChannel(CHANNEL_GATE, getString(R.string.ws_permission_channel), NotificationManager.IMPORTANCE_HIGH)
            nm.createNotificationChannel(gate)
        }
    }

    private fun startEngine() {
        if (busy || paused) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notifyProblem(getString(R.string.ws_no_mic))
            return
        }
        val s = Settings.get(this)
        val porcupine = PorcupineEngine()
        val vosk = VoskEngine()
        val device = DeviceWakeEngine()
        val pick = WakeChoice.pick(
            s.wakeEngine,
            porcupine.isAvailable(this),
            vosk.isAvailable(this),
            device.isAvailable(this)
        )
        val chosen: WakeEngine? = when (pick) {
            WakeChoice.PORCUPINE -> porcupine
            WakeChoice.VOSK -> vosk
            WakeChoice.DEVICE -> device
            else -> null
        }
        if (chosen == null) {
            notifyProblem(getString(R.string.ws_no_engine))
            return
        }
        engine = chosen
        chosen.start(this, s, ::onWake, ::onEngineError)
    }

    private fun onEngineError(message: String) {
        notifyProblem(message)
    }

    private fun onWake(confidence: Float) {
        if (busy) return
        busy = true
        engine?.stop()
        engine = null
        followUpUntil = 0L

        // One short, quiet tone so he knows it heard the name; nothing else until he speaks.
        if (Settings.get(this).wakeChime) chime()
        updateNotification(getString(R.string.wake_state_command))
        listenForCommand(confidence)
    }

    /** A very short tone. Failure to play it is not worth a message. */
    private fun chime() {
        try {
            val tone = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 35)
            tone.startTone(ToneGenerator.TONE_PROP_ACK, 120)
            scope.launch {
                delay(400)
                try {
                    tone.release()
                } catch (_: Throwable) {
                }
            }
        } catch (_: Throwable) {
        }
    }

    /**
     * After a turn, keep listening for a follow-up for three minutes of silence. When that
     * runs out, the mic goes back to waiting for the name only.
     */
    private fun afterTurn() {
        v_cancel()
        if (followUpUntil > System.currentTimeMillis()) {
            listenForCommand(1f)
        } else {
            sleep()
        }
    }

    private fun listenForCommand(confidence: Float) {
        val s = Settings.get(this)
        val v = VoiceInput(
            applicationContext,
            onReady = {},
            onPartial = { partial ->
                lastHeard = partial
                silentSince = System.currentTimeMillis()
            },
            onFinal = { text ->
                v_cancel()
                handleCommand(text)
            },
            onError = { _, _ ->
                v_cancel()
                sleep()
            },
            onEnd = {}
        )
        voice = v
        v.start(s.speechLang, preferOnDevice = true)

        commandJob?.cancel()
        commandJob = scope.launch {
            // One long session. The timer only fires after real silence: every partial result
            // and every ready callback pushes it back, so a sentence in progress is never cut.
            var waited = 0L
            while (busy && waited < SILENCE_LIMIT_MS) {
                delay(500)
                waited += 500
                if (voice?.isListening() != true) break
            }
            if (busy && voice?.isListening() == true) {
                afterTurn()
            }
        }
    }

    private fun v_cancel() {
        try {
            voice?.cancel()
        } catch (_: Throwable) {
        }
        voice = null
        commandJob?.cancel()
        commandJob = null
    }

    private fun handleCommand(text: String) {
        val cleaned = text.trim()
        if (cleaned.isBlank()) {
            sleep()
            return
        }
        followUpUntil = System.currentTimeMillis() + FOLLOW_UP_MS
        val parsed = LocalIntents.parse(cleaned, AliasRuleStore(this).all())
        if (parsed is LocalResult.Say) {
            history(cleaned, parsed.text, emptyList())
            speaker?.speak(parsed.text) { afterSpeech() }
            return
        }
        if (parsed is LocalResult.Unknown) {
            PendingStore(this).add(cleaned)
            postOpenApp(cleaned)
            speaker?.speak(getString(R.string.ws_need_net)) { afterSpeech() }
            return
        }
        val act = parsed as LocalResult.Act
        val spec = ToolSpecs.byName(act.tool)
        if (spec != null && spec.sensitive) {
            // Only an activity can show the confirmation dialog.
            postGate(cleaned)
            speaker?.speak(getString(R.string.ws_open_app_permission)) { afterSpeech() }
            return
        }
        val runner = ToolRunner(this, serviceHost)
        scope.launch {
            val result = runner.execute(act.tool, act.args)
            history(cleaned, result.spoken, listOf("${act.tool} ${act.args}"))
            speaker?.speak(result.spoken) { afterSpeech() }
        }
    }

    /**
     * After the reply: keep the mic shut for the cooldown, then re-arm. Without this the
     * listener hears the assistant's own voice and starts a second turn on it.
     */
    private fun afterSpeech() {
        val cooldown = Settings.get(this).micCooldownMs.toLong()
        scope.launch {
            delay(cooldown)
            afterTurn()
        }
    }

    private val serviceHost = object : ToolRunner.Host {
        override suspend fun askPermission(request: GateRequest): Boolean = false
        override suspend fun ensurePermission(permission: String): Boolean {
            return ContextCompat.checkSelfPermission(this@WakeService, permission) ==
                PackageManager.PERMISSION_GRANTED
        }
        override suspend fun takePhoto(): String = ""
        override fun progress(text: String) {}
        override suspend fun openLiveScreen(): String =
            getString(R.string.ws_live_needs_consent)
        override fun openAgentScreen() {}
        override suspend fun chooseApp(candidates: List<String>): Int = -1
    }

    private fun history(user: String, reply: String, steps: List<String>) {
        HistoryStore(this).add(HistoryStore.Entry(System.currentTimeMillis(), user, reply, steps))
    }

    private fun sleep() {
        v_cancel()
        busy = false
        followUpUntil = 0L
        if (running && !paused) {
            updateNotification(getString(R.string.wake_state_waiting))
            scope.launch {
                delay(600)
                startEngine()
            }
        }
    }

    private fun pause(reason: String) {
        paused = true
        engine?.stop()
        engine = null
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(
            NOTIF_ID,
            NotificationCompat.Builder(this, CHANNEL)
                .setContentTitle(getString(R.string.ws_stopped))
                .setContentText(reason)
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setOngoing(true)
                .build()
        )
    }

    private fun resumeIfAllowed() {
        if (!running) return
        val s = Settings.get(this)
        val batt = Device.batteryPercent(this)
        if (batt in 0..s.batteryFloor && !Device.isCharging(this)) {
            pause(getString(R.string.ws_battery, batt))
            return
        }
        paused = false
        startEngine()
    }

    /** The persistent notification must say which state the mic is really in. */
    private fun updateNotification(text: String) {
        if (!running) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val open = PendingIntent.getActivity(
            this,
            1,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(
            this,
            2,
            Intent(this, WakeService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        nm.notify(
            NOTIF_ID,
            NotificationCompat.Builder(this, CHANNEL)
                .setContentTitle(getString(R.string.wake_notification_title))
                .setContentText(text)
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setOngoing(true)
                .setContentIntent(open)
                .addAction(0, getString(R.string.ws_stop_action), stop)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .build()
        )
    }

    private fun notifyProblem(message: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val open = PendingIntent.getActivity(
            this,
            3,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        nm.notify(
            NOTIF_ID + 1,
            NotificationCompat.Builder(this, CHANNEL)
                .setContentTitle(getString(R.string.ws_needs_setup))
                .setContentText(message)
                .setSmallIcon(android.R.drawable.ic_dialog_alert)
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()
        )
    }

    private fun postGate(command: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val open = PendingIntent.getActivity(
            this,
            4,
            Intent(this, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_COMMAND, command)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        nm.notify(
            NOTIF_ID + 2,
            NotificationCompat.Builder(this, CHANNEL_GATE)
                .setContentTitle(getString(R.string.ws_needs_permission))
                .setContentText(command)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentIntent(open)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .build()
        )
    }

    private fun postOpenApp(command: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val open = PendingIntent.getActivity(
            this,
            5,
            Intent(this, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_COMMAND, command)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        nm.notify(
            NOTIF_ID + 3,
            NotificationCompat.Builder(this, CHANNEL_GATE)
                .setContentTitle(getString(R.string.ws_saved_pending))
                .setContentText(command)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()
        )
    }

    override fun onDestroy() {
        running = false
        try {
            unregisterReceiver(screenReceiver)
        } catch (_: Throwable) {
        }
        v_cancel()
        engine?.stop()
        engine = null
        speaker?.shutdown()
        speaker = null
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "ai.maytark.kinobot.WAKE_START"
        const val ACTION_START_CONTINUOUS = "ai.maytark.kinobot.WAKE_CONTINUOUS"
        const val ACTION_STOP = "ai.maytark.kinobot.WAKE_STOP"
        const val CHANNEL = "kino_wake"
        const val CHANNEL_GATE = "kino_gate"
        const val NOTIF_ID = 4100
        const val FOLLOW_UP_MS = 3 * 60 * 1000L
        /** How long a continuous session waits with nothing heard before it hands back. */
        const val SILENCE_LIMIT_MS = 9000L

        @Volatile
        var running = false

        fun start(context: Context): Boolean {
            return try {
                val i = Intent(context, WakeService::class.java).setAction(ACTION_START)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(i)
                } else {
                    context.startService(i)
                }
                true
            } catch (t: Throwable) {
                false
            }
        }

        /** Long press on the mic: listen continuously from wherever he is on the phone. */
        fun startContinuous(context: Context): Boolean {
            return try {
                val i = Intent(context, WakeService::class.java).setAction(ACTION_START_CONTINUOUS)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(i)
                } else {
                    context.startService(i)
                }
                true
            } catch (t: Throwable) {
                false
            }
        }

        fun stop(context: Context) {
            try {
                context.startService(Intent(context, WakeService::class.java).setAction(ACTION_STOP))
            } catch (_: Throwable) {
            }
            try {
                context.stopService(Intent(context, WakeService::class.java))
            } catch (_: Throwable) {
            }
        }
    }
}

class BootReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val s = Settings.get(context)
        if (s.inCallHelper) InCallHelperService.start(context)
        if (!s.wakeEnabled) return
        // Android 15 blocks starting a microphone foreground service from BOOT_COMPLETED.
        // If it is refused, say so instead of pretending the mic is on.
        val ok = WakeService.start(context)
        if (!ok) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(
                WakeService.NOTIF_ID + 9,
                NotificationCompat.Builder(context, WakeService.CHANNEL)
                    .setContentTitle(context.getString(R.string.ws_not_listening))
                    .setContentText(context.getString(R.string.ws_boot_hint))
                    .setSmallIcon(android.R.drawable.ic_dialog_alert)
                    .build()
            )
        }
    }
}
