package org.boardgames.prototype

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectFourAiTest {
    @Test fun immediateWinTakesPriorityOverDefending() {
        val position = restore(
            40, 36, 39, 29, 33, 37, 32, 41, 34, 30, 25, 23, 27, 38, 20, 22, 26, 18, 11, 13, 15, 31, 8, 19,
        )
        assertEquals(setOf(24), winningDrops(position))
        assertEquals(setOf(35, 16, 24), winningDrops(after(position, 1)))
        for (hard in listOf(false, true)) {
            assertEquals(24, choose(position, hard))
            assertNull(choose(after(position, 24), hard))
        }
    }

    @Test fun avoidsProvidingSupportForAnOpponentsWinningCell() {
        val position = restore(41, 35, 36, 34, 29, 22, 27, 15, 37, 30, 8, 39, 40, 33, 1, 23)
        assertTrue(winningDrops(position).isEmpty())
        assertFalse(31 in position.legalMoves)
        assertEquals(setOf(31), winningDrops(after(position, 38)))
        assertEquals(setOf(38), position.legalMoves.filter { winningDrops(after(position, it)).isNotEmpty() }.toSet())
        for (hard in listOf(false, true)) {
            val move = checkNotNull(choose(position, hard))
            assertTrue(move in position.legalMoves)
            assertTrue(winningDrops(after(position, move)).isEmpty())
        }
    }

    @Test fun returnsALegalMoveWhenTheOnlyBlockUnlocksAnotherWin() {
        val position = restore(
            39, 38, 37, 40, 30, 31, 23, 41, 24, 16, 9, 36, 17, 35, 10, 34,
            27, 3, 33, 2, 20, 32, 28, 26, 29, 25, 22, 13, 19, 21, 6,
        )
        assertTrue(winningDrops(position).isEmpty())
        assertEquals(setOf(11), winningDrops(after(position, 18)))
        for (move in position.legalMoves - 18) assertEquals(setOf(18), winningDrops(after(position, move)))
        for (hard in listOf(false, true)) {
            val move = checkNotNull(choose(position, hard))
            assertTrue(move in position.legalMoves)
            assertTrue(winningDrops(after(position, move)).isNotEmpty())
        }
    }

    @Test fun hardFindsTheUniqueWinInAnEightCellEndgame() {
        val position = restore(
            38, 36, 35, 41, 39, 28, 31, 32, 29, 37, 24, 30, 21, 34, 14, 27, 7,
            22, 15, 0, 25, 23, 20, 17, 18, 8, 16, 13, 40, 10, 11, 9, 3, 4,
        )
        val side = position.turn
        val remaining = position.game.maxMoves - position.moves.size
        val outcomes = position.legalMoves.associateWith { oracle(after(position, it), side, remaining - 1) }
        assertEquals(mapOf(1 to 0, 2 to 0, 33 to 0, 6 to 1), outcomes)
        // Playing 6 forces a win in seven total drops, but not in five.
        assertEquals(0, oracle(after(position, 6), side, 4))
        assertEquals(1, oracle(after(position, 6), side, 6))
        assertEquals(1, outcomes[checkNotNull(choose(position, hard = true))])
        assertEquals(0, outcomes[checkNotNull(choose(position, hard = false))])
    }

    private fun choose(position: BoardPosition, hard: Boolean): Int? = ConnectFourAi.chooseMove(position, hard) {}

    private fun restore(vararg moves: Int): BoardPosition =
        checkNotNull(BoardPosition.restore(BoardGame.CONNECT_FOUR, moves.toList(), null))

    private fun after(position: BoardPosition, move: Int): BoardPosition = checkNotNull(position.play(position.turn, move))

    private fun winningDrops(position: BoardPosition): Set<Int> =
        position.legalMoves.filterTo(mutableSetOf()) { after(position, it).winner == position.turn }

    // Exhaustive minimax through the public rules only; an unfinished line at the horizon is neutral.
    private fun oracle(position: BoardPosition, side: Int, plies: Int): Int {
        position.winner?.let { return if (it == 0) 0 else if (it == side) 1 else -1 }
        if (plies == 0) return 0
        val results = position.legalMoves.map { oracle(after(position, it), side, plies - 1) }
        return if (position.turn == side) results.max() else results.min()
    }
}
