package ai.maytark.kinobot

import org.json.JSONArray
import org.json.JSONObject

/**
 * The one place a tool is added.
 *
 * Every tool the model may call is declared in [ToolSpecs] (name, description, the JSON schema
 * sent to the model, and whether it needs the user's «موافق» first) and executed in
 * [ToolRunner]. This registry is the index between the two: what exists, what asks first, what
 * this build really implements, and it lets a tool carry its own handler so a new tool can be
 * added without growing the big switch in ToolRunner.
 *
 * To add a tool:
 *  1. add its [ToolSpecs.Spec] to `ToolSpecs.ALL` — that is what the model sees;
 *  2. either add a branch in `ToolRunner.execute`, or attach a handler here with [attach];
 *  3. mark the spec sensitive when it must be confirmed first: [Gate] then shows the exact
 *     recipient, amount and text before anything happens.
 *
 * Tools that need the network later (an HTTP API, a service of the user's own) belong here as
 * handlers, so the model contract stays in one file and the executor stays small.
 */
/** A tool's handler. A null from [ToolRegistry.handlerFor] means ToolRunner's own switch runs it. */
typealias ToolHandler = suspend (JSONObject) -> ToolResult

object ToolRegistry {

    private val handlers = LinkedHashMap<String, ToolHandler>()

    /** Tools this build declares, in the order the model sees them. */
    fun all(): List<ToolSpecs.Spec> = ToolSpecs.ALL

    fun byName(name: String): ToolSpecs.Spec? = ToolSpecs.byName(name)

    fun exists(name: String): Boolean = ToolSpecs.byName(name) != null

    /** Tools that always show the confirmation gate. */
    fun gated(): List<String> = ToolSpecs.ALL.filter { it.sensitive }.map { it.name }

    /** The OpenAI function-calling schema for every declared tool. */
    fun modelSchema(): JSONArray = ToolSpecs.asJsonArray()

    fun count(): Int = ToolSpecs.ALL.size

    /**
     * Give a declared tool its own executor. Used for tools that live outside ToolRunner, such
     * as the in-call helper. Returns false when the spec was never declared.
     */
    fun attach(name: String, handler: ToolHandler): Boolean {
        if (ToolSpecs.byName(name) == null) return false
        handlers[name] = handler
        return true
    }

    fun detach(name: String) {
        handlers.remove(name)
    }

    fun handlerFor(name: String): ToolHandler? = handlers[name]

    /** One line per tool, for the settings screen and for a quick look at what exists. */
    fun summary(): String {
        val sb = StringBuilder()
        for (s in ToolSpecs.ALL) {
            sb.append(if (s.sensitive) "• " else "· ")
                .append(s.arabic)
                .append("  (")
                .append(s.name)
                .append(if (s.sensitive) ", بإذن" else "")
                .append(")\n")
        }
        return sb.toString().trimEnd()
    }
}
