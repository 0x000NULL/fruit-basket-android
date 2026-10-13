package net.ethanaldrich.fruitbasket.storage

import net.ethanaldrich.fruitbasket.core.Fruit
import net.ethanaldrich.fruitbasket.core.GameBoyHeader
import java.io.File
import java.io.InputStream
import java.util.zip.ZipInputStream

/**
 * A game in the app's games folders (iOS `Game`): a ROM file, or for Fig a disc game's folder
 * (or a loose .exe).
 */
data class Game(
    val fruit: Fruit,
    val file: File,
    /** Durian: the save's name, the core's game_id ("mslug" for mslug.sav), once known (UI-SPEC 18). */
    val saveKey: String? = null,
) {
    /** The file name without its extension; a folder's whole name. */
    val title: String get() = if (isFolder) file.name else file.nameWithoutExtension

    /** A Fig disc game: a folder of disc images ([FigLayout]). */
    val isFolder: Boolean get() = file.isDirectory

    /** The battery save beside the ROM (UI-SPEC 6): `.sav`, `.srm` for Mulberry, `.mcd` for Fig. */
    val saveFile: File get() = File(file.parentFile, "${saveKey ?: title}.${fruit.saveExtension}")

    /** Cherry: the `.sav` as it was before the first battery write after a state load (UI-SPEC 17). */
    val saveBackup: File get() = File(file.parentFile, "${saveFile.name}.bak")

    /** Cherry: a `.gg` file, labelled GG (the core decides the system when it runs). */
    val isGameGear: Boolean get() = fruit == Fruit.CHERRY && file.extension.equals("gg", ignoreCase = true)

    /**
     * Games-root-relative path, shown in the Game sheet and keying the library index and
     * per-game settings: "Strawberry/games/advance-wars.gba".
     */
    val relativePath: String get() = "${fruit.title}/games/${file.name}"

    val extension: String get() = if (isFolder) "" else file.extension
}

/** What an import did, for the toast after Add your games. */
data class ImportResult(
    val imported: List<String> = emptyList(),
    /** File names that weren't games (or zips without one), or failed to copy. */
    val skipped: List<String> = emptyList(),
)

/**
 * One file the user picked: its display name and a way to open it. From a picked folder, `path`
 * is its path inside the pick, starting with the folder's name ("Quest/Disc 1/Quest.cue").
 */
class PickedFile(val name: String, val path: String = name, val size: Long = -1, val open: () -> InputStream)

/** The largest disc zip the importer takes (UI-SPEC 14; iOS unpacks entries in memory). */
const val MAX_DISC_ZIP_BYTES = 1_500_000_000L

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
                .filter { f ->
                    if (fruit == Fruit.FIG) {
                        // Loose .exe files, and folders with at least one complete disc.
                        (f.isFile && f.extension.equals("exe", true)) || FigLayout.discs(f).isNotEmpty()
                    } else if (fruit == Fruit.DURIAN) {
                        // .neo files and the zip sets the importer put here, parents included.
                        f.isFile && f.extension.lowercase() in setOf("neo", "zip")
                    } else {
                        f.isFile && f.extension.lowercase() in fruit.romExtensions
                    }
                }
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
    fun systemLabel(game: Game) = when {
        game.fruit == Fruit.OLIVE && isColor(game) -> "GBC"
        game.isGameGear -> "GG"
        else -> game.fruit.system
    }

    /**
     * Copies picked files into the matching fruit's games folder, by extension. A .zip is
     * unpacked and its first ROM entry imported (UI-SPEC 6). A clashing name gets " 2", " 3"...
     * Anything else is skipped and reported.
     */
    fun importFiles(files: List<PickedFile>): ImportResult {
        val imported = mutableListOf<String>()
        val skipped = mutableListOf<String>()
        // Picked folders, whole: a disc game (UI-SPEC §14), or else their files one by one.
        val (inFolders, loose) = files.partition { '/' in it.path }
        val looseFiles = loose.toMutableList()
        for ((top, group) in inFolders.groupBy { it.path.substringBefore('/') }) {
            if (group.any { it.name.substringAfterLast('.', "").lowercase() in FIG_DISC_EXTENSIONS }) {
                importFigFolder(top, group.map { it.path.substringAfter('/') to it }, imported, skipped)
            } else {
                looseFiles += group
            }
        }
        // Loose cues take the files they name; a lone .iso / .bin gets its own folder.
        val cues = looseFiles.filter { it.name.endsWith(".cue", ignoreCase = true) }
        val claimed = mutableSetOf<PickedFile>()
        for (cue in cues) {
            val text = try {
                cue.open().use { it.readBytes().decodeToString() }
            } catch (_: Exception) {
                skipped += cue.name
                claimed += cue
                continue
            }
            val missing = FigLayout.missing(text, looseFiles.map { it.name })
            claimed += cue
            // The tracks it names belong to it even when it's incomplete: they're not lone images.
            val names = FigLayout.fileNames(text).map { it.lowercase() }.toSet()
            claimed += looseFiles.filter { it.name.lowercase() in names }
            if (missing.isNotEmpty()) {
                skipped += "${cue.name}: missing ${missing.joinToString(", ")}"
                continue
            }
            val named = FigLayout.fileNames(text).map { n -> looseFiles.first { it.name.equals(n, ignoreCase = true) } }
            claimed += named
            val parts = (listOf(cue) + named).distinct().map { it.name to it }
            importFigFolder(cue.name.substringBeforeLast('.'), parts, imported, skipped)
        }
        for (f in looseFiles.filter { it !in claimed }) {
            val ext = f.name.substringAfterLast('.', "").lowercase()
            if (ext == "iso" || ext == "bin") {
                importFigFolder(f.name.substringBeforeLast('.'), listOf(f.name to f), imported, skipped)
                continue
            }
            try {
                val fruit = Fruit.forExtension(ext)
                when {
                    ext == "zip" -> importZip(f, imported, skipped)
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

    /**
     * Copies a Fig disc game's files (path inside the game folder to file) into a new
     * `Fig/games/<title>/`, then keeps it only if it holds a complete disc (UI-SPEC §14: nothing
     * half-imported lands in the library).
     */
    private fun importFigFolder(
        title: String,
        parts: List<Pair<String, PickedFile>>,
        imported: MutableList<String>,
        skipped: MutableList<String>,
    ) = importFigFolder(title, imported, skipped) { folder ->
        for ((path, f) in parts) {
            val dest = File(folder, path)
            if (!dest.canonicalPath.startsWith(folder.canonicalPath + File.separator)) continue
            writeAtomically(dest) { out -> f.open().use { it.copyTo(out) } }
        }
    }

    private fun importFigFolder(
        title: String,
        imported: MutableList<String>,
        skipped: MutableList<String>,
        fill: (File) -> Unit,
    ) {
        val folder = uniqueFolder(title.ifBlank { "Disc" }, gamesFolder(Fruit.FIG))
        try {
            folder.mkdirs()
            fill(folder)
            if (FigLayout.discs(folder).isNotEmpty()) {
                imported += folder.name
            } else {
                skipped += figMissing(folder) ?: "${folder.name}: no disc image"
                folder.deleteRecursively()
            }
        } catch (_: Exception) {
            folder.deleteRecursively()
            skipped += title
        }
    }

    /** What the first incomplete cue in a folder lacks, for the import result: "Quest.cue: missing X.bin". */
    private fun figMissing(folder: File): String? = folder.walkTopDown()
        .filter { it.isFile && it.extension.equals("cue", true) }
        .firstNotNullOfOrNull { cue ->
            val names = cue.parentFile?.list()?.toList() ?: emptyList()
            FigLayout.missing(cue.readText(), names).takeIf { it.isNotEmpty() }
                ?.let { "${cue.name}: missing ${it.joinToString(", ")}" }
        }

    /**
     * A zip: one holding a cue, .iso or .bin is unpacked whole into a Fig game folder named after
     * it (refused over 1.5 GB, as on iOS); otherwise its first ROM entry (macOS resource forks skipped) under its own name.
     */
    private fun importZip(f: PickedFile, imported: MutableList<String>, skipped: MutableList<String>) {
        // Durian (UI-SPEC 18): the BIOS set is never needed; a set with a P ROM is kept whole.
        if (f.name.equals("neogeo.zip", ignoreCase = true)) {
            skipped += "neogeo.zip: not needed, Durian has its own BIOS"
            return
        }
        val members = ZipInputStream(f.open()).use { zip -> generateSequence { zip.nextEntry }.map { it.name }.toList() }
        if (NeoGeoSets.isSet(members)) {
            val dest = uniqueDestination(f.name, gamesFolder(Fruit.DURIAN))
            writeAtomically(dest) { out -> f.open().use { it.copyTo(out) } }
            imported += dest.name
            return
        }
        val disc = ZipInputStream(f.open()).use { zip ->
            generateSequence { zip.nextEntry }.any { e ->
                !e.isDirectory && e.name.substringAfterLast('.', "").lowercase() in FIG_DISC_EXTENSIONS
            }
        }
        if (disc && f.size > MAX_DISC_ZIP_BYTES) {
            skipped += "${f.name}: unzip it in Files, then add the folder"
            return
        }
        if (disc) {
            // A zip whose files all sit in one top folder unpacks without it, unless that's a "Disc N".
            val names = ZipInputStream(f.open()).use { zip ->
                generateSequence { zip.nextEntry }
                    .filter { !it.isDirectory && !it.name.startsWith("__MACOSX/") && ".." !in it.name.split('/') }
                    .map { it.name }.toList()
            }
            val tops = names.map { it.substringBefore('/', "") }.toSet()
            val strip = tops.singleOrNull()?.takeIf { it.isNotEmpty() && !FigLayout.isDiscFolder(it) }?.let { "$it/" } ?: ""
            importFigFolder(f.name.substringBeforeLast('.'), imported, skipped) { folder ->
                ZipInputStream(f.open()).use { zip ->
                    while (true) {
                        val entry = zip.nextEntry ?: break
                        val fileName = entry.name.substringAfterLast('/')
                        if (entry.isDirectory || entry.name.startsWith("__MACOSX/") || fileName.startsWith("._")) continue
                        val dest = File(folder, entry.name.removePrefix(strip))
                        // Never outside the game's folder (a zip-slip name).
                        if (!dest.canonicalPath.startsWith(folder.canonicalPath + File.separator)) continue
                        writeAtomically(dest) { out -> zip.copyTo(out) }
                    }
                }
            }
            return
        }
        importZipRom(f)?.let { imported += it } ?: run { skipped += f.name }
    }

    /** The first ROM entry of a zip (macOS resource forks skipped), under its own file name. */
    private fun importZipRom(f: PickedFile): String? {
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

    /**
     * Deletes a game (a Fig game's whole folder); with `alsoSaves`, its `.sav` and save states
     * too (UI-SPEC 3.2 Remove).
     */
    fun remove(game: Game, alsoSaves: Boolean, statesFolders: List<File> = emptyList()) {
        if (game.isFolder) game.file.deleteRecursively() else game.file.delete()
        if (alsoSaves) {
            game.saveFile.delete()
            game.saveBackup.delete()
            statesFolders.forEach { it.deleteRecursively() }
        }
        rescan()
    }

    private fun uniqueFolder(name: String, parent: File): File {
        var candidate = File(parent, name)
        var n = 2
        // A loose .exe of the same title would share its .mcd: keep them apart too.
        while (candidate.exists() || File(parent, "${candidate.name}.exe").exists()) {
            candidate = File(parent, "$name $n")
            n++
        }
        return candidate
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

/** Neo Geo sets among zips (UI-SPEC 18), by their members' names. */
object NeoGeoSets {
    private val pRom = listOf(Regex(""".*\.(p1|sp2|ep1)$"""), Regex(""".*-p1\..*"""))

    /** A zip whose members include a P-ROM chip name (`*.p1`, `*.sp2`, `*.ep1`, `*-p1.*`). */
    fun isSet(members: List<String>): Boolean = members.any { m ->
        val name = m.substringAfterLast('/').lowercase()
        pRom.any { it.matches(name) }
    }
}

/** What a picked disc game is made of (UI-SPEC §14). */
private val FIG_DISC_EXTENSIONS = setOf("cue", "iso", "bin", "m3u")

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
