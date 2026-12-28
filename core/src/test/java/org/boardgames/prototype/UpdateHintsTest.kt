package org.boardgames.prototype

import org.junit.Assert.assertEquals
import org.junit.Test

class UpdateHintsTest {
    @Test fun namesTheApkOnlyWhereItDiffersFromItsContent() {
        assertEquals("当前版本 0.1.7", versionLine("0.1.7", "0.1.7"))
        assertEquals("当前版本 0.1.8，安装包 0.1.7", versionLine("0.1.8", "0.1.7"))
    }

    @Test fun aFriendWhoDoesNotKnowTheGameHasToUpdate() {
        assertEquals(QijianInviteStatus.OUTDATED, QijianInviteStatus.answered("invalid", reachable = true))
        // The friend removed us, so this says nothing about their version.
        assertEquals(QijianInviteStatus.FAILED, QijianInviteStatus.answered("invalid", reachable = false))
        assertEquals(QijianInviteStatus.WAITING, QijianInviteStatus.answered("ok", reachable = true))
        assertEquals(QijianInviteStatus.BUSY, QijianInviteStatus.answered("busy", reachable = true))
        assertEquals(QijianInviteStatus.FAILED, QijianInviteStatus.answered("offline", reachable = true))
        assertEquals(QijianInviteStatus.FAILED, QijianInviteStatus.answered(null, reachable = true))
    }
}
