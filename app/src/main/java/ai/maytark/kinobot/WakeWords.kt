package ai.maytark.kinobot

/**
 * The name, as people actually say it. Recognition returns «كينا», «كينوا» or «يا كينو»
 * for the same word, so every form is an alias of the same wake word, and Arabic letters
 * are folded before matching (أ إ آ → ا, ى → ي, ة → ه).
 */
object WakeWords {

    val ALIASES: List<String> = listOf(
        "كينو", "كينا", "كينوا", "كينوه", "كينوو", "يا كينو", "ياكينو", "يا كينا", "ياكينوا",
        "kino", "keeno", "keno", "kina", "keyno", "hey kino", "ok kino"
    )

    /** Extra forms fed to the Vosk grammar, so the recogniser can actually produce them. */
    val GRAMMAR_FORMS: List<String> = listOf("كينو", "كينا", "كينوا", "يا كينو", "ياكينو", "kino", "keeno", "keno")

    fun normalize(text: String): String = LocalIntents.normalize(text)

    fun isWakeWord(text: String): Boolean {
        val n = normalize(text)
        if (n.isBlank()) return false
        return ALIASES.any { alias ->
            val a = normalize(alias)
            a.isNotBlank() && (n == a || n.contains(a))
        }
    }

    /** Drops a leading wake word (with «يا» and punctuation) from an utterance. */
    fun strip(text: String): String {
        var t = normalize(text)
        var changed = true
        while (changed) {
            changed = false
            for (alias in ALIASES.sortedByDescending { it.length }) {
                val a = normalize(alias)
                if (a.isBlank()) continue
                if (t == a) {
                    return ""
                }
                if (t.startsWith("$a ")) {
                    t = t.removePrefix("$a ").trim()
                    changed = true
                    break
                }
            }
        }
        return t
    }

    /** Wake words the user typed in settings, plus the built-in aliases. */
    fun grammar(words: List<String>): List<String> {
        val out = LinkedHashSet<String>()
        for (w in words) {
            val trimmed = w.trim()
            if (trimmed.isNotEmpty()) {
                out.add(trimmed)
                out.add(normalize(trimmed))
            }
        }
        out.addAll(GRAMMAR_FORMS)
        out.addAll(ALIASES)
        out.add("[unk]")
        return out.filter { it.isNotBlank() }
    }
}
