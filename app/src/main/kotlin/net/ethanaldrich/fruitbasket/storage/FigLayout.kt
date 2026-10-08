package net.ethanaldrich.fruitbasket.storage

import java.io.File

/** One disc of a Fig game: its label in the picker and the files `create_disc` takes. */
data class Disc(val label: String, val files: List<File>)

/**
 * How a Fig (PS1) game is laid out in `Fig/games/` (UI-SPEC §14, agreed with IOS):
 *
 * - A loose `.exe` is a game (homebrew, test programs), booted with `fb_fig_create`.
 * - A disc game is a folder `<Title>/` holding one cue and the files its FILE lines name, or a
 *   lone .iso or .bin.
 * - Multi-disc: an `.m3u` in the folder lists the cues relative to it and wins; otherwise each
 *   subfolder whose name contains "Disc N" (case-insensitive) is a disc, sorted by N, labelled by
 *   its folder name.
 *
 * Plain files, so the JVM tests cover it.
 */
object FigLayout {
    private val DISC_N = Regex("""disc\s*(\d+)""", RegexOption.IGNORE_CASE)
    private val IMAGE_EXTENSIONS = setOf("iso", "bin")

    /** A folder name that marks one disc of a multi-disc game ("Disc 2", "CD1 - disc 1"). */
    fun isDiscFolder(name: String) = DISC_N.containsMatchIn(name)

    /** The discs of a game folder, in order; empty if it holds no complete disc. */
    fun discs(folder: File): List<Disc> {
        if (!folder.isDirectory) return emptyList()
        val children = folder.listFiles()?.sortedBy { it.name.lowercase() } ?: return emptyList()
        children.firstOrNull { it.isFile && it.extension.equals("m3u", true) }?.let { return fromM3u(it) }
        val numbered = children.filter { it.isDirectory }
            .mapNotNull { d -> DISC_N.find(d.name)?.groupValues?.get(1)?.toIntOrNull()?.let { it to d } }
            .sortedBy { it.first }
        if (numbered.isNotEmpty()) {
            val discs = numbered.map { (_, d) -> discFiles(d)?.let { Disc(d.name, it) } }
            // One missing disc and the game isn't complete.
            return if (discs.all { it != null }) discs.filterNotNull() else emptyList()
        }
        return listOfNotNull(discFiles(folder)?.let { Disc(folder.name, it) })
    }

    /** The playlist's cues, each with its files; empty if any is missing. */
    private fun fromM3u(m3u: File): List<Disc> {
        val discs = m3u.readLines()
            .map { it.trim().removePrefix("\uFEFF") }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .map { line ->
                val cue = File(m3u.parentFile, line.replace('\\', '/'))
                cueFiles(cue)?.let { Disc(cue.nameWithoutExtension, it) }
            }
        return if (discs.isNotEmpty() && discs.all { it != null }) discs.filterNotNull() else emptyList()
    }

    /** One disc in `dir`: its cue and the cue's files, or a lone .iso / .bin. */
    fun discFiles(dir: File): List<File>? {
        val files = dir.listFiles()?.filter { it.isFile }?.sortedBy { it.name.lowercase() } ?: return null
        files.firstOrNull { it.extension.equals("cue", true) }?.let { return cueFiles(it) }
        return files.singleOrNull { it.extension.lowercase() in IMAGE_EXTENSIONS }?.let { listOf(it) }
    }

    /** The cue and every file its FILE lines name, found case-insensitively beside it; null if one is missing. */
    fun cueFiles(cue: File): List<File>? {
        if (!cue.isFile) return null
        val dir = cue.parentFile ?: return null
        val byName = dir.listFiles()?.filter { it.isFile }?.associateBy { it.name.lowercase() } ?: return null
        val named = fileNames(cue.readText()).map { byName[it.lowercase()] ?: return null }
        return if (named.isEmpty()) null else listOf(cue) + named.distinct()
    }

    /**
     * The file names a cue's FILE lines give: the quoted name, or the bare token, before the
     * file type, without directories.
     */
    fun fileNames(cue: String): List<String> = cue.lineSequence()
        .map { it.trim() }
        .filter { it.length > 5 && it.substring(0, 5).equals("FILE ", ignoreCase = true) }
        .mapNotNull { line ->
            val rest = line.substring(5).trim()
            val name = if (rest.startsWith('"')) rest.drop(1).substringBefore('"') else rest.substringBefore(' ')
            name.replace('\\', '/').substringAfterLast('/').takeIf { it.isNotEmpty() }
        }
        .toList()

    /** The files a cue names that `available` (file names) doesn't have, for the import result. */
    fun missing(cue: String, available: Collection<String>): List<String> {
        val have = available.map { it.lowercase() }.toSet()
        return fileNames(cue).filter { it.lowercase() !in have }
    }
}
