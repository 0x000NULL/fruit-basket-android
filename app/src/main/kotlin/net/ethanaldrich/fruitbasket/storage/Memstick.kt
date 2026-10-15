package net.ethanaldrich.fruitbasket.storage

import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Kumquat's memory stick (UI-SPEC 20): `<root>/Kumquat/ms0` is `ms0:/` for every PSP game, with
 * saves in `PSP/SAVEDATA/<save>/`. It lives in the app's private storage, which no file manager
 * shows, so Settings › Storage exports it as a zip and imports one; and after a game saves, each
 * save folder that changed is copied to `Kumquat/ms0-backup`, so a crash mid-save keeps the last
 * complete one. Plain files, so the JVM tests cover it.
 *
 * The core writes the stick only inside its own calls (CORE-ABI v1.6: quiet between calls), so a
 * backup or an export taken on the emulation thread between frames, or with no game running, sees
 * whole files. An import writes into it only when no game is running.
 */
class Memstick(val folder: File, val backupFolder: File = File(folder.parentFile, "ms0-backup")) {
    companion object {
        const val SAVEDATA = "PSP/SAVEDATA"

        /** A zip's top folder for the stick: the export's own, and what an import looks for. */
        private const val ZIP_ROOT = "ms0/"
    }

    private val saves get() = File(folder, SAVEDATA)

    /** The newest modification time of anything in `dir` (the folder itself included). */
    private fun newest(dir: File): Long = dir.walkTopDown().maxOfOrNull { it.lastModified() } ?: 0L

    /**
     * Copies each save folder that changed since its last backup to `ms0-backup/PSP/SAVEDATA/`,
     * whole (a save's files belong together). Returns the folders copied. Emulation thread, between
     * frames.
     */
    fun backUpChangedSaves(): List<String> {
        val dirs = saves.listFiles { f -> f.isDirectory } ?: return emptyList()
        val copied = mutableListOf<String>()
        for (dir in dirs) {
            val dest = File(backupFolder, "$SAVEDATA/${dir.name}")
            if (dest.isDirectory && newest(dest) >= newest(dir)) continue
            val tmp = File(dest.parentFile, ".${dir.name}.tmp")
            tmp.deleteRecursively()
            if (!dir.copyRecursively(tmp, overwrite = true)) continue
            dest.deleteRecursively()
            if (tmp.renameTo(dest)) copied += dir.name else tmp.deleteRecursively()
        }
        return copied
    }

    /** Files on the stick, for Settings › Storage ("12 saves"). */
    fun saveCount(): Int = saves.listFiles { f -> f.isDirectory }?.size ?: 0

    /**
     * The whole stick as a zip under `ms0/` (`ms0/PSP/SAVEDATA/...`), the layout a PSP or the
     * desktop's stick folder has. Returns the files written.
     */
    fun export(out: OutputStream): Int {
        var n = 0
        ZipOutputStream(out).use { zip ->
            for (f in folder.walkTopDown().filter { it.isFile }.sortedBy { it.path }) {
                zip.putNextEntry(ZipEntry(ZIP_ROOT + f.relativeTo(folder).invariantSeparatorsPath).apply { time = f.lastModified() })
                f.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
                n++
            }
        }
        return n
    }

    /**
     * Imports a stick zip: an export (`ms0/...`), a stick's own top (`PSP/...`), or one save
     * folder (`<save>/PARAM.SFO`, put under `PSP/SAVEDATA`). Files with the same path are replaced,
     * everything else on the stick stays. Never writes outside the stick (a zip-slip name is
     * skipped). Returns the files written; 0 means the zip held nothing for the stick. Call it
     * only while no game is running.
     */
    fun import(open: () -> InputStream): Int {
        val names = ZipInputStream(open()).use { zip ->
            generateSequence { zip.nextEntry }.filter { !it.isDirectory }.map { it.name }.toList()
        }.filter { !it.startsWith("__MACOSX/") && !it.substringAfterLast('/').startsWith("._") }
        val prefix = when {
            names.any { it.startsWith(ZIP_ROOT) } -> ZIP_ROOT
            names.any { it.startsWith("PSP/") } -> ""
            names.any { it.substringAfterLast('/').equals("PARAM.SFO", ignoreCase = true) } -> null
            else -> return 0
        }
        var n = 0
        val root = folder.canonicalFile
        ZipInputStream(open()).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                if (e.isDirectory || e.name !in names) continue
                val rel = when (prefix) {
                    null -> "$SAVEDATA/${e.name}" // one save folder (or a few)
                    else -> if (e.name.startsWith(prefix)) e.name.removePrefix(prefix) else continue
                }
                val dest = File(root, rel)
                if (!dest.canonicalPath.startsWith(root.path + File.separator)) continue
                writeAtomically(dest) { out -> zip.copyTo(out) }
                if (e.time > 0) dest.setLastModified(e.time)
                n++
            }
        }
        return n
    }
}
