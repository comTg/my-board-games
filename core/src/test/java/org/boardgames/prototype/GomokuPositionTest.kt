package org.boardgames.prototype

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class GomokuPositionTest {
    private val game = BoardGame.GOMOKU

    @Test fun rejectsWrongTurnOccupiedAndOutOfBounds() {
        val initial = BoardPosition.initial(game)
        assertEquals((0 until game.maxMoves).toSet(), initial.legalMoves)
        assertNull(initial.play(2, 0))
        assertNull(initial.play(1, -1))
        assertNull(initial.play(1, 225))
        val position = initial.play(1, 0)!!
        assertEquals(2, position.turn)
        assertEquals((1 until game.maxMoves).toSet(), position.legalMoves)
        assertNull(position.play(2, 0))
        assertNull(position.play(1, 1))
        assertEquals(0, initial.revision)
        assertEquals(0, initial.board[0])
    }

    @Test fun allFourDirectionsAndLastMoveWins() {
        val rows = listOf(listOf(0, 1, 2, 3, 4), listOf(0, 15, 30, 45, 60),
            listOf(0, 16, 32, 48, 64), listOf(4, 18, 32, 46, 60))
        for (line in rows) {
            val moves = line.zip(listOf(200, 201, 202, 203, 204)).flatMap { listOf(it.first, it.second) }
            val result = BoardPosition.restore(game, moves.dropLast(1), null)!!
            assertEquals(1, result.winner)
            assertEquals(line.toSet(), result.winning.toSet())
            assertEquals(emptySet<Int>(), result.legalMoves)
            assertNull(result.play(2, 211))
            assertNull(BoardPosition.restore(game, moves, null))
        }
    }

    @Test fun fillsGapForLongLineWithoutWrappingEdges() {
        val longLine = BoardPosition.restore(game, listOf(0, 200, 1, 201, 2, 202, 4, 203, 5, 209, 3), null)!!
        assertEquals((0..5).toList(), longLine.winning)
        val wrapping = BoardPosition.restore(game, listOf(12, 200, 13, 201, 14, 202, 15, 203, 16), null)!!
        assertNull(wrapping.winner)
    }

    @Test fun fullBoardWithoutLineIsDraw() {
        val black = (0 until game.maxMoves).filter { (it % 15 + 2 * (it / 15)) % 4 < 2 }
        val blackSet = black.toSet()
        val white = (0 until game.maxMoves).filter { it !in blackSet }
        assertEquals(white.size + 1, black.size)
        val moves = black.zip(white).flatMap { listOf(it.first, it.second) } + black.last()
        val result = BoardPosition.restore(game, moves, null)!!
        assertEquals(225, result.revision)
        assertEquals(0, result.winner)
        assertNull(result.resign(2))
    }

    @Test fun resignationCountsAsARevisionWithoutAddingAStone() {
        val start = BoardPosition.initial(game).play(1, 20)!!
        val result = start.resign(1)!! // Either player may resign, including off-turn.
        assertEquals(2, result.winner)
        assertEquals(2, result.revision)
        assertEquals(listOf(20), result.moves)
        assertEquals(result, BoardPosition.restore(game, result.moves, result.resigned))
        assertNull(BoardPosition.restore(game, listOf(20, 20), null))
        assertNotNull(BoardPosition.initial(game).resign(2))
    }
}
