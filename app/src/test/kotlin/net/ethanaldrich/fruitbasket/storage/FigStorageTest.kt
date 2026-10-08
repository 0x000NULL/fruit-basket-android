package net.ethanaldrich.fruitbasket.storage

import android.view.KeyEvent
import net.ethanaldrich.fruitbasket.core.CoreDisplay
import net.ethanaldrich.fruitbasket.core.Fruit
import net.ethanaldrich.fruitbasket.core.InputMask
import net.ethanaldrich.fruitbasket.layout.Box
import net.ethanaldrich.fruitbasket.layout.Insets
import net.ethanaldrich.fruitbasket.play.ControllerMapping
import net.ethanaldrich.fruitbasket.play.OverlayControl
import net.ethanaldrich.fruitbasket.play.OverlayLayout
import net.ethanaldrich.fruitbasket.play.PadSnapshot
import net.ethanaldrich.fruitbasket.render.PictureLayout
import net.ethanaldrich.fruitbasket.render.ScaleMode
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Fig (PS1) on the JVM: the game folder layout and the importer (UI-SPEC §14, agreed with IOS),
 * the 4:3 display, the controller mapping and the overlay.
 */
class FigStorageTest {
    private lateinit var root: File
    private lateinit var store: GameStore

    @Before
    fun setUp() {
        root = Files.createTempDirectory("FigStorageTest").toFile()
        store = GameStore(File(root, "games"))
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    private fun cue(vararg files: String) = files.joinToString("\n") { "FILE \"$it\" BINARY\n  TRACK 01 MODE2/2352\n    INDEX 01 00:00:00" }

    private fun picked(name: String, data: ByteArray = ByteArray(32) { 1 }, path: String = name) =
        PickedFile(name, path) { data.inputStream() }

    private fun file(dir: File, name: String, text: String = "x") = File(dir, name).apply {
        parentFile.mkdirs()
        writeText(text)
    }

    // ---- Cues ----

    @Test
    fun cueFileLinesQuotedBareAndWithDirectories() {
        val text = """
            REM a comment
            FILE "Quest (Track 1).bin" BINARY
              TRACK 01 MODE2/2352
            file quest2.bin BINARY
            FILE "C:\rips\Quest (Track 3).bin" BINARY
            FILE "../up/four.bin" WAVE
        """.trimIndent()
        assertEquals(listOf("Quest (Track 1).bin", "quest2.bin", "Quest (Track 3).bin", "four.bin"), FigLayout.fileNames(text))
        assertEquals(listOf("four.bin"), FigLayout.missing(text, listOf("QUEST (TRACK 1).BIN", "quest2.bin", "Quest (Track 3).bin")))
    }

    // ---- Layouts ----

    @Test
    fun singleDiscFolderCueOrLoneImage() {
        val game = File(root, "Quest").apply { mkdirs() }
        file(game, "Quest.cue", cue("Quest (Track 1).bin", "Quest (Track 2).bin"))
        file(game, "quest (track 1).bin")
        assertTrue("a track is missing", FigLayout.discs(game).isEmpty())
        file(game, "Quest (Track 2).bin")
        val discs = FigLayout.discs(game)
        assertEquals(1, discs.size)
        assertEquals(listOf("Quest.cue", "quest (track 1).bin", "Quest (Track 2).bin"), discs[0].files.map { it.name })

        val iso = File(root, "Iso").apply { mkdirs() }
        file(iso, "game.iso")
        assertEquals(listOf("game.iso"), FigLayout.discs(iso).single().files.map { it.name })
        file(iso, "other.bin")
        assertTrue("two loose images and no cue isn't one disc", FigLayout.discs(iso).isEmpty())
    }

    @Test
    fun multiDiscFoldersSortByNumberAndM3uWins() {
        val game = File(root, "Epic").apply { mkdirs() }
        for (n in listOf(10, 2, 1)) {
            val d = File(game, "Epic (Disc $n)")
            file(d, "Epic $n.cue", cue("Epic $n.bin"))
            file(d, "Epic $n.bin")
        }
        assertEquals(listOf("Epic (Disc 1)", "Epic (Disc 2)", "Epic (Disc 10)"), FigLayout.discs(game).map { it.label })

        File(game, "Epic (Disc 2)/Epic 2.bin").delete()
        assertTrue("one missing disc skips the whole game", FigLayout.discs(game).isEmpty())

        file(File(game, "Epic (Disc 2)"), "Epic 2.bin")
        file(game, "Epic.m3u", "# order\nEpic (Disc 10)/Epic 10.cue\nEpic (Disc 1)\\Epic 1.cue\n")
        assertEquals("the .m3u wins", listOf("Epic 10", "Epic 1"), FigLayout.discs(game).map { it.label })
    }

    // ---- Import ----

    @Test
    fun loosePickedCueTakesItsTracksIntoAFolder() {
        val result = store.importFiles(
            listOf(
                picked("Quest.cue", cue("Quest (Track 1).bin", "Quest (Track 2).bin").toByteArray()),
                picked("Quest (Track 1).bin"),
                picked("quest (track 2).BIN"),
                picked("hello.exe"),
            ),
        )
        assertEquals(listOf("Quest", "hello.exe"), result.imported)
        assertTrue(result.skipped.isEmpty())
        val figs = store.games.filter { it.fruit == Fruit.FIG }
        assertEquals(listOf("hello", "Quest"), figs.map { it.title })
        val quest = figs.first { it.title == "Quest" }
        assertTrue(quest.isFolder)
        assertEquals("Fig/games/Quest.mcd", quest.saveFile.relativeTo(store.root).path.replace('\\', '/'))
        assertEquals("", quest.extension)
    }

    @Test
    fun aCueMissingATrackIsSkippedWholeAndNamed() {
        val result = store.importFiles(
            listOf(picked("Quest.cue", cue("Quest (Track 1).bin", "Quest (Track 2).bin").toByteArray()), picked("Quest (Track 1).bin")),
        )
        assertTrue(result.imported.isEmpty())
        assertEquals(listOf("Quest.cue: missing Quest (Track 2).bin"), result.skipped)
        assertTrue("nothing half-imported", store.games.none { it.fruit == Fruit.FIG })
        assertTrue(store.gamesFolder(Fruit.FIG).list()!!.isEmpty())
    }

    @Test
    fun aLoneIsoGetsItsOwnFolder() {
        val result = store.importFiles(listOf(picked("Racer.iso")))
        assertEquals(listOf("Racer"), result.imported)
        assertEquals(listOf("Racer.iso"), FigLayout.discs(File(store.gamesFolder(Fruit.FIG), "Racer")).single().files.map { it.name })
    }

    @Test
    fun aPickedFolderIsCopiedWholeWithItsDiscs() {
        val files = listOf(1, 2).flatMap { n ->
            listOf(
                picked("Epic $n.cue", cue("Epic $n.bin").toByteArray(), "Epic/Disc $n/Epic $n.cue"),
                picked("Epic $n.bin", path = "Epic/Disc $n/Epic $n.bin"),
            )
        } + picked("readme.txt", path = "Epic/readme.txt")
        val result = store.importFiles(files)
        assertEquals(listOf("Epic"), result.imported)
        val game = store.games.single { it.fruit == Fruit.FIG }
        assertEquals(listOf("Disc 1", "Disc 2"), FigLayout.discs(game.file).map { it.label })
    }

    @Test
    fun aZipWithADiscIsUnpackedWhole() {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            for ((name, data) in listOf(
                "Quest/Quest.cue" to cue("Quest.bin").toByteArray(),
                "Quest/Quest.bin" to ByteArray(64),
                "__MACOSX/._Quest.cue" to ByteArray(4),
                "../evil.bin" to ByteArray(4),
            )) {
                z.putNextEntry(ZipEntry(name))
                z.write(data)
                z.closeEntry()
            }
        }
        val result = store.importFiles(listOf(picked("Quest.zip", out.toByteArray())))
        assertEquals(listOf("Quest"), result.imported)
        val folder = File(store.gamesFolder(Fruit.FIG), "Quest")
        assertEquals(1, FigLayout.discs(folder).size)
        assertFalse("never outside the game's folder", File(store.gamesFolder(Fruit.FIG), "evil.bin").exists())
        assertFalse(File(folder, "__MACOSX").exists())
    }

    /** UI-SPEC 14: a disc zip over 1.5 GB is refused (its entries aren't read). */
    @Test
    fun aHugeDiscZipIsRefused() {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            z.putNextEntry(ZipEntry("Quest.iso"))
            z.write(ByteArray(64))
            z.closeEntry()
        }
        val data = out.toByteArray()
        val result = store.importFiles(listOf(PickedFile("Quest.zip", size = MAX_DISC_ZIP_BYTES + 1) { data.inputStream() }))
        assertEquals(listOf("Quest.zip: unzip it in Files, then add the folder"), result.skipped)
        assertTrue(result.imported.isEmpty())
        assertEquals(listOf("Quest"), store.importFiles(listOf(PickedFile("Quest.zip", size = MAX_DISC_ZIP_BYTES) { data.inputStream() })).imported)
    }

    /** A zip's lone top folder is lifted, unless it's a "Disc N" (UI-SPEC 14). */
    @Test
    fun aZipsLoneDiscFolderStays() {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            for ((name, data) in listOf(
                "Disc 1/Quest.cue" to cue("Quest.bin").toByteArray(),
                "Disc 1/Quest.bin" to ByteArray(64),
            )) {
                z.putNextEntry(ZipEntry(name))
                z.write(data)
                z.closeEntry()
            }
        }
        assertEquals(listOf("Quest"), store.importFiles(listOf(picked("Quest.zip", out.toByteArray()))).imported)
        val folder = File(store.gamesFolder(Fruit.FIG), "Quest")
        assertTrue(File(folder, "Disc 1/Quest.cue").isFile)
        assertEquals(listOf("Disc 1"), FigLayout.discs(folder).map { it.label })
    }

    @Test
    fun removingAFolderGameDeletesItAll() {
        store.importFiles(listOf(picked("Racer.iso")))
        val game = store.games.single { it.fruit == Fruit.FIG }
        game.saveFile.writeBytes(ByteArray(131_072))
        store.remove(game, alsoSaves = true)
        assertFalse(game.file.exists())
        assertFalse(game.saveFile.exists())
    }

    // ---- Display, controller, overlay ----

    /** v1.3 §1: a 4:3 rectangle on the base height, whatever the frame; integer scale is N x 240. */
    @Test
    fun aspect43DrawsEveryFrameIntoTheBaseRectangle() {
        val ntsc = CoreDisplay(320, 240, 640, 512, 1, 1, variableSize = true, aspect43 = true)
        for ((w, h) in listOf(256 to 224, 320 to 240, 640 to 480, 368 to 240)) {
            assertEquals("$w x $h", 320 to 240, ntsc.logicalSize(w, h))
        }
        val pal = CoreDisplay(320, 288, 640, 512, 1, 1, variableSize = true, aspect43 = true)
        assertEquals("never halved as interlace", 384 to 288, pal.logicalSize(320, 288))
        val (nw, nh) = ntsc.logicalSize(640, 480)
        val fit = PictureLayout.fit(nw, nh, width = 1179.0, height = 1500.0, mode = ScaleMode.INTEGER)
        assertEquals(3, fit.scale)
        assertEquals(960f to 720f, fit.rect.width to fit.rect.height)
    }

    @Test
    fun ps1ControllerMapping() {
        val p = PadSnapshot(leftStickClick = true, rightStickClick = true, leftTrigger = 1f, rightTrigger = 0.7f, stickX = 1f)
        val ps1 = ControllerMapping.mask(p, ps1 = true)
        assertTrue(InputMask.L3 in ps1 && InputMask.R3 in ps1 && InputMask.L2 in ps1 && InputMask.R2 in ps1)
        assertFalse("L3 isn't Select on a PS1 pad", InputMask.SELECT in ps1)
        assertTrue("digital mode: the stick is the d-pad", InputMask.RIGHT in ps1)
        assertFalse("analog mode: the stick goes to the axes", InputMask.RIGHT in ControllerMapping.mask(p, ps1 = true, sticksAsDpad = false))
        assertTrue("other fruits keep L3 as Select", InputMask.SELECT in ControllerMapping.mask(p))
        val axes = ControllerMapping.axes(PadSnapshot(stickX = 1f, stickY = 1f, rightStickX = -1f, rightStickY = -0.5f))
        assertArrayEquals("Y positive down", shortArrayOf(32767, -32767, -32767, 16383), axes)
    }

    /** UI-SPEC 14: on a pad with Home, PS1 gets Select (Options) and Start (Menu); Home pauses. */
    @Test
    fun ps1SelectOnAPadWithHome() {
        val options = PadSnapshot(options = true)
        val menu = PadSnapshot(menu = true)
        assertEquals(InputMask.SELECT, ControllerMapping.mask(options, ps1 = true, homePad = true))
        assertEquals(InputMask.START, ControllerMapping.mask(menu, ps1 = true, homePad = true))
        assertEquals(KeyEvent.KEYCODE_BUTTON_MODE, ControllerMapping.pauseKey(ps1 = true, homePad = true))
        // Without Home, and for every other fruit: Options is Start, Menu is Pause.
        for ((ps1, home) in listOf(true to false, false to true, false to false)) {
            assertEquals(InputMask.START, ControllerMapping.mask(options, ps1 = ps1, homePad = home))
            assertEquals(InputMask.NONE, ControllerMapping.mask(menu, ps1 = ps1, homePad = home))
            assertEquals(KeyEvent.KEYCODE_BUTTON_START, ControllerMapping.pauseKey(ps1, home))
        }
        val clicks = PadSnapshot(leftStickClick = true, rightStickClick = true)
        assertEquals("L3 stays L3 with Home", InputMask.L3 + InputMask.R3, ControllerMapping.mask(clicks, ps1 = true, homePad = true))
    }

    @Test
    fun figOverlayHasTheShouldersAndAnalogAndNoOverlaps() {
        for ((w, h, safe) in listOf(
            Triple(393f, 852f, Insets(59f, 0f, 34f, 0f)),
            Triple(852f, 393f, Insets(0f, 59f, 21f, 0f)),
        )) {
            val overlay = OverlayLayout.make(Fruit.FIG, w, h, safe)
            val ids = overlay.items.map { it.control.identifier }
            for (id in listOf("l2", "l", "r", "r2", "analog", "a", "b", "x", "y", "select", "start", "dpad")) {
                assertTrue("$id in $w x $h", id in ids)
            }
            assertFalse(OverlayControl.Rewind in overlay.items.map { it.control })
            val safeBox = Box(safe.leading, safe.top, w - safe.leading - safe.trailing, h - safe.top - safe.bottom)
            for ((i, a) in overlay.items.withIndex()) {
                for (b in overlay.items.drop(i + 1)) assertFalse("${a.label} overlaps ${b.label}", a.frame.intersects(b.frame))
                assertTrue("${a.label} inside the safe area", a.frame in safeBox)
            }
        }
    }
}
