package org.boardgames.prototype

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReversiPositionTest {
    private val game = BoardGame.REVERSI

    @Test fun standardOpeningRejectsMovesWithoutBracketsAndFlipsOnReplay() {
        val start = BoardPosition.initial(game)
        assertEquals(1, start.turn)
        assertEquals(0, start.revision)
        assertEquals(mapOf(27 to 2, 28 to 1, 35 to 1, 36 to 2),
            start.board.withIndex().filter { it.value != 0 }.associate { it.index to it.value })
        assertEquals(setOf(19, 26, 37, 44), start.legalMoves)
        assertNull(start.play(2, 19))
        assertNull(start.play(1, 27))
        assertNull(start.play(1, 20))
        assertNull(BoardPosition.restore(game, listOf(20), null))

        val afterBlack = start.play(1, 19)!!
        assertEquals(1, afterBlack.board[27])
        assertEquals(2, start.board[27])
        assertEquals(2, afterBlack.turn)
        assertEquals(setOf(18, 20, 34), afterBlack.legalMoves)
        val afterWhite = afterBlack.play(2, 18)!!
        assertEquals(2, afterWhite.board[27])
        assertEquals(1, afterWhite.board[19])
        assertNull(afterWhite.passed)
        assertEquals(afterWhite, BoardPosition.restore(game, listOf(19, 18), null))
        assertNull(BoardPosition.restore(game, listOf(19, 19), null))
    }

    @Test fun automaticallySkipsBlackThenEndsWithVacanciesWhenNeitherCanMove() {
        val moves = listOf(
            37, 29, 18, 46, 21, 34, 43, 13, 33, 26, 22, 40, 45, 10, 20, 30, 17, 54, 19, 31,
            1, 50, 52, 11, 57, 44, 32, 12, 53, 51, 25, 9, 61, 59, 4, 49, 15, 41, 39, 24,
            55, 3, 16, 47, 60, 5, 48, 62, 63, 14, 38, 42, 8, 56, 23, 0, 58, 6, 2,
        )
        val beforePass = BoardPosition.restore(game, moves.take(57), null)!!
        assertEquals(2, beforePass.turn)
        assertNull(beforePass.passed)

        val afterPass = beforePass.play(2, 6)!!
        assertEquals(1, afterPass.passed)
        assertEquals(2, afterPass.turn)
        assertEquals(58, afterPass.revision)
        assertNull(afterPass.winner)
        assertEquals(setOf(2), afterPass.legalMoves)
        assertNull(afterPass.play(1, 2))
        assertEquals(afterPass, BoardPosition.restore(game, moves.dropLast(1), null))
        assertNull(afterPass.resign(2)!!.passed)

        val end = afterPass.play(2, 2)!!
        // The last placement brackets west, south, and southeast simultaneously.
        assertEquals(listOf(1, 1, 1), listOf(1, 10, 11).map { afterPass.board[it] })
        assertEquals(listOf(2, 2, 2), listOf(1, 10, 11).map { end.board[it] })
        assertEquals(0, end.board[7])
        assertEquals(25, end.board.count { it == 1 })
        assertEquals(38, end.board.count { it == 2 })
        assertEquals(2, end.winner)
        assertEquals(emptyList<Int>(), end.winning)
        assertEquals(emptySet<Int>(), end.legalMoves)
        assertNull(end.passed)
        assertEquals(end, BoardPosition.restore(game, moves, null))
        assertNull(BoardPosition.restore(game, moves + 7, null))
    }

    @Test fun equalPieceCountsAreDrawn() {
        val moves = listOf(
            19, 34, 45, 20, 21, 54, 42, 13, 44, 18, 33, 37, 38, 46, 30, 22, 12, 29, 17, 16,
            15, 23, 63, 52, 43, 5, 9, 49, 51, 59, 25, 7, 4, 2, 10, 32, 0, 1, 24, 11,
            39, 41, 53, 47, 55, 3, 8, 62, 61, 60, 48, 26, 58, 40, 50, 56, 31, 57, 6, 14,
        )
        val end = BoardPosition.restore(game, moves, null)!!
        assertEquals(60, end.revision)
        assertEquals(32, end.board.count { it == 1 })
        assertEquals(32, end.board.count { it == 2 })
        assertEquals(0, end.winner)
        assertEquals(emptySet<Int>(), end.legalMoves)
        assertNull(BoardPosition.restore(game, moves, 1))
    }
}
