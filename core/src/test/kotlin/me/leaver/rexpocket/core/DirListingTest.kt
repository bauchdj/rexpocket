package me.leaver.rexpocket.core

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The listing's reading and the shell's quoting, on their own. */
class DirListingTest {
    @Test
    fun rexsAnswerIsReadSortedAndNullEntriesAreNone() {
        val json = JSONObject(
            """{"path":"/w","home":"/root","status":"ok","entries":[{"name":"b"},{"name":"f.txt","file":true},{"name":".hid"},{"name":"lnk","symlink":true},{"name":"A dir"}],"truncated":false}""",
        )
        val l = DirListing.parse(json)
        assertEquals(listOf("A dir", "b", "lnk", ".hid", "f.txt"), l.entries.map { it.name })
        assertEquals("/w/A dir", l.child(l.entries[0]))
        assertEquals("/", l.parent)
        val missing = DirListing.parse(JSONObject("""{"path":"/x","home":"","status":"missing","entries":null,"truncated":false}"""))
        assertEquals(DirStatus.Missing, missing.status)
        assertTrue(missing.entries.isEmpty())
        assertEquals(DirStatus.Unknown, DirListing.parse(JSONObject("""{"path":"/x","status":"later"}""")).status)
    }

    @Test
    fun parents() {
        assertNull(DirListing.parentOf("/"))
        assertEquals("/", DirListing.parentOf("/usr"))
        assertEquals("/usr", DirListing.parentOf("/usr/lib/"))
    }

    /** The browser's breadcrumbs: each folder from the home (`~`) or the root down, with its path. */
    @Test
    fun breadcrumbsStartAtTheHomeOrTheRoot() {
        assertEquals(
            listOf(PathCrumb("~", "/home/me"), PathCrumb("src", "/home/me/src"), PathCrumb("my app", "/home/me/src/my app")),
            DirListing.crumbs("/home/me/src/my app/", "/home/me/"),
        )
        assertEquals(listOf(PathCrumb("~", "/home/me")), DirListing.crumbs("/home/me", "/home/me"))
        assertEquals(
            listOf(PathCrumb("/", "/"), PathCrumb("var", "/var"), PathCrumb("log", "/var/log")),
            DirListing.crumbs("/var/log", "/home/me"),
        )
        assertEquals(listOf(PathCrumb("/", "/")), DirListing.crumbs("/", ""))
        // Only a whole folder name is the home; and a path Rex gave relative stays as one crumb.
        assertEquals("/", DirListing.crumbs("/home/meg", "/home/me").first().name)
        assertEquals(listOf(PathCrumb("odd", "odd")), DirListing.crumbs("odd", ""))
        assertEquals(emptyList<PathCrumb>(), DirListing.crumbs("", "/home/me"))
    }

    @Test
    fun pathsAreQuotedOnlyWhenTheyNeedIt() {
        assertEquals("/usr/lib/x-1.2_a+b", shellPath("/usr/lib/x-1.2_a+b"))
        assertEquals("'/tmp/my notes'", shellPath("/tmp/my notes"))
        assertEquals("'/tmp/it'\\''s'", shellPath("/tmp/it's"))
        assertEquals("'/tmp/\$HOME*'", shellPath("/tmp/\$HOME*"))
        assertEquals("~", shellPath("/home/me", "/home/me"))
        assertEquals("~/src/app", shellPath("/home/me/src/app", "/home/me/"))
        assertEquals("~/'my notes'", shellPath("/home/me/my notes", "/home/me"))
        // Only a whole folder name is the home.
        assertEquals("/home/meg/x", shellPath("/home/meg/x", "/home/me"))
        assertEquals("/home/me/x", shellPath("/home/me/x", ""))
    }
}
