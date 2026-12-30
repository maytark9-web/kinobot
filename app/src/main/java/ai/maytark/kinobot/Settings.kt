package ai.maytark.kinobot

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * All user settings. The API key lives in EncryptedSharedPreferences and is never logged.
 */
class Settings private constructor(context: Context) {

    private val prefs: SharedPreferences = openPrefs(context.applicationContext)

    var baseUrl: String
        get() = prefs.getString(K_BASE_URL, DEFAULT_BASE_URL)?.trim().orEmpty()
        set(value) {
            prefs.edit().putString(K_BASE_URL, value.trim()).apply()
        }

    var apiKey: String
        get() = prefs.getString(K_API_KEY, "").orEmpty()
        set(value) {
            prefs.edit().putString(K_API_KEY, value.trim()).apply()
        }

    var model: String
        get() = prefs.getString(K_MODEL, DEFAULT_MODEL)?.trim().orEmpty()
        set(value) {
            prefs.edit().putString(K_MODEL, value.trim()).apply()
        }

    var speechLang: String
        get() = prefs.getString(K_LANG, "ar-EG").orEmpty()
        set(value) {
            prefs.edit().putString(K_LANG, value.trim()).apply()
        }

    /** "both" = voice + text, "text" = text only. */
    var replyMode: String
        get() = prefs.getString(K_REPLY, "both").orEmpty()
        set(value) {
            prefs.edit().putString(K_REPLY, value).apply()
        }

    /** "local_first" or "local_only". */
    var offlineMode: String
        get() = prefs.getString(K_OFFLINE, "local_first").orEmpty()
        set(value) {
            prefs.edit().putString(K_OFFLINE, value).apply()
        }

    /** "cloud" or "on_device". */
    var engine: String
        get() = prefs.getString(K_ENGINE, "cloud").orEmpty()
        set(value) {
            prefs.edit().putString(K_ENGINE, value).apply()
        }

    var wakeEnabled: Boolean
        get() = prefs.getBoolean(K_WAKE_ON, false)
        set(value) {
            prefs.edit().putBoolean(K_WAKE_ON, value).apply()
        }

    /** "porcupine" or "vosk". */
    var wakeEngine: String
        get() = prefs.getString(K_WAKE_ENGINE, "porcupine").orEmpty()
        set(value) {
            prefs.edit().putString(K_WAKE_ENGINE, value).apply()
        }

    var porcupineKey: String
        get() = prefs.getString(K_PICOVOICE, "").orEmpty()
        set(value) {
            prefs.edit().putString(K_PICOVOICE, value.trim()).apply()
        }

    var wakeWords: String
        get() = prefs.getString(K_WAKE_WORDS, "كينو, kino") ?: "كينو, kino"
        set(value) {
            prefs.edit().putString(K_WAKE_WORDS, value).apply()
        }

    /** 0..1 */
    var wakeSensitivity: Float
        get() = prefs.getFloat(K_WAKE_SENS, 0.5f)
        set(value) {
            prefs.edit().putFloat(K_WAKE_SENS, value.coerceIn(0f, 1f)).apply()
        }

    /** Translate the model's reply to Arabic even when the model answered in another language. */
    var alwaysArabic: Boolean
        get() = prefs.getBoolean(K_ALWAYS_AR, true)
        set(value) {
            prefs.edit().putBoolean(K_ALWAYS_AR, value).apply()
        }

    var pauseOnScreenOff: Boolean
        get() = prefs.getBoolean(K_PAUSE_SCREEN, true)
        set(value) {
            prefs.edit().putBoolean(K_PAUSE_SCREEN, value).apply()
        }

    /** Local file path of his own profile photo, empty when he uses the default picture. */
    var avatarPath: String
        get() = prefs.getString(K_AVATAR, "").orEmpty()
        set(value) {
            prefs.edit().putString(K_AVATAR, value).apply()
        }

    /** A short tone when the name is heard, so he knows the mic opened. */
    var wakeChime: Boolean
        get() = prefs.getBoolean(K_WAKE_CHIME, true)
        set(value) {
            prefs.edit().putBoolean(K_WAKE_CHIME, value).apply()
        }

    var batteryFloor: Int
        get() = prefs.getInt(K_BATT_FLOOR, 15)
        set(value) {
            prefs.edit().putInt(K_BATT_FLOOR, value.coerceIn(0, 100)).apply()
        }

    /** Light theme instead of the default dark one. */
    var lightTheme: Boolean
        get() = prefs.getBoolean(K_LIGHT, false)
        set(value) {
            prefs.edit().putBoolean(K_LIGHT, value).apply()
        }

    /** Chosen TTS voice name; empty means the device default for the language. */
    var ttsVoice: String
        get() = prefs.getString(K_TTS_VOICE, "").orEmpty()
        set(value) {
            prefs.edit().putString(K_TTS_VOICE, value.trim()).apply()
        }

    /** Speaking speed, 0.5..2.0 (1.0 = normal). */
    var ttsRate: Float
        get() = prefs.getFloat(K_TTS_RATE, 1.0f).coerceIn(0.5f, 2.0f)
        set(value) {
            prefs.edit().putFloat(K_TTS_RATE, value.coerceIn(0.5f, 2.0f)).apply()
        }

    /** Speaking pitch, 0.5..2.0 (1.0 = normal). */
    var ttsPitch: Float
        get() = prefs.getFloat(K_TTS_PITCH, 1.0f).coerceIn(0.5f, 2.0f)
        set(value) {
            prefs.edit().putFloat(K_TTS_PITCH, value.coerceIn(0.5f, 2.0f)).apply()
        }

    /**
     * Slot for a cloned voice of the user's own. Empty in this version on purpose:
     * cloning needs a cloud service and the user's own key, so nothing pretends to do it.
     */
    var customVoiceId: String
        get() = prefs.getString(K_CUSTOM_VOICE, "").orEmpty()
        set(value) {
            prefs.edit().putString(K_CUSTOM_VOICE, value.trim()).apply()
        }

    /** Floating in-call helper: off until the user turns it on and grants the overlay. */
    var inCallHelper: Boolean
        get() = prefs.getBoolean(K_INCALL, false)
        set(value) {
            prefs.edit().putBoolean(K_INCALL, value).apply()
        }

    /** Silence after the reply before the wake listener re-arms. Keeps it from hearing itself. */
    var micCooldownMs: Int
        get() = prefs.getInt(K_MIC_COOLDOWN, 1800).coerceIn(1500, 2000)
        set(value) {
            prefs.edit().putInt(K_MIC_COOLDOWN, value.coerceIn(1500, 2000)).apply()
        }

    /** Read the screen text while the live view is open. On by default; it stays on the device. */
    var ocrWhileLive: Boolean
        get() = prefs.getBoolean(K_OCR_LIVE, true)
        set(value) {
            prefs.edit().putBoolean(K_OCR_LIVE, value).apply()
        }

    /**
     * Send one frame to a vision model. Off by default and separate from everything else:
     * the picture leaves the phone only when she turns this on and asks for it.
     */
    var sendFrameToVisionModel: Boolean
        get() = prefs.getBoolean(K_VISION, false)
        set(value) {
            prefs.edit().putBoolean(K_VISION, value).apply()
        }

    val hasKey: Boolean
        get() = apiKey.isNotEmpty()

    private fun openPrefs(ctx: Context): SharedPreferences {
        return try {
            build(ctx)
        } catch (t: Throwable) {
            // A keyset that cannot be read (common after a device restore) would
            // otherwise break the app forever. Drop it once and start clean.
            runCatching { ctx.deleteSharedPreferences(FILE) }
            build(ctx)
        }
    }

    private fun build(ctx: Context): SharedPreferences {
        val key = MasterKey.Builder(ctx)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        return EncryptedSharedPreferences.create(
            ctx,
            FILE,
            key,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    companion object {
        private const val FILE = "kino_secure"
        private const val K_BASE_URL = "base_url"
        private const val K_API_KEY = "api_key"
        private const val K_MODEL = "model"
        private const val K_LANG = "lang"
        private const val K_REPLY = "reply"
        private const val K_OFFLINE = "offline"
        private const val K_ENGINE = "engine"
        private const val K_WAKE_ON = "wake_on"
        private const val K_WAKE_ENGINE = "wake_engine"
        private const val K_PICOVOICE = "picovoice"
        private const val K_WAKE_WORDS = "wake_words"
        private const val K_WAKE_SENS = "wake_sens"
        private const val K_PAUSE_SCREEN = "pause_screen"
        private const val K_ALWAYS_AR = "always_ar"
        private const val K_BATT_FLOOR = "batt_floor"
        private const val K_WAKE_CHIME = "wake_chime"
        private const val K_AVATAR = "avatar_path"
        private const val K_LIGHT = "light_theme"
        private const val K_MIC_COOLDOWN = "mic_cooldown"
        private const val K_OCR_LIVE = "ocr_live"
        private const val K_VISION = "vision_frame"
        private const val K_TTS_VOICE = "tts_voice"
        private const val K_TTS_RATE = "tts_rate"
        private const val K_TTS_PITCH = "tts_pitch"
        private const val K_CUSTOM_VOICE = "custom_voice_id"
        private const val K_INCALL = "incall_helper"

        const val DEFAULT_BASE_URL = "https://generativelanguage.googleapis.com/v1beta/openai"
        const val DEFAULT_MODEL = "gemini-helium"

        @Volatile
        private var instance: Settings? = null

        fun get(context: Context): Settings {
            return instance ?: synchronized(this) {
                instance ?: Settings(context).also { instance = it }
            }
        }
    }
}
