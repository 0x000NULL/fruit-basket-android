package net.ethanaldrich.fruitbasket.storage

import net.ethanaldrich.fruitbasket.core.Fruit
import net.ethanaldrich.fruitbasket.core.KumquatProbe
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Kumquat's storage (UI-SPEC 20): import through the probe (a fake here: a file is a PSP game
 * when its bytes start with "PSP", encrypted with "PSPX"), the probe cache, and the memory stick.
 */
class KumquatStorageTest {
    private lateinit var root: File
    private lateinit var store: GameStore
    private var probes = 0

    private fun fakeProbe(f: File): KumquatProbe? {
        probes++
        val text = f.readBytes().decodeToString()
        if (!text.startsWith("PSP")) return null
        // "PSP<id>|<title>"
        val (id, title) = text.removePrefix("PSPX").removePrefix("PSP").split('|', limit = 2).let { it[0] to it.getOrElse(1) { "" } }
        return KumquatProbe(id, title, text.startsWith("PSPX"))
    }

    @Before
    fun setUp() {
        root = Files.createTempDirectory("KumquatStorageTest").toFile()
        store = GameStore(File(root, "games"), ::fakeProbe)
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    private fun picked(name: String, text: String) = PickedFile(name) { text.toByteArray().inputStream() }

    private fun zip(vararg items: Pair<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            for ((name, data) in items) {
                z.putNextEntry(ZipEntry(name))
                z.write(data)
                z.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun kumquatGames() = store.games.filter { it.fruit == Fruit.KUMQUAT }.map { it.file.name }.toSet()

    @Test
    fun pspFilesGoThroughTheProbe() {
        val r = store.importFiles(
            listOf(
                picked("Lumines.iso", "PSPulus10002|Lumines"),
                picked("Game.cso", "PSPucus98711|Patapon"),
                picked("demo.elf", "PSPpsp-0011223344556677|"),
                picked("junk.cso", "nope"),
                picked("junk.pbp", "nope"),
                picked("junk.chd", "nope"),
            ),
        )
        assertEquals(setOf("Lumines.iso", "Game.cso", "demo.elf"), kumquatGames())
        assertTrue(r.skipped.contains("junk.cso: not a PSP game"))
        assertTrue(r.skipped.contains("junk.pbp: not a PSP game"))
        assertTrue(r.skipped.contains("junk.chd: not a PSP disc"))
        // No temp files left behind.
        assertEquals(emptyList<String>(), store.gamesFolder(Fruit.KUMQUAT).list()!!.filter { it.startsWith(".") })
    }

    /** A lone .iso the probe refuses stays Fig's: its own folder (UI-SPEC 14). */
    @Test
    fun aRefusedIsoIsFigs() {
        val r = store.importFiles(listOf(picked("Crash.iso", "a PS1 disc")))
        assertEquals(listOf("Crash"), r.imported)
        assertTrue(File(store.gamesFolder(Fruit.FIG), "Crash/Crash.iso").isFile)
        assertTrue(kumquatGames().isEmpty())
    }

    @Test
    fun ebootTakesItsTitle() {
        val r = store.importFiles(
            listOf(
                picked("EBOOT.PBP", "PSPpsp-1|Cave Story: Remix?"),
                picked("eboot.pbp", "PSPpsp-2|"),
            ),
        )
        assertEquals(setOf("Cave Story  Remix.pbp", "EBOOT.pbp"), r.imported.toSet())
        assertEquals("Cave Story  Remix.pbp", pspFileName("EBOOT.PBP", "Cave Story: Remix?"))
        assertEquals("game.pbp", pspFileName("game.pbp", "Title"))
        assertEquals("A B.pbp", pspFileName("Eboot.Pbp", "A/B"))
    }

    @Test
    fun anEncryptedGameIsKeptWithANote() {
        val r = store.importFiles(listOf(picked("Retail.iso", "PSPXulus10041|Retail")))
        assertEquals(listOf("Retail.iso"), r.imported)
        assertEquals(listOf("Retail.iso: encrypted, can't be played"), r.notes)
        val game = store.games.single { it.fruit == Fruit.KUMQUAT }
        assertTrue(store.kumquatInfo(game)!!.encrypted)
    }

    @Test
    fun aZipWithOneImageUnpacksIntoKumquat() {
        val r = store.importFiles(listOf(PickedFile("Patapon.zip") { zip("Patapon/Patapon.cso" to "PSPucus98711|Patapon".toByteArray()).inputStream() }))
        assertEquals(listOf("Patapon.cso"), r.imported)
        assertEquals(setOf("Patapon.cso"), kumquatGames())
    }

    /** The probe runs once per file; a changed file is probed again. */
    @Test
    fun probesAreRemembered() {
        store.importFiles(listOf(picked("Lumines.iso", "PSPulus10002|Lumines")))
        val game = store.games.single { it.fruit == Fruit.KUMQUAT }
        val before = probes
        assertEquals("ulus10002", store.kumquatInfo(game)!!.gameId)
        assertEquals(before, probes)
        // A new store reads the cache from disk.
        val again = GameStore(File(root, "games"), ::fakeProbe)
        assertEquals("Lumines", again.kumquatInfo(game)!!.title)
        assertEquals(before, probes)
        game.file.writeText("PSPulus10003|Lumines 2 the longer one")
        assertEquals("ulus10003", again.kumquatInfo(game)!!.gameId)
        assertEquals(before + 1, probes)
        game.file.writeText("garbage")
        assertNull(GameStore(File(root, "games2"), ::fakeProbe).kumquatInfo(game))
    }

    // ---- The memory stick ----

    private fun save(stick: File, name: String, text: String) =
        File(stick, "PSP/SAVEDATA/$name/DATA.BIN").apply { parentFile!!.mkdirs(); writeText(text) }

    @Test
    fun backupCopiesOnlyChangedSaves() {
        val ms0 = store.memstickFolder
        val stick = Memstick(ms0)
        save(ms0, "ULUS10002DATA", "one")
        save(ms0, "UCUS98711SAVE", "two")
        assertEquals(setOf("ULUS10002DATA", "UCUS98711SAVE"), stick.backUpChangedSaves().toSet())
        assertEquals(emptyList<String>(), stick.backUpChangedSaves())
        val changed = save(ms0, "ULUS10002DATA", "three")
        changed.setLastModified(System.currentTimeMillis() + 10_000)
        assertEquals(listOf("ULUS10002DATA"), stick.backUpChangedSaves())
        assertEquals("three", File(root, "games/Kumquat/ms0-backup/PSP/SAVEDATA/ULUS10002DATA/DATA.BIN").readText())
        assertEquals(2, stick.saveCount())
    }

    @Test
    fun exportAndImportRoundTrip() {
        val ms0 = store.memstickFolder
        save(ms0, "ULUS10002DATA", "lumines")
        val out = ByteArrayOutputStream()
        assertEquals(1, Memstick(ms0).export(out))
        val names = ZipInputStream(out.toByteArray().inputStream()).use { z -> generateSequence { z.nextEntry }.map { it.name }.toList() }
        assertEquals(listOf("ms0/PSP/SAVEDATA/ULUS10002DATA/DATA.BIN"), names)

        val other = Memstick(File(root, "other/ms0").apply { mkdirs() })
        assertEquals(1, other.import { out.toByteArray().inputStream() })
        assertEquals("lumines", File(other.folder, "PSP/SAVEDATA/ULUS10002DATA/DATA.BIN").readText())
    }

    /** A stick's own top (PSP/...) and a zip of save folders import too; nothing escapes the stick. */
    @Test
    fun importTakesStickTopsAndSaveFoldersButNeverEscapes() {
        val stick = Memstick(store.memstickFolder)
        assertEquals(1, stick.import { zip("PSP/SAVEDATA/A/DATA.BIN" to byteArrayOf(1)).inputStream() })
        assertEquals(2, stick.import { zip("B/PARAM.SFO" to byteArrayOf(2), "B/ICON0.PNG" to byteArrayOf(3)).inputStream() })
        assertTrue(File(stick.folder, "PSP/SAVEDATA/B/PARAM.SFO").isFile)
        assertEquals(0, stick.import { zip("notes.txt" to byteArrayOf(4)).inputStream() })
        assertEquals(0, stick.import { zip("PSP/../../evil.txt" to byteArrayOf(5)).inputStream() })
        assertFalse(File(store.memstickFolder.parentFile, "evil.txt").exists())
        assertEquals(2, stick.saveCount())
    }

    /** Remove takes the image and its states, never the stick (UI-SPEC 20). */
    @Test
    fun removeNeverTouchesTheStick() {
        store.importFiles(listOf(picked("Lumines.iso", "PSPulus10002|Lumines")))
        save(store.memstickFolder, "ULUS10002DATA", "keep me")
        val game = store.games.single { it.fruit == Fruit.KUMQUAT }
        val states = StateStore(store.root, Fruit.KUMQUAT, "ulus10002")
        states.writeAuto(ByteArray(64))
        store.remove(game, alsoSaves = true, statesFolders = listOf(states.folder))
        assertFalse(game.file.exists())
        assertFalse(states.folder.exists())
        assertEquals("keep me", File(store.memstickFolder, "PSP/SAVEDATA/ULUS10002DATA/DATA.BIN").readText())
    }
}
