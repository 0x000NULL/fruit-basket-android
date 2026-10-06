package net.ethanaldrich.fruitbasket.emulation

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer

/** Ports of iOS AudioRingTests and RewindRingTests (the pure parts), plus FrameStore. */
class RingsTest {
    // ---- AudioRing (16-bit out, not Float as on iOS: AudioTrack takes shorts) ----

    @Test
    fun audioWrapsAndDropsTheNewestWhenFull() {
        val ring = AudioRing(4)
        val out = ShortArray(8) { 9 }
        assertEquals(3, ring.write(shortArrayOf(16384, -16384, 0, 32767, -32768, 0), 3))
        assertEquals(2, ring.read(out, 2))
        assertEquals(16384.toShort(), out[0])
        assertEquals((-16384).toShort(), out[1])

        // 4 more frames: wraps past the end; 1 is dropped (capacity 4, 1 still buffered).
        assertEquals(3, ring.write(shortArrayOf(1, 1, 2, 2, 3, 3, 4, 4), 4))
        assertEquals(4, ring.bufferedFrames)

        assertEquals(4, ring.read(out, 4))
        assertEquals((-32768).toShort(), out[0])
        assertEquals(1.toShort(), out[2])
        assertEquals(3.toShort(), out[6])
        assertEquals(0, ring.bufferedFrames)
    }

    @Test
    fun audioUnderrunIsSilence() {
        val ring = AudioRing(8)
        val out = ShortArray(6) { 9 }
        assertEquals(0, ring.read(out, 3))
        assertArrayEquals(ShortArray(6), out)
    }

    @Test
    fun audioTrimKeepsNewest() {
        val ring = AudioRing(8)
        ring.write(ShortArray(12) { (it / 2 + 1).toShort() }, 6)
        ring.trim(2)
        val out = ShortArray(4)
        ring.read(out, 2)
        assertArrayEquals(shortArrayOf(5, 5, 6, 6), out)
    }

    // ---- RewindRing ----

    private fun blob(tag: Int, size: Int = 10) = ByteArray(size) { tag.toByte() }

    @Test
    fun rewindPopsNewestFirst() {
        val ring = RewindRing(1000)
        for (i in 1..5) ring.push(blob(i))
        assertEquals(5, ring.count)
        assertArrayEquals(blob(5), ring.pop())
        assertArrayEquals(blob(4), ring.pop())
        assertEquals(30, ring.bytes)
    }

    @Test
    fun rewindBudgetDropsOldest() {
        val ring = RewindRing(35)
        for (i in 1..5) ring.push(blob(i))
        assertEquals("only 3 x 10 bytes fit in 35", 3, ring.count)
        assertTrue(ring.bytes <= 35)
        assertArrayEquals(blob(5), ring.pop())
        assertArrayEquals(blob(4), ring.pop())
        assertArrayEquals(blob(3), ring.pop())
        assertNull(ring.pop())
        assertEquals(0, ring.bytes)
    }

    @Test
    fun rewindOversizedSnapshotIsIgnored() {
        val ring = RewindRing(5)
        ring.push(blob(1, 10))
        assertTrue(ring.isEmpty)
    }

    @Test
    fun rewindOrderSurvivesManyPushes() {
        val ring = RewindRing(100 * 4)
        fun le(i: Int) = ByteBuffer.allocate(4).order(java.nio.ByteOrder.LITTLE_ENDIAN).putInt(i).array()
        for (i in 0 until 2000) ring.push(le(i))
        assertEquals(100, ring.count)
        for (i in 1999 downTo 1900) assertArrayEquals(le(i), ring.pop())
        assertTrue(ring.isEmpty)
    }

    // ---- FrameStore ----

    @Test
    fun frameStoreHandsOverOnlyNewFrames() {
        val store = FrameStore()
        var seen = 0
        var gen = store.read(0) { _, _, _ -> seen++ }
        assertEquals("nothing published yet", 0, seen)
        store.publish(ByteBuffer.wrap(ByteArray(2 * 2 * 4) { it.toByte() }), 2, 2)
        gen = store.read(gen) { px, w, h ->
            seen++
            assertEquals(2, w)
            assertEquals(2, h)
            assertEquals(16, px.remaining())
            assertEquals(15.toByte(), px.get(15))
        }
        assertEquals(1, seen)
        store.read(gen) { _, _, _ -> seen++ }
        assertEquals("same generation again", 1, seen)
    }
}
