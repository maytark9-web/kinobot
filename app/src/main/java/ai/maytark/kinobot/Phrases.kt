package ai.maytark.kinobot

import android.content.Context

/**
 * Every fixed line the app says, in one place, each with a stable id.
 *
 * The ids are also the file names of the voice pack: drop `تمام.ogg`-style clips in
 * `app/src/main/assets/phrases/<id>.ogg` (ogg, mp3, wav and m4a all work) and they play
 * instead of the device TTS. A missing clip is not an error: the app speaks the text below.
 * Dynamic text (a message being read, a transcript, a name) always stays on device TTS.
 */
object Phrases {

    const val OK = "ok"
    const val ON_IT = "on_it"
    const val ALARM_SETTING = "alarm_setting"
    const val ALARM_SET = "alarm_set"
    const val TIMER_STARTED = "timer_started"
    const val DIDNT_HEAR = "didnt_hear"
    const val SAY_AGAIN = "say_again"
    const val DIDNT_UNDERSTAND = "didnt_understand"
    const val CALLING = "calling"
    const val MESSAGE_SENT = "message_sent"
    const val ONE_MOMENT = "one_moment"
    const val ANYTHING_ELSE = "anything_else"
    const val DONE = "done"
    const val CALL_FOUND = "call_found"
    const val CALL_CANCELLED = "call_cancelled"
    const val CALL_MULTI = "call_multi"
    const val CALL_NO_NUMBER = "call_no_number"

    val TEXT: Map<String, String> = linkedMapOf(
        OK to "تمام",
        ON_IT to "حاضر",
        ALARM_SETTING to "هحط المنبه",
        ALARM_SET to "المنبه اتظبط",
        TIMER_STARTED to "المؤقت بدأ",
        DIDNT_HEAR to "مش سامعك",
        SAY_AGAIN to "قول تاني",
        DIDNT_UNDERSTAND to "مش فاهم",
        CALLING to "بتصل دلوقتي",
        MESSAGE_SENT to "الرسالة اتبعتت",
        ONE_MOMENT to "استنى لحظة",
        ANYTHING_ELSE to "في حاجة تانية؟",
        DONE to "خلصت",
        CALL_FOUND to "لقيت الشخص ده. أتصل؟",
        CALL_CANCELLED to "ألغيت",
        CALL_MULTI to "في أكتر من واحد بنفس الاسم",
        CALL_NO_NUMBER to "مفيش رقم بالاسم ده"
    )

    fun text(id: String): String = TEXT[id] ?: id

    fun ids(): List<String> = TEXT.keys.toList()

    /** Asset file names the pack may use, in the order they are looked for. */
    val EXTENSIONS: List<String> = listOf("wav", "ogg", "mp3", "m4a")

    @Volatile
    private var index: Map<String, String>? = null

    /**
     * The pack's own index: normalised text -> clip id, read once from
     * `assets/phrases/phrases.tsv` (one `id<TAB>text` line per clip).
     */
    fun clipIndex(context: Context): Map<String, String> {
        index?.let { return it }
        val map = HashMap<String, String>()
        try {
            context.applicationContext.assets.open("phrases/phrases.tsv")
                .bufferedReader(Charsets.UTF_8).useLines { lines ->
                    for (line in lines) {
                        if (line.isBlank()) continue
                        val parts = line.split('\t')
                        if (parts.size < 2) continue
                        val id = parts[0].trim()
                        val text = parts.drop(1).joinToString(" ").trim()
                        if (id.isNotBlank() && text.isNotBlank()) {
                            map[LocalIntents.normalize(text)] = id
                        }
                    }
                }
        } catch (_: Throwable) {
        }
        index = map
        return map
    }

    /** The clip id for an exact app line, or null when the pack has no clip for it. */
    fun clipIdFor(context: Context, text: String): String? =
        clipIndex(context)[LocalIntents.normalize(text)]
}
