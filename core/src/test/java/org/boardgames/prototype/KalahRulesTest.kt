package org.boardgames.prototype

import org.junit.Assert.*
import org.junit.Test

class KalahRulesTest {
    @Test fun openingIsImmutableAndAnOwnStoreLandingKeepsTheTurn() {
        val start = KalahPosition.initial()
        assertEquals(listOf(4, 4, 4, 4, 4, 4, 0, 4, 4, 4, 4, 4, 4, 0), start.board)
        assertEquals((0..5).toSet(), start.legalMoves)
        for (pit in listOf(-1, 6, 7, 13, 14, Int.MAX_VALUE)) assertNull(start.play(pit))
        val after = requireNotNull(start.play(2))
        assertEquals(1, after.turn)
        assertEquals(6, after.lastLanding)
        assertEquals(4, after.lastSown)
        assertEquals(1, after.board[6])
        assertNull(after.winner)
        assertNull(after.play(2))
        assertEquals(2, requireNotNull(after.play(0)).turn)
        assertEquals(4, start.board[2])
        val source = start.board.toMutableList()
        val independent = KalahPosition.fromBoard(source, 1)
        source[2] = 0
        assertEquals(start, independent)
    }

    @Test fun crossesMultipleLapsDepositingOnlyInTheMoversStore() {
        val red = KalahPosition.fromBoard(listOf(27, 1, 0, 0, 0, 0, 8, 1, 0, 0, 0, 0, 0, 11), 1)
        val after = requireNotNull(red.play(0))
        assertEquals(1, after.lastLanding)
        assertEquals(0, after.lastCaptured)
        assertEquals(2, after.turn)
        assertEquals(listOf(2, 4, 2, 2, 2, 2, 10, 3, 2, 2, 2, 2, 2, 11), after.board)
        val blue = KalahPosition.fromBoard(red.board.drop(7) + red.board.take(7), 2)
        val mirrored = requireNotNull(blue.play(7))
        assertEquals(8, mirrored.lastLanding)
        assertEquals(1, mirrored.turn)
        assertEquals(after.board.drop(7) + after.board.take(7), mirrored.board)
    }

    @Test fun oneLapCanCaptureFromTheEmptiedStartingPit() {
        val start = KalahPosition.fromBoard(listOf(13, 2, 0, 0, 0, 0, 12, 1, 0, 0, 0, 0, 4, 16), 1)
        val after = requireNotNull(start.play(0))
        assertEquals(0, after.lastLanding)
        assertEquals(6, after.lastCaptured)
        assertEquals(19, after.board[6])
        assertEquals(0, after.board[0])
        assertEquals(0, after.board[12])
        assertEquals(48, after.board.sum())
    }

    @Test fun emptyOppositeDoesNotCapture() {
        val start = KalahPosition.fromBoard(listOf(1, 0, 0, 0, 0, 0, 20, 7, 0, 0, 0, 0, 0, 20), 1)
        val after = requireNotNull(start.play(0))
        assertEquals(0, after.lastCaptured)
        assertEquals(1, after.board[1])
        assertEquals(20, after.board[6])
    }

    @Test fun captureCanEmptyOpponentsSideAndSweepMoversRemainingSeeds() {
        val start = KalahPosition.fromBoard(listOf(1, 0, 0, 0, 0, 3, 20, 0, 0, 0, 0, 2, 0, 22), 1)
        val after = requireNotNull(start.play(0))
        assertEquals(3, after.lastCaptured)
        assertEquals(1, after.winner)
        assertEquals(List(14) { if (it == 6) 26 else if (it == 13) 22 else 0 }, after.board)
        assertTrue(after.legalMoves.isEmpty())
        assertNull(after.play(11))
    }

    @Test fun naturalClearOverridesExtraTurnAndMoveLimitWhileNonClearAtLimitDraws() {
        val live = KalahPosition.fromBoard(KalahPosition.initial().board, 1, moveCount = 511)
        val capped = requireNotNull(live.play(2))
        assertEquals(0, capped.winner)
        assertEquals(512, capped.moveCount)
        assertTrue(capped.endedByMoveLimit)
        assertTrue(capped.legalMoves.isEmpty())
        assertEquals(1, capped.board[6])
        assertEquals(4, capped.board[7]) // No sweep on the defensive draw.
        assertEquals(48, capped.board.sum())

        fun finish(redStore: Int): KalahPosition = requireNotNull(KalahPosition.fromBoard(
            listOf(0, 0, 0, 0, 0, 1, redStore, 5, 0, 0, 0, 0, 0, 42 - redStore), 1, 511).play(5))
        val win = finish(24)
        assertEquals(1, win.winner)
        assertEquals(25, win.board[6])
        assertEquals(23, win.board[13])
        assertFalse(win.endedByMoveLimit)
        assertTrue(win.legalMoves.isEmpty())
        val draw = finish(23)
        assertEquals(0, draw.winner)
        assertFalse(draw.endedByMoveLimit)
        assertEquals(24, draw.board[13])
    }
}
