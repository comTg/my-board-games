package org.boardgames.prototype

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TicTacToePositionTest {
    private val game = BoardGame.TIC_TAC_TOE

    @Test fun recognizesWhiteDiagonalAndRejectsMovesAfterTheWin() {
        val moves = listOf(0, 2, 1, 4, 8, 6)
        val start = BoardPosition.initial(game)
        assertEquals((0..8).toSet(), start.legalMoves)
        assertNull(start.play(1, 9))
        assertNull(start.resign(0))
        val before = BoardPosition.restore(game, moves.dropLast(1), null)!!
        assertEquals(setOf(3, 5, 6, 7), before.legalMoves)
        val result = before.play(2, 6)!!
        assertEquals(2, result.winner)
        assertEquals(setOf(2, 4, 6), result.winning.toSet())
        assertEquals(emptySet<Int>(), result.legalMoves)
        assertEquals(result, BoardPosition.restore(game, moves, null))
        assertNull(BoardPosition.restore(game, moves + 7, null))
    }

    @Test fun lastPlacementCanWinOrDraw() {
        val drawMoves = listOf(0, 1, 2, 4, 3, 5, 7, 6, 8)
        val draw = BoardPosition.restore(game, drawMoves, null)!!
        assertEquals(0, draw.winner)
        assertEquals(9, draw.revision)
        assertEquals(emptyList<Int>(), draw.winning)
        assertEquals(emptySet<Int>(), draw.legalMoves)

        val win = BoardPosition.restore(game, listOf(0, 1, 4, 2, 3, 5, 7, 6, 8), null)!!
        assertEquals(1, win.winner)
        assertEquals(setOf(0, 4, 8), win.winning.toSet())
    }
}
