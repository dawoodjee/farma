package app.farma.android

import app.farma.android.sync.FarmaUrls
import app.farma.android.sync.UpdateChecker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckerTest {

    @Test
    fun `version comparison is numeric and ignores build suffixes`() {
        assertTrue(UpdateChecker.isNewerVersion("0.2.0", "0.1.0"))
        assertTrue(UpdateChecker.isNewerVersion("0.10.0", "0.9.0"))
        assertFalse(UpdateChecker.isNewerVersion("0.1.0", "0.1.0"))
        assertFalse(UpdateChecker.isNewerVersion("0.1.0", "0.2.0"))
        assertTrue(UpdateChecker.isNewerVersion("v0.1.1", "0.1.0-test"))
        // A "-test" build of the same version is not newer; `check()` strips the installed
        // debug suffix before comparing, so it is not offered the same version either.
        assertFalse(UpdateChecker.isNewerVersion("0.2.0", "0.2.0-test"))
        assertTrue(UpdateChecker.isNewerVersion("0.2.1", "0.2.0-test"))
        assertFalse(UpdateChecker.isNewerVersion("", "0.1.0"))
        assertFalse(UpdateChecker.isNewerVersion("not-a-version", "0.1.0"))
        assertTrue(UpdateChecker.isNewerVersion("1.0", "0.9.9"))
        assertTrue(UpdateChecker.isNewerVersion("0.2.0.1", "0.2.0"))
        assertTrue(UpdateChecker.isNewerVersion("0.2.1", "0.2.0"))
        assertFalse(UpdateChecker.isNewerVersion("0.2.0", "0.2.0.1"))
        assertTrue(UpdateChecker.isNewerVersion("v1.0.0+build5", "0.9.9"))
    }

    @Test
    fun `version parts ignore prefixes and suffixes`() {
        assertEquals(listOf(0, 2, 0), UpdateChecker.versionParts("v0.2.0-test"))
        assertEquals(listOf(0, 2, 0), UpdateChecker.versionParts("0.2.0+build"))
        assertEquals(listOf(1), UpdateChecker.versionParts("1"))
        assertEquals(emptyList<Int>(), UpdateChecker.versionParts(""))
        assertEquals(emptyList<Int>(), UpdateChecker.versionParts("abc"))
    }

    // ---- server URL / manifest helpers -------------------------------------------------

    @Test
    fun `server URLs are trimmed, defaulted to https and stripped of trailing slashes`() {
        assertEquals("https://farma.bantoo.app", FarmaUrls.normalize("  farma.bantoo.app  "))
        assertEquals("https://farma.bantoo.app", FarmaUrls.normalize("https://farma.bantoo.app/"))
        assertEquals("https://farma.bantoo.app", FarmaUrls.normalize("https://farma.bantoo.app///"))
        assertEquals("http://localhost:8000", FarmaUrls.normalize("http://localhost:8000/"))
        assertEquals("http://farma.local", FarmaUrls.normalize("HTTP://farma.local/"))
        assertEquals("https://example.com/farma", FarmaUrls.normalize("example.com/farma/"))
        assertEquals("", FarmaUrls.normalize("   "))
    }

    @Test
    fun `server URL validation accepts hosted, self-hosted and blank default`() {
        assertNull(FarmaUrls.validateServer(""))
        assertNull(FarmaUrls.validateServer("   "))
        assertNull(FarmaUrls.validateServer("farma.bantoo.app"))
        assertNull(FarmaUrls.validateServer("https://farma.bantoo.app"))
        assertNull(FarmaUrls.validateServer("https://farma.example.com/"))
        assertNull(FarmaUrls.validateServer("http://localhost:8000"))
        assertNull(FarmaUrls.validateServer("https://example.com/farma"))
    }

    @Test
    fun `server URL validation rejects malformed addresses`() {
        for (bad in listOf("not a url", "ftp://farma.example.com", "https://", "farma example.com", "https://farma.example.com?x=1", "https://farma.example.com#frag", "mailto:me@example.com", "javascript:alert(1)")) {
            assertTrue("expected invalid: [$bad]", FarmaUrls.validateServer(bad) != null)
        }
    }

    @Test
    fun `manifest URL validation mirrors the server rules`() {
        assertNull(FarmaUrls.validateManifest(""))
        assertNull(FarmaUrls.validateManifest("https://github.com/dawoodjee/farma/releases/latest/download/update.json"))
        assertNull(FarmaUrls.validateManifest("https://example.com/update.json"))
        assertTrue(FarmaUrls.validateManifest("not a url") != null)
        assertTrue(FarmaUrls.validateManifest("ftp://example.com/update.json") != null)
    }
}
