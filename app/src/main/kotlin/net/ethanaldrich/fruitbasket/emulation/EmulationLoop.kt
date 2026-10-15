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
 * Runs one core, paced by a [Choreographer] (vsync) on its own thread, the way iOS
 * `EmulationLoop` uses a CADisplayLink on its loop thread. Two modes (UI-SPEC 7):
 *
 * - **Lockstep** (`queueDepth` 0, every fruit but the heavy ones): each vsync runs as many core
 *   frames as the elapsed time owes at the core's exact rate (`FbInfo.fps_num / fps_den`: GBA
 *   59.73 Hz, NES NTSC 60.10 Hz, ...), so a 120 Hz display runs about one core frame every other
 *   tick. After each frame it drains `audio_read` into the audio ring and publishes the picture to
 *   the [FrameStore]. Everything that touches the core happens on the loop thread.
 * - **Frame queue** (`queueDepth` > 0, Kumquat): the core runs on its own emulation thread,
 *   **ahead of the display**: it makes a frame whenever fewer than `queueDepth` finished frames
 *   are waiting, and waits otherwise. The vsync thread is then only the presenter: per owed tick
 *   it takes one frame (two under fast-forward, keeping only the first one's audio), shows its
 *   picture and only then feeds its audio; an empty queue shows the last picture again. A heavy
 *   frame is absorbed by the lead instead of stuttering, at 1-2 frames of input lag. Everything
 *   that touches the core happens on the emulation thread.
 *
 * Other threads talk to it through [setInput], [paused], [fastForward], [rewinding] and [perform].
 * Jobs run on the thread that owns the core, between two frames.
 */
class EmulationLoop(
    val core: FruitCore,
    val audio: AudioRing,
    /** Finished frames the emulation may run ahead of the display; 0 is the lockstep loop. */
    val queueDepth: Int = 0,
) : Choreographer.FrameCallback {
    companion object {
        private const val TAG = "FruitBasket.loop"
        private const val REWIND_INTERVAL = 2L
        private const val SCRATCH_FRAMES = 1024

        /** The producer's longest wait before it looks at its jobs and flags again. */
        private const val IDLE_WAIT_MS = 50L
    }

    val frames = FrameStore()

    /** The frame queue, or null in lockstep. */
    val queue: FrameQueue? = if (queueDepth > 0) {
        FrameQueue(queueDepth, core.display.maxWidth * core.display.maxHeight * 4)
    } else {
        null
    }

    private val lock = Any()
    private val input = arrayOf(InputMask.NONE, InputMask.NONE, InputMask.NONE, InputMask.NONE)
    private var turbo = InputMask.NONE
    private var pausedFlag = false
    private var fastForwardFlag = false
    private var rewindingFlag = false
    private var rewindFrames = 0
    private val jobs = ArrayList<(FruitCore) -> Unit>()

    /** Queue mode: rewind steps the presenter owes the emulation thread. */
    private var rewindSteps = 0

    // Vsync thread only.
    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var choreographer: Choreographer? = null
    private var lastNanos = 0L
    private var owed = 0.0

    // The thread that owns the core (the vsync thread in lockstep, the emulation thread in queue
    // mode).
    private var frameCount = 0L
    private var rewind: RewindRing? = null
    private val scratch = ShortArray(SCRATCH_FRAMES * 2)
    private val fps = core.info.fps

    /** Queue mode: the emulation thread. */
    private var producer: Thread? = null

    @Volatile private var running = false

    /**
     * Read on the core's thread right after each frame runs (Starfruit: `rumble(0)`), and carried
     * with that frame through the queue (UI-SPEC 21). Set before [start].
     */
    var frameSignal: ((FruitCore) -> Boolean)? = null

    /**
     * Called on the vsync thread when the presented frame's signal changes (with the queue off,
     * the frame just run's).
     */
    @Volatile var onSignal: ((Boolean) -> Unit)? = null
    private var shownSignal = false

    /** Called on the core's thread after a core error (the core is poisoned after FB_ERR_PANIC). */
    @Volatile var onError: ((CoreError) -> Unit)? = null

    // ---- Control (any thread) ----

    fun setInput(mask: InputMask, port: Int = 0) = synchronized(lock) {
        if (port < input.size) input[port] = mask
    }

    /** Port-1 buttons that auto-fire while held: pressed for 2 frames, released for 2. */
    fun setTurbo(mask: InputMask) = synchronized(lock) { turbo = mask }

    var paused: Boolean
        get() = synchronized(lock) { pausedFlag }
        set(value) {
            synchronized(lock) { pausedFlag = value }
            queue?.wake()
        }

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

    /** Drops every snapshot. Core thread only: call it from inside a [perform] job. */
    fun clearRewindOnLoopThread() {
        rewind?.clear()
        publishRewindFrames()
    }

    private fun publishRewindFrames() {
        val n = (rewind?.count ?: 0) * REWIND_INTERVAL.toInt()
        synchronized(lock) { rewindFrames = n }
    }

    /** Runs `job` on the core's thread before the next frame (save/load state, SRAM, reset...). */
    fun perform(job: (FruitCore) -> Unit) {
        synchronized(lock) { jobs.add(job) }
        queue?.wake()
    }

    /**
     * Runs `job` on the core's thread now and waits for it (up to `timeoutMs`), even while paused.
     * Returns false on timeout or if the loop isn't running. Don't call it from the core's thread.
     */
    fun performSync(timeoutMs: Long = 2000, job: (FruitCore) -> Unit): Boolean {
        val done = CountDownLatch(1)
        val wrapped: (FruitCore) -> Unit = { c ->
            try {
                job(c)
            } finally {
                done.countDown()
            }
        }
        if (queue != null) {
            if (producer == null) return false
            perform(wrapped)
        } else {
            val h = handler ?: return false
            h.post { wrapped(core) }
        }
        return done.await(timeoutMs, TimeUnit.MILLISECONDS)
    }

    fun start() {
        if (thread != null) return
        // In lockstep the vsync thread is the emulation thread too.
        val t = HandlerThread(if (queue == null) "FruitBasket.emulation" else "FruitBasket.vsync", Process.THREAD_PRIORITY_DISPLAY)
        t.start()
        val h = Handler(t.looper)
        thread = t
        handler = h
        running = true
        if (queue != null) {
            producer = Thread(::produce, "FruitBasket.emulation").also { it.start() }
        }
        val ready = CountDownLatch(1)
        h.post {
            // The highest practical priority (the iOS twin runs at QoS user-interactive): Pear's
            // run_frame waits on its own 3D render threads, so a descheduled loop thread costs a
            // whole frame. Falls back to the thread's DISPLAY priority if a device refuses it.
            urgentPriority()
            choreographer = Choreographer.getInstance() // this thread's own instance
            choreographer!!.postFrameCallback(this)
            ready.countDown()
        }
        ready.await()
    }

    private fun urgentPriority() {
        try {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_DISPLAY)
        } catch (e: Exception) {
            Log.w(TAG, "urgent display priority refused: $e")
        }
    }

    /**
     * Runs any jobs still queued (e.g. the final save write), then stops the frame callbacks and
     * lets the threads exit. The core is not touched afterwards. Waits up to 2 s.
     */
    fun stop() {
        val h = handler ?: return
        val t = thread
        val done = CountDownLatch(1)
        h.post {
            running = false
            choreographer?.removeFrameCallback(this)
            if (queue == null) for (job in takeJobs()) job(core)
            done.countDown()
        }
        done.await(2, TimeUnit.SECONDS)
        producer?.let { p ->
            // It runs what's left of the jobs on its way out.
            queue?.wake()
            p.join(2000)
        }
        producer = null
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

    private class Flags(val ports: Array<InputMask>, val turbo: InputMask, val paused: Boolean, val ff: Boolean, val rew: Boolean)

    private fun flags(): Flags = synchronized(lock) {
        Flags(input.copyOf(), turbo, pausedFlag, fastForwardFlag, rewindingFlag)
    }

    /** Vsync: frames owed for the time since the last tick; 0 while paused. */
    private fun owedFrames(frameTimeNanos: Long, paused: Boolean): Int {
        val last = lastNanos
        lastNanos = frameTimeNanos
        if (last == 0L || paused) {
            owed = 0.0
            return 0
        }
        // Owe frames for the elapsed time; never more than 3 per tick (after a hitch, drop time
        // instead of spiralling).
        owed = minOf(owed + (frameTimeNanos - last) / 1e9 * fps, 3.0)
        val n = owed.toInt()
        owed -= n
        return n
    }

    // ---- Vsync thread ----

    override fun doFrame(frameTimeNanos: Long) {
        if (!running) return
        choreographer?.postFrameCallback(this)
        if (queue != null) {
            present(queue, frameTimeNanos)
            return
        }

        for (job in takeJobs()) job(core)
        val f = flags()
        var toRun = owedFrames(frameTimeNanos, f.paused)
        if (f.ff) toRun *= 2
        if (toRun <= 0) return

        val ring = rewind
        if (f.rew && ring != null) {
            stepBack(ring, toRun)
            return
        }

        for (i in 0 until toRun) {
            if (!runOne(f, ring)) return
            // In fast-forward only every other frame's audio is kept.
            drainAudio(keep = !f.ff || i % 2 == 0)
        }
        frameSignal?.let { showSignal(it(core)) }
        republish()
        // Cap latency at ~100 ms if the device fell behind.
        audio.trim(AudioOutput.SAMPLE_RATE / 10)
    }

    /**
     * Queue mode, the presenter: per owed tick, one frame from the queue (two under fast-forward,
     * keeping only the first one's audio): its picture is shown, then its audio fed. An empty
     * queue leaves the last picture up. While rewinding it hands the ticks to the emulation thread.
     */
    private fun present(queue: FrameQueue, frameTimeNanos: Long) {
        val f = flags()
        val ticks = owedFrames(frameTimeNanos, f.paused)
        if (ticks <= 0) return
        if (f.rew && rewind != null) {
            synchronized(lock) { rewindSteps += ticks }
            queue.wake()
            return
        }
        for (i in 0 until ticks) {
            val first = queue.take() ?: break
            showAndPlay(queue, first, keepAudio = true)
            if (f.ff) queue.take()?.let { showAndPlay(queue, it, keepAudio = false) }
        }
        audio.trim(AudioOutput.SAMPLE_RATE / 10)
    }

    private fun showAndPlay(queue: FrameQueue, frame: QueuedFrame, keepAudio: Boolean) {
        frames.publish(frame.pixels, frame.width, frame.height)
        if (keepAudio && frame.audioFrames > 0) audio.write(frame.audio, frame.audioFrames)
        if (frameSignal != null) showSignal(frame.signal)
        queue.recycle(frame)
    }

    /** Vsync thread: tells [onSignal] when the shown frame's signal changes. */
    private fun showSignal(on: Boolean) {
        if (on == shownSignal) return
        shownSignal = on
        onSignal?.invoke(on)
    }

    // ---- Queue mode: the emulation thread ----

    private fun produce() {
        urgentPriority()
        val queue = queue!!
        while (running) {
            for (job in takeJobs()) job(core)
            val f = flags()
            val steps = synchronized(lock) { rewindSteps.also { rewindSteps = 0 } }
            val ring = rewind
            if (steps > 0 && ring != null) {
                stepBack(ring, steps)
                continue
            }
            if (f.paused) {
                waitWhilePaused(queue)
                continue
            }
            val frame = queue.obtain()
            if (frame == null) {
                queue.awaitRoom(IDLE_WAIT_MS)
                continue
            }
            if (!runOne(f, ring)) {
                queue.giveBack(frame)
                continue
            }
            frame.signal = frameSignal?.invoke(core) ?: false
            val (w, h) = core.frameSize
            frame.setPicture(core.framebuffer(), w, h)
            while (true) {
                val n = core.readAudio(scratch, SCRATCH_FRAMES)
                if (n > 0) frame.appendAudio(scratch, n)
                if (n < SCRATCH_FRAMES) break
            }
            queue.push(frame)
        }
        // Stopping: the last jobs (the final save writes) still run here, on the core's thread.
        for (job in takeJobs()) job(core)
    }

    /** Emulation thread: sleeps while paused with nothing to do, waking for jobs and resume. */
    private fun waitWhilePaused(queue: FrameQueue) {
        while (running && paused && synchronized(lock) { jobs.isEmpty() && rewindSteps == 0 }) queue.idle(IDLE_WAIT_MS)
    }

    // ---- Either mode, on the core's thread ----

    /** One forward frame with the current input (and a rewind snapshot when due). False on a core error. */
    private fun runOne(f: Flags, ring: RewindRing?): Boolean {
        applyInput(f.ports, f.turbo)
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
            synchronized(lock) { pausedFlag = true }
            onError?.invoke(e.error)
            return false
        }
        return true
    }

    /**
     * Copies the core's current picture to [frames]. Core thread only (from a [perform] job), after
     * a state load, reset or palette change: on the frame queue it drops the waiting frames first,
     * which belong to the old timeline.
     */
    fun republish() {
        queue?.flush()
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
