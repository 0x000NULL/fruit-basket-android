package net.ethanaldrich.fruitbasket.emulation

import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Single-producer / single-consumer ring of interleaved stereo 16-bit frames (iOS `AudioRing`).
 *
 * The emulation thread writes (after each `run_frame`; CORE-ABI cores are single-threaded); the
 * audio thread reads. The reader only ever *tries* the lock and plays silence for that buffer
 * when it is contended, so it never blocks on the emulation thread.
 */
class AudioRing(val capacityFrames: Int) {
    private val storage = ShortArray(capacityFrames * 2)
    private var readIndex = 0 // in frames
    private var count = 0 // in frames
    private val lock = ReentrantLock()

    /** Frames currently buffered (approximate; for latency control). */
    val bufferedFrames: Int get() = lock.withLock { count }

    /** Producer. Appends up to the free space and drops the rest (newest). */
    fun write(src: ShortArray, frames: Int): Int = lock.withLock {
        val n = minOf(frames, capacityFrames - count)
        var writeIndex = (readIndex + count) % capacityFrames
        var done = 0
        while (done < n) {
            val chunk = minOf(n - done, capacityFrames - writeIndex)
            System.arraycopy(src, done * 2, storage, writeIndex * 2, chunk * 2)
            writeIndex = (writeIndex + chunk) % capacityFrames
            done += chunk
        }
        count += n
        n
    }

    /** Producer. Throws away buffered frames beyond `keep` (oldest first), to cap latency. */
    fun trim(keep: Int) = lock.withLock {
        if (count > keep) {
            readIndex = (readIndex + count - keep) % capacityFrames
            count = keep
        }
    }

    /**
     * Consumer (audio thread). Fills `out` with up to `frames` interleaved frames and zero-fills
     * the rest. Never blocks. Returns the frames that were real audio.
     */
    fun read(out: ShortArray, frames: Int): Int {
        if (!lock.tryLock()) {
            out.fill(0, 0, frames * 2)
            return 0
        }
        val n: Int
        try {
            n = minOf(frames, count)
            var done = 0
            while (done < n) {
                val f = (readIndex + done) % capacityFrames
                val chunk = minOf(n - done, capacityFrames - f)
                System.arraycopy(storage, f * 2, out, done * 2, chunk * 2)
                done += chunk
            }
            readIndex = (readIndex + n) % capacityFrames
            count -= n
        } finally {
            lock.unlock()
        }
        if (n < frames) out.fill(0, n * 2, frames * 2)
        return n
    }
}
