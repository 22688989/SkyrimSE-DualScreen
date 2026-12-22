package com.skyrimayn

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** Unexpected errors are told to the player in plain words, with what to do. */
class AppErrorsTest {
    @Test fun diskFull() {
        assertTrue("ran out of space" in AppErrors.explain(RuntimeException("install", IOException("write failed: ENOSPC (No space left on device)"))))
    }

    @Test fun outOfMemory_fromACrashFile() {
        assertTrue("ran out of memory" in AppErrors.explain(listOf("java.lang.OutOfMemoryError"), "Failed to allocate"))
    }

    @Test fun lostFileAccess() {
        assertTrue("All files access" in AppErrors.explain(IOException("open failed: EACCES (Permission denied)")))
        assertTrue("All files access" in AppErrors.explain(SecurityException("no")))
    }

    @Test fun anythingElse_namesTheErrorAndOffersAReport() {
        val m = AppErrors.explain(IllegalStateException("boom"))
        assertTrue(m, "IllegalStateException" in m && "SEND REPORT" in m)
    }
}
