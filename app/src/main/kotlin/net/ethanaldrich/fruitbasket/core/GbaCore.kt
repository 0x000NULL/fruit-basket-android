package net.ethanaldrich.fruitbasket.core

/** Strawberry (GBA) over `fb_gba_*`. Boots with the HLE BIOS (no BIOS file needed). */
class GbaCore(rom: ByteArray) : FruitCore(Fruit.STRAWBERRY, rom) {
    init {
        setClock()
    }

    override fun loadState(data: ByteArray) {
        super.loadState(data)
        // A state carries the clock it was saved with; the cart should see the real time.
        setClock()
    }

    /** Clock carts read local wall time. Called after init and after every [loadState]. */
    fun setClock(millis: Long = System.currentTimeMillis()) =
        GbaNative.setRtc(handle, localUnixSeconds(millis))

    /** Boktai solar sensor, 0 = dark. */
    fun setSunLevel(level: Int) = GbaNative.setSunLevel(handle, level)
}
