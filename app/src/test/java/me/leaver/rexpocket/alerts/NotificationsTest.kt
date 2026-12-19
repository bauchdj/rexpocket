package me.leaver.rexpocket.alerts

import me.leaver.rexpocket.core.AlertKind
import me.leaver.rexpocket.core.ProgramRecord
import me.leaver.rexpocket.core.promptStamp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What a notification says, which kinds share a channel, and what its actions are offered for:
 * the parts of an alert that need no Android to check. The notifications themselves are posted
 * through a Context and are looked at on a device.
 */
class NotificationsTest {
    private fun record(state: String, kind: String? = null) =
        ProgramRecord(id = "", state = state, kind = kind, app = "claude", title = null, msg = null, progress = null)

    @Test
    fun theStateAloneIsTheTextWhenTheProgramSaidNothing() {
        assertEquals("Waiting for approval", alertText("Waiting for approval", null))
        assertEquals("Waiting for approval", alertText("Waiting for approval", "   "))
    }

    @Test
    fun theProgramsMessageFollowsTheStateAndIsMadePlain() {
        assertEquals("Failed: build broke", alertText("Failed", "build\u0007 \n broke"))
        // A text-direction override is how a message hides what it says.
        assertEquals("Failed: evil.txt", alertText("Failed", "\u202eevil.txt"))
    }

    @Test
    fun aDesktopNotificationIsItsTitleAndItsBody() {
        assertEquals("Build: finished in 4s", noteText("Build", "finished in 4s"))
    }

    @Test
    fun aTitleTheBodyRepeatsIsSaidOnce() {
        assertEquals("Ping", noteText("Ping", "Ping"))
    }

    @Test
    fun aNotificationWithOnlyOneOfThemIsThatOne() {
        assertEquals("finished", noteText("", "finished"))
        assertEquals("Build", noteText("Build", ""))
        assertNull(noteText("", " \u0007 "))
    }

    @Test
    fun aFailureIsNeverAskedAQuestion() {
        assertFalse(replyOffered(AlertKind.Failed, record("error")))
        assertFalse(replyOffered(AlertKind.Failed, null))
    }

    @Test
    fun aQuestionOrAnApprovalCanBeReplied() {
        assertTrue(replyOffered(AlertKind.Waiting, record("blocked", "question")))
        assertTrue(replyOffered(AlertKind.Waiting, record("blocked", "permission")))
        assertTrue(replyOffered(AlertKind.Waiting, null))
    }

    @Test
    fun aLoginIsTypedIntoTheAppAndNeverIntoANotification() {
        assertFalse(replyOffered(AlertKind.Waiting, record("blocked", "auth")))
        // A message that arrives from a pane that is at a login is no way round it.
        assertFalse(replyOffered(AlertKind.Message, record("blocked", "auth")))
        assertFalse(replyOffered(AlertKind.Done, record("blocked", "auth")))
        assertTrue(replyOffered(AlertKind.Message, record("working")))
        assertTrue(replyOffered(AlertKind.Done, record("done")))
    }

    @Test
    fun everyKindHasAChannelOfItsOwn() {
        val channels = AlertKind.entries.map(Alerts::channelOf)
        assertEquals(channels.size, channels.toSet().size)
        // What needs you is the channel the app has always had, so a person's settings for it stay.
        assertEquals("attention", Alerts.channelOf(AlertKind.Waiting))
        assertEquals("failed", Alerts.channelOf(AlertKind.Failed))
        assertEquals("done", Alerts.channelOf(AlertKind.Done))
        assertEquals("messages", Alerts.channelOf(AlertKind.Message))
    }

    @Test
    fun theSameBlockOfTwoHostsHasTwoNotifications() {
        assertNotEquals(Alerts.tagOf("laptop", "b1"), Alerts.tagOf("desktop", "b1"))
        assertEquals("laptop/b1", Alerts.tagOf("laptop", "b1"))
    }

    @Test
    fun aHostsPanesShareOneGroupWhateverTheirSession() {
        val a = Alerts.groupOf(AlertTarget("laptop", "s1", "b1"))
        val b = Alerts.groupOf(AlertTarget("laptop", "s2", "b9"))
        assertEquals(a, b)
        assertNotEquals(a, Alerts.groupOf(AlertTarget("desktop", "s1", "b1")))
    }

    @Test
    fun approveAndDenyAreOfferedForAnApprovalPromptOfAKnownAgent() {
        val permission = record("blocked", "permission")
        assertEquals(promptStamp(permission), answerStamp(AlertKind.Waiting, null, permission))
    }

    @Test
    fun noApproveAndDenyForAQuestionALoginOrAMessage() {
        assertNull(answerStamp(AlertKind.Waiting, null, record("blocked", "question")))
        assertNull(answerStamp(AlertKind.Waiting, null, record("blocked", "auth")))
        assertNull(answerStamp(AlertKind.Waiting, null, null))
        // A message the pane sent is not about the prompt.
        assertNull(answerStamp(AlertKind.Waiting, "build done", record("blocked", "permission")))
        assertNull(answerStamp(AlertKind.Failed, null, record("blocked", "permission")))
        assertNull(answerStamp(AlertKind.Done, null, record("done")))
    }
}
