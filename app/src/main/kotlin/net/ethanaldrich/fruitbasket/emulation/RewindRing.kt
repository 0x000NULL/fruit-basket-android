package net.ethanaldrich.fruitbasket.emulation

/**
 * Save-state snapshots for rewind, newest last, held under a byte budget: pushing past the
 * budget drops the oldest. Used on the emulation thread only (not thread-safe). iOS `RewindRing`.
 *
 * CORE-ABI v1 keeps rewind app-side. NES states are 13-21 KB, so a snapshot every 2 frames is
 * ~6 MB for 10 s; the default 32 MB budget keeps about 50 s.
 */
class RewindRing(val budgetBytes: Int = 32 * 1024 * 1024) {
    private val snapshots = ArrayDeque<ByteArray>()
    var bytes = 0
        private set

    val count: Int get() = snapshots.size
    val isEmpty: Boolean get() = snapshots.isEmpty()

    fun push(state: ByteArray) {
        if (state.size > budgetBytes) return
        snapshots.addLast(state)
        bytes += state.size
        while (bytes > budgetBytes) bytes -= snapshots.removeFirst().size
    }

    /** The newest snapshot, removed from the ring. */
    fun pop(): ByteArray? = snapshots.removeLastOrNull()?.also { bytes -= it.size }

    fun clear() {
        snapshots.clear()
        bytes = 0
    }
}
