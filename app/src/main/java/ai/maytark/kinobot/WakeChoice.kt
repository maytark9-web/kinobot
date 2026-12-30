package ai.maytark.kinobot

/**
 * Which wake engine actually runs.
 *
 * A fresh install has neither a Picovoice key nor the Vosk model, so the phone's own
 * recogniser is the only thing that can listen out of the box. That is the point of this
 * choice: never claim listening when no engine can listen, and never ask him to set
 * something up before the name works.
 */
object WakeChoice {

    const val PORCUPINE = "porcupine"
    const val VOSK = "vosk"
    const val DEVICE = "device"

    /**
     * The engine to start, or null when nothing can listen.
     * His stored choice wins when it is usable; otherwise the next usable one is used.
     */
    fun pick(preferred: String, hasPorcupine: Boolean, hasVosk: Boolean, hasDevice: Boolean): String? {
        if (preferred == PORCUPINE && hasPorcupine) return PORCUPINE
        if (preferred == VOSK && hasVosk) return VOSK
        if (preferred == DEVICE && hasDevice) return DEVICE
        if (hasPorcupine) return PORCUPINE
        if (hasVosk) return VOSK
        if (hasDevice) return DEVICE
        return null
    }

    fun label(engine: String?): String = when (engine) {
        PORCUPINE -> "Porcupine"
        VOSK -> "Vosk"
        DEVICE -> "محرك التليفون"
        else -> "مفيش"
    }

    /** One honest sentence about what is running and why. */
    fun describe(engine: String?, preferred: String): String = when (engine) {
        PORCUPINE -> "شغال على Porcupine — أقل بطارية."
        VOSK -> "شغال على Vosk — من غير مفتاح، وأتقل على البطارية."
        DEVICE ->
            "شغال على محرك التعرف اللي في التليفون: من غير مفتاح ولا تحميل، " +
                "بس بيسحب بطارية أكتر من Porcupine. لو حطيت AccessKey هيتحول لـ Porcupine لوحده."
        else -> "مفيش محرك اسم شغال على الجهاز ده."
    }
}
