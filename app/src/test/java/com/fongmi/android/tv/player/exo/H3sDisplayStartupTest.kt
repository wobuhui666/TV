package com.fongmi.android.tv.player.exo

import androidx.media3.common.C
import androidx.media3.common.Format
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class H3sDisplayStartupTest {
    @Test
    fun limitsWorkaroundToTestedFirmwareFamily() {
        assertTrue(H3sDisplayStartup.supported("DBBOXH3S", 30))
        assertFalse(H3sDisplayStartup.supported("DBBOXH3S", 33))
        assertFalse(H3sDisplayStartup.supported("DBBOXH3S Pro", 30))
        assertFalse(H3sDisplayStartup.supported(null, 30))
    }

    @Test
    fun waitsOnBothTransitionsButNotOnReplay() {
        val layer = H3sDisplayStartup()
        assertEquals(0L, layer.firstFrame(C.COLOR_TRANSFER_SDR, 0))
        assertEquals(2_150L, layer.firstFrame(C.COLOR_TRANSFER_ST2084, 1_000))
        assertEquals(0L, layer.firstFrame(C.COLOR_TRANSFER_ST2084, 4_000))
        assertEquals(6_150L, layer.firstFrame(C.COLOR_TRANSFER_SDR, 5_000))
        assertEquals(0L, layer.firstFrame(C.COLOR_TRANSFER_SDR, 8_000))
    }

    @Test
    fun retryUsesRemainingTimeWithoutExtendingDeadline() {
        val layer = H3sDisplayStartup()
        assertEquals(1_150L, layer.firstFrame(C.COLOR_TRANSFER_ST2084, 0))
        assertEquals(1_150L, layer.firstFrame(C.COLOR_TRANSFER_ST2084, 1_149))
        assertEquals(0L, layer.firstFrame(C.COLOR_TRANSFER_ST2084, 1_150))
        assertEquals(3_150L, H3sDisplayStartup().firstFrame(C.COLOR_TRANSFER_ST2084, 2_000))
    }

    @Test
    fun ignoresUnknownTransferAndHlg() {
        val layer = H3sDisplayStartup()
        assertEquals(0L, layer.firstFrame(Format.NO_VALUE, 0))
        assertEquals(0L, layer.firstFrame(C.COLOR_TRANSFER_HLG, 100))
        assertEquals(1_350L, layer.firstFrame(C.COLOR_TRANSFER_ST2084, 200))
    }
}
