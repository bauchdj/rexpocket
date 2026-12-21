package me.leaver.rexpocket.ui

import android.content.Context
import android.text.InputType
import android.view.inputmethod.EditorInfo
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * What the pane's editor asks the keyboard for. The owner's report on pocket.212: in nvim `i` did
 * not change to insert mode. With autocorrect on, Gboard and LatinIME compose each word and the
 * editor sends a word only once the keyboard commits it, so nvim got nothing for `i`. Autocorrect is
 * off until the person turns it on, and a full-screen program gets a field every keyboard types
 * into a key at a time (Gboard composes under "no suggestions" too), whatever autocorrect says.
 *
 * No pane here: the JVM has no libghostty. What the editor finishes goes to its own queue, as it
 * does before the pane's first snapshot.
 */
@RunWith(RobolectricTestRunner::class)
class TerminalImeInputTypeTest {
    private val flushed = mutableListOf<String>()
    private lateinit var keyboard: TerminalImeView

    @Before
    fun editor() {
        keyboard = TerminalImeView(ApplicationProvider.getApplicationContext<Context>()) { flushed += it }
    }

    private fun inputType(): Int = EditorInfo().also { keyboard.onCreateInputConnection(it) }.inputType

    /** Keys: no suggestions and no corrections, so the keyboard commits each key as it is pressed. */
    private fun asksForKeys(): Boolean = inputType().let {
        it and InputType.TYPE_MASK_CLASS == InputType.TYPE_CLASS_TEXT &&
            it and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS != 0 && it and InputType.TYPE_TEXT_FLAG_AUTO_CORRECT == 0
    }

    /** A visible-password field: no keyboard composes there, Gboard included. */
    private fun asksForKeysOneAtATime(): Boolean =
        asksForKeys() && inputType() and InputType.TYPE_MASK_VARIATION == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD

    /** Text: the keyboard may compose and correct a word before it commits it. */
    private fun asksForText(): Boolean = inputType().let {
        it and InputType.TYPE_MASK_CLASS == InputType.TYPE_CLASS_TEXT &&
            it and InputType.TYPE_TEXT_FLAG_AUTO_CORRECT != 0 && it and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS == 0
    }

    @Test
    fun theKeyboardIsAskedForKeysUntilAutocorrectIsTurnedOn() {
        assertTrue(asksForKeys())
        assertFalse("a shell keeps the keyboard's other layouts", asksForKeysOneAtATime())
        keyboard.setAlternateScreen(true)
        assertTrue("a full-screen program", asksForKeysOneAtATime())
        keyboard.setAlternateScreen(false)
        assertTrue(asksForKeys())
        assertFalse("back at the shell", asksForKeysOneAtATime())
    }

    @Test
    fun withAutocorrectOnOnlyAShellGetsText() {
        keyboard.setAutocorrect(true)
        assertTrue("a shell with autocorrect on", asksForText())
        keyboard.setAlternateScreen(true)
        assertTrue("a full-screen program, autocorrect on", asksForKeysOneAtATime())
        keyboard.setKeyModifiers(true)
        keyboard.setKeyModifiers(false)
        assertTrue("a full-screen program after a latched Ctrl", asksForKeysOneAtATime())
        keyboard.setAlternateScreen(false)
        assertTrue("back at the shell", asksForText())
    }

    /** Settings › Keyboard › Key by key in full-screen programs, off: Autocorrect then applies there too. */
    @Test
    fun keyByKeyOffGivesAFullScreenProgramTheShellsField() {
        keyboard.setAutocorrect(true)
        keyboard.setAlternateScreen(true)
        assertTrue(asksForKeysOneAtATime())
        keyboard.setFullScreenKeyByKey(false)
        assertTrue("a full-screen program, key by key off, autocorrect on", asksForText())
        keyboard.setAutocorrect(false)
        assertTrue("autocorrect off: the shell's keys, its layouts kept", asksForKeys())
        assertFalse(asksForKeysOneAtATime())
        keyboard.setAutocorrect(true)
        keyboard.setFullScreenKeyByKey(true)
        assertTrue("key by key on again", asksForKeysOneAtATime())
    }

    @Test
    fun aWordBeingComposedIsSentBeforeAFullScreenProgramGetsKeys() {
        keyboard.setAutocorrect(true)
        val ic = keyboard.onCreateInputConnection(EditorInfo())
        ic.setComposingText("i", 1)
        assertEquals("a composing word is not input yet", emptyList<String>(), flushed)

        keyboard.setAlternateScreen(true)
        assertEquals(listOf("i"), flushed)
        assertEquals("the keyboard starts again with nothing before the cursor", "", ic.getTextBeforeCursor(10, 0).toString())
        assertTrue(asksForKeys())

        keyboard.setAlternateScreen(false)
        assertEquals("nothing is sent twice", listOf("i"), flushed)
    }
}
