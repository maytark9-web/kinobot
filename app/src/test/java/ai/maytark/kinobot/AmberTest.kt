package ai.maytark.kinobot

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Amber means one thing: the permission gate. Every other surface uses teal for work in
 * progress and success, grey for waiting, red for a failure. This test keeps a new layout
 * from borrowing the gate's colour.
 */
class AmberTest {

    private fun layoutDir(): File {
        val candidates = listOf(
            File("src/main/res/layout"),
            File("app/src/main/res/layout")
        )
        return candidates.firstOrNull { it.isDirectory } ?: File("src/main/res/layout")
    }

    @Test
    fun amberStaysInTheGate() {
        val dir = layoutDir()
        val files = dir.listFiles { f -> f.name.endsWith(".xml") } ?: emptyArray()
        assertTrue("no layouts found in ${dir.absolutePath}", files.isNotEmpty())
        val offenders = files.filter { f ->
            f.name != "dialog_gate.xml" && f.readText().contains("@color/gate")
        }.map { it.name }
        assertTrue("amber (@color/gate) outside the gate: $offenders", offenders.isEmpty())
    }
}
