package ai.maytark.kinobot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Proves the exclusion list is enforced before a node is touched: a denied package cannot
 * be tapped even when the node is right there and the driver would happily tap it.
 */
class PolicyTest {

    private class FakeNode(
        override val text: String,
        override val packageName: String,
        override val description: String = "",
        override val editable: Boolean = false
    ) : ControlNode {
        var taps = 0
        var presses = 0
        var writes = 0
        override fun tap(): Boolean { taps++; return true }
        override fun longPress(): Boolean { presses++; return true }
        override fun setText(value: String): Boolean { writes++; return true }
        override fun scrollForward(): Boolean = true
        override fun scrollBackward(): Boolean = true
    }

    private class FakeDriver(private val node: FakeNode?, private val label: String = "بنك مصر") : ControlDriver {
        var launched: String? = null
        override fun activePackage(): String? = node?.packageName
        override fun activeLabel(): String = label
        override fun findNode(query: String): ControlNode? = node
        override fun focusedNode(): ControlNode? = node
        override fun globalAction(name: String): Boolean = true
        override fun hierarchy(): String = "«تحويل» [زرار]"
        override fun launchApp(packageName: String): Boolean { launched = packageName; return true }
        override fun ready(): Boolean = true
    }

    private fun engine(node: FakeNode, ex: ControlExclusions, label: String = "بنك مصر"): ControlEngine =
        ControlEngine(FakeDriver(node, label), { ex }, { true })

    @Test
    fun deniedPackageIsNeverTappedEvenWhenTheNodeExists() {
        val node = FakeNode("تحويل", "com.banquemisr.www")
        val result = engine(node, ControlExclusions.allExcluded()).tapText("تحويل")
        assertFalse("the tap must be refused", result.ok)
        assertTrue("the refusal must say it was denied", result.denied)
        assertEquals("the node must not be tapped at all", 0, node.taps)
    }

    @Test
    fun allowedPackageIsTappedWhenTheBankCategoryIsUnchecked() {
        val node = FakeNode("إرسال", "com.whatsapp", editable = false)
        val ex = ControlExclusions.allExcluded().withCategory(ControlCategory.BANKS, false)
        val result = engine(node, ex, label = "واتساب").tapText("إرسال")
        assertTrue(result.ok)
        assertEquals(1, node.taps)
    }

    @Test
    fun typingIntoABankFieldIsRefusedBeforeTheFieldIsTouched() {
        val node = FakeNode("المبلغ", "com.nbe.android", editable = true)
        val result = engine(node, ControlExclusions.allExcluded()).typeText("5000")
        assertFalse(result.ok)
        assertTrue(result.denied)
        assertEquals(0, node.writes)
    }

    @Test
    fun unknownPackageFailsClosed() {
        val node = FakeNode("موافق", "")
        val result = engine(node, ControlExclusions(excluded = emptySet()), label = "").tapText("موافق")
        assertFalse(result.ok)
        assertTrue(result.denied)
        assertEquals(0, node.taps)
    }

    @Test
    fun moneyOnScreenIsRefusedWhenMoneyIsExcluded() {
        val node = FakeNode("ادفع الآن", "com.shop.app")
        val result = engine(node, ControlExclusions.allExcluded(), label = "متجر").tapText("ادفع الآن", amount = "250 EGP")
        assertFalse(result.ok)
        assertTrue(result.denied)
        assertEquals(0, node.taps)
    }

    @Test
    fun blockedContactIsRefused() {
        val node = FakeNode("إرسال", "com.whatsapp")
        val ex = ControlExclusions.allExcluded()
            .withCategory(ControlCategory.BANKS, false)
            .withContact("01012345678", true)
        val result = engine(node, ex, label = "واتساب")
            .tapText("إرسال", contact = "+20 101 234 5678")
        assertFalse(result.ok)
        assertTrue(result.denied)
        assertEquals(0, node.taps)
    }

    @Test
    fun killSwitchStopsEverything() {
        val node = FakeNode("إرسال", "com.whatsapp")
        val engine = ControlEngine(
            FakeDriver(node, "واتساب"),
            { ControlExclusions(excluded = emptySet()) },
            { false }
        )
        val result = engine.tapText("إرسال")
        assertFalse(result.ok)
        assertTrue(result.denied)
        assertEquals(0, node.taps)
    }

    @Test
    fun policyAllowsOurOwnScreens() {
        val req = ActionRequest(Policy.SELF, ControlAction.TAP)
        assertTrue(Policy.check(ControlExclusions.allExcluded(), req) is Policy.Decision.Allow)
    }
}
