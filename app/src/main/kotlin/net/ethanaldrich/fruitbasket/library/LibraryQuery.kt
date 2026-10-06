package net.ethanaldrich.fruitbasket.library

import net.ethanaldrich.fruitbasket.core.Fruit
import net.ethanaldrich.fruitbasket.storage.Game
import java.text.Normalizer
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Sort and view (UI-SPEC 3.3). */
enum class LibrarySort(val id: String, val label: String) {
    RECENT("recent", "Recent"),
    TITLE("title", "A–Z"),
    MOST_PLAYED("mostPlayed", "Most played"),
}

enum class LibraryLayout(val id: String, val label: String) {
    COVERS("covers", "Covers"),
    LIST("list", "List"),
}

/**
 * What the Library shows: filter chip, search text, sort, and fruits hidden from the Library in
 * the Basket. Pure, so sorting and filtering are tested directly (iOS `LibraryQuery`).
 */
data class LibraryQuery(
    val filter: Fruit? = null,
    val search: String = "",
    val sort: LibrarySort = LibrarySort.RECENT,
    val hidden: Set<Fruit> = emptySet(),
) {
    private val byTitle = compareBy<Game, String>(String.CASE_INSENSITIVE_ORDER) { it.title }

    fun apply(games: List<Game>, record: (Game) -> LibraryRecord): List<Game> {
        val needle = search.trim()
        val visible = games.filter { g ->
            g.fruit !in hidden && (filter == null || g.fruit == filter) && (needle.isEmpty() || matches(g, needle))
        }
        return when (sort) {
            LibrarySort.TITLE -> visible.sortedWith(byTitle)
            LibrarySort.RECENT -> visible.sortedWith { a, b ->
                val ra = record(a).lastPlayedInstant
                val rb = record(b).lastPlayedInstant
                when {
                    ra != null && rb != null && ra != rb -> rb.compareTo(ra)
                    ra != null && rb == null -> -1
                    ra == null && rb != null -> 1
                    else -> byTitle.compare(a, b)
                }
            }
            LibrarySort.MOST_PLAYED -> visible.sortedWith { a, b ->
                val sa = record(a).playSeconds
                val sb = record(b).playSeconds
                if (sa != sb) sb.compareTo(sa) else byTitle.compare(a, b)
            }
        }
    }

    /** Chip counts: games per fruit, ignoring the chip and search (hidden fruits excluded). */
    fun counts(games: List<Game>): Pair<Int, Map<Fruit, Int>> {
        val visible = games.filter { it.fruit !in hidden }
        return visible.size to Fruit.entries.associateWith { f -> visible.count { it.fruit == f } }
    }

    /** The Continue card: the most recently played visible game. */
    fun continueGame(games: List<Game>, record: (Game) -> LibraryRecord): Game? =
        games.filter { it.fruit !in hidden }
            .mapNotNull { g -> record(g).lastPlayedInstant?.let { g to it } }
            .maxByOrNull { it.second }?.first

    companion object {
        /** Find matches the title, the fruit or console name, or the file extension (UI-SPEC 3.1). */
        fun matches(game: Game, needle: String): Boolean {
            val n = fold(needle.removePrefix("."))
            return fold(game.title).contains(n) || fold(game.fruit.title).contains(n) ||
                fold(game.fruit.system).contains(n) || fold(game.extension) == n
        }

        /** Case- and diacritic-insensitive form. */
        private fun fold(s: String) =
            Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase(Locale.ROOT)
    }
}

/** "1 game", "2 games", "1 cartridge"... (English; the app isn't localised yet). */
fun counted(n: Int, singular: String, plural: String? = null) = "$n ${if (n == 1) singular else plural ?: singular + "s"}"

/** "today", "yesterday", "Oct 2" for captions and facts. */
object RelativeDay {
    fun string(date: Instant?, now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): String {
        if (date == null) return "never"
        val d = LocalDate.ofInstant(date, zone)
        val today = LocalDate.ofInstant(now, zone)
        return when (d) {
            today -> "today"
            today.minusDays(1) -> "yesterday"
            else -> DateTimeFormatter.ofPattern("MMM d", Locale.US).format(d)
        }
    }

    /** Play time as H:MM. */
    fun playTime(seconds: Double): String {
        val minutes = (seconds / 60).toInt()
        return "%d:%02d".format(minutes / 60, minutes % 60)
    }
}
