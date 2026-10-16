package net.ethanaldrich.fruitbasket.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The committed notices.json, as the Licences screen reads it (CI's checkLicences keeps it current). */
class NoticesTest {
    private val notices = Notices.parse(File("src/main/assets/licenses/notices.json").readText())

    @Test
    fun everyEntryHasItsTexts() {
        assertEquals(1, notices.schema)
        for (e in notices.entries) {
            for (id in e.texts + e.notices) assertTrue("${e.name}: text $id", id in notices.texts)
            // Data entries (CC0, public domain) carry a credit instead of a text.
            if (e.kind == "data") assertTrue(e.name, e.credit != null) else assertTrue(e.name, e.texts.isNotEmpty())
        }
    }

    @Test
    fun sectionsInOrder() {
        val sections = notices.sections()
        assertEquals(
            listOf("Fruit Basket", "Rust standard library", "Libraries", "Data", "Fonts", "Maven libraries"),
            sections.map { it.title },
        )
        // The app first, then the thirteen cores.
        assertEquals(
            listOf(
                "Fruit Basket for Android", "Cherry", "Coconut", "Crabapple", "Durian", "Fig", "Kiwi", "Kumquat",
                "Mulberry", "Olive", "Pear", "Plum", "Starfruit", "Strawberry",
            ),
            sections[0].rows.map { it.title },
        )
        assertEquals(listOf("Archivo", "IBM Plex Mono", "Silkscreen", "Source Serif 4"), sections[4].rows.map { it.title })
    }

    @Test
    fun rows() {
        val rows = notices.sections().flatMap { it.rows }.associateBy { it.key }
        val starfruit = rows.getValue("Starfruit")
        assertEquals("MIT", starfruit.licence)
        assertEquals(listOf("Version 1.0.0", "Licence: MIT"), starfruit.facts)
        assertEquals("Nintendo 64", starfruit.credit)
        assertEquals(listOf("Copyright (c) 2026 Ethan Aldrich"), starfruit.copyright)
        assertEquals(
            listOf("Version 1.0.229", "Licence: MIT OR Apache-2.0, used under MIT", "Used by every core"),
            rows.getValue("serde").facts,
        )
        assertEquals("Used by Kumquat", rows.getValue("rusty_h264-decoder").facts.last())
        assertEquals("Used by the app", rows.getValue("jni").facts.last())
        assertEquals("Used by Durian", rows.getValue("MAME Neo Geo set list").facts.last())
        // Maven modules gather by group, with every module's version.
        val compose = rows.getValue("androidx.compose.ui")
        assertTrue(compose.licence, compose.licence.startsWith("Apache-2.0 · "))
        assertTrue(compose.facts.any { it.startsWith("ui ") })
        assertEquals(1, compose.texts.size)
    }
}
