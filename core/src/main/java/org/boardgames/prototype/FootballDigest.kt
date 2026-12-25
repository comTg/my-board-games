package org.boardgames.prototype

import java.security.MessageDigest
import java.security.SecureRandom

/**
 * A lock is a SHA-256 digest over the match, round, seat, command code and an independent
 * 32-byte salt. Without the salt the opponent could enumerate the handful of legal commands and
 * guess the digest, so the salt is generated per lock and only travels with the reveal.
 */
internal object FootballDigest {
    private const val PREFIX = "QJ-FB1"
    private val HEX = "0123456789abcdef".toCharArray()
    val PATTERN = Regex("[0-9a-f]{64}")

    fun salt(): String = ByteArray(32).also { SecureRandom().nextBytes(it) }.toHex()

    fun of(matchId: String, round: Int, seat: Int, code: Int, salt: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest("$PREFIX|$matchId|$round|$seat|$code|$salt".toByteArray(Charsets.UTF_8))
            .toHex()

    fun matches(matchId: String, round: Int, seat: Int, code: Int, salt: String, digest: String): Boolean =
        PATTERN.matches(digest) && MessageDigest.isEqual(
            of(matchId, round, seat, code, salt).toByteArray(Charsets.US_ASCII),
            digest.toByteArray(Charsets.US_ASCII),
        )

    private fun ByteArray.toHex(): String {
        val out = CharArray(size * 2)
        forEachIndexed { index, byte ->
            out[index * 2] = HEX[(byte.toInt() shr 4) and 0xf]
            out[index * 2 + 1] = HEX[byte.toInt() and 0xf]
        }
        return String(out)
    }
}
