package net.ethanaldrich.fruitbasket.emulation

import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.util.Log
import android.view.Choreographer
import net.ethanaldrich.fruitbasket.core.CoreError
import net.ethanaldrich.fruitbasket.core.CoreException
import net.ethanaldrich.fruitbasket.core.FruitCore
import net.ethanaldrich.fruitbasket.core.InputMask
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Runs one core on its own thread, paced by that thread's [Choreographer] (vsync), the way iOS
 * `EmulationLoop` uses a CADisplayLink on its loop thread.
 *
 * Each vsync runs as many core frames as the elapsed time owes at the core's exact rate
 * (`FbInfo.fps_num / fps_den`: GBA 59.73 Hz, NES NTSC 60.10 Hz, ...), so a 120 Hz display runs
 * about one core frame every other tick. After each frame it drains `audio_read` into the audio
 * ring and publishes the picture to the [FrameStore].
 *
 * Everything that touches the core happens on the loop thread. Other threads talk to it through
 * [setInput], [paused], [fastForward], [rewinding] and [perform].
 */
class EmulationLoop(val core: FruitCore, val audio: AudioRing) : Choreographer.FrameCallback {
    companion object {
        private const val TAG = "FruitBasket.loop"
        private const val REWIND_INTERVAL = 2L
        private const val SCRATCH_FRAMES = 1024
    }

    val frames = FrameStore()

    private val lock = Any()
    private val input = arrayOf(InputMask.NONE, InputMask.NONE)
    private var turbo = InputMask.NONE
    private var pausedFlag = false
    private var fastForwardFlag = false
    private var rewindingFlag = false
    private var rewindFrames = 0
    private val jobs = ArrayList<(FruitCore) -> Unit>()

    // Loop thread only.
    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var choreographer: Choreographer? = null
    private var lastNanos = 0L
    private var owed = 0.0
    private var frameCount = 0L
    private var rewind: RewindRing? = null
    private val scratch = ShortArray(SCRATCH_FRAMES * 2)
    private val fps = core.info.fps

    @Volatile private var running = false

    /** Called on the loop thread after a core error (the core is poisoned after FB_ERR_PANIC). */
    @Volatile var onError: ((CoreError) -> Unit)? = null

    // ---- Control (any thread) ----

    fun setInput(mask: InputMask, port: Int = 0) = synchronized(lock) {
        if (port < input.size) input[port] = mask
    }

    /** Port-1 buttons that auto-fire while held: pressed for 2 frames, released for 2. */
    fun setTurbo(mask: InputMask) = synchronized(lock) { turbo = mask }

    var paused: Boolean
        get() = synchronized(lock) { pausedFlag }
        set(value) = synchronized(lock) { pausedFlag = value }

    /** 2x: two core frames per owed frame, extra audio dropped. */
    var fastForward: Boolean
        get() = synchronized(lock) { fastForwardFlag }
        set(value) = synchronized(lock) { fastForwardFlag = value }

    /** While true, each owed frame steps back one snapshot instead of running forward. */
    var rewinding: Boolean
        get() = synchronized(lock) { rewindingFlag }
        set(value) = synchronized(lock) { rewindingFlag = value }

    /** Seconds of play the rewind ring currently holds. */
    val rewindSecondsKept: Double get() = synchronized(lock) { rewindFrames } / fps

    /** Starts (with a byte budget) or stops recording rewind snapshots. */
    fun setRewindRecording(budgetBytes: Int?) = perform {
        rewind = budgetBytes?.let { RewindRing(it) }
        publishRewindFrames()
    }

    /** Drops every snapshot. Loop thread only: call it from inside a [perform] job. */
    fun clearRewindOnLoopThread() {
        rewind?.clear()
        publishRewindFrames()
    }

    private fun publishRewindFrames() {
        val n = (rewind?.count ?: 0) * REWIND_INTERVAL.toInt()
        synchronized(lock) { rewindFrames = n }
    }

    /** Runs `job` on the loop thread before the next frame (save/load state, SRAM, reset...). */
    fun perform(job: (FruitCore) -> Unit) {
        synchronized(lock) { jobs.add(job) }
    }

    /**
     * Runs `job` on the loop thread now and waits for it (up to `timeoutMs`), even while paused.
     * Returns false on timeout or if the loop isn't running. Don't call it from the loop thread.
     */
    fun performSync(timeoutMs: Long = 2000, job: (FruitCore) -> Unit): Boolean {
        val h = handler ?: return false
        val done = CountDownLatch(1)
        h.post {
            try {
                job(core)
            } finally {
                done.countDown()
            }
        }
        return done.await(timeoutMs, TimeUnit.MILLISECONDS)
    }

    fun start() {
        if (thread != null) return
        val t = HandlerThread("FruitBasket.emulation", Process.THREAD_PRIORITY_DISPLAY)
        t.start()
        val h = Handler(t.looper)
        thread = t
        handler = h
        running = true
        val ready = CountDownLatch(1)
        h.post {
            // The highest practical priority (the iOS twin runs at QoS user-interactive): Pear's
            // run_frame waits on its own 3D render threads, so a descheduled loop thread costs a
            // whole frame. Falls back to the thread's DISPLAY priority if a device refuses it.
            try {
                Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_DISPLAY)
            } catch (e: Exception) {
                Log.w(TAG, "urgent display priority refused: $e")
            }
            choreographer = Choreographer.getInstance() // this thread's own instance
            choreographer!!.postFrameCallback(this)
            ready.countDown()
        }
        ready.await()
    }

    /**
     * Runs any jobs still queued (e.g. the final save write), then stops the frame callbacks and
     * lets the thread exit. The core is not touched afterwards. Waits up to 2 s.
     */
    fun stop() {
        val h = handler ?: return
        val t = thread
        val done = CountDownLatch(1)
        h.post {
            running = false
            choreographer?.removeFrameCallback(this)
            for (job in takeJobs()) job(core)
            done.countDown()
        }
        done.await(2, TimeUnit.SECONDS)
        t?.quitSafely()
        t?.join(2000)
        thread = null
        handler = null
    }

    private fun takeJobs(): List<(FruitCore) -> Unit> = synchronized(lock) {
        val copy = ArrayList(jobs)
        jobs.clear()
        copy
    }

    // ---- Loop thread ----

    override fun doFrame(frameTimeNanos: Long) {
        if (!running) return
        choreographer?.postFrameCallback(this)

        for (job in takeJobs()) job(core)
        val ports: Array<InputMask>
        val turboMask: InputMask
        val isPaused: Boolean
        val ff: Boolean
        val rew: Boolean
        synchronized(lock) {
            ports = input.copyOf()
            turboMask = turbo
            isPaused = pausedFlag
            ff = fastForwardFlag
            rew = rewindingFlag
        }

        val now = frameTimeNanos
        val last = lastNanos
        lastNanos = now
        if (last == 0L || isPaused) {
            owed = 0.0
            return
        }
        // Owe frames for the elapsed time; never more than 3 per tick (after a hitch, drop time
        // instead of spiralling).
        owed = minOf(owed + (now - last) / 1e9 * fps, 3.0)
        var toRun = owed.toInt()
        owed -= toRun
        if (ff) toRun *= 2
        if (toRun <= 0) return

        val ring = rewind
        if (rew && ring != null) {
            stepBack(ring, toRun)
            return
        }

        for (i in 0 until toRun) {
            applyInput(ports, turboMask)
            frameCount++
            try {
                core.runFrame()
                // A snapshot that fails just leaves a gap; it must not stop the game.
                if (ring != null && frameCount % REWIND_INTERVAL == 0L) {
                    runCatching { core.saveState() }.getOrNull()?.let {
                        ring.push(it)
                        publishRewindFrames()
                    }
                }
            } catch (e: CoreException) {
                Log.e(TAG, "run_frame: ${e.error}")
                paused = true
                onError?.invoke(e.error)
                return
            }
            // In fast-forward only every other frame's audio is kept.
            drainAudio(keep = !ff || i % 2 == 0)
        }
        republish()
        // Cap latency at ~100 ms if the device fell behind.
        audio.trim(AudioOutput.SAMPLE_RATE / 10)
    }

    /** Copies the core's current picture to [frames]. Loop thread only (from a [perform] job). */
    fun republish() {
        val (w, h) = core.frameSize
        frames.publish(core.framebuffer(), w, h)
    }

    /**
     * Rewind: for each owed frame, load the newest snapshot and run one frame (no input) so the
     * picture shows it. Each snapshot is two frames apart, so play runs backwards at about
     * normal speed. The audio is discarded.
     */
    private fun stepBack(ring: RewindRing, steps: Int) {
        var moved = false
        for (i in 0 until steps) {
            val snapshot = ring.pop() ?: break
            try {
                core.loadState(snapshot)
                for (port in 0 until core.info.ports) core.setInput(port, InputMask.NONE)
                core.runFrame()
                moved = true
            } catch (e: CoreException) {
                Log.e(TAG, "rewind step: ${e.error}")
                ring.clear()
                break
            }
            drainAudio(keep = false)
        }
        publishRewindFrames()
        if (moved) republish()
    }

    /** Sets every port's mask for the next frame, with turbo buttons released on alternate pairs. */
    private fun applyInput(ports: Array<InputMask>, turboMask: InputMask) {
        for (port in 0 until minOf(core.info.ports, ports.size)) {
            var mask = ports[port]
            if (port == 0 && (frameCount / 2) % 2 == 1L) mask -= turboMask
            core.setInput(port, mask)
        }
    }

    private fun drainAudio(keep: Boolean) {
        while (true) {
            val n = core.readAudio(scratch, SCRATCH_FRAMES)
            if (keep && n > 0) audio.write(scratch, n)
            if (n < SCRATCH_FRAMES) break
        }
    }
}
