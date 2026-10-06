package net.ethanaldrich.fruitbasket.emulation

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * The latest RGBA picture, handed from the emulation thread to the renderer (iOS `FrameStore`).
 *
 * The core's framebuffer is only valid until its next `run_frame`, so the emulation thread copies
 * each finished frame here and the GL view uploads the newest one when it draws.
 */
class FrameStore {
    private var pixels: ByteBuffer = ByteBuffer.allocateDirect(0)
    var width = 0
        private set
    var height = 0
        private set
    private var generation = 0L
    private val lock = Any()

    /** Emulation thread. `src` holds `width * height * 4` bytes from its position. */
    fun publish(src: ByteBuffer, width: Int, height: Int) {
        val count = width * height * 4
        synchronized(lock) {
            if (pixels.capacity() < count) {
                pixels = ByteBuffer.allocateDirect(count).order(ByteOrder.nativeOrder())
            }
            pixels.clear()
            val view = src.duplicate()
            view.limit(view.position() + count)
            pixels.put(view)
            pixels.flip()
            this.width = width
            this.height = height
            generation++
        }
    }

    /**
     * Render thread. Calls `body` with the newest picture if it is newer than `since`, and
     * returns its generation. `body` must not keep the buffer.
     */
    fun read(since: Long, body: (pixels: ByteBuffer, width: Int, height: Int) -> Unit): Long =
        synchronized(lock) {
            if (generation == since || width <= 0) return since
            body(pixels.duplicate(), width, height)
            generation
        }
}
