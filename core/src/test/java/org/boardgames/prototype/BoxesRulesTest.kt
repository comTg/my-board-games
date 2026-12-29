package org.boardgames.prototype

import org.junit.Assert.*
import org.junit.Test

class BoxesRulesTest {
    @Test fun startsWithFortyEdgesAndRejectsOutOfBoundsAndDuplicates() {
        val start = BoxesPosition.initial()
        assertEquals((0..39).toSet(), start.legalMoves)
        assertEquals(List(40) { 0 }, start.board)
        assertEquals(List(16) { 0 }, start.cells)
        assertEquals(1, start.turn)
        assertNull(start.winner)
        for (invalid in listOf(Int.MIN_VALUE, -1, 40, Int.MAX_VALUE)) assertNull(start.play(invalid))
        val next = requireNotNull(start.play(39))
        assertEquals(1, next.board[39])
        assertEquals(2, next.turn)
        assertNull(next.play(39))
        assertEquals(0, start.board[39])
        assertTrue(39 in start.legalMoves)
        assertFalse(39 in next.legalMoves)
    }

    @Test fun sharedVerticalEdgeScoresTwoCellsAndANonScoringMoveEndsTheStreak() {
        val before = after(listOf(1, 5, 21, 2, 6, 23))
        val closed = requireNotNull(before.play(22))
        assertEquals(1, closed.board[22])
        assertEquals(listOf(0, 1, 1, 0) + List(12) { 0 }, closed.cells)
        assertEquals(1, closed.turn)
        assertEquals(List(16) { 0 }, before.cells)
        assertEquals(2, closed.play(0)?.turn)
    }

    @Test fun sharedHorizontalEdgeCanCloseTheBottomRightTwoCellsWithoutWrapping() {
        val position = after(listOf(11, 19, 33, 34, 38, 39, 15))
        assertEquals(setOf(11, 15), position.cells.indices.filter { position.cells[it] == 1 }.toSet())
        assertEquals(1, position.turn)
        assertNull(position.winner)
    }

    @Test fun consecutiveSingleCapturesKeepTheSameSideEvenAcrossEvenMoveCounts() {
        val first = after(listOf(0, 4, 20, 21))
        assertEquals(2, first.turn)
        assertEquals(2, first.cells[0])
        val second = listOf(1, 5, 22).fold(first) { position, edge -> requireNotNull(position.play(edge)) }
        assertEquals(2, second.turn)
        assertEquals(2, second.cells[1])
        assertEquals(1, second.play(2)?.turn)
    }

    @Test fun fullBoardDrawsOrAwardsTheMajorityAndRefusesFurtherPlay() {
        val before = after((0..38).toList())
        assertNull(before.winner)
        val draw = requireNotNull(before.play(39))
        assertEquals(0, draw.winner)
        assertEquals(8, draw.cells.count { it == 1 })
        assertEquals(8, draw.cells.count { it == 2 })
        assertTrue(draw.legalMoves.isEmpty())
        assertNull(draw.play(0))

        // Draw every edge except interior horizontals; they then close boxes in pairs.
        val last = listOf(4, 5, 6, 7, 12, 13, 14, 15)
        val sweep = after((0..39).filterNot { it in last } + last)
        assertEquals(1, sweep.winner)
        assertEquals(List(16) { 1 }, sweep.cells)
    }

    private fun after(moves: List<Int>) = moves.fold(BoxesPosition.initial()) { position, edge ->
        requireNotNull(position.play(edge))
    }
}
