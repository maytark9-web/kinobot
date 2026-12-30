package ai.maytark.kinobot

import android.content.Context
import android.graphics.Bitmap
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipInputStream

/**
 * Screen text with an Arabic engine. ML Kit's text recogniser has no Arabic model at all
 * (its families are Latin, Chinese, Devanagari, Japanese, Korean), so Arabic frames go
 * through Tesseract with the `ara` model, bundled in the APK. Frames that come back with
 * no Arabic are read by ML Kit instead, which is better on Latin UI text.
 *
 * Both engines run on the device. The frame never leaves the phone.
 */
object OcrEngine {

    class Reading(val text: String, val engine: String)

    private var tess: TessBaseAPI? = null
    private var latin: TextRecognizer? = null

    @Volatile var lastEngine: String = "none"
        private set

    @Volatile var lastError: String? = null
        private set

    /** True when the Arabic model is on disk and Tesseract started at least once. */
    @Volatile var arabicReady: Boolean = false
        private set

    fun dataDir(context: Context): File = File(context.filesDir, "tessdata")

    /** Unpacks assets/tessdata.zip into files/tessdata once. Offline: the file ships in the APK. */
    @Synchronized
    fun ensureData(context: Context): Boolean {
        val dir = dataDir(context)
        val ara = File(dir, "ara.traineddata")
        val eng = File(dir, "eng.traineddata")
        if (ara.length() > 0 && eng.length() > 0) return true
        return try {
            dir.mkdirs()
            context.assets.open("tessdata.zip").use { raw ->
                ZipInputStream(raw).use { zis ->
                    while (true) {
                        val entry = zis.nextEntry ?: break
                        val name = entry.name.substringAfterLast('/')
                        if (name.endsWith(".traineddata")) {
                            FileOutputStream(File(dir, name)).use { out ->
                                val buf = ByteArray(64 * 1024)
                                while (true) {
                                    val n = zis.read(buf)
                                    if (n <= 0) break
                                    out.write(buf, 0, n)
                                }
                            }
                        }
                        zis.closeEntry()
                    }
                }
            }
            ara.length() > 0 && eng.length() > 0
        } catch (t: Throwable) {
            lastError = "مش قادر أفك ملفات Tesseract: ${t.message}"
            false
        }
    }

    @Synchronized
    private fun tesseract(context: Context): TessBaseAPI? {
        tess?.let { return it }
        if (!ensureData(context)) return null
        return try {
            val api = TessBaseAPI()
            val ok = api.init(context.filesDir.absolutePath, "ara+eng")
            if (!ok) {
                lastError = "Tesseract رفض يبدأ بموديل ara+eng"
                runCatching { api.recycle() }
                null
            } else {
                tess = api
                arabicReady = true
                api
            }
        } catch (t: Throwable) {
            lastError = "Tesseract مش شغال على الجهاز ده: ${t.message ?: t.javaClass.simpleName}"
            null
        }
    }

    fun read(context: Context, frame: Bitmap): Reading {
        val tessText = readTesseract(context, frame)
        if (!tessText.isNullOrBlank() && hasArabic(tessText)) {
            lastEngine = "tesseract"
            return Reading(tessText, "tesseract")
        }
        val latinText = readLatin(frame)
        if (!latinText.isNullOrBlank()) {
            lastEngine = "mlkit"
            return Reading(latinText, "mlkit")
        }
        if (!tessText.isNullOrBlank()) {
            lastEngine = "tesseract"
            return Reading(tessText, "tesseract")
        }
        lastEngine = "none"
        return Reading("", "none")
    }

    private fun readTesseract(context: Context, frame: Bitmap): String? {
        val api = tesseract(context) ?: return null
        return try {
            api.setImage(frame)
            val text = api.getUTF8Text()
            api.clear()
            text?.trim()
        } catch (t: Throwable) {
            lastError = "قراءة Tesseract فشلت: ${t.message}"
            null
        }
    }

    private fun readLatin(frame: Bitmap): String? {
        val client = try {
            latin ?: TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).also { latin = it }
        } catch (t: Throwable) {
            return null
        }
        return try {
            val image = InputImage.fromBitmap(frame, 0)
            val result = Tasks.await(client.process(image))
            result.textBlocks.flatMap { it.lines }.joinToString("\n") { it.text.trim() }.trim()
        } catch (t: Throwable) {
            null
        }
    }

    fun hasArabic(text: String): Boolean = text.any { it in '\u0600'..'\u06FF' }

    /** One line for the settings screen and the report: which engine reads the screen now. */
    fun describe(context: Context): String = when {
        arabicReady -> "العربي: Tesseract (موديل ara مدمج) • اللاتيني: ML Kit"
        lastError != null -> "Tesseract مش شغال: $lastError • اللاتيني: ML Kit"
        else -> "Tesseract لسه ما اشتغلش • اللاتيني: ML Kit"
    }
}
