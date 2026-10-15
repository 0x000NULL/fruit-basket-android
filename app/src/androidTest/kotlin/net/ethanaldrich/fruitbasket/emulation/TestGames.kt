package net.ethanaldrich.fruitbasket.emulation

import androidx.test.platform.app.InstrumentationRegistry
import net.ethanaldrich.fruitbasket.core.Fruit
import net.ethanaldrich.fruitbasket.core.KumquatCore
import net.ethanaldrich.fruitbasket.storage.Game
import net.ethanaldrich.fruitbasket.storage.GameStore
import java.io.File

/** A golden ROM (androidTest assets `test-roms/`) imported into a scratch [GameStore]. */
class TestGames(name: String) {
    private val ctx = InstrumentationRegistry.getInstrumentation()
    val root = File(ctx.targetContext.cacheDir, "games-$name").apply { deleteRecursively() }
    val store = GameStore(root, KumquatCore::probe)

    fun rom(path: String): ByteArray = ctx.context.assets.open("test-roms/$path").use { it.readBytes() }

    fun game(path: String): Game {
        val name = File(path).name
        val fruit = Fruit.forExtension(File(path).extension)!!
        val dest = File(store.gamesFolder(fruit), name)
        dest.writeBytes(rom(path))
        store.rescan()
        return Game(fruit, dest)
    }

    /**
     * A Fig disc game: the asset folder `ps1/fig-test-disc` copied into `Fig/games/<title>/`,
     * or into `<title>/Disc N/` for each of `discs` > 1 (a multi-disc game of identical discs).
     */
    fun discGame(title: String = "fig-test-disc", discs: Int = 1): Game {
        val dir = "ps1/fig-test-disc"
        val names = ctx.context.assets.list("test-roms/$dir")!!.toList()
        val folder = File(store.gamesFolder(Fruit.FIG), title)
        for (n in 1..discs) {
            val dest = if (discs == 1) folder else File(folder, "Disc $n")
            dest.mkdirs()
            for (name in names) File(dest, name).writeBytes(rom("$dir/$name"))
        }
        store.rescan()
        return Game(Fruit.FIG, folder)
    }

    /** The test disc's files in a scratch folder, for FigCore.boot. */
    fun discFiles(): List<File> = discGame("scratch-disc").let { net.ethanaldrich.fruitbasket.storage.FigLayout.discs(it.file).single().files }

    fun session(path: String) = PlaySession(game(path), store)

    fun cleanUp() {
        root.deleteRecursively()
    }
}
