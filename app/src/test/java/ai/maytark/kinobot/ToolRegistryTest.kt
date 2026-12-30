package ai.maytark.kinobot

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The registry is the one place tools are declared. These check that the model schema and the
 * registry cannot drift apart, and that the extension point refuses a tool that was never declared.
 */
class ToolRegistryTest {

    @Test
    fun schemaCoversEveryDeclaredTool() {
        assertEquals(ToolRegistry.count(), ToolRegistry.modelSchema().length())
    }

    @Test
    fun everyToolHasASpecAndAnArabicLabel() {
        for (spec in ToolRegistry.all()) {
            assertNotNull(ToolRegistry.byName(spec.name))
            assertTrue(spec.arabic.isNotBlank())
        }
    }

    @Test
    fun gatedToolsAreAllDeclaredAndSensitive() {
        val gated = ToolRegistry.gated()
        assertTrue(gated.isNotEmpty())
        for (name in gated) {
            val spec = ToolRegistry.byName(name)
            assertNotNull(spec)
            assertTrue(spec!!.sensitive)
        }
    }

    @Test
    fun attachRefusesAnUndeclaredTool() {
        assertFalse(ToolRegistry.attach("not_a_real_tool") { ToolResult(true, "", "") })
    }

    @Test
    fun attachTakesAHandlerForADeclaredTool() {
        val name = ToolRegistry.all().first().name
        assertTrue(ToolRegistry.attach(name) { _: JSONObject -> ToolResult(true, "ok", "تمام") })
        assertNotNull(ToolRegistry.handlerFor(name))
        ToolRegistry.detach(name)
        assertEquals(null, ToolRegistry.handlerFor(name))
    }
}
