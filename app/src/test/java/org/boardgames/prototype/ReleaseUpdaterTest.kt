package org.boardgames.prototype

import java.io.IOException
import org.boardgames.prototype.host.UpdatePhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReleaseUpdaterTest {
    private fun apk(version: Long) = GitHubRelease("v0.1.$version", version, 3, "0".repeat(64))
    private val answered = Result.success(null)
    private val unreachable = Result.failure<Nothing>(IOException())

    @Test fun gitHubHasTheLastWordOnApks() {
        assertEquals(apk(7), newestApk(apk(7), listOf(apk(9), apk(7), null), installed = 6))
        assertNull(newestApk(apk(6), listOf(apk(9), apk(6)), installed = 6))
    }

    @Test fun theMirrorHelpsOutWithoutGitHub() {
        assertEquals(apk(7), newestApk(null, listOf(apk(7), null), installed = 6))
        assertNull(newestApk(null, listOf(apk(6), null), installed = 6))
        // A mirror that lags behind must not hide what GitHub said before.
        assertEquals(apk(8), newestApk(null, listOf(apk(7), apk(8)), installed = 6))
        assertNull(newestApk(null, listOf(null, null), installed = 6))
    }

    private fun verdict(online: Boolean, content: List<Result<*>>, apkKnown: Boolean, ready: Boolean = false) =
        verdict(UpdatePhase.IDLE, online, ready, content, apkKnown)

    @Test fun nothingIsUpToDateWhileTheApkIsUnknown() {
        // The mirror answers but only knows game content, and GitHub is out of reach.
        assertEquals(UpdatePhase.ERROR, verdict(online = true, listOf(answered, unreachable), apkKnown = false))
        assertEquals(UpdatePhase.IDLE, verdict(online = false, listOf(answered), apkKnown = false))
        assertEquals(UpdatePhase.CURRENT, verdict(online = true, listOf(answered, unreachable), apkKnown = true))
    }

    @Test fun beingAwayFromTheMirrorIsNotAProblem() {
        assertEquals(UpdatePhase.CURRENT, verdict(online = true, listOf(unreachable, answered), apkKnown = true))
        assertEquals(UpdatePhase.IDLE, verdict(online = false, listOf(unreachable), apkKnown = false))
        assertEquals(UpdatePhase.ERROR, verdict(online = true, listOf(unreachable, unreachable), apkKnown = false))
    }

    @Test fun aSourceThatAnswersHasToDeliver() {
        val broken = listOf(Result.failure<Nothing>(UnusableCore(IOException())), answered)
        assertEquals(UpdatePhase.ERROR, verdict(online = true, broken, apkKnown = true))
        assertEquals(UpdatePhase.CURRENT, verdict(online = true, broken, apkKnown = true, ready = true))
    }
}
