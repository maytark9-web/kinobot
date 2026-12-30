package ai.maytark.kinobot

/**
 * The «شاشة كينو» timeline: what the assistant is doing right now, step by step, with the
 * time each step took. One run at a time; listeners are cheap and synchronous.
 */
object StepBus {

    enum class Kind { LISTENING, ANALYSING, TOOL, GATE, RESULT, ERROR, NOTE }

    class Step(
        val id: Long,
        val kind: Kind,
        val label: String,
        val startedAt: Long,
        var endedAt: Long? = null
    ) {
        fun elapsedMs(now: Long = System.currentTimeMillis()): Long = (endedAt ?: now) - startedAt
        fun running(): Boolean = endedAt == null
    }

    private val steps = ArrayList<Step>()
    private val listeners = ArrayList<() -> Unit>()
    private var nextId = 1L
    private var current: Long = 0L

    @Synchronized
    fun beginRun() {
        steps.clear()
        nextId = 1L
        current = 0L
        fire()
    }

    @Synchronized
    fun add(kind: Kind, label: String): Long {
        closeCurrent()
        val s = Step(nextId++, kind, label, System.currentTimeMillis())
        steps.add(s)
        current = s.id
        while (steps.size > 40) steps.removeAt(0)
        fire()
        return s.id
    }

    @Synchronized
    fun finish(id: Long? = null) {
        val target = id ?: current
        steps.firstOrNull { it.id == target }?.let { if (it.endedAt == null) it.endedAt = System.currentTimeMillis() }
        fire()
    }

    @Synchronized
    fun finishAll() {
        val now = System.currentTimeMillis()
        for (s in steps) if (s.endedAt == null) s.endedAt = now
        fire()
    }

    @Synchronized
    fun snapshot(): List<Step> = ArrayList(steps)

    @Synchronized
    fun statusLine(): String {
        val s = steps.lastOrNull() ?: return "جاهز"
        return when (s.kind) {
            Kind.LISTENING -> "بيسمعك"
            Kind.ANALYSING -> "بيفكر"
            Kind.TOOL -> "بينفذ: ${s.label}"
            Kind.GATE -> "مستني إذنك"
            Kind.RESULT -> "خلص"
            Kind.ERROR -> "حصلت مشكلة"
            Kind.NOTE -> s.label
        }
    }

    private fun closeCurrent() {
        if (current == 0L) return
        steps.firstOrNull { it.id == current }?.let { if (it.endedAt == null) it.endedAt = System.currentTimeMillis() }
    }

    fun listen(listener: () -> Unit) {
        synchronized(listeners) { listeners.add(listener) }
    }

    fun unlisten(listener: () -> Unit) {
        synchronized(listeners) { listeners.remove(listener) }
    }

    private fun fire() {
        val copy = synchronized(listeners) { ArrayList(listeners) }
        for (l in copy) {
            try {
                l()
            } catch (_: Throwable) {
            }
        }
    }

    fun kindLabel(kind: Kind): String = when (kind) {
        Kind.LISTENING -> "بيسمع"
        Kind.ANALYSING -> "بيفكر"
        Kind.TOOL -> "أداة"
        Kind.GATE -> "إذن"
        Kind.RESULT -> "نتيجة"
        Kind.ERROR -> "خطأ"
        Kind.NOTE -> "ملاحظة"
    }
}
