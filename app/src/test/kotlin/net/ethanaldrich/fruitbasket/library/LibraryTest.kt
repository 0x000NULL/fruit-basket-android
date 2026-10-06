package net.ethanaldrich.fruitbasket.library

import net.ethanaldrich.fruitbasket.core.Fruit
import net.ethanaldrich.fruitbasket.storage.Game
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.time.Instant

/** Ports of iOS LibraryQueryTests and PlayTimeTests. */
class LibraryTest {
    private fun game(fruit: Fruit, title: String): Game {
        val ext = if (fruit == Fruit.STRAWBERRY) "gba" else "nes"
        return Game(fruit, File("/tmp/${fruit.title}/games/$title.$ext"))
    }

    private val zelda = game(Fruit.CRABAPPLE, "Zelda")
    private val advance = game(Fruit.STRAWBERRY, "Advance Wars")
    private val metroid = game(Fruit.STRAWBERRY, "Metroid Fusion")
    private val kirby = game(Fruit.CRABAPPLE, "Kirby")
    private val all = listOf(zelda, advance, metroid, kirby)
    private val day = 86_400L

    private val records = mapOf(
        zelda.relativePath to LibraryRecord(Instant.ofEpochSecond(3 * day).toString(), 100.0, 1),
        metroid.relativePath to LibraryRecord(Instant.ofEpochSecond(5 * day).toString(), 50.0, 2),
        kirby.relativePath to LibraryRecord(null, 400.0, 0),
    )

    private fun record(g: Game) = records[g.relativePath] ?: LibraryRecord()
    private fun titles(q: LibraryQuery) = q.apply(all, ::record).map { it.title }

    @Test
    fun sortTitle() = assertEquals(
        listOf("Advance Wars", "Kirby", "Metroid Fusion", "Zelda"), titles(LibraryQuery(sort = LibrarySort.TITLE)),
    )

    @Test
    fun sortRecentPutsNeverPlayedLastByTitle() = assertEquals(
        listOf("Metroid Fusion", "Zelda", "Advance Wars", "Kirby"), titles(LibraryQuery(sort = LibrarySort.RECENT)),
    )

    @Test
    fun sortMostPlayed() = assertEquals(
        listOf("Kirby", "Zelda", "Metroid Fusion", "Advance Wars"), titles(LibraryQuery(sort = LibrarySort.MOST_PLAYED)),
    )

    @Test
    fun filterChipAndHiddenFruit() {
        assertEquals(listOf("Advance Wars", "Metroid Fusion"), titles(LibraryQuery(Fruit.STRAWBERRY, sort = LibrarySort.TITLE)))
        assertEquals(
            listOf("Advance Wars", "Metroid Fusion"),
            titles(LibraryQuery(sort = LibrarySort.TITLE, hidden = setOf(Fruit.CRABAPPLE))),
        )
        val (count, byFruit) = LibraryQuery(hidden = setOf(Fruit.CRABAPPLE)).counts(all)
        assertEquals(2, count)
        assertEquals(0, byFruit[Fruit.CRABAPPLE])
        assertEquals(2, LibraryQuery().counts(all).second[Fruit.STRAWBERRY])
    }

    @Test
    fun findMatchesTitleConsoleAndExtension() {
        fun find(s: String) = titles(LibraryQuery(search = s, sort = LibrarySort.TITLE))
        assertEquals(listOf("Metroid Fusion"), find("metroid"))
        assertEquals(listOf("Kirby", "Zelda"), find("NES"))
        assertEquals(listOf("Advance Wars", "Metroid Fusion"), find(".gba"))
        assertEquals(listOf("Advance Wars", "Metroid Fusion"), find("strawberry"))
        assertEquals(listOf("Advance Wars", "Kirby", "Metroid Fusion", "Zelda"), find(""))
        assertEquals(listOf("Metroid Fusion"), find("métroid"))
    }

    @Test
    fun continueIsTheMostRecentVisibleGame() {
        assertEquals("Metroid Fusion", LibraryQuery().continueGame(all, ::record)?.title)
        assertEquals("Zelda", LibraryQuery(hidden = setOf(Fruit.STRAWBERRY)).continueGame(all, ::record)?.title)
        assertNull(LibraryQuery().continueGame(listOf(advance), ::record))
    }

    @Test
    fun clockAccumulatesAcrossPauses() {
        val t0 = 1_000_000L
        val clock = PlayClock()
        clock.resume(t0)
        assertEquals(30_000L, clock.elapsedMs(t0 + 30_000))
        clock.pause(t0 + 60_000)
        assertEquals("paused time doesn't count", 60_000L, clock.elapsedMs(t0 + 600_000))
        clock.resume(t0 + 600_000)
        clock.resume(t0 + 605_000) // a second resume is ignored
        clock.pause(t0 + 620_000)
        assertEquals(80_000L, clock.accumulatedMs)
        assertFalse(clock.isRunning)
    }

    @Test
    fun indexRecordsAndPersists() {
        val folder = Files.createTempDirectory("IndexTest").toFile()
        try {
            val g = game(Fruit.CRABAPPLE, "Kirby")
            val now = Instant.ofEpochSecond(1_700_000_000)
            val index = LibraryIndex(folder)
            index.markStarted(g, "abc", now)
            index.addPlayTime(90.0, g, now)
            index.addPlayTime(30.0, g, now)
            index.addPlayTime(-5.0, g, now) // ignored
            val r = LibraryIndex(folder).record(g)
            assertEquals(120.0, r.playSeconds, 0.0)
            assertEquals(1, r.playCount)
            assertEquals("abc", r.sha1)
            assertEquals(now, r.lastPlayedInstant)
            assertEquals("0:02", RelativeDay.playTime(r.playSeconds))
        } finally {
            folder.deleteRecursively()
        }
    }

    @Test
    fun countedStrings() {
        assertEquals("1 cartridge", counted(1, "cartridge"))
        assertEquals("0 games", counted(0, "game"))
        assertEquals("2 games", counted(2, "game"))
    }

    @Test
    fun relativeDay() {
        val now = Instant.ofEpochSecond(1_700_000_000)
        assertEquals("today", RelativeDay.string(now, now))
        assertEquals("yesterday", RelativeDay.string(now.minusSeconds(86_400), now))
        assertEquals("never", RelativeDay.string(null, now))
    }
}
