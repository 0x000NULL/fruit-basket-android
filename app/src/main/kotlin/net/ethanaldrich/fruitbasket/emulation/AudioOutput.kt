package net.ethanaldrich.fruitbasket.emulation

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Process
import android.util.Log

/**
 * AudioTrack at 48 kHz stereo 16-bit in low-latency mode, fed from an [AudioRing] (iOS
 * `AudioOutput` over AVAudioEngine).
 *
 * The cores' `audio_read` is called on the emulation thread (CORE-ABI: one thread per core);
 * the audio thread here only drains the ring into blocking `AudioTrack.write`s, which pace it.
 * When the ring runs dry it writes silence, so the track never underruns into a stall.
 */
class AudioOutput {
    companion object {
        const val SAMPLE_RATE = 48_000
        private const val TAG = "FruitBasket.audio"

        /** Frames per write: ~5 ms, the iOS IO buffer duration. */
        private const val CHUNK_FRAMES = 240
    }

    val ring = AudioRing(SAMPLE_RATE / 4) // 250 ms
    private var track: AudioTrack? = null
    private var thread: Thread? = null

    @Volatile private var running = false

    @Volatile private var paused = false

    fun start() {
        if (track != null) return
        val format = AudioFormat.Builder()
            .setSampleRate(SAMPLE_RATE)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
            .build()
        val minBytes = AudioTrack.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT,
        )
        val t = try {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build(),
                )
                .setAudioFormat(format)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                // Twice the minimum: low latency without underruns on a busy device.
                .setBufferSizeInBytes(maxOf(minBytes * 2, CHUNK_FRAMES * 4 * 4))
                .build()
        } catch (e: Exception) {
            Log.e(TAG, "AudioTrack: $e")
            return
        }
        track = t
        running = true
        t.play()
        thread = Thread({ pump(t) }, "FruitBasket.audio").apply { start() }
    }

    private fun pump(t: AudioTrack) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val buf = ShortArray(CHUNK_FRAMES * 2)
        while (running) {
            if (paused) {
                Thread.sleep(10)
                continue
            }
            ring.read(buf, CHUNK_FRAMES)
            val written = t.write(buf, 0, buf.size, AudioTrack.WRITE_BLOCKING)
            if (written < 0) {
                Log.e(TAG, "write: $written")
                Thread.sleep(10)
            }
        }
    }

    fun pause() {
        paused = true
        track?.pause()
    }

    fun resume() {
        paused = false
        track?.play()
    }

    fun stop() {
        running = false
        thread?.join(500)
        thread = null
        track?.run {
            pause()
            flush()
            release()
        }
        track = null
    }
}
