package ai.maytark.kinobot

import android.content.Context
import android.graphics.Bitmap
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/**
 * The phone side of the agent loop: a frame from the running screen capture, taps and swipes
 * through the accessibility service, and typing through ACTION_SET_TEXT so Arabic works
 * (adb input text cannot type Arabic).
 */
class AgentActor(private val context: Context) : ScreenActor {

    private fun engine(): ControlEngine? {
        val service = KinoAccessibilityService.instance ?: return null
        val store = ControlStore.get(context)
        return ControlEngine(service, { store.exclusions }, { store.active(context) })
    }

    override suspend fun screenshot(): String? = withContext(Dispatchers.IO) {
        val frame = ScreenFrames.get() ?: return@withContext null
        try {
            val w = 720
            val h = (frame.height * (720f / frame.width)).toInt().coerceAtLeast(1)
            val small = Bitmap.createScaledBitmap(frame, w, h, true)
            val out = ByteArrayOutputStream()
            small.compress(Bitmap.CompressFormat.JPEG, 70, out)
            Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        } catch (t: Throwable) {
            null
        }
    }

    override suspend fun tap(x: Float, y: Float): Boolean =
        KinoAccessibilityService.instance?.tapAt(x, y) ?: false

    override suspend fun swipe(x1: Float, y1: Float, x2: Float, y2: Float): Boolean =
        KinoAccessibilityService.instance?.swipeAt(x1, y1, x2, y2) ?: false

    override suspend fun type(text: String): Boolean =
        engine()?.typeText(text)?.ok ?: false

    override suspend fun key(name: String): Boolean =
        KinoAccessibilityService.instance?.globalAction(name) ?: false

    override suspend fun wait(ms: Long) {
        kotlinx.coroutines.delay(ms)
    }
}
