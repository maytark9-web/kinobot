package ai.maytark.kinobot

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import java.util.UUID

/**
 * Consent bookkeeping.
 *
 * Android 14 gives one MediaProjection consent per capture session: the token handed to
 * [ScreenCaptureService] can be spent once, and a projection that was stopped (by the user,
 * by the system, or by the app going away) cannot be resumed with the old grant. So the
 * token is tracked here and a stale one is reported as stale instead of failing silently.
 */
object ScreenConsent {

    @Volatile private var token: String? = null
    @Volatile private var spent = true
    @Volatile var active: Boolean = false
    @Volatile var lastProblem: String? = null

    /** A fresh consent request is about to be shown. */
    fun newPending(): String {
        val t = UUID.randomUUID().toString()
        token = t
        spent = true
        lastProblem = null
        return t
    }

    /** The system granted the request that carried [t]. */
    fun grant(t: String?) {
        if (t != null && t == token) {
            spent = false
            lastProblem = null
        }
    }

    /** The service takes the grant. False means the grant is stale and must be asked again. */
    fun consume(t: String?): Boolean {
        if (t == null || t != token || spent) return false
        spent = true
        active = true
        return true
    }

    fun release(reason: String?) {
        active = false
        spent = true
        if (reason != null) lastProblem = reason
    }

    fun canStart(): Boolean = token != null && !spent && !active
}

/**
 * The newest frame the capture service produced, at the display's real resolution.
 * Nothing is written to disk; the bitmap lives until it is replaced or cleared.
 */
object ScreenFrames {

    @Volatile private var bitmap: Bitmap? = null
    @Volatile var lastAt: Long = 0L
    @Volatile var lastWidth: Int = 0
    @Volatile var lastHeight: Int = 0
    @Volatile var lastEmpty: Boolean = false

    @Synchronized
    fun put(frame: Bitmap) {
        bitmap = frame
        lastAt = System.currentTimeMillis()
        lastWidth = frame.width
        lastHeight = frame.height
        lastEmpty = isEffectivelyEmpty(frame)
    }

    fun get(): Bitmap? = bitmap

    fun ageMs(): Long = if (lastAt == 0L) Long.MAX_VALUE else System.currentTimeMillis() - lastAt

    fun isFresh(maxAgeMs: Long = 4000): Boolean = get() != null && ageMs() <= maxAgeMs

    @Synchronized
    fun clear() {
        bitmap = null
        lastAt = 0L
        lastEmpty = false
    }

    /**
     * A banking app or a DRM surface comes back black (sometimes as one flat colour).
     * Sampling a grid is enough to tell that apart from a real screen.
     */
    fun isEffectivelyEmpty(frame: Bitmap): Boolean {
        val stepX = maxOf(1, frame.width / 24)
        val stepY = maxOf(1, frame.height / 48)
        var samples = 0
        var lit = 0
        val colours = HashSet<Int>()
        var y = 0
        while (y < frame.height) {
            var x = 0
            while (x < frame.width) {
                val c = try {
                    frame.getPixel(x, y)
                } catch (t: Throwable) {
                    return true
                }
                samples++
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                if (r + g + b > 30) lit++
                if (colours.size < 12) colours.add(c)
                x += stepX
            }
            y += stepY
        }
        if (samples == 0) return true
        val litRatio = lit.toDouble() / samples
        return litRatio < 0.004 || colours.size <= 2
    }
}

/** Shared entry point so an activity can ask for consent and hand the result to the service. */
object ScreenCaptureFlow {

    @Volatile private var pendingToken: String? = null

    fun consentIntent(context: Context): Intent? {
        val mpm = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
            ?: return null
        pendingToken = ScreenConsent.newPending()
        return mpm.createScreenCaptureIntent()
    }

    fun startWith(context: Context, resultCode: Int, data: Intent?): Boolean {
        val token = pendingToken
        if (data == null || token == null) return false
        ScreenConsent.grant(token)
        return ScreenCaptureService.start(context, resultCode, data, token)
    }

    fun startIfGranted(context: Context): Boolean {
        if (ScreenCaptureService.running) return true
        return false
    }
}

/**
 * Holds the MediaProjection and turns it into frames: a VirtualDisplay mirrored into an
 * ImageReader at the display's real resolution, no downscale, newest frame kept in memory.
 */
class ScreenCaptureService : Service() {

    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private val main = Handler(android.os.Looper.getMainLooper())

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            val reason = "الموافقة على تصوير الشاشة اتقفلت"
            ScreenConsent.release(reason)
            notifyProblem(reason)
            stopSelf()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START -> {
                val code = intent.getIntExtra(EXTRA_CODE, 0)
                @Suppress("DEPRECATION")
                val data: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_DATA, Intent::class.java)
                } else {
                    intent.getParcelableExtra(EXTRA_DATA)
                }
                val token = intent.getStringExtra(EXTRA_TOKEN)
                if (data == null) {
                    notifyProblem("مفيش موافقة على تصوير الشاشة")
                    stopSelf()
                    return START_NOT_STICKY
                }
                if (!ScreenConsent.consume(token)) {
                    // Stale or already spent: say so and ask again rather than run blind.
                    ScreenConsent.release("الموافقة القديمة على تصوير الشاشة خلصت")
                    notifyProblem("محتاج موافقتك على تصوير الشاشة من جديد")
                    stopSelf()
                    return START_NOT_STICKY
                }
                startForegroundNow()
                startProjection(code, data)
            }
            else -> {
                // Started without consent data: nothing to capture, so do not claim the type.
                stopSelf()
                return START_NOT_STICKY
            }
        }
        return START_STICKY
    }

    private fun startProjection(code: Int, data: Intent) {
        try {
            val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val p = mpm.getMediaProjection(code, data) ?: run {
                fail("النظام رفض تصوير الشاشة")
                return
            }
            projection = p
            p.registerCallback(projectionCallback, main)

            val m = realMetrics()
            val r = ImageReader.newInstance(m.widthPixels, m.heightPixels, android.graphics.PixelFormat.RGBA_8888, 2)
            reader = r
            val t = HandlerThread("kino-capture")
            t.start()
            thread = t
            val h = Handler(t.looper)
            handler = h
            r.setOnImageAvailableListener({ ir -> drain(ir) }, h)
            display = p.createVirtualDisplay(
                "kino-screen",
                m.widthPixels,
                m.heightPixels,
                m.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                r.surface,
                null,
                h
            )
            running = true
            ScreenConsent.active = true
            updateNotification("بتصور الشاشة • ${m.widthPixels}×${m.heightPixels}")
        } catch (t: Throwable) {
            fail("مش قادر أبدأ تصوير الشاشة: ${t.message}")
        }
    }

    private fun realMetrics(): DisplayMetrics {
        val dm = DisplayMetrics()
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val b = wm.maximumWindowMetrics.bounds
            dm.widthPixels = b.width()
            dm.heightPixels = b.height()
            dm.densityDpi = resources.displayMetrics.densityDpi
        } else {
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(dm)
        }
        if (dm.widthPixels <= 0 || dm.heightPixels <= 0) {
            dm.widthPixels = resources.displayMetrics.widthPixels
            dm.heightPixels = resources.displayMetrics.heightPixels
            dm.densityDpi = resources.displayMetrics.densityDpi
        }
        return dm
    }

    private fun drain(ir: ImageReader) {
        val image: Image? = try {
            ir.acquireLatestImage()
        } catch (t: Throwable) {
            null
        }
        if (image == null) return
        try {
            val plane = image.planes[0]
            val buffer = plane.buffer
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            val width = image.width
            val height = image.height
            val rowPadding = rowStride - pixelStride * width
            val padded = Bitmap.createBitmap(
                width + rowPadding / pixelStride,
                height,
                Bitmap.Config.ARGB_8888
            )
            padded.copyPixelsFromBuffer(buffer)
            val frame = if (rowPadding == 0) {
                padded
            } else {
                val cropped = Bitmap.createBitmap(padded, 0, 0, width, height)
                padded.recycle()
                cropped
            }
            ScreenFrames.put(frame)
        } catch (t: Throwable) {
            // A frame that cannot be read is skipped; the next one usually works.
        } finally {
            try {
                image.close()
            } catch (_: Throwable) {
            }
        }
    }

    private fun fail(message: String) {
        ScreenConsent.release(message)
        notifyProblem(message)
        stopSelf()
    }

    private fun startForegroundNow() {
        val notif = buildNotification(getString(R.string.screen_notification_title), getString(R.string.screen_notification_text))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }

    private fun updateNotification(text: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIF_ID, buildNotification(getString(R.string.screen_notification_title), text))
    }

    private fun buildNotification(title: String, text: String): Notification {
        val open = PendingIntent.getActivity(
            this, 11, Intent(this, LiveScreenActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(
            this, 12, Intent(this, ScreenCaptureService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setContentTitle(title)
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(0, "وقف", stop)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val ch = NotificationChannel(CHANNEL, getString(R.string.screen_channel_name), NotificationManager.IMPORTANCE_LOW)
            ch.setShowBadge(false)
            nm.createNotificationChannel(ch)
        }
    }

    private fun notifyProblem(message: String) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val open = PendingIntent.getActivity(
            this, 13, Intent(this, LiveScreenActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        nm.notify(
            NOTIF_ID + 1,
            NotificationCompat.Builder(this, CHANNEL)
                .setContentTitle("تصوير الشاشة وقف")
                .setContentText(message)
                .setSmallIcon(android.R.drawable.ic_dialog_alert)
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()
        )
    }

    override fun onDestroy() {
        running = false
        ScreenConsent.release(null)
        ScreenFrames.clear()
        try {
            display?.release()
        } catch (_: Throwable) {
        }
        display = null
        try {
            reader?.close()
        } catch (_: Throwable) {
        }
        reader = null
        try {
            projection?.unregisterCallback(projectionCallback)
            projection?.stop()
        } catch (_: Throwable) {
        }
        projection = null
        try {
            thread?.quitSafely()
        } catch (_: Throwable) {
        }
        thread = null
        handler = null
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "ai.maytark.kinobot.SCREEN_START"
        const val ACTION_STOP = "ai.maytark.kinobot.SCREEN_STOP"
        const val EXTRA_CODE = "code"
        const val EXTRA_DATA = "data"
        const val EXTRA_TOKEN = "token"
        const val CHANNEL = "kino_screen"
        const val NOTIF_ID = 4300

        @Volatile
        var running: Boolean = false

        fun start(context: Context, resultCode: Int, data: Intent, token: String): Boolean {
            return try {
                val i = Intent(context, ScreenCaptureService::class.java)
                    .setAction(ACTION_START)
                    .putExtra(EXTRA_CODE, resultCode)
                    .putExtra(EXTRA_DATA, data)
                    .putExtra(EXTRA_TOKEN, token)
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
                context.startService(Intent(context, ScreenCaptureService::class.java).setAction(ACTION_STOP))
            } catch (_: Throwable) {
            }
            try {
                context.stopService(Intent(context, ScreenCaptureService::class.java))
            } catch (_: Throwable) {
            }
        }
    }
}
