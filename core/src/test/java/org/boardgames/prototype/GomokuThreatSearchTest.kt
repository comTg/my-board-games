package org.boardgames.prototype

import java.util.concurrent.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class GomokuThreatSearchTest {
    private val whiteAttack = intArrayOf(41, 144, 32, 142, 34, 66, 82, 126, 132, 111, 191, 127, 139)

    @Test fun hardFindsASevenPlyForcedWinInsteadOfPlayingTheSecondThreatFirst() {
        val position = replay(*whiteAttack)
        assertEquals(96, BoardAi.chooseMove(position, AiDifficulty.HARD))
        val fork = replay(*whiteAttack, 96, 81, 141, 156, 143)
        for ((blocked, winning) in listOf(140 to 145, 145 to 140)) {
            val response = checkNotNull(fork.play(1, blocked))
            assertEquals(2, response.play(2, winning)?.winner)
        }
    }

    @Test fun hardDefendsAgainstTheOpponentsContinuousFours() {
        val position = replay(67, 42, 68, 117, 139, 162, 85, 176, 125, 158, 128, 92, 110, 77, 69, 154, 109)
        assertEquals(66, BoardAi.chooseMove(position, AiDifficulty.HARD))
        val missed = checkNotNull(position.play(2, 70))
        assertNotNull(GomokuThreatSearch(missed.board) {}.win(1))
        val defended = checkNotNull(position.play(2, 66))
        assertNull(GomokuThreatSearch(defended.board) {}.win(1))
    }

    @Test fun cancellationUnwindsTemporaryStonesBeforeReturning() {
        val position = replay(*whiteAttack)
        var scans = 0
        val search = GomokuThreatSearch(position.board) {
            if (++scans == 2) throw CancellationException()
        }
        assertThrows(CancellationException::class.java) { search.win(position.turn) }
        assertEquals(96, search.win(position.turn))
    }

    @Test fun overlappingWindowsWithTheSameBlockerAreNotADoubleThreat() {
        val position = replay(108, 107, 109, 114, 111, 0, 113, 30)
        // Playing F8 or H8 makes overlapping fours, but the other point blocks both.
        assertNull(GomokuThreatSearch(position.board) {}.win(position.turn))
    }

    @Test fun aFourIsNotForcingWhenTheOpponentCanWinInsteadOfBlocking() {
        val position = replay(111, 1, 112, 2, 113, 3, 0, 4)
        // Black could make an open four at F8, but White would win at F1.
        assertNull(GomokuThreatSearch(position.board) {}.win(position.turn))
        assertEquals(5, BoardAi.chooseMove(position, AiDifficulty.HARD))
    }

    @Test fun joiningTwoRunsAtTheBoardEdgeCountsAsAWinUnderFreestyleRules() {
        val position = replay(210, 0, 211, 2, 212, 30, 214, 32, 215, 60)
        val move = BoardAi.chooseMove(position, AiDifficulty.HARD)
        assertEquals(213, move)
        val won = position.play(position.turn, checkNotNull(move))
        assertEquals(position.turn, won?.winner)
        assertEquals(6, won?.winning?.size)
    }

    private fun replay(vararg moves: Int): BoardPosition =
        checkNotNull(BoardPosition.restore(BoardGame.GOMOKU, moves.toList(), null))
}
