package ai.maytark.kinobot

/**
 * One utterance, several commands, carried out in order.
 *
 * The screen is one, so nothing here runs in parallel: each command finishes, its result is
 * kept, and the next one starts. A failure does not stop the queue; it is recorded and the run
 * continues. The queue is capped, and the cap is said out loud rather than silently dropping
 * commands. At the end there is one short Arabic summary of what was done and what was not.
 *
 * Kept free of Android types so the ordering, the cap and the summary are testable.
 */
object CommandQueue {

    const val MAX_COMMANDS = 10

    /** Connectors that reliably separate two commands in the way he talks. */
    private val SEPARATORS = listOf(
        " وبعدين ", " بعدين ", " وكمان ", " و كمان ", " ثم ", "، و ", "، ثم ", "\n",
        " and then ", " then "
    )

    /**
     * Splits an utterance into commands on explicit connectors only. It never guesses: a plain
     * «و» inside a sentence stays put, because «افتح واتساب» must not become two commands.
     */
    fun split(text: String): List<String> {
        var work = text.trim()
        if (work.isBlank()) return emptyList()
        for (sep in SEPARATORS) {
            work = work.replace(sep, "\u0000")
        }
        return work.split("\u0000")
            .map { it.trim().trim('،', ',', '.', ' ') }
            .filter { it.isNotBlank() }
    }

    class Outcome(val command: String, val ok: Boolean, val result: String)

    class QueueResult(
        val outcomes: List<Outcome>,
        val skipped: Int,
        val summary: String
    ) {
        val done: Int get() = outcomes.count { it.ok }
        val failed: Int get() = outcomes.count { !it.ok }
    }

    /**
     * Runs the commands one after another.
     *
     * @param execute returns true when the command was carried out.
     */
    suspend fun run(
        commands: List<String>,
        execute: suspend (String) -> Boolean
    ): QueueResult {
        val capped = commands.take(MAX_COMMANDS)
        val skipped = (commands.size - capped.size).coerceAtLeast(0)
        val outcomes = ArrayList<Outcome>()
        for (command in capped) {
            val ok = try {
                execute(command)
            } catch (t: Throwable) {
                false
            }
            outcomes.add(Outcome(command, ok, if (ok) "تم" else "مش تم"))
        }
        return QueueResult(outcomes, skipped, summarize(outcomes, skipped))
    }

    /** One short line: how many worked, how many did not, and the cap notice when it applied. */
    fun summarize(outcomes: List<Outcome>, skipped: Int): String {
        if (outcomes.isEmpty()) return "مفيش أوامر."
        val done = outcomes.count { it.ok }
        val failed = outcomes.size - done
        val sb = StringBuilder()
        sb.append(
            when {
                failed == 0 -> "خلصت $done ${if (done == 1) "أمر" else "أوامر"}."
                done == 0 -> "مقدرتش أنفذ ولا أمر من $failed."
                else -> "نفذت $done من ${outcomes.size}، و $failed مقدرتش أنفذهم."
            }
        )
        if (failed > 0) {
            val names = outcomes.filter { !it.ok }.take(3).joinToString("، ") { "«${it.command}»" }
            sb.append(" اللي مشي: ").append(names).append(".")
        }
        if (skipped > 0) {
            sb.append(" سيبت $skipped أمر زيادة، الحد $MAX_COMMANDS في المرة.")
        }
        return sb.toString()
    }
}
