package app.gamenative

import org.junit.Assume

/**
 * For tests that need a Linux file system: "/" separators, ":" in file names (Wine's dosdevices/c:), symlinks
 * without admin rights, hard links and Unix file attributes. The app only runs on Android, and CI runs these on
 * Linux; on a Windows PC they're skipped instead of failing.
 */
object LinuxOnly {
    val onWindows: Boolean = System.getProperty("os.name").orEmpty().startsWith("Windows", ignoreCase = true)

    @JvmStatic fun assume() = Assume.assumeFalse("needs a Linux file system", onWindows)
}
