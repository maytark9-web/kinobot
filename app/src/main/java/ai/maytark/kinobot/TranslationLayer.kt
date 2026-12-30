package ai.maytark.kinobot

import android.content.Context
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Optional translation shim. The assistant's base language stays Arabic: a non-Arabic
 * utterance is translated to Arabic, the Arabic-only local parser runs, and the reply is
 * translated back for TTS and the screen. On-device once the models are downloaded.
 */
class TranslationLayer(private val context: Context) {

    private val clients = HashMap<String, com.google.mlkit.nl.translate.Translator>()

    suspend fun identify(text: String): String = withContext(Dispatchers.IO) {
        try {
            val code = Tasks.await(LanguageIdentification.getClient().identifyLanguage(text))
            if (code.isNullOrBlank() || code == "und") "ar" else code
        } catch (t: Throwable) {
            "ar"
        }
    }

    fun isArabic(code: String): Boolean = code.startsWith("ar")

    suspend fun toArabic(text: String, source: String): String? = translate(text, source, "ar")

    suspend fun fromArabic(text: String, target: String): String? = translate(text, "ar", target)

    private suspend fun translate(text: String, source: String, target: String): String? =
        withContext(Dispatchers.IO) {
            try {
                if (source == target) return@withContext text
                val src = TranslateLanguage.fromLanguageTag(source) ?: return@withContext null
                val tgt = TranslateLanguage.fromLanguageTag(target) ?: return@withContext null
                val key = "$src>$tgt"
                val client = clients.getOrPut(key) {
                    Translation.getClient(
                        TranslatorOptions.Builder()
                            .setSourceLanguage(src)
                            .setTargetLanguage(tgt)
                            .build()
                    )
                }
                Tasks.await(client.downloadModelIfNeeded())
                Tasks.await(client.translate(text))
            } catch (t: Throwable) {
                null
            }
        }

    fun close() {
        for (c in clients.values) {
            runCatching { c.close() }
        }
        clients.clear()
    }
}
