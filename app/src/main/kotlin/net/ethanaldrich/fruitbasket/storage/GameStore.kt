package net.ethanaldrich.fruitbasket.storage

import net.ethanaldrich.fruitbasket.core.Fruit
import net.ethanaldrich.fruitbasket.core.GameBoyHeader
import java.io.File
import java.io.InputStream
import java.util.zip.ZipInputStream

/** A ROM in the app's games folders (iOS `Game`). */
data class Game(val fruit: Fruit, val file: File) {
    val title: String get() = file.nameWithoutExtension

    /** The battery save beside the ROM (UI-SPEC 6): `.sav`, or `.srm` for Mulberry. */
    val saveFile: File get() = File(file.parentFile, "$title.${fruit.saveExtension}")

    /**
     * Games-root-relative path, shown in the Game sheet and keying the library index and
     * per-game settings: "Strawberry/games/advance-wars.gba".
     */
    val relativePath: String get() = "${fruit.title}/games/${file.name}"

    val extension: String get() = file.extension
}

/** What an import did, for the toast after Add your games. */
data class ImportResult(
    val imported: List<String> = emptyList(),
    /** File names that weren't games (or zips without one), or failed to copy. */
    val skipped: List<String> = emptyList(),
)

/** One file the user picked: its display name and a way to open it. */
class PickedFile(val name: String, val open: () -> InputStream)

/**
 * `<root>/<Fruit>/games/` (the iOS Documents layout), import, and the battery-save files. iOS
 * `GameStore`. Plain files, no Android types, so the JVM tests cover it.
 */
class GameStore(val root: File) {
    var games: List<Game> = emptyList()
        private set

    /** Olive games in CGB mode, from header byte 0x143, read once per scan. */
    var colorGames: Set<File> = emptySet()
        private set

    init {
        for (fruit in Fruit.entries) gamesFolder(fruit).mkdirs()
        rescan()
    }

    fun gamesFolder(fruit: Fruit) = File(root, "${fruit.title}/games")

    fun rescan() {
        games = Fruit.entries.flatMap { fruit ->
            (gamesFolder(fruit).listFiles() ?: emptyArray())
                .filter { it.isFile && it.extension.lowercase() in fruit.romExtensions }
                .map { Game(fruit, it) }
        }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })
        colorGames = games.filter { it.fruit == Fruit.OLIVE && headerIsColor(it.file) }.map { it.file }.toSet()
    }

    private fun headerIsColor(file: File): Boolean = try {
        // Not readNBytes: that's API 33.
        val header = ByteArray(0x150)
        val n = file.inputStream().use { input ->
            var got = 0
            while (got < header.size) {
                val r = input.read(header, got, header.size - got)
                if (r < 0) break
                got += r
            }
            got
        }
        GameBoyHeader.isColor(header.copyOf(n))
    } catch (_: Exception) {
        file.extension.lowercase() == "gbc"
    }

    /** Game Boy Color game (Olive only). */
    fun isColor(game: Game) = game.file in colorGames

    /** Console label for covers and the Game sheet: "GBA", "NES", "GB", "GBC" or "SNES". */
    fun systemLabel(game: Game) = if (game.fruit == Fruit.OLIVE && isColor(game)) "GBC" else game.fruit.system

    /**
     * Copies picked files into the matching fruit's games folder, by extension. A .zip is
     * unpacked and its first ROM entry imported (UI-SPEC 6). A clashing name gets " 2", " 3"...
     * Anything else is skipped and reported.
     */
    fun importFiles(files: List<PickedFile>): ImportResult {
        val imported = mutableListOf<String>()
        val skipped = mutableListOf<String>()
        for (f in files) {
            try {
                val ext = f.name.substringAfterLast('.', "").lowercase()
                val fruit = Fruit.forExtension(ext)
                when {
                    ext == "zip" -> importZip(f)?.let { imported += it } ?: run { skipped += f.name }
                    fruit != null -> {
                        val dest = uniqueDestination(f.name, gamesFolder(fruit))
                        writeAtomically(dest) { out -> f.open().use { it.copyTo(out) } }
                        imported += dest.name
                    }
                    else -> skipped += f.name
                }
            } catch (_: Exception) {
                skipped += f.name
            }
        }
        rescan()
        return ImportResult(imported, skipped)
    }

    /** The first ROM entry of a zip (macOS resource forks skipped), under its own file name. */
    private fun importZip(f: PickedFile): String? {
        ZipInputStream(f.open()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: return null
                val fileName = entry.name.substringAfterLast('/')
                val fruit = Fruit.forExtension(fileName.substringAfterLast('.', ""))
                if (entry.isDirectory || entry.name.startsWith("__MACOSX/") || fileName.startsWith("._") || fruit == null) {
                    continue
                }
                val dest = uniqueDestination(fileName, gamesFolder(fruit))
                // ZipInputStream checks each entry's CRC as it's read; a bad one throws here.
                writeAtomically(dest) { out -> zip.copyTo(out) }
                return dest.name
            }
        }
    }

    /** Deletes a game; with `alsoSaves`, its `.sav` and save states too (UI-SPEC 3.2 Remove). */
    fun remove(game: Game, alsoSaves: Boolean, statesFolder: File? = null) {
        game.file.delete()
        if (alsoSaves) {
            game.saveFile.delete()
            statesFolder?.deleteRecursively()
        }
        rescan()
    }

    private fun uniqueDestination(name: String, folder: File): File {
        val base = name.substringBeforeLast('.')
        val ext = name.substringAfterLast('.', "")
        var candidate = File(folder, name)
        var n = 2
        while (candidate.exists()) {
            candidate = File(folder, "$base $n.$ext")
            n++
        }
        return candidate
    }

    // ---- Battery saves ----

    fun loadSave(game: Game): ByteArray? = game.saveFile.takeIf { it.isFile }?.readBytes()

    /** Atomic write (temp + rename), so a crash mid-write never leaves half a save. */
    fun writeSave(data: ByteArray, game: Game) = writeAtomically(game.saveFile) { it.write(data) }
}

/** Writes `dest` through a temp file in the same folder, then renames it over. */
fun writeAtomically(dest: File, write: (java.io.OutputStream) -> Unit) {
    dest.parentFile?.mkdirs()
    val tmp = File(dest.parentFile, ".${dest.name}.tmp")
    try {
        tmp.outputStream().use(write)
        if (!tmp.renameTo(dest)) {
            dest.delete()
            check(tmp.renameTo(dest)) { "rename ${tmp.name} → ${dest.name}" }
        }
    } finally {
        tmp.delete()
    }
}
