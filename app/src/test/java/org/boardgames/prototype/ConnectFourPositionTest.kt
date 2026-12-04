package org.boardgames.prototype

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ConnectFourPositionTest {
    private val game = BoardGame.CONNECT_FOUR

    @Test fun dropsToTheLowestOpenCellAndRejectsFullColumns() {
        val initial = BoardPosition.initial(game)
        assertEquals((35..41).toSet(), initial.legalMoves)
        assertNull(initial.play(1, 28))
        assertNull(initial.play(2, 35))
        assertNull(initial.play(1, game.cells))
        val pile = listOf(35, 28, 21, 14, 7, 0)
        val position = BoardPosition.restore(game, pile, null)!!
        assertEquals((36..41).toSet(), position.legalMoves)
        assertEquals(listOf(2, 1, 2, 1, 2, 1), (0..35 step 7).map(position.board::get))
        assertNull(position.play(1, 35))
        assertNull(BoardPosition.restore(game, listOf(35, 21), null))
    }

    @Test fun replayFindsHorizontalVerticalAndBothDiagonalWins() {
        val games = listOf(
            listOf(35, 41, 36, 34, 37, 27, 38) to setOf(35, 36, 37, 38),
            listOf(35, 36, 28, 29, 21, 37, 14) to setOf(14, 21, 28, 35),
            listOf(35, 36, 29, 37, 30, 38, 23, 31, 39, 24, 17) to setOf(17, 23, 29, 35),
        )
        for ((moves, winning) in games + listOf(games.last().let { (moves, winning) ->
            fun mirror(index: Int) = index / 7 * 7 + 6 - index % 7
            moves.map(::mirror) to winning.map(::mirror).toSet()
        })) {
            val position = BoardPosition.restore(game, moves, null)!!
            assertEquals(1, position.winner)
            assertEquals(winning, position.winning.toSet())
            assertNull(BoardPosition.restore(game, moves + 40, null))
        }
    }

    @Test fun fullBoardWithoutFourIsDrawn() {
        val moves = listOf(35, 38, 41, 37, 40, 31, 34, 36, 39, 33, 27, 24, 28, 20, 13, 6, 26, 29, 32, 30,
            17, 10, 23, 25, 18, 11, 21, 16, 22, 14, 19, 15, 9, 4, 3, 8, 1, 12, 7, 5, 0, 2)
        val end = BoardPosition.restore(game, moves, null)!!
        assertEquals(0, end.winner)
        assertEquals(42, end.revision)
        assertEquals(emptySet<Int>(), end.legalMoves)
        assertNull(end.resign(1))
    }
}
