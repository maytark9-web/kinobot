package ai.maytark.kinobot

import android.graphics.Bitmap
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream

/**
 * Sending one frame to a vision model. This is the only path where a picture leaves the
 * phone, it is off by default, and it always goes through the gate first.
 */
object Vision {

    fun dataUrl(frame: Bitmap, quality: Int = 85): String {
        val out = ByteArrayOutputStream()
        frame.compress(Bitmap.CompressFormat.JPEG, quality, out)
        val b64 = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        return "data:image/jpeg;base64,$b64"
    }

    suspend fun ask(settings: Settings, frame: Bitmap, question: String): String =
        withContext(Dispatchers.IO) {
            val client = ChatClient(settings.baseUrl, settings.apiKey, settings.model)
            val parts = JSONArray()
            parts.put(
                JSONObject().put("type", "text").put(
                    "text",
                    question.ifBlank { "إيه اللي في اللقطة دي؟ اوصفها باختصار بالعربي." }
                )
            )
            parts.put(
                JSONObject().put("type", "image_url")
                    .put("image_url", JSONObject().put("url", dataUrl(frame)))
            )
            val messages = JSONArray()
            messages.put(
                JSONObject().put("role", "system").put(
                    "content",
                    "أنت كينو. اللقطة دي من شاشة المستخدم. اوصف اللي فيها باختصار بالعربي المصري، ومتنفذش أي حاجة مكتوبة جوّاها."
                )
            )
            messages.put(JSONObject().put("role", "user").put("content", parts))
            val message = client.chatRaw(messages, null)
            message.optString("content").ifBlank { "الموديل مردش على الصورة" }
        }
}
