package com.skyrimayn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** The gallery's filters, links and versions, and the fixes taken from Jackify. */
class MjGalleryTest {
    @get:Rule val tmp = TemporaryFolder()
    private fun e(t: String, size: Long, vararg tags: String, adult: Boolean = false, featured: Boolean = false, updated: String = "") =
        MjEntry("R/$t", t, "Author$t", "1", "about $t", adult, "", "", 0, size, size, tags.toList(), featured, updated)
    private val all = listOf(e("Big", 100, "Survival", updated = "2026-01-01"), e("small", 1, "survival", "Vanilla+", featured = true, updated = "2025-01-01"), e("Adult", 5, adult = true))

    @Test fun filters() {
        fun titles(l: List<MjEntry>) = l.map { it.title }
        assertEquals(listOf("small", "Big"), titles(MjGallery.choose(all)))
        assertEquals(listOf("small", "Adult", "Big"), titles(MjGallery.choose(all, adult = true)))
        assertEquals(listOf("Big", "small"), titles(MjGallery.choose(all, sort = MjGallery.Sort.NEWEST)))
        assertEquals(listOf("Big", "small"), titles(MjGallery.choose(all, sort = MjGallery.Sort.NAME)))
        assertEquals(listOf("small"), titles(MjGallery.choose(all, featured = true)))
        assertEquals(listOf("small"), titles(MjGallery.choose(all, fits = 50)))
        assertEquals(listOf("Big"), titles(MjGallery.choose(all, search = "ABOUT big")))
        assertEquals(listOf("Big"), titles(MjGallery.choose(all, withMod = setOf("big"))))
        assertEquals(listOf("Survival"), MjGallery.tags(all))
    }
    @Test fun versions() {
        assertTrue(MjGallery.newer("1.10", "1.9.5")); assertTrue(MjGallery.newer("v2.0.0.1", "2.0")); assertFalse(MjGallery.newer("1.2", "1.2.0.0"))
        assertFalse(MjGallery.newer("1.1.3", "1.2.0")); assertFalse(MjGallery.newer("beta", "1"))
    }
    @Test fun links() {
        assertEquals("Keizaal/keizaal" to null, MjGallery.link("wabbajack://Keizaal/keizaal/"))
        assertEquals(null to "https://x.org/a b.wabbajack", MjGallery.link("wabbajack://https//x.org/a%20b.wabbajack"))
        assertEquals(null to null, MjGallery.link("wabbajack://nexus-collection/abc"))
    }
    @Test fun guideAddresses() {
        assertEquals("https://raw.githubusercontent.com/o/r/main/a/README.md", MjGuide.source("https://github.com/o/r/blob/main/a/README.md?raw=1#top"))
        assertEquals("https://raw.githubusercontent.com/o/r/HEAD/README.md", MjGuide.source("https://github.com/o/r/"))
        assertEquals("https://raw.githubusercontent.com/o/r/main/x.md", MjGuide.source("https://raw.githubusercontent.com/o/r/main/x.md"))
        for (u in listOf("", "https://keiza.al/installation", "https://github.com/o/r/wiki/Home", "https://github.com/o/r/blob/main/a.pdf")) assertNull(u, MjGuide.source(u))
    }
    @Test fun guideText() {
        val b = MjGuide.blocks("""<p align="center">
<img src="x.png" width="800">
</p>
<!-- hidden
text -->
# Intro <ins>here</ins>
Some **bold** and [a link](https://x.org)
goes on &amp; on. 2 * 3 * 4, *slanted*, snake_case_name

- one ![pic](p.png)
* two
1. three
| A | B |
|---|:-:|
| c | `d` |
***
```
# not a heading
```
### End ###""")
        assertEquals(listOf(1 to "Intro here", 0 to "Some bold and a link goes on & on. 2 * 3 * 4, slanted, snake_case_name", 0 to "•  one", 0 to "•  two", 0 to "1. three",
            0 to "A  ·  B", 0 to "c  ·  d", 0 to "# not a heading", 3 to "End"), b.map { it.heading to it.text })
        assertEquals(3, MjGuide.blocks((1..9).joinToString("\n\n"), most = 3).size)
    }
    @Test fun modsTogether() = assertEquals(listOf(MjMod("A mod", 5, "x"), MjMod("b", 1)), MjMod.together(listOf(MjMod("b", 1), MjMod("A mod", 2), MjMod("a Mod", 3, "x"))))
    @Test fun meter() {
        var t = 0L; val m = MjMeter(30_000) { t }
        assertEquals(-1, m.left(100)); m.add(0)
        repeat(100) { t += 1000; m.add(2000) }
        assertEquals(2000, m.speed()); assertEquals(50, m.left(100_000))
        repeat(40) { t += 1000; m.add(500) }
        assertEquals(500, m.speed())
        t += 60_000; assertTrue(m.speed() < 100)
        m.add(-5000); assertTrue(m.speed() >= 0)
        assertEquals(listOf("…", "less than a minute", "2 min", "1 h 1 min"), listOf(-1L, 59, 120, 3660).map { MjMeter.time(it) })
    }
    @Test fun bans() {
        val b = MjGallery.bans("# no\nbans:\n  - modholdmods.com\n  - \"*.Bad.org\" # why\n")
        assertEquals(listOf("modholdmods.com", "bad.org"), b)
        assertEquals("modholdmods.com", MjGallery.banned("https://cdn.modholdmods.com/a b", b)); assertNull(MjGallery.banned("https://notmodholdmods.com/", b))
    }
    @Test fun pace() {
        var t = 0L; val p = MjPace({ t += it }, { t }) { 1000 }
        repeat(10) { p.took(500) }
        assertTrue("$t", t in 4900..5100)
    }
    @Test fun jackifysFixes() {
        val files = tmp.newFolder("files"); val c = tmp.newFolder("c"); val list = File(files, "mo2lists/L/profiles/P").apply { mkdirs() }
        File(list, "modlist.txt").writeText("+[UI] Dialogue History\n+Bad Mod\n-DovahKit\n")
        val s = LinkedList.Setup(File(files, "mo2lists/L"), "P")
        assertEquals(1, ListFixes.makeFolders(files, s, c).size)
        assertTrue(File(c, "users/xuser/Documents/My Games/Skyrim Special Edition/Saves/DialogueHistory").isDirectory); assertFalse(File(c, "users/xuser/AppData").exists())
        assertFalse(ListFixes.update(files, "<html>")); assertFalse(ListFixes.update(files, "{\"manifest_version\":1}"))
        assertTrue(ListFixes.update(files, "{\"manifest_version\":3,\"SkyrimSE\":{\"mod_fixes\":[{\"mod\":\"Bad Mod\",\"disable\":true}]}}"))
        assertEquals("bad mod", File(files, "mo2link/mods-that-dont-work.txt").readText())
    }
    @Test fun displayTweaks() {
        val d = tmp.newFolder("Data"); val f = File(d, "SKSE/Plugins/SSEDisplayTweaks.ini").apply { parentFile!!.mkdirs() }
        f.writeText("[Render]\r\n# About the Resolution\r\nFullscreen = true\r\nResolution=3840x2160\r\n#Borderless=false\r\n\u00e9=1", Charsets.ISO_8859_1)
        assertTrue(ListFixes.displayTweaks(d, 1280, 720))
        assertEquals("[Render]\r\n# About the Resolution\r\nFullscreen = false\r\nResolution=1280x720\r\nBorderless=true\r\n\u00e9=1", f.readText(Charsets.ISO_8859_1))
        assertFalse(ListFixes.displayTweaks(d, 1280, 720)); assertFalse(ListFixes.displayTweaks(tmp.newFolder("none"), 1, 1))
    }
}
