package ai.maytark.kinobot

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.telephony.PhoneStateListener
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

/**
 * Watches the phone's call state while the user has the in-call helper switched on, and puts a
 * small floating «كينو» button on the screen during a call. The button opens
 * [InCallPanelActivity]: a transcript of what the speaker is saying, and a line Kino says out
 * loud so the other side hears it.
 *
 * What this does not do: touch the call audio. Android gives no app the call stream without root,
 * so the panel listens through the microphone and the speaker, and the UI says exactly that.
 */
class InCallHelperService : Service() {

    private var overlay: View? = null
    private var windowManager: WindowManager? = null
    private var telephonyCallback: Any? = null
    private var legacyListener: PhoneStateListener? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        startForeground(NOTIF_ID, notification())
        windowManager = getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        listenForCalls()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        stopListening()
        hideOverlay()
        super.onDestroy()
    }

    // ------------------------------------------------------------- call state

    private fun listenForCalls() {
        val tm = getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val cb = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
                    override fun onCallStateChanged(state: Int) = onCallState(state)
                }
                telephonyCallback = cb
                tm.registerTelephonyCallback(mainExecutor, cb)
            } else {
                @Suppress("DEPRECATION")
                val l = object : PhoneStateListener() {
                    @Deprecated("Deprecated in Java")
                    override fun onCallStateChanged(state: Int, phoneNumber: String?) = onCallState(state)
                }
                legacyListener = l
                @Suppress("DEPRECATION")
                tm.listen(l, PhoneStateListener.LISTEN_CALL_STATE)
            }
        } catch (_: Throwable) {
            // No telephony (tablet, or the permission was revoked): the service stays quiet.
        }
    }

    private fun stopListening() {
        val tm = getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (telephonyCallback as? TelephonyCallback)?.let { tm?.unregisterTelephonyCallback(it) }
            } else {
                @Suppress("DEPRECATION")
                legacyListener?.let { tm?.listen(it, PhoneStateListener.LISTEN_NONE) }
            }
        } catch (_: Throwable) {
        }
        telephonyCallback = null
        legacyListener = null
    }

    private fun onCallState(state: Int) {
        if (!ai.maytark.kinobot.Settings.get(this).inCallHelper) {
            hideOverlay()
            return
        }
        when (state) {
            TelephonyManager.CALL_STATE_OFFHOOK -> showOverlay()
            TelephonyManager.CALL_STATE_IDLE -> hideOverlay()
            else -> Unit
        }
    }

    // ------------------------------------------------------------- overlay

    private fun showOverlay() {
        if (overlay != null) return
        if (!Settings.canDrawOverlays(this)) return
        val wm = windowManager ?: return
        val button = TextView(this).apply {
            text = "كينو"
            setTextColor(ContextCompat.getColor(context, R.color.on_accent))
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(ContextCompat.getColor(context, R.color.accent))
                setStroke(dp(2), Color.WHITE)
            }
            setOnClickListener {
                try {
                    startActivity(
                        Intent(this@InCallHelperService, InCallPanelActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    )
                } catch (_: Throwable) {
                }
            }
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            android.graphics.PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(12)
            y = dp(160)
        }
        try {
            wm.addView(button, params)
            overlay = button
        } catch (_: Throwable) {
            overlay = null
        }
    }

    private fun hideOverlay() {
        val v = overlay ?: return
        try {
            windowManager?.removeView(v)
        } catch (_: Throwable) {
        }
        overlay = null
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    // ------------------------------------------------------------- notification

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val ch = NotificationChannel(
            CHANNEL,
            "مساعدة المكالمات",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "بيظهر زرار كينو وقت المكالمة، وبيختفي بعدها"
        }
        nm.createNotificationChannel(ch)
    }

    private fun notification(): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, SettingsActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("كينو مستني مكالمة")
            .setContentText("الزرار العايم هيظهر أول ما تبدأ مكالمة")
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(open)
            .build()
    }

    companion object {
        const val CHANNEL = "kino_incall"
        const val NOTIF_ID = 7402

        fun canDrawOverlay(context: Context): Boolean = Settings.canDrawOverlays(context)

        fun start(context: Context): Boolean {
            val i = Intent(context, InCallHelperService::class.java)
            return try {
                ContextCompat.startForegroundService(context, i)
                true
            } catch (_: Throwable) {
                false
            }
        }

        fun stop(context: Context) {
            try {
                context.stopService(Intent(context, InCallHelperService::class.java))
            } catch (_: Throwable) {
            }
        }
    }
}
