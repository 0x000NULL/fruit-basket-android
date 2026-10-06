package net.ethanaldrich.fruitbasket.library

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import net.ethanaldrich.fruitbasket.storage.Game
import net.ethanaldrich.fruitbasket.storage.writeAtomically
import java.io.File
import java.time.Instant

/**
 * Per-game history: last played, play time, play count, and the ROM's SHA-1 (which keys covers
 * and save states). `lastPlayed` is ISO-8601, as iOS writes it.
 */
@Serializable
data class LibraryRecord(
    val lastPlayed: String? = null,
    val playSeconds: Double = 0.0,
    val playCount: Int = 0,
    val sha1: String? = null,
) {
    val lastPlayedInstant: Instant? get() = lastPlayed?.let { runCatching { Instant.parse(it) }.getOrNull() }
}

/** Accumulates play time across pauses. Pure, so tests drive it with fixed times (ms). */
class PlayClock {
    var accumulatedMs = 0L
        private set
    private var runningSince: Long? = null

    val isRunning get() = runningSince != null

    fun resume(now: Long = System.currentTimeMillis()) {
        if (runningSince == null) runningSince = now
    }

    fun pause(now: Long = System.currentTimeMillis()) {
        runningSince?.let { accumulatedMs += maxOf(0L, now - it) }
        runningSince = null
    }

    fun elapsedMs(now: Long = System.currentTimeMillis()): Long =
        accumulatedMs + (runningSince?.let { maxOf(0L, now - it) } ?: 0L)
}

/**
 * The library's history, a small JSON file in app-private storage, keyed by the game's relative
 * path, plus captured covers (`Covers/<sha1>.png`). iOS `LibraryIndex`.
 */
class LibraryIndex(folder: File) {
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true }
    private val recordsSerializer = MapSerializer(String.serializer(), LibraryRecord.serializer())
    val file = File(folder.apply { mkdirs() }, "library.json")
    val coversFolder = File(folder, "Covers").apply { mkdirs() }

    var records: Map<String, LibraryRecord> = load()
        private set

    /** Bumped on every change (covers too). */
    var version = 0
        private set

    /** Called after every change, on the thread that made it (the main thread in the app). */
    var onChange: (() -> Unit)? = null

    private fun load(): Map<String, LibraryRecord> = try {
        if (file.isFile) json.decodeFromString(recordsSerializer, file.readText()) else emptyMap()
    } catch (_: Exception) {
        emptyMap()
    }

    fun record(game: Game) = records[game.relativePath] ?: LibraryRecord()

    /** A play session began. */
    fun markStarted(game: Game, sha1: String, now: Instant = Instant.now()) = update(game) {
        it.copy(lastPlayed = now.toString(), playCount = it.playCount + 1, sha1 = sha1)
    }

    /** Adds play time (called with deltas on pause, background and quit). */
    fun addPlayTime(seconds: Double, game: Game, now: Instant = Instant.now()) {
        if (seconds <= 0) return
        update(game) { it.copy(playSeconds = it.playSeconds + seconds, lastPlayed = now.toString()) }
    }

    fun remove(game: Game) {
        records[game.relativePath]?.sha1?.let { coverFile(it).delete() }
        records = records - game.relativePath
        save()
    }

    // ---- Covers (UI-SPEC 3.1: the first title frame stands in for box art) ----

    fun coverFile(sha1: String) = File(coversFolder, "$sha1.png")

    fun cover(game: Game): File? = record(game).sha1?.let(::coverFile)?.takeIf { it.isFile }

    fun hasCover(sha1: String) = coverFile(sha1).isFile

    fun saveCover(png: ByteArray, sha1: String) {
        writeAtomically(coverFile(sha1)) { it.write(png) }
        version++
        onChange?.invoke()
    }

    private fun update(game: Game, change: (LibraryRecord) -> LibraryRecord) {
        records = records + (game.relativePath to change(record(game)))
        save()
    }

    private fun save() {
        version++
        // Sorted keys keep the file diffable; the explicit serializer because TreeMap isn't one.
        val text = json.encodeToString(recordsSerializer, records.toSortedMap())
        writeAtomically(file) { it.write(text.toByteArray()) }
        onChange?.invoke()
    }
}
