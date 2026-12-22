package com.skyrimayn

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.ExecutionException

/** A full disk during engine setup is recognised however deep the installer wrapped it, and the message says how much to free. */
class EngineSpaceTest {
    @Test fun diskFull_foundInTheCauseChain() {
        assertTrue(SkyrimEngine.isDiskFull(IOException("write failed: ENOSPC (No space left on device)")))
        assertTrue(SkyrimEngine.isDiskFull(ExecutionException(RuntimeException("extract", IOException("No space left on device")))))
        assertFalse(SkyrimEngine.isDiskFull(IOException("HTTP 404")))
        assertFalse(SkyrimEngine.isDiskFull(null))
    }

    @Test fun message_saysHowMuchToFree() {
        val gb = 1024L * 1024 * 1024
        val m = SkyrimEngine.spaceMessage(need = 3 * gb, free = gb / 2)
        assertTrue(m, "0.5 GB free" in m)
        assertTrue(m, "about 2.5 GB more" in m)
    }
}
