package app.farma.android

import app.farma.android.domain.FarmKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

class FarmKeyTest {

    @Test
    fun `regex matches the contract exactly`() {
        assertEquals("^FRM-[A-HJ-NP-Z2-9]{4}-[A-HJ-NP-Z2-9]{4}-[A-HJ-NP-Z2-9]{4}$", FarmKey.REGEX.pattern)
        assertTrue(FarmKey.REGEX.matches("FRM-ABCD-EFGH-JKLM"))
        assertTrue(FarmKey.REGEX.matches(FarmKey.EXAMPLE))
    }

    @Test
    fun `alphabet is 32 unambiguous symbols`() {
        assertEquals(32, FarmKey.ALPHABET.length)
        assertEquals(32, FarmKey.ALPHABET.toSet().size)
        for (bad in listOf('I', 'O', '0', '1')) {
            assertFalse("alphabet must exclude $bad", FarmKey.ALPHABET.contains(bad))
        }
        for (c in 'A'..'Z') {
            val allowed = c != 'I' && c != 'O'
            assertEquals("letter $c", allowed, FarmKey.ALPHABET.contains(c))
        }
        for (d in '0'..'9') {
            val allowed = d !in listOf('0', '1')
            assertEquals("digit $d", allowed, FarmKey.ALPHABET.contains(d))
        }
        for (c in FarmKey.ALPHABET) {
            // Every alphabet symbol is accepted by the regex inside each group.
            assertTrue("$c", FarmKey.REGEX.matches("FRM-${c}AAA-AAAA-AAAA"))
        }
    }

    @Test
    fun `generated keys have the contract shape and only secure alphabet symbols`() {
        repeat(300) {
            val key = FarmKey.generate()
            assertEquals(18, key.length)
            assertTrue("generated key $key", FarmKey.REGEX.matches(key))
            assertTrue(key.startsWith("FRM-"))
            val groups = key.split("-")
            assertEquals(listOf("FRM", 4, 4, 4), listOf(groups[0], groups[1].length, groups[2].length, groups[3].length))
            key.removePrefix("FRM-").replace("-", "").forEach { c -> assertTrue("bad char $c in $key", FarmKey.ALPHABET.contains(c)) }
        }
    }

    @Test
    fun `generated keys are unique across many samples`() {
        val keys = HashSet<String>()
        repeat(2_000) { keys += FarmKey.generate() }
        assertEquals(2_000, keys.size)
    }

    @Test
    fun `generation uses the supplied randomness and defaults to SecureRandom`() {
        val a = FarmKey.generate(Random(42))
        val b = FarmKey.generate(Random(42))
        assertEquals(a, b)
        assertTrue(FarmKey.REGEX.matches(a))
        // The default parameter is a SecureRandom; two default calls should still differ.
        assertTrue(FarmKey.generate() != FarmKey.generate())
    }

    @Test
    fun `normalize trims and uppercases for pasted keys`() {
        assertEquals("FRM-ABCD-EFGH-JKLM", FarmKey.normalize("  frm-abcd-efgh-jklm \n"))
        assertEquals("FRM-ABCD-EFGH-JKLM", FarmKey.normalizeValid(" frm-abcd-efgh-jklm "))
        assertNotNull(FarmKey.normalizeValid("FRM-2345-6789-ABCD"))
        assertTrue(FarmKey.isValid("frm-abcd-efgh-jklm"))
    }

    @Test
    fun `invalid keys are rejected`() {
        val bad = listOf(
            "",
            "   ",
            "FRM-ABCD-EFGH-JKL",        // too short
            "FRM-ABCD-EFGH-JKLMN",      // too long
            "FRM-ABCD-EFGH-JKL",        // short group
            "FRM-ABCD-EFGH-JKLI",       // ambiguous I
            "FRM-ABCD-EFGH-JKLO",       // ambiguous O
            "FRM-ABCD-EFGH-JKL0",       // ambiguous 0
            "FRM-ABCD-EFGH-JKL1",       // ambiguous 1
            "FRM-ABCD-EFGH-JKLM-",      // trailing dash
            "FRM_ABCD_EFGH_JKLM",       // underscores
            "ABC-ABCD-EFGH-JKLM",       // wrong prefix
            "frm abcd efgh jklm",       // spaces instead of dashes
            "FRM-ABCD-EFGH-JKLM extra", // extra text
            "XXFRM-ABCD-EFGH-JKLM",
        )
        for (key in bad) {
            assertFalse("expected invalid: [$key]", FarmKey.REGEX.matches(FarmKey.normalize(key)))
            assertNull("expected null: [$key]", FarmKey.normalizeValid(key))
            assertFalse("expected invalid: [$key]", FarmKey.isValid(key))
        }
    }
}
