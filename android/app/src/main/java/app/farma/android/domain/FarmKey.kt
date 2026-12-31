package app.farma.android.domain

import java.security.SecureRandom
import java.util.Locale
import java.util.Random

/**
 * Farm key = shared team capability, generated on the phone with a secure RNG.
 * 12 random characters from a 32-symbol alphabet (60 bits), e.g. `FRM-ABCD-EFGH-JKLM`.
 * The alphabet excludes the ambiguous `I`, `O`, `0` and `1`.
 */
object FarmKey {
    const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    private const val RANDOM_CHARS = 12
    const val EXAMPLE = "FRM-ABCD-EFGH-JKLM"

    /** Contract regex. */
    val REGEX = Regex("^FRM-[A-HJ-NP-Z2-9]{4}-[A-HJ-NP-Z2-9]{4}-[A-HJ-NP-Z2-9]{4}$")

    fun generate(random: Random = SecureRandom()): String {
        val chars = CharArray(RANDOM_CHARS) { ALPHABET[random.nextInt(ALPHABET.length)] }
        return buildString {
            append("FRM")
            for (i in 0 until RANDOM_CHARS) {
                if (i % 4 == 0) append('-')
                append(chars[i])
            }
        }
    }

    /** The server trims and uppercases keys; the app does the same before validating or sending. */
    fun normalize(raw: String): String = raw.trim().uppercase(Locale.ROOT)

    fun isValid(raw: String): Boolean = REGEX.matches(normalize(raw))

    /** Trimmed, uppercased key when it matches the contract format, otherwise null. */
    fun normalizeValid(raw: String): String? = normalize(raw).takeIf { REGEX.matches(it) }
}
