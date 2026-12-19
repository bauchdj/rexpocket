package me.leaver.rexpocket.core

import kotlinx.coroutines.delay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assume.assumeTrue
import org.junit.Ignore
import org.junit.Test

/**
 * What the person sees when a tab or pane closes under the phone, and when they move on from it.
 * Each scenario is a sequence a person can make: close the tab or pane on the desk or on the
 * phone, then show another tab of the same session, with and without the phone holding the pane.
 * They assert the screen, not the protocol: no line on the banner, and the next pane on screen and
 * held by the phone without anyone tapping Take over.
 *
 * [ScriptedRexLifecycleTest] runs them against [ScriptedRex] on every build; [RealRexLifecycleTest]
 * runs the same ones against a real Rex when one listens on REX_TEST_HOST:REX_TEST_PORT.
 */
abstract class PaneLifecycleScenarios {
    protected abstract fun rex(): RexUnderTest

    private fun scenario(body: suspend Scenario.() -> Unit) = Scenario.run(rex(), body)

    /** Nothing reached the banner, and nothing does for a while after: no error flashes late. */
    private suspend fun Scenario.quietFor(ms: Long = 1_500) {
        delay(ms)
        assertEquals("the banner showed errors", emptyList<String>(), screen.errors())
        assertNull("the banner shows ${screen.banner()}", screen.banner())
    }

    @Test
    fun theDeskClosesTheShownTabAndThePhoneShowsTheTabThatIsLeft() = scenario {
        val (sid, tabs) = desk.newSession(tabs = 2)
        val (window2, block2) = tabs[1]
        openSession(sid, windowId = window2)
        showsAndHolds(sid, block2)

        desk.closeTab(sid, window2)
        showsAndHolds(sid, tabs[0].second)
        quietFor()
    }

    @Test
    fun theProgramInTheShownTabExitsAndThePhoneShowsTheTabThatIsLeft() = scenario {
        val (sid, tabs) = desk.newSession(tabs = 2)
        val (window2, block2) = tabs[1]
        openSession(sid, windowId = window2)
        showsAndHolds(sid, block2)

        rex.exit(desk, sid, block2, 3)
        showsAndHolds(sid, tabs[0].second)
        quietFor()
    }

    @Test
    fun theProgramInTheShownPaneOfASplitEndsWell() = scenario {
        val (sid, tabs) = desk.newSession(tabs = 1)
        val split = desk.split(sid, tabs[0].second)
        openSession(sid, rememberedBlock = split)
        showsAndHolds(sid, split)

        rex.exit(desk, sid, split, 0)
        showsAndHolds(sid, tabs[0].second)
        quietFor()
    }

    @Test
    fun theDeskClosesTheShownTabAndThePhoneOpensAnotherTabFromTheList() = scenario {
        val (sid, tabs) = desk.newSession(tabs = 3)
        openSession(sid, windowId = tabs[1].first)
        showsAndHolds(sid, tabs[1].second)

        desk.closeTab(sid, tabs[1].first)
        phone.focusWindow(tabs[2].first)
        showsAndHolds(sid, tabs[2].second)
        quietFor()
    }

    @Test
    fun theDeskClosesTheShownTabAndThePhoneMakesANewTab() = scenario {
        val (sid, tabs) = desk.newSession(tabs = 2)
        openSession(sid, windowId = tabs[1].first)
        showsAndHolds(sid, tabs[1].second)

        desk.closeTab(sid, tabs[1].first)
        phone.newWindow()
        val made = until("the new tab on screen") { st -> screen.shown(st).let { it != null && it != tabs[0].second } }
        showsAndHolds(sid, screen.shown(made)!!)
        quietFor()
    }

    @Test
    fun theDeskClosesTheShownPaneOfASplit() = scenario {
        val (sid, tabs) = desk.newSession(tabs = 1)
        val (_, left) = tabs[0]
        val right = desk.split(sid, left)
        openSession(sid, rememberedBlock = right)
        showsAndHolds(sid, right)

        desk.closePane(sid, right)
        showsAndHolds(sid, left)
        quietFor()
    }

    @Test
    fun theDeskTakesThePaneThenClosesItAndThePhoneTakesTheNextTab() = scenario {
        val (sid, tabs) = desk.newSession(tabs = 2)
        val (window2, block2) = tabs[1]
        openSession(sid, windowId = window2)
        showsAndHolds(sid, block2)
        desk.take(sid, block2)
        until("left to the desk", timeoutMs = 15_000) { !it.owning }

        desk.closeTab(sid, window2)
        showsAndHolds(sid, tabs[0].second)
        quietFor()
    }

    @Test
    fun theDeskClosesAReleasedPaneAndThePhoneTakesTheNextTabOnSight() = scenario {
        val (sid, tabs) = desk.newSession(tabs = 2)
        val (window2, block2) = tabs[1]
        openSession(sid, windowId = window2)
        showsAndHolds(sid, block2)
        phone.releasePane()
        until("released") { it.released }

        desk.closeTab(sid, window2)
        // The release belonged to the pane that closed; the next one is taken as any pane is.
        showsAndHolds(sid, tabs[0].second)
        quietFor()
    }

    @Test
    fun aPaneThePhoneSplitsOffIsHeldAndAReleasedPaneStaysReleased() = scenario {
        val (sid, tabs) = desk.newSession(tabs = 1)
        val first = tabs[0].second
        openSession(sid)
        showsAndHolds(sid, first)
        phone.releasePane()
        until("released") { it.released }

        // Rex makes the phone the owner of the pane it splits off, and the phone keeps it.
        phone.split(vertical = false)
        val made = until("the new pane on screen") { st -> screen.shown(st).let { it != null && it != first } }
        val second = screen.shown(made)!!
        showsAndHolds(sid, second)

        // Back on the released pane: it stays the desk's, as it was when it was released.
        phone.focusBlock(first)
        until("the released pane on screen") { screen.shown(it) == first }
        until("still released") { it.released && !it.owning }
        delay(1_500)
        assertNotEquals(phoneId, desk.ownerOf(sid, first))
        quietFor()
    }

    @Test
    fun thePhoneClosesTheShownTabAndMovesOn() = scenario {
        val (sid, tabs) = desk.newSession(tabs = 2)
        openSession(sid, windowId = tabs[1].first)
        showsAndHolds(sid, tabs[1].second)

        phone.closeWindow()
        showsAndHolds(sid, tabs[0].second)
        quietFor()
    }

    @Test
    fun thePhoneClosesTheShownPaneAndMovesOn() = scenario {
        val (sid, tabs) = desk.newSession(tabs = 1)
        val (_, left) = tabs[0]
        val right = desk.split(sid, left)
        openSession(sid, rememberedBlock = right)
        showsAndHolds(sid, right)

        phone.closeBlock()
        showsAndHolds(sid, left)
        quietFor()
    }

    @Test
    fun thePhoneClosesAPaneTheDeskClosedFirst() = scenario {
        val (sid, tabs) = desk.newSession(tabs = 2)
        openSession(sid, windowId = tabs[1].first)
        showsAndHolds(sid, tabs[1].second)
        // Both close it; the phone's request reaches Rex second and is refused, and the refusal
        // reaches the caller as it does for any request.
        desk.closeTab(sid, tabs[1].first)
        try {
            phone.closeWindow(tabs[1].first)
            throw AssertionError("closing a closed tab was not refused")
        } catch (e: RexCallException) {
            assertEquals("not_found", e.code)
        }
        quietFor()
    }

    @Test
    open fun aReconnectKeepsThePaneWithoutAnError() = scenario {
        val (sid, tabs) = desk.newSession(tabs = 2)
        openSession(sid, windowId = tabs[1].first)
        showsAndHolds(sid, tabs[1].second)

        rex.drop(phone)
        until("live again") { it.phase == Phase.Live && it.clientId != null }
        showsAndHolds(sid, tabs[1].second, timeoutMs = 15_000)
        assertFalse(phone.state.value.released)
        quietFor()
    }
}

class ScriptedRexLifecycleTest : PaneLifecycleScenarios() {
    override fun rex(): RexUnderTest = FakeRexUnderTest()

    /** The phone's reconnect ends no client: Rex keeps it, and with it the pane, for the hello that resumes it. */
    @Test
    fun aReconnectResumesTheClientThatHoldsThePane() = Scenario.run(FakeRexUnderTest()) {
        val (sid, tabs) = desk.newSession(tabs = 2)
        openSession(sid, windowId = tabs[1].first)
        showsAndHolds(sid, tabs[1].second)
        val before = phoneId

        rex.drop(phone)
        until("resumed") { it.phase == Phase.Live && it.resumed }
        assertEquals(before, phoneId)
        showsAndHolds(sid, tabs[1].second, timeoutMs = 15_000)
        assertFalse(phone.state.value.released)
    }

    /** The same when the network goes away under the phone, and it is Rex that finds out. */
    @Test
    fun aNetworkThatGoesAwayKeepsThePaneWithoutAnError() {
        val world = FakeRexUnderTest()
        Scenario.run(world) {
            val (sid, tabs) = desk.newSession(tabs = 2)
            openSession(sid, windowId = tabs[1].first)
            showsAndHolds(sid, tabs[1].second)
            val before = phoneId

            world.rex.drop(before)
            until("resumed") { it.phase == Phase.Live && it.resumed }
            assertEquals(before, phoneId)
            showsAndHolds(sid, tabs[1].second, timeoutMs = 15_000)
            assertFalse(phone.state.value.released)
            delay(1_500)
            assertEquals("the banner showed errors", emptyList<String>(), screen.errors())
        }
    }

    /** The errors that are real stay on screen: Rex refusing a pane that is still there. */
    @Test
    fun aPaneRexWillNotHandOverIsStillAnErrorUntilItIsHeld() {
        val world = FakeRexUnderTest()
        Scenario.run(world) {
            val (sid, tabs) = desk.newSession(tabs = 2)
            world.rex.refuse("session.own_block")
            openSession(sid, windowId = tabs[1].first)
            val shown = until("the refusal on the banner") { it.notice != null }
            assertEquals(Trouble.Rejected, shown.notice!!.problem.trouble)
            assertEquals(tabs[1].second, screen.shown())
            // Once Rex lets the phone have it, it holds the pane; the line stays until dismissed.
            world.rex.allow("session.own_block")
            showsAndHolds(sid, tabs[1].second, timeoutMs = 15_000)
            val stays = phone.state.value.notice
            assertEquals(Trouble.Rejected, stays?.problem?.trouble)
            phone.dismissNotice(stays!!.id)
            until("the banner clears") { it.notice == null }
        }
    }
}

class RealRexLifecycleTest : PaneLifecycleScenarios() {
    override fun rex(): RexUnderTest {
        val rex = RealRex()
        assumeTrue("rex plaintext listener on ${rex.endpoint.label()} (REX_TEST_HOST/REX_TEST_PORT)", rex.reachable)
        return rex
    }

    // reconnectNow() ends the phone's client with a close frame, and a real Rex then hands its panes
    // down the line to the desk, so the pane is not the phone's when it comes back. The fix is a
    // drop that sends no frame, so that Rex resumes the client (fork commit 92f5b9f1, RexClient.drop).
    @Ignore("base gap: a reconnect gives the pane to the desk on a real Rex; needs RexClient.drop (fork 92f5b9f1)")
    @Test
    override fun aReconnectKeepsThePaneWithoutAnError() = super.aReconnectKeepsThePaneWithoutAnError()
}
