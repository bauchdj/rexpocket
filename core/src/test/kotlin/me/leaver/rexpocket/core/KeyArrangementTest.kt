package me.leaver.rexpocket.core

import me.leaver.rexpocket.core.BarKey.Alt
import me.leaver.rexpocket.core.BarKey.Arrows
import me.leaver.rexpocket.core.BarKey.Attach
import me.leaver.rexpocket.core.BarKey.CommandPalette
import me.leaver.rexpocket.core.BarKey.ComposeInput
import me.leaver.rexpocket.core.BarKey.Ctrl
import me.leaver.rexpocket.core.BarKey.CtrlC
import me.leaver.rexpocket.core.BarKey.Enter
import me.leaver.rexpocket.core.BarKey.Escape
import me.leaver.rexpocket.core.BarKey.Keyboard
import me.leaver.rexpocket.core.BarKey.Paste
import me.leaver.rexpocket.core.BarKey.ResizeOnKeyboard
import me.leaver.rexpocket.core.BarKey.Shift
import me.leaver.rexpocket.core.BarKey.Slash
import me.leaver.rexpocket.core.BarKey.Tab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyArrangementTest {
    private val default = KeyArrangement()
    private val fn = BarKey.Fn
    private val f10 = BarKey.Desk(DeskKey.F10)
    private val home = BarKey.Desk(DeskKey.Home)
    private val symbols = "-|~".map { BarKey.Typed(it) }

    /** A stored arrangement read back, as the store reads it: each pill's list, the groups. */
    private fun KeyArrangement.roundTrip(): KeyArrangement {
        val panels = groups.associate { it.id to storedGroupKeys(it.id) }
        val names = groups.associate { it.id to it.name }
        return KeyArrangement.fromStored(
            storedOrder(), storedHidden(), storedGroups(), panels::get, names::get,
            left = storedPill(Pill.Left), keys = storedPill(Pill.Keys), rest = storedPill(Pill.Rest),
        )
    }

    /** Every key a bar has had by default, named as hidden: a stored bar that puts none of them back. */
    private val allHidden = KeyArrangement.BAR_KEYS_SO_FAR.joinToString(",") { it.pref }

    @Test
    fun theDefaultIsTodaysBarAndTodaysFnPanel() {
        assertEquals(listOf(CommandPalette, ComposeInput), default.shown(Pill.Left))
        assertEquals(listOf(Escape, CtrlC, Tab, Enter, Ctrl, fn, Paste, Attach, Slash) + symbols, default.shown(Pill.Keys))
        assertEquals(listOf(Arrows, Keyboard, ResizeOnKeyboard), default.shown(Pill.Rest))
        val panel = default.group(BarKey.FN_GROUP)!!
        assertEquals("Fn", panel.name)
        assertEquals(
            DeskKey.entries.map { BarKey.Desk(it) } + listOf('|', '~', '`', '\\').map { BarKey.Typed(it) } + Slash +
                listOf('-', '_').map { BarKey.Typed(it) },
            panel.keys,
        )
        assertFalse(default.isShown(Shift))
        assertFalse(default.isShown(Alt))
    }

    @Test
    fun everyKeyHasAStoredNameThatReadsBack() {
        val all = BarKey.catalogue + listOf(fn, BarKey.Group("c1"), BarKey.Group("htop"))
        assertEquals("names are unique", all.size, all.map { it.pref }.toSet().size)
        for (key in all) assertEquals(key.pref, key, BarKey.fromPref(key.pref))
        // The names an earlier version stored mean the same keys.
        assertEquals(fn, BarKey.fromPref("fn"))
        assertEquals(CtrlC, BarKey.fromPref("ctrl_c"))
        assertEquals(BarKey.Chord('d'), BarKey.fromPref("ctrl_d"))
        assertEquals(Slash, BarKey.fromPref("char_2f"))
        assertNull(BarKey.fromPref("char_41")) // a capital: Shift makes it
        assertNull(BarKey.fromPref("group_Bad,id"))
        assertNull(BarKey.fromPref("warp"))
        assertTrue(BarKey.catalogue.none { it == BarKey.Chord('c') })
    }

    @Test
    fun anFnKeyAddedToThePillGoesAtTheEndAndCanBePlacedAnywhereAndRemoved() {
        val added = default.add(f10, Pill.Keys)
        assertEquals(default.keys + f10, added.keys)
        assertEquals("Fn keeps its own", default.groups, added.groups)
        assertEquals(added, added.add(f10, Pill.Keys))
        val placed = added.moveTo(f10, 2)
        assertEquals(listOf(Escape, CtrlC, f10, Tab), placed.keys.take(4))
        assertEquals(listOf(Escape, CtrlC, Tab, f10), placed.move(f10, 1).keys.take(4))
        assertEquals(f10, placed.move(f10, -100).keys.first())
        assertEquals(f10, placed.move(f10, 100).keys.last())
        assertEquals(default.keys, placed.remove(f10).keys)
        assertTrue(placed.isShown(f10))
    }

    @Test
    fun anyKeyGoesOnAnyPillAndOnOneOnly() {
        // The palette to the key pill, an Fn key and the keyboard key to the left pill.
        val a = default.add(CommandPalette, Pill.Keys).add(f10, Pill.Left).add(Keyboard, Pill.Left)
        assertEquals(listOf(ComposeInput, f10, Keyboard), a.left)
        assertEquals(default.keys + CommandPalette, a.keys)
        assertEquals(listOf(Arrows, ResizeOnKeyboard), a.rest)
        assertEquals(Pill.Keys, a.pillOf(CommandPalette))
        assertNull(a.pillOf(Shift))
        assertEquals(a, a.add(f10, Pill.Left))
        for (key in a.left + a.keys + a.rest) assertEquals(key.pref, 1, Pill.entries.count { key in a.order(it) })
        // A group key may sit on any pill, as long as its group is there.
        val fnRight = a.add(fn, Pill.Rest)
        assertEquals(listOf(Arrows, ResizeOnKeyboard, fn), fnRight.rest)
        assertFalse(fn in fnRight.keys)
        assertTrue(fnRight.isShown(home))
        assertEquals(default, default.add(BarKey.Group("nope"), Pill.Left))
        // A move stays within the pill.
        assertEquals(listOf(Keyboard, Arrows, ResizeOnKeyboard), default.move(Arrows, 1).rest)
        assertEquals(listOf(ComposeInput, CommandPalette), default.move(CommandPalette, 1).left)
        assertEquals(default.keys, default.move(Arrows, -5).keys)
        // A group takes every key but the group keys.
        assertEquals(default, default.addToGroup(BarKey.FN_GROUP, fn))
        val screen = listOf(Keyboard, ComposeInput, Arrows, BarKey.FullScreen)
        assertEquals(screen, screen.fold(default) { s, k -> s.addToGroup(BarKey.FN_GROUP, k) }.group(BarKey.FN_GROUP)!!.keys.takeLast(4))
        assertTrue(default.fits(Arrows, null) && default.fits(CommandPalette, null) && default.fits(f10, null))
        assertFalse(default.fits(BarKey.Group("nope"), null))
        assertFalse(default.fits(fn, BarKey.FN_GROUP))
        // Every pill's Add keys offers every key there is; a panel's, all but the group keys.
        assertEquals((BarKey.catalogue + fn).toSet(), default.catalogue().toSet())
        assertEquals(BarKey.catalogue, default.catalogue(BarKey.FN_GROUP))
    }

    @Test
    fun keysComeOffButTheKeyboardKeyStays() {
        assertEquals(default, default.remove(Keyboard))
        val bare = (default.left + default.keys + default.rest).fold(default) { s, k -> s.remove(k) }
        assertEquals(emptyList<BarKey>(), bare.shown(Pill.Left))
        assertEquals(emptyList<BarKey>(), bare.shown(Pill.Keys))
        assertEquals(listOf(Keyboard), bare.shown(Pill.Rest))
        assertEquals(listOf(Keyboard), bare.roundTrip().rest)
        assertEquals(emptyList<BarKey>(), bare.roundTrip().left)
        assertEquals(emptyList<BarKey>(), bare.roundTrip().keys)
    }

    @Test
    fun theKeyboardKeyMovesToAnyPillAndStaysOnOne() {
        val a = default.add(Keyboard, Pill.Keys).moveTo(Keyboard, 0)
        assertEquals(Keyboard, a.keys.first())
        assertEquals(listOf(Arrows, ResizeOnKeyboard), a.rest)
        assertEquals(a, a.remove(Keyboard))
        assertEquals(a, a.roundTrip())
        // Stored on no pill (a file edited by hand), it comes back on the right pill.
        val lost = KeyArrangement.fromStored(null, allHidden, left = "", keys = "escape", rest = "")
        assertEquals(listOf(Keyboard), lost.rest)
        assertEquals(listOf(Escape), lost.keys)
    }

    /** In a group's panel, Fn's or a group of the person's, the keyboard key comes and goes as any key does; the pill keeps its own. */
    @Test
    fun theKeyboardKeyComesOffAGroupButNotOffThePills() {
        assertTrue(Keyboard.staysOnPill)
        assertTrue(Keyboard.inGroups)
        val custom = default.addGroup("Git")
        val id = custom.groups.last().id
        for (group in listOf(BarKey.FN_GROUP, id)) {
            val with = custom.addToGroup(group, Keyboard)
            assertTrue(group, Keyboard in with.group(group)!!.keys)
            assertEquals(with, with.roundTrip())
            val without = with.removeFromGroup(group, Keyboard)
            assertFalse(group, Keyboard in without.group(group)!!.keys)
            assertEquals(group, Pill.Rest, without.pillOf(Keyboard))
            assertEquals(group, without, without.remove(Keyboard))
        }
    }

    @Test
    fun anEmptyLeftPillWithThePaletteInTheMiddleReadsBack() {
        val a = default.add(CommandPalette, Pill.Keys).moveTo(CommandPalette, 3).remove(ComposeInput)
        assertEquals(emptyList<BarKey>(), a.shown(Pill.Left))
        assertEquals(listOf(Escape, CtrlC, Tab, CommandPalette, Enter), a.keys.take(5))
        assertEquals("", a.storedPill(Pill.Left))
        assertEquals(a, a.roundTrip())
        assertTrue(a.isShown(CommandPalette))
    }

    @Test
    fun eachPillsListIsTheBarAsStored() {
        // A key named on two pills keeps the first; the keys a pill lists are not put back where
        // an older build kept them, nor are the ones hidden.
        val a = KeyArrangement.fromStored(null, allHidden, left = "escape,keyboard", keys = "escape,tab,warp", rest = "command_palette")
        assertEquals(listOf(Escape, Keyboard), a.left)
        assertEquals(listOf(Tab, BarKey.Unknown("warp")), a.keys)
        assertEquals(listOf(CommandPalette), a.rest)
        // A default key no list holds and the hidden list does not name came since: it goes back in its place.
        assertEquals(listOf(Escape, Keyboard), KeyArrangement.fromStored(null, allHidden.replace("shift,", ""), left = "escape,keyboard", keys = "", rest = "").left)
        assertTrue(KeyArrangement.fromStored(null, allHidden.replace("shift,", ""), left = "escape,keyboard", keys = "", rest = "").keys == listOf(Shift))
    }

    /** What pocket.212 stored: one order of every pill's keys, the left pill's first. */
    @Test
    fun a212BarComesBackOnTheSamePills() {
        val order = "compose_input,escape,ctrl_c,tab,enter,ctrl,fn,paste,attach,insert_path,slash,char_2d,arrows,keyboard,resize_on_keyboard,full_screen"
        val a = KeyArrangement.fromStored(order, "command_palette,shift,alt")
        assertEquals(listOf(ComposeInput), a.left)
        assertEquals(listOf(Escape, CtrlC, Tab, Enter, Ctrl, fn, Paste, Attach, BarKey.InsertPath, Slash, BarKey.Typed('-')), a.keys)
        assertEquals(listOf(Arrows, Keyboard, ResizeOnKeyboard, BarKey.FullScreen), a.rest)
        assertEquals(a, a.roundTrip())
        // What it writes for pocket.212 to read is the order it stored.
        assertEquals(order, a.storedOrder())
    }

    @Test
    fun theFnPanelIsArrangedLikeAPill() {
        val g = BarKey.FN_GROUP
        val a = default.removeFromGroup(g, BarKey.Desk(DeskKey.F1)).moveInGroup(g, f10, -100).addToGroup(g, Escape)
        val keys = a.group(g)!!.keys
        assertEquals(f10, keys.first())
        assertEquals(Escape, keys.last())
        assertFalse(BarKey.Desk(DeskKey.F1) in keys)
        assertEquals(a, a.addToGroup(g, Escape))
        assertEquals(2, a.moveInGroupTo(g, Escape, 2).group(g)!!.keys.indexOf(Escape))
        // A key in a group whose key is on the bar is reachable; take the group's key off and it is not.
        assertTrue(a.isShown(Escape) && a.isShown(home))
        assertFalse(a.remove(fn).isShown(home))
        assertFalse(a.remove(Escape).remove(fn).isShown(Escape))
        // Shift on the panel can be reached, so it is not let go.
        assertTrue(default.addToGroup(g, Shift).isShown(Shift))
    }

    @Test
    fun anEmptyGroupDrawsNoKey() {
        val empty = DeskKey.entries.map { BarKey.Desk(it) }.fold(default) { s, k -> s.removeFromGroup(BarKey.FN_GROUP, k) }
            .let { s -> s.group(BarKey.FN_GROUP)!!.keys.fold(s) { t, k -> t.removeFromGroup(BarKey.FN_GROUP, k) } }
        assertTrue(empty.has(fn))
        assertFalse(fn in empty.shown(Pill.Keys))
        assertTrue(fn in empty.addToGroup(BarKey.FN_GROUP, home).shown(Pill.Keys))
    }

    @Test
    fun groupsAreMadeFromPresetsOrFromNothingRenamedAndDeleted() {
        val htop = default.addPreset(KeyPreset.Htop)
        val key = BarKey.Group("htop")
        assertEquals("after the last group key", listOf(Escape, CtrlC, Tab, Enter, Ctrl, fn, key, Paste), htop.keys.take(8))
        assertEquals(KeyPreset.Htop.keys(), htop.group("htop")!!.keys)
        assertTrue(BarKey.Typed('q') in htop.group("htop")!!.keys && BarKey.Typed(' ') in htop.group("htop")!!.keys)
        assertEquals("a preset made twice is one group", htop, htop.addPreset(KeyPreset.Htop))

        val git = htop.addGroup("  Git   stuff and more ")
        val made = git.group("c1")!!
        assertEquals("Git stuf", made.name)
        assertEquals(emptyList<BarKey>(), made.keys)
        assertEquals(BarKey.Group("c1"), git.keys[7])
        assertEquals(git, git.addGroup("   "))
        assertEquals("c2", git.newGroupId())

        val renamed = git.renameGroup("htop", "top")
        assertEquals("top", renamed.group("htop")!!.name)
        assertEquals(renamed, renamed.renameGroup("htop", " "))

        val gone = renamed.deleteGroup("htop")
        assertNull(gone.group("htop"))
        assertFalse(key in gone.keys)
        // Listed in the bar's order, those off the bar after.
        assertEquals(listOf("fn", "htop", "c1"), git.groupsInOrder().map { it.id })
        assertEquals(listOf("htop", "c1", "fn"), git.remove(fn).groupsInOrder().map { it.id })
        // A deleted Fn comes back from its preset with today's keys.
        assertEquals(default.group("fn"), default.deleteGroup("fn").addPreset(KeyPreset.Fn).group("fn"))
    }

    @Test
    fun thereAreAtMostEightGroups() {
        var a = default
        repeat(20) { a = a.addGroup("g$it") }
        assertEquals(KeyArrangement.MAX_GROUPS, a.groups.size)
        assertFalse(a.canAddGroup)
        assertEquals(a, a.addPreset(KeyPreset.Vim))
        assertEquals(KeyArrangement.MAX_GROUPS, a.roundTrip().groups.size)
    }

    @Test
    fun everyArrangementReadsBack() {
        val a = default.add(f10, Pill.Keys).moveTo(f10, 1).remove(Tab).add(Alt, Pill.Keys).move(ResizeOnKeyboard, -2).remove(CommandPalette)
            .add(Keyboard, Pill.Left).add(BarKey.Typed('~'), Pill.Rest)
            .remove(BarKey.Typed('|')).addPreset(KeyPreset.Vim).addGroup("日本語キーグループ").addToGroup("c1", BarKey.Chord('z'))
            .renameGroup("fn", "More").removeFromGroup("fn", home)
        assertEquals(a, a.roundTrip())
        assertEquals(default, default.roundTrip())
    }

    @Test
    fun withNothingStoredTheOldSettingsDecideWhatShows() {
        assertEquals(default, KeyArrangement.fromStored(null, null))
        val old = KeyArrangement.fromStored(null, null, legacyShift = true, legacyAlt = false, legacyCtrlCHidden = true)
        assertEquals(listOf(Escape, Tab, Enter, Ctrl, Shift, fn, Paste, Attach, Slash) + symbols, old.keys)
        assertEquals(default.groups, old.groups)
        assertEquals(default.left, old.left)
        assertEquals(default.rest, old.rest)
    }

    @Test
    fun anOlderArrangementGivesTheSameBar() {
        // Stored by an older version: every one of its keys in the order, the hidden ones named.
        val stored = KeyArrangement.fromStored(
            "slash,escape,ctrl_c,tab,enter,ctrl,shift,alt,fn,paste,attach,full_screen,keyboard,arrows",
            "tab,alt",
        )
        // Full screen, a key of the right pill, stays where it was stored; a key it lacks (resize) goes in once, after the key before it.
        assertEquals(listOf(Slash, Escape, CtrlC, Enter, Ctrl, Shift, fn, Paste, Attach), stored.shown(Pill.Keys))
        assertEquals(default.left, stored.left)
        assertEquals(listOf(BarKey.FullScreen, Keyboard, ResizeOnKeyboard, Arrows), stored.rest)
        assertEquals("Fn as it was", default.groups, stored.groups)
        // Fn hidden then: off the bar, its panel kept.
        val noFn = KeyArrangement.fromStored(default.storedOrder() + ",shift,alt", "shift,alt,fn")
        assertFalse(noFn.has(fn))
        assertEquals(default.groups, noFn.groups)
        // Nothing hidden: Shift and Alt on, though the old switches said no.
        assertTrue(KeyArrangement.fromStored("escape,ctrl_c,tab,enter,ctrl,fn,paste,attach,slash", "").has(Shift))
    }

    /**
     * The left pill's keys and the resize key came with the arrangement. A bar stored before them
     * gains them once, in their pill; taken off, they are stored as off and stay off. The `- | ~`
     * keys are only the default of a bar with nothing stored: one stored without them keeps none.
     */
    @Test
    fun theKeysThatCameLaterReachEveryBarOnceAndStayOffWhenTakenOff() {
        val before = "escape,ctrl_c,tab,enter,ctrl,shift,alt,fn,paste,attach,insert_path,slash,arrows,keyboard,full_screen"
        val a = KeyArrangement.fromStored(before, "shift,alt")
        assertEquals(default.left, a.left)
        assertEquals(listOf(Escape, CtrlC, Tab, Enter, Ctrl, fn, Paste, Attach, BarKey.InsertPath, Slash), a.keys)
        assertEquals(listOf(Arrows, Keyboard, ResizeOnKeyboard, BarKey.FullScreen), a.rest)
        // Customised: the resize key moved first and the left pill's compose key put away.
        val off = default.remove(ComposeInput).move(ResizeOnKeyboard, -2)
        assertTrue("compose_input" in off.storedHidden().split(','))
        assertEquals(off, off.roundTrip())
        assertFalse(off.roundTrip().has(ComposeInput))
        val noSymbol = default.remove(BarKey.Typed('~'))
        assertFalse(noSymbol.roundTrip().has(BarKey.Typed('~')))
        assertTrue(BarKey.Typed('~') in default.catalogue())
    }

    @Test
    fun anOlderBuildReadsTheBarItKnows() {
        // What an older version's reader makes of this version's stored keys: it drops the names it
        // does not know and puts back any of its keys that neither list names. Each of them is named.
        val a = default.add(f10, Pill.Keys).remove(Escape).addPreset(KeyPreset.Htop)
        val order = a.storedOrder().split(',')
        val hidden = a.storedHidden().split(',')
        for (key in KeyArrangement.BAR_KEYS_SO_FAR) assertTrue(key.pref, key.pref in order || key.pref in hidden)
        assertFalse("escape" in order)
        assertTrue("escape" in hidden)
    }

    @Test
    fun unknownKeysAreKeptAndMissingOnesComeBackInTheirPlace() {
        // A key from a later build, a duplicate, a key stored in the wrong pill; Ctrl and Attach
        // missing, as from an older build.
        val a = KeyArrangement.fromStored("slash,escape,warp,escape,ctrl_c,tab,keyboard,enter,shift,alt,fn,paste,arrows", "warp,keyboard,tab")
        assertEquals(listOf(Slash, Escape, BarKey.Unknown("warp"), CtrlC, Enter, Ctrl, Shift, Alt, fn, Paste, Attach), a.keys)
        assertEquals(listOf(Slash, Escape, CtrlC, Enter, Ctrl, Shift, Alt, fn, Paste, Attach), a.shown(Pill.Keys))
        assertEquals("the keyboard key cannot be hidden", listOf(Keyboard, ResizeOnKeyboard, Arrows), a.rest)
        assertEquals(Escape, KeyArrangement.fromStored("tab,ctrl_c", "").keys.first())
        // A group key whose group is gone, a group from a later build's ids, group keys in a group
        // (the only keys a group does not take: the keyboard key may go in one).
        val b = KeyArrangement.fromStored(
            "escape,group_gone,fn,group_c1", "", "fn,c1,BAD,c1",
            groupKeys = mapOf("fn" to "f10,fn,keyboard,group_c1,warp,f10", "c1" to null)::get,
            groupName = mapOf("c1" to "   ")::get,
        )
        assertEquals(listOf("fn", "c1"), b.groups.map { it.id })
        assertEquals(listOf(f10, Keyboard, BarKey.Unknown("warp")), b.group("fn")!!.keys)
        assertEquals("only the keys this build knows are listed", listOf(f10, Keyboard), b.group("fn")!!.shown)
        assertEquals("c1", b.group("c1")!!.name)
        assertFalse(BarKey.Group("gone") in b.keys)
        assertTrue(BarKey.Group("c1") in b.keys)
        // Groups stored without Fn: its key goes.
        assertFalse(KeyArrangement.fromStored(default.storedOrder(), "", "htop").has(fn))
        // A preset stored without its keys has the preset's.
        assertEquals(KeyPreset.Tmux.keys(), KeyArrangement.fromStored(null, null, "tmux").group("tmux")!!.keys)
    }

    /**
     * What the fork's build stored: Insert path and Full screen, which this build draws, and the
     * prompt composer and quick replies, which it does not have. The owner's bar must come back from
     * an upgrade as it was, and the names this build cannot draw must survive its own writes.
     */
    private val forkStored = "escape,ctrl_c,tab,enter,ctrl,fn,paste,attach,insert_path,compose,quick_replies,slash,arrows,keyboard,full_screen"

    @Test
    fun insertPathAndFullScreenAreKeysOfTheirOwn() {
        assertEquals(BarKey.InsertPath, BarKey.fromPref("insert_path"))
        assertEquals(BarKey.FullScreen, BarKey.fromPref("full_screen"))
        assertTrue(BarKey.InsertPath.inGroups)
        assertTrue(BarKey.FullScreen.inGroups)
        assertTrue(BarKey.InsertPath in default.catalogue())
        assertTrue(BarKey.FullScreen in default.catalogue())
        val a = KeyArrangement.fromStored(forkStored, "shift,alt")
        assertTrue(a.has(BarKey.InsertPath))
        assertTrue(a.has(BarKey.FullScreen))
        assertTrue(BarKey.InsertPath in a.shown(Pill.Keys))
        assertEquals(listOf(Arrows, Keyboard, ResizeOnKeyboard, BarKey.FullScreen), a.shown(Pill.Rest))
        assertEquals(a, a.roundTrip())
        // Added by the person to a bar without them, they are stored and come back.
        val added = default.add(BarKey.InsertPath, Pill.Keys).add(BarKey.FullScreen, Pill.Rest)
        assertEquals(added, added.roundTrip())
        assertEquals(default, added.remove(BarKey.InsertPath).remove(BarKey.FullScreen).roundTrip())
    }

    @Test
    fun namesThisBuildDoesNotKnowStayWhereTheyWereStoredAndAreNotDrawn() {
        assertNull(BarKey.fromPref("compose"))
        assertEquals(BarKey.Unknown("compose"), BarKey.fromStored(" compose "))
        assertNull(BarKey.fromStored("  "))
        val a = KeyArrangement.fromStored(forkStored, "shift,alt")
        val compose = BarKey.Unknown("compose")
        val replies = BarKey.Unknown("quick_replies")
        assertEquals(
            listOf(Escape, CtrlC, Tab, Enter, Ctrl, fn, Paste, Attach, BarKey.InsertPath, compose, replies, Slash),
            a.keys,
        )
        assertEquals(listOf(Escape, CtrlC, Tab, Enter, Ctrl, fn, Paste, Attach, BarKey.InsertPath, Slash), a.shown(Pill.Keys))
        assertEquals("settings list what the bar draws", a.shown(Pill.Keys), a.listed(Pill.Keys))
        assertFalse(a.isShown(compose))
        // Written back, every stored name is there, in the order it was stored.
        val written = a.roundTrip().storedOrder().split(',')
        assertEquals(forkStored.split(','), written.filter { it in forkStored.split(',') })
        assertEquals(a, a.roundTrip())
        assertEquals(a.storedOrder(), a.roundTrip().storedOrder())
        // A hidden list names only the keys a bar has by default: an unknown name in it is not a key.
        assertEquals(default.keys, KeyArrangement.fromStored(default.storedOrder(), "shift,alt,compose,warp").keys)
    }

    @Test
    fun arrangingKeysLeavesTheUnknownOnesAtTheirPlaces() {
        val compose = BarKey.Unknown("compose")
        val a = KeyArrangement(keys = listOf(Escape, compose, Tab, Enter))
        // The person sees Escape, Tab, Enter: one place down is past Tab, and the stored name stays at its index.
        assertEquals(listOf(Tab, compose, Escape, Enter), a.move(Escape, 1).keys)
        assertEquals(listOf(Tab, compose, Enter, Escape), a.moveTo(Escape, 9).keys)
        assertEquals(listOf(Escape, compose, Tab, Enter), a.move(Escape, -1).keys)
        assertEquals(listOf(Enter, compose, Escape, Tab), a.moveTo(Enter, 0).keys)
        assertEquals(listOf(Escape, compose, Enter), a.remove(Tab).keys)
        assertEquals(listOf(Escape, compose, Tab, Enter, Slash), a.add(Slash, Pill.Keys).keys)
        // A group's panel the same: stored, not listed, kept through moves.
        val g = KeyArrangement(groups = listOf(KeyGroup("c1", "C", listOf(home, compose, f10)))).moveInGroup("c1", home, 1)
        assertEquals(listOf(f10, compose, home), g.group("c1")!!.keys)
        assertEquals(listOf(f10, home), g.group("c1")!!.shown)
        assertEquals("f10,compose,home", g.storedGroupKeys("c1"))
    }

    @Test
    fun resetIsTheDefault() {
        val a = default.move(Ctrl, -4).remove(Escape).addPreset(KeyPreset.Tmux)
        assertEquals(default, KeyArrangement())
        assertTrue(a != KeyArrangement())
    }

    @Test
    fun presetsHoldOnlyKeysAGroupTakes() {
        for (p in KeyPreset.entries) {
            val keys = p.keys()
            assertTrue(p.name, keys.all { it.inGroups && BarKey.fromPref(it.pref) == it })
            assertEquals(p.name, keys.size, keys.toSet().size)
        }
    }
}
