package net.ethanaldrich.fruitbasket.storage

import net.ethanaldrich.fruitbasket.core.Fruit
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Ports of iOS ImportTests, ZipReaderTests (the parts java.util.zip leaves) and StateStoreTests. */
class StorageTest {
    private lateinit var root: File
    private lateinit var store: GameStore

    @Before
    fun setUp() {
        root = Files.createTempDirectory("StorageTest").toFile()
        store = GameStore(File(root, "games"))
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    private fun picked(name: String, data: ByteArray = ByteArray(32) { 1 }) = PickedFile(name) { data.inputStream() }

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

    // ---- Import ----

    @Test
    fun routesByExtension() {
        val result = store.importFiles(listOf(picked("a.gba"), picked("b.NES"), picked("notes.txt")))
        assertEquals(setOf("a.gba", "b.NES"), result.imported.toSet())
        assertEquals(listOf("notes.txt"), result.skipped)
        assertEquals(Fruit.STRAWBERRY, store.games.first { it.title == "a" }.fruit)
        assertEquals(Fruit.CRABAPPLE, store.games.first { it.title == "b" }.fruit)
    }

    @Test
    fun duplicateNamesGetANumber() {
        store.importFiles(listOf(picked("game.nes")))
        val second = store.importFiles(listOf(picked("game.nes")))
        assertEquals(listOf("game 2.nes"), second.imported)
        assertEquals(2, store.games.size)
    }

    @Test
    fun zipImportsItsFirstGameEntry() {
        val rom = ByteArray(2048) { 0x42 }
        val z = zip(
            "__MACOSX/._Hello.gba" to ByteArray(16),
            "docs/readme.txt" to "x".toByteArray(),
            "roms/Hello.gba" to rom,
            "roms/Other.nes" to rom,
        )
        val result = store.importFiles(listOf(picked("pack.zip", z)))
        assertEquals(listOf("Hello.gba"), result.imported)
        val game = store.games.single()
        assertEquals(Fruit.STRAWBERRY, game.fruit)
        assertArrayEquals(rom, game.file.readBytes())
        assertEquals("Strawberry/games/Hello.gba", game.relativePath)
    }

    @Test
    fun zipWithoutAGameIsSkipped() {
        val result = store.importFiles(listOf(picked("empty.zip", zip("readme.txt" to "x".toByteArray()))))
        assertEquals(listOf("empty.zip"), result.skipped)
        assertTrue(store.games.isEmpty())
    }

    @Test
    fun corruptZipIsSkipped() {
        val z = zip("a.nes" to ByteArray(64) { 7 })
        // Flip a byte inside the stored data (local header 30 bytes + "a.nes"): ZipInputStream's
        // CRC check rejects it (iOS ZipReaderTests.testCorruptDataFailsTheCRC).
        val bad = z.copyOf().also { it[30 + 5 + 10] = (it[30 + 5 + 10].toInt() xor 0xFF).toByte() }
        val result = store.importFiles(listOf(picked("bad.zip", bad)))
        assertEquals(listOf("bad.zip"), result.skipped)
        assertTrue(store.games.isEmpty())
        assertTrue("no temp file left behind", store.gamesFolder(Fruit.CRABAPPLE).list()!!.isEmpty())
    }

    @Test
    fun saveFileNamesAndRemoveWithSaves() {
        store.importFiles(listOf(picked("a.gba"), picked("Quest.sfc")))
        val gba = store.games.first { it.fruit == Fruit.STRAWBERRY }
        val snes = store.games.first { it.fruit == Fruit.MULBERRY }
        assertEquals("a.sav", gba.saveFile.name)
        assertEquals("Quest.srm", snes.saveFile.name)
        store.writeSave(byteArrayOf(1), gba)
        assertArrayEquals(byteArrayOf(1), store.loadSave(gba))
        store.remove(gba, alsoSaves = true)
        assertFalse(gba.saveFile.exists())
        assertEquals(listOf(snes), store.games)
    }

    @Test
    fun colorGamesFromTheHeader() {
        val gbc = ByteArray(0x150).also { it[0x143] = 0x80.toByte() }
        store.importFiles(listOf(picked("Color.gbc", gbc), picked("Mono.gb", ByteArray(0x150))))
        val color = store.games.first { it.title == "Color" }
        val mono = store.games.first { it.title == "Mono" }
        assertTrue(store.isColor(color))
        assertFalse(store.isColor(mono))
        assertEquals("GBC", store.systemLabel(color))
        assertEquals("GB", store.systemLabel(mono))
    }

    // ---- StateStore ----

    private fun states() = StateStore(root, Fruit.CRABAPPLE, "da39a3ee5e6b4b0d3255bfef95601890afd80709")

    /** UI-SPEC 6: States/<Fruit>/<rom-sha1>/slotN.state + .png, auto.state. */
    @Test
    fun stateFileNaming() {
        val s = states()
        val base = "States/Crabapple/da39a3ee5e6b4b0d3255bfef95601890afd80709/"
        assertTrue(s.stateFile(3).invariantSeparatorsPath.endsWith(base + "slot3.state"))
        assertTrue(s.thumbnailFile(3).invariantSeparatorsPath.endsWith(base + "slot3.png"))
        assertTrue(s.autoFile.invariantSeparatorsPath.endsWith(base + "auto.state"))
    }

    @Test
    fun sha1() {
        assertEquals("da39a3ee5e6b4b0d3255bfef95601890afd80709", StateStore.sha1Hex(ByteArray(0)))
        assertEquals("a9993e364706816aba3e25717850c26c9cd0d89d", StateStore.sha1Hex("abc".toByteArray()))
    }

    @Test
    fun compressionRoundTripAndRejectsForeignFiles() {
        val raw = ByteArray(100_000) { (it % 7).toByte() }
        val packed = StateStore.compress(raw)
        assertTrue(packed.size < raw.size / 10)
        assertArrayEquals(raw, StateStore.decompress(packed))
        try {
            StateStore.decompress("NESS not ours".toByteArray())
            fail("foreign file accepted")
        } catch (_: IOException) {
        }
    }

    /** The same bytes iOS writes: "FBZ1", raw length LE, raw DEFLATE (no zlib header). */
    @Test
    fun fileFormatMatchesIos() {
        val packed = StateStore.compress(byteArrayOf(1, 2, 3))
        assertEquals("FBZ1", String(packed, 0, 4))
        assertArrayEquals(byteArrayOf(3, 0, 0, 0), packed.copyOfRange(4, 8))
        // A zlib stream would start 0x78; raw DEFLATE of 3 bytes starts with a final-block header.
        assertTrue(packed[8] != 0x78.toByte())
    }

    @Test
    fun writeUndoAndCommit() {
        val s = states()
        assertNull(s.info(1))
        assertNull("slot was empty", s.write(byteArrayOf(1, 1, 1), null, 1))
        s.commit(1)
        assertArrayEquals(byteArrayOf(1, 1, 1), s.read(1))

        assertNotNull(s.write(byteArrayOf(2, 2), null, 1))
        assertArrayEquals(byteArrayOf(2, 2), s.read(1))
        s.undo(1)
        assertArrayEquals(byteArrayOf(1, 1, 1), s.read(1))

        s.write(byteArrayOf(3), null, 1)
        s.commit(1)
        assertArrayEquals(byteArrayOf(3), s.read(1))
        assertFalse(File(s.folder, "slot1.state.prev").exists())

        s.write(byteArrayOf(4), null, 2)
        s.undo(2)
        assertNull(s.info(2))
    }

    @Test
    fun autoState() {
        val s = states()
        assertNull(s.readAuto())
        s.writeAuto(byteArrayOf(9, 8, 7))
        assertArrayEquals(byteArrayOf(9, 8, 7), s.readAuto())
        s.deleteAuto()
        assertNull(s.readAuto())
    }
}
