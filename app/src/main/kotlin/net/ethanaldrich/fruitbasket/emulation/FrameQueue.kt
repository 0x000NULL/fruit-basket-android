package net.ethanaldrich.fruitbasket.emulation

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * One finished frame on the frame queue (UI-SPEC 7): its picture and its audio, kept together so
 * the presenter can show the one and only then play the other.
 */
class QueuedFrame internal constructor(capacityBytes: Int) {
    /** RGBA8888, packed at [width]; position 0, limit = the frame's byte count. */
    val pixels: ByteBuffer = ByteBuffer.allocateDirect(capacityBytes).order(ByteOrder.nativeOrder())
    var width = 0
        private set
    var height = 0
        private set

    /** The loop's per-frame signal (Starfruit: the Rumble Pak's motor), read right after the frame ran. */
    var signal = false

    /** Interleaved stereo; the first [audioFrames] frames are this frame's sound. */
    var audio = ShortArray(2 * 1024)
        private set
    var audioFrames = 0
        private set

    /** Copies `width * height * 4` bytes of `src` from its position. */
    fun setPicture(src: ByteBuffer, width: Int, height: Int) {
        val count = width * height * 4
        pixels.clear()
        val view = src.duplicate()
        view.limit(view.position() + count)
        pixels.put(view)
        pixels.flip()
        this.width = width
        this.height = height
    }

    fun clearAudio() {
        audioFrames = 0
    }

    /** Appends `frames` interleaved stereo frames of `src`, growing as needed. */
    fun appendAudio(src: ShortArray, frames: Int) {
        val need = (audioFrames + frames) * 2
        if (need > audio.size) audio = audio.copyOf(maxOf(need, audio.size * 2))
        System.arraycopy(src, 0, audio, audioFrames * 2, frames * 2)
        audioFrames += frames
    }
}

/**
 * The frame queue between the emulation thread (the producer, which runs ahead of the display)
 * and the presenter (the display's clock). iOS `FrameQueue`.
 *
 * Frames come from a pool allocated up front at the core's largest frame, `depth + 2` of them:
 * `depth` waiting, one being made and one being shown, so nothing is allocated while playing.
 * Thread-safe; the producer waits on [awaitRoom] while `depth` frames are waiting.
 */
class FrameQueue(val depth: Int, frameBytes: Int) {
    init {
        require(depth > 0) { "depth 0 is the lockstep loop, not a queue" }
    }

    private val lock = Object()
    private val free = ArrayDeque<QueuedFrame>()
    private val waiting = ArrayDeque<QueuedFrame>()

    init {
        repeat(depth + 2) { free.addLast(QueuedFrame(frameBytes)) }
    }

    /** Frames waiting to be shown. */
    val size: Int get() = synchronized(lock) { waiting.size }

    /** Producer: a frame to fill, or null while `depth` are already waiting. */
    fun obtain(): QueuedFrame? = synchronized(lock) {
        if (waiting.size >= depth) null else free.removeFirstOrNull()?.also { it.clearAudio() }
    }

    /** Producer: a filled frame joins the queue. */
    fun push(frame: QueuedFrame) = synchronized(lock) { waiting.addLast(frame) }

    /** Producer: a frame it obtained but won't push (a failed run_frame). */
    fun giveBack(frame: QueuedFrame) = recycle(frame)

    /** Presenter: the oldest waiting frame, or null when the queue is empty. */
    fun take(): QueuedFrame? = synchronized(lock) { waiting.removeFirstOrNull() }

    /** Presenter: a frame it has shown goes back to the pool, and the producer may run again. */
    fun recycle(frame: QueuedFrame) = synchronized(lock) {
        free.addLast(frame)
        lock.notifyAll()
    }

    /**
     * Drops the waiting frames (a state load, reset or rewind step: their picture and sound belong
     * to the old timeline). Returns how many were dropped.
     */
    fun flush(): Int = synchronized(lock) {
        val n = waiting.size
        while (waiting.isNotEmpty()) free.addLast(waiting.removeFirst())
        lock.notifyAll()
        n
    }

    /** Producer: waits up to `timeoutMs` for room (a frame taken or flushed), or for [wake]. */
    fun awaitRoom(timeoutMs: Long) = synchronized(lock) {
        if (waiting.size >= depth || free.isEmpty()) lock.wait(timeoutMs)
    }

    /** Producer: waits up to `timeoutMs` whatever the queue holds (paused), or for [wake]. */
    fun idle(timeoutMs: Long) = synchronized(lock) { lock.wait(timeoutMs) }

    /** Wakes a producer waiting in [awaitRoom] or [idle] (a job, pause, stop). */
    fun wake() = synchronized(lock) { lock.notifyAll() }
}
