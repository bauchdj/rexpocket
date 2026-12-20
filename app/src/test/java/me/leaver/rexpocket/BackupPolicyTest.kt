package me.leaver.rexpocket

import android.app.Application
import android.content.res.XmlResourceParser
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.xmlpull.v1.XmlPullParser
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Nothing of the app goes to an Android cloud backup or to a new phone: the tailnet node keys, the
 * hosts and the Keystore-wrapped secrets stay on this one. Read from the manifests of every source
 * set and from the compiled extraction rules.
 */
@RunWith(AndroidJUnit4::class)
class BackupPolicyTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()

    /**
     * The `<application>` element of each source set's manifest, by source set. Gradle runs the
     * unit tests in the module's directory. Not the manifest named in test_config.properties: on CI
     * that one came without the application's backup attributes.
     */
    private fun applications(src: File = File("src")): Map<String, org.w3c.dom.Element> {
        val sets = src.listFiles().orEmpty().filter { File(it, "AndroidManifest.xml").isFile }
        assertTrue("no manifests under ${src.absolutePath}", sets.any { it.name == "main" })
        return sets.mapNotNull { set ->
            val document = parse(File(set, "AndroidManifest.xml"))
            (document.getElementsByTagName("application").item(0) as? org.w3c.dom.Element)?.let { set.name to it }
        }.toMap()
    }

    private fun parse(file: File) =
        DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(file)

    /** Backup and transfer off in the main manifest, and no build type or flavour sets them otherwise. */
    private fun assertTurnsBackupOff(sets: Map<String, org.w3c.dom.Element>) {
        val main = sets.getValue("main")
        assertEquals("false", main.getAttributeNS(ANDROID, "allowBackup"))
        assertEquals("false", main.getAttributeNS(ANDROID, "fullBackupContent"))
        assertEquals("@xml/data_extraction_rules", main.getAttributeNS(ANDROID, "dataExtractionRules"))
        for ((set, application) in sets - "main") {
            for (attribute in listOf("allowBackup", "fullBackupContent", "dataExtractionRules")) {
                assertFalse("$set sets $attribute", application.hasAttributeNS(ANDROID, attribute))
            }
        }
    }

    /** Android 12 and up copy to a new phone even with backup off: the rules leave out every domain, for both. */
    private fun assertLeavesOutEverything(sections: Map<String, List<String>>) {
        assertEquals(setOf("cloud-backup", "device-transfer"), sections.keys)
        for ((section, rules) in sections) {
            assertEquals("$section includes something", emptyList<String>(), rules.filter { it.startsWith("include") })
            assertEquals("$section does not leave out everything", EVERYTHING, rules.toSet())
        }
    }

    @Test
    fun theManifestTurnsBackupOff() {
        assertTurnsBackupOff(applications())
    }

    @Test
    fun theExtractionRulesLeaveOutEveryDomain() {
        assertLeavesOutEverything(readRules(app.resources.getXml(R.xml.data_extraction_rules)))
    }

    /** No full-backup rules file to point the manifest at: a partial list there would let the rest through. */
    @Test
    fun thereIsNoFullBackupRulesFile() {
        assertEquals(0, app.resources.getIdentifier("backup_rules", "xml", app.packageName))
    }

    /**
     * The Netbird add-on is its own app and holds the node's credentials (files/netbird): the same
     * policy, read from its sources, as this module's tests cannot load its resources.
     */
    @Test
    fun theAddOnTurnsBackupAndTransferOffToo() {
        val src = File("../netbirdaddon/src")
        assertTurnsBackupOff(applications(src))
        val rules = parse(File(src, "main/res/xml/data_extraction_rules.xml")).documentElement
        val sections = LinkedHashMap<String, List<String>>()
        for (section in rules.childElements()) {
            sections[section.tagName] = section.childElements().map {
                "${it.tagName} ${it.getAttribute("domain")} ${it.getAttribute("path")}"
            }
        }
        assertLeavesOutEverything(sections)
        assertFalse("the add-on has a full-backup rules file", File(src, "main/res/xml/backup_rules.xml").exists())
    }

    private fun org.w3c.dom.Element.childElements(): List<org.w3c.dom.Element> =
        (0 until childNodes.length).mapNotNull { childNodes.item(it) as? org.w3c.dom.Element }

    /** Each section of the rules, with its rules as `exclude <domain> <path>` or `include <domain> <path>`. */
    private fun readRules(parser: XmlResourceParser): Map<String, List<String>> {
        val sections = LinkedHashMap<String, MutableList<String>>()
        var section: MutableList<String>? = null
        try {
            while (parser.next() != XmlPullParser.END_DOCUMENT) {
                if (parser.eventType != XmlPullParser.START_TAG) continue
                when (val tag = parser.name) {
                    "cloud-backup", "device-transfer" -> section = ArrayList<String>().also { sections[tag] = it }
                    "include", "exclude" ->
                        section!!.add("$tag ${parser.getAttributeValue(null, "domain")} ${parser.getAttributeValue(null, "path")}")
                }
            }
        } finally {
            parser.close()
        }
        return sections
    }

    private companion object {
        const val ANDROID = "http://schemas.android.com/apk/res/android"

        val EVERYTHING = listOf("root", "file", "database", "sharedpref", "external").map { "exclude $it ." }.toSet()
    }
}
