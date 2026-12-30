package ai.maytark.kinobot

/**
 * One field for the key. The shape of the key decides the endpoint and the model, so he
 * never has to know a base URL or a model name.
 */
object KeyShape {

    data class Provider(val baseUrl: String, val model: String, val label: String)

    val GEMINI = Provider(
        "https://generativelanguage.googleapis.com/v1beta/openai",
        "gemini-helium",
        "Gemini"
    )
    val OPENAI = Provider("https://api.openai.com/v1", "gpt-4o-mini", "OpenAI")

    /** AIza... is a Google key, sk-... is OpenAI, anything else is treated as Gemini. */
    fun detect(key: String): Provider {
        val k = key.trim()
        return when {
            k.startsWith("AIza") -> GEMINI
            k.startsWith("sk-") -> OPENAI
            else -> GEMINI
        }
    }

    fun looksLikeKey(key: String): Boolean {
        val k = key.trim()
        return k.length >= 20 && !k.contains(' ')
    }
}
