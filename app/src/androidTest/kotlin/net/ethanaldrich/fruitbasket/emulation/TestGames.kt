package net.ethanaldrich.fruitbasket.emulation

import androidx.test.platform.app.InstrumentationRegistry
import net.ethanaldrich.fruitbasket.core.Fruit
import net.ethanaldrich.fruitbasket.storage.Game
import net.ethanaldrich.fruitbasket.storage.GameStore
import java.io.File

/** A golden ROM (androidTest assets `test-roms/`) imported into a scratch [GameStore]. */
class TestGames(name: String) {
    private val ctx = InstrumentationRegistry.getInstrumentation()
    val root = File(ctx.targetContext.cacheDir, "games-$name").apply { deleteRecursively() }
    val store = GameStore(root)

    fun rom(path: String): ByteArray = ctx.context.assets.open("test-roms/$path").use { it.readBytes() }

    fun game(path: String): Game {
        val name = File(path).name
        val fruit = Fruit.forExtension(File(path).extension)!!
        val dest = File(store.gamesFolder(fruit), name)
        dest.writeBytes(rom(path))
        store.rescan()
        return Game(fruit, dest)
    }

    fun session(path: String) = PlaySession(game(path), store)

    fun cleanUp() {
        root.deleteRecursively()
    }
}
