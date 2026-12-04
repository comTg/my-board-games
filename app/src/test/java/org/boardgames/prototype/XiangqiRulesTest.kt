package org.boardgames.prototype

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class XiangqiRulesTest {
    private val rules = XiangqiRules
    private val g = XiangqiRules.GENERAL
    private val a = XiangqiRules.ADVISOR
    private val e = XiangqiRules.ELEPHANT
    private val h = XiangqiRules.HORSE
    private val r = XiangqiRules.CHARIOT
    private val c = XiangqiRules.CANNON
    private val s = XiangqiRules.SOLDIER

    @Test fun standardSetupEncodingAndOpeningMoveCounts() {
        val board = rules.initial()
        assertEquals(listOf(9, 10, 90), listOf(rules.WIDTH, rules.HEIGHT, rules.CELLS))
        assertEquals(
            listOf(
                listOf(-r, -h, -e, -a, -g, -a, -e, -h, -r),
                List(9) { 0 }, listOf(0, -c, 0, 0, 0, 0, 0, -c, 0),
                listOf(-s, 0, -s, 0, -s, 0, -s, 0, -s),
                List(9) { 0 }, List(9) { 0 }, listOf(s, 0, s, 0, s, 0, s, 0, s),
                listOf(0, c, 0, 0, 0, 0, 0, c, 0), List(9) { 0 },
                listOf(r, h, e, a, g, a, e, h, r),
            ).flatten(),
            board,
        )
        assertEquals(listOf(0, 1, 2), listOf(rules.side(0), rules.side(r), rules.side(-r)))
        assertEquals(8099, rules.encode(89, 89))
        assertEquals(89, rules.from(rules.encode(89, 0)))
        assertEquals(89, rules.to(rules.encode(0, 89)))
        assertFalse(rules.inCheck(board, 1))
        assertFalse(rules.inCheck(board, 2))
        assertEquals(44, rules.legalMoves(board, 2).size)
        val redMoves = rules.legalMoves(board, 1)
        assertEquals(44, redMoves.size)
        assertEquals(1920, redMoves.sumOf { rules.legalMoves(rules.apply(board, it), 2).size })
        assertFalse(rules.isLegal(board, 1, -1))
        assertFalse(rules.isLegal(board, 1, 8100))
        assertFalse(rules.isLegal(board, 0, mv(6, 0, 5, 0)))
        assertFalse(rules.isLegal(board, 1, mv(3, 0, 4, 0)))
        assertFalse(rules.isLegal(board, 1, mv(5, 0, 4, 0)))
        assertFalse(rules.isLegal(board, 1, mv(6, 0, 6, 0)))
    }

    @Test fun generalAndAdvisorStayInTheirPalace() {
        val board = position(at(7, 3) to g, at(0, 4) to -g, at(8, 4) to a, at(1, 3) to -a, at(4, 4) to s)
        checkMoves(board, 1, at(7, 3), at(7, 4), at(8, 3))
        checkMoves(board, 1, at(8, 4), at(7, 5), at(9, 3), at(9, 5))
        checkMoves(board, 2, at(0, 4), at(0, 3), at(0, 5), at(1, 4))
        checkMoves(board, 2, at(1, 3), at(2, 4))
    }

    @Test fun elephantCannotCrossRiverOrJumpItsEye() {
        val board = position(at(9, 3) to g, at(0, 4) to -g, at(5, 2) to e, at(6, 3) to -s,
            at(7, 0) to -s, at(4, 6) to -e, at(3, 7) to s)
        checkMoves(board, 1, at(5, 2), at(7, 0))
        checkMoves(board, 2, at(4, 6), at(2, 4))
    }

    @Test fun horseUsesAnOrthogonalLegAndCanCaptureButNotLandOnAFriend() {
        val board = position(at(9, 3) to g, at(0, 4) to -g, at(4, 4) to h, at(3, 4) to -s,
            at(4, 5) to s, at(5, 2) to s, at(6, 3) to -s)
        checkMoves(board, 1, at(4, 4), at(3, 2), at(6, 3), at(6, 5))
        val after = rules.apply(board, mv(4, 4, 6, 3))
        assertEquals(0, after[at(4, 4)])
        assertEquals(h, after[at(6, 3)])
        assertEquals(h, board[at(4, 4)])
        assertEquals(-s, board[at(6, 3)])
        assertEquals(2, board.indices.count { board[it] != after[it] })
    }

    @Test fun chariotStopsAtFirstPieceAndDoesNotWrapAcrossRows() {
        val board = position(at(9, 3) to g, at(0, 4) to -g, at(4, 0) to r,
            at(2, 0) to -s, at(1, 0) to -r, at(7, 0) to s, at(4, 2) to s)
        checkMoves(board, 1, at(4, 0), at(2, 0), at(3, 0), at(5, 0), at(6, 0), at(4, 1))
    }

    @Test fun cannonCapturesOnlyOverOneScreenAndNeverJumpsToAnEmptySquare() {
        val board = position(at(9, 3) to g, at(0, 4) to -g, at(4, 4) to c,
            at(4, 6) to s, at(4, 8) to -r, at(4, 2) to -s, at(4, 0) to -r,
            at(2, 4) to s, at(1, 4) to s, at(6, 4) to -r)
        checkMoves(board, 1, at(4, 4), at(4, 3), at(4, 5), at(4, 0), at(4, 8), at(3, 4), at(5, 4))
        val twoScreens = board.toMutableList().apply { this[at(4, 7)] = s }
        assertFalse(rules.isLegal(twoScreens, 1, mv(4, 4, 4, 8)))
    }

    @Test fun soldierMovesForwardAndGainsSidewaysCapturesOnlyAfterCrossing() {
        val board = position(at(9, 3) to g, at(0, 4) to -g, at(5, 0) to s, at(5, 2) to s,
            at(4, 7) to s, at(4, 8) to -r, at(4, 6) to s, at(0, 0) to s,
            at(4, 3) to -s, at(5, 5) to -s, at(9, 8) to -s)
        checkMoves(board, 1, at(5, 0), at(4, 0))
        checkMoves(board, 1, at(4, 7), at(3, 7), at(4, 8))
        checkMoves(board, 1, at(0, 0), at(0, 1))
        checkMoves(board, 2, at(4, 3), at(5, 3))
        checkMoves(board, 2, at(5, 5), at(6, 5), at(5, 4), at(5, 6))
        checkMoves(board, 2, at(9, 8), at(9, 7))
    }

    @Test fun aPinnedPieceMustKeepTheGeneralsSeparatedAndGeneralsCannotBeCaptured() {
        val board = position(at(9, 4) to g, at(0, 4) to -g, at(5, 4) to r)
        assertFalse(rules.inCheck(board, 1))
        assertTrue(rules.inCheck(board, 2))
        checkMoves(board, 1, at(5, 4), *(1..8).filter { it != 5 }.map { at(it, 4) }.toIntArray())
        val facing = position(at(9, 4) to g, at(0, 4) to -g)
        assertTrue(rules.inCheck(facing, 1))
        assertTrue(rules.inCheck(facing, 2))
        checkMoves(facing, 1, at(9, 4), at(9, 3), at(9, 5))
        checkMoves(facing, 2, at(0, 4), at(0, 3), at(0, 5))
        val offset = position(at(9, 3) to g, at(0, 4) to -g)
        assertFalse(rules.isLegal(offset, 1, mv(9, 3, 9, 4)))
    }

    @Test fun onlyMovesResolvingCheckAreLegalIncludingInterpositionOrCapturingTheAttacker() {
        val board = position(at(9, 4) to g, at(0, 3) to -g, at(1, 4) to -r,
            at(6, 0) to r, at(1, 1) to r)
        assertTrue(rules.inCheck(board, 1))
        checkMoves(board, 1, at(6, 0), at(6, 4))
        checkMoves(board, 1, at(1, 1), at(1, 4))
        checkMoves(board, 1, at(9, 4), at(9, 5))
        assertTrue(rules.hasLegalMove(board, 1))
        val evasions = rules.legalMoves(board, 1)
        for (move in evasions) assertFalse(rules.inCheck(rules.apply(board, move), 1))
        assertEquals(setOf(mv(1, 1, 1, 4)), rules.legalMoves(board, 1, capturesOnly = true))
    }

    @Test fun cannonCheckCanBeBrokenByRemovingItsScreenOrAddingASecond() {
        val board = position(at(9, 4) to g, at(0, 3) to -g, at(2, 4) to -c, at(6, 4) to r, at(5, 0) to r)
        assertTrue(rules.inCheck(board, 1))
        assertFalse(rules.isLegal(board, 1, mv(6, 4, 5, 4)))
        assertTrue(rules.isLegal(board, 1, mv(6, 4, 6, 5)))
        assertTrue(rules.isLegal(board, 1, mv(5, 0, 5, 4)))
        val noScreen = position(at(9, 4) to g, at(0, 3) to -g, at(2, 4) to -c, at(5, 0) to r)
        assertFalse(rules.inCheck(noScreen, 1))
        assertFalse(rules.isLegal(noScreen, 1, mv(5, 0, 5, 4)))
    }

    @Test fun detectsHorseLegAndSoldierDirectionWhenCheckingAGeneral() {
        val horseCheck = position(at(8, 4) to g, at(0, 3) to -g, at(6, 3) to -h, at(7, 0) to r)
        assertTrue(rules.inCheck(horseCheck, 1))
        assertTrue(rules.isLegal(horseCheck, 1, mv(7, 0, 7, 3)))
        assertFalse(rules.isLegal(horseCheck, 1, mv(7, 0, 7, 4)))
        assertFalse(rules.inCheck(rules.apply(horseCheck, mv(7, 0, 7, 3)), 1))
        for ((row, col) in listOf(7 to 4, 8 to 3, 8 to 5, 9 to 4)) {
            val board = position(at(8, 4) to g, at(0, 3) to -g, at(row, col) to -s)
            assertEquals(row != 9, rules.inCheck(board, 1))
        }
        assertTrue(rules.inCheck(position(at(9, 3) to g, at(0, 4) to -g, at(1, 4) to s), 2))
    }

    @Test fun noLegalMoveForEitherCheckmateOrStalemate() {
        val mate = position(at(9, 3) to g, at(0, 4) to -g, at(0, 0) to r, at(1, 0) to r)
        assertTrue(rules.inCheck(mate, 2))
        assertFrozen(mate, 2)
        val stalemate = position(at(9, 4) to g, at(0, 4) to -g, at(1, 0) to r, at(3, 3) to r,
            at(3, 5) to r, at(5, 4) to s)
        assertFalse(rules.inCheck(stalemate, 2))
        assertFrozen(stalemate, 2)
        val escape = stalemate.toMutableList().apply { this[at(3, 3)] = 0 }
        assertTrue(rules.hasLegalMove(escape, 2))
        assertEquals(setOf(mv(0, 4, 0, 3)), rules.legalMoves(escape, 2))
    }

    @Test fun standardOpeningCanReachCheckmateInSevenPlies() {
        val moves = listOf(
            mv(7, 1, 7, 4), mv(2, 1, 5, 1), mv(7, 4, 3, 4), mv(0, 7, 2, 6),
            mv(7, 7, 7, 4), mv(5, 1, 5, 4), mv(7, 4, 5, 4),
        )
        var board = rules.initial()
        for ((index, move) in moves.withIndex()) {
            val side = index % 2 + 1
            assertTrue("ply ${index + 1}", rules.isLegal(board, side, move))
            assertTrue(move in rules.legalMoves(board, side))
            board = rules.apply(board, move)
            assertFalse(rules.inCheck(board, side))
        }
        assertTrue(rules.inCheck(board, 2))
        assertFrozen(board, 2)
    }

    private fun position(vararg pieces: Pair<Int, Int>): List<Int> = MutableList(rules.CELLS) { 0 }.apply {
        for ((square, piece) in pieces) this[square] = piece
    }

    private fun at(row: Int, col: Int): Int = row * rules.WIDTH + col
    private fun mv(r1: Int, c1: Int, r2: Int, c2: Int): Int = rules.encode(at(r1, c1), at(r2, c2))

    private fun checkMoves(board: List<Int>, side: Int, source: Int, vararg destinations: Int) {
        val expected = destinations.toSet()
        val generated = rules.legalMoves(board, side).filter { rules.from(it) == source }.map(rules::to).toSet()
        assertEquals("generated from $source", expected, generated)
        for (target in board.indices) {
            assertEquals("$source -> $target", target in expected, rules.isLegal(board, side, rules.encode(source, target)))
        }
    }

    private fun assertFrozen(board: List<Int>, side: Int) {
        assertEquals(emptySet<Int>(), rules.legalMoves(board, side))
        assertFalse(rules.hasLegalMove(board, side))
        for (source in board.indices.filter { rules.side(board[it]) == side }) checkMoves(board, side, source)
    }
}
