package net.ethanaldrich.fruitbasket.core

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** libfbandroid.so loads on the device and reports the pinned cores (rust/fbandroid/Cargo.toml). */
@RunWith(AndroidJUnit4::class)
class NativeBuildTest {
    @Test
    fun loadsAndReportsTheFourCores() {
        assertEquals(1, NativeBuild.abiVersion())
        assertEquals("1.7.1+064d643", NativeBuild.gbaVersion())
        for (v in listOf(NativeBuild.nesVersion(), NativeBuild.gbVersion(), NativeBuild.snesVersion())) {
            assertTrue(v, Regex("""\d+\.\d+\.\d+\+[0-9a-f]{7}""").matches(v))
        }
        assertTrue(NativeBuild.nesVersion().endsWith("+a1e3fab"))
        assertTrue(NativeBuild.gbVersion().endsWith("+ac01397"))
        assertTrue(NativeBuild.snesVersion().endsWith("+fbb2790"))
        assertEquals("1.0.0+52e57fb", NativeBuild.coconutVersion())
        assertEquals("1.0.0+c5e4afd", NativeBuild.kiwiVersion())
        assertEquals("1.0.0+1d5a162", NativeBuild.cherryVersion())
        assertEquals("1.0.0+aba5862", NativeBuild.durianVersion())
        assertEquals("1.0.0+8731c2e", NativeBuild.plumVersion())
        assertEquals("1.0.0+b82dc14", NativeBuild.kumquatVersion())
        assertEquals("1.0.0+d31cb51", NativeBuild.starfruitVersion())
    }
}
