package net.ethanaldrich.fruitbasket.storage

import net.ethanaldrich.fruitbasket.core.Fruit
import net.ethanaldrich.fruitbasket.core.N64Header
import net.ethanaldrich.fruitbasket.core.N64Pak
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Starfruit's keys and storage (UI-SPEC 21): the header's game_id (CORE-ABI v1.5 rule (c)) in every
 * byte order, its cache, and the `.sav` / `.mpk` names.
 */
class StarfruitStorageTest {
    private lateinit var root: File
    private lateinit var store: GameStore

    @Before
    fun setUp() {
        root = Files.createTempDirectory("StarfruitStorageTest").toFile()
        store = GameStore(File(root, "games"))
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    /** A big-endian image: the PI word, CRC1/CRC2 at 10h/14h, the game code at 3Bh. */
    private fun image(code: String = "NSME", crc1: Long = 0x635a2bff, crc2: Long = 0x0123abcd, size: Int = 0x2000): ByteArray {
        val b = ByteArray(size) { (it * 31).toByte() }
        byteArrayOf(0x80.toByte(), 0x37, 0x12, 0x40).copyInto(b)
        for (i in 0 until 4) {
            b[0x10 + i] = (crc1 shr (24 - 8 * i)).toByte()
            b[0x14 + i] = (crc2 shr (24 - 8 * i)).toByte()
        }
        for (i in 0 until 4) b[0x3B + i] = code.getOrElse(i) { '\u0000' }.code.toByte()
        return b
    }

    private fun v64(z: ByteArray) = ByteArray(z.size) { z[it xor 1] }
    private fun n64(z: ByteArray) = ByteArray(z.size) { z[(it and 3.inv()) or (3 - (it and 3))] }

    @Test
    fun theCodeAndCrc1() {
        val z = image()
        for (rom in listOf(z, v64(z), n64(z))) assertEquals("nsme-635a2bff", N64Header.gameId(rom))
    }

    @Test
    fun oddCodesUseBothCrcs() {
        assertEquals("n64-635a2bff0123abcd", N64Header.gameId(image(code = "")))
        assertEquals("n64-635a2bff0123abcd", N64Header.gameId(image(code = "N ME")))
    }

    /** Blank CRCs: the FNV-1a 64 of the big-endian image, so two such ROMs differ; the same in every order. */
    @Test
    fun blankCrcsHashTheImage() {
        val z = image(code = "", crc1 = 0, crc2 = 0)
        val id = N64Header.gameId(z)!!
        assertEquals(20, id.length)
        assertEquals(id, N64Header.gameId(v64(z)))
        assertEquals(id, N64Header.gameId(n64(z)))
        val other = z.copyOf().also { it[0x1000] = (it[0x1000] + 1).toByte() }
        assertNotEquals(id, N64Header.gameId(other))
    }

    @Test
    fun notACartridge() {
        assertNull(N64Header.gameId(ByteArray(4096)))
        assertNull(N64Header.gameId(image(size = 0x800)))
    }

    /** The golden ROM's id, as fb_starfruit_game_id gives it (starfruit tests/abi.rs). */
    @Test
    fun theHelloRom() {
        val dir = System.getenv("FB_TEST_ROMS")
        assumeTrue(dir != null)
        val f = File(dir, "n64/starfruit-hello.z64")
        assumeTrue(f.isFile)
        assertEquals("n64-2db94bd5470db650", N64Header.gameId(f))
        assertEquals("n64-2db94bd5470db650", N64Header.gameId(n64(f.readBytes())))
    }

    /** From a file (header only, or the whole image for blank CRCs), remembered; the saves are named by it. */
    @Test
    fun storeKeysAndSaveNames() {
        val folder = store.gamesFolder(Fruit.STARFRUIT)
        File(folder, "Mario.v64").writeBytes(v64(image()))
        File(folder, "Hello.z64").writeBytes(image(code = "", crc1 = 0, crc2 = 0))
        store.rescan()
        val mario = store.games.first { it.title == "Mario" }
        assertEquals("nsme-635a2bff", store.starfruitId(mario))
        val save = store.starfruitSaveGame(mario)
        assertEquals("nsme-635a2bff.sav", save.saveFile.name)
        assertEquals("nsme-635a2bff.mpk", save.controllerPakFile.name)
        assertEquals(folder, save.saveFile.parentFile)
        val hello = store.games.first { it.title == "Hello" }
        assertEquals(N64Header.gameId(image(code = "", crc1 = 0, crc2 = 0)), store.starfruitId(hello))
        // Remembered across stores.
        assertEquals("nsme-635a2bff", GameStore(File(root, "games")).starfruitId(mario))

        // The Controller Pak: exactly 32 KiB, else ignored.
        assertNull(store.loadControllerPak(save))
        store.writeControllerPak(ByteArray(32768) { 7 }, save)
        assertEquals(32768, store.loadControllerPak(save)!!.size)
        save.controllerPakFile.writeBytes(ByteArray(100))
        assertNull(store.loadControllerPak(save))
    }

    @Test
    fun pakChoices() {
        assertEquals(N64Pak.CONTROLLER, N64Pak.DEFAULT)
        assertEquals(N64Pak.RUMBLE, N64Pak.of("rumble"))
        assertEquals(N64Pak.CONTROLLER, N64Pak.of("bogus"))
        assertEquals(listOf(0, 1, 2), N64Pak.entries.map { it.kind })
    }
}
