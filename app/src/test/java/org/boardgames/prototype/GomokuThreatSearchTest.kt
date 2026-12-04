package org.boardgames.prototype

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GomokuThreatSearchTest {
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
