package org.boardgames.prototype

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FootballReplayTest {
    @Test fun restoreReplaysEveryRoundOfAPlayedMatch() {
        val random = Random(11)
        var state = FootballRules.initial(1)
        while (state.winner == null) {
            val first = checkNotNull(FootballAi.choose(state, 1, AiDifficulty.EASY, random))
            val second = checkNotNull(FootballAi.choose(state, 2, AiDifficulty.EASY, random))
            state = checkNotNull(FootballRules.resolve(state, first, second)).next
        }
        assertEquals(state, FootballRules.restore(1, state.rounds, null))
        assertNull(FootballRules.restore(1, state.rounds.dropLast(2), null)?.winner)
        val resigned = checkNotNull(FootballRules.restore(1, state.rounds.dropLast(2), 1))
        assertEquals(2, resigned.winner)
        assertEquals(FootballEnd.RESIGN, resigned.end)
    }

    @Test fun restoreRejectsRecordsItCannotReplay() {
        assertNull(FootballRules.restore(1, listOf(shoot(1).code(), guard().code()), null))
        assertNull(FootballRules.restore(1, listOf(move(E3).code()), null))
        assertNull(FootballRules.restore(3, emptyList(), null))
        assertNull(FootballRules.restore(1, List(2 * (FootballRules.MAX_ROUNDS + 1)) { 0 }, null))
    }

    @Test fun theRevealOrderDoesNotChangeTheResult() {
        val hostFirst = playScript(hostRevealsFirst = true)
        val guestFirst = playScript(hostRevealsFirst = false)
        assertEquals(hostFirst.first.position, guestFirst.first.position)
        assertEquals(hostFirst.second.position, hostFirst.first.position)
        assertEquals(4, hostFirst.first.position.round)
        assertNull(hostFirst.first.fault)
        assertNull(hostFirst.second.fault)
    }

    @Test fun bothEndsAgreeOnEveryRound() {
        val (host, guest) = pair()
        for ((first, second) in script) {
            assertTrue(lock(host, first))
            assertTrue(lock(guest, second))
            sendLocks(host, guest)
            sendReveals(host, guest)
            assertEquals(host.position, guest.position)
            assertEquals(FootballPhase.REVEAL, host.phase)
            assertEquals(FootballPhase.REVEAL, guest.phase)
            assertNotNull(host.lastRound)
            assertTrue(host.next())
            assertTrue(guest.next())
        }
        assertTrue(host.position.cd1)
        assertEquals(D3, host.position.p1)
        assertEquals(E2, host.position.p2)
        assertEquals(4, host.position.round)
    }

    @Test fun aRoundThatIsOnlyLockedDoesNotSettle() {
        val (host, guest) = pair()
        assertTrue(lock(host, move(E3)))
        assertTrue(lock(guest, tackle(E3)))
        sendLocks(host, guest)
        assertEquals(FootballPhase.LOCKED, host.phase)
        assertEquals(FootballPhase.LOCKED, guest.phase)
        assertEquals(1, host.position.round)
        assertNull(host.lastRound)
        assertNull(host.fault)
    }

    @Test fun repeatedAndStaleFramesChangeNothing() {
        val (host, guest) = pair()
        assertTrue(lock(host, move(E3)))
        assertTrue(lock(guest, tackle(E3)))
        val guestLock = checkNotNull(guest.outgoingLock())
        val hostLock = checkNotNull(host.outgoingLock())
        assertTrue(host.peerLock(guestLock.first, guestLock.second))
        assertTrue(host.peerLock(guestLock.first, guestLock.second))
        assertFalse(host.peerLock(guestLock.first + 1, guestLock.second))
        assertTrue(guest.peerLock(hostLock.first, hostLock.second))

        val guestReveal = checkNotNull(guest.outgoingReveal())
        val hostReveal = checkNotNull(host.outgoingReveal())
        assertTrue(guest.peerReveal(hostReveal.first, hostReveal.second, hostReveal.third))
        assertTrue(host.peerReveal(guestReveal.first, guestReveal.second, guestReveal.third))
        assertFalse(host.peerReveal(guestReveal.first, guestReveal.second, guestReveal.third))
        assertFalse(guest.peerReveal(hostReveal.first, hostReveal.second, hostReveal.third))
        assertEquals(2, host.position.round)
        assertEquals(host.position, guest.position)
        assertNull(host.fault)
        assertNull(guest.fault)
    }

    @Test fun aRevealThatDoesNotMatchTheLockStopsTheMatch() {
        val (host, guest) = pair()
        assertTrue(lock(host, move(E3)))
        assertTrue(lock(guest, tackle(E3)))
        sendLocks(host, guest)
        val reveal = checkNotNull(guest.outgoingReveal())
        assertFalse(host.peerReveal(reveal.first, tackle(G3).code(), reveal.third))
        assertEquals("对手的指令摘要不符，本局已停止。", host.fault)
        assertEquals(FootballPhase.LOCKED, host.phase)
        assertEquals(1, host.position.round)
        assertEquals(0, host.position.score1)
        assertFalse(host.peerReveal(reveal.first, reveal.second, reveal.third))
    }

    @Test fun aChangedLockDigestStopsTheMatch() {
        val (host, guest) = pair()
        assertTrue(lock(host, move(E3)))
        assertTrue(lock(guest, tackle(E3)))
        val lock1 = checkNotNull(guest.outgoingLock())
        assertTrue(host.peerLock(lock1.first, lock1.second))
        val other = FootballDigest.of("match", 1, 2, tackle(G3).code(), FootballDigest.salt())
        assertFalse(host.peerLock(lock1.first, other))
        assertEquals("对手在同一回合改动了锁定摘要，本局已停止。", host.fault)
    }

    @Test fun aRevealBeforeTheLocalLockStopsTheMatch() {
        val host = FootballSession("match", 1, 1)
        val code = tackle(E3).code()
        val salt = FootballDigest.salt()
        assertTrue(host.peerLock(1, FootballDigest.of("match", 1, 2, code, salt)))
        assertFalse(host.peerReveal(1, code, salt))
        assertEquals("对手在你锁定之前就发送了指令，本局已停止。", host.fault)
    }

    @Test fun anIllegalOrUnknownPeerCommandStopsTheMatch() {
        val (host, guest) = pair()
        assertTrue(lock(host, move(E3)))
        assertTrue(lock(guest, tackle(E3)))
        sendLocks(host, guest)
        assertFalse(host.peerReveal(1, 9999, "salt"))
        assertEquals("对手发来的指令无法识别，本局已停止。", host.fault)

        val (other, peer) = pair()
        assertTrue(lock(other, move(E3)))
        assertTrue(lock(peer, tackle(E3)))
        sendLocks(other, peer)
        assertFalse(other.peerReveal(1, tackle(D3).code(), "salt"))
        assertEquals("对手发来了非法指令，本局已停止。", other.fault)
    }

    @Test fun adoptRestoresScoreRoundAndCooldownWithoutReplayingGoals() {
        val (host, guest) = pair()
        for ((first, second) in script) {
            assertTrue(lock(host, first))
            assertTrue(lock(guest, second))
            sendLocks(host, guest)
            sendReveals(host, guest)
            assertTrue(host.next())
            assertTrue(guest.next())
        }
        val fresh = FootballSession("match", 2, 1)
        assertTrue(fresh.adopt(1, host.position.rounds, null))
        assertEquals(host.position, fresh.position)
        assertEquals(FootballPhase.CHOOSE, fresh.phase)
        assertEquals(host.lastRound?.outcome, fresh.lastRound?.outcome)
        assertEquals(host.lastRound?.before, fresh.lastRound?.before)
        assertTrue(fresh.adopt(1, host.position.rounds.dropLast(2), null))
        assertEquals(host.position, fresh.position)
        assertTrue(fresh.adopt(1, host.position.rounds, null))
        assertFalse(fresh.adopt(1, listOf(shoot(1).code(), guard().code()), null))
        assertEquals("对手发来的回合记录无法重放，本局已停止。", fresh.fault)
    }

    @Test fun aSnapshotAheadDropsAPendingLock() {
        val (host, guest) = pair()
        assertTrue(lock(host, move(E3)))
        assertTrue(lock(guest, tackle(E3)))
        sendLocks(host, guest)
        sendReveals(host, guest)

        val fresh = FootballSession("match", 1, 1)
        assertTrue(lock(fresh, move(E3)))
        assertTrue(fresh.adopt(1, host.position.rounds, null))
        assertEquals(FootballPhase.CHOOSE, fresh.phase)
        assertFalse(fresh.locked)
        assertNull(fresh.outgoingLock())
        // The jump still carries the settled round, so the reveal and the recap survive it.
        assertEquals(move(E3), fresh.lastRound?.mine)
        assertEquals(tackle(E3), fresh.lastRound?.theirs)
        assertEquals(host.position, fresh.position)
    }

    @Test fun aLongerSnapshotMustKeepSettledRoundsAndCannotReopenAResignation() {
        val settled = playScript(hostRevealsFirst = true).first.position.rounds
        val local = FootballSession("match", 2, 1)
        val alternative = listOf(guard().code(), move(E3).code())
        assertTrue(local.adopt(1, alternative, null))
        assertNotEquals(alternative, settled.take(2))
        assertFalse(local.adopt(1, settled, null))
        assertEquals(alternative, local.position.rounds)
        val retired = FootballSession("match", 1, 1)
        assertTrue(retired.resign())
        assertFalse(retired.adopt(1, settled, null))
        assertEquals(1, retired.position.resigned)
    }

    @Test fun aSnapshotFromAnotherFirstAttackerStopsTheMatch() {
        val session = FootballSession("match", 1, 1)
        assertFalse(session.adopt(2, emptyList(), null))
        assertEquals("对局的首攻方与本机不一致，本局已停止。", session.fault)
    }

    @Test fun resignEndsTheMatchLocally() {
        val session = FootballSession("match", 1, 1)
        assertTrue(session.resign())
        assertTrue(session.over)
        assertEquals(FootballPhase.OVER, session.phase)
        assertEquals(2, session.position.winner)
        assertFalse(session.resign())
        assertFalse(session.pick(FootballKind.MOVE))
    }

    @Test fun offlineRoundsSettleWithoutADigest() {
        val session = FootballSession("ai", 1, 1)
        assertTrue(lock(session, move(E3)))
        assertFalse(session.settleLocally(shoot(1)))
        assertTrue(session.settleLocally(tackle(E3)))
        assertEquals(FootballPhase.REVEAL, session.phase)
        assertEquals(2, session.position.holder)
        assertNull(session.fault)
        assertTrue(session.next())
        assertEquals(FootballPhase.CHOOSE, session.phase)
        assertNotNull(session.lastRound)
    }

    @Test fun anOfflineMatchAgainstTheAiRunsToAResult() {
        for (difficulty in AiDifficulty.entries) {
            val random = Random(5)
            val session = FootballSession("ai-$difficulty", 1, 1)
            while (!session.over) {
                val mine = checkNotNull(FootballAi.choose(session.position, 1, difficulty, random))
                assertTrue(lock(session, mine))
                val theirs = checkNotNull(FootballAi.choose(session.position, 2, difficulty, random))
                assertTrue(session.settleLocally(theirs))
                assertNull(session.fault)
                if (!session.over) assertTrue(session.next())
            }
            assertNotNull(session.position.winner)
            assertEquals(FootballPhase.OVER, session.phase)
            assertEquals(session.position, FootballRules.restore(1, session.position.rounds, null))
        }
    }

    private val script = listOf(
        move(E3) to tackle(E3),
        move(D3) to move(E3),
        tackle(E3) to move(E2),
    )

    private fun playScript(hostRevealsFirst: Boolean): Pair<FootballSession, FootballSession> {
        val (host, guest) = pair()
        for ((first, second) in script) {
            assertTrue(lock(host, first))
            assertTrue(lock(guest, second))
            sendLocks(host, guest)
            sendReveals(host, guest, hostRevealsFirst)
            assertTrue(host.next())
            assertTrue(guest.next())
        }
        return host to guest
    }

    private fun pair(first: Int = 1) =
        FootballSession("match", 1, first) to FootballSession("match", 2, first)

    private fun lock(session: FootballSession, command: FootballCommand): Boolean {
        if (!session.pick(command.kind)) return false
        if (command.kind != FootballKind.GUARD && !session.target(command.cell)) return false
        return session.lock()
    }

    private fun sendLocks(host: FootballSession, guest: FootballSession) {
        val hostLock = checkNotNull(host.outgoingLock())
        val guestLock = checkNotNull(guest.outgoingLock())
        assertTrue(host.peerLock(guestLock.first, guestLock.second))
        assertTrue(guest.peerLock(hostLock.first, hostLock.second))
    }

    private fun sendReveals(host: FootballSession, guest: FootballSession, hostFirst: Boolean = true) {
        val hostReveal = checkNotNull(host.outgoingReveal())
        val guestReveal = checkNotNull(guest.outgoingReveal())
        if (hostFirst) {
            assertTrue(guest.peerReveal(hostReveal.first, hostReveal.second, hostReveal.third))
            assertTrue(host.peerReveal(guestReveal.first, guestReveal.second, guestReveal.third))
        } else {
            assertTrue(host.peerReveal(guestReveal.first, guestReveal.second, guestReveal.third))
            assertTrue(guest.peerReveal(hostReveal.first, hostReveal.second, hostReveal.third))
        }
    }

    private fun move(cell: Int) = FootballCommand(FootballKind.MOVE, cell)
    private fun guard() = FootballCommand(FootballKind.GUARD)
    private fun shoot(row: Int) = FootballCommand(FootballKind.SHOOT, row)
    private fun tackle(cell: Int) = FootballCommand(FootballKind.TACKLE, cell)

    private companion object {
        const val COLS = FootballRules.COLS
        fun at(col: Int, row: Int) = row * COLS + col
        val D3 = at(3, 2)
        val E2 = at(4, 1)
        val E3 = at(4, 2)
        val F3 = at(5, 2)
        val G3 = at(6, 2)
    }
}
