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
        assertEquals("1.7.1+d79e86a", NativeBuild.gbaVersion())
        for (v in listOf(NativeBuild.nesVersion(), NativeBuild.gbVersion(), NativeBuild.snesVersion())) {
            assertTrue(v, Regex("""\d+\.\d+\.\d+\+[0-9a-f]{7}""").matches(v))
        }
        assertTrue(NativeBuild.nesVersion().endsWith("+7891421"))
        assertTrue(NativeBuild.gbVersion().endsWith("+100f8e3"))
        assertTrue(NativeBuild.snesVersion().endsWith("+53fe9bc"))
        assertEquals("1.0.0+d6f8820", NativeBuild.coconutVersion())
        assertEquals("1.0.0+120ded9", NativeBuild.kiwiVersion())
        assertEquals("1.0.0+41aa1d1", NativeBuild.cherryVersion())
        assertEquals("1.0.0+3f748f2", NativeBuild.durianVersion())
        assertEquals("1.0.0+c3cdba1", NativeBuild.plumVersion())
        assertEquals("1.0.0+37d56d2", NativeBuild.kumquatVersion())
        assertEquals("1.0.0+8ab3a1b", NativeBuild.starfruitVersion())
    }
}
