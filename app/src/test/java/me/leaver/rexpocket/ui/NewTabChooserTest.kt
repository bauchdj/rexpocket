package me.leaver.rexpocket.ui

import androidx.compose.runtime.saveable.SaverScope
import me.leaver.rexpocket.core.LaunchTemplate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The New tab chooser: what its rows say, how a host's templates are changed, and what survives a rotation. */
class NewTabChooserTest {
    private val api = LaunchTemplate("a", "api", "~/api", "claude")
    private val web = LaunchTemplate("b", "web", "", "npm run dev")
    private val docs = LaunchTemplate("c", "docs", "~/docs", "")

    @Test
    fun `a template row says the directory and the command`() {
        assertEquals("~/api · claude", templateSummary(api))
        assertEquals("npm run dev", templateSummary(web))
        assertEquals("~/docs", templateSummary(docs))
        assertEquals("~/api · claude", templateSummary(LaunchTemplate("x", "api", " ~/api ", " claude ")))
    }

    @Test
    fun `moving a template keeps the order of the others and stays inside the list`() {
        val list = listOf(api, web, docs)
        assertEquals(listOf(web, api, docs), movedTemplate(list, "a", 1))
        assertEquals(listOf(docs, api, web), movedTemplate(list, "c", 0))
        assertEquals(listOf(web, docs, api), movedTemplate(list, "a", Int.MAX_VALUE))
        assertEquals(listOf(docs, api, web), movedTemplate(list, "c", -4))
        assertEquals(list, movedTemplate(list, "missing", 0))
    }

    @Test
    fun `saving a template replaces the one with its id or adds it last`() {
        val list = listOf(api, web)
        val edited = api.copy(command = "claude --resume")
        assertEquals(listOf(edited, web), savedTemplate(list, edited))
        assertEquals(listOf(api, web, docs), savedTemplate(list, docs))
    }

    @Test
    fun `a host keeps no more templates than the store keeps`() {
        val full = List(LaunchTemplate.MAX_ITEMS) { LaunchTemplate("t$it", "n$it", "", "c") }
        assertEquals(full, savedTemplate(full, LaunchTemplate("extra", "extra", "", "c")))
    }

    @Test
    fun `the chooser opens on the host and session it was asked for and a rotation brings it back`() {
        val sheets = TemplateSheets()
        sheets.open("host", "session")
        sheets.edit("a", TemplateSheets.Page.Manage)
        val saved = with(TemplateSheets.Saver) { SaverScope { true }.save(sheets) }!!
        val restored = TemplateSheets.Saver.restore(saved)!!
        assertEquals("host", restored.host)
        assertEquals("session", restored.session)
        assertEquals(TemplateSheets.Page.Edit, restored.page)
        assertEquals("a", restored.template)
        assertEquals(TemplateSheets.Page.Manage, restored.back)
    }

    @Test
    fun `a chooser for a new session has no session and closing it forgets the template`() {
        val sheets = TemplateSheets()
        sheets.open("host", null)
        assertEquals(TemplateSheets.Page.Run, sheets.page)
        assertNull(sheets.session)
        sheets.template = "a"
        sheets.close()
        assertEquals(TemplateSheets.Page.None, sheets.page)
        assertNull(sheets.template)
        val restored = TemplateSheets.Saver.restore(with(TemplateSheets.Saver) { SaverScope { true }.save(sheets) }!!)!!
        assertNull(restored.session)
        assertNull(restored.template)
    }
}
