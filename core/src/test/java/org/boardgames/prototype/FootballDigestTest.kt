package org.boardgames.prototype

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FootballDigestTest {
    @Test fun theSameInputsProduceTheSameDigest() {
        val digest = FootballDigest.of("match", 3, 1, 130, "salt")
        assertEquals(digest, FootballDigest.of("match", 3, 1, 130, "salt"))
        assertEquals(64, digest.length)
        assertTrue(FootballDigest.PATTERN.matches(digest))
    }

    @Test fun everyFieldChangesTheDigest() {
        val digest = FootballDigest.of("match", 3, 1, 130, "salt")
        assertNotEquals(digest, FootballDigest.of("other", 3, 1, 130, "salt"))
        assertNotEquals(digest, FootballDigest.of("match", 4, 1, 130, "salt"))
        assertNotEquals(digest, FootballDigest.of("match", 3, 2, 130, "salt"))
        assertNotEquals(digest, FootballDigest.of("match", 3, 1, 131, "salt"))
        assertNotEquals(digest, FootballDigest.of("match", 3, 1, 130, "pepper"))
    }

    @Test fun saltsAreLongAndIndependent() {
        val salts = (1..32).map { FootballDigest.salt() }
        assertEquals(32, salts.toSet().size)
        assertTrue(salts.all { it.length == 64 && FootballDigest.PATTERN.matches(it) })
    }

    @Test fun aTamperedCommandFailsVerification() {
        val salt = FootballDigest.salt()
        val digest = FootballDigest.of("match", 3, 1, 130, salt)
        assertTrue(FootballDigest.matches("match", 3, 1, 130, salt, digest))
        assertFalse(FootballDigest.matches("match", 3, 1, 131, salt, digest))
        assertFalse(FootballDigest.matches("match", 3, 1, 130, "pepper", digest))
        assertFalse(FootballDigest.matches("match", 4, 1, 130, salt, digest))
        assertFalse(FootballDigest.matches("match", 3, 2, 130, salt, digest))
        assertFalse(FootballDigest.matches("other", 3, 1, 130, salt, digest))
        assertFalse(FootballDigest.matches("match", 3, 1, 130, salt, digest.uppercase()))
        assertFalse(FootballDigest.matches("match", 3, 1, 130, salt, ""))
        assertFalse(FootballDigest.matches("match", 3, 1, 130, salt, digest.dropLast(1)))
    }
}
